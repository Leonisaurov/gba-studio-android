package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * A bounded FireRed layout reader. It does not search for maps, read scripts,
 * execute ROM code or modify the original cartridge.
 */
public final class FireRedMapReader {
    private static final long BASE = 0x08000000L;
    private static final int MAX_LENGTH = 32 * 1024 * 1024;
    private static final int HEADER_LENGTH = 192;
    private static final int REV1_LENGTH = 16 * 1024 * 1024;
    // Published ARM ABI: pret/pokefirered at ce6406d, include/global.fieldmap.h.
    // A matching struct definition is independent from its retail address.
    private static final int MAP_HEADER = 28, MAP_LAYOUT = 28, MAP_EVENTS = 20;
    private static final int MAX_AXIS = 256;
    // Map group 4 / map 1, bound to REV1_SHA256. See docs/rom-editor-profile.md.
    private static final long BEDROOM_LAYOUT = 0x082d536cL;
    private static final long PALLET_BEDROOM = 0x08350ddcL;
    private static final String REV1_SHA256 = "729041b940afe031302d630fdbe57c0c145f3f7b6d9b8eca5e98678d0ca4d059";

    public static final class Inspection {
        public final boolean supported;
        public final String reason;
        public final RomMapView map;

        private Inspection(String reason, RomMapView map) {
            this.supported = map != null;
            this.reason = reason;
            this.map = map;
        }
    }

    private FireRedMapReader() {}

    /** Exact profile or an explicit refusal; an unknown image never picks a root. */
    public static Inspection inspect(File rom) throws IOException {
        try (RandomAccessFile file = open(rom)) {
            if (!exactRev1(file)) {
                return new Inspection("Se requiere Pokémon Rojo Fuego USA original, revisión 1.", null);
            }
            return new Inspection("Mapa de estructura · no incluye gráficos del juego",
                decode(file, PALLET_BEDROOM, "Pueblo Paleta · Habitación 2F"));
        }
    }

    // The event record contains a script only in these known union arms.
    static int eventScriptOffset(int kind,int type) {
        if(kind==2)return 12;
        if(kind==0&&type==0)return 16;
        if(kind==3&&type>=0&&type<=4)return 8;
        return -1;
    }

    /** Static local background data only; never captures the running game or modifies a ROM. */
    public static FireRedRasterReader.Inspection inspectRaster(File rom) throws IOException {
        try (RandomAccessFile file = open(rom)) {
            if (!exactRev1(file)) throw new IOException("Se requiere Pokémon Rojo Fuego USA original, revisión 1.");
            return FireRedRasterReader.decode(file,
                    decode(file, PALLET_BEDROOM, "Pueblo Paleta · Habitación 2F"),
                    PALLET_BEDROOM, BEDROOM_LAYOUT, 640, 24, 0x2400, 0x394);
        }
    }

    /** Read-only preview. Unavailable graphics do not hide valid geometry. */
    public static final class Preview {
        public final Inspection structure;
        public final int[] backgroundArgb;

        final MapCollisionPolicy collisionPolicy;

        private Preview(Inspection structure, int[] backgroundArgb, MapCollisionPolicy collisionPolicy) {
            this.structure = structure;
            this.backgroundArgb = backgroundArgb;
            this.collisionPolicy=collisionPolicy;
        }
    }

    public static Preview preview(File rom) throws IOException {
        try (RandomAccessFile file = open(rom)) {
            if (!exactRev1(file)) {
                return new Preview(new Inspection(
                        "Se requiere Pokémon Rojo Fuego USA original, revisión 1.", null), null, null);
            }
            RomMapView map = decode(file, PALLET_BEDROOM, "Pueblo Paleta · Habitación 2F");
            Inspection structure = new Inspection("Mapa de estructura", map);
            MapCollisionPolicy policy;
            try {
                policy=bedroomPolicy(file,map);
            }catch(IOException unsupportedBehavior){
                policy=null; // Viewing remains available; editing fails closed.
            }
            try {
                FireRedRasterReader.Inspection raster = FireRedRasterReader.decode(file, map,
                        PALLET_BEDROOM, BEDROOM_LAYOUT, 640, 24, 0x2400, 0x394);
                return new Preview(structure, raster.renderBackground(), policy);
            } catch (IOException | IllegalArgumentException noRaster) {
                return new Preview(structure, null, policy);
            }
        }
    }

    public static final class CollisionEdit {
        public final long offset;
        public final int original, replacement;

