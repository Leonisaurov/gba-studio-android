package studio.gba.core;

import app.gbafangame.editor.CompiledBpsExport;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Two test crossings and one protected exit on an authored landscape; no cartridge input. */
final class TerrainImpactSample {
    private static final String[] PLAN={
        "#########","#.......#","#...#...#","#.......#","#########"
    };
    private static final int EXIT_X=2, EXIT_Y=1;
    enum Ground {
        STONE(0x2d,'▧',"Piedra"), GRASS(0x16,'♧',"Pasto"), SAND(0x32,'░',"Arena"), ORIGINAL(-1,'·',"Original");
        final int id;
        final char glyph;
        final String label;
        Ground(int id,char glyph,String label){this.id=id;this.glyph=glyph;this.label=label;}
    }
    private Ground ground=Ground.STONE;
    private final Map<RomMapView.Cell,Ground> painted=new HashMap<>();
    private final ArrayDeque<Runnable> actions=new ArrayDeque<>();
    enum Target { UPPER_CROSSING, LOWER_CROSSING, EXIT, EXIT_APPROACH }
    private Target target;
    private final Set<RomMapView.Cell> marked=new LinkedHashSet<>();
    private final RomMapView map=authoredMap();
    private final BedroomCollisionDraft draft=new BedroomCollisionDraft(new MapCollisionPolicy(map,1,2));

    void choose(Target target){
        clear();
        this.target=target;
        switch(target){
            case UPPER_CROSSING:draft.select(map.cell(4,1));break;
            case LOWER_CROSSING:draft.select(map.cell(4,3));break;
            case EXIT:draft.select(map.cell(EXIT_X,EXIT_Y));break;
            case EXIT_APPROACH:draft.select(map.cell(EXIT_X+1,EXIT_Y));break;
            default:throw new AssertionError(target);
        }
    }
    int width(){return map.width;}
    int height(){return map.height;}
    int markedCount(){return marked.size();}
    void toggle(int x,int y){
        if(x<0||y<0||x>=width()||y>=height())return;
        target=null;draft.select(null);
        var cell=map.cell(x,y);
        if(!marked.remove(cell))marked.add(cell);
    }
    boolean markRectangle(int x0,int y0,int x1,int y1){
        var area=TileRectangle.inside(width(),height(),x0,y0,x1,y1);
        if(area==null)return false;
        clear();
        for(int y=area.top;y<=area.bottom;y++)
            for(int x=area.left;x<=area.right;x++)marked.add(map.cell(x,y));
        return true;
    }
    void clear(){target=null;draft.select(null);marked.clear();}
    void simulateBlock(){
        if(marked.isEmpty()){
            if(draft.canBlock()){draft.block();actions.push(draft::undo);}
        }else if(acceptBlock(new ArrayList<>(marked)).kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED)
            marked.clear();
    }
    private BedroomCollisionDraft.Feedback acceptBlock(List<RomMapView.Cell> cells){
        var result=draft.blockBatch(cells);
        if(result.kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED)actions.push(draft::undo);
        return result;
    }
    BedroomCollisionDraft.Feedback simulateCrossingPair(){
        return acceptBlock(List.of(map.cell(4,1),map.cell(4,3)));
    }
    BedroomCollisionDraft.Feedback simulateLowerStrip(){
        // Same rectangle operation as the imported map dialog, including reverse taps.
        var result=draft.blockArea(map.cell(4,3),map.cell(3,3));
        if(result.kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED)actions.push(draft::undo);
        return result;
    }
    void chooseGround(Ground value){ground=java.util.Objects.requireNonNull(value);}
    private Ground selectedGround(){return ground==Ground.ORIGINAL?null:ground;}
    boolean canPaint(){
        var cells=restoreSelection();
        return !cells.isEmpty()&&cells.stream().allMatch(cell->cell.collision==0&&
                !(cell.x==EXIT_X&&cell.y==EXIT_Y)&&!isExitApproach(cell)&&
                !(cell.x==1&&cell.y==2))&&
                cells.stream().anyMatch(cell->painted.get(cell)!=selectedGround());
    }
    private void setGround(RomMapView.Cell cell,Ground value){
        if(value==null)painted.remove(cell);
        else painted.put(cell,value);
    }
    boolean paint(){
        if(!canPaint())return false;
        var cells=restoreSelection();
        var before=new HashMap<RomMapView.Cell,Ground>();
        for(var cell:cells){
            before.put(cell,painted.get(cell));
            setGround(cell,selectedGround());
        }
        actions.push(()->before.forEach(this::setGround));
        clear();
        return true;
    }
    /**
     * Capture a single BPS operation on the editor thread. The writer can run on an
     * I/O thread without reading the live draft. Only generated non-bootable bytes
     * are captured; this API cannot take a cartridge or a user-selected base path.
     */
    AuthoredBps prepareAuthoredBps()throws IOException {
        List<RomMapView.Cell> block=draft.pending();
        if(block.isEmpty()&&painted.isEmpty())throw new IOException("No hay cambios de terreno en la muestra.");
        return new AuthoredBps(authoredBaseBytes(),authoredBytes(block,painted));
    }

