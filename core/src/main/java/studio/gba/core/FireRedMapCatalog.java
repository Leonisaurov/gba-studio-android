package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read-only structure for the exact FireRed USA Rev 1 profile. Not an edit permit. */
public final class FireRedMapCatalog {
    private static final long BASE = 0x08000000L;
    private static final long GROUP_ROOT = 0x08352718L;
    private static final long LAYOUT_ROOT = 0x0834ebfcL;
    // Public map ordering, pret/pokefirered ce6406d, data/maps/map_groups.json.
    private static final int[] COUNTS = {
        5,123,60,66,4,6,8,10,6,8,20,10,8,2,10,4,2,2,2,1,1,2,
        2,3,2,3,2,1,1,1,1,7,5,5,8,8,5,5,1,1,1,2,1
    };
    private static final int LIMIT_AXIS = 256, LIMIT_CONNECTIONS = 32;

    public static final class Link {
        public final int direction, offset, group, map;
        private Link(int direction, int offset, int group, int map) {
            this.direction = direction; this.offset = offset; this.group = group; this.map = map;
        }

        public String label() {
            String name;
            switch (direction) {
                case 1: name = "Sur"; break;
                case 2: name = "Norte"; break;
                case 3: name = "Oeste"; break;
                case 4: name = "Este"; break;
                case 5: name = "Sumergirse"; break;
                case 6: name = "Emerger"; break;
                default: throw new IllegalStateException("Dirección de conexión inválida.");
            }
            return name + " · Mapa " + group + " · " + map;
        }
    }

    public static final class Entry {
        public final int group, map, width, height, layoutId;
        public final int objects, warps, coordinateEvents, backgroundEvents;
        public final boolean mapScripts;
        public final List<Link> links;
        private final long anchor;
        private Entry(int group, int map, int width, int height, int layoutId, int[] counts,
                      boolean mapScripts, List<Link> links, long anchor) {
            this.group = group; this.map = map; this.width = width; this.height = height;
            this.layoutId = layoutId;
            this.objects = counts[0]; this.warps = counts[1];
            this.coordinateEvents = counts[2]; this.backgroundEvents = counts[3];
            this.mapScripts = mapScripts; this.links = Collections.unmodifiableList(links);
            this.anchor = anchor;
        }
        public String label() { return "Mapa " + group + " · " + map + " (" + width + " × " + height + ")"; }
    }

    public static final class MapView {
        public final Entry entry;
        public final RomMapView structure;
        private MapView(Entry entry, RomMapView structure) {
            this.entry = entry; this.structure = structure;
        }
    }

    public static final class Preview {
        public final MapView map;
        public final int[] backgroundArgb;
        private Preview(MapView map,int[] backgroundArgb){this.map=map;this.backgroundArgb=backgroundArgb;}
    }

    public enum WarpKind { STATIC, DYNAMIC, UNDEFINED, NO_WARP_SLOT, UNKNOWN_MAP, UNKNOWN_WARP, OFF_MAP }

    /** A frozen inspection, never a plan for editing or moving the player. */
    public static final class WarpDestination {
        public final WarpKind kind;
        public final int group, map, warp, sourceX, sourceY;
        public final Integer targetX, targetY;
        private WarpDestination(WarpKind kind, RomMapView.Overlay source, RomMapView.Overlay target) {
            this.kind = kind;
            group = source.destinationMapGroup;
            map = source.destinationMapNumber;
            warp = source.destinationWarpId;
            sourceX = source.x; sourceY = source.y;
            targetX = target == null ? null : target.x;
            targetY = target == null ? null : target.y;
        }
    }

    /** Read the declared destination of a zero-based warp slot in the exact cartridge. */
    public static WarpDestination inspectWarp(File rom, int group, int map, int warp) throws IOException {
        try (RandomAccessFile file = openExact(rom)) {
            return inspectWarpSchema(file, GROUP_ROOT, LAYOUT_ROOT, COUNTS, 512, group, map, warp);
        }
    }

