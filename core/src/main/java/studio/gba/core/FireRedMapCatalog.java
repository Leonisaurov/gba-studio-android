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
    }

    /** A literal destination record, including off-grid or undefined source locations. */
    static final class StaticWarp {
        final int slot, x, y, group, map, targetSlot;
        StaticWarp(int slot, int x, int y, int group, int map, int targetSlot) {
            this.slot = slot; this.x = x; this.y = y;
            this.group = group; this.map = map; this.targetSlot = targetSlot;
        }
    }

    /** The destination's own exit may be dynamic: retain every landing slot. */
    static final class WarpCell {
        final int x, y;
        final RomMapEventIndex.Location location;

        WarpCell(int x, int y, RomMapEventIndex.Location location) {
            this.x = x; this.y = y; this.location = location;
        }
    }

    static final class EventSpan {
        private static final String[] NAMES = {"Objetos", "Accesos", "Disparadores", "Eventos de fondo"};
        final int kind, stride;
        final long start, end;

        EventSpan(int kind, long start, int count, int stride) {
            this.kind = kind; this.stride = stride; this.start = start;
            this.end = start + (long) count * stride;
        }

        String label(long lo, long hi) {
            long first = (lo - start) / stride, last = (hi - 1 - start) / stride;
            return NAMES[kind] + (first == last ? " · Fila " + first : " · Filas " + first + "–" + last);
        }
    }

    /** Recorded layout border words, not a rendered or walkable map section. */
    public static final class BorderPattern {
        public final int width, height;
        private final byte[] words;
        final long start, end;
        private BorderPattern(int width, int height, long start, byte[] words) {
            this.width = width; this.height = height; this.words = words;
            this.start = start; this.end = start + words.length;
        }
        public int wordAt(int x, int y) {
            if (x < 0 || y < 0 || x >= width || y >= height)
                throw new IndexOutOfBoundsException("Casilla fuera del patrón de borde");
            return u16(words, 2 * (y * width + x));
        }
    }

    static final int TILESET_HEADER_BYTES = 24;

    public static final class Entry {
        public final int group, map, width, height, layoutId;
        public final int objects, warps, coordinateEvents, backgroundEvents;
        public final boolean mapScripts;
        public final BorderPattern border;
        public final List<Link> links;
        private final long anchor;
        final long groupPointer, mapPointer, layoutPointer;
        final long layoutRecord, gridStart, gridEnd, primaryTileset, secondaryTileset;
        final long eventRoot, scriptRoot, connectionRoot, connectionRows;
        final Object catalogIdentity;
        final List<StaticWarp> staticWarps;
        final List<WarpCell> warpCells;
        final List<EventSpan> eventSpans;
        private Entry(int group, int map, int width, int height, int layoutId, int[] counts,
                      long eventRoot, long scriptRoot, long connectionRoot, long connectionRows, List<Link> links, BorderPattern border,
                      long groupPointer, long mapPointer, long layoutPointer,
                      long anchor, long layoutRecord, long gridStart,
                      long primaryTileset, long secondaryTileset,
                      Object catalogIdentity, List<StaticWarp> staticWarps,
                      List<WarpCell> warpCells, List<EventSpan> eventSpans) {
            this.group = group; this.map = map; this.width = width; this.height = height;
            this.layoutId = layoutId;
            this.objects = counts[0]; this.warps = counts[1];
            this.coordinateEvents = counts[2]; this.backgroundEvents = counts[3];
            this.eventRoot = eventRoot; this.scriptRoot = scriptRoot; this.connectionRoot = connectionRoot;
            this.connectionRows = connectionRows;
            this.mapScripts = scriptRoot != 0; this.links = Collections.unmodifiableList(links);
            this.anchor = anchor; this.border = border;
            this.groupPointer = groupPointer; this.mapPointer = mapPointer; this.layoutPointer = layoutPointer;
            this.layoutRecord = layoutRecord;
            this.gridStart = gridStart;
            this.gridEnd = gridStart + 2L * width * height;
            this.primaryTileset = primaryTileset;
            this.secondaryTileset = secondaryTileset;
            this.catalogIdentity = catalogIdentity;
            this.staticWarps = Collections.unmodifiableList(staticWarps);
            this.warpCells = List.copyOf(warpCells);
            this.eventSpans = Collections.unmodifiableList(eventSpans);
        }
        /** The map's declared ranges, not an inventory of executable behavior or edit permissions. */
        public List<String> provenance() {
            var rows = new ArrayList<String>();
            rows.add(span("Entrada del grupo en el directorio", groupPointer, 4));
            rows.add(span("Entrada del mapa en su grupo", mapPointer, 4));
            rows.add(span("Entrada de disposición en el directorio", layoutPointer, 4));
            rows.add(span("Cabecera de mapa", anchor, 28));
            rows.add(span("Registro de disposición", layoutRecord, 28));
            rows.add(span("Cuadrícula", gridStart, gridEnd - gridStart));
            rows.add(span("Patrón de borde", border.start, border.end - border.start));
            rows.add(span("Cabecera de tileset primario", primaryTileset, TILESET_HEADER_BYTES));
            rows.add(span("Cabecera de tileset secundario", secondaryTileset, TILESET_HEADER_BYTES));
            rows.add(eventRoot == 0 ? "Tabla de eventos: ausente" : span("Cabecera de eventos", eventRoot, 20));
            for (var events : eventSpans)
                rows.add(span(EventSpan.NAMES[events.kind], events.start, events.end - events.start));
            rows.add(connectionRoot == 0 ? "Tabla de conexiones: ausente"
                    : span("Cabecera de conexiones (" + links.size() + " registros validados)", connectionRoot, 8));
            if (connectionRows != 0) rows.add(span("Registros de conexión", connectionRows, 12L * links.size()));
            rows.add(scriptRoot == 0 ? "Raíz de scripts de mapa: ausente"
                    : String.format(java.util.Locale.ROOT, "Raíz de scripts de mapa: 0x%08X · longitud y contenido desconocidos", scriptRoot));
            return List.copyOf(rows);
        }

        private static String span(String label, long start, long bytes) {
            return String.format(java.util.Locale.ROOT, "%s: 0x%08X · %d bytes", label, start, bytes);
        }

        long mapHeaderAddress() { return anchor; }

        public String label() { return "Mapa " + group + " · " + map + " (" + width + " × " + height + ")"; }
    }

    /** Static catalog fields only: a recorded event does not prove it runs in game. */
    public enum Filter {
        ALL("Todos los mapas"), CONNECTIONS("Con conexiones registradas"),
        WARPS("Con accesos registrados"), OBJECTS("Con objetos registrados"),
        COORDINATES("Con disparadores registrados"), BACKGROUND("Con eventos de fondo"),
        SCRIPTS("Con scripts de mapa");

        public final String label;
        Filter(String label) { this.label = label; }
        public List<Entry> select(List<Entry> all) {
            List<Entry> result = new ArrayList<>();
            for (Entry entry : all) if (matches(entry)) result.add(entry);
            return Collections.unmodifiableList(result);
        }
        private boolean matches(Entry entry) {
            switch (this) {
                case ALL: return true;
                case CONNECTIONS: return !entry.links.isEmpty();
                case WARPS: return entry.warps != 0;
                case OBJECTS: return entry.objects != 0;
                case COORDINATES: return entry.coordinateEvents != 0;
                case BACKGROUND: return entry.backgroundEvents != 0;
                case SCRIPTS: return entry.mapScripts;
                default: throw new AssertionError(this);
            }
        }
    }

    public static final class MapView {
        public final Entry entry;
        public final RomMapView structure;
        private MapView(Entry entry, RomMapView structure) {
            this.entry = entry; this.structure = structure;
        }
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
            long table = u32(read(file, GROUP_ROOT, COUNTS.length * 4, 4), group * 4);
            long anchor = u32(read(file, table, COUNTS[group] * 4, 4), map * 4);
            Entry entry = decodeEntry(file, group, map, GROUP_ROOT + 4L * group, table + 4L * map,
                    anchor, LAYOUT_ROOT, COUNTS, 512, new Object());
            return new MapView(entry, FireRedMapReader.decode(file, anchor, entry.label()));
        }
    }

    /** Inspect the directory on an exact local Rev1 without decoding or editing target scripts. */
    public static FireRedMapScripts inspectScripts(File rom, int group, int map) throws IOException {
        if (!validId(group, map, COUNTS)) throw invalid("identificador de mapa");
        try (RandomAccessFile file = openExact(rom)) {
            List<Entry> maps = indexSchema(file, GROUP_ROOT, LAYOUT_ROOT, COUNTS, 512);
            Entry selected = maps.stream().filter(row -> row.group == group && row.map == map)
                    .findFirst().orElseThrow();
            return inspectScriptsSchema(file, selected, maps, GROUP_ROOT, LAYOUT_ROOT, COUNTS);
        }
    }

    static FireRedMapScripts inspectScriptsSchema(RandomAccessFile file, Entry selected, List<Entry> maps,
                                                   long groupRoot, long layoutRoot, int[] counts) throws IOException {
        if (!maps.contains(selected) || maps.stream().anyMatch(row -> row.catalogIdentity != selected.catalogIdentity))
            throw invalid("catálogo no coincide");
        var owners = scriptOwners(file,maps,groupRoot,layoutRoot,counts);
        return readDirectory(file,selected,maps,owners);
    }

    public record MapScriptCaller(Entry map,FireRedMapScripts.ScriptDestination destination) {}
    public record EventScriptReference(String kind,int row,long recordAddress,long pointerAddress) {}
    public record EventScriptCaller(Entry map,List<EventScriptReference> references) {
        public EventScriptCaller { references = List.copyOf(references); }
    }
    /** The same stored pointer can be declared by multiple maps or trigger contexts. */
    public record ScriptPointerUse(Entry map,String kind,int row,long recordAddress) {}
    public record ScriptPointerField(long address,List<ScriptPointerUse> uses,List<ScriptPointerUse> selectedMapUses) {
        public ScriptPointerField { uses=List.copyOf(uses); selectedMapUses=List.copyOf(selectedMapUses); }
    }
    public record MapScriptCallers(List<MapScriptCaller> maps,List<EventScriptCaller> eventMaps,int unreadableDirectories,
            boolean selectedDirectoryUnreadable,java.util.Map<Long,List<ScriptPointerUse>> selectedFields) {
        public MapScriptCallers {
            maps = List.copyOf(maps); eventMaps = List.copyOf(eventMaps);
            var copy=new java.util.HashMap<Long,List<ScriptPointerUse>>();
            selectedFields.forEach((address,uses)->copy.put(address,List.copyOf(uses)));
            selectedFields=java.util.Map.copyOf(copy);
        }

        /** Exact field addresses only. No claim about any script being executed. */
        public List<ScriptPointerField> pointerFields(){
            var fields=new java.util.TreeMap<Long,List<ScriptPointerUse>>();
            for(var caller:maps)for(var ref:caller.destination.references()){
                fields.computeIfAbsent(ref.pointerAddress(),key->new ArrayList<>())
                    .add(new ScriptPointerUse(caller.map,ref.trigger().label,-1,ref.recordAddress()));
            }
            for(var caller:eventMaps)for(var ref:caller.references){
                fields.computeIfAbsent(ref.pointerAddress,key->new ArrayList<>())
                    .add(new ScriptPointerUse(caller.map,ref.kind,ref.row,ref.recordAddress));
            }
            selectedFields.keySet().forEach(address->fields.computeIfAbsent(address,key->new ArrayList<>()));
            return fields.entrySet().stream().map(row->new ScriptPointerField(row.getKey(),row.getValue(),selectedFields.getOrDefault(row.getKey(),List.of()))).toList();
        }
    }

    public static MapScriptCallers inspectScriptCallers(File rom,int group,int map,long address)throws IOException {
        return inspectScriptCallers(rom,group,map,address,false);
    }
    public static MapScriptCallers inspectEventScriptCallers(File rom,int group,int map,long address)throws IOException {
        return inspectScriptCallers(rom,group,map,address,true);
    }
    private static MapScriptCallers inspectScriptCallers(File rom,int group,int map,long address,boolean fromEvent)throws IOException {
        if(!validId(group,map,COUNTS))throw invalid("identificador de mapa");
        try(var file=openExact(rom)){
            var maps=indexSchema(file,GROUP_ROOT,LAYOUT_ROOT,COUNTS,512);
            var selected=maps.stream().filter(row->row.group==group&&row.map==map).findFirst().orElseThrow();
            return inspectScriptCallersSchema(file,selected,maps,GROUP_ROOT,LAYOUT_ROOT,COUNTS,address,fromEvent);
        }
    }

    static MapScriptCallers inspectScriptCallersSchema(RandomAccessFile file,Entry selected,List<Entry> maps,
            long groupRoot,long layoutRoot,int[] counts,long address)throws IOException{
        return inspectScriptCallersSchema(file,selected,maps,groupRoot,layoutRoot,counts,address,false);
    }
    static MapScriptCallers inspectScriptCallersSchema(RandomAccessFile file,Entry selected,List<Entry> maps,
            long groupRoot,long layoutRoot,int[] counts,long address,boolean fromEvent)throws IOException{
        if(maps.size()>512||!maps.contains(selected)||maps.stream().anyMatch(row->row.catalogIdentity!=selected.catalogIdentity))
            throw invalid("catálogo no coincide");
        var owners=scriptOwners(file,maps,groupRoot,layoutRoot,counts);
        var known=new java.util.HashMap<Long,FireRedMapScripts>();
        var refused=new java.util.HashSet<Long>();
        if(fromEvent){
            if(address<0x08000000L||address-0x08000000L>=file.length())
                throw invalid("destino de evento fuera de ROM");
            boolean confirmed=false;
            for(var event:selected.eventSpans) {
                if(!eventScriptReferences(file,event,address).isEmpty()){confirmed=true;break;}
            }
            if(!confirmed)throw invalid("destino no confirmado para los eventos del mapa");
        }else{
            var directory=readDirectory(file,selected,maps,owners);
            if(directory.destinations().stream().noneMatch(row->row.address()==address))
                throw invalid("destino no confirmado para el mapa");
            known.put(selected.scriptRoot,directory);
        }
        var callers=new ArrayList<MapScriptCaller>();
        var eventCallers=new ArrayList<EventScriptCaller>();
        var scannedEvents=new java.util.HashMap<EventSpanKey,List<EventScriptReference>>();
        for(var map:maps){
            long root=map.scriptRoot;
            if(map==selected)continue;
            var eventMatches=new ArrayList<EventScriptReference>();
            for(var event:map.eventSpans){
                var key=new EventSpanKey(event.kind,event.start,event.end);
                var matches=scannedEvents.get(key);
                if(matches==null){
                    matches=eventScriptReferences(file,event,address);
                    scannedEvents.put(key,matches);
                }
                eventMatches.addAll(matches);
            }
            if(!eventMatches.isEmpty())eventCallers.add(new EventScriptCaller(map,eventMatches));
            if(root==0||refused.contains(root))continue;
            var other=known.get(root);
            if(other==null){
                try{other=readDirectory(file,map,maps,owners);}
                catch(IOException malformed){refused.add(root);continue;}
                known.put(root,other);
            }
            for(var destination:other.destinations())
                if(destination.address()==address)callers.add(new MapScriptCaller(map,destination));
        }
        // Document which peer fields are literally the same four bytes as a reference
        // in the selected map, rather than merely pointing to the same destination.
        var selectedFields=new java.util.HashMap<Long,List<ScriptPointerUse>>();
        var selectedDirectory=known.get(selected.scriptRoot);
        if(selectedDirectory==null&&selected.scriptRoot!=0&&!refused.contains(selected.scriptRoot)){
            try{selectedDirectory=readDirectory(file,selected,maps,owners);}
            catch(IOException malformed){/* The positively identified event remains useful. */}
        }
        if(selectedDirectory!=null)for(var destination:selectedDirectory.destinations()){
            if(destination.address()!=address)continue;
            for(var ref:destination.references()){
                selectedFields.computeIfAbsent(ref.pointerAddress(),key->new ArrayList<>())
                    .add(new ScriptPointerUse(selected,ref.trigger().label,-1,ref.recordAddress()));
            }
        }
        for(var event:selected.eventSpans)for(var ref:eventScriptReferences(file,event,address)){
            selectedFields.computeIfAbsent(ref.pointerAddress,key->new ArrayList<>())
                .add(new ScriptPointerUse(selected,ref.kind,ref.row,ref.recordAddress));
        }
        return new MapScriptCallers(callers,eventCallers,refused.size(),
                selected.scriptRoot!=0&&selectedDirectory==null,selectedFields);
    }

    private record EventSpanKey(int kind,long start,long end) {}

    private static List<EventScriptReference> eventScriptReferences(RandomAccessFile file,EventSpan event,
            long address)throws IOException {
        if(event.kind==1)return List.of(); // A warp is not a script pointer.
        var rows=read(file,event.start,(int)(event.end-event.start),4);
        var out=new ArrayList<EventScriptReference>();
        for(int p=0;p<rows.length;p+=event.stride){
            int type=event.kind==0?u8(rows,p+2):event.kind==3?u8(rows,p+5):-1;
            int field=FireRedMapReader.eventScriptOffset(event.kind,type);
            if(field>=0&&u32(rows,p+field)==address)
                out.add(new EventScriptReference(EventSpan.NAMES[event.kind],p/event.stride,
                        event.start+p,event.start+p+field));
        }
        return List.copyOf(out);
    }

    /**
     * Read-only preflight against the complete known catalog of this file.
     * Addresses are absolute GBA ROM addresses, not file offsets. A selected
     * grid may share bytes with another structure, even at an equal pointer.
     * Opaque scripts are only protected at their declared entry address here;
     * success does not authorize an edit or prove that unknown data is absent.
     */
    static void requireUnaliasedTerrainWordsSchema(RandomAccessFile file,long groupRoot,long layoutRoot,
            int[] counts,int layoutLimit,int group,int map,List<Long> addresses)throws IOException{
        if(counts==null||!validId(group,map,counts)||addresses==null||addresses.isEmpty()
                ||addresses.size()>MAX_INSPECTED_TERRAIN_WORDS)throw invalid("consulta de propiedad de terreno");
        var maps=indexSchema(file,groupRoot,layoutRoot,counts,layoutLimit);
        var selected=maps.stream().filter(row->row.group==group&&row.map==map).findFirst().orElseThrow();
        var owners=terrainOwners(file,maps,groupRoot,layoutRoot,counts,selected);
        var seen=new java.util.HashSet<Long>();
        for(Long address:addresses){
            if(address==null||address<selected.gridStart||address>selected.gridEnd-2
                    ||(address&1)!=0||!seen.add(address))throw invalid("palabra de terreno fuera de selección");
            if(terrainOverlaps(owners,address))throw invalid("palabra de terreno compartida");
        }
    }

    public static final int MAX_INSPECTED_TERRAIN_WORDS=1024;
    public enum TerrainOwnerKind {
        GRID("cuadrícula de otro mapa"), BORDER("borde"), EVENTS("eventos"),
        CONNECTIONS("conexiones"), SCRIPT_ROOT("entrada de script"),
        DIRECTORY("directorio de mapas"), MAP_HEADER("cabecera de mapa o disposición"),
        TILESET("cabecera gráfica");
        public final String label;
        TerrainOwnerKind(String label){this.label=label;}
    }
    public record TerrainOverlapCell(int x,int y,List<TerrainOwnerKind> owners) {
        public TerrainOverlapCell { owners=List.copyOf(owners); }
        public String label(){
            return "Casilla "+x+", "+y+" · "+
                    String.join(", ",owners.stream().map(kind->kind.label).toList());
        }
    }
    private record TerrainOwner(TerrainOwnerKind kind,FireRedMapScripts.Span span) {}
    public record TerrainOwnerCount(TerrainOwnerKind kind,int cells) {
        public String label(){return kind.label+" · "+cells+(cells==1?" casilla":" casillas");}
    }
    public record TerrainAreaOwnership(int inspected,List<TerrainOverlapCell> cells) {
        public TerrainAreaOwnership { cells=List.copyOf(cells); }
        public int overlapping(){return cells.size();}
        public List<TerrainOwnerCount> counts(){
            var totals=new java.util.EnumMap<TerrainOwnerKind,Integer>(TerrainOwnerKind.class);
            for(var cell:cells)for(var kind:cell.owners())totals.merge(kind,1,Integer::sum);
            return totals.entrySet().stream().map(e->new TerrainOwnerCount(e.getKey(),e.getValue())).toList();
        }
        public List<TerrainOverlapCell> cellsOf(TerrainOwnerKind kind){
            return cells.stream().filter(cell->cell.owners().contains(kind)).toList();
        }
    }

    /** Read-only coordinates only. A clear result does not certify editability. */
    public static TerrainAreaOwnership inspectTerrainAreaOwnership(File rom,int group,int map,
            TileRectangle area)throws IOException{
        try(var file=openExact(rom)){
            return inspectTerrainAreaOwnershipSchema(file,GROUP_ROOT,LAYOUT_ROOT,COUNTS,512,group,map,area);
        }
    }

    static TerrainAreaOwnership inspectTerrainAreaOwnershipSchema(RandomAccessFile file,long groupRoot,
            long layoutRoot,int[] counts,int layoutLimit,int group,int map,TileRectangle area)throws IOException{
        if(counts==null||!validId(group,map,counts)||area==null)
            throw invalid("selección de terreno");
        var maps=indexSchema(file,groupRoot,layoutRoot,counts,layoutLimit);
        var selected=maps.stream().filter(row->row.group==group&&row.map==map).findFirst().orElseThrow();
        if(area.left<0||area.top<0||area.right<area.left||area.bottom<area.top
                ||area.right>=selected.width||area.bottom>=selected.height
                ||(long)area.rows()*area.columns()>MAX_INSPECTED_TERRAIN_WORDS)
            throw invalid("selección de terreno");
        var owners=terrainOwners(file,maps,groupRoot,layoutRoot,counts,selected);
        var cells=new ArrayList<TerrainOverlapCell>();
        var rowOwners=new ArrayList<TerrainOwner>();
        for(int y=area.top;y<=area.bottom;y++){
            long row=selected.gridStart+2L*y*selected.width;
            long first=row+2L*area.left,end=row+2L*(area.right+1);
            rowOwners.clear();
            for(var owner:owners)if(owner.span.overlaps(first,end))rowOwners.add(owner);
            if(rowOwners.isEmpty())continue;
            for(int x=area.left;x<=area.right;x++){
                long address=row+2L*x;
                var kinds=java.util.EnumSet.noneOf(TerrainOwnerKind.class);
                for(var owner:rowOwners)if(owner.span.overlaps(address,address+2))kinds.add(owner.kind);
                if(!kinds.isEmpty())cells.add(new TerrainOverlapCell(x,y,new ArrayList<>(kinds)));
            }
        }
        return new TerrainAreaOwnership(area.rows()*area.columns(),cells);
    }

    private static List<TerrainOwner> terrainOwners(RandomAccessFile file,List<Entry> maps,
            long groupRoot,long layoutRoot,int[] counts,Entry selected)throws IOException{
        var owners=structuralOwners(file,maps,groupRoot,layoutRoot,counts,selected);
        for(var row:maps)addTypedOwner(owners,TerrainOwnerKind.SCRIPT_ROOT,row.scriptRoot,1);
        return owners;
    }

    private static boolean terrainOverlaps(List<TerrainOwner> owners,long address){
        for(var owner:owners)if(owner.span.overlaps(address,address+2))return true;
        return false;
    }

    private static void addTypedOwner(List<TerrainOwner> out,TerrainOwnerKind kind,long address,long size){
        if(address!=0&&size>0)out.add(new TerrainOwner(kind,new FireRedMapScripts.Span(address,address+size)));
    }

    private static List<FireRedMapScripts.Span> scriptOwners(RandomAccessFile file,List<Entry> maps,
            long groupRoot,long layoutRoot,int[] counts)throws IOException{
        return structuralOwners(file,maps,groupRoot,layoutRoot,counts,null).stream().map(TerrainOwner::span).toList();
    }

    private static List<TerrainOwner> structuralOwners(RandomAccessFile file,List<Entry> maps,
            long groupRoot,long layoutRoot,int[] counts,Entry skipOwnGrid)throws IOException{
        var owners = new ArrayList<TerrainOwner>();
        addTypedOwner(owners,TerrainOwnerKind.DIRECTORY,groupRoot, 4L * counts.length);
        var groups = read(file, groupRoot, counts.length * 4, 4);
        for (int g = 0; g < counts.length; g++) addTypedOwner(owners,TerrainOwnerKind.DIRECTORY,u32(groups, g * 4), 4L * counts[g]);
        int maxLayout = maps.stream().mapToInt(row -> row.layoutId).max().orElse(0);
        addTypedOwner(owners,TerrainOwnerKind.DIRECTORY,layoutRoot, 4L * maxLayout);
        for (var row : maps) {
            // Check the directory pointer again against this very descriptor.
            if (u32(read(file, row.anchor + 8, 4, 4), 0) != row.scriptRoot) throw invalid("raíz de scripts cambió");
            addTypedOwner(owners,TerrainOwnerKind.MAP_HEADER,row.anchor, 28); addTypedOwner(owners,TerrainOwnerKind.MAP_HEADER,row.layoutRecord, 28);
            if(row!=skipOwnGrid)addTypedOwner(owners,TerrainOwnerKind.GRID,row.gridStart,row.gridEnd-row.gridStart);
            addTypedOwner(owners,TerrainOwnerKind.BORDER,row.border.start, row.border.end - row.border.start);
            addTypedOwner(owners,TerrainOwnerKind.TILESET,row.primaryTileset, TILESET_HEADER_BYTES); addTypedOwner(owners,TerrainOwnerKind.TILESET,row.secondaryTileset, TILESET_HEADER_BYTES);
            addTypedOwner(owners,TerrainOwnerKind.EVENTS,row.eventRoot, 20);
            for (var event : row.eventSpans) addTypedOwner(owners,TerrainOwnerKind.EVENTS,event.start, event.end - event.start);
            addTypedOwner(owners,TerrainOwnerKind.CONNECTIONS,row.connectionRoot, 8);
            addTypedOwner(owners,TerrainOwnerKind.CONNECTIONS,row.connectionRows, 12L * row.links.size());
        }
        return owners;
    }

    private static FireRedMapScripts readDirectory(RandomAccessFile file,Entry selected,List<Entry> maps,
            List<FireRedMapScripts.Span> structuralOwners)throws IOException{
        var owners=new ArrayList<>(structuralOwners);
        var peers=new ArrayList<FireRedMapScripts.MapReference>();
        for(var row:maps){
            if (row.scriptRoot != selected.scriptRoot) addOwner(owners, row.scriptRoot, 1);
            else if (row != selected && row.scriptRoot != 0)
                peers.add(new FireRedMapScripts.MapReference(row.group, row.map));
        }
        return FireRedMapScripts.read(file, selected.scriptRoot, owners, peers);
    }

    private static void addOwner(List<FireRedMapScripts.Span> owners, long address, long length) {
        if (address != 0 && length > 0) owners.add(new FireRedMapScripts.Span(address, address + length));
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
        Object catalogIdentity = new Object();
        for (int g = 0; g < limits.length; g++) {
            if (limits[g] < 1 || limits[g] > 256 || entries.size() + limits[g] > 4096)
                throw invalid("cantidad de mapas");
            long mapsStart = u32(groups, g * 4);
            byte[] maps = read(file, mapsStart, limits[g] * 4, 4);
            for (int m = 0; m < limits[g]; m++)
                entries.add(decodeEntry(file, g, m, groupRoot + 4L * g, mapsStart + 4L * m,
                        u32(maps, m * 4), layoutRoot, limits, layoutLimit, catalogIdentity));
        }
        return Collections.unmodifiableList(entries);
    }

    private static Entry decodeEntry(RandomAccessFile file, int group, int map, long groupPointer,
                                     long mapPointer, long anchor,
                                     long layoutRoot, int[] limits, int layoutLimit, Object catalogIdentity) throws IOException {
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
        long borderAddress = u32(geometry, 8);
        BorderPattern border = new BorderPattern(bw, bh, borderAddress, read(file, borderAddress, 2 * bw * bh, 2));
        long grid = u32(geometry, 12);
        range(file, grid, 2L * w * h, 2);
        long primaryTileset = u32(geometry, 16), secondaryTileset = u32(geometry, 20);
        range(file, primaryTileset, TILESET_HEADER_BYTES, 4);
        range(file, secondaryTileset, TILESET_HEADER_BYTES, 4);

        long scripts = u32(header, 8);
        if (scripts != 0) range(file, scripts, 1, 1); // No script decoding or execution.
        int[] eventCounts = new int[4];
        List<StaticWarp> staticWarps = new ArrayList<>();
        List<WarpCell> warpCells = new ArrayList<>();
        List<EventSpan> eventSpans = new ArrayList<>();
        long events = u32(header, 4);
        if (events != 0) {
            byte[] rows = read(file, events, 20, 4);
            int[] stride = {24, 8, 16, 12};
            for (int i = 0; i < 4; i++) {
                int n = eventCounts[i] = u8(rows, i);
                if (n != 0) {
                    long address = u32(rows, 4 + 4 * i);
                    range(file, address, (long)n * stride[i], i == 1 ? 2 : 4);
                    eventSpans.add(new EventSpan(i, address, n, stride[i]));
                }
            }
            if (eventCounts[1] != 0) {
                byte[] warps = read(file, u32(rows, 8), eventCounts[1] * 8, 2);
                for (int slot = 0, at = 0; slot < eventCounts[1]; slot++, at += 8) {
                    int x = (short)u16(warps, at), y = (short)u16(warps, at + 2);
                    int g = u8(warps, at + 7), m = u8(warps, at + 6), target = u8(warps, at + 5);
                    RomMapEventIndex.Location location;
                    if (x < 0 || x >= w || y < 0 || y >= h)
                        location = RomMapEventIndex.Location.OUTSIDE_LAYOUT;
                    else if (u16(read(file, grid + 2 * (y * w + x), 2, 2), 0) == 0x03ff)
                        location = RomMapEventIndex.Location.UNDEFINED_CELL;
                    else location = RomMapEventIndex.Location.DEFINED_CELL;
                    warpCells.add(new WarpCell(x, y, location));
                    if (!validId(g, m, limits) || g == 255 || m == 255 || target == 255) continue;
                    staticWarps.add(new StaticWarp(slot, x, y, g, m, target));
                }
            }
        }
        List<Link> links = new ArrayList<>();
        long connection = u32(header, 12), connectionRows = 0;
        if (connection != 0) {
            byte[] table = read(file, connection, 8, 4);
            long n = u32(table, 0);
            if (n > LIMIT_CONNECTIONS) throw invalid("cantidad de conexiones");
            if (n != 0) {
                connectionRows = u32(table, 4);
                byte[] rows = read(file, connectionRows, (int)n * 12, 4);
                for (int i = 0; i < n; i++) {
                    int at = i * 12, direction = u8(rows, at), g = u8(rows, at + 8), m = u8(rows, at + 9);
                    if (direction < 1 || direction > 6 || !validId(g, m, limits))
                        throw invalid("destino de conexión");
                    links.add(new Link(direction, (int)u32(rows, at + 4), g, m));
                }
            }
        }
        return new Entry(group, map, (int)w, (int)h, layoutId, eventCounts, events, scripts, connection, connectionRows,
                links, border, groupPointer, mapPointer, layoutRoot + 4L * (layoutId - 1),
                anchor, layout, grid, primaryTileset, secondaryTileset, catalogIdentity, staticWarps, warpCells, eventSpans);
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
