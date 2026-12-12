import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import studio.gba.core.FireRedMapCatalog;

final class RasterFixtureHarness {
    private static void check(boolean b,String reason){if(!b)throw new AssertionError(reason);}
    private static void rejects(File f)throws IOException{
        try{FireRedMapCatalog.index(f);}catch(IOException expected){return;}
        throw new AssertionError("catalog accepted wrong identity");
    }
    public static void main(String[] args)throws Exception{
        File source=new File(args[0]);
        byte[] bytes=Files.readAllBytes(source.toPath());
        if(args[1].equals("production")){
            rejects(source);
            return;
        }
        var catalog=FireRedMapCatalog.index(source);
        check(catalog.size()==7,"catalog size");
        var row=FireRedMapCatalog.open(source,4,0);
        var e=row.entry;
        check(e.label().equals("Mapa 4 · 0 (6 × 4)")&&e.layoutId==2,"read-only label");
        check(e.objects==1&&e.warps==1&&e.backgroundEvents==1&&e.coordinateEvents==0,"counts");
        check(row.structure.cells.size()==24&&row.structure.overlays.size()==3,"geometry and overlays");
        check(e.links.size()==1,"link count");
        var link=e.links.get(0);
        check(link.group==4&&link.map==1&&link.direction==3&&link.offset==-2,"directed connection");
        var cell=row.structure.cell(2,1);
        check(cell.metatileId==18&&cell.elevation==5&&cell.collision==1,"touch cell value");
        var pixels=FireRedMapCatalog.preview(source,4,0);
        check(pixels.backgroundArgb!=null&&pixels.backgroundArgb.length==6*4*256,"raster dimensions");
        check(pixels.backgroundArgb[8*96+8]==0xffff0000&&pixels.backgroundArgb[8*96+24]==0xff0000ff,
            "known primary and secondary palette witnesses");
        var refused=FireRedMapCatalog.preview(source,4,2);
        check(refused.backgroundArgb==null&&refused.map.structure.cells.size()==24&&refused.map.entry.layoutId==3,
            "callback refusal retains geometry");
        check(Arrays.equals(bytes,Files.readAllBytes(source.toPath())),"source mutated");
        var altered=Files.createTempFile("altered-authored-catalog", ".gba");
        try{bytes[0x1800]^=1;Files.write(altered,bytes);rejects(altered.toFile());}
        finally{Files.delete(altered);}
        System.out.println("STUDIO_MAP_RASTER_FIXTURE_OK");
    }
}