    static WarpDestination inspectWarpSchema(RandomAccessFile file, long groupRoot, long layoutRoot,
                                             int[] limits, int layoutLimit,
                                             int group, int map, int warp) throws IOException {
        MapView from = select(file, groupRoot, layoutRoot, limits, layoutLimit, group, map);
        RomMapView.Overlay source = warpAt(from, warp);
        if (source == null) throw invalid("ranura de salida");
        // FireRed's SetupWarp checks the destination map number, not the warp ID.
        int g = source.destinationMapGroup, m = source.destinationMapNumber, id = source.destinationWarpId;
        if (m == 0x7f) return new WarpDestination(WarpKind.DYNAMIC, source, null);
        if (g == 0xff && m == 0xff) return new WarpDestination(WarpKind.UNDEFINED, source, null);
        if (!validId(g, m, limits)) return new WarpDestination(WarpKind.UNKNOWN_MAP, source, null);
        if (id == 0xff) return new WarpDestination(WarpKind.NO_WARP_SLOT, source, null);
        if (id >= 0x80) return new WarpDestination(WarpKind.UNKNOWN_WARP, source, null);
        MapView to = (g == group && m == map) ? from
            : select(file, groupRoot, layoutRoot, limits, layoutLimit, g, m);
        RomMapView.Overlay target = warpAt(to, id);
        if (target == null) return new WarpDestination(WarpKind.UNKNOWN_WARP, source, null);
        if (!source.inMap || !target.inMap) return new WarpDestination(WarpKind.OFF_MAP, source, null);
        return new WarpDestination(WarpKind.STATIC, source, target);
    }

    /** Package-private witness for synthetic authoring tests; never a retail write permit. */
    static final class RedirectWitness {
        final long rowOffset;
        private final byte[] before, after;
        private RedirectWitness(long rowOffset, byte[] before, byte[] after) {
            this.rowOffset=rowOffset; this.before=before; this.after=after;
        }
        byte[] preimage(){return before.clone();}
        byte[] replacement(){return after.clone();}
    }

    static RedirectWitness previewRedirectSchema(RandomAccessFile file,long groupRoot,long layoutRoot,
             int[] limits,int layoutLimit,int group,int map,int slot,int destGroup,int destMap,int destSlot)
             throws IOException {
        if(slot<0||slot>=128||destSlot<0||destSlot>=128||destMap==0x7f
            ||(group==destGroup&&map==destMap&&slot==destSlot))
            throw invalid("ranura de redirección");
        List<Entry> entries=indexSchema(file,groupRoot,layoutRoot,limits,layoutLimit);
        WarpDestination old=inspectWarpSchema(file,groupRoot,layoutRoot,limits,layoutLimit,group,map,slot);
        if(old.kind!=WarpKind.STATIC)throw invalid("la salida de origen no es fija");
        if(old.group==destGroup&&old.map==destMap&&old.warp==destSlot)
            throw invalid("el destino no cambió");
        RomMapView.Overlay target=warpAt(select(file,groupRoot,layoutRoot,limits,layoutLimit,destGroup,destMap),destSlot);
        if(target==null||!target.inMap)throw invalid("el acceso de destino no tiene posición");
        Entry owner=null;
        for(Entry e:entries)if(e.group==group&&e.map==map){owner=e;break;}
        if(owner==null)throw invalid("mapa de origen");
        byte[] ownerHeader=read(file,owner.anchor,28,4);
        byte[] ownerEvents=read(file,u32(ownerHeader,4),20,4);
        long address=u32(ownerEvents,8)+slot*8L;
        byte[] before=read(file,address,8,2);
        if(u8(before,5)!=old.warp||u8(before,6)!=old.map||u8(before,7)!=old.group)
            throw invalid("el acceso de origen cambió");

        // Reject overlap with other catalog rows and the known structural spans.
        // This does not infer unknown script/code owners or grant retail edit authority.
        noAlias(address,groupRoot,4L*limits.length);
        noAlias(address,layoutRoot,4L*layoutLimit);
        byte[] groups=read(file,groupRoot,limits.length*4,4);
        for(int g=0;g<limits.length;g++)noAlias(address,u32(groups,g*4),4L*limits[g]);
        for(Entry e:entries) {
            byte[] header=read(file,e.anchor,28,4);
            noAlias(address,e.anchor,28);
            long layout=u32(header,0);
            byte[] geometry=read(file,layout,28,4);
            noAlias(address,layout,28);
            noAlias(address,u32(geometry,8),2L*u8(geometry,24)*u8(geometry,25));
            noAlias(address,u32(geometry,12),2L*e.width*e.height);
            noAlias(address,u32(geometry,16),24);
            noAlias(address,u32(geometry,20),24);
            if(u32(header,8)!=0)noAlias(address,u32(header,8),1);
            long events=u32(header,4);
            if(events!=0){
                noAlias(address,events,20);
                byte[] tables=read(file,events,20,4);
                int[] stride={24,8,16,12};
                for(int i=0;i<stride.length;i++){
                    long length=(long)u8(tables,i)*stride[i],start=u32(tables,4+4*i);
                    if(i!=1||e!=owner)noAlias(address,start,length);
                }
            }
            long links=u32(header,12);
            if(links!=0){
                noAlias(address,links,8);
                byte[] table=read(file,links,8,4);
                noAlias(address,u32(table,4),12L*u32(table,0));
            }
        }
        byte[] after=before.clone();
        after[5]=(byte)destSlot;
        after[6]=(byte)destMap;
        after[7]=(byte)destGroup;
        return new RedirectWitness(address-BASE,before,after);
    }