    static final class AuthoredBps {
        private final byte[] base, target;
        private AuthoredBps(byte[] base,byte[] target){this.base=base;this.target=target;}

        /** Keep the original synthetic base next to the BPS so it can actually be reapplied. */
        byte[] bundle()throws IOException {
            Path scratch=Files.createTempDirectory("studio-terrain-bundle-");
            Path patch=scratch.resolve("terrain.bps");
            try {
                writeTo(patch);
                ByteArrayOutputStream bytes=new ByteArrayOutputStream(512);
                try(ZipOutputStream out=new ZipOutputStream(bytes)){
                    entry(out,"terreno-base.bin",base);
                    entry(out,"terreno.bps",Files.readAllBytes(patch));
                    entry(out,"LEEME.txt",("Muestra de GBA Studio; no contiene una ROM.\n"
                            +"Aplica terreno.bps a terreno-base.bin; el resultado no es un juego ejecutable.\n")
                            .getBytes(StandardCharsets.UTF_8));
                }
                return bytes.toByteArray();
            } finally {
                try { Files.deleteIfExists(patch); }
                finally { Files.deleteIfExists(scratch); }
            }
        }

        private static void entry(ZipOutputStream out,String name,byte[] content)throws IOException {
            ZipEntry item=new ZipEntry(name);
            item.setTime(0);
            out.putNextEntry(item);
            out.write(content);
            out.closeEntry();
        }

        CompiledBpsExport.Result writeTo(Path output)throws IOException {
            Path temp=Files.createTempDirectory("studio-authored-terrain-");
            Path original=temp.resolve("authored-map.bin"), edited=temp.resolve("authored-edited.bin");
            try {
                Files.write(original,base);
                Files.write(edited,target);
                return CompiledBpsExport.export(original.toFile(),CompiledBpsExport.inspectReference(original.toFile()),
                        edited.toFile(),output.toFile());
            } finally {
                try { Files.deleteIfExists(edited); }
                finally {
                    try { Files.deleteIfExists(original); }
                    finally { Files.deleteIfExists(temp); }
                }
            }
        }
    }

    // Like the existing BPS host fixtures, this envelope has only the minimum fields
    // required by the GBA export validator: no Nintendo logo, executable, or retail data.
    // The tagged envelope is not a patch target.
    byte[] authoredBaseBytes(){return authoredBytes(List.of(),Map.of());}

