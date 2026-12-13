package studio.gba.core;

import app.gbafangame.editor.CompiledBpsExport;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;

/** Explicit fixed links of the exact imported visual runtime; no event scripts. */
public final class StudioRomPortals {
    private final StudioRomTerrain terrain;
    private final File base;
    private final CompiledBpsExport.Reference reference;
    private final List<Portal> portals;
    private final List<Integer> viable;
    private StudioRomPortals(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference reference,
                             List<Portal> portals,List<Integer> viable){
        this.terrain=terrain;this.base=base;this.reference=reference;
        this.portals=List.copyOf(portals);this.viable=List.copyOf(viable);
    }
    public static final class Portal {
        public final int scene,object,x,y,destination;
        private final int at,width,height;
        private Portal(int scene,int object,int x,int y,int width,int height,int destination,int at){
            this.scene=scene;this.object=object;this.x=x;this.y=y;this.width=width;this.height=height;this.destination=destination;this.at=at;
        }
        public String label(){return "Escena "+(scene+1)+" · Portal "+(object+1)+" ("+x+", "+y+") → Escena "+(destination+1);}
    }
    static StudioRomPortals inspect(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference ref,int count,byte[] rom){
        var good=new ArrayList<Integer>();
        for(int scene=0;scene<count;scene++){
            int start=start(scene),width=u16(rom,start+8)*GameScene.TILE_SIZE,height=u16(rom,start+10)*GameScene.TILE_SIZE;
            int found=0;boolean inside=false;
            for(int i=0;i<u16(rom,start+2);i++){
                int obj=object(scene,i);
                if(u16(rom,obj+10)==GameObject.Kind.HERO.ordinal()){
                    found++;
                    int x=u16(rom,obj),y=u16(rom,obj+2),w=u16(rom,obj+4),h=u16(rom,obj+6);
                    inside=w>0&&h>0&&x+w<=width&&y+h<=height;
                }
            }
            if(found==1&&inside)good.add(scene);
        }
        var all=new ArrayList<Portal>();
        for(int scene=0;scene<count;scene++){
            int start=start(scene),objects=u16(rom,start+2),entries=u16(rom,start+4);
            int width=u16(rom,start+8)*GameScene.TILE_SIZE,height=u16(rom,start+10)*GameScene.TILE_SIZE;
            var seen=new HashSet<Integer>();
            var local=new ArrayList<Portal>();
            boolean ambiguous=false;
            for(int i=0;i<entries;i++){
                int at=start+GbaRomExporter.TRANSITIONS_OFFSET+i*GbaRomExporter.TRANSITION_SIZE;
                int id=u16(rom,at),destination=u16(rom,at+2);
                // A wildcard or malformed/duplicate binding can shadow a row.
                if(id>=objects||destination>=count||!seen.add(id)){ambiguous=true;break;}
                int obj=object(scene,id),x=u16(rom,obj),y=u16(rom,obj+2);
                int w=u16(rom,obj+4),h=u16(rom,obj+6);
                if(u16(rom,obj+10)!=GameObject.Kind.PORTAL.ordinal()||w==0||h==0||x>=width||y>=height){
                    ambiguous=true;break;
                }
                local.add(new Portal(scene,id,x,y,w,h,destination,at+2));
            }
            if(!ambiguous)all.addAll(local);
        }
        return new StudioRomPortals(terrain,base,ref,all,good);
    }
    public List<Portal> portals(){return portals;}
    /** Typed portal footprint intersects the selected authored tile rectangle. */
    public List<Portal> within(StudioRomTerrain.Scene scene,TileRectangle area){
        if(!terrain.scenes().contains(scene)||area!=null&&(area.right>=scene.width||area.bottom>=scene.height))
            throw new IllegalArgumentException("Escena o zona de otra ROM.");
        int tileSize=GameScene.TILE_SIZE;
        var rows=new ArrayList<Portal>();
        for(var p:portals)if(p.scene==scene.number&&(area==null||
                p.x<(area.right+1)*tileSize&&p.x+p.width>area.left*tileSize&&
                p.y<(area.bottom+1)*tileSize&&p.y+p.height>area.top*tileSize))rows.add(p);
        return List.copyOf(rows);
    }
    public List<Integer> alternatives(Portal portal){
        if(!portals.contains(portal))throw new IllegalArgumentException("Portal de otra ROM.");
        List<Integer> result=new ArrayList<>();
        for(int scene:viable)if(scene!=portal.scene&&scene!=portal.destination)result.add(scene);
        return List.copyOf(result);
    }
    public Edit plan(Portal portal,int destination)throws IOException{
        if(!portals.contains(portal)||!alternatives(portal).contains(destination))
            throw new IOException("El destino debe ser otra escena con un personaje inicial válido.");
        return new Edit(portal,destination);
    }
    public Draft newDraft(){return new Draft();}
    public final class Draft {
        private final LinkedHashMap<Portal,Edit> edits=new LinkedHashMap<>();
        private final ArrayDeque<Change> undo=new ArrayDeque<>();
        StudioRomTerrain terrain(){return terrain;}
        public int count(){return edits.size();}
        public boolean canUndo(){return !undo.isEmpty();}
        public int destination(Portal portal){
            if(!portals.contains(portal))throw new IllegalArgumentException("Portal de otra ROM.");
            var edit=edits.get(portal);
            return edit==null?portal.destination:edit.destination;
        }
        /** List only explicitly indexed bindings, using this draft's effective destination. */
        public List<Portal> incoming(StudioRomTerrain.Scene target){
            if(!terrain.scenes().contains(target))throw new IllegalArgumentException("Escena de otra ROM.");
            var rows=new ArrayList<Portal>();
            for(var portal:portals){
                var edit=edits.get(portal);
                if((edit==null?portal.destination:edit.destination)==target.number)rows.add(portal);
            }
            return List.copyOf(rows);
        }

