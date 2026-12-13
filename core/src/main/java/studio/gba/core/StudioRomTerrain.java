package studio.gba.core;

import app.gbafangame.editor.CompiledBpsExport;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayDeque;

/** Offline terrain and dialogue BPS for ROMs from the exact bundled standalone Studio runtime. */
public final class StudioRomTerrain {
    private static final int MAX=32*1024*1024, TILE_RECORD=36;
    private final File base;
    private final CompiledBpsExport.Reference reference;
    private final List<Scene> scenes;
    private final int[] flags;
    private StudioRomTerrain(File base,CompiledBpsExport.Reference reference,List<Scene> scenes,int[] flags) {
        this.base=base;this.reference=reference;this.scenes=List.copyOf(scenes);this.flags=flags;
    }

    public static final class Scene {
        public final int number,width,height;
        private final int start;
        private final byte[] tiles;
        private Scene(int number,int width,int height,int start,byte[] tiles){
            this.number=number;this.width=width;this.height=height;this.start=start;this.tiles=tiles;
        }
        public String label(){return "Escena "+(number+1)+" · "+width+" × "+height;}
        public int tile(int x,int y){
            if(x<0||x>=width||y<0||y>=height)throw new IndexOutOfBoundsException("Tile fuera del mapa");
            return tiles[y*width+x]&255;
        }
    }