        private CollisionEdit(long offset, int original) {
            this.offset=offset;
            this.original=original;
            this.replacement=original|0x0400;
        }
    }

    /**
     * Rev1-only typed behavior table. Ordinary floor is MB_NORMAL (0).
     * Special interactions and their neighboring cells are kept outside the
     * edit graph, even if the static collision word says they are passable.
     */
    private static MapCollisionPolicy bedroomPolicy(RandomAccessFile file,RomMapView map)throws IOException {
        List<Span> used=new ArrayList<>();
        long length=file.length();
        byte[] header=read(file,length,PALLET_BEDROOM,MAP_HEADER,4,used,"cabecera");
        if(u32(header,0)!=BEDROOM_LAYOUT||map.width!=12||map.height!=9)
            throw new IOException("La habitación no coincide con el perfil.");
        byte[] layout=read(file,length,BEDROOM_LAYOUT,MAP_LAYOUT,4,used,"disposición");
        if(u32(layout,0)!=map.width||u32(layout,4)!=map.height)
            throw new IOException("Cambió la geometría del mapa.");
        int[] counts={640,24};
        byte[][] attributes=new byte[2][];
        for(int bank=0;bank<2;bank++){
            byte[] tileset=read(file,length,u32(layout,16+4*bank),24,4,used,"tileset");
            if((tileset[1]&255)!=bank||u32(tileset,16)!=0)
                throw new IOException("Tileset fuera del perfil.");
            attributes[bank]=read(file,length,u32(tileset,20),4*counts[bank],4,used,"atributos");
        }
        boolean[] ordinary=new boolean[map.cells.size()];
        for(int i=0;i<ordinary.length;i++){
            int tile=map.cells.get(i).metatileId, bank=tile<640?0:1, local=tile-640*bank;
            if(local>=counts[bank])throw new IOException("El metatile no tiene atributos en el perfil.");
            ordinary[i]=(u32(attributes[bank],4*local)&0x1ff)==0;
        }
        return new MapCollisionPolicy(map,6,6,ordinary);
    }

    /** All or none: revalidate full draft topology and every original word. */
    public static List<CollisionEdit> planBedroomCollisions(File rom,List<RomMapView.Cell> selected)throws IOException {
        if(selected==null||selected.isEmpty()||selected.size()>108)
            throw new IOException("El borrador de colisión está vacío o fuera del perfil.");
        List<RomMapView.Cell> requested=new ArrayList<>(selected);
        try(RandomAccessFile file=open(rom)){
            if(!exactRev1(file))throw new IOException("Se requiere Rojo Fuego USA revisión 1 sin modificar.");
            RomMapView map=decode(file,PALLET_BEDROOM,"Pueblo Paleta · Habitación 2F");
            if(!bedroomPolicy(file,map).canBlockAll(requested))
                throw new IOException("El borrador cambia caminos, eventos o celdas protegidas.");
            List<CollisionEdit> edits=new ArrayList<>(requested.size());
            for(RomMapView.Cell cell:requested)
                edits.add(prepareCollision(file,map,BEDROOM_LAYOUT,cell.x,cell.y,cell.raw));
            return java.util.Collections.unmodifiableList(edits);
        }
    }

    public static CollisionEdit planBedroomCollision(File rom,int x,int y,int seenRaw)throws IOException {
        return planBedroomCollisions(rom,java.util.Collections.singletonList(
            new RomMapView.Cell(x,y,seenRaw))).get(0);
    }

    static CollisionEdit prepareCollision(RandomAccessFile file,RomMapView map,long layoutAddress,
                                         int x,int y,int seenRaw) throws IOException {
        if(x<0||y<0||x>=map.width||y>=map.height)throw new IOException("Celda fuera del mapa.");
        RomMapView.Cell cell=map.cell(x,y);
        if(!cell.defined||cell.raw!=seenRaw||cell.collision!=0)
            throw new IOException("No coincide la celda seleccionada o ya tiene colisión.");
        for(RomMapView.Overlay overlay:map.overlays){
            if(overlay.inMap&&overlay.x==x&&overlay.y==y)
                throw new IOException("No se puede modificar una celda con eventos.");
        }
        List<Span> used = new ArrayList<>(2);
        byte[] layout=read(file,file.length(),layoutAddress,MAP_LAYOUT,4,used,"disposición");
        if(u32(layout,0)!=map.width||u32(layout,4)!=map.height)
            throw new IOException("Cambió la geometría del mapa.");
        long grid=u32(layout,12);
        byte[] data=read(file,file.length(),grid,2*map.width*map.height,2,used,"cuadrícula");
        int index=2*(y*map.width+x);
        if(u16(data,index)!=seenRaw)throw new IOException("Cambió la celda en la cuadrícula.");
        return new CollisionEdit(grid-BASE+index,seenRaw);
    }

