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
    private static void navigation(File path) throws IOException {
        var oneWay = read(path,fixture());
        var first = RomMapNavigation.start(oneWay,oneWay.get(1));
        check(first.back()==null&&first.connections().size()==1,"first map and one outgoing edge");
        var edge=first.connections().get(0);
        check(edge.target==oneWay.get(2)&&edge.direction==3&&edge.displacement==-8,"signed directed link only");
        check(edge.label().contains(edge.target.label())&&edge.label().endsWith("Desplazamiento -8"),"destination row");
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
            navigation(p);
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
