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

/** Offline terrain-only BPS for ROMs from the exact bundled standalone Studio runtime. */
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

    public Edit plan(Scene scene,TileRectangle area,int tile)throws IOException{
        if(!scenes.contains(scene)||area==null||area.right>=scene.width||area.bottom>=scene.height
                ||tile<0||tile>tileCount())throw new IOException("Zona o tile fuera del mapa.");
        int changed=0;
        for(int y=area.top;y<=area.bottom;y++)for(int x=area.left;x<=area.right;x++){
            int old=scene.tile(x,y);
            if(flags[old]!=flags[tile])throw new IOException("El reemplazo cambiaría la colisión, fricción o rebote.");
            if(old!=tile)changed++;
        }
        if(changed==0)throw new IOException("La zona ya tiene ese tile.");
        return new Edit(scene,area,tile,changed);
    }

    public final class Edit {
        private final Scene scene;
        private final TileRectangle area;
        private final int tile;
        public final int changed;
        private Edit(Scene scene,TileRectangle area,int tile,int changed){
            this.scene=scene;this.area=area;this.tile=tile;this.changed=changed;
        }
        public void export(File destination)throws IOException{
            byte[] compiled=read(base,reference);
            for(int y=area.top;y<=area.bottom;y++)
                java.util.Arrays.fill(compiled,scene.start+y*scene.width+area.left,
                        scene.start+y*scene.width+area.right+1,(byte)tile);
            Path staged=Files.createTempFile(destination.toPath().toAbsolutePath().getParent(),".studio-terrain-",".gba");
            try{
                Files.write(staged,compiled);
                if(CompiledBpsExport.export(base,reference,staged.toFile(),destination).noOp)
                    throw new IOException("La zona no cambió.");
            }finally{Files.deleteIfExists(staged);}
        }
    }
    private static byte[] read(File base,CompiledBpsExport.Reference pinned)throws IOException{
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