    private byte[] authoredBytes(List<RomMapView.Cell> blocked,Map<RomMapView.Cell,Ground> colors) {
        int mapAt=0xd8;
        byte[] out=new byte[mapAt+2*map.width*map.height];
        byte[] title="TERRAIN LAB TLAB".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(title,0,out,0xa0,title.length);
        out[0xb2]=(byte)0x96;
        int checksum=0x19;
        for(int i=0xa0;i<=0xbc;i++)checksum+=out[i]&255;
        out[0xbd]=(byte)-checksum;
        byte[] tag="STUDIO TERRAIN SAMPLE V1".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(tag,0,out,0xc0,tag.length);
        // Payload dimensions and special cells are in the fixed PLAN for tag version V1.
        for(int i=0;i<map.cells.size();i++){
            RomMapView.Cell cell=map.cells.get(i);
            Ground art=colors.get(cell);
            int word=(cell.raw&~0x3ff)|(art==null?(cell.raw&0x3ff):art.id)|(blocked.contains(cell)?0x0400:0);
            out[mapAt+i*2]=(byte)word;
            out[mapAt+i*2+1]=(byte)(word>>>8);
        }
        return out;
    }

    private List<RomMapView.Cell> restoreSelection(){
        var selected=draft.selected();
        return marked.isEmpty()?(selected==null?List.of():List.of(selected)):new ArrayList<>(marked);
    }
    boolean canRestore(){return draft.canRestoreBatch(restoreSelection());}
    boolean restore(){
        if(!draft.restoreBatch(restoreSelection()))return false;
        actions.push(draft::undo);
        clear();
        return true;
    }
    void undo(){if(!actions.isEmpty())actions.pop().run();}
    boolean canUndo(){return !actions.isEmpty();}
    boolean canSimulate(){return marked.isEmpty()?draft.canBlock():
        feedback().kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED;}
    boolean hasSimulation(){return draft.hasEdits()||!painted.isEmpty();}
    BedroomCollisionDraft.Feedback feedback(){return marked.isEmpty()?draft.selectionImpact():
        draft.batchImpact(new ArrayList<>(marked));}

    String describe(){
        var current=feedback();
        if(current.kind!=BedroomCollisionDraft.Feedback.Kind.PROTECTED)return current.message;
        if(target==Target.EXIT)return "Salida protegida. El borrador no puede bloquearla.";
        if(target==Target.EXIT_APPROACH)return "Acceso a la salida protegido. El borrador no puede bloquearlo.";
        return current.message;
    }

    String render(){
        List<RomMapView.Cell> blocked=draft.pending();
        BedroomCollisionDraft.Feedback current=feedback();
        StringBuilder out=new StringBuilder();
        for(int y=0;y<map.height;y++){
            if(y>0)out.append('\n');
            for(int x=0;x<map.width;x++){
                if(x>0)out.append(' ');
                var cell=map.cell(x,y);
                if(blocked.contains(cell))out.append(marked.contains(cell)?'◈':'×');
                else if(draft.selected()==cell||marked.contains(cell))out.append('◆');
                else if(x==EXIT_X&&y==EXIT_Y)out.append('S');
                else if(isExitApproach(cell))out.append('+');
                else if(current.lostSample.contains(cell))out.append('!');
                else if(cell.collision!=0)out.append('■');
                else if(x==1&&y==2)out.append('E');
                else if(painted.containsKey(cell))out.append(painted.get(cell).glyph);
                else out.append('·');
            }
        }
        return out.toString();
    }

    private static boolean isExitApproach(RomMapView.Cell cell){
        return cell.collision==0&&Math.abs(cell.x-EXIT_X)+Math.abs(cell.y-EXIT_Y)==1;
    }

    private static RomMapView authoredMap(){
        List<RomMapView.Cell> cells=new ArrayList<>();
        for(int y=0;y<PLAN.length;y++)
            for(int x=0;x<PLAN[y].length();x++)
                cells.add(new RomMapView.Cell(x,y,PLAN[y].charAt(x)=='#'?0x3400:0x3000));
        var exit=new RomMapView.Overlay(RomMapView.OverlayKind.WARP,EXIT_X,EXIT_Y,true,3,
                null,null,null,null,null,null,null,null);
        return new RomMapView("Muestra de rutas",PLAN[0].length(),PLAN.length,null,cells,List.of(exit));
    }
}