    // Host harness entry point for synthetic layouts, absent from normal cartridge admission.
    static RomMapView readSchema(File rom, long mapHeaderAddress, String label) throws IOException {
        try (RandomAccessFile file = open(rom)) {
            return decode(file, mapHeaderAddress, label);
        }
    }

    private static RandomAccessFile open(File rom) throws IOException {
        if (rom == null || !rom.isFile()) throw new IOException("Elige un archivo GBA local.");
        return new RandomAccessFile(rom, "r");
    }

    static boolean exactRev1(RandomAccessFile file) throws IOException {
        if (file.length() != REV1_LENGTH) return false;
        byte[] h = new byte[HEADER_LENGTH];
        file.seek(0);
        file.readFully(h);
        int check = 0x19;
        for (int i = 0xa0; i <= 0xbd; i++) check += h[i] & 255;
        if ((check & 255) != 0 || (h[0xb2] & 255) != 0x96 || h[0xbc] != 1 ||
            h[0xac] != 'B' || h[0xad] != 'P' || h[0xae] != 'R' || h[0xaf] != 'E') return false;
        final MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 no disponible.", e);
        }
        file.seek(0);
        byte[] buffer = new byte[8192];
        int n;
        while ((n = file.read(buffer)) != -1) hash.update(buffer, 0, n);
        byte[] actual = hash.digest();
        byte[] expected = new byte[actual.length];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) Integer.parseInt(REV1_SHA256.substring(i * 2, i * 2 + 2), 16);
        }
        return MessageDigest.isEqual(actual, expected);
    }

    static RomMapView decode(RandomAccessFile file, long anchor, String label) throws IOException {
        long length = file.length();
        if (length < HEADER_LENGTH || length > MAX_LENGTH) throw new IOException("Longitud de ROM fuera de rango.");
        List<Span> used = new ArrayList<>(8);
        byte[] header = read(file, length, anchor, MAP_HEADER, 4, used, "cabecera de mapa");
        long eventsAddress = u32(header, 4);
        byte[] layout = read(file, length, u32(header, 0), MAP_LAYOUT, 4, used, "disposición");
        long width = u32(layout, 0), height = u32(layout, 4);
        if (width == 0 || height == 0 || width > MAX_AXIS || height > MAX_AXIS) {
            throw new IOException("Las dimensiones del mapa están fuera del límite del visor.");
        }
        int w = (int) width, h = (int) height;
        byte[] grid = read(file, length, u32(layout, 12), 2 * w * h, 2, used, "cuadrícula");
        List<RomMapView.Cell> cells = new ArrayList<>(w * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            cells.add(new RomMapView.Cell(x, y, u16(grid, 2 * (y * w + x))));
        }
        List<RomMapView.Overlay> overlays = new ArrayList<>();
        if (eventsAddress != 0) {
            byte[] events = read(file, length, eventsAddress, MAP_EVENTS, 4, used, "tabla de eventos");
            overlays(file, length, used, events, w, h, overlays);
        }
        RomMapView.Metadata metadata = new RomMapView.Metadata(u16(header, 18), u16(header, 16),
            u8(header, 20), u8(header, 23), u8(header, 22), header[26], u8(header, 27), u8(header, 21) != 0);
        return new RomMapView(label, w, h, metadata, cells, overlays);
    }

    private static void overlays(RandomAccessFile file, long length, List<Span> used, byte[] events,
                                 int width, int height, List<RomMapView.Overlay> out) throws IOException {
        final int[] stride = {24, 8, 16, 12};
        final String[] names = {"objetos", "salidas", "coordenadas", "fondo"};
        for (int i = 0; i < stride.length; i++) {
            int count = u8(events, i);
            if (count == 0) continue;
            byte[] rows = read(file, length, u32(events, 4 + i * 4), count * stride[i], i == 1 ? 2 : 4, used, names[i]);
            for (int n = 0; n < count; n++) {
                int p = n * stride[i], x, y;
                Integer elev, localId = null, graphics = null, type = null;
                Integer group = null, map = null, warp = null, trigger = null, index = null;
                Long scriptAddress = null;
                RomMapView.ObjectMovement movement = null;
                RomMapView.ObjectCloneTarget cloneTarget = null;
                RomMapView.HiddenItem hiddenItem = null;
                RomMapView.ScriptReference scriptReference = null;
                if (i == 0) {
                    localId = u8(rows, p);
                    graphics = u8(rows, p + 1);
                    type = u8(rows, p + 2);
                    x = (short) u16(rows, p + 4);
                    y = (short) u16(rows, p + 6);
                    if (type == 0) {
                        elev = u8(rows, p + 8);
                        // Normal template only: https://github.com/pret/pokefirered/blob/master/include/global.fieldmap.h
                        int packed = u8(rows, p + 10);
                        movement = new RomMapView.ObjectMovement(u8(rows, p + 9), packed & 15, packed >>> 4);
                    } else {
                        elev = null; // other kinds use a different union member
                        // OBJ_KIND_CLONE: group and map are stored as unsigned halfwords.
                        // https://github.com/pret/pokefirered/blob/master/include/constants/event_objects.h
                        if (type == 255)
                            cloneTarget = new RomMapView.ObjectCloneTarget(u16(rows, p + 14),
                                    u16(rows, p + 12), u8(rows, p + 8));
                    }
                } else if (i == 1) {
                    x = (short) u16(rows, p);
                    y = (short) u16(rows, p + 2);
                    elev = u8(rows, p + 4);
                    warp = u8(rows, p + 5);
                    map = u8(rows, p + 6);
                    group = u8(rows, p + 7);
                } else {
                    x = u16(rows, p);
                    y = u16(rows, p + 2);
                    elev = u8(rows, p + 4);
                    if (i == 2) {
                        trigger = u16(rows, p + 6);
                        index = u16(rows, p + 8);
                    } else {
                        type = u8(rows, p + 5);
                        // Only BG_EVENT_HIDDEN_ITEM uses this packing. Unrecognized arms stay opaque.
                        // https://github.com/pret/pokefirered/blob/master/include/constants/event_bg.h
                        // https://github.com/pret/pokefirered/blob/master/include/global.fieldmap.h
                        if (type == 7) {
                            long raw = u32(rows, p + 8);
                            hiddenItem = new RomMapView.HiddenItem((int) raw & 0xffff, (int) (raw >>> 16) & 255,
                                    (int) (raw >>> 24) & 127, (raw & 0x80000000L) != 0);
                        }
                    }
                }
                int scriptOffset = eventScriptOffset(i, type == null ? -1 : type);
                if (scriptOffset >= 0) {
                    // Classify the recorded address without opening or validating the script.
                    scriptAddress = u32(rows, p + scriptOffset);
                    scriptReference = scriptAddress == 0 ? RomMapView.ScriptReference.ABSENT
                        : scriptAddress >= BASE && scriptAddress - BASE < length
                            ? RomMapView.ScriptReference.IN_ROM : RomMapView.ScriptReference.OUTSIDE_ROM;
                }
                out.add(new RomMapView.Overlay(RomMapView.OverlayKind.values()[i], x, y,
                    x >= 0 && x < width && y >= 0 && y < height, elev, localId, graphics, type,
                    group, map, warp, trigger, index, scriptReference, scriptAddress, i == 1 ? n : null, movement, hiddenItem, cloneTarget));
            }
        }
    }

    private static byte[] read(RandomAccessFile file, long length, long address, int size, int align,
                               List<Span> used, String label) throws IOException {
        long offset = address - BASE;
        if (size <= 0 || offset < HEADER_LENGTH || offset > length - size || (offset & (align - 1)) != 0) {
            throw new IOException("Puntero o tramo inválido: " + label + ".");
        }
        long end = offset + size;
        for (Span span : used) if (offset < span.end && span.start < end) {
            throw new IOException("Las estructuras del mapa se solapan: " + label + ".");
        }
        byte[] bytes = new byte[size];
        file.seek(offset);
        file.readFully(bytes);
        used.add(new Span(offset, end));
        return bytes;
    }

    private static final class Span {
        final long start, end;
        Span(long start, long end) { this.start = start; this.end = end; }
    }

    private static int u8(byte[] b, int p) { return b[p] & 255; }
    private static int u16(byte[] b, int p) { return u8(b, p) | u8(b, p + 1) << 8; }
    private static long u32(byte[] b, int p) { return u16(b, p) | ((long) u16(b, p + 2) << 16); }
}