    private static void noAlias(long address,long start,long length)throws IOException {
        if(length>0&&address<start+length&&start<address+8)
            throw invalid("la salida comparte bytes con otra estructura");
    }

    private static RomMapView.Overlay warpAt(MapView view, int slot) {
        if (slot < 0 || slot >= view.entry.warps) return null;
        for (RomMapView.Overlay row : view.structure.overlays) {
            if (row.kind == RomMapView.OverlayKind.WARP && slot-- == 0) return row;
        }
        return null;
    }

    private FireRedMapCatalog() {}

    public static List<Entry> index(File rom) throws IOException {
        try (RandomAccessFile file = openExact(rom)) {
            return indexSchema(file, GROUP_ROOT, LAYOUT_ROOT, COUNTS, 512);
        }
    }

    public static MapView open(File rom, int group, int map) throws IOException {
        if (!validId(group, map, COUNTS)) throw invalid("identificador de mapa");
        try (RandomAccessFile file = openExact(rom)) {
            return select(file,group,map);
        }
    }

    public static Preview preview(File rom,int group,int map) throws IOException {
        if(!validId(group,map,COUNTS))throw invalid("identificador de mapa");
        try(RandomAccessFile file=openExact(rom)){
            MapView selected=select(file,group,map);
            try {
                int[] pixels=FireRedRasterReader.decodeCatalog(file,selected.structure,selected.entry.anchor).renderBackground();
                return new Preview(selected,pixels);
            } catch(IOException unsupportedRaster) {
                return new Preview(selected,null);
            }
        }
    }

    private static MapView select(RandomAccessFile file,int group,int map) throws IOException {
        return select(file, GROUP_ROOT, LAYOUT_ROOT, COUNTS, 512, group, map);
    }

    private static MapView select(RandomAccessFile file, long groupRoot, long layoutRoot,
                                  int[] limits, int layoutLimit, int group, int map) throws IOException {
        if (limits == null || limits.length > 256 || !validId(group, map, limits)
                || limits[group] > 256 || layoutLimit < 1 || layoutLimit > 1024)
            throw invalid("identificador de mapa");
        long table=u32(read(file,groupRoot,limits.length*4,4),group*4);
        long anchor=u32(read(file,table,limits[group]*4,4),map*4);
        Entry entry=decodeEntry(file,group,map,anchor,layoutRoot,limits,layoutLimit);
        return new MapView(entry,FireRedMapReader.decode(file,anchor,entry.label()));
    }

    private static RandomAccessFile openExact(File rom) throws IOException {
        if (rom == null || !rom.isFile()) throw invalid("archivo GBA local");
        RandomAccessFile file = new RandomAccessFile(rom, "r");
        try {
            if (!FireRedMapReader.exactRev1(file))
                throw new IOException("Se requiere Pokémon Rojo Fuego USA original, revisión 1.");
            return file;
        } catch (IOException | RuntimeException failure) {
            try { file.close(); } catch (IOException closeFailure) { failure.addSuppressed(closeFailure); }
            throw failure;
        }
    }

