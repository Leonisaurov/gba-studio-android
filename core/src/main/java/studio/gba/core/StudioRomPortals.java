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
    private final java.util.Map<Integer,Footprint> viable;
    private final List<List<Footprint>> footprints;
    private record Footprint(int x,int y,int w,int h) {
        boolean intersects(int left,int top,int width,int height){
            return w>0&&h>0&&left<x+w&&left+width>x&&top<y+h&&top+height>y;
        }
    }
    private StudioRomPortals(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference reference,
                             List<Portal> portals,java.util.Map<Integer,Footprint> viable,List<List<Footprint>> footprints){
        this.terrain=terrain;this.base=base;this.reference=reference;
        this.portals=List.copyOf(portals);this.viable=java.util.Collections.unmodifiableMap(new LinkedHashMap<>(viable));this.footprints=List.copyOf(footprints);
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
        var good=new LinkedHashMap<Integer,Footprint>();
        var footprints=new ArrayList<List<Footprint>>();
        for(int scene=0;scene<count;scene++){
            int start=start(scene);
            var tileMap=terrain.scenes().get(scene);
            int found=0;Footprint spawn=null;
            var localObjects=new ArrayList<Footprint>();
            for(int i=0;i<u16(rom,start+2);i++){
                int obj=object(scene,i);
                int x=u16(rom,obj),y=u16(rom,obj+2),w=u16(rom,obj+4),h=u16(rom,obj+6);
                localObjects.add(new Footprint(x,y,w,h));
                if(u16(rom,obj+10)==GameObject.Kind.HERO.ordinal()){
                    found++;
                    if(terrain.clearSpawnTerrain(tileMap,x,y,w,h))spawn=localObjects.get(i);
                }
            }
            if(found==1&&spawn!=null)good.put(scene,spawn);
            footprints.add(List.copyOf(localObjects));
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
        return new StudioRomPortals(terrain,base,ref,all,good,footprints);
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
        for(int scene:viable.keySet())if(scene!=portal.scene&&scene!=portal.destination)result.add(scene);
        return List.copyOf(result);
    }
    public Edit plan(Portal portal,int destination)throws IOException{
        if(!portals.contains(portal)||!alternatives(portal).contains(destination))
            throw new IOException("El destino debe tener un personaje inicial dentro del mapa y sin tiles sólidos encima.");
        return new Edit(portal,destination,portal.x,portal.y);
    }
    public Draft newDraft(){return new Draft();}
    public final class Draft {
        private final LinkedHashMap<Portal,Edit> edits=new LinkedHashMap<>();
        private final ArrayDeque<Change> undo=new ArrayDeque<>();
        private long revision;
        StudioRomTerrain terrain(){return terrain;}
        public final class Proposal {
            private final Portal portal;
            private final long reviewedRevision;
            public final int x,y,destination;
            private Proposal(Portal portal,int destination,int x,int y){
                this.portal=portal;this.destination=destination;this.x=x;this.y=y;
                reviewedRevision=revision;
            }
            private Draft owner(){return Draft.this;}
        }

        /** Null coordinates keep the exact current position, including off-grid positions.
         * Restore uses the exact original position, not a rounded tile coordinate. */
        public Proposal preview(Portal portal,int destination,Integer tileX,Integer tileY,boolean restorePosition)throws IOException{
            if(!portals.contains(portal))throw new IOException("Portal de otra ROM.");
            if(destination!=portal.destination)plan(portal,destination);
            int x=x(portal),y=y(portal);
            if((tileX==null)!=(tileY==null)||restorePosition&&tileX!=null)
                throw new IOException("Indica ambas coordenadas o deja ambas vacías.");
            if(restorePosition){x=portal.x;y=portal.y;}
            else if(tileX!=null){
                var scene=terrain.scenes().get(portal.scene);
                if(tileX<0||tileY<0||tileX>=scene.width||tileY>=scene.height)
                    throw new IOException("Los tiles están fuera del mapa.");
                x=tileX*GameScene.TILE_SIZE;y=tileY*GameScene.TILE_SIZE;
            }
            if(x!=x(portal)||y!=y(portal)){
                if(x!=portal.x||y!=portal.y)verifyPosition(portal,x,y,null);
                for(var other:edits.values())if(other.portal!=portal&&other.portal.scene==portal.scene
                        &&new Footprint(other.x,other.y,other.portal.width,other.portal.height)
                            .intersects(x,y,portal.width,portal.height))
                    throw new IOException("La nueva posición pisa otro portal del borrador.");
            }else if(destination==destination(portal))throw new IOException("El portal no cambió.");
            return new Proposal(portal,destination,x,y);
        }
        public void confirm(Proposal proposal)throws IOException{
            if(proposal==null||proposal.owner()!=this||proposal.reviewedRevision!=revision)
                throw new IOException("El borrador cambió. Revisa el portal de nuevo.");
            save(proposal.portal,proposal.destination,proposal.x,proposal.y);
        }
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

        public int x(Portal portal){return edits.containsKey(portal)?edits.get(portal).x:portal.x;}
        public int y(Portal portal){return edits.containsKey(portal)?edits.get(portal).y:portal.y;}

        public boolean set(Portal portal,int destination)throws IOException{
            if(!portals.contains(portal))throw new IOException("Portal de otra ROM.");
            if(destination(portal)==destination)return false;
            if(destination!=portal.destination)plan(portal,destination);
            return save(portal,destination,x(portal),y(portal));
        }
        /** Move on the tile grid; order and IDs of all scene objects remain unchanged. */
        public boolean move(Portal portal,int tileX,int tileY)throws IOException{
            if(!portals.contains(portal))throw new IOException("Portal de otra ROM.");
            int size=GameScene.TILE_SIZE;
            var scene=terrain.scenes().get(portal.scene);
            if(tileX<0||tileY<0||tileX>=scene.width||tileY>=scene.height)
                throw new IOException("Los tiles están fuera del mapa.");
            int x=tileX*size,y=tileY*size;
            if(x==x(portal)&&y==y(portal))return false;
            verifyPosition(portal,x,y,null);
            for(var other:edits.values())if(other.portal!=portal&&other.portal.scene==portal.scene
                    &&new Footprint(other.x,other.y,other.portal.width,other.portal.height)
                        .intersects(x,y,portal.width,portal.height))throw new IOException("La nueva posición pisa otro portal del borrador.");
            return save(portal,destination(portal),x,y);
        }
        public boolean restorePosition(Portal portal)throws IOException{
            if(!portals.contains(portal))throw new IOException("Portal de otra ROM.");
            return (x(portal)!=portal.x||y(portal)!=portal.y)&&save(portal,destination(portal),portal.x,portal.y);
        }
        private boolean save(Portal portal,int destination,int x,int y){
            revision++;
            undo.addLast(new Change(portal,edits.get(portal)));
            if(undo.size()>128)undo.removeFirst();
            if(destination==portal.destination&&x==portal.x&&y==portal.y)edits.remove(portal);
            else edits.put(portal,new Edit(portal,destination,x,y));
            return true;
        }
        public boolean undo(){
            if(undo.isEmpty())return false;
            revision++;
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
    private void verifyPosition(Portal portal,int x,int y,byte[] patched)throws IOException{
        if(!terrain.clearSpawnTerrain(terrain.scenes().get(portal.scene),x,y,portal.width,portal.height,patched))
            throw new IOException("La huella del portal debe caber en suelo no sólido.");
        var objects=footprints.get(portal.scene);
        for(int i=0;i<objects.size();i++)if(i!=portal.object
                &&objects.get(i).intersects(x,y,portal.width,portal.height))
            throw new IOException("La nueva posición pisa otro objeto de la escena.");
    }

    public final class Batch {
        private final List<Edit> edits;
        private Batch(List<Edit> edits){this.edits=edits;}
        public int count(){return edits.size();}
        public List<String> changes(){
            var rows=new ArrayList<String>();
            for(var edit:edits)rows.add(edit.portal.label()
                    +(edit.destination==edit.portal.destination?"":" · Nuevo destino: escena "+(edit.destination+1))
                    +(edit.moved()?" · Nueva posición: ("+edit.x+", "+edit.y+") px":""));
            return List.copyOf(rows);
        }
        public void export(File output)throws IOException{
            byte[] rom=StudioRomTerrain.read(base,reference);
            apply(rom);
            StudioRomTerrain.writeVerifiedPatch(base,reference,rom,output);
        }
        void apply(byte[] rom)throws IOException{
            // Validate all original entries and combined terrain first.
            for(var edit:edits){
                var portal=edit.portal;
                int obj=object(portal.scene,portal.object);
                if(u16(rom,portal.at)!=portal.destination||u16(rom,obj)!=portal.x||u16(rom,obj+2)!=portal.y)
                    throw new IOException("Cambió un portal original.");
                if(edit.moved())verifyPosition(portal,edit.x,edit.y,rom);
                if(edit.destination!=portal.destination){
                    var spawn=viable.get(edit.destination);
                    if(spawn==null||!terrain.clearSpawnTerrain(terrain.scenes().get(edit.destination),
                            spawn.x,spawn.y,spawn.w,spawn.h,rom))
                        throw new IOException("El terreno combinado bloquea al personaje inicial del destino.");
                }
            }
            for(var edit:edits){
                var portal=edit.portal;
                write16(rom,portal.at,edit.destination);
                if(edit.moved()){
                    int obj=object(portal.scene,portal.object);
                    write16(rom,obj,edit.x);
                    write16(rom,obj+2,edit.y);
                }
            }
        }
    }
    public final class Edit {
        private final Portal portal;
        public final int destination;
        private final int x,y;
        private Edit(Portal portal,int destination,int x,int y){this.portal=portal;this.destination=destination;this.x=x;this.y=y;}
        private boolean moved(){return x!=portal.x||y!=portal.y;}
        public void export(File output)throws IOException{new Batch(List.of(this)).export(output);}
    }
    private static int start(int scene){
        return GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+scene*GbaRomExporter.SCENE_STRIDE;
    }
    private static int object(int scene,int index){
        return start(scene)+GbaRomExporter.SCENE_HEADER_SIZE+index*GbaRomExporter.OBJECT_SIZE;
    }
    private static void write16(byte[] a,int i,int value){a[i]=(byte)value;a[i+1]=(byte)(value>>>8);}
    private static int u16(byte[] a,int i){return (a[i]&255)|(a[i+1]&255)<<8;}
}