        public boolean set(Portal portal,int destination)throws IOException{
            // Validate even a no-op against this exact import, not another profile.
            if(!portals.contains(portal))throw new IOException("Portal de otra ROM.");
            if(destination(portal)==destination)return false;
            var next=destination==portal.destination?null:plan(portal,destination);
            undo.addLast(new Change(portal,edits.get(portal)));
            if(undo.size()>128)undo.removeFirst();
            if(next==null)edits.remove(portal);else edits.put(portal,next);
            return true;
        }
        public boolean undo(){
            if(undo.isEmpty())return false;
            var change=undo.removeLast();
            if(change.old==null)edits.remove(change.portal);else edits.put(change.portal,change.old);
            return true;
        }
        public Batch freeze()throws IOException{
            if(edits.isEmpty())throw new IOException("Selecciona al menos un portal.");
            return new Batch(List.copyOf(edits.values()));
        }
        private final class Change {
            final Portal portal;
            final Edit old;
            Change(Portal portal,Edit old){this.portal=portal;this.old=old;}
        }
    }
    public final class Batch {
        private final List<Edit> edits;
        private Batch(List<Edit> edits){this.edits=edits;}
        public int count(){return edits.size();}
        public List<String> changes(){
            var rows=new ArrayList<String>();
            for(var edit:edits)rows.add(edit.portal.label()+" → nuevo: escena "+(edit.destination+1));
            return List.copyOf(rows);
        }
        public void export(File output)throws IOException{
            byte[] rom=StudioRomTerrain.read(base,reference);
            apply(rom);
            StudioRomTerrain.writeVerifiedPatch(base,reference,rom,output);
        }
        void apply(byte[] rom)throws IOException{
            // Validate all original entries first; no partial output on failure.
            for(var edit:edits)if(u16(rom,edit.portal.at)!=edit.portal.destination)
                throw new IOException("Cambió una transición original.");
            for(var edit:edits){
                rom[edit.portal.at]=(byte)edit.destination;
                rom[edit.portal.at+1]=(byte)(edit.destination>>>8);
            }
        }
    }
    public final class Edit {
        private final Portal portal;
        public final int destination;
        private Edit(Portal portal,int destination){this.portal=portal;this.destination=destination;}
        public void export(File output)throws IOException{new Batch(List.of(this)).export(output);}
    }
    private static int start(int scene){
        return GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+scene*GbaRomExporter.SCENE_STRIDE;
    }
    private static int object(int scene,int index){
        return start(scene)+GbaRomExporter.SCENE_HEADER_SIZE+index*GbaRomExporter.OBJECT_SIZE;
    }
    private static int u16(byte[] a,int i){return (a[i]&255)|(a[i+1]&255)<<8;}
}