    // Only the public methods admit production ROMs; this helper allows a synthetic schema harness.
    static List<Entry> indexSchema(RandomAccessFile file, long groupRoot, long layoutRoot,
                                   int[] limits, int layoutLimit) throws IOException {
        if (limits == null || limits.length == 0 || limits.length > 256
                || layoutLimit < 1 || layoutLimit > 1024) throw invalid("límites del catálogo");
        byte[] groups = read(file, groupRoot, limits.length * 4, 4);
        List<Entry> entries = new ArrayList<>();
        for (int g = 0; g < limits.length; g++) {
            if (limits[g] < 1 || limits[g] > 256 || entries.size() + limits[g] > 4096)
                throw invalid("cantidad de mapas");
            byte[] maps = read(file, u32(groups, g * 4), limits[g] * 4, 4);
            for (int m = 0; m < limits[g]; m++)
                entries.add(decodeEntry(file, g, m, u32(maps, m * 4), layoutRoot, limits, layoutLimit));
        }
        return Collections.unmodifiableList(entries);
    }

    private static Entry decodeEntry(RandomAccessFile file, int group, int map, long anchor,
                                     long layoutRoot, int[] limits, int layoutLimit) throws IOException {
        byte[] header = read(file, anchor, 28, 4);
        long layout = u32(header, 0);
        int layoutId = u16(header, 18);
        if (layoutId < 1 || layoutId > layoutLimit ||
                u32(read(file, layoutRoot + 4L * (layoutId - 1), 4, 4), 0) != layout)
            throw invalid("identificador de disposición");
        byte[] geometry = read(file, layout, 28, 4);
        long w = u32(geometry, 0), h = u32(geometry, 4);
        int bw = u8(geometry, 24), bh = u8(geometry, 25);
        if (w < 1 || h < 1 || w > LIMIT_AXIS || h > LIMIT_AXIS || bw < 1 || bh < 1 || bw > 16 || bh > 16)
            throw invalid("dimensiones del mapa");
        range(file, u32(geometry, 8), 2L * bw * bh, 2);
        range(file, u32(geometry, 12), 2L * w * h, 2);
        range(file, u32(geometry, 16), 24, 4);
        range(file, u32(geometry, 20), 24, 4);

        long scripts = u32(header, 8);
        if (scripts != 0) range(file, scripts, 1, 1); // No script decoding or execution.
        int[] eventCounts = new int[4];
        long events = u32(header, 4);
        if (events != 0) {
            byte[] rows = read(file, events, 20, 4);
            int[] stride = {24, 8, 16, 12};
            for (int i = 0; i < 4; i++) {
                int n = eventCounts[i] = u8(rows, i);
                if (n != 0) range(file, u32(rows, 4 + 4 * i), (long)n * stride[i], i == 1 ? 2 : 4);
            }
        }
        List<Link> links = new ArrayList<>();
        long connection = u32(header, 12);
        if (connection != 0) {
            byte[] table = read(file, connection, 8, 4);
            long n = u32(table, 0);
            if (n > LIMIT_CONNECTIONS) throw invalid("cantidad de conexiones");
            if (n != 0) {
                byte[] rows = read(file, u32(table, 4), (int)n * 12, 4);
                for (int i = 0; i < n; i++) {
                    int at = i * 12, direction = u8(rows, at), g = u8(rows, at + 8), m = u8(rows, at + 9);
                    if (direction < 1 || direction > 6 || !validId(g, m, limits))
                        throw invalid("destino de conexión");
                    links.add(new Link(direction, (int)u32(rows, at + 4), g, m));
                }
            }
        }
        return new Entry(group, map, (int)w, (int)h, layoutId, eventCounts, scripts != 0, links, anchor);
    }

    private static boolean validId(int group, int map, int[] limits) {
        return group >= 0 && group < limits.length && map >= 0 && map < limits[group];
    }

    private static byte[] read(RandomAccessFile file, long address, int bytes, int align) throws IOException {
        long offset = range(file, address, bytes, align);
        byte[] data = new byte[bytes];
        file.seek(offset);
        file.readFully(data);
        return data;
    }

    private static long range(RandomAccessFile file, long address, long size, int align) throws IOException {
        long offset = address - BASE;
        if (offset < 192 || size < 1 || offset > file.length() - size || (offset & (align - 1)) != 0)
            throw invalid("tramo de ROM");
        return offset;
    }

    private static IOException invalid(String field) { return new IOException("Mapa inválido: " + field + "."); }
    private static int u8(byte[] b, int i) { return b[i] & 255; }
    private static int u16(byte[] b, int i) { return u8(b, i) | u8(b, i + 1) << 8; }
    private static long u32(byte[] b, int i) { return u16(b, i) | (long)u16(b, i + 2) << 16; }
}
