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
    private final int[][] tilePixels;
    private final int[] atlasWords;
    private final byte[][] atlasArt;
    private static final int CUSTOM_PIXEL=1;
    private static final int[] VISUAL_PALETTE={
        0x0000,0x1c64,0x38ea,0x59b0,0x6e96,0x2165,0x3269,0x3f10,
        0x636a,0x4626,0x61a7,0x6eac,0x26ff,0x35be,0x2cf5,0x73df
    };
    private StudioRomTerrain(File base,CompiledBpsExport.Reference reference,List<Scene> scenes,int[] flags,int[][] tilePixels,int[] atlasWords,byte[][] atlasArt) {
        this.base=base;this.reference=reference;this.scenes=List.copyOf(scenes);this.flags=flags;this.tilePixels=tilePixels;
        this.atlasWords=atlasWords;this.atlasArt=atlasArt;
    }

    public static final class Scene {
        public final int number,width,height;
        private final int start,backgroundWord;
        private final byte[] tiles;
        private Scene(int number,int width,int height,int start,int backgroundWord,byte[] tiles){
            this.number=number;this.width=width;this.height=height;this.start=start;this.backgroundWord=backgroundWord;this.tiles=tiles;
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
        int[][] tilePixels=new int[tiles+1][64];
        flags[0]=2; // Empty cells use the runtime default: non-solid, friction 1, bounce 0.
        int[] atlasWords=new int[tiles+1];
        byte[][] atlasArt=new byte[tiles+1][32];
        for(int i=1;i<=tiles;i++){
            int row=data+8+(i-1)*TILE_RECORD;
            int value=u16(rom,row+2);
            if((value&~0x7f)!=0)throw new IOException("Material del atlas no reconocido.");
            flags[i]=value;
            atlasWords[i]=u16(rom,row);
            System.arraycopy(rom,row+4,atlasArt[i],0,32);
            for(int k=0;k<64;k++){
                int index=((rom[row+4+k/2]&255)>>>((k&1)*4))&15;
                if(index==12)tilePixels[i][k]=CUSTOM_PIXEL;
                else if(index!=0)tilePixels[i][k]=argb(VISUAL_PALETTE[index]);
            }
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
            scenes.add(new Scene(i,width,height,start,u16(rom,at),map));
        }
        return new StudioRomTerrain(base,ref,scenes,flags,tilePixels,atlasWords,atlasArt);
    }

    /** Checks authored tile collision only; does not promise event or enemy safety. */
    boolean clearSpawnTerrain(Scene scene,int x,int y,int width,int height){
        return clearSpawnTerrain(scene,x,y,width,height,null);
    }

    boolean clearSpawnTerrain(Scene scene,int x,int y,int width,int height,byte[] patched){
        int size=GameScene.TILE_SIZE;
        if(!scenes.contains(scene)||x<0||y<0||width<=0||height<=0
                ||(long)x+width>scene.width*size||(long)y+height>scene.height*size)return false;
        // The hero's footprint is half-open, so touching an adjoining solid
        // tile at its outer edge does not make the spawn intersect the tile.
        for(int ty=y/size;ty<=(y+height-1)/size;ty++)
            for(int tx=x/size;tx<=(x+width-1)/size;tx++)
                if((flags[patched==null?scene.tile(tx,ty):patched[scene.start+ty*scene.width+tx]&255]&1)!=0)return false;
        return true;
    }

    private static int argb(int color){
        int r=color&31,g=(color>>>5)&31,b=(color>>>10)&31;
        return 0xff000000|((r<<3|r>>>2)<<16)|((g<<3|g>>>2)<<8)|(b<<3|b>>>2);
    }

    private static int backgroundOffset(Scene scene){
        return GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+scene.number*GbaRomExporter.SCENE_STRIDE;
    }
    private static int quantizeRgb(String input)throws IOException{
        if(input==null||!input.matches("#?[0-9a-fA-F]{6}"))throw new IOException("Usa un color RGB de seis dígitos, por ejemplo #123456.");
        int rgb=Integer.parseInt(input.charAt(0)=='#'?input.substring(1):input,16);
        return ((rgb>>>19)&31)|((rgb>>>11)&31)<<5|((rgb>>>3)&31)<<10;
    }
    /** A fresh 8×8 atlas sample, using the selected scene's background. */
    public int[] tileSwatch(Scene scene,int tile){
        if(!scenes.contains(scene)||tile<0||tile>=tilePixels.length)
            throw new IllegalArgumentException("Escena o tile fuera del atlas.");
        return swatch(tilePixels[tile],argb(scene.backgroundWord),argb(atlasWords[tile]));
    }
    public boolean canRecolorTile(int tile){return canPaintTile(tile)&&hasCustom(atlasArt[tile]);}
    public boolean canPaintTile(int tile){return tile>0&&tile<atlasArt.length;}
    private static boolean hasCustom(byte[] art){
        for(byte value:art)if((value&15)==12||((value>>>4)&15)==12)return true;
        return false;
    }
    private static int pixelColor(int index){
        return index==0?0:index==12?CUSTOM_PIXEL:argb(VISUAL_PALETTE[index]);
    }
    private static int[] decodeArt(byte[] art){
        int[] pixels=new int[64];
        for(int i=0;i<64;i++)pixels[i]=pixelColor((art[i/2]>>>((i&1)*4))&15);
        return pixels;
    }
    private byte[] art(Map<Integer,Byte> state,int tile){
        byte[] art=atlasArt[tile].clone();
        for(int i=0;i<art.length;i++){
            Byte next=state.get(atlasOffset(tile)+4+i);
            if(next!=null)art[i]=next;
        }
        return art;
    }
    private static int word(Map<Integer,Byte> state,int offset,int original){
        Byte low=state.get(offset);
        return low==null?original:(low&255)|((state.get(offset+1)&255)<<8);
    }
    private static int atlasOffset(int tile){return GbaRomExporter.GAME_DATA_OFFSET+8+(tile-1)*TILE_RECORD;}
    private int[] swatch(int[] pixels,int background,int custom){
        int[] sample=pixels.clone();
        for(int i=0;i<sample.length;i++)if(sample[i]==0)sample[i]=background;
        else if(sample[i]==CUSTOM_PIXEL)sample[i]=custom;
        return sample;
    }

    /** A terrain-only snapshot of the bundled visual runtime, not a gameplay frame. */
    public final class RasterPlan {
        private final Scene scene;
        private final Map<Integer,Byte> tiles;
        private final int background;
        private final int[] customColors;
        private final int[][] art;
        private RasterPlan(Scene scene,Map<Integer,Byte> tiles,int background){
            this.scene=scene;this.tiles=tiles;this.background=argb(background);
            customColors=new int[atlasWords.length];
            art=tilePixels.clone();
            for(int i=1;i<customColors.length;i++){
                customColors[i]=argb(word(tiles,atlasOffset(i),atlasWords[i]));
                byte[] packed=art(tiles,i);
                if(!java.util.Arrays.equals(packed,atlasArt[i]))art[i]=decodeArt(packed);
            }

        }
        public int width(){return scene.width*8;}
        public int height(){return scene.height*8;}
        public int[] render(){
            int width=width(), height=height();
            int[] image=new int[width*height];
            for(int y=0;y<scene.height;y++)for(int x=0;x<scene.width;x++){
                int pos=y*scene.width+x;
                Byte override=tiles.get(scene.start+pos);
                int id=(override==null?scene.tiles[pos]:override)&255;
                int[] sprite=art[id];
                int dest=y*8*width+x*8;
                for(int j=0;j<8;j++,dest+=width)for(int i=0;i<8;i++){
                    int color=sprite[j*8+i];
                    image[dest+i]=color==0?background:color==CUSTOM_PIXEL?customColors[id]:color;
                }
            }
            return image;
        }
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
        public final int cells,backgrounds,atlasColors,atlasArtTiles,lines,portals;
        private Patch(Edit terrain,StudioRomDialogue.Batch text,StudioRomPortals.Batch routes){
            this.terrain=terrain;this.text=text;this.routes=routes;
            cells=terrain==null?0:terrain.changed;
            backgrounds=terrain==null?0:terrain.backgrounds;
            atlasColors=terrain==null?0:terrain.atlasColors;
            atlasArtTiles=terrain==null?0:terrain.atlasArtTiles;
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
    public enum AtlasTransform {
        MIRROR_X, MIRROR_Y, ROTATE_RIGHT, ROTATE_LEFT, HALF_TURN,
        MIRROR_MAIN_DIAGONAL, MIRROR_ANTI_DIAGONAL,
        SHIFT_LEFT, SHIFT_RIGHT, SHIFT_UP, SHIFT_DOWN,
        NUDGE_LEFT, NUDGE_RIGHT, NUDGE_UP, NUDGE_DOWN;

        /** Returns an independent tile in row-major order, including transparent index 0. */
        public int[] apply(int[] source) {
            if(source==null||source.length!=64)throw new IllegalArgumentException("El tile debe tener 8 × 8 píxeles.");
            int[] result=new int[64];
            for(int y=0;y<8;y++)for(int x=0;x<8;x++){
                int index=source[y*8+x];
                if(index<0||index>15)throw new IllegalArgumentException("Índice fuera de la paleta del tile.");
                int dst=switch(this){
                    case MIRROR_X -> y*8+7-x;
                    case MIRROR_Y -> (7-y)*8+x;
                    case ROTATE_RIGHT -> x*8+7-y;
                    case ROTATE_LEFT -> (7-x)*8+y;
                    case HALF_TURN -> 63-y*8-x;
                    case MIRROR_MAIN_DIAGONAL -> x*8+y;
                    case MIRROR_ANTI_DIAGONAL -> (7-x)*8+7-y;
                    case SHIFT_LEFT -> y*8+(x+7)%8;
                    case SHIFT_RIGHT -> y*8+(x+1)%8;
                    case SHIFT_UP -> ((y+7)%8)*8+x;
                    case SHIFT_DOWN -> ((y+1)%8)*8+x;
                    // A non-cyclic move drops pixels across the edge. The new
                    // cells keep the default transparent palette index, 0.
                    case NUDGE_LEFT -> x==0 ? -1 : y*8+x-1;
                    case NUDGE_RIGHT -> x==7 ? -1 : y*8+x+1;
                    case NUDGE_UP -> y==0 ? -1 : (y-1)*8+x;
                    case NUDGE_DOWN -> y==7 ? -1 : (y+1)*8+x;
                };
                if(dst>=0)result[dst]=index;
            }
            return result;
        }
    }

    /** Detached stroke history for one open drawing dialog, not the ROM patch history. */
    public static final class AtlasDrawing {
        private static final int MAX_HISTORY=64;
        private final int[] initial;
        private int[] pixels;
        private final java.util.ArrayDeque<int[]> back=new java.util.ArrayDeque<>();
        private final java.util.ArrayDeque<int[]> forward=new java.util.ArrayDeque<>();

        public AtlasDrawing(int[] initial){
            this.initial=validatedCopy(initial);
            pixels=this.initial;
        }
        public int[] snapshot(){return pixels.clone();}
        public int index(int pixel){return pixels[pixel];}
        public boolean isChanged(){return !java.util.Arrays.equals(initial,pixels);}
        public boolean canUndo(){return !back.isEmpty();}
        public boolean canRedo(){return !forward.isEmpty();}

        private static int[] validatedCopy(int[] source){
            if(source==null||source.length!=64)throw new IllegalArgumentException("El tile debe tener 8 × 8 píxeles.");
            int[] copy=source.clone();
            for(int index:copy)if(index<0||index>15)
                throw new IllegalArgumentException("Índice fuera de la paleta del tile.");
            return copy;
        }
        public boolean replace(int[] indices){
            int[] next=validatedCopy(indices);
            if(java.util.Arrays.equals(pixels,next))return false;
            if(back.size()==MAX_HISTORY)back.removeFirst();
            back.addLast(pixels);
            pixels=next;
            forward.clear();
            return true;
        }
        public boolean undo(){
            if(!canUndo())return false;
            forward.addLast(pixels);
            pixels=back.removeLast();
            return true;
        }
        public boolean redo(){
            if(!canRedo())return false;
            back.addLast(pixels);
            pixels=forward.removeLast();
            return true;
        }
    }

    /** Palette-index operations on one editable 8×8 tile, never on the atlas or surrounding maps. */
    public enum AtlasFill {
        PIXEL, CONNECTED, SAME_INDEX, SWAP_INDICES;

        public int[] apply(int[] source,int pixel,int ink){
            if(source==null||source.length!=64||pixel<0||pixel>=64||ink<0||ink>15)
                throw new IllegalArgumentException("Píxel o índice fuera del tile.");
            for(int index:source)if(index<0||index>15)
                throw new IllegalArgumentException("Índice fuera de la paleta del tile.");
            int[] result=source.clone();
            int from=result[pixel];
            if(from==ink)return result;
            result[pixel]=ink;
            if(this==SWAP_INDICES){
                // Read the immutable input so the first substitution never affects the second.
                for(int p=0;p<64;p++){
                    if(source[p]==from)result[p]=ink;
                    else if(source[p]==ink)result[p]=from;
                }
            }else if(this==SAME_INDEX){
                for(int p=0;p<64;p++)if(result[p]==from)result[p]=ink;
            }else if(this==CONNECTED){
                int[] pending=new int[64];
                pending[0]=pixel;
                for(int read=0,written=1;read<written;read++){
                    int p=pending[read];
                    if((p&7)>0)written=fillNeighbor(result,p-1,from,ink,pending,written);
                    if((p&7)<7)written=fillNeighbor(result,p+1,from,ink,pending,written);
                    if(p>=8)written=fillNeighbor(result,p-8,from,ink,pending,written);
                    if(p<56)written=fillNeighbor(result,p+8,from,ink,pending,written);
                }
            }
            return result;
        }

        private static int fillNeighbor(int[] result,int pixel,int from,int ink,int[] pending,int written){
            if(result[pixel]!=from)return written;
            result[pixel]=ink;
            pending[written]=pixel; // Mark on enqueue, so no pixel is admitted twice.
            return written+1;
        }
    }

    public enum Transform { HORIZONTAL, VERTICAL, CLOCKWISE, COUNTERCLOCKWISE, HALF_TURN, REPEAT_FIRST_ROW, REPEAT_FIRST_COLUMN,
        SHIFT_LEFT, SHIFT_RIGHT, SHIFT_UP, SHIFT_DOWN, REPEAT_LAST_ROW, REPEAT_LAST_COLUMN, MAIN_DIAGONAL, OTHER_DIAGONAL }

    public final class Draft {
        private static final int MAX_CELLS=32_768,MAX_STEPS=24,MAX_HISTORY_CELLS=65_536;
        private final Map<Integer,Byte> changes=new HashMap<>();
        private final ArrayDeque<Map<Integer,Byte>> history=new ArrayDeque<>();
        private final ArrayDeque<Map<Integer,Byte>> redoHistory=new ArrayDeque<>();
        private int historyCells;
        private Draft(){}
        private StudioRomTerrain terrain(){return StudioRomTerrain.this;}
        public int count(){int[] art=artCounts();return changes.size()-backgroundCount(changes)-atlasCount()-art[0]+art[1];}
        private int backgroundCount(Map<Integer,Byte> state){
            int count=0;
            for(Scene s:scenes)if(state.containsKey(backgroundOffset(s)))count++;
            return count;
        }
        private int atlasCount(){
            int count=0;
            for(int i=1;i<atlasWords.length;i++)if(changes.containsKey(atlasOffset(i)))count++;
            return count;
        }
        private int backgroundWord(Scene scene){
            if(!scenes.contains(scene))throw new IllegalArgumentException("Escena de otra ROM.");
            return word(changes,backgroundOffset(scene),scene.backgroundWord);
        }
        public int backgroundArgb(Scene scene){return argb(backgroundWord(scene));}
        public int[] tileSwatch(Scene scene,int tile){
            if(tile<0||tile>=tilePixels.length)throw new IllegalArgumentException("Tile fuera del atlas.");
            return swatch(decodeArt(art(changes,tile)),backgroundArgb(scene),argb(tile==0?0:word(changes,atlasOffset(tile),atlasWords[tile])));
        }
        public RasterPlan rasterBackground(Scene scene,String color)throws IOException{
            int current=backgroundWord(scene);
            return new RasterPlan(scene,Map.copyOf(changes),(current&0x8000)|quantizeRgb(color));
        }
        public void addBackground(Scene scene,String color)throws IOException{
            int current=backgroundWord(scene),word=(current&0x8000)|quantizeRgb(color);
            if(current==word)throw new IOException("El fondo ya tiene ese color en la paleta GBA.");
            addWord(backgroundOffset(scene),scene.backgroundWord,word);
        }
        public boolean canRecolorTileNow(int tile){return canPaintTile(tile)&&hasCustom(art(changes,tile));}
        public int[] atlasIndices(int tile){
            if(!canPaintTile(tile))throw new IllegalArgumentException("Tile fuera del atlas.");
            byte[] packed=art(changes,tile);
            int[] indices=new int[64];
            for(int i=0;i<64;i++)indices[i]=(packed[i/2]>>>((i&1)*4))&15;
            return indices;
        }
        /** Copies only current artwork indices into a detached preview, not metadata or draft history. */
        public int[] atlasCopyPreview(int source,int destination)throws IOException{
            if(!canPaintTile(source)||!canPaintTile(destination)||source==destination)
                throw new IOException("Elige dos tiles editables distintos.");
            return atlasIndices(source);
        }
        public int atlasInk(Scene scene,int tile,int index){
            if(!canPaintTile(tile)||index<0||index>15)throw new IllegalArgumentException("Tile o paleta fuera del atlas.");
            return index==0?backgroundArgb(scene):index==12?argb(word(changes,atlasOffset(tile),atlasWords[tile])):pixelColor(index);
        }
        private int[] artCounts(){
            int bytes=0,sprites=0;
            for(int tile=1;tile<atlasArt.length;tile++){
                int before=bytes,offset=atlasOffset(tile)+4;
                for(int i=0;i<32;i++)if(changes.containsKey(offset+i))bytes++;
                if(bytes!=before)sprites++;
            }
            return new int[]{bytes,sprites};
        }
        public void addAtlasArt(int tile,int[] indices)throws IOException{
            if(!canPaintTile(tile)||indices==null||indices.length!=64)throw new IOException("El tile debe tener 8 × 8 píxeles.");
            byte[] current=art(changes,tile);
            int offset=atlasOffset(tile)+4,total=changes.size();
            Map<Integer,Byte> selected=new HashMap<>();
            for(int i=0;i<32;i++){
                int lo=indices[i*2],hi=indices[i*2+1];
                if(lo<0||lo>15||hi<0||hi>15)throw new IOException("Índice de paleta fuera de rango.");
                byte next=(byte)(lo|hi<<4);
                if(next==current[i])continue;
                selected.put(offset+i,next==atlasArt[tile][i]?null:next);
                if(current[i]==atlasArt[tile][i])total++;
                if(next==atlasArt[tile][i])total--;
            }
            if(selected.isEmpty())throw new IOException("El dibujo del tile no cambió.");
            if(total>MAX_CELLS||history.size()>=MAX_STEPS||selected.size()>MAX_HISTORY_CELLS-historyCells)
                throw new IOException("Deshaz un cambio o empieza otro borrador.");
            applySelection(selected);
        }
        private int atlasWord(int tile)throws IOException{
            if(!canRecolorTileNow(tile))throw new IOException("Este tile no contiene píxeles de color personalizado.");
            return word(changes,atlasOffset(tile),atlasWords[tile]);
        }
        public int atlasArgb(int tile)throws IOException{return argb(atlasWord(tile));}
        public RasterPlan rasterAtlasColor(Scene scene,int tile,String color)throws IOException{
            int background=backgroundWord(scene),value=(atlasWord(tile)&0x8000)|quantizeRgb(color);
            Map<Integer,Byte> shown=new HashMap<>(changes);
            int offset=atlasOffset(tile);
            shown.put(offset,(byte)value);shown.put(offset+1,(byte)(value>>>8));
            return new RasterPlan(scene,Map.copyOf(shown),background);
        }
        public void addAtlasColor(int tile,String color)throws IOException{
            int current=atlasWord(tile),value=(current&0x8000)|quantizeRgb(color);
            if(current==value)throw new IOException("El tile ya tiene ese color en la paleta GBA.");
            addWord(atlasOffset(tile),atlasWords[tile],value);
        }
        private void addWord(int offset,int original,int word)throws IOException{
            if((!changes.containsKey(offset)&&changes.size()>MAX_CELLS-2)
                    ||history.size()>=MAX_STEPS||historyCells>MAX_HISTORY_CELLS-2)
                throw new IOException("Deshaz un cambio o empieza otro borrador.");
            Map<Integer,Byte> selected=new HashMap<>();
            selected.put(offset,word==original?null:(byte)word);
            selected.put(offset+1,word==original?null:(byte)(word>>>8));
            applySelection(selected);
        }
        public boolean canUndo(){return !history.isEmpty();}
        public boolean canRedo(){return !redoHistory.isEmpty();}
        public int tile(Scene scene,int x,int y){
            if(!scenes.contains(scene))throw new IllegalArgumentException("Escena de otra ROM.");
            int original=scene.tile(x,y);
            Byte updated=changes.get(scene.start+y*scene.width+x);
            return updated==null?original:updated&255;
        }
        public int preview(Scene scene,TileRectangle area,int tile)throws IOException{
            return preview(scene,area,tile,null);
        }
        public int preview(Scene scene,TileRectangle area,int tile,Integer source)throws IOException{
            return selection(scene,area,tile,source,null).size();
        }
        public int previewConnected(Scene scene,TileRectangle area,int tile,int x,int y)throws IOException{
            return connectedSelection(scene,area,tile,x,y).size();
        }
        private Map<Integer,Byte> rimSelection(Scene scene,TileRectangle area,int tile,boolean interior)throws IOException{
            requireArea(scene,area,tile);
            int columns=area.columns(),rows=area.rows();
            if(interior&&(columns<3||rows<3))throw new IOException("La zona necesita al menos 3 × 3 casillas para tener interior.");
            var selected=new boolean[columns*rows];
            for(int y=0;y<rows;y++)for(int x=0;x<columns;x++)
                selected[y*columns+x]=interior==(x>0&&x<columns-1&&y>0&&y<rows-1);
            return selection(scene,area,tile,null,selected);
        }
        public int previewOutline(Scene scene,TileRectangle area,int tile)throws IOException{
            return rimSelection(scene,area,tile,false).size();
        }
        public RasterPlan rasterOutline(Scene scene,TileRectangle area,int tile)throws IOException{
            return rasterWith(scene,rimSelection(scene,area,tile,false));
        }
        public void addOutline(Scene scene,TileRectangle area,int tile)throws IOException{
            applySelection(rimSelection(scene,area,tile,false));
        }
        public int previewInterior(Scene scene,TileRectangle area,int tile)throws IOException{
            return rimSelection(scene,area,tile,true).size();
        }
        public RasterPlan rasterInterior(Scene scene,TileRectangle area,int tile)throws IOException{
            return rasterWith(scene,rimSelection(scene,area,tile,true));
        }
        public void addInterior(Scene scene,TileRectangle area,int tile)throws IOException{
            applySelection(rimSelection(scene,area,tile,true));
        }
        private Map<Integer,Byte> checkerSelection(Scene scene,TileRectangle area,int tile,
                boolean includeTopLeft)throws IOException{
            requireArea(scene,area,tile);
            int columns=area.columns(),rows=area.rows();
            var mask=new boolean[columns*rows];
            for(int y=0;y<rows;y++)for(int x=0;x<columns;x++)
                mask[y*columns+x]=includeTopLeft==(((x+y)&1)==0);
            return selection(scene,area,tile,null,mask);
        }
        public int previewChecker(Scene scene,TileRectangle area,int tile,boolean includeTopLeft)throws IOException{
            return checkerSelection(scene,area,tile,includeTopLeft).size();
        }
        public RasterPlan rasterChecker(Scene scene,TileRectangle area,int tile,boolean includeTopLeft)throws IOException{
            return rasterWith(scene,checkerSelection(scene,area,tile,includeTopLeft));
        }
        public void addChecker(Scene scene,TileRectangle area,int tile,boolean includeTopLeft)throws IOException{
            applySelection(checkerSelection(scene,area,tile,includeTopLeft));
        }
        private Map<Integer,Byte> connectedSelection(Scene scene,TileRectangle area,int target,int x,int y)throws IOException{
            requireArea(scene,area,target);
            if(x<area.left||x>area.right||y<area.top||y>area.bottom)
                throw new IOException("La primera esquina queda fuera de la zona.");
            int source=tile(scene,x,y);
            int width=area.columns(),height=area.rows();
            boolean[] connected=new boolean[width*height];
            int seed=(y-area.top)*width+x-area.left;
            ArrayDeque<Integer> pending=new ArrayDeque<>();
            connected[seed]=true;pending.add(seed);
            while(!pending.isEmpty()){
                int at=pending.remove(),col=at%width,row=at/width;
                if(col>0)visit(scene,area,source,at-1,width,connected,pending);
                if(col+1<width)visit(scene,area,source,at+1,width,connected,pending);
                if(row>0)visit(scene,area,source,at-width,width,connected,pending);
                if(row+1<height)visit(scene,area,source,at+width,width,connected,pending);
            }
            return selection(scene,area,target,source,connected);
        }
        private void visit(Scene scene,TileRectangle area,int source,int at,int width,
                boolean[] connected,ArrayDeque<Integer> pending){
            if(!connected[at]&&tile(scene,area.left+at%width,area.top+at/width)==source){
                connected[at]=true;pending.add(at);
            }
        }
        private Map<Integer,Byte> selection(Scene scene,TileRectangle area,int tile,Integer source,
                boolean[] connected)throws IOException{
            requireArea(scene,area,tile);
            if(source!=null&&(source<0||source>tileCount()))throw new IOException("Tile de origen fuera del atlas.");
            Map<Integer,Byte> selected=new HashMap<>();
            int total=changes.size();
            for(int y=area.top;y<=area.bottom;y++)for(int x=area.left;x<=area.right;x++){
                if(connected!=null&&!connected[(y-area.top)*area.columns()+x-area.left])continue;
                int original=scene.tile(x,y),key=scene.start+y*scene.width+x;
                Byte override=changes.get(key);
                int old=override==null?original:override&255;
                if(source!=null&&old!=source)continue;
                if(flags[old]!=flags[tile])throw new IOException("El reemplazo cambiaría la colisión, fricción o rebote.");
                if(old==tile)continue;
                selected.put(key,tile==original?null:(byte)tile);
                if(override==null)total++;
                else if(tile==original)total--;
            }
            if(selected.isEmpty())throw new IOException(source==null?"La zona ya tiene ese tile.":"No hay tiles del tipo elegido para cambiar.");
            requireBudget(selected.size(),total);
            return selected;
        }
        private void requireBudget(int selected,int total)throws IOException{
            if(total>MAX_CELLS)throw new IOException("Reduce los cambios pendientes del borrador.");
            if(history.size()>=MAX_STEPS||selected>MAX_HISTORY_CELLS-historyCells)
                throw new IOException("El historial está lleno. Deshaz una zona o empieza otro borrador.");
        }
        private Map<Integer,Byte> swapSelection(Scene scene,TileRectangle area,int first,int second)throws IOException{
            requireArea(scene,area,first);
            requireArea(scene,area,second);
            if(first==second)throw new IOException("Elige dos tiles distintos.");
            if(flags[first]!=flags[second])throw new IOException("El intercambio cambiaría la colisión, fricción o rebote.");
            Map<Integer,Byte> selected=new HashMap<>();
            int total=changes.size();
            for(int y=area.top;y<=area.bottom;y++)for(int x=area.left;x<=area.right;x++){
                int key=scene.start+y*scene.width+x,original=scene.tile(x,y);
                Byte override=changes.get(key);
                int current=override==null?original:override&255;
                if(current!=first&&current!=second)continue;
                int next=current==first?second:first;
                selected.put(key,next==original?null:(byte)next);
                if(override==null)total++;
                else if(next==original)total--;
            }
            if(selected.isEmpty())throw new IOException("La zona no contiene ninguno de esos tiles.");
            requireBudget(selected.size(),total);
            return selected;
        }
        public int previewSwap(Scene scene,TileRectangle area,int first,int second)throws IOException{
            return swapSelection(scene,area,first,second).size();
        }
        public RasterPlan rasterSwap(Scene scene,TileRectangle area,int first,int second)throws IOException{
            return rasterWith(scene,swapSelection(scene,area,first,second));
        }
        public void addSwap(Scene scene,TileRectangle area,int first,int second)throws IOException{
            applySelection(swapSelection(scene,area,first,second));
        }
        private Map<Integer,Byte> transformSelection(Scene scene,TileRectangle area,Transform axis)throws IOException{
            requireArea(scene,area,0);
            if(axis==null)throw new IOException("Elige cómo transformar la zona.");
            if((axis==Transform.CLOCKWISE||axis==Transform.COUNTERCLOCKWISE
                    ||axis==Transform.MAIN_DIAGONAL||axis==Transform.OTHER_DIAGONAL)&&area.columns()!=area.rows())
                throw new IOException("Esta transformación requiere una zona cuadrada.");
            Map<Integer,Byte> selected=new HashMap<>();
            int total=changes.size();
            for(int y=area.top;y<=area.bottom;y++)for(int x=area.left;x<=area.right;x++){
                int dx=x-area.left,dy=y-area.top;
                int sx=switch(axis){
                    case HORIZONTAL,HALF_TURN->area.right-dx;
                    case CLOCKWISE,MAIN_DIAGONAL->area.left+dy;
                    case COUNTERCLOCKWISE,OTHER_DIAGONAL->area.right-dy;
                    case REPEAT_FIRST_COLUMN->area.left;
                    case REPEAT_LAST_COLUMN->area.right;
                    case SHIFT_LEFT->x==area.right?area.left:x+1;
                    case SHIFT_RIGHT->x==area.left?area.right:x-1;
                    default->x;
                };
                int sy=switch(axis){
                    case VERTICAL,HALF_TURN->area.bottom-dy;
                    case CLOCKWISE,OTHER_DIAGONAL->area.bottom-dx;
                    case COUNTERCLOCKWISE,MAIN_DIAGONAL->area.top+dx;
                    case REPEAT_FIRST_ROW->area.top;
                    case REPEAT_LAST_ROW->area.bottom;
                    case SHIFT_UP->y==area.bottom?area.top:y+1;
                    case SHIFT_DOWN->y==area.top?area.bottom:y-1;
                    default->y;
                };
                int current=tile(scene,x,y),next=tile(scene,sx,sy);
                if(current==next)continue;
                if(flags[current]!=flags[next])
                    throw new IOException("La transformación cambiaría la colisión, fricción o rebote.");
                int key=scene.start+y*scene.width+x,original=scene.tile(x,y);
                selected.put(key,next==original?null:(byte)next);
                if(!changes.containsKey(key))total++;
                else if(next==original)total--;
            }
            if(selected.isEmpty())throw new IOException("La transformación no cambia ninguna casilla.");
            requireBudget(selected.size(),total);
            return selected;
        }
        public int previewTransform(Scene scene,TileRectangle area,Transform axis)throws IOException{
            return transformSelection(scene,area,axis).size();
        }
        public RasterPlan rasterTransform(Scene scene,TileRectangle area,Transform axis)throws IOException{
            return rasterWith(scene,transformSelection(scene,area,axis));
        }
        public void addTransform(Scene scene,TileRectangle area,Transform axis)throws IOException{
            applySelection(transformSelection(scene,area,axis));
        }
        private static void replace(Map<Integer,Byte> target,Integer key,Byte value){
            if(value==null)target.remove(key);
            else target.put(key,value);
        }
        public void add(Scene scene,TileRectangle area,int tile)throws IOException{
            add(scene,area,tile,null);
        }
        public void add(Scene scene,TileRectangle area,int tile,Integer source)throws IOException{
            applySelection(selection(scene,area,tile,source,null));
        }
        public void addConnected(Scene scene,TileRectangle area,int tile,int x,int y)throws IOException{
            applySelection(connectedSelection(scene,area,tile,x,y));
        }
        private Map<Integer,Byte> exchangeSelection(Map<Integer,Byte> selected){
            Map<Integer,Byte> before=new HashMap<>();
            selected.forEach((key,value)->{
                before.put(key,changes.get(key));
                replace(changes,key,value);
            });
            return before;
        }
        private void applySelection(Map<Integer,Byte> selected){
            history.push(exchangeSelection(selected));
            historyCells+=selected.size();
            redoHistory.clear();
        }
        public boolean undo(){
            if(!canUndo())return false;
            Map<Integer,Byte> previous=history.pop();
            historyCells-=previous.size();
            redoHistory.push(exchangeSelection(previous));
            return true;
        }
        public boolean redo(){
            if(!canRedo())return false;
            Map<Integer,Byte> next=redoHistory.pop();
            // A redo restores an already-budgeted transition. A fresh edit drops the forward history.
            history.push(exchangeSelection(next));
            historyCells+=next.size();
            return true;
        }
        public RasterPlan raster(Scene scene){
            if(!scenes.contains(scene))throw new IllegalArgumentException("Escena de otra ROM.");
            return new RasterPlan(scene,Map.copyOf(changes),backgroundWord(scene));
        }
        /** Render a validated selection without editing the draft or reserving undo history. */
        public RasterPlan rasterSelection(Scene scene,TileRectangle area,int tile)throws IOException{
            return rasterSelection(scene,area,tile,null);
        }
        public RasterPlan rasterSelection(Scene scene,TileRectangle area,int tile,Integer source)throws IOException{
            return rasterWith(scene,selection(scene,area,tile,source,null));
        }
        public RasterPlan rasterConnected(Scene scene,TileRectangle area,int tile,int x,int y)throws IOException{
            return rasterWith(scene,connectedSelection(scene,area,tile,x,y));
        }
        private RasterPlan rasterWith(Scene scene,Map<Integer,Byte> selected){
            Map<Integer,Byte> shown=new HashMap<>(changes);
            selected.forEach((key,value)->replace(shown,key,value));
            return new RasterPlan(scene,Map.copyOf(shown),backgroundWord(scene));
        }
        public Edit prepare()throws IOException{
            if(changes.isEmpty())throw new IOException("El borrador no tiene cambios.");
            int[] art=artCounts();
            return new Edit(Map.copyOf(changes),backgroundCount(changes),atlasCount(),art[0],art[1]);
        }
    }

    public final class Edit {
        private final Map<Integer,Byte> changes;
        public final int changed,backgrounds,atlasColors,atlasArtTiles;
        private Edit(Map<Integer,Byte> changes,int backgrounds,int atlasColors,int artBytes,int atlasArtTiles){
            this.changes=changes;this.backgrounds=backgrounds;this.atlasColors=atlasColors;this.atlasArtTiles=atlasArtTiles;
            this.changed=changes.size()-2*(backgrounds+atlasColors)-artBytes;
        }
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
