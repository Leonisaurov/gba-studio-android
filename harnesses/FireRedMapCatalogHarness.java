package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Synthetic schema by default; optional exact local FireRed USA Rev1, never required in CI. */
public final class FireRedMapCatalogHarness {
    private static final long BASE=0x08000000L;
    private static final int ROOT=0x100, LAYOUTS=0x120, ZERO=0x140, ONE=0x180, TWO=0x1c0;
    private static final int LINKS=0x320, ROW=0x340;
    private static void check(boolean ok,String why){ if(!ok)throw new AssertionError(why); }
    private static int pointer(int ofs){return (int)BASE+ofs;}
    private static ByteBuffer fixture(){
        ByteBuffer b=ByteBuffer.allocate(0x800).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(ROOT,pointer(0x110)); b.putInt(ROOT+4,pointer(0x118));
        b.putInt(0x110,pointer(ZERO)); b.putInt(0x114,pointer(ONE)); b.putInt(0x118,pointer(TWO));
        b.putInt(LAYOUTS,pointer(0x220)); b.putInt(LAYOUTS+4,pointer(0x240));
        for(int h:new int[]{ZERO,ONE,TWO}){
            boolean second=h==TWO;
            b.putInt(h,pointer(second?0x240:0x220));
            b.putShort(h+18,(short)(second?2:1));
        }
        for(int p:new int[]{0x220,0x240}){
            b.putInt(p,p==0x220?12:4); b.putInt(p+4,p==0x220?9:3);
            b.putInt(p+8,pointer(0x280)); b.putInt(p+12,pointer(p==0x220?0x500:0x600));
            b.putInt(p+16,pointer(0x420)); b.putInt(p+20,pointer(0x440));
            b.put(p+24,(byte)2); b.put(p+25,(byte)2);
        }
        b.putInt(ZERO+4,pointer(0x300)); b.put(0x300,(byte)1); b.putInt(0x304,pointer(0x380));
        b.putShort(0x384,(short)-1); // An off-map object row can legitimately exist.
        b.putInt(ZERO+8,pointer(0x2a1));
        b.putInt(ONE+12,pointer(LINKS));b.putInt(LINKS,1);b.putInt(LINKS+4,pointer(ROW));
        b.put(ROW,(byte)3);b.putInt(ROW+4,-8);b.put(ROW+8,(byte)1);b.put(ROW+9,(byte)0);
        return b;
    }
    private static List<FireRedMapCatalog.Entry> read(File path, ByteBuffer b)throws IOException{
        Files.write(path.toPath(),b.array());
        try(RandomAccessFile file=new RandomAccessFile(path,"r")){
            return FireRedMapCatalog.indexSchema(file,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1},2);
        }
    }
    private static void rejects(File path,ByteBuffer b,String why)throws IOException{
        try{read(path,b);throw new AssertionError(why);}catch(IOException expected){}
    }
    private static void provenance(File path)throws IOException{
        // Place opaque script root on the final byte: the inspector must not infer a span.
        var maps=read(path,fixture().putInt(ZERO+8,pointer(0x7ff)).put(0x7ff,(byte)0xff));
        var first=maps.get(0).provenance();
        var second=maps.get(1).provenance();
        check(first.contains("Cuadrícula: 0x08000500 · 216 bytes")
                &&first.contains("Patrón de borde: 0x08000280 · 8 bytes"),"exact declared geometry");
        check(first.contains("Cabecera de eventos: 0x08000300 · 20 bytes")
                &&first.contains("Objetos: 0x08000380 · 24 bytes"),"exact event root and records");
        check(first.contains("Raíz de scripts de mapa: 0x080007FF · longitud y contenido desconocidos"),
                "unreadable beyond the final byte, opaque script remains just an address");
        check(first.contains("Tabla de conexiones: ausente")&&second.contains("Tabla de eventos: ausente")
                &&second.contains("Raíz de scripts de mapa: ausente")
                &&second.stream().anyMatch(v->v.startsWith("Cabecera de conexiones (1 registros validados)")),
                "distinguishes absent pointers and separately validated connection structure");
        try{first.clear();throw new AssertionError("provenance is immutable");}
        catch(UnsupportedOperationException expected){}
        read(path,fixture());
        check(maps.get(0).provenance().equals(first),"captured provenance is stable after file replacement");
    }
    private static void mapDirectoryAliases(File path)throws IOException{
        var bytes=fixture().putInt(ROOT+4,pointer(0x110)).putInt(0x114,pointer(ZERO));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(0));
        var rows=nav.mapDirectoryAliases();
        check(rows.size()==2&&rows.get(0).map==maps.get(1)&&rows.get(1).map==maps.get(2)
                &&!rows.get(0).sharesPointerBytes()&&rows.get(1).sharesPointerBytes(),
                "same header can be reached via separate references or shared pointer bytes");
        check(rows.get(0).sourceSlot==BASE+0x110&&rows.get(0).peerSlot==BASE+0x114
                &&rows.get(0).header==BASE+ZERO
                &&rows.get(0).label().contains("Entradas distintas: 0x08000110 y 0x08000114")
                &&rows.get(1).label().contains("Misma entrada física: 0x08000110"),"exact address provenance");
        check(maps.get(2).provenance().containsAll(List.of("Entrada del grupo en el directorio: 0x08000104 · 4 bytes",
                "Entrada del mapa en su grupo: 0x08000110 · 4 bytes",
                "Entrada de disposición en el directorio: 0x08000120 · 4 bytes")),"all three directory slots");
        var peer=nav.inspectMapDirectoryAlias(rows.get(0));
        check(peer.current==maps.get(1)&&peer.back().current==maps.get(0)
                &&peer.mapDirectoryAliases().get(0).peerSlot==BASE+0x110,"back and reverse");
        try{peer.inspectMapDirectoryAlias(rows.get(0));throw new AssertionError("stale alias");}
        catch(IllegalArgumentException expected){}
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),foreign.get(2)),maps.get(0))
                .mapDirectoryAliases().isEmpty(),"different snapshot is not shared storage");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        var ordinary=read(path,fixture());
        check(RomMapNavigation.start(ordinary,ordinary.get(0)).mapDirectoryAliases().isEmpty(),
                "same layout does not mean same map header");
        System.out.println("STUDIO_MAP_DIRECTORY_POINTER_PROVENANCE_AND_ALIAS_OK");
    }

    private static FireRedMapScripts scripts(File file, ByteBuffer b, int map) throws IOException {
        var maps = read(file, b);
        try(var rom = new RandomAccessFile(file, "r")) {
            return FireRedMapCatalog.inspectScriptsSchema(rom, maps.get(map), maps, BASE+ROOT, BASE+LAYOUTS,
                    new int[]{2,1});
        }
    }
    private static ByteBuffer scriptFixture() {
        var b = fixture();
        b.put(0x2a1,(byte)1).putInt(0x2a2,pointer(0x701));
        b.put(0x2a6,(byte)2).putInt(0x2a7,pointer(0x2b3));
        b.put(0x2ab,(byte)4).putInt(0x2ac,pointer(0x2b3));
        b.put(0x2b0,(byte)0);
        b.putShort(0x2b3,(short)0x4041).putShort(0x2b5,(short)0x8000).putInt(0x2b7,pointer(0x705));
        b.putShort(0x2bb,(short)0x4050).putShort(0x2bd,(short)7).putInt(0x2bf,pointer(0x709));
        b.putShort(0x2c3,(short)0);
        b.put(0x701,(byte)0xff).put(0x705,(byte)0xfa).put(0x709,(byte)0xff);
        return b;
    }
    private static void mapScriptCallers(File file)throws IOException{
        var b=scriptFixture().putInt(ONE+8,pointer(0x730)).putInt(TWO+8,pointer(0x730));
        b.put(0x730,(byte)1).putInt(0x731,pointer(0x705)).put(0x735,(byte)0);
        // Both peers share event header storage; exclude the selected map even if its own event matches.
        b.putInt(ONE+4,pointer(0x460)).putInt(TWO+4,pointer(0x460));
        b.put(0x460,(byte)2).put(0x462,(byte)1).put(0x463,(byte)2);
        b.putInt(0x464,pointer(0x480)).putInt(0x46c,pointer(0x4b0)).putInt(0x470,pointer(0x4c0));
        b.putInt(0x390,pointer(0x705)); // Selected normal object, excluded from other maps.
        b.putInt(0x490,pointer(0x705)); // Peer normal object.
        b.put(0x49a,(byte)255).putInt(0x4a8,pointer(0x705)); // Clone union arm, not a pointer field.
        b.putInt(0x4bc,pointer(0x705)); // Coordinate trigger.
        b.put(0x4c5,(byte)7).putInt(0x4c8,pointer(0x705)); // Hidden-item data numerically matches, not an address.
        b.put(0x4d1,(byte)4).putInt(0x4d4,pointer(0x705)); // Known background script.
        var maps=read(file,b);
        try(var rom=new RandomAccessFile(file,"r")){
            var refs=FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(0),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x705));
            check(refs.unreadableDirectories()==0&&refs.maps().size()==2
                    &&refs.maps().get(0).map()==maps.get(1)&&refs.maps().get(1).map()==maps.get(2)
                    &&refs.maps().get(0).destination().references().get(0).recordAddress()==pointer(0x730),
                    "peer maps share a validated target without counting selected or assuming same root");
            check(refs.eventMaps().size()==2&&refs.eventMaps().get(0).map()==maps.get(1)
                    &&refs.eventMaps().get(1).map()==maps.get(2)
                    &&refs.eventMaps().get(0).references().equals(List.of(
                        new FireRedMapCatalog.EventScriptReference("Objetos",0,pointer(0x480),pointer(0x490)),
                        new FireRedMapCatalog.EventScriptReference("Disparadores",0,pointer(0x4b0),pointer(0x4bc)),
                        new FireRedMapCatalog.EventScriptReference("Eventos de fondo",1,pointer(0x4cc),pointer(0x4d4)))),
                    "event arm validation and exact stored field addresses; shared header still lists both maps");
            var firstPeer=maps.get(1);var secondPeer=maps.get(2);
            var fields=refs.pointerFields();
            check(fields.stream().map(FireRedMapCatalog.ScriptPointerField::address).toList().equals(
                    List.of((long)pointer(0x2b7),(long)pointer(0x390),(long)pointer(0x490),
                            (long)pointer(0x4bc),(long)pointer(0x4d4),(long)pointer(0x731)))
                    &&fields.subList(2,6).stream().allMatch(field->field.uses().size()==2
                        &&field.uses().get(0).map()==firstPeer&&field.uses().get(1).map()==secondPeer),
                    "eight map contexts use only four distinct stored pointers");
            check(fields.get(5).uses().get(0).row()==-1
                    &&fields.get(5).uses().get(0).recordAddress()==pointer(0x730)
                    &&fields.get(2).uses().get(0).row()==0,"distinct direct script and event provenance");
            check(fields.get(0).uses().isEmpty()&&fields.get(0).selectedMapUses().size()==2
                    &&fields.get(1).uses().isEmpty()&&fields.get(1).selectedMapUses().size()==1,
                    "retain selected-only fields with their exact contexts");
            var alone=FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(0),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x709));
            check(alone.maps().isEmpty()&&alone.eventMaps().isEmpty()&&alone.pointerFields().size()==1
                    &&alone.pointerFields().get(0).address()==pointer(0x2bf)
                    &&alone.pointerFields().get(0).selectedMapUses().size()==2
                    &&alone.pointerFields().get(0).uses().isEmpty(),
                    "unique destination keeps its current-map physical field when no peers match");

            try{FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(0),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x706));throw new AssertionError("unconfirmed destination");}
            catch(IOException expected){}
        }
        maps=read(file,b.put(0x2a1,(byte)8));
        try(var rom=new RandomAccessFile(file,"r")){
            var refs=FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(0),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x705),true);
            check(refs.selectedDirectoryUnreadable()&&refs.unreadableDirectories()==0&&refs.maps().size()==2
                    &&refs.pointerFields().stream().anyMatch(f->f.address()==pointer(0x390)&&!f.selectedMapUses().isEmpty())
                    &&refs.pointerFields().stream().noneMatch(f->f.address()==pointer(0x2b7)),
                    "bad selected table is reported separately while proven selected event survives");
        }
        b.put(0x2a1,(byte)1);
        maps=read(file,b.put(0x730,(byte)8));
        try(var rom=new RandomAccessFile(file,"r")){
            var refs=FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(0),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x705));
            check(refs.maps().isEmpty()&&refs.eventMaps().size()==2&&refs.unreadableDirectories()==1,
                    "malformed shared directory skipped and counted once");
        }
        maps=read(file,b.putInt(TWO+8,0));
        try(var rom=new RandomAccessFile(file,"r")){
            var refs=FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(0),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x705));
            check(refs.maps().isEmpty()&&refs.eventMaps().size()==2&&refs.unreadableDirectories()==1,
                    "event references remain visible even when a map has no script directory");
            var reverse=FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(2),maps,BASE+ROOT,BASE+LAYOUTS,
                    new int[]{2,1},pointer(0x705),true);
            check(reverse.maps().size()==1&&reverse.maps().get(0).map()==maps.get(0)
                    &&reverse.eventMaps().size()==2&&reverse.eventMaps().get(0).map()==maps.get(0)&&reverse.eventMaps().get(1).map()==maps.get(1)
                    &&reverse.unreadableDirectories()==1&&!reverse.selectedDirectoryUnreadable(),"event-only map can open exact other-map references");
            var sharedCondition=reverse.pointerFields().stream().filter(field->field.address()==pointer(0x2b7))
                    .findFirst().orElseThrow();
            check(sharedCondition.uses().size()==2
                    &&sharedCondition.uses().stream().allMatch(use->use.recordAddress()==pointer(0x2b3))
                    &&sharedCondition.uses().get(0).kind().equals("Por cuadro")
                    &&sharedCondition.uses().get(1).kind().equals("Al llegar por un acceso"),
                    "shared condition pointer has two triggers but one physical field");

            check(reverse.pointerFields().stream()
                    .filter(field->field.address()==pointer(0x490)).findFirst().orElseThrow()
                    .selectedMapUses().get(0).map()==maps.get(2)
                    &&sharedCondition.selectedMapUses().isEmpty(),
                    "reports a physically shared selected event pointer, not other fields with equal value");
            check(reverse.pointerFields().stream().noneMatch(field->field.address()==pointer(0x4c8)),
                    "numeric hidden item field stays outside pointer aliases");

            for(long rejected:new long[]{pointer(0x706),BASE-1,pointer(b.capacity())}){
                try{FireRedMapCatalog.inspectScriptCallersSchema(rom,maps.get(2),maps,BASE+ROOT,BASE+LAYOUTS,
                        new int[]{2,1},rejected,true);throw new AssertionError("unconfirmed event destination");}
                catch(IOException expected){}
            }
        }
        check(java.util.Arrays.equals(b.array(),Files.readAllBytes(file.toPath())),"read only");
        System.out.println("STUDIO_SCRIPT_CALLERS_CROSS_MAP_SHARED_BAD_ROOT_OK");
        System.out.println("STUDIO_SCRIPT_CALLERS_EVENT_ARMS_EXACT_FIELD_AND_DIRECTORY_INDEPENDENCE_OK");
        System.out.println("STUDIO_SCRIPT_CALLERS_SHARED_PHYSICAL_FIELD_PROVENANCE_OK");
    }

    private static void mapScriptDirectories(File path) throws IOException {
        var b = scriptFixture();
        var directory = scripts(path, b, 0);
        check(directory.rootAddress==pointer(0x2a1) && directory.directoryBytes==16 && directory.rows.size()==3,
                "packed odd-address directory, bounded terminator");
        var load = directory.rows.get(0);
        check(load.trigger()==FireRedMapScripts.Trigger.LOAD && load.targetAddress()==pointer(0x701)
                && load.recordAddress()==pointer(0x2a1) && load.conditions().isEmpty(), "plain trigger pointer only");
        var frame = directory.rows.get(1);
        var warp = directory.rows.get(2);
        check(frame.isConditionalTable() && warp.isConditionalTable() && frame.conditions().equals(warp.conditions()),
                "exact shared conditional table, not two independent owners");
        check(frame.conditions().equals(List.of(
                new FireRedMapScripts.Condition(pointer(0x2b3),0x4041,0x8000,pointer(0x705)),
                new FireRedMapScripts.Condition(pointer(0x2bb),0x4050,7,pointer(0x709)))),
                "two raw operands with exact ordered records and opaque script targets");
        var destinations=directory.destinations();
        check(destinations.size()==3 && destinations.get(0).address()==pointer(0x701)
                && destinations.get(0).references().equals(List.of(new FireRedMapScripts.ScriptReference(
                    FireRedMapScripts.Trigger.LOAD,pointer(0x2a1),null)))
                && destinations.get(1).address()==pointer(0x705)
                && destinations.get(1).references().size()==2
                && destinations.get(1).references().get(0).trigger()==FireRedMapScripts.Trigger.FRAME
                && destinations.get(1).references().get(1).trigger()==FireRedMapScripts.Trigger.WARP
                && destinations.get(2).references().get(1).condition().rightOperand()==7,
                "conditional references retain each trigger and group only exact opaque target");
        var directAlias=scripts(path,scriptFixture().putInt(0x2a2,pointer(0x705)),0).destinations();
        check(directAlias.size()==2&&directAlias.get(0).references().size()==3
                &&directAlias.get(0).references().get(0).condition()==null,
                "direct and conditional references can share exactly one target");
        try{destinations.get(1).references().clear();throw new AssertionError("mutable destination list");}
        catch(UnsupportedOperationException expected){}
        System.out.println("STUDIO_MAP_SCRIPT_DESTINATIONS_GROUP_EXACT_REFERENCES_OK");
        check(scripts(path, b, 1).rootAddress==0 && scripts(path,b,1).rows.isEmpty(),"absent directory");
        check(directory.sharedBy.isEmpty(),"unrelated/absent roots are not peers");
        var peerView=scripts(path, b.putInt(ONE+8,pointer(0x2a1)),1);
        check(peerView.rows.equals(directory.rows)
                && peerView.sharedBy.equals(List.of(new FireRedMapScripts.MapReference(0,0))),
                "exact peer root can be inspected and excludes the current map");
        check(scripts(path,b,0).sharedBy.equals(List.of(new FireRedMapScripts.MapReference(0,1))),
                "root sharing is reciprocal across validated headers");
        try { peerView.sharedBy.clear(); throw new AssertionError("peer list was mutable"); }
        catch (UnsupportedOperationException expected) {}
        b.putInt(TWO+8,pointer(0x2a1));
        check(scripts(path,b,0).sharedBy.equals(List.of(new FireRedMapScripts.MapReference(0,1),
                new FireRedMapScripts.MapReference(1,0))),"cross-group reference in catalog order");
        check(peerView.sharedBy.size()==1,"old display keeps its exact snapshot");
        for (var bad : List.of(scriptFixture().put(0x2a6,(byte)1),scriptFixture().put(0x2a6,(byte)8),
                scriptFixture().putInt(0x2a2,pointer(0x500)), // points to map grid
                scriptFixture().putInt(0x2b7,pointer(0x2bc)), // points into own condition table
                scriptFixture().putInt(0x2ac,pointer(0x2bb)), // second conditional root in first table
                scriptFixture().putInt(TWO+8,pointer(0x2aa)), // foreign directory alias inside tag row
                scriptFixture().putInt(0x2a7,pointer(0x7ff)), // truncated sentinel
                scriptFixture().putInt(ZERO+8,pointer(0x280)), // directory overlays border
                scriptFixture().putInt(ZERO+8,pointer(0x7ff)).put(0x7ff,(byte)1))) {
            try { scripts(path,bad,0); throw new AssertionError("unsafe directory accepted"); }
            catch (IOException expected) {}
        }
        var many = ByteBuffer.allocate(0xa00).order(ByteOrder.LITTLE_ENDIAN);
        many.put(scriptFixture().array());
        many.put(0x2ab,(byte)0).putInt(0x2a7,pointer(0x630));
        for(int i=0;i<65;i++) many.putShort(0x630+8*i,(short)1).putInt(0x634+8*i,pointer(0x560));
        try { scripts(path,many,0); throw new AssertionError("too many conditional entries accepted"); }
        catch (IOException expected) { check(expected.getMessage().contains("demasiado larga"),"bounded to 64 conditions"); }
        var before=read(path,scriptFixture());
        var after=read(path,scriptFixture().putInt(ZERO+8,pointer(0x2b3)));
        try(var file=new RandomAccessFile(path,"r")){
            try { FireRedMapCatalog.inspectScriptsSchema(file,before.get(0),after,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1});
                throw new AssertionError("foreign catalog entry accepted"); }
            catch (IOException expected) {}
            try { FireRedMapCatalog.inspectScriptsSchema(file,before.get(0),before,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1});
                throw new AssertionError("changed root was not caught"); }
            catch (IOException expected) {}
        }
        try { FireRedMapCatalog.inspectScripts(path,0,0); throw new AssertionError("public profile admitted synthetic cart"); }
        catch (IOException expected) { check(expected.getMessage().contains("revisión 1"),"exact profile guard"); }
        System.out.println("STUDIO_IMPORTED_MAP_SCRIPT_DIRECTORY_AND_CONDITIONAL_TABLE_GUARDS_OK");
    }

    private static void catalogFilters(File path)throws IOException{
        var all=read(path,fixture());
        var zero=all.get(0);
        var one=all.get(1);
        var two=all.get(2);
        var filters=FireRedMapCatalog.Filter.values();
        check(filters.length==7,"all static categories offered");
        check(FireRedMapCatalog.Filter.ALL.select(all).equals(all),"all maps retain order");
        check(FireRedMapCatalog.Filter.OBJECTS.select(all).equals(List.of(zero)),
            "an off-map object row is still a recorded object");
        check(FireRedMapCatalog.Filter.SCRIPTS.select(all).equals(List.of(zero)),
            "scripts and scene coordinates are separate");
        check(FireRedMapCatalog.Filter.CONNECTIONS.select(all).equals(List.of(one)),
            "connection uses only recorded outgoing data");
        check(FireRedMapCatalog.Filter.WARPS.select(all).isEmpty()
            && FireRedMapCatalog.Filter.COORDINATES.select(all).isEmpty()
            && FireRedMapCatalog.Filter.BACKGROUND.select(all).isEmpty(),
            "objects and connection do not manufacture other event rows");
        var nav=RomMapNavigation.start(all,FireRedMapCatalog.Filter.CONNECTIONS.select(all).get(0));
        check(nav.follow(nav.connections().get(0)).current==two,
            "navigation still reaches unfiltered destination");
        try {
            FireRedMapCatalog.Filter.ALL.select(all).clear();
            throw new AssertionError("filter result must not mutate the catalog");
        }catch(UnsupportedOperationException expected){}
        System.out.println("STUDIO_STATIC_MAP_FILTERS_KEEP_FULL_CATALOG_NAVIGATION_OK");
    }

    private static void borderPattern(File path)throws IOException{
        var fixture=fixture();
        fixture.putShort(0x280,(short)0x1234).putShort(0x282,(short)0xabcd)
               .putShort(0x284,(short)0x03ff).putShort(0x286,(short)0xffff);
        fixture.putInt(0x248,pointer(0x290)).put(0x258,(byte)3).put(0x259,(byte)1);
        fixture.putShort(0x294,(short)0x8180);
        var rows=read(path,fixture);
        var border=rows.get(0).border;
        check(border.width==2&&border.height==2&&border.wordAt(0,0)==0x1234&&border.wordAt(1,0)==0xabcd
                &&border.wordAt(0,1)==0x03ff&&border.wordAt(1,1)==0xffff,"exact unsigned words by row");
        check(rows.get(1).border.wordAt(1,1)==0xffff,"shared layout reads same pattern");
        var other=rows.get(2).border;
        check(other.width==3&&other.height==1&&other.wordAt(2,0)==0x8180,"non-square layout reads separate pattern");
        for(int[] xy:new int[][]{{-1,0},{0,-1},{2,0},{0,2},{Integer.MAX_VALUE,1}}){
            try{border.wordAt(xy[0],xy[1]);throw new AssertionError("out-of-range border coordinates");}
            catch(IndexOutOfBoundsException expected){}
        }
        check(read(path,fixture.putShort(0x280,(short)0)).get(0).border.wordAt(0,0)==0
                &&border.wordAt(0,0)==0x1234,"prior snapshot is immutable");
        rejects(path,fixture.putInt(0x248,pointer(0x7fc)),"truncated non-square border");
        rejects(path,fixture.putInt(0x248,pointer(0x291)),"misaligned border");
        System.out.println("STUDIO_LAYOUT_BORDER_EXACT_WORDS_DIMENSIONS_AND_BOUNDS_OK");
    }

    private static void borderPeers(File path)throws IOException{
        var f=fixture().putInt(0x248,pointer(0x286)).put(0x258,(byte)3).put(0x259,(byte)1);
        var maps=read(path,f);
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(1),maps.get(0)),maps.get(0));
        var peers=nav.borderPeers();
        check(peers.size()==2&&peers.get(0).map==maps.get(1)&&peers.get(1).map==maps.get(2),
                "border peers are ordered and include distinct layouts");
        var exact=peers.get(0);
        check(exact.sameRange&&exact.words==4&&exact.sourceX==0&&exact.sourceY==0
                &&exact.targetX==0&&exact.targetY==0,"exact border range and first coordinates");
        var partial=peers.get(1);
        check(!partial.sameRange&&partial.words==1&&partial.sourceX==1&&partial.sourceY==1
                &&partial.targetX==0&&partial.targetY==0,"partial overlap at actual row coordinates");
        var other=nav.inspectBorderPeer(partial);
        check(other.current==maps.get(2),"can navigate to inspect an indexed peer");
        var reversed=other.borderPeers().get(0);
        check(reversed.sourceX==0&&reversed.sourceY==0&&reversed.targetX==1&&reversed.targetY==1,
                "reverse mapping is shaped by the destination pattern");
        try {other.inspectBorderPeer(partial);throw new AssertionError("stale peer accepted");}
        catch(IllegalArgumentException expected){}
        try {peers.clear();throw new AssertionError("mutable border peer list");}
        catch(UnsupportedOperationException expected){}
        var touching=read(path,f.putInt(0x248,pointer(0x288)));
        check(RomMapNavigation.start(touching,touching.get(0)).borderPeers().size()==1,
                "merely touching ranges and equal words at distinct addresses are not aliases");
        check(RomMapNavigation.start(List.of(maps.get(0),touching.get(1),maps.get(2)),maps.get(0))
                .borderPeers().size()==1,"matching offsets in different snapshots are not aliases");
        var shape=read(path,f.putInt(0x248,pointer(0x280)).put(0x258,(byte)4));
        check(RomMapNavigation.start(shape,shape.get(0)).borderPeers().get(1).sameRange
                &&shape.get(2).border.height!=shape.get(0).border.height,
                "identical range does not require identical row shape");
        System.out.println("STUDIO_LAYOUT_BORDER_STORAGE_ALIASES_NAVIGATION_OK");
    }

    private static void borderTerrainOverlaps(File path)throws IOException{
        // Only the final word of the 12x9 grid overlaps a different layout's border.
        var originalFixture=fixture().putInt(0x248,pointer(0x5d6));
        var original=read(path,originalFixture);
        var nav=RomMapNavigation.start(original,original.get(0));
        var rows=nav.borderTerrainOverlaps();
        check(rows.size()==1,"neither separate same-type spans nor shared layouts add cross-kind rows");
        var row=rows.get(0);
        check(row.map==original.get(2)&&!row.sourceBorder&&row.words==1
                &&row.sourceX==11&&row.sourceY==8&&row.targetX==0&&row.targetY==0,
                "last grid cell maps to first border value");
        var next=nav.inspectBorderTerrainOverlap(row);
        check(next.current==original.get(2),"peer opens structurally rather than following a game connection");
        check(next.borderTerrainOverlaps().size()==2,"border reaches both maps sharing a grid");
        var reverse=next.borderTerrainOverlaps().get(0);
        check(reverse.map==original.get(0)&&reverse.sourceBorder&&reverse.words==1
                &&reverse.sourceX==0&&reverse.sourceY==0&&reverse.targetX==11&&reverse.targetY==8,
                "reverse projects coordinates in their actual shapes");
        try {next.inspectBorderTerrainOverlap(row);throw new AssertionError("stale overlap accepted");}
        catch(IllegalArgumentException expected){}
        try {rows.clear();throw new AssertionError("mutable overlap report");}
        catch(UnsupportedOperationException expected){}
        var adjacent=read(path,originalFixture.putInt(0x248,pointer(0x5d8)));
        check(RomMapNavigation.start(adjacent,adjacent.get(0)).borderTerrainOverlaps().isEmpty(),
                "adjacency without overlap is ignored");
        check(RomMapNavigation.start(List.of(adjacent.get(0),adjacent.get(1),original.get(2)),
                adjacent.get(0)).borderTerrainOverlaps().isEmpty(),"mixed-snapshot overlaps are ignored");
        var same=read(path,fixture().putInt(0x248,pointer(0x60a)));
        var self=RomMapNavigation.start(same,same.get(2));
        var sameRow=self.borderTerrainOverlaps().get(0);
        check(self.borderTerrainOverlaps().size()==1&&sameRow.map==same.get(2)
                &&sameRow.words==4&&sameRow.sourceBorder&&sameRow.targetX==1&&sameRow.targetY==1
                &&self.inspectBorderTerrainOverlap(sameRow)==self,
                "self overlap is visible once and does not reopen the map");
        System.out.println("STUDIO_BORDER_TERRAIN_CROSS_ROLE_STORAGE_ALIASES_OK");
    }

    private static void gridEventOverlaps(File path)throws IOException{
        var f=fixture().putInt(0x304,pointer(0x5d4)).putInt(0x248,pointer(0x5d0));
        var maps=read(path,f);
        var nav=RomMapNavigation.start(maps,maps.get(0));
        var rows=nav.gridEventOverlaps();
        check(rows.size()==3,"self, shared terrain and one distinct border");
        var self=rows.get(0);
        check(self.map==maps.get(0)&&self.sourceGrid&&!self.border&&self.bytes==4
                &&self.firstX==10&&self.firstY==8&&self.lastX==11&&self.lastY==8,
                "partial object row crosses two real terrain cells");
        check(self.label().contains("Objetos · Fila 0")&&nav.inspectGridEventOverlap(self)==nav,
                "self dependency displays the true row without adding navigation history");
        check(rows.get(1).map==maps.get(1)&&!rows.get(1).sourceGrid&&!rows.get(1).border,
                "shared terrain of another map has its own dependency");
        var peer=rows.get(2);
        check(peer.map==maps.get(2)&&!peer.sourceGrid&&peer.border&&peer.bytes==4
                &&peer.firstX==0&&peer.firstY==1&&peer.lastX==1&&peer.lastY==1,
                "same object bytes overlap the other map's border, not its terrain");
        var next=nav.inspectGridEventOverlap(peer);
        var back=next.gridEventOverlaps().get(0);
        check(back.sourceGrid&&back.border&&back.map==maps.get(0)&&back.bytes==peer.bytes,
                "dependency appears in both directions");
        try{next.inspectGridEventOverlap(peer);throw new AssertionError("stale row accepted");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable rows");}
        catch(UnsupportedOperationException expected){}
        var adjacent=read(path,f.putInt(0x304,pointer(0x5d8)));
        check(RomMapNavigation.start(adjacent,adjacent.get(0)).gridEventOverlaps().isEmpty(),
                "adjacent spans do not overlap");
        check(RomMapNavigation.start(List.of(maps.get(0),maps.get(1),adjacent.get(2)),maps.get(0))
                .gridEventOverlaps().size()==2,"identical addresses in foreign snapshots are not related");
        System.out.println("STUDIO_GRID_EVENT_CROSS_ROLE_EXACT_CELLS_ROWS_AND_SNAPSHOT_OK");
    }

    private static void eventStorage(File path)throws IOException{
        var bytes=fixture();
        bytes.put(0x300,(byte)2); // Two object rows [0x380,0x3b0).
        bytes.putInt(ONE+4,pointer(0x3e0));
        bytes.put(0x3e1,(byte)6).putInt(0x3e8,pointer(0x380)); // Same span, different row type.
        bytes.put(0x3e2,(byte)1).putInt(0x3ec,pointer(0x390)); // Crosses the object row boundary.
        bytes.put(0x3e3,(byte)1).putInt(0x3f0,pointer(0x3b0)); // Adjacent, not overlapping.
        bytes.putInt(TWO+4,pointer(0x3c0));
        bytes.putInt(0x3c4,pointer(0x380)); // A zero-count pointer must not be used.
        var maps=read(path,bytes);
        var original=Files.readAllBytes(path.toPath());
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(0),maps.get(1)),maps.get(0));
        var overlap=nav.eventOverlaps();
        check(overlap.size()==2&&overlap.stream().allMatch(o->o.map==maps.get(1)),
                "adjacent ranges and empty arrays cannot create overlaps");
        check(overlap.get(0).sameSpan&&overlap.get(0).bytes==48&&overlap.get(0).label().contains(
                "Objetos · Filas 0–1 → Accesos · Filas 0–5"),"exact byte span despite different row strides");
        check(!overlap.get(1).sameSpan&&overlap.get(1).bytes==16&&overlap.get(1).label().contains(
                "Objetos · Filas 0–1 → Disparadores · Fila 0"),"partial overlap crosses an exact row boundary");
        var destination=nav.inspectEventOverlap(overlap.get(1));
        check(destination.current==maps.get(1)&&destination.back().current==maps.get(0)
                &&nav.connections().isEmpty(),"read-only catalog travel only");
        var local=destination.eventOverlaps().stream().filter(row->row.local).toList();
        check(local.size()==1&&local.get(0).map==maps.get(1)
                &&local.get(0).start==pointer(0x390)&&local.get(0).bytes==16
                &&!local.get(0).sameSpan&&local.get(0).label().contains("Este mapa")
                &&local.get(0).label().contains("Accesos")
                &&local.get(0).label().contains("Disparadores")
                &&destination.inspectEventOverlap(local.get(0))==destination
                &&destination.back().current==maps.get(0),
                "different same-map tables alias once, excluding self-pairs and adjacent arrays");
        try{nav.inspectEventOverlap(local.get(0));throw new AssertionError("stale local link accepted");}
        catch(IllegalArgumentException expected){}
        try{destination.inspectEventOverlap(overlap.get(1));throw new AssertionError("stale link accepted");}
        catch(IllegalArgumentException expected){}
        try{overlap.clear();throw new AssertionError("mutable report");}
        catch(UnsupportedOperationException expected){}
        check(java.util.Arrays.equals(original,Files.readAllBytes(path.toPath())),
                "inspection never changes the original fixture");
        var reread=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),reread.get(1)),maps.get(0)).eventOverlaps().isEmpty(),
                "same addresses across catalog snapshots never alias");
        rejects(path,bytes.putInt(0x3ec,pointer(0x7f8)),"out-of-ROM nonempty array rejected");
        System.out.println("STUDIO_EVENT_STORAGE_EXACT_PARTIAL_ADJACENT_AND_FOREIGN_SNAPSHOT_OK");
    }

    private static void sharedHeaders(File path)throws IOException{
        var bytes=fixture();
        bytes.putInt(TWO+8,pointer(0x2a2)); // Identical first byte at distinct root.
        bytes.putInt(TWO+4,pointer(0x300)); // Same descriptor, not merely overlapping rows.
        bytes.putInt(TWO+12,pointer(LINKS));
        bytes.putInt(ONE+4,pointer(0x2c0)); // Distinct event descriptor, same rows.
        bytes.put(0x2c0,(byte)1).putInt(0x2c4,pointer(0x380));
        bytes.putInt(ZERO+12,pointer(0x2d0)); // Empty connection descriptor.
        bytes.putInt(ONE+8,pointer(0x2d0)); // Cross-type alias to that same descriptor.
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(1),maps.get(0)),maps.get(0));
        var peers=nav.sharedHeaderTargets();
        check(peers.size()==2&&peers.get(0).map==maps.get(1)&&peers.get(1).map==maps.get(2),
                "only exact non-null addresses in stable map order");
        check(peers.get(0).source==RomMapNavigation.HeaderSlot.CONNECTIONS
            &&peers.get(0).target==RomMapNavigation.HeaderSlot.SCRIPTS
            &&peers.get(0).label().contains("distinto tipo"),"cross-type address disclosed without equivalence");
        check(peers.get(1).source==RomMapNavigation.HeaderSlot.EVENTS
            &&peers.get(1).target==RomMapNavigation.HeaderSlot.EVENTS
            &&peers.get(1).label().contains("misma dirección"),"same-type descriptor");
        var visited=nav.inspectHeaderPeer(peers.get(1));
        check(visited.current==maps.get(2)&&visited.back().current==maps.get(0),
                "descriptor inspection is reversible catalog navigation");
        try{visited.inspectHeaderPeer(peers.get(1));throw new AssertionError("stale header link");}
        catch(IllegalArgumentException expected){}
        try{peers.clear();throw new AssertionError("mutable header report");}
        catch(UnsupportedOperationException expected){}
        var otherSnapshot=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),otherSnapshot.get(1),otherSnapshot.get(2)),maps.get(0))
            .sharedHeaderTargets().isEmpty(),"unrelated snapshots never share pointer targets");
        bytes.putInt(ONE+8,pointer(0x2a1));
        var scripts=read(path,bytes);
        var scriptPeers=RomMapNavigation.start(scripts,scripts.get(0)).sharedHeaderTargets();
        check(scriptPeers.size()==2&&scriptPeers.get(0).source==RomMapNavigation.HeaderSlot.SCRIPTS
            &&scriptPeers.get(0).target==RomMapNavigation.HeaderSlot.SCRIPTS,"explicit same script root");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read-only");
        rejects(path,bytes.putInt(ONE+8,pointer(0x800)),"script root must be in-ROM");
        System.out.println("STUDIO_HEADER_TARGET_SHARING_EXACT_CROSS_TYPE_SNAPSHOT_AND_NAVIGATION_OK");
    }

    private static void sharedConnectionLists(File path)throws IOException{
        var bytes=fixture();
        bytes.putInt(ZERO+12,pointer(0x2c0)).putInt(0x2c0,2).putInt(0x2c4,pointer(ROW));
        bytes.putInt(LINKS,2);
        bytes.putInt(TWO+12,pointer(0x2d0)).putInt(0x2d0,1).putInt(0x2d4,pointer(ROW+12));
        bytes.put(ROW+12,(byte)4); // Second record, destination 0:0.
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(1),maps.get(0)),maps.get(0));
        var peers=nav.sharedConnectionLists();
        check(peers.size()==2&&peers.get(0).map==maps.get(1)&&peers.get(0).exact&&peers.get(0).bytes==24
                &&peers.get(1).map==maps.get(2)&&!peers.get(1).exact&&peers.get(1).bytes==12,
                "different descriptors, exact and partial record spans in map order");
        check(nav.sharedHeaderTargets().isEmpty()&&maps.get(0).provenance().contains("Registros de conexión: 0x08000340 · 24 bytes"),
                "record spans independent of header pointers");
        var visited=nav.inspectConnectionListPeer(peers.get(1));
        check(visited.current==maps.get(2)&&visited.back().current==maps.get(0),"read-only inspection and back");
        try{visited.inspectConnectionListPeer(peers.get(1));throw new AssertionError("stale list row");}
        catch(IllegalArgumentException expected){}
        try{peers.clear();throw new AssertionError("mutable list");}catch(UnsupportedOperationException expected){}
        // Duplicate contents elsewhere aren't aliases; empty descriptors claim no rows.
        for(int i=0;i<24;i++)bytes.put(ROW+24+i,bytes.get(ROW+i));
        bytes.putInt(LINKS+4,pointer(ROW+24)).putInt(0x2d0,0).putInt(0x2d4,pointer(0x800));
        var distinct=read(path,bytes);
        check(RomMapNavigation.start(distinct,distinct.get(0)).sharedConnectionLists().isEmpty()
                &&distinct.get(2).provenance().stream().noneMatch(row->row.startsWith("Registros de conexión:")),
                "adjacent identical contents and empty descriptors never share spans");
        check(RomMapNavigation.start(List.of(maps.get(0),distinct.get(1),distinct.get(2)),maps.get(0))
                .sharedConnectionLists().isEmpty(),"no cross-snapshot pointers");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read-only");
        System.out.println("STUDIO_CONNECTION_LIST_SPANS_EXACT_PARTIAL_AND_SNAPSHOT_OK");
    }

    private static void connectionEventOverlaps(File path)throws IOException{
        var bytes=fixture();
        bytes.putInt(LINKS,2).put(ROW+12,(byte)4);
        bytes.putInt(0x304,pointer(ROW+4)); // One object row intersects both connection records.
        bytes.putInt(ONE+4,pointer(0x2e0)).put(0x2e3,(byte)1).putInt(0x2f0,pointer(ROW+12));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(1));
        var rows=nav.connectionEventOverlaps();
        var cross=rows.get(0);
        check(rows.size()==2 && cross.other==maps.get(0) && cross.sourceConnections
                && cross.start==BASE+ROW+4 && cross.end==BASE+ROW+24
                && cross.firstConnection==1 && cross.lastConnection==2
                && cross.label().contains("Objetos"),"partial overlap across maps and two row boundaries");
        var self=rows.get(1);
        check(self.other==maps.get(1) && self.firstConnection==2 && self.lastConnection==2
                && self.end-self.start==12 && nav.inspectConnectionEventOverlap(self)==nav,"self overlap shown once");
        var peer=nav.inspectConnectionEventOverlap(cross);
        var reciprocal=peer.connectionEventOverlaps();
        check(peer.back().current==maps.get(1) && reciprocal.size()==1 && !reciprocal.get(0).sourceConnections
                && reciprocal.get(0).start==cross.start && reciprocal.get(0).end==cross.end,"reciprocal read-only inspection");
        try{peer.inspectConnectionEventOverlap(cross);throw new AssertionError("stale row");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable rows");}catch(UnsupportedOperationException expected){}
        var other=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),other.get(1)),maps.get(0))
                .connectionEventOverlaps().isEmpty(),"foreign snapshot rejected despite identical bytes");
        bytes.putInt(0x304,pointer(ROW+24)).put(0x2e3,(byte)0);
        var adjacent=read(path,bytes);
        check(RomMapNavigation.start(adjacent,adjacent.get(1)).connectionEventOverlaps().isEmpty(),
                "touching ranges and zero rows do not overlap");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_CONNECTION_EVENT_INTERSECTIONS_READ_ONLY_OK");
    }

    private static void connectionGridOverlaps(File path)throws IOException{
        var bytes=fixture();
        bytes.putInt(0x240+8,pointer(ROW+8)).putInt(0x240+12,pointer(ROW+4));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(1));
        var rows=nav.connectionGridOverlaps();
        check(rows.size()==2,"terrain and border overlap separately");
        var ground=rows.get(0);
        var border=rows.get(1);
        check(ground.other==maps.get(2)&&!ground.border&&ground.start==BASE+ROW+4
                &&ground.end==BASE+ROW+12&&ground.firstX==0&&ground.firstY==0
                &&ground.lastX==3&&ground.lastY==0&&ground.firstConnection==1&&ground.lastConnection==1,
                "partial intersection projects to peer terrain shape");
        check(border.other==maps.get(2)&&border.border&&border.start==BASE+ROW+8
                &&border.end==BASE+ROW+12&&border.lastX==1&&border.lastY==0
                &&border.label().contains("Borde"),"border projection uses its own row width");
        var peer=nav.inspectConnectionGridOverlap(ground);
        check(peer.current==maps.get(2)&&peer.back().current==maps.get(1),"read-only peer and back");
        var reverse=peer.connectionGridOverlaps().stream().filter(row->row.other==maps.get(1)
                &&!row.sourceConnections).toList();
        check(reverse.size()==2&&reverse.get(0).start==ground.start&&reverse.get(0).end==ground.end
                &&reverse.get(0).firstX==ground.firstX&&reverse.get(0).lastX==ground.lastX
                &&reverse.get(1).border&&reverse.get(1).start==border.start,
                "terrain and border expose the same alias in the other direction");
        check(peer.inspectConnectionGridOverlap(reverse.get(1)).current==maps.get(1),"open the connection owner");
        try{peer.inspectConnectionGridOverlap(border);throw new AssertionError("stale overlap");}
        catch(IllegalArgumentException expected){}
        var second=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(1),second.get(2)),maps.get(1))
                .connectionGridOverlaps().isEmpty(),"identical bytes from foreign snapshot are excluded");
        bytes.putInt(0x240+8,pointer(ROW+12)).putInt(0x240+12,pointer(ROW+12));
        var adjacent=read(path,bytes);
        check(RomMapNavigation.start(adjacent,adjacent.get(1)).connectionGridOverlaps().isEmpty(),
                "touching ranges do not overlap");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_CONNECTION_GRID_INTERSECTIONS_READ_ONLY_OK");
    }

    private static void mapMetadataOverlaps(File path)throws IOException{
        var bytes=fixture().putInt(0x240+8,pointer(ZERO+24)).putInt(0x240+12,pointer(0x220+20));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(0));
        var rows=nav.mapMetadataOverlaps();
        check(rows.size()==2,"map header and layout report distinct aliases into peer border and terrain");
        var border=rows.get(0); var ground=rows.get(1);
        check(border.other==maps.get(2)&&border.border&&!border.layout&&border.sourceMetadata
                &&border.start==BASE+ZERO+24&&border.end==BASE+ZERO+28
                &&border.firstX==0&&border.firstY==0&&border.lastX==1&&border.lastY==0,
                "partial header tail clips to two border cells");
        check(ground.other==maps.get(2)&&ground.layout&&!ground.border&&ground.sourceMetadata
                &&ground.start==BASE+0x234&&ground.end==BASE+0x23c
                &&ground.firstX==0&&ground.firstY==0&&ground.lastX==3&&ground.lastY==0
                &&ground.label().contains("8 bytes desde 0x08000234"),"exact layout overlap");
        var peer=nav.inspectMapMetadataOverlap(ground);
        check(peer.current==maps.get(2)&&peer.back().current==maps.get(0),"read-only peer and back");
        var reverse=peer.mapMetadataOverlaps().stream().filter(r->r.other==maps.get(0)&&!r.sourceMetadata).toList();
        check(reverse.size()==2&&reverse.get(1).start==ground.start&&reverse.get(1).end==ground.end
                &&reverse.get(0).border&&reverse.get(0).start==border.start,"reverse exposes identical ranges");
        try{peer.inspectMapMetadataOverlap(ground);throw new AssertionError("stale overlap");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable report");}
        catch(UnsupportedOperationException expected){}
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),foreign.get(2)),maps.get(0))
                .mapMetadataOverlaps().isEmpty(),"foreign catalog bytes cannot alias");
        bytes.putInt(0x240+8,pointer(ZERO+28)).putInt(0x240+12,pointer(0x220+28));
        var adjacent=read(path,bytes);
        check(RomMapNavigation.start(adjacent,adjacent.get(0)).mapMetadataOverlaps().isEmpty(),
                "intervals touching the selected records do not overlap");
        bytes=fixture().putInt(0x220+8,pointer(ZERO+24));
        var own=read(path,bytes);
        var ownNav=RomMapNavigation.start(own,own.get(0));
        var self=ownNav.mapMetadataOverlaps().stream().filter(r->r.other==own.get(0)).toList();
        check(self.size()==1&&ownNav.inspectMapMetadataOverlap(self.get(0))==ownNav,"self alias once, no navigation");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_MAP_METADATA_GRID_INTERSECTIONS_READ_ONLY_OK");
    }

    private static void connectionEventDescriptors(File path)throws IOException{
        var bytes=fixture().putInt(TWO+4,pointer(0x460)).putInt(ONE+12,pointer(0x470));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(1));
        var exact=nav.connectionEventOverlaps();
        check(exact.size()==1,"empty descriptors still occupy known bytes");
        var row=exact.get(0);
        check(row.other==maps.get(2)&&row.sourceConnections&&row.connectionDescriptor&&row.eventDescriptor
                &&row.start==BASE+0x470&&row.end==BASE+0x474&&row.firstConnection==0&&row.lastConnection==0
                &&row.label().contains("Cabecera de conexiones · Cabecera de eventos · 4 bytes desde 0x08000470"),
                "exact descriptor boundaries and no phantom row");
        var peer=nav.inspectConnectionEventOverlap(row);
        var reverse=peer.connectionEventOverlaps().get(0);
        check(peer.back().current==maps.get(1)&&!reverse.sourceConnections&&reverse.start==row.start
                &&reverse.end==row.end&&reverse.other==maps.get(1),"reverse descriptor provenance");
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(1),foreign.get(2)),maps.get(1))
                .connectionEventOverlaps().isEmpty(),"identical bytes in foreign snapshots excluded");
        var adjacent=read(path,bytes.putInt(ONE+12,pointer(0x474)));
        check(RomMapNavigation.start(adjacent,adjacent.get(1)).connectionEventOverlaps().isEmpty(),
                "touching descriptors do not share bytes");

        var mixed=fixture().putInt(TWO+4,pointer(0x460)).putInt(LINKS+4,pointer(0x464))
                .put(0x464,(byte)3)
                .putInt(ZERO+4,pointer(0x2e0)).put(0x2e0,(byte)1).putInt(0x2e4,pointer(LINKS));
        var indexed=read(path,mixed);
        var result=RomMapNavigation.start(indexed,indexed.get(1)).connectionEventOverlaps();
        check(result.size()==2&&result.get(0).connectionDescriptor&&!result.get(0).eventDescriptor
                &&result.get(0).start==BASE+LINKS&&result.get(0).end==BASE+LINKS+8
                &&!result.get(1).connectionDescriptor&&result.get(1).eventDescriptor
                &&result.get(1).start==BASE+0x464&&result.get(1).end==BASE+0x470
                &&result.get(1).firstConnection==1&&result.get(1).lastConnection==1,
                "both mixed descriptor/row directions are reported once");
        check(java.util.Arrays.equals(mixed.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_CONNECTION_EVENT_DESCRIPTOR_INTERSECTIONS_READ_ONLY_OK");
    }

    private static void metadataConnectionOverlaps(File path)throws IOException{
        var bytes=fixture().putInt(TWO+12,pointer(ZERO+24));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(0));
        var rows=nav.metadataConnectionOverlaps();
        check(rows.size()==1,"empty but validated connection descriptor, not phantom rows");
        var descriptor=rows.get(0);
        check(descriptor.other==maps.get(2)&&!descriptor.layout&&descriptor.descriptor&&descriptor.sourceMetadata
                &&descriptor.start==BASE+ZERO+24&&descriptor.end==BASE+ZERO+28
                &&descriptor.firstConnection==0&&descriptor.lastConnection==0
                &&descriptor.label().contains("4 bytes desde 0x08000158"),"exact header/descriptor bytes");
        var peer=nav.inspectMetadataConnectionOverlap(descriptor);
        var reverse=peer.metadataConnectionOverlaps();
        check(peer.current==maps.get(2)&&peer.back().current==maps.get(0)&&reverse.size()==1
                &&!reverse.get(0).sourceMetadata&&reverse.get(0).start==descriptor.start
                &&reverse.get(0).end==descriptor.end,"reciprocal and back");
        try{peer.inspectMetadataConnectionOverlap(descriptor);throw new AssertionError("stale row");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable rows");}catch(UnsupportedOperationException expected){}
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),foreign.get(2)),maps.get(0))
                .metadataConnectionOverlaps().isEmpty(),"exclude another snapshot");
        bytes.putInt(TWO+12,pointer(ZERO+28));
        var adjacent=read(path,bytes);
        check(RomMapNavigation.start(adjacent,adjacent.get(0)).metadataConnectionOverlaps().isEmpty(),"touching only");
        bytes=fixture().putInt(LINKS+4,pointer(0x258));
        var actual=read(path,bytes);
        var layoutNav=RomMapNavigation.start(actual,actual.get(2));
        var connection=layoutNav.metadataConnectionOverlaps().get(0);
        check(layoutNav.metadataConnectionOverlaps().size()==1&&connection.other==actual.get(1)
                &&connection.layout&&!connection.descriptor&&connection.sourceMetadata
                &&connection.start==BASE+0x258&&connection.end==BASE+0x25c
                &&connection.firstConnection==1&&connection.lastConnection==1,"layout tail intersects connection row");
        bytes=fixture().putInt(ZERO+12,pointer(ZERO+24));
        var own=read(path,bytes); var ownNav=RomMapNavigation.start(own,own.get(0));
        var ownRows=ownNav.metadataConnectionOverlaps();
        check(ownRows.size()==1&&ownNav.inspectMetadataConnectionOverlap(ownRows.get(0))==ownNav,"self once");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_MAP_METADATA_CONNECTION_INTERSECTIONS_READ_ONLY_OK");
    }

    private static void metadataEventOverlaps(File path)throws IOException{
        var bytes=fixture().putInt(TWO+4,pointer(0x2e0))
                .put(0x2e0,(byte)1).put(0x2e2,(byte)1)
                .putInt(0x2e4,pointer(ZERO+24)).putInt(0x2ec,pointer(0x234));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(0));
        var rows=nav.metadataEventOverlaps();
        check(rows.size()==2,"separate header and layout aliases");
        var header=rows.get(0); var layout=rows.get(1);
        check(header.other==maps.get(2)&&!header.layout&&header.sourceMetadata
                &&header.start==BASE+ZERO+24&&header.end==BASE+ZERO+28
                &&header.firstRow==0&&header.lastRow==0&&header.label().contains("Objetos · Fila 0"),
                "exact header-tail overlap with object row");
        check(layout.other==maps.get(2)&&layout.layout&&layout.sourceMetadata
                &&layout.start==BASE+0x234&&layout.end==BASE+0x23c
                &&layout.label().contains("Disparadores · Fila 0 · 8 bytes desde 0x08000234"),
                "exact layout-tail overlap with trigger row");
        var peer=nav.inspectMetadataEventOverlap(layout);
        var reverse=peer.metadataEventOverlaps().stream()
                .filter(r->r.other==maps.get(0)&&!r.sourceMetadata).toList();
        check(peer.current==maps.get(2)&&peer.back().current==maps.get(0)
                &&reverse.size()==2&&reverse.get(0).start==header.start&&reverse.get(1).end==layout.end,
                "reciprocal rows preserve bounds and history");
        try{peer.inspectMetadataEventOverlap(layout);throw new AssertionError("stale row");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable rows");}catch(UnsupportedOperationException expected){}
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),foreign.get(2)),maps.get(0))
                .metadataEventOverlaps().isEmpty(),"identical bytes in another catalog are not shared storage");
        bytes.putInt(0x2e4,pointer(ZERO+28)).putInt(0x2ec,pointer(0x23c));
        var adjacent=read(path,bytes);
        check(RomMapNavigation.start(adjacent,adjacent.get(0)).metadataEventOverlaps().isEmpty(),"adjacent spans");
        bytes=fixture().putInt(0x304,pointer(ZERO+24));
        var own=read(path,bytes); var ownNav=RomMapNavigation.start(own,own.get(0));
        var ownRows=ownNav.metadataEventOverlaps();
        check(ownRows.size()==1&&ownNav.inspectMetadataEventOverlap(ownRows.get(0))==ownNav,"self once, no navigation");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_MAP_METADATA_EVENT_INTERSECTIONS_READ_ONLY_OK");
    }

    private static void metadataEventDescriptorOverlaps(File path)throws IOException{
        var bytes=fixture().putInt(TWO+4,pointer(ZERO+24));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(0));
        var rows=nav.metadataEventOverlaps();
        check(rows.size()==1,"empty validated event descriptor must still be listed");
        var row=rows.get(0);
        check(row.other==maps.get(2)&&!row.layout&&row.sourceMetadata&&row.descriptor
                &&row.start==BASE+ZERO+24&&row.end==BASE+ZERO+28
                &&row.firstRow==-1&&row.lastRow==-1
                &&row.label().contains("Cabecera de eventos · 4 bytes desde 0x08000158"),
                "event descriptor has exact provenance without phantom event rows");
        var peer=nav.inspectMetadataEventOverlap(row);
        check(peer.current==maps.get(2)&&peer.back().current==nav.current&&peer.metadataEventOverlaps().size()==1,
                "both maps can inspect the same bytes and return");
        var reverse=peer.metadataEventOverlaps().get(0);
        check(reverse.other==maps.get(0)&&reverse.descriptor&&!reverse.sourceMetadata
                &&reverse.start==row.start&&reverse.end==row.end,"reverse descriptor provenance");
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),foreign.get(2)),maps.get(0))
                .metadataEventOverlaps().isEmpty(),"identical bytes in a different snapshot");
        bytes.putInt(TWO+4,pointer(ZERO+28));
        var adjacent=read(path,bytes);
        check(RomMapNavigation.start(adjacent,adjacent.get(0)).metadataEventOverlaps().isEmpty(),"adjacent not shared");
        var mixed=fixture().putInt(TWO+4,pointer(ZERO+24))
                .put(ZERO+24,(byte)1).putInt(ZERO+28,pointer(0x234));
        var both=read(path,mixed);
        var overlaps=RomMapNavigation.start(both,both.get(0)).metadataEventOverlaps();
        check(overlaps.size()==2&&overlaps.get(0).descriptor&&overlaps.get(1).layout
                &&!overlaps.get(1).descriptor&&overlaps.get(1).firstRow==0
                &&overlaps.get(1).start==BASE+0x234&&overlaps.get(1).end==BASE+0x23c,
                "descriptor and referenced row remain distinct even for the same peer");
        bytes=fixture().putInt(ZERO+4,pointer(ZERO+24));
        var local=read(path,bytes);
        var same=RomMapNavigation.start(local,local.get(0));
        var localRows=same.metadataEventOverlaps();
        check(localRows.size()==1&&same.inspectMetadataEventOverlap(localRows.get(0))==same,
                "local descriptor appears once and stays on the same map");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_MAP_METADATA_EVENT_DESCRIPTOR_READ_ONLY_OK");
    }

    private static void tilesetMetadataOverlaps(File path)throws IOException{
        var bytes=fixture().putInt(0x240+16,pointer(ZERO+24)).putInt(0x240+20,pointer(ZERO+24));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(2));
        var rows=nav.tilesetMetadataOverlaps();
        check(rows.size()==1,"shared primary/secondary graphics header yields one map-header overlap");
        var row=rows.get(0);
        check(row.other==maps.get(0)&&!row.layout&&row.sourceTileset&&row.roles==3
                &&row.start==BASE+ZERO+24&&row.end==BASE+ZERO+28
                &&row.label().contains("Cabecera de mapa · 4 bytes desde 0x08000158"),"exact role and map bytes");
        var peer=nav.inspectTilesetMetadataOverlap(row);
        var reverse=peer.tilesetMetadataOverlaps();
        check(peer.current==maps.get(0)&&peer.back().current==nav.current&&reverse.size()==1
                &&!reverse.get(0).sourceTileset&&reverse.get(0).other==maps.get(2)
                &&reverse.get(0).start==row.start&&reverse.get(0).end==row.end,"reverse and history");
        try{peer.inspectTilesetMetadataOverlap(row);throw new AssertionError("stale overlap");}
        catch(IllegalArgumentException expected){}
        var foreign=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(2),foreign.get(0)),maps.get(2))
                .tilesetMetadataOverlaps().isEmpty(),"exclude same ROM offsets from a distinct snapshot");
        var adjacent=read(path,fixture().putInt(0x240+16,pointer(ZERO+28)));
        check(RomMapNavigation.start(adjacent,adjacent.get(2)).tilesetMetadataOverlaps().isEmpty(),
                "adjacent intervals are not shared");
        bytes=fixture().putInt(0x240+20,pointer(0x258));
        var self=read(path,bytes); var own=RomMapNavigation.start(self,self.get(2));
        var local=own.tilesetMetadataOverlaps();
        check(local.size()==1&&local.get(0).other==self.get(2)&&local.get(0).layout&&local.get(0).roles==2
                &&local.get(0).start==BASE+0x258&&local.get(0).end==BASE+0x25c
                &&own.inspectTilesetMetadataOverlap(local.get(0))==own,"secondary graphics overlaps its layout tail once");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        System.out.println("STUDIO_MAP_TILESET_METADATA_EXACT_READ_ONLY_OK");
    }

    private static void tilesetReferences(File path)throws IOException{
        var crossed=fixture().putInt(0x240+16,pointer(0x440)).putInt(0x240+20,pointer(0x480));
        var maps=read(path,crossed);
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(0),maps.get(1)),maps.get(0));
        var uses=nav.tilesetUses();
        check(uses.size()==2&&uses.get(0).label().equals("Principal · Otros mapas: 1")
                &&uses.get(1).label().equals("Secundario · Otros mapas: 2"),"split exact records, not image identity");
        var first=uses.get(0).peers.get(0);
        var cross=uses.get(1).peers.get(1);
        check(first.map==maps.get(1)&&first.label().endsWith("Principal")
                &&uses.get(1).peers.get(0).label().endsWith("Secundario")
                &&cross.map==maps.get(2)&&cross.label().endsWith("Principal"),
                "stable map-ID sort and cross-role shared definition");
        check(nav.layoutPeers().size()==1,"tileset may be shared even when grid is not");
        var moved=nav.inspectTilesetPeer(cross);
        check(moved.current==maps.get(2)&&moved.back().current==maps.get(0)&&nav.connections().isEmpty(),
                "catalog navigation retains history without inventing a connection");
        try{moved.inspectTilesetPeer(cross);throw new AssertionError("stale peer used");}
        catch(IllegalArgumentException expected){}
        try{uses.get(0).peers.clear();throw new AssertionError("mutable peers");}
        catch(UnsupportedOperationException expected){}
        var duplicate=read(path,fixture().putInt(0x220+20,pointer(0x420)).putInt(0x240+16,pointer(0x420))
                .putInt(0x240+20,pointer(0x420)));
        var roles=RomMapNavigation.start(duplicate,duplicate.get(0)).tilesetUses();
        check(roles.size()==1&&roles.get(0).label().equals("Principal y secundario · Otros mapas: 2")
                &&roles.get(0).peers.get(1).label().endsWith("Principal y secundario"),
                "same physical record in both roles not double-counted");
        var foreign=RomMapNavigation.start(List.of(maps.get(0),duplicate.get(2)),maps.get(0));
        check(foreign.tilesetUses().stream().allMatch(use->use.peers.isEmpty()),
                "same numeric pointer from a foreign snapshot proves nothing");
        rejects(path,fixture().putInt(0x240+16,pointer(0x7f8)),"tileset record spills beyond file");
        System.out.println("STUDIO_MAP_TILESET_RECORDS_DISTINGUISH_GRID_ROLES_AND_FOREIGN_SNAPSHOTS_OK");
    }

    private static void partialTilesetHeaders(File path)throws IOException{
        var bytes=fixture().putInt(0x240+16,pointer(0x42c)).putInt(0x240+20,pointer(0x438));
        var maps=read(path,bytes);
        var start=RomMapNavigation.start(List.of(maps.get(2),maps.get(0),maps.get(1)),maps.get(0));
        var rows=start.tilesetHeaderOverlaps();
        check(rows.size()==3&&rows.stream().allMatch(row->row.map==maps.get(2)),
                "cross-map partial header pairs only, no exact share or adjacent pair");
        var first=rows.get(0); var middle=rows.get(1); var last=rows.get(2);
        check(first.bytes==12&&first.start==0x0800042c&&first.sourceHeader==0x08000420
                &&first.targetHeader==0x0800042c&&first.sourceRoles==1&&first.targetRoles==1
                &&middle.bytes==4&&middle.start==0x08000440&&middle.sourceRoles==2&&middle.targetRoles==1
                &&last.bytes==16&&last.start==0x08000440&&last.sourceRoles==2&&last.targetRoles==2,
                "every span, role and position is exact");
        check(first.label().contains("0x0800042C")&&first.label().contains("12 bytes")
                &&first.label().contains("0x08000420"),"explicit provenance");
        var peer=start.inspectTilesetHeaderOverlap(first);
        check(peer.current==maps.get(2)&&peer.back().current==maps.get(0)&&start.connections().isEmpty(),
                "inspection navigates without inventing a connection");
        check(peer.tilesetHeaderOverlaps().stream().anyMatch(row->row.map==maps.get(0)
                &&row.sourceHeader==first.targetHeader&&row.targetHeader==first.sourceHeader
                &&row.start==first.start&&row.bytes==first.bytes),"reverse intersection stays exact");
        try{peer.inspectTilesetHeaderOverlap(first);throw new AssertionError("stale overlap");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable overlaps");}
        catch(UnsupportedOperationException expected){}
        check(start.tilesetUses().stream().allMatch(use->use.peers.size()==1),
                "exact shared headers remain separate");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read only");
        var merged=read(path,bytes.putInt(0x220+20,pointer(0x420)).putInt(0x240+20,pointer(0x42c)));
        var mergedStart=RomMapNavigation.start(merged,merged.get(0));
        var mergedRows=mergedStart.tilesetHeaderOverlaps();
        check(mergedRows.size()==1&&mergedRows.get(0).sourceRoles==3
                &&mergedRows.get(0).targetRoles==3&&mergedRows.get(0).bytes==12,
                "a physically identical pair of declarations coalesces its roles");
        check(RomMapNavigation.start(List.of(maps.get(0),merged.get(2)),maps.get(0))
                .tilesetHeaderOverlaps().isEmpty(),"foreign snapshot cannot alias");
        System.out.println("STUDIO_MAP_TILESET_PARTIAL_HEADER_PROVENANCE_READ_ONLY_OK");
    }

    private static void tilesetTerrainAliases(File path)throws IOException{
        var bytes=fixture().putInt(0x220+20,pointer(0x420))
                .putInt(0x240+8,pointer(0x434)).putInt(0x240+12,pointer(0x428));
        var maps=read(path,bytes);
        var start=RomMapNavigation.start(List.of(maps.get(2),maps.get(0)),maps.get(0));
        var rows=start.tilesetTerrainOverlaps();
        check(rows.size()==2,"two kinds of overlap, not double-counted for shared roles");
        var grid=rows.get(0); var border=rows.get(1);
        check(grid.map==maps.get(2)&&grid.sourceHeader&&!grid.border&&grid.roles==3
                &&grid.start==BASE+0x428&&grid.bytes==16&&grid.firstX==0&&grid.firstY==0
                &&grid.lastX==3&&grid.lastY==1,"exact grid intersection and its row crossing");
        check(border.map==grid.map&&border.sourceHeader&&border.border&&border.roles==3
                &&border.start==BASE+0x434&&border.bytes==4&&border.lastX==1&&border.lastY==0
                &&border.label().contains("Principal y secundario"),"exact border intersection");
        var next=start.inspectTilesetTerrainOverlap(grid);
        check(next.current==maps.get(2)&&next.back().current==maps.get(0),"inspect then back");
        check(next.tilesetTerrainOverlaps().stream().anyMatch(row->row.map==maps.get(0)
                &&!row.sourceHeader&&row.start==grid.start&&row.bytes==grid.bytes),"reverse provenance");
        try{next.inspectTilesetTerrainOverlap(grid);throw new AssertionError("stale overlap");}
        catch(IllegalArgumentException expected){}
        try{rows.clear();throw new AssertionError("mutable overlaps");}
        catch(UnsupportedOperationException expected){}
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"read-only import");
        var other=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),other.get(2)),maps.get(0))
                .tilesetTerrainOverlaps().isEmpty(),"foreign snapshot cannot alias");
        var self=read(path,bytes.putInt(0x220+8,pointer(0x434)));
        var local=RomMapNavigation.start(List.of(self.get(0)),self.get(0));
        check(local.tilesetTerrainOverlaps().size()==1
                &&local.inspectTilesetTerrainOverlap(local.tilesetTerrainOverlaps().get(0))==local,
                "self intersection displayed once without navigating");
        var adjacent=read(path,bytes.putInt(0x220+8,pointer(0x438)));
        check(RomMapNavigation.start(List.of(adjacent.get(0)),adjacent.get(0))
                .tilesetTerrainOverlaps().isEmpty(),"adjacent ranges do not overlap");
        System.out.println("STUDIO_MAP_TILESET_TERRAIN_AND_BORDER_BYTE_ALIASES_READ_ONLY_OK");
    }

    private static void tilesetEventAliases(File path)throws IOException{
        var bytes=fixture().putInt(0x220+20,pointer(0x420))
                .putInt(TWO+4,pointer(0x2e0)).put(0x2e0,(byte)1)
                .putInt(0x2e4,pointer(0x428));
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(0)),maps.get(0));
        var rows=nav.tilesetEventOverlaps();
        check(rows.size()==1,"same physical header in two roles not double-counted");
        var row=rows.get(0);
        check(row.other==maps.get(2)&&row.sourceHeader&&row.roles==3
                &&row.start==BASE+0x428&&row.end==BASE+0x438
                &&row.label().contains("Objetos · Fila 0")
                &&row.label().contains("16 bytes desde 0x08000428"),"exact remote graphics/event overlap");
        var peer=nav.inspectTilesetEventOverlap(row);
        check(peer.current==maps.get(2)&&peer.back().current==maps.get(0)
                &&peer.tilesetEventOverlaps().stream().anyMatch(reverse->reverse.other==maps.get(0)
                  &&!reverse.sourceHeader&&reverse.start==row.start&&reverse.end==row.end), "reverse byte provenance");
        try{peer.inspectTilesetEventOverlap(row);throw new AssertionError("stale overlap");}
        catch(IllegalArgumentException expected){}
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"ROM unchanged");
        var other=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),other.get(2)),maps.get(0))
                .tilesetEventOverlaps().isEmpty(),"identical bytes in foreign snapshot do not count");
        var self=read(path,bytes.putInt(0x304,pointer(0x420)));
        var local=RomMapNavigation.start(List.of(self.get(0)),self.get(0));
        check(local.tilesetEventOverlaps().size()==1
                &&local.inspectTilesetEventOverlap(local.tilesetEventOverlaps().get(0))==local,
                "self overlap once without navigation");
        var adjacent=read(path,bytes.putInt(0x304,pointer(0x438)));
        check(RomMapNavigation.start(List.of(adjacent.get(0)),adjacent.get(0))
                .tilesetEventOverlaps().isEmpty(),"adjacent intervals do not share bytes");
        System.out.println("STUDIO_MAP_TILESET_AND_EVENT_BYTE_ALIASES_READ_ONLY_OK");
    }

    private static void tilesetConnectionAliases(File path)throws IOException{
        var bytes=fixture().putInt(0x220+20,pointer(0x420))
                .putInt(TWO+12,pointer(0x434));
        var maps=read(path,bytes);
        var subset=List.of(maps.get(2),maps.get(0));
        var nav=RomMapNavigation.start(subset,maps.get(0));
        var rows=nav.tilesetConnectionOverlaps();
        check(rows.size()==1,"double graphics role does not duplicate empty descriptor");
        var hit=rows.get(0);
        check(hit.other==maps.get(2)&&hit.sourceHeader&&hit.descriptor&&hit.roles==3
                &&hit.start==BASE+0x434&&hit.end==BASE+0x438
                &&hit.firstRow==0&&hit.lastRow==0
                &&hit.label().contains("4 bytes desde 0x08000434"),"exact empty descriptor overlap");
        var peer=nav.inspectTilesetConnectionOverlap(hit);
        var reverse=peer.tilesetConnectionOverlaps();
        check(peer.back().current==maps.get(0)&&reverse.stream().anyMatch(r->r.other==maps.get(0)
                &&!r.sourceHeader&&r.start==hit.start&&r.end==hit.end),"reverse provenance with history");
        try{peer.inspectTilesetConnectionOverlap(hit);throw new AssertionError("stale row");}
        catch(IllegalArgumentException expected){}
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(path.toPath())),"ROM unchanged");
        var fresh=read(path,bytes);
        check(RomMapNavigation.start(List.of(maps.get(0),fresh.get(2)),maps.get(0))
                .tilesetConnectionOverlaps().isEmpty(),"foreign snapshots cannot alias");
        var self=read(path,bytes.putInt(TWO+12,0).putInt(ZERO+12,pointer(0x434)));
        var local=RomMapNavigation.start(List.of(self.get(0)),self.get(0));
        var own=local.tilesetConnectionOverlaps();
        check(own.size()==1&&local.inspectTilesetConnectionOverlap(own.get(0))==local,"local overlap once");
        var adjacent=read(path,bytes.putInt(ZERO+12,pointer(0x438)));
        check(RomMapNavigation.start(List.of(adjacent.get(0)),adjacent.get(0))
                .tilesetConnectionOverlaps().isEmpty(),"touching ranges never share bytes");

        var withRows=fixture().putInt(LINKS,3).putInt(LINKS+4,pointer(0x410));
        for(int at:new int[]{0x410,0x41c,0x428}) withRows.put(at,(byte)1);
        var indexed=read(path,withRows);
        var table=RomMapNavigation.start(indexed,indexed.get(2)).tilesetConnectionOverlaps();
        check(table.size()==1&&!table.get(0).descriptor&&table.get(0).roles==1
                &&table.get(0).start==BASE+0x420&&table.get(0).end==BASE+0x434
                &&table.get(0).firstRow==2&&table.get(0).lastRow==3,"partial row to exact end");
        System.out.println("STUDIO_MAP_TILESET_CONNECTION_BYTE_ALIASES_READ_ONLY_OK");
    }

    private static void directMapLookup(File path) throws IOException {
        var maps=read(path,fixture());
        check(RomMapId.parse(" 001 ")==1&&RomMapId.parse("0")==0&&RomMapId.parse("255")==255,
                "trimmed decimal byte IDs preserve exact values");
        for(String bad:new String[]{null,"","256","0001","+1","-1","1 0","1.0","０","2:1","9999"})
            check(RomMapId.parse(bad)==-1,"malformed, out-of-byte and overlong IDs must not truncate");
        var found=RomMapId.find(List.of(maps.get(2),maps.get(1),maps.get(0)),0,1);
        check(found==maps.get(1)&&RomMapNavigation.start(maps,found).current==found
                &&RomMapId.find(maps,1,0)==maps.get(2),"group and map are both required; open exact indexed row");
        check(RomMapId.find(maps,1,1)==null&&RomMapId.find(maps,256,0)==null
                &&RomMapId.find(maps,0,-1)==null&&RomMapId.find(maps.subList(0,2),1,0)==null,
                "not-found, wrapped, stale subset and swapped pair never open another map");
        System.out.println("STUDIO_MAP_ID_LOOKUP_EXACT_PAIR_BOUNDED_DECIMAL_AND_NOT_FOUND_OK");
    }

    private static void navigation(File path) throws IOException {
        var oneWay = read(path,fixture());
        var first = RomMapNavigation.start(oneWay,oneWay.get(1));
        check(first.back()==null&&first.connections().size()==1,"first map and one outgoing edge");
        var edge=first.connections().get(0);
        check(edge.target==oneWay.get(2)&&edge.direction==3&&edge.displacement==-8,"signed directed link only");
        check(edge.label().contains(edge.target.label())&&edge.label().contains("Oeste · Desplazamiento -8\nSin solape de bordes"),"destination row");
        var target=first.follow(edge);
        check(target.current==oneWay.get(2)&&target.connections().isEmpty(),"do not infer reverse connections");
        check(target.back().current==first.current&&target.back().back()==null,"return after a one-way trip");
        try{target.follow(edge);throw new AssertionError("stale connection changed the active map");}
        catch(IllegalArgumentException expected){}
        var missing=RomMapNavigation.start(oneWay.subList(0,2),oneWay.get(1));
        check(missing.connections().isEmpty(),"do not offer destinations missing from the snapshot");

        ByteBuffer loopBytes=fixture().putInt(TWO+12,pointer(0x360));
        loopBytes.putInt(0x360,1).putInt(0x364,pointer(0x368)).put(0x368,(byte)4).put(0x371,(byte)1);
        var loop=read(path,loopBytes);
        var step=RomMapNavigation.start(loop,loop.get(1));
        for(int i=0;i<48;i++)step=step.follow(step.connections().get(0));
        int backSteps=0;
        while(step.back()!=null){step=step.back();backSteps++;}
        check(backSteps==32,"bounded cyclic history");
        var selfBytes=fixture().put(ROW+8,(byte)0).put(ROW+9,(byte)1);
        var selfRows=read(path,selfBytes);
        var self=RomMapNavigation.start(selfRows,selfRows.get(1));
        check(self.follow(self.connections().get(0))==self&&self.back()==null,"self link does not grow the trail");
        System.out.println("STUDIO_MAP_DIRECTED_NAVIGATION_VALID_IDS_BACK_AND_HISTORY_LIMIT_OK");
    }

    private static void connectionReferences(File path)throws IOException{
        var bytes=fixture().putInt(LINKS,6).putInt(LINKS+4,pointer(0x660));
        int[] directions={1,1,2,1,5,1};
        int[] offsets={-1,1,1,Integer.MIN_VALUE,Integer.MAX_VALUE,3};
        for(int i=0;i<directions.length;i++){
            int row=0x660+i*12;
            bytes.put(row,(byte)directions[i]).putInt(row+4,offsets[i]).put(row+8,(byte)1);
        }
        var maps=read(path,bytes);
        var nav=RomMapNavigation.start(maps,maps.get(1));
        var rows=nav.connectionReferences();
        check(rows.size()==6&&rows.get(0).slot==0&&rows.get(5).slot==5
                &&rows.stream().allMatch(r->r.group==1&&r.map==0),"keep recorded order and literal destination");
        var a=rows.get(0);
        var b=rows.get(1);
        check(a.recordStart==Integer.toUnsignedLong(pointer(0x660))
                &&rows.get(5).recordStart==Integer.toUnsignedLong(pointer(0x69C))
                &&a.label().startsWith("Fila 1 · 12 bytes desde 0x08000660"),
                "report the exact GBA address of the validated record");
        check(a.geometry==RomMapNavigation.ConnectionGeometry.LATERAL_OVERLAP
                &&a.sourceBorder().left==0&&a.sourceBorder().right==2&&a.sourceBorder().top==8
                &&a.targetBorder().left==1&&a.targetBorder().right==3&&a.targetBorder().top==0,
                "south offset projects to exact opposite map border");
        var shared=a.sharedOriginWith(b);
        check(shared.left==1&&shared.right==2&&shared.top==8&&shared.bottom==8,
                "overlap isolates only shared source cells");
        check(a.sharedOriginWith(rows.get(2))==null&&a.sharedOriginWith(rows.get(5))==null
                &&a.sharedOriginWith(rows.get(3))==null&&a.sharedOriginWith(rows.get(4))==null
                &&a.sharedOriginWith(a)==null&&a.sharedOriginWith(nav.connectionReferences().get(0))==null,
                "other directions, adjacent or empty intervals and same row never overlap");
        check(rows.get(3).geometry==RomMapNavigation.ConnectionGeometry.NO_LATERAL_OVERLAP
                &&rows.get(3).sourceBorder()==null&&rows.get(3).targetBorder()==null
                &&rows.get(3).label().contains("Sin solape de bordes"),
                "extreme offset is visible without manufacturing positions");
        check(rows.get(4).geometry==RomMapNavigation.ConnectionGeometry.NON_LATERAL
                &&rows.get(4).sourceBorder()==null&&rows.get(4).targetBorder()==null
                &&rows.get(4).label().contains("Sumergir")&&rows.get(4).label().contains("Sin borde lateral"),
                "dive is distinct from a disjoint lateral record");
        var missing=RomMapNavigation.start(maps.subList(0,2),maps.get(1));
        check(missing.connections().isEmpty()&&missing.connectionReferences().size()==6
                &&missing.connectionReferences().stream().allMatch(r->
                    r.geometry==RomMapNavigation.ConnectionGeometry.DESTINATION_UNVERIFIED
                    &&r.recordStart==Integer.toUnsignedLong(pointer(0x660 + 12 * r.slot))
                    &&r.sourceBorder()==null&&r.targetBorder()==null&&r.label().contains("Mapa 1 · 0")),
                "omitted targets remain in report, without underlying traversal or geometry");
        var reindexed=read(path,bytes);
        var mixed=RomMapNavigation.start(List.of(maps.get(1),reindexed.get(2)),maps.get(1));
        check(mixed.connections().isEmpty()&&mixed.connectionReferences().stream().allMatch(r->r.sourceBorder()==null)
                &&RomMapNavigation.start(List.of(maps.get(1),reindexed.get(2)),reindexed.get(2)).incomingConnections().isEmpty(),
                "foreign catalog with identical numeric ID and dimensions does not supply geometry or route");
        check(a.sharedOriginWith(RomMapNavigation.start(maps,maps.get(1)).connectionReferences().get(1))==null,
                "do not compare report rows from stale navigation visits");
        try { rows.clear(); throw new AssertionError("mutable connection report"); }
        catch (UnsupportedOperationException expected) {}
        System.out.println("STUDIO_CONNECTION_AUDIT_ROWS_GEOMETRY_OVERLAP_AND_SNAPSHOT_OK");
    }

    private static void incomingConnections(File path) throws IOException {
        var b = fixture().putInt(ROW+4,-2);
        // Lower-ID origin: two equal South records separated by an edge to a different map.
        b.putInt(ZERO+12,pointer(0x460)).putInt(0x460,4).putInt(0x464,pointer(0x470));
        b.put(0x470,(byte)5).put(0x478,(byte)1); // Dive -> 1:0.
        b.put(0x47c,(byte)1).putInt(0x480,10).put(0x484,(byte)1); // South -> 1:0.
        b.put(0x488,(byte)4).put(0x491,(byte)1); // East -> 0:1.
        b.put(0x494,(byte)1).putInt(0x498,10).put(0x49c,(byte)1); // Same South -> 1:0.
        var maps=read(path,b);
        var nav=RomMapNavigation.start(List.of(maps.get(2),maps.get(1),maps.get(0)),maps.get(2));
        var links=nav.incomingConnections();
        check(nav.connections().isEmpty() && links.size()==4,
                "incoming one-way records are visible, not invented outgoing edges");
        check(links.get(0).source==maps.get(0)&&links.get(0).direction==5
                &&links.get(0).label().contains("Sin borde lateral"),
                "sort by origin then record order incl non-lateral");
        check(links.get(1).source==maps.get(0)&&links.get(1).label().endsWith("X 10–11 → X 0–1")
                &&links.get(3).source==maps.get(1)&&links.get(3).label().endsWith("Y 0 → Y 2"),
                "geometry uses actual origin and target, including opposite sign displacements");
        check(links.get(0).slot==0 && links.get(1).slot==1 && links.get(2).slot==3
                &&links.get(1).recordStart==Integer.toUnsignedLong(pointer(0x47c))
                &&links.get(2).recordStart==Integer.toUnsignedLong(pointer(0x494))
                &&links.get(3).slot==0&&links.get(3).recordStart==Integer.toUnsignedLong(pointer(ROW))
                &&links.get(1).label().contains("Fila 2 · 12 bytes desde 0x0800047C")
                &&links.get(2).label().contains("Fila 4 · 12 bytes desde 0x08000494")
                &&links.get(1).direction==links.get(2).direction&&links.get(1).displacement==links.get(2).displacement,
                "duplicates retain distinct physical slots; omitted destinations never renumber them");
        var origin=nav.inspectOrigin(links.get(3));
        check(origin.current==maps.get(1)&&origin.back().current==nav.current
                &&origin.incomingConnections().size()==1,"inspect origin and retain normal back trail");
        try {origin.inspectOrigin(links.get(0)); throw new AssertionError("stale incoming edge accepted");}
        catch(IllegalArgumentException expected){}
        try {links.clear(); throw new AssertionError("incoming edges are mutable");}
        catch(UnsupportedOperationException expected){}
        check(RomMapNavigation.start(List.of(maps.get(2),maps.get(1)),maps.get(2))
                .incomingConnections().size()==1,"unindexed origins are not inferred");
        var selfMaps=read(path,fixture().put(ROW+8,(byte)0).put(ROW+9,(byte)1));
        var self=RomMapNavigation.start(selfMaps,selfMaps.get(1));
        check(self.inspectOrigin(self.incomingConnections().get(0))==self&&self.back()==null,
                "self connection leaves the trail untouched");
        System.out.println("STUDIO_MAP_INCOMING_CONNECTIONS_ONE_WAY_ORDER_GEOMETRY_AND_INSPECTION_OK");
    }

    private static void sharedIncomingArrival(File path) throws IOException {
        var bytes = fixture();
        bytes.putInt(ZERO + 12, pointer(0x460)).putInt(0x460, 3).putInt(0x464, pointer(0x470));
        bytes.put(0x470, (byte)1).putInt(0x474, 10).put(0x478, (byte)1); // South: arrival X 0–1.
        bytes.put(0x47c, (byte)1).putInt(0x480, -2).put(0x484, (byte)1); // South: arrival X 2–3.
        bytes.put(0x488, (byte)3).putInt(0x48c, -8).put(0x490, (byte)1); // West: arrival X 3, Y 0.
        bytes.putInt(LINKS, 4);
        bytes.put(ROW, (byte)1).putInt(ROW + 4, 11);
        bytes.put(ROW + 12, (byte)1).putInt(ROW + 16, 9).put(ROW + 20, (byte)1);
        bytes.put(ROW + 24, (byte)1).putInt(ROW + 28, Integer.MAX_VALUE).put(ROW + 32, (byte)1);
        bytes.put(ROW + 36, (byte)5).put(ROW + 44, (byte)1);
        var maps = read(path, bytes);
        var nav = RomMapNavigation.start(maps, maps.get(2));
        var rows = nav.incomingConnections();
        check(rows.size() == 7 && rows.get(0).source == maps.get(0) && rows.get(3).source == maps.get(1),
                "arrival comparison uses distinct indexed origin maps");
        var first = rows.get(0);
        var peer = rows.get(4); // X 0–2; overlaps the first row on two tiles.
        var border = first.arrivalBorder();
        check(border.left == 0 && border.right == 1 && border.top == 0 && border.bottom == 0,
                "arrival border is in the receiving map, not the origin's X 10–11");
        var shared = first.sharedArrivalWith(peer, null);
        check(shared.left == 0 && shared.right == 1 && shared.top == 0 && shared.bottom == 0
                && peer.sharedArrivalWith(first, null).right == 1, "exact same-side intersection both ways");
        var selected = TileRectangle.inside(4, 3, 1, 0, 3, 1);
        var clipped = first.sharedArrivalWith(peer, selected);
        check(clipped.left == 1 && clipped.right == 1 && clipped.top == 0 && clipped.bottom == 0,
                "clips the shared arrival to the marked receiving area");
        var report = first.labelWithSharedArrival(rows, selected);
        check(report.contains("Fila 2 · 12 bytes desde 0x0800034C: (1, 0) – (1, 0)")
                && !report.contains("0x08000340:") && report.contains("no confirma un cruce"),
                "report preserves peer physical addresses and excludes rows outside the area");
        check(first.sharedArrivalWith(rows.get(1), null) == null
                && rows.get(1).sharedArrivalWith(rows.get(2), null) == null
                && first.sharedArrivalWith(rows.get(5), null) == null
                && first.sharedArrivalWith(rows.get(6), null) == null
                && first.sharedArrivalWith(peer, TileRectangle.inside(5, 3, 0, 0, 4, 2)) == null
                && first.sharedArrivalWith(peer, TileRectangle.inside(4, 3, 0, 1, 3, 2)) == null,
                "no report for disjoint arrivals, opposite side at a corner, extreme offset, dive or invalid selection");
        check(first.sharedArrivalWith(nav.incomingConnections().get(0), null) == null
                && first.sharedArrivalWith(RomMapNavigation.start(maps, maps.get(2))
                        .incomingConnections().get(4), null) == null,
                "same literal origin row and another navigation visit are not peers");
        check(nav.current == maps.get(2) && nav.back() == null
                && nav.inspectOrigin(peer).current == maps.get(1), "auditing leaves origin navigation unchanged");
        check(java.util.Arrays.equals(Files.readAllBytes(path.toPath()), bytes.array()),
                "the imported ROM is not written during an arrival audit");
        System.out.println("STUDIO_INCOMING_CONNECTION_SHARED_ARRIVAL_EXACT_CELLS_AND_SOURCE_RECORDS_OK");
    }

    private static String connectionLabel(File path, int direction, int offset) throws IOException {
        var rows=read(path,fixture().put(ROW,(byte)direction).putInt(ROW+4,offset));
        var navigation=RomMapNavigation.start(rows,rows.get(1));
        var edge=navigation.connections().get(0);
        check(navigation.follow(edge).current==rows.get(2),"displayed geometry does not gate navigation");
        return edge.label();
    }

    private static void edgeGeometry(File path) throws IOException {
        check(connectionLabel(path,1,-2).contains("Borde (geometría): X 0–1 → X 2–3"),
              "south negative overlap uses widths and clips left edge");
        check(connectionLabel(path,2,10).contains("Norte · Desplazamiento 10\nBorde (geometría): X 10–11 → X 0–1"),
              "north positive overlap clips right edge");
        check(connectionLabel(path,3,-2).contains("Borde (geometría): Y 0 → Y 2"),
              "west negative partial interval of one cell");
        check(connectionLabel(path,4,6).contains("Borde (geometría): Y 6–8 → Y 0–2"),
              "east uses heights rather than widths");
        for (int offset : new int[]{9,-3,Integer.MIN_VALUE,Integer.MAX_VALUE})
            check(connectionLabel(path,4,offset).contains("Sin solape de bordes"),
                  "half-open intersection is empty without 32-bit overflow");
        check(connectionLabel(path,5,0).contains("Sumergir · Desplazamiento 0\nSin borde lateral"),
              "dive never advertises an edge");
        check(connectionLabel(path,6,0).contains("Emerger · Desplazamiento 0\nSin borde lateral"),
              "emerge never advertises an edge");
        System.out.println("STUDIO_DIRECTED_CONNECTION_EDGE_OVERLAP_SIGNED_CLIP_AND_NON_LATERAL_OK");
    }

    private static void connectionBorders(File path) throws IOException {
        int checked=0;
        for(int direction=1;direction<=6;direction++) {
            var offsets=new java.util.ArrayList<Integer>();
            for(int o=-16;o<=16;o++)offsets.add(o);
            offsets.add(Integer.MIN_VALUE);
            offsets.add(Integer.MAX_VALUE);
            for(int offset:offsets) {
                var rows=read(path,fixture().put(ROW,(byte)direction).putInt(ROW+4,offset));
                var src=rows.get(1);
                var dst=rows.get(2);
                var origin=RomMapNavigation.start(rows,src);
                var edge=origin.connections().get(0);
                var target=origin.follow(edge);
                var from=edge.sourceBorder();
                var to=edge.targetBorder();
                var arrival=target.incomingConnections().get(0);
                var incoming=arrival.sourceBorder();
                boolean horizontal=direction==1||direction==2;
                int sourceLength=horizontal?src.width:src.height;
                int targetLength=horizontal?dst.width:dst.height;
                int covered=0;
                for(int i=0;i<sourceLength;i++) {
                    long j=(long)i-offset;
                    boolean paired=direction<=4&&j>=0&&j<targetLength;
                    var sourceMarked=from!=null&&(horizontal?i>=from.left&&i<=from.right:i>=from.top&&i<=from.bottom);
                    var incomingMarked=incoming!=null&&(horizontal?i>=incoming.left&&i<=incoming.right:i>=incoming.top&&i<=incoming.bottom);
                    check(paired==sourceMarked&&paired==incomingMarked,"source cells match their exact paired index");
                    if(!paired)continue;
                    covered++;
                    int x=horizontal?(int)j:direction==3?dst.width-1:0;
                    int y=horizontal?(direction==2?dst.height-1:0):(int)j;
                    check(to!=null&&x>=to.left&&x<=to.right&&y>=to.top&&y<=to.bottom,"destination marks actual opposite border");
                }
                if(covered==0)check(from==null&&to==null&&incoming==null,"no fictitious cells for empty or non-lateral edge");
                else {
                    check(from!=null&&to!=null&&incoming!=null&&from.rows()*from.columns()==covered
                        &&to.rows()*to.columns()==covered,"exact number of cells, no extraneous rectangle");
                    check(horizontal?from.top==(direction==1?src.height-1:0)&&from.bottom==from.top
                        :from.left==(direction==4?src.width-1:0)&&from.right==from.left,"exact corresponding source border");
                }
                for(int y=0;y<src.height;y++)for(int x=0;x<src.width;x++){
                    var cell=TileRectangle.inside(src.width,src.height,x,y,x,y);
                    var projected=edge.targetBorderFor(cell);
                    boolean on=from!=null&&x>=from.left&&x<=from.right&&y>=from.top&&y<=from.bottom;
                    check(on==(projected!=null),"area includes only exact source edge");
                    if(on){
                        int px=horizontal?x-offset:direction==3?dst.width-1:0;
                        int py=horizontal?(direction==2?dst.height-1:0):y-offset;
                        check(projected.left==px&&projected.right==px&&projected.top==py&&projected.bottom==py,
                            "selected area maps one source cell to its corresponding destination");
                    }
                }
                if(covered>1){
                    var local=TileRectangle.inside(src.width,src.height,
                        from.left+(horizontal?1:0),from.top+(horizontal?0:1),from.right,from.bottom);
                    var projected=edge.targetBorderFor(local);
                    check(projected.left==to.left+(horizontal?1:0)&&projected.top==to.top+(horizontal?0:1)
                        &&projected.right==to.right&&projected.bottom==to.bottom,"partial source stripe maps only its suffix");
                }
                for(int y=0;y<dst.height;y++)for(int x=0;x<dst.width;x++){
                    var cell=TileRectangle.inside(dst.width,dst.height,x,y,x,y);
                    var projected=arrival.sourceBorderFor(cell);
                    boolean on=to!=null&&x>=to.left&&x<=to.right&&y>=to.top&&y<=to.bottom;
                    check(on==(projected!=null),"only this connection's receiving border maps back");
                    if(on){
                        int sx=horizontal?x+offset:direction==4?src.width-1:0;
                        int sy=horizontal?(direction==1?src.height-1:0):y+offset;
                        check(projected.left==sx&&projected.right==sx&&projected.top==sy&&projected.bottom==sy,
                            "selected destination cell maps back to exact origin");
                    }
                }
                if(covered>1){
                    var area=TileRectangle.inside(dst.width,dst.height,
                        to.left+(horizontal?1:0),to.top+(horizontal?0:1),to.right,to.bottom);
                    var inverse=arrival.sourceBorderFor(area);
                    check(inverse.left==from.left+(horizontal?1:0)&&inverse.top==from.top+(horizontal?0:1)
                        &&inverse.right==from.right&&inverse.bottom==from.bottom,"partial destination stripe maps its origin suffix");
                }
                var outsideTarget=TileRectangle.inside(dst.width,dst.height+1,0,0,0,dst.height);
                check(arrival.sourceBorderFor(outsideTarget)==null,"out-of-range destination rejected");
                var outside=TileRectangle.inside(src.width+1,src.height,0,0,src.width,0);
                check(edge.targetBorderFor(outside)==null,"foreign area rejected");
                checked++;
            }
        }
        System.out.println("STUDIO_MAP_CONNECTION_BORDER_AND_AREA_BOTH_DIRECTIONS_OK "+checked);
    }

    private static void returnRow(ByteBuffer b, int i, int direction, int offset, int group, int map) {
        final int table = 0x460, rows = 0x470, at = rows + i * 12;
        b.putInt(TWO+12,pointer(table)).putInt(table,i+1).putInt(table+4,pointer(rows));
        b.put(at,(byte)direction).putInt(at+4,offset).put(at+8,(byte)group).put(at+9,(byte)map);
    }

    private static RomMapNavigation.Connection returnEdge(File p, ByteBuffer b) throws IOException {
        var maps = read(p,b);
        return RomMapNavigation.start(maps,maps.get(1)).connections().get(0);
    }

    private static void returnGeometry(File p) throws IOException {
        var b = fixture().putInt(ROW+4,-2);
        var absent = returnEdge(p,b);
        check(absent.returnEdge==RomMapNavigation.ReturnEdge.ONE_WAY
              &&absent.label().endsWith("Sin conexión lateral de regreso"),"directional link alone");
        returnRow(b,0,4,2,0,0);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.ONE_WAY,"other map is not a return");
        returnRow(b,0,6,2,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.ONE_WAY,"surface return is not lateral");
        returnRow(b,0,2,2,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING,"wrong return side");
        returnRow(b,0,4,-2,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING,"target offset not inverted");
        returnRow(b,0,4,2,0,1);
        var maps=read(p,b);
        var nav=RomMapNavigation.start(maps,maps.get(1));
        var there=nav.connections().get(0);
        var back=nav.follow(there).connections().get(0);
        check(there.returnEdge==RomMapNavigation.ReturnEdge.RECIPROCAL
              &&back.returnEdge==there.returnEdge
              &&there.edgeSummary().endsWith("Y 0 → Y 2")
              &&back.edgeSummary().endsWith("Y 2 → Y 0"),"observed inverse overlap on both directed records");
        returnRow(b,1,2,0,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.RECIPROCAL,"other sides are separate routes");
        returnRow(b,1,4,2,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING,"duplicate inverse is ambiguous");
        var ambiguous = read(p,b);
        var inverse = RomMapNavigation.start(ambiguous,ambiguous.get(2));
        check(inverse.connections().get(0).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING
              &&inverse.connections().get(1).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING,
              "reciprocity cannot depend on which side of duplicate records is open");
        b.putInt(0x460,1).putInt(ROW+4,-8);
        returnRow(b,0,4,8,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING,"opposite numbers with empty overlap");
        b.putInt(ROW+4,Integer.MIN_VALUE);
        returnRow(b,0,4,Integer.MIN_VALUE,0,1);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.CONFLICTING,"overflow cannot match");
        b.put(ROW,(byte)5);
        check(returnEdge(p,b).returnEdge==RomMapNavigation.ReturnEdge.NOT_LATERAL
              &&returnEdge(p,b).returnSummary().isEmpty(),"dive cannot prove a lateral return");
        System.out.println("STUDIO_CARDINAL_RETURN_OVERLAP_ONE_WAY_CONFLICT_AND_DUPLICATES_OK");
    }

    private static void layoutAliases(File p) throws IOException {
        var maps = read(p, fixture());
        var index = new RomMapLayoutIndex(List.of(maps.get(2), maps.get(1), maps.get(0)));
        var peers = index.peers(maps.get(0));
        check(peers.size() == 1 && peers.get(0).map == maps.get(1)
                && peers.get(0).relation == RomMapLayoutIndex.Relation.SHARED_LAYOUT_RECORD
                && peers.get(0).sharedBytes == 216, "two exact maps reference one layout record");
        check(peers.get(0).label().contains(maps.get(1).label())
                && peers.get(0).label().contains("Disposición 1"), "exact peer label");
        check(maps.get(0).objects != peers.get(0).map.objects,
                "same terrain storage does not identify shared event records");
        check(index.peers(maps.get(2)).isEmpty(), "unshared grid");
        check(new RomMapLayoutIndex(maps.subList(0,1)).peers(maps.get(0)).isEmpty(),
                "no inferred peers outside the supplied catalog subset");
        try { peers.clear(); throw new AssertionError("editable peers"); }
        catch (UnsupportedOperationException expected) {}
        try { new RomMapLayoutIndex(List.of(maps.get(0), maps.get(0)));
            throw new AssertionError("duplicate map accepted"); }
        catch (IllegalArgumentException expected) {}
        var otherSnapshot = read(p, fixture());
        try { index.peers(otherSnapshot.get(0)); throw new AssertionError("stale map accepted"); }
        catch (IllegalArgumentException expected) {}
        try { new RomMapLayoutIndex(List.of(maps.get(0), otherSnapshot.get(1)));
            throw new AssertionError("unrelated snapshot accepted"); }
        catch (IllegalArgumentException expected) {}

        // Different layout IDs can resolve to one actual layout record.
        var twoIds = read(p, fixture().putInt(LAYOUTS+4,pointer(0x220)).putInt(TWO,pointer(0x220)));
        var aliases = new RomMapLayoutIndex(List.of(twoIds.get(2),twoIds.get(1),twoIds.get(0))).peers(twoIds.get(0));
        check(aliases.size() == 2 && aliases.get(0).map == twoIds.get(1) && aliases.get(1).map == twoIds.get(2)
                && aliases.get(1).map.layoutId == 2 && aliases.get(1).label().contains("Disposición 2")
                && aliases.get(1).relation == RomMapLayoutIndex.Relation.SHARED_LAYOUT_RECORD,
                "sorted peer IDs; alias proved from resolved record, not numeric layout ID");

        var sameBytes = read(p, fixture().putInt(0x240,9).putInt(0x244,12).putInt(0x24c,pointer(0x500)));
        var exactGrid = new RomMapLayoutIndex(sameBytes).peers(sameBytes.get(2));
        check(exactGrid.size() == 2 && exactGrid.get(0).sharedBytes == 216
                && exactGrid.get(0).map.width == 12 && sameBytes.get(2).width == 9
                && exactGrid.get(0).relation == RomMapLayoutIndex.Relation.SAME_GRID_BYTES,
                "identical byte span can have a different row shape");

        var overlap = read(p, fixture().putInt(0x24c,pointer(0x5d4)));
        var partial = new RomMapLayoutIndex(overlap).peers(overlap.get(2));
        check(partial.size() == 2 && partial.get(0).sharedBytes == 4
                && partial.get(0).relation == RomMapLayoutIndex.Relation.OVERLAPPING_GRID_BYTES,
                "partial byte range overlap");
        var areaIndex = new RomMapLayoutIndex(overlap);
        var source = overlap.get(0);
        int checks = 0;
        for (int top=0;top<source.height;top++) for (int bottom=top;bottom<source.height;bottom++)
            for (int left=0;left<source.width;left++) for (int right=left;right<source.width;right++) {
                var rect=TileRectangle.inside(source.width,source.height,right,bottom,left,top);
                var scoped=areaIndex.peers(source,rect);
                long expectedPartial=0;
                for (int y=top;y<=bottom;y++) for (int x=left;x<=right;x++)
                    if (y==8 && x>=10) expectedPartial+=2; // Tail of the final 12-cell row.
                check(scoped.get(0).map==overlap.get(1)
                        && scoped.get(0).sharedBytes==2L*rect.rows()*rect.columns(),
                        "same record counts only selected cells");
                check(scoped.size()==(expectedPartial==0?1:2)
                        && (expectedPartial==0 || scoped.get(1).sharedBytes==expectedPartial),
                        "partial sharing uses actual selected row spans");
                checks++;
            }
        // A peer in the gap between two selected rows must not count as shared.
        var gap = read(p, fixture().putInt(0x240,2).putInt(0x244,1).putInt(0x24c,pointer(0x504)));
        var gapSource = gap.get(0);
        var narrow = TileRectangle.inside(12,9,0,0,0,1);
        var gapRows = RomMapNavigation.start(gap,gapSource).layoutPeers(narrow);
        check(gapRows.size()==1 && gapRows.get(0).sharedBytes==4,"bounding byte span would falsely include the gap");
        var foreign=TileRectangle.inside(13,9,12,8,12,8);
        try { areaIndex.peers(source,foreign); throw new AssertionError("foreign bounds accepted"); }
        catch (IllegalArgumentException expected) {}
        System.out.println("STUDIO_AREA_SHARED_TERRAIN_EXACT_RECTANGLES="+checks);
        var boundary = read(p, fixture().putInt(0x24c,pointer(0x5d8)));
        check(new RomMapLayoutIndex(boundary).peers(boundary.get(2)).isEmpty(),
                "adjacent ranges are not aliases");
        // The other map can use the exact same bytes with a different row width.
        var sameSource=sameBytes.get(0);
        var nav=RomMapNavigation.start(sameBytes,sameSource);
        var choice=nav.layoutPeers(TileRectangle.inside(12,9,0,1,0,1)).get(1);
        check(choice.map==sameBytes.get(2) && choice.sharedBytes==2
                && choice.sourceX==0 && choice.sourceY==1 && choice.targetX==3 && choice.targetY==1,
                "peer coordinate derives from physical bytes, not source x/y");
        var viewed=nav.inspectLayoutPeer(choice);
        check(viewed.current==sameBytes.get(2) && viewed.back().current==sameSource,
                "consult peer with back history but no inferred game route");
        try { viewed.inspectLayoutPeer(choice); throw new AssertionError("wrong-source alias opened"); }
        catch (IllegalArgumentException expected) {}
        try { RomMapNavigation.start(overlap,overlap.get(0)).inspectLayoutPeer(choice);
              throw new AssertionError("different catalog alias opened"); }
        catch (IllegalArgumentException expected) {}
        var tail=RomMapNavigation.start(overlap,overlap.get(0))
                .layoutPeers(TileRectangle.inside(12,9,11,8,11,8)).get(1);
        check(tail.map==overlap.get(2) && tail.sourceX==11 && tail.sourceY==8
                && tail.targetX==1 && tail.targetY==0 && tail.sharedBytes==2,
                "partial alias projects only the selected tail byte pair");
        System.out.println("STUDIO_AREA_PEER_BYTE_COORDINATES_AND_READONLY_NAVIGATION_OK");
        System.out.println("STUDIO_LAYOUT_ALIAS_IDENTITIES_BYTE_SPANS_AND_SNAPSHOT_OWNERSHIP_OK");
    }

    private static void writeWarp(ByteBuffer b,int pos,int x,int y,int group,int map,int slot) {
        b.putShort(pos,(short)x).putShort(pos+2,(short)y).put(pos+4,(byte)0)
            .put(pos+5,(byte)slot).put(pos+6,(byte)map).put(pos+7,(byte)group);
    }

    private static RomMapView decode(File p,int map)throws IOException {
        try(var file=new RandomAccessFile(p,"r")){
            return FireRedMapReader.decode(file,BASE+map,"Authored map");
        }
    }

    private static void cloneNavigation(File path)throws IOException {
        ByteBuffer bytes=fixture();
        final int source=0x380, target=0x660, second=target+24;
        bytes.put(source,(byte)1).put(source+2,(byte)255).putShort(source+4,(short)6)
                .putShort(source+6,(short)5).put(source+8,(byte)2)
                .putShort(source+12,(short)0).putShort(source+14,(short)1);
        bytes.putInt(TWO+4,pointer(0x3c0)).put(0x3c0,(byte)2).putInt(0x3c4,pointer(target));
        bytes.put(target,(byte)1).put(second,(byte)2).putShort(second+4,(short)3).putShort(second+6,(short)2);
        var all=read(path,bytes);
        var zero=all.get(0); var one=all.get(1); var two=all.get(2);
        var nav=RomMapNavigation.start(all,zero);
        var sources=nav.cloneLinks(zero,decode(path,ZERO));
        check(sources.size()==1 && sources.get(0).target==two,"exact cross-map candidate identified");
        var link=sources.get(0);
        var separate=read(path,bytes);
        var mixed=RomMapNavigation.start(List.of(zero,one,separate.get(2)),zero);
        check(mixed.cloneLinks(zero,decode(path,ZERO)).isEmpty(),
                "identical numeric target in another catalog snapshot cannot issue a clone link");
        var arrival=nav.cloneTarget(link,two,decode(path,TWO));
        check(arrival!=null && arrival.cell.x==3 && arrival.cell.y==2
                && arrival.navigation.current==two && arrival.navigation.back().current==zero,
                "precisely validated target higher slot and back trail");
        check(RomMapNavigation.start(all,zero).cloneTarget(link,two,decode(path,TWO))==null,
                "independent navigation must not reuse source certificate");
        check(nav.cloneTarget(link,one,decode(path,ONE))==null,
                "another map must not accept the certificate");
        for(int i=0;i<5;i++){
            var edit=ByteBuffer.wrap(bytes.array().clone()).order(ByteOrder.LITTLE_ENDIAN);
            switch(i){
                case 0: edit.put(target,(byte)2); break; // duplicate
                case 1: edit.put(target,(byte)2).put(second,(byte)1); break; // correct ID, wrong slot
                case 2: edit.put(second+2,(byte)255); break; // clone chain
                case 3: edit.putShort(second+4,(short)-1); break; // outside layout
                case 4: edit.putShort(0x600+2*(2*4+3),(short)0x03ff); break; // undefined cell
            }
            var alternate=read(path,edit);
            check(nav.cloneTarget(link,alternate.get(2),decode(path,TWO))==null,
                    "unsafe destination variant refused: "+i);
        }
        for(int i=0;i<5;i++){
            var edit=ByteBuffer.wrap(bytes.array().clone()).order(ByteOrder.LITTLE_ENDIAN);
            switch(i){
                case 0: edit.putShort(source+14,(short)257); break; // must not alias group 1
                case 1: edit.put(source+8,(byte)0); break; // invalid target slot
                case 2: edit.putShort(source+4,(short)-1); break; // unresolved source
                case 3: edit.put(source,(byte)0); break; // no source ID
                case 4:
                    edit.put(0x300,(byte)2).put(source+24,(byte)1)
                            .putShort(source+24+4,(short)-1);
                    break; // duplicate source ID even on unresolved cell
            }
            var alternate=read(path,edit);
            var alternateNav=RomMapNavigation.start(alternate,alternate.get(0));
            check(alternateNav.cloneLinks(alternate.get(0),decode(path,ZERO)).isEmpty(),
                    "unsafe source variant refused: "+i);
        }
        check(java.util.Arrays.equals(Files.readAllBytes(path.toPath()),
                ByteBuffer.wrap(bytes.array().clone()).order(ByteOrder.LITTLE_ENDIAN)
                    .put(0x300,(byte)2).put(source+24,(byte)1).putShort(source+24+4,(short)-1).array()),
                "the diagnostic is read-only");
        System.out.println("STUDIO_OBJECT_CLONE_NAVIGATION_REQUIRES_UNIQUE_EXACT_RECORD_AND_TERRAIN_OK");
    }

    private static void staticWarpReturnRecords(File p)throws IOException {
        var bytes=fixture();
        int from=0x640, to=0x680;
        bytes.putInt(ONE+4,pointer(0x3c0)).put(0x3c1,(byte)2).putInt(0x3c8,pointer(from));
        bytes.putInt(TWO+4,pointer(0x400)).put(0x401,(byte)2).putInt(0x408,pointer(to));
        writeWarp(bytes,from,1,2,1,0,1);
        writeWarp(bytes,from+8,1,2,1,0,0); // Coordinates alone cannot identify the returning record.
        writeWarp(bytes,to,3,2,0,1,0);
        writeWarp(bytes,to+8,3,2,0,1,0);
        var catalog=read(p,bytes);
        var nav=RomMapNavigation.start(catalog,catalog.get(1));
        var rows=nav.outgoingWarps(catalog.get(1),decode(p,ONE));
        var same=RomMapNavigation.WarpReturn.SAME_SLOT;
        var different=RomMapNavigation.WarpReturn.DIFFERENT_SLOT;
        check(rows.size()==2&&rows.get(0).returnRecord==same&&rows.get(1).returnRecord==different,
                "only an exact return to the declaring slot is reciprocal, despite stacked cells");
        check(rows.get(0).label().contains("mismo acceso")&&rows.get(1).label().contains("otro acceso")
                &&rows.get(0).label().contains("no confirma tránsito"),"read-only UI wording");
        var dest=RomMapNavigation.start(catalog,catalog.get(2));
        var reverse=dest.outgoingWarps(catalog.get(2),decode(p,TWO));
        check(reverse.get(0).returnRecord==different&&reverse.get(1).returnRecord==same,
                "reciprocity agrees from the other side");
        bytes.put(from+5,(byte)0);
        Files.write(p.toPath(),bytes.array());
        check(nav.outgoingWarps(catalog.get(1),decode(p,ONE)).get(0).returnRecord
                ==RomMapNavigation.WarpReturn.SOURCE_CHANGED,"same coordinates, changed source slot destination");
        bytes.put(from+5,(byte)1).put(to+8+5,(byte)255);
        var dynamic=read(p,bytes);
        check(RomMapNavigation.start(dynamic,dynamic.get(1)).outgoingWarps(dynamic.get(1),decode(p,ONE))
                .get(0).returnRecord==RomMapNavigation.WarpReturn.NO_STATIC_RECORD,"dynamic target is not one-way proof");
        bytes.put(from+5,(byte)255);
        var unresolved=read(p,bytes);
        var unresolvedRow=RomMapNavigation.start(unresolved,unresolved.get(1))
                .outgoingWarps(unresolved.get(1),decode(p,ONE)).get(0);
        check(unresolvedRow.returnRecord==RomMapNavigation.WarpReturn.NOT_APPLICABLE,
                "unknown departure has no return classification");
        check(java.util.Arrays.equals(bytes.array(),Files.readAllBytes(p.toPath())),"read-only");
        System.out.println("STUDIO_STATIC_WARP_EXACT_RETURN_RECORDS_READ_ONLY_OK");
    }

    private static void warpNavigation(File p)throws IOException {
        ByteBuffer b=fixture();
        final int sourceEvents=0x3c0, targetEvents=0x400, sourceRows=0x640, targetRows=0x680;
        b.putInt(ONE+4,pointer(sourceEvents)).put(sourceEvents+1,(byte)6).putInt(sourceEvents+8,pointer(sourceRows));
        b.putInt(TWO+4,pointer(targetEvents)).put(targetEvents+1,(byte)2).putInt(targetEvents+8,pointer(targetRows));
        writeWarp(b,sourceRows,1,2,1,0,1); // actual outbound link points to the second target record.
        writeWarp(b,sourceRows+8,1,2,1,0,255); // dynamic, stacked at same cell.
        writeWarp(b,sourceRows+16,2,1,1,0,2); // nonexistent destination slot.
        writeWarp(b,sourceRows+24,-1,2,1,0,1); // source is out of bounds.
        writeWarp(b,sourceRows+32,3,1,2,0,0); // unknown group.
        writeWarp(b,sourceRows+40,4,1,0,1,0); // same map: focus destination, no back step.
        writeWarp(b,targetRows,3,2,255,255,255); // stacked predecessor, no reciprocal link.
        writeWarp(b,targetRows+8,3,2,255,255,255);
        b.put(targetRows+4,(byte)1).put(targetRows+12,(byte)2);

        var catalog=read(p,b);
        var from=RomMapNavigation.start(catalog,catalog.get(1));
        var source=decode(p,ONE);
        var opened=decode(p,TWO);
        var separate=read(p,b);
        var mixed=List.of(catalog.get(0),catalog.get(1),separate.get(2));
        var foreignDeparture=RomMapNavigation.start(mixed,catalog.get(1));
        var foreignArrival=RomMapNavigation.start(mixed,separate.get(2));
        check(foreignDeparture.warps(catalog.get(1),source).size()==1,
                "a numerically matching foreign target cannot issue a warp while same-map warp survives");
        check(foreignDeparture.outgoingWarps(catalog.get(1),source).get(0).label().contains("otro catálogo"),
                "the diagnostic shows why the foreign route is not offered");
        check(foreignArrival.incomingReferences(separate.get(2),opened).isEmpty(),
                "foreign source cannot supply matching incoming references");
        check(from.warps(catalog.get(2),opened).isEmpty(),"cannot issue a warp from another map");
        var reported=from.outgoingWarps(catalog.get(1),source);
        var statuses=reported.stream().map(row->row.status).toList();
        var S=RomMapNavigation.WarpStatus.INDEXED;
        check(statuses.equals(List.of(S,RomMapNavigation.WarpStatus.DYNAMIC,
                RomMapNavigation.WarpStatus.SLOT_NOT_INDEXED,RomMapNavigation.WarpStatus.SOURCE_UNCONFIRMED,
                RomMapNavigation.WarpStatus.MAP_NOT_INDEXED,S)),"all source slots retain distinct diagnostic reasons");
        for(int i=0;i<reported.size();i++)check(reported.get(i).sourceSlot==i,"source slot identity");
        check(reported.get(0).label().contains("Acceso #1 (3, 2)")
                &&reported.get(0).label().contains("no confirma tránsito")
                &&reported.get(1).label().contains("dinámico"),
                "catalog locates exact landing even when that record's own exit is dynamic");
        check(reported.get(5).label().contains("Acceso #0 (1, 2)"),"same-map table resolves its own recorded slot");
        var filtered=TileRectangle.inside(source.width,source.height,1,2,1,2);
        check(reported.stream().filter(row->row.inside(filtered)).count()==2,"stacked output retained at one cell");
        check(from.outgoingWarps(catalog.get(2),opened).isEmpty(),"report belongs to active source map");
        System.out.println("STUDIO_STATIC_WARP_DIAGNOSTIC_STATUS_SLOT_AND_RECTANGLE_OK");
        var choices=from.warps(catalog.get(1),source);
        check(choices.size()==2,"only valid static source/destination references");
        var outbound=choices.get(0);
        check(outbound.x==1&&outbound.y==2&&outbound.slot==1,"stacked dynamic event excluded");
        var visit=from.follow(outbound);
        check(visit.back().current==from.current&&visit.warps(catalog.get(2),opened).isEmpty(),
            "one-way trip has history but does not invent a reverse warp");
        check(visit.arrival(outbound,catalog.get(1),source)==null,"wrong loaded map cannot satisfy arrival");
        check(RomMapNavigation.start(catalog,catalog.get(2)).arrival(outbound,catalog.get(2),opened)==null,
            "a stale link cannot focus an unrelated visit to the same map");
        var exact=visit.arrival(outbound,catalog.get(2),opened);
        check(exact.cell.x==3&&exact.cell.y==2,"resolve target slot order to its confirmed cell");
        var inspector=new RomMapEventInspector(opened);
        var incoming=visit.incomingWarps(catalog.get(2),opened);
        check(incoming.size()==1&&incoming.get(0).source==catalog.get(1)
                &&incoming.get(0).sourceSlot==0&&incoming.get(0).targetSlot==1
                &&incoming.get(0).x==3&&incoming.get(0).y==2,
              "only exact static slot lands; dynamic, out-of-bounds and bad slot excluded");
        check(from.incomingWarps(catalog.get(2),opened).isEmpty(),"cannot show incoming for a different open map");
        byte[] beforeAudit=Files.readAllBytes(p.toPath());
        var audit=visit.incomingReferences(catalog.get(2),opened);
        check(audit.stream().map(row->row.sourceSlot).toList().equals(List.of(0,2,3)),
                "audit preserves original slots without inventing a destination for the dynamic record");
        check(audit.get(0).confirmed()!=null
                && audit.get(0).confirmed().source==catalog.get(1)
                && audit.get(0).confirmed().targetSlot==1,
                "audit confirms the exact origin map and indexed destination");
        check(audit.get(1).confirmed()==null&&audit.get(1).targetSlot==2
                &&audit.get(1).landing==RomMapNavigation.IncomingLanding.SLOT_NOT_INDEXED
                &&audit.get(1).label().contains("Acceso no registrado"),
                "undefined landing slot is reported, not made navigable");
        check(audit.get(2).confirmed()==null&&audit.get(2).sourceX==-1
                &&audit.get(2).sourceLocation==RomMapEventIndex.Location.OUTSIDE_LAYOUT
                &&audit.get(2).landing==RomMapNavigation.IncomingLanding.CONFIRMED
                &&audit.get(2).label().contains("Origen fuera del trazado"),
                "source validity is independent of the destination geometry");
        check(from.incomingReferences(catalog.get(2),opened).isEmpty(),
                "audit belongs to the opened map");
        check(java.util.Arrays.equals(beforeAudit,Files.readAllBytes(p.toPath())),
                "inspecting references writes no source bytes");

        var area=new RomMapEventAreaSelection(inspector,incoming);
        area.begin();area.capture(3,2);
        check(area.incomingRows().isEmpty(),"preview alone must not offer incoming references");
        area.capture(2,1);
        check(area.incomingRows().size()==1&&area.label().contains("entrantes confirmados: 1"),"inclusive reversed selection");
        area.begin();area.capture(1,1);area.capture(0,0);
        check(area.incomingRows().isEmpty(),"selection excludes arrivals outside its footprint");
        area.cancel();
        check(area.incomingRows().isEmpty(),"clearing removes incoming rows");
        check(inspector.details(3,2).size()==2,"both stacked warps stay in ordinary cell inspection");
        String label=exact.describeIn(inspector);
        check(label.contains("Acceso #1")&&label.contains("3, 2")&&label.contains("Altura 2")
                &&!label.contains("Altura 1"),"arrival describes the exact record, not the first stacked hit");
        check(exact.describeIn(new RomMapEventInspector(decode(p,TWO)))==null,
                "a different decoded view of the same map cannot reuse the prior arrival");
        check(exact.describeIn(new RomMapEventInspector(source))==null,
                "an inspector for another map cannot reuse the arrival");
        var self=choices.get(1);
        check(from.follow(self)==from&&from.back()==null&&from.arrival(self,catalog.get(1),source).cell.x==1,
            "same-map arrival focuses without growing history");
        writeWarp(b,targetRows+8,2,2,255,255,255);
        Files.write(p.toPath(),b.array());
        check(visit.arrival(outbound,catalog.get(2),decode(p,TWO))==null,
            "a stale reference cannot silently land on different in-bounds coordinates");
        check(visit.incomingWarps(catalog.get(2),decode(p,TWO)).isEmpty(),
            "stale coordinates cannot count as a confirmed incoming reference");
        var staleAudit=visit.incomingReferences(catalog.get(2),decode(p,TWO));
        check(staleAudit.get(0).confirmed()==null
                &&staleAudit.get(0).landing==RomMapNavigation.IncomingLanding.DISAGREES_WITH_CATALOG,
                "stale landing still explains why the slot cannot be highlighted");

        writeWarp(b,targetRows+8,6,2,255,255,255);
        var outsideCatalog=read(p,b);
        var outsideNav=RomMapNavigation.start(outsideCatalog,outsideCatalog.get(1));
        var outsideRow=outsideNav.outgoingWarps(outsideCatalog.get(1),decode(p,ONE)).get(0);
        check(outsideRow.status==RomMapNavigation.WarpStatus.LANDING_OUTSIDE
                &&outsideRow.label().contains("Acceso #1 (6, 2)")&&outsideNav.warps(outsideCatalog.get(1),source).size()==1,
            "indexed outside destination remains diagnostic only; same-map reference is unaffected");
        check(visit.arrival(outbound,catalog.get(2),decode(p,TWO))==null,
            "an out-of-layout landing is not navigable after verification");
        var outsideAudit=RomMapNavigation.start(outsideCatalog,outsideCatalog.get(2))
            .incomingReferences(outsideCatalog.get(2),decode(p,TWO));
        check(outsideAudit.get(0).landing==RomMapNavigation.IncomingLanding.OUTSIDE_LAYOUT
                &&outsideAudit.get(0).confirmed()==null,"out-of-layout landing retained as diagnostic");

        writeWarp(b,targetRows+8,3,2,255,255,255);
        b.putShort(0x600+2*(2*4+3),(short)0x03ff);
        var undefinedCatalog=read(p,b);
        var undefinedNav=RomMapNavigation.start(undefinedCatalog,undefinedCatalog.get(1));
        var undefinedRow=undefinedNav.outgoingWarps(undefinedCatalog.get(1),decode(p,ONE)).get(0);
        check(undefinedRow.status==RomMapNavigation.WarpStatus.LANDING_UNDEFINED
                &&undefinedRow.label().contains("Acceso #1 (3, 2)")&&undefinedNav.warps(undefinedCatalog.get(1),source).size()==1,
            "indexed void destination cannot appear in navigation choices");

        var undefinedAudit=RomMapNavigation.start(undefinedCatalog,undefinedCatalog.get(2))
            .incomingReferences(undefinedCatalog.get(2),decode(p,TWO));
        check(undefinedAudit.get(0).landing==RomMapNavigation.IncomingLanding.UNDEFINED_CELL
                &&undefinedAudit.get(0).confirmed()==null,"void landing is not an outside landing");
        System.out.println("STUDIO_CATALOG_LANDING_EXACT_DYNAMIC_STACKED_OUTSIDE_VOID_STALE_READONLY_OK");
        check(visit.arrival(outbound,catalog.get(2),decode(p,TWO))==null,
            "an undefined destination cell is not navigable");
        check(visit.incomingWarps(catalog.get(2),decode(p,TWO)).isEmpty(),"undefined arrival does not count");
        b.putShort(0x600+2*(2*4+3),(short)0).putShort(0x500+2*(2*12+1),(short)0x03ff);
        var newer=read(p,b);
        var invalidSource=RomMapNavigation.start(newer,newer.get(2));
        check(invalidSource.incomingWarps(newer.get(2),decode(p,TWO)).isEmpty(),"undefined source does not count");

        var voidSourceAudit=invalidSource.incomingReferences(newer.get(2),decode(p,TWO));
        check(voidSourceAudit.get(0).confirmed()==null
                &&voidSourceAudit.get(0).sourceLocation==RomMapEventIndex.Location.UNDEFINED_CELL,
                "undefined origin remains visible but not selectable");
        var selfAudit=from.incomingReferences(catalog.get(1),source).get(0);
        check(selfAudit.sourceSlot==5&&selfAudit.confirmed()!=null,
                "audit retains exact same-map reference");
        writeWarp(b,sourceRows+40,5,1,0,1,0);
        Files.write(p.toPath(),b.array());
        var staleSelf=from.incomingReferences(catalog.get(1),decode(p,ONE)).get(0);
        check(staleSelf.sourceLocation==RomMapEventIndex.Location.DISAGREES_WITH_MAP
                &&staleSelf.confirmed()==null,"changed same-map origin cannot be confirmed");
        System.out.println("STUDIO_INBOUND_AUDIT_STATIC_SLOT_ORIGIN_LANDING_AND_READONLY_OK");
        System.out.println("STUDIO_INCOMING_STATIC_SLOT_AND_RECTANGLE_EXCLUDES_UNPLACED_OK");
        System.out.println("STUDIO_STATIC_WARP_NAVIGATION_CONFIRMED_ARRIVAL_AND_BACK_OK");
        System.out.println("STUDIO_STATIC_WARP_EXACT_STACKED_RECORD_AND_STALE_VIEW_OK");
    }

    private static void terrainProfiles(File path) throws IOException {
        var cart=fixture()
            .putShort(0x600,(short)0x03ff) // only the exact sentinel is undefined
            .putShort(0x602,(short)0xffff)
            .putShort(0x604,(short)0x1401)
            .putShort(0x608,(short)0x1402)
            .putShort(0x60a,(short)0x0801);
        read(path,cart);
        byte[] source=Files.readAllBytes(path.toPath());
        var view=decode(path,TWO);
        var map=RomMapTerrainProfile.read(view,null);
        check(map.defined==11&&map.undefined==1,"whole map accounts for every tile");
        check(map.rows.stream().map(RomMapTerrainProfile.Row::label).toList().equals(List.of(
            "Altura 0 · Colisión 0 · 7 casillas","Altura 0 · Colisión 2 · 1 casilla",
            "Altura 1 · Colisión 1 · 2 casillas","Altura 15 · Colisión 3 · 1 casilla")),
            "merge different metatiles, distinguish flags, and keep deterministic order");
        var area=RomMapTerrainProfile.read(view,TileRectangle.inside(4,3,1,1,0,0));
        check(area.defined==3&&area.undefined==1&&area.rows.size()==3
            &&area.rows.get(1).elevation==1&&area.rows.get(1).count==1,"inclusive normalized area");
        var none=RomMapTerrainProfile.read(view,TileRectangle.inside(4,3,0,0,0,0));
        check(none.defined==0&&none.undefined==1&&none.rows.isEmpty(),"undefined-only report");
        try{RomMapTerrainProfile.read(view,TileRectangle.inside(10,10,3,2,4,2));
            throw new AssertionError("bad area read");}catch(IndexOutOfBoundsException expected){}
        try{area.rows.clear();throw new AssertionError("mutable result");}catch(UnsupportedOperationException expected){}
        check(map.summary().contains("No confirman si se puede pasar")&&java.util.Arrays.equals(source,Files.readAllBytes(path.toPath())),
            "disclaims runtime movement and never changes cartridge bytes");
        System.out.println("STUDIO_IMPORTED_TERRAIN_PROFILES_EXACT_FLAGS_AREA_UNDEFINED_AND_READ_ONLY_OK");
    }

    private static void writeObject(ByteBuffer b, int row, int id, int graphics, int type, int x, int y) {
        int p = 0x650 + row * 24;
        b.put(p,(byte)id).put(p+1,(byte)graphics).put(p+2,(byte)type)
            .putShort(p+4,(short)x).putShort(p+6,(short)y);
    }

    private static void objectGraphics(File path) throws IOException {
        var cart=fixture().put(0x300,(byte)7).putInt(0x304,pointer(0x650));
        cart.putShort(0x500+2*(2*12+1),(short)0x03ff);
        writeObject(cart,0,6,255,0,0,0);
        writeObject(cart,1,4,3,0,1,1);
        writeObject(cart,2,8,3,0,1,1); // stack retains both exact source records
        writeObject(cart,3,5,3,0,-1,0);
        writeObject(cart,4,9,71,0,1,2); // undefined terrain
        writeObject(cart,5,7,71,1,1,0); // other kinds may use different template fields
        writeObject(cart,6,11,7,0,4,4);
        read(path,cart);
        var original=Files.readAllBytes(path.toPath());
        var map=decode(path,ZERO);
        var all=RomMapObjectGraphics.read(map,null);
        check(all.total==7&&all.outside==1&&all.undefined==1&&all.unsupported==1&&all.disagrees==0,
            "out-of-map, undefined and unsupported rows remain independent");
        check(all.graphics.stream().map(g->g.id).toList().equals(List.of(3,7,255)),
            "groups retain the exact unsigned graphics ID and do not infer a sprite name");
        var picks=all.graphics.get(0).occurrences;
        check(picks.size()==2&&picks.get(0).slot==1&&picks.get(0).localId==4
            &&picks.get(1).slot==2&&picks.get(1).localId==8&&picks.get(1).x==1&&picks.get(1).y==1,
            "exact object slot, local identity and coordinates for a stack");
        var area=RomMapObjectGraphics.read(map,TileRectangle.inside(12,9,1,2,1,0));
        check(area.total==4&&area.outside==0&&area.undefined==1&&area.unsupported==1
            &&area.graphics.size()==1&&area.graphics.get(0).occurrences.size()==2,
            "area limits rows without renumbering their original slots");
        var empty=RomMapObjectGraphics.read(map,TileRectangle.inside(12,9,11,8,11,8));
        check(empty.total==0&&empty.graphics.isEmpty(),"point with no object gives an empty report");
        try{picks.clear();throw new AssertionError("mutable occurrences");}catch(UnsupportedOperationException expected){}
        try{RomMapObjectGraphics.read(map,TileRectangle.inside(14,9,12,0,13,2));
            throw new AssertionError("out of bounds report");}catch(IndexOutOfBoundsException expected){}
        check(all.summary().contains("no identifican una imagen")&&java.util.Arrays.equals(original,Files.readAllBytes(path.toPath())),
            "inspection has no sprite-image claim or write effects");
        System.out.println("STUDIO_IMPORTED_OBJECT_GRAPHICS_IDS_AREA_STACKS_RAW_AND_READ_ONLY_OK");
    }

    private static void wordOwnership(File p,ByteBuffer b,int group,int map,boolean conflict,int... offsets)throws IOException{
        byte[] original=b.array().clone();
        Files.write(p.toPath(),original);
        var addresses=java.util.Arrays.stream(offsets).mapToObj(offset->BASE+offset).toList();
        try(var file=new RandomAccessFile(p,"r")){
            try{
                FireRedMapCatalog.requireUnaliasedTerrainWordsSchema(file,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1},
                        2,group,map,addresses);
                check(!conflict,"expected terrain ownership refusal");
            }catch(IOException expected){
                check(conflict && expected.getMessage().contains("palabra de terreno"),"wrong terrain ownership result: "+expected);
            }
        }
        check(java.util.Arrays.equals(original,Files.readAllBytes(p.toPath())),"ownership check is read-only");
    }

    private static void terrainWordOwnership(File p)throws IOException{
        wordOwnership(p,fixture(),1,0,false,0x600,0x616); // first and last aligned word
        wordOwnership(p,fixture(),1,0,true,0x5fe);
        wordOwnership(p,fixture(),1,0,true,0x618);
        wordOwnership(p,fixture(),1,0,true,0x601);
        wordOwnership(p,fixture(),1,0,true,0x600,0x600);
        wordOwnership(p,fixture(),0,0,true,0x500); // Two map entries use the exact same grid.
        var events=fixture().putInt(0x304,pointer(0x600));
        wordOwnership(p,events,1,0,true,0x610); // A peer object row covers part of the selected grid.
        var links=fixture().putInt(LINKS+4,pointer(0x600)).put(0x600,(byte)3)
                .putInt(0x604,0).put(0x608,(byte)1).put(0x609,(byte)0);
        wordOwnership(p,links,1,0,true,0x60c,0x60a);
        wordOwnership(p,links,1,0,false,0x60c);
        var border=fixture().putInt(0x220+8,pointer(0x608));
        wordOwnership(p,border,1,0,true,0x608);
        wordOwnership(p,border,1,0,false,0x606,0x610);
        wordOwnership(p,fixture().putInt(ZERO+8,pointer(0x601)),1,0,true,0x600); // Opaque script root touches byte 2.
        System.out.println("FIRERED_TERRAIN_WORD_CATALOG_OWNERSHIP_OK");
    }

    private static FireRedMapCatalog.TerrainAreaOwnership areaOwnership(File p,ByteBuffer b,int group,int map,
            TileRectangle area)throws IOException{
        byte[] original=b.array().clone();
        Files.write(p.toPath(),original);
        try(var file=new RandomAccessFile(p,"r")){
            return FireRedMapCatalog.inspectTerrainAreaOwnershipSchema(file,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1},
                    2,group,map,area);
        }finally{
            check(java.util.Arrays.equals(original,Files.readAllBytes(p.toPath())),"area report changed original bytes");
        }
    }

    private static void terrainAreaOwnership(File p)throws IOException{
        var row=TileRectangle.inside(4,3,0,0,3,0);
        var none=areaOwnership(p,fixture(),1,0,row);
        check(none.inspected()==4&&none.overlapping()==0&&none.cells().isEmpty(),"clear row");
        var odd=areaOwnership(p,fixture().putInt(ZERO+8,pointer(0x601)),1,0,row);
        check(odd.overlapping()==1&&odd.cells().equals(List.of(new FireRedMapCatalog.TerrainOverlapCell(0,0,List.of(FireRedMapCatalog.TerrainOwnerKind.SCRIPT_ROOT)))),
                "only the intersecting word in an odd-byte script entry");
        var both=fixture().putInt(ZERO+8,pointer(0x601)).putInt(0x220+8,pointer(0x600));
        var all=areaOwnership(p,both,1,0,row);
        check(all.overlapping()==4&&all.cells().size()==4,"count cells not owners");
        check(all.cells().get(0).owners().equals(List.of(FireRedMapCatalog.TerrainOwnerKind.BORDER,
                FireRedMapCatalog.TerrainOwnerKind.SCRIPT_ROOT))&&
                all.cells().get(1).owners().equals(List.of(FireRedMapCatalog.TerrainOwnerKind.BORDER)),
                "two distinct roles for one cell; script root does not leak to neighbor");
        var event=areaOwnership(p,fixture().putInt(0x304,pointer(0x600)),1,0,row);
        check(event.cells().stream().allMatch(c->c.owners().equals(List.of(FireRedMapCatalog.TerrainOwnerKind.EVENTS)))
                &&event.overlapping()==4,"peer data classified as event, not grid");
        var wide=areaOwnership(p,fixture(),0,0,TileRectangle.inside(12,9,0,0,11,8));
        check(wide.inspected()==108&&wide.overlapping()==108&&wide.cells().size()==108,"bounded full row-major result");
        check(wide.cells().get(107).x()==11&&wide.cells().get(107).y()==8,"last cell after first visible page");
        var rare=areaOwnership(p,fixture().putInt(TWO+8,pointer(0x5d7)),0,0,
                TileRectangle.inside(12,9,0,0,11,8));
        var script=FireRedMapCatalog.TerrainOwnerKind.SCRIPT_ROOT;
        var grid=FireRedMapCatalog.TerrainOwnerKind.GRID;
        check(rare.counts().equals(List.of(new FireRedMapCatalog.TerrainOwnerCount(grid,108),
                new FireRedMapCatalog.TerrainOwnerCount(script,1))),"unique tallies include rare late kind");
        check(rare.cellsOf(script).equals(List.of(new FireRedMapCatalog.TerrainOverlapCell(11,8,List.of(grid,script)))),
                "filtered report navigates exact late location");
        check(all.counts().equals(List.of(new FireRedMapCatalog.TerrainOwnerCount(FireRedMapCatalog.TerrainOwnerKind.BORDER,4),
                new FireRedMapCatalog.TerrainOwnerCount(script,1))),"duplicate structures of same kind counted once per cell");
        check(none.counts().isEmpty()&&none.cellsOf(script).isEmpty(),"clear report has no owner group");
        try{rare.cells().clear();throw new AssertionError("mutable report");}catch(UnsupportedOperationException expected){}
        try{rare.cellsOf(script).clear();throw new AssertionError("mutable filtered report");}catch(UnsupportedOperationException expected){}
        check(wide.cells().stream().allMatch(c->c.owners().equals(List.of(FireRedMapCatalog.TerrainOwnerKind.GRID))),
                "shared peer grid retains its label and skips only the selected grid");
        check(all.cells().get(0).label().equals("Casilla 0, 0 · borde, entrada de script"),"stable user label");
        try{areaOwnership(p,fixture(),1,0,TileRectangle.inside(12,9,0,0,5,4));
            throw new AssertionError("selection wider than authenticated map admitted");
        }catch(IOException expected){}
        System.out.println("FIRERED_AREA_OWNERSHIP_EXACT_CELL_COUNTS_AND_READONLY_OK");
    }

    private static void synthetic() throws IOException{
        File p=File.createTempFile("studio-map-catalog-test",".gba");
        try{
            var e=read(p,fixture());
            check(e.size()==3&&e.get(0).objects==1&&e.get(0).mapScripts,"group and raw event rows");
            check(e.get(0).layoutId==e.get(1).layoutId&&e.get(1).layoutId!=e.get(2).layoutId,"shared layout identities");
            var l=e.get(1).links.get(0);
            check(l.offset==-8&&l.group==1&&l.map==0&&l.direction==3,"signed directed connection");
            check(e.get(0).width==12&&e.get(2).height==3,"different maps");
            rejects(p,fixture().putInt(ROOT,pointer(0x7fc)),"truncated map pointer table");
            rejects(p,fixture().putInt(ZERO,pointer(0x224)),"false layout pointer");
            rejects(p,fixture().putInt(0x220,257),"uncapped axis");
            rejects(p,fixture().putInt(0x22c,pointer(0x7fc)),"truncated map grid");
            rejects(p,fixture().putInt(0x304,pointer(0x7fc)),"truncated event row");
            rejects(p,fixture().putInt(LINKS,-1),"negative connections");
            rejects(p,fixture().putInt(LINKS+4,pointer(0x7fc)),"truncated connection row");
            rejects(p,fixture().put(ROW+9,(byte)1),"destination outside group");
            rejects(p,fixture().put(ROW,(byte)7),"unknown direction");
            try{FireRedMapCatalog.index(p);throw new AssertionError("synthetic ROM reached production path");}
            catch(IOException expected){}
            directMapLookup(p);
            provenance(p);
            mapDirectoryAliases(p);
            terrainWordOwnership(p);
            terrainAreaOwnership(p);
            mapScriptDirectories(p);
            mapScriptCallers(p);
            catalogFilters(p);
            borderPattern(p);
            borderPeers(p);
            borderTerrainOverlaps(p);
            gridEventOverlaps(p);
            tilesetReferences(p);
            partialTilesetHeaders(p);
            tilesetTerrainAliases(p);
            tilesetEventAliases(p);
            tilesetConnectionAliases(p);
            eventStorage(p);
            sharedHeaders(p);
            sharedConnectionLists(p);
            connectionEventOverlaps(p);
            connectionEventDescriptors(p);
            connectionGridOverlaps(p);
            mapMetadataOverlaps(p);
            metadataEventOverlaps(p);
            metadataEventDescriptorOverlaps(p);
            tilesetMetadataOverlaps(p);
            metadataConnectionOverlaps(p);
            navigation(p);
            incomingConnections(p);
            sharedIncomingArrival(p);
            connectionReferences(p);
            edgeGeometry(p);
            connectionBorders(p);
            returnGeometry(p);
            layoutAliases(p);
            staticWarpReturnRecords(p);
            warpNavigation(p);
            cloneNavigation(p);
            terrainProfiles(p);
            objectGraphics(p);
        }finally{Files.delete(p.toPath());}
    }
    private static void exact(File rom)throws IOException{
        var entries=FireRedMapCatalog.index(rom);
        int links=0,events=0,cells=0;
        Set<Integer> layoutIds=new HashSet<>();
        for(var row:entries){
            links+=row.links.size(); events+=row.objects+row.warps+row.coordinateEvents+row.backgroundEvents;
            cells=Math.max(cells,row.width*row.height); layoutIds.add(row.layoutId);
        }
        check(entries.size()==425&&layoutIds.size()==309&&links==116&&events==3872&&cells==6800,"full exact map inventory");
        for(int[] id:new int[][]{{4,1},{3,0},{3,1},{1,0}}) {
            var view=FireRedMapCatalog.open(rom,id[0],id[1]);
            check(view.entry.group==id[0]&&view.entry.map==id[1],"selected map identity");
            check(view.structure.cells.size()==view.entry.width*view.entry.height,"selected map geometry");
            check(view.structure.overlays.size()==view.entry.objects+view.entry.warps
              +view.entry.coordinateEvents+view.entry.backgroundEvents,"selected map overlays");
        }
    }
    public static void main(String[] args)throws Exception{
        synthetic();
        if(args.length==1)exact(new File(args[0]));
        else if(args.length!=0)throw new IllegalArgumentException("optional local exact ROM only");
        System.out.println("STUDIO_MAP_CATALOG_HARNESS_OK");
    }
}
