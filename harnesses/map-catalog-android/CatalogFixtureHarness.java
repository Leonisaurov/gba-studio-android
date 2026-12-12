import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import studio.gba.core.BedroomCollisionDraft;
import studio.gba.core.FireRedMapCatalog;
import studio.gba.core.FireRedMapReader;

final class CatalogFixtureHarness {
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
        check(catalog.size()==6,"catalog size");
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
        check(FireRedMapCatalog.open(source,4,1).entry.label().equals("Mapa 4 · 1 (12 × 9)"),"Bedroom label");
        check(FireRedMapReader.inspect(source).supported,"Bedroom editor prerequisite");
        var preview=FireRedMapReader.preview(source);
        var draft=new BedroomCollisionDraft(preview);
        check(draft.editingAvailable()&&!draft.hasEdits(),"Bedroom starts with empty draft");
        draft.select(preview.structure.map.cell(8,7));
        check(draft.canBlock(),"Bedroom vetted-cell edit availability");
        check(Arrays.equals(bytes,Files.readAllBytes(source.toPath())),"source mutated");
        var altered=Files.createTempFile("altered-authored-catalog", ".gba");
        try{bytes[0x1800]^=1;Files.write(altered,bytes);rejects(altered.toFile());}
        finally{Files.delete(altered);}
        System.out.println("STUDIO_MAP_CATALOG_FIXTURE_OK");
    }
}