    public static StudioRomTerrain open(File base)throws IOException {
        CompiledBpsExport.Reference ref=CompiledBpsExport.inspectReference(base);
        if(!"GBAS".equals(ref.gameCode)||ref.revision!=0)
            throw new IOException("No es una ROM del motor visual de Studio.");
        byte[] rom=read(base,ref);
        boolean matches;
        try{matches=GbaRomExporter.matchesBundledMapRuntime(rom);}
        catch(IllegalStateException unavailable){throw new IOException("El motor visual de esta versión no está disponible.",unavailable);}
        if(!matches||!new GbaRomExporter().validate(rom).isEmpty())
            throw new IOException("Motor o estructura de escenas no reconocidos.");
        int data=GbaRomExporter.GAME_DATA_OFFSET;
        int count=u16(rom,data),tiles=u16(rom,data+4);
        if(u16(rom,data+2)>=count||tiles>GbaRomExporter.MAX_TILES||u16(rom,data+6)!=0)
            throw new IOException("Cabecera de escenas no reconocida.");
        int[] flags=new int[tiles+1];
        flags[0]=2; // Empty cells use the runtime default: non-solid, friction 1, bounce 0.
        for(int i=1;i<=tiles;i++){
            int value=u16(rom,data+8+(i-1)*TILE_RECORD+2);
            if((value&~0x7f)!=0)throw new IOException("Material del atlas no reconocido.");
            flags[i]=value;
        }
        List<Scene> scenes=new ArrayList<>();
        for(int i=0;i<count;i++){
            int at=data+GbaRomExporter.SCENES_OFFSET+i*GbaRomExporter.SCENE_STRIDE;
            int width=u16(rom,at+8),height=u16(rom,at+10);
            if(u16(rom,at+2)>GbaRomExporter.MAX_OBJECTS||u16(rom,at+4)>GbaRomExporter.MAX_TRANSITIONS
                    ||u16(rom,at+6)>GbaRomExporter.MAX_EVENTS)throw new IOException("Contenido de escena fuera de rango.");
            int start=data+u32(rom,at+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
            byte[] map=java.util.Arrays.copyOfRange(rom,start,start+width*height);
            for(byte tile:map)if((tile&255)>tiles)throw new IOException("El mapa usa tiles no presentes en el atlas.");
            scenes.add(new Scene(i,width,height,start,map));
        }
        return new StudioRomTerrain(base,ref,scenes,flags);
    }

    public StudioRomDialogue inspectDialogues() throws IOException {
        return StudioRomDialogue.inspect(this,base,reference,scenes.size(),read(base,reference));
    }

    public StudioRomPortals inspectPortals() throws IOException {
        return StudioRomPortals.inspect(this,base,reference,scenes.size(),read(base,reference));
    }

    public List<Scene> scenes(){return scenes;}
    public int tileCount(){return flags.length-1;}
    public RomMapView preview(Scene scene){
        if(!scenes.contains(scene))throw new IllegalArgumentException("Escena de otra ROM.");
        List<RomMapView.Cell> cells=new ArrayList<>();
        for(int y=0;y<scene.height;y++)for(int x=0;x<scene.width;x++){
            int tile=scene.tile(x,y);
            cells.add(new RomMapView.Cell(x,y,tile|((flags[tile]&1)<<10)));
        }
        return new RomMapView(scene.label(),scene.width,scene.height,null,cells,List.of());
    }

    private void requireArea(Scene scene,TileRectangle area,int tile)throws IOException{
        if(!scenes.contains(scene)||area==null||area.right>=scene.width||area.bottom>=scene.height
                ||tile<0||tile>tileCount())throw new IOException("Zona o tile fuera del mapa.");
    }

    public Edit plan(Scene scene,TileRectangle area,int tile)throws IOException{
        Draft draft=newDraft();
        draft.add(scene,area,tile);
        return draft.prepare();
    }

    public Draft newDraft(){return new Draft();}

    public Patch preparePatch(Draft terrain,StudioRomDialogue.Draft dialogue)throws IOException{
        return preparePatch(terrain,dialogue,null);
    }

    /** Freeze the three disjoint tables of the current admitted ROM for one export. */
    public Patch preparePatch(Draft terrain,StudioRomDialogue.Draft dialogue,StudioRomPortals.Draft portals)throws IOException{
        if(terrain!=null&&terrain.terrain()!=this||dialogue!=null&&dialogue.terrain()!=this
                ||portals!=null&&portals.terrain()!=this)
            throw new IOException("No se pueden combinar borradores de ROM distintas.");
        Edit map=terrain==null||terrain.count()==0?null:terrain.prepare();
        StudioRomDialogue.Batch text=dialogue==null||dialogue.count()==0?null:dialogue.snapshot();
        StudioRomPortals.Batch routes=portals==null||portals.count()==0?null:portals.freeze();
        if(map==null&&text==null&&routes==null)throw new IOException("El borrador no tiene cambios.");
        return new Patch(map,text,routes);
    }

    public final class Patch {
        private final Edit terrain;
        private final StudioRomDialogue.Batch text;
        private final StudioRomPortals.Batch routes;
        public final int cells,lines,portals;
        private Patch(Edit terrain,StudioRomDialogue.Batch text,StudioRomPortals.Batch routes){
            this.terrain=terrain;this.text=text;this.routes=routes;
            cells=terrain==null?0:terrain.changed;
            lines=text==null?0:text.count();
            portals=routes==null?0:routes.count();
        }
        public List<String> portalChanges(){return routes==null?List.of():routes.changes();}
        public void export(File destination)throws IOException{
            byte[] compiled=read(base,reference);
            if(terrain!=null)terrain.apply(compiled);
            if(text!=null)text.apply(compiled);
            if(routes!=null)routes.apply(compiled);
            writeVerifiedPatch(base,reference,compiled,destination);
        }
    }

    /** UI-owned draft; never modifies the source or calls the filesystem. */
    public final class Draft {
        private static final int MAX_CELLS=32_768,MAX_STEPS=24,MAX_HISTORY_CELLS=65_536;
        private final Map<Integer,Byte> changes=new HashMap<>();
        private final ArrayDeque<Map<Integer,Byte>> history=new ArrayDeque<>();
        private int historyCells;
        private Draft(){}
        private StudioRomTerrain terrain(){return StudioRomTerrain.this;}
        public int count(){return changes.size();}
        public boolean canUndo(){return !history.isEmpty();}
        public int tile(Scene scene,int x,int y){
            if(!scenes.contains(scene))throw new IllegalArgumentException("Escena de otra ROM.");
            int original=scene.tile(x,y);
            Byte updated=changes.get(scene.start+y*scene.width+x);
            return updated==null?original:updated&255;
        }
        public int preview(Scene scene,TileRectangle area,int tile)throws IOException{
            requireArea(scene,area,tile);
            int count=0,total=changes.size();
            for(int y=area.top;y<=area.bottom;y++)for(int x=area.left;x<=area.right;x++){
                int original=scene.tile(x,y),key=scene.start+y*scene.width+x;
                Byte override=changes.get(key);
                int old=override==null?original:override&255;
                if(flags[old]!=flags[tile])throw new IOException("El reemplazo cambiaría la colisión, fricción o rebote.");
                if(old==tile)continue;
                count++;
                if(override==null)total++;
                else if(tile==original)total--;
            }
            if(count==0)throw new IOException("La zona ya tiene ese tile.");
            if(total>MAX_CELLS)throw new IOException("Reduce los cambios pendientes del borrador.");
            if(history.size()>=MAX_STEPS||count>MAX_HISTORY_CELLS-historyCells)
                throw new IOException("El historial está lleno. Deshaz una zona o empieza otro borrador.");
            return count;
        }
        public void add(Scene scene,TileRectangle area,int tile)throws IOException{
            preview(scene,area,tile);
            Map<Integer,Byte> before=new HashMap<>();
            for(int y=area.top;y<=area.bottom;y++)for(int x=area.left;x<=area.right;x++){
                int original=scene.tile(x,y),key=scene.start+y*scene.width+x;
                Byte override=changes.get(key);
                if(tile==(override==null?original:override&255))continue;
                before.put(key,override);
                if(tile==original)changes.remove(key);
                else changes.put(key,(byte)tile);
            }
            historyCells+=before.size();
            history.push(before);
        }
        public boolean undo(){
            if(history.isEmpty())return false;
            Map<Integer,Byte> previous=history.pop();
            historyCells-=previous.size();
            previous.forEach((key,value)->{
                if(value==null)changes.remove(key);
                else changes.put(key,value);
            });
            return true;
        }
        public Edit prepare()throws IOException{
            if(changes.isEmpty())throw new IOException("El borrador no tiene cambios.");
            return new Edit(Map.copyOf(changes));
        }
    }

    public final class Edit {
        private final Map<Integer,Byte> changes;
        public final int changed;
        private Edit(Map<Integer,Byte> changes){this.changes=changes;this.changed=changes.size();}
        public void export(File destination)throws IOException{
            byte[] compiled=read(base,reference);
            apply(compiled);
            writeVerifiedPatch(base,reference,compiled,destination);
        }
        private void apply(byte[] rom){changes.forEach((offset,tile)->rom[offset]=tile);}
    }
    static void writeVerifiedPatch(File base,CompiledBpsExport.Reference reference,byte[] compiled,File destination)
            throws IOException {
        Path staged=Files.createTempFile(destination.toPath().toAbsolutePath().getParent(),".studio-rom-",".gba");
        try{
            Files.write(staged,compiled);
            if(CompiledBpsExport.export(base,reference,staged.toFile(),destination).noOp)
                throw new IOException("El borrador no cambió.");
        }finally{Files.deleteIfExists(staged);}
    }
    static byte[] read(File base,CompiledBpsExport.Reference pinned)throws IOException{
        if(pinned.size<GbaRomExporter.MIN_ROM_SIZE||pinned.size>MAX)throw new IOException("Tamaño fuera del límite de Studio.");
        byte[] data=new byte[(int)pinned.size];
        try(RandomAccessFile in=new RandomAccessFile(base,"r")){
            if(in.length()!=data.length)throw new IOException("La ROM base cambió.");
            in.readFully(data);
            if(in.read()!=-1)throw new IOException("La ROM base cambió.");
        }
        try{
            byte[] sum=MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex=new StringBuilder(64);
            for(byte b:sum){hex.append(Character.forDigit((b>>>4)&15,16));hex.append(Character.forDigit(b&15,16));}
            if(!hex.toString().equals(pinned.sha256))throw new IOException("La ROM base cambió.");
        }catch(NoSuchAlgorithmException e){throw new IOException("No se pudo verificar la ROM base.",e);}
        return data;
    }
    private static int u16(byte[] a,int i){return (a[i]&255)|(a[i+1]&255)<<8;}
    private static int u32(byte[] a,int i){return u16(a,i)|(u16(a,i+2)<<16);}
}
