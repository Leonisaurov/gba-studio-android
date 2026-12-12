package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import app.gbafangame.editor.BpsPatch;
import app.gbafangame.editor.CompiledBpsExport;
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
    private static void synthetic() throws IOException{
        File p=File.createTempFile("studio-map-catalog-test",".gba");
        try{
            var e=read(p,fixture());
            check(e.size()==3&&e.get(0).objects==1&&e.get(0).mapScripts,"group and raw event rows");
            check(e.get(0).layoutId==e.get(1).layoutId&&e.get(1).layoutId!=e.get(2).layoutId,"shared layout identities");
            var l=e.get(1).links.get(0);
            check(l.offset==-8&&l.group==1&&l.map==0&&l.direction==3,"signed directed connection");
            String[] directions={"Sur","Norte","Oeste","Este","Sumergirse","Emerger"};
            for(int direction=1;direction<=directions.length;direction++){
                var link=read(p,fixture().put(ROW,(byte)direction)).get(1).links.get(0);
                check(link.label().equals(directions[direction-1]+" · Mapa 1 · 0"),"label and exact destination");
                check(link.map==0&&link.group==1&&link.offset==-8,"navigation does not rewrite connection");
            }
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
        }finally{Files.delete(p.toPath());}
    }
    private static ByteBuffer warpFixture(){
        ByteBuffer b=fixture();
        b.put(0x301,(byte)1); b.putInt(0x308,pointer(0x3a0));
        b.putShort(0x3a0,(short)7); b.putShort(0x3a2,(short)8);
        b.put(0x3a4,(byte)2); b.put(0x3a5,(byte)1); b.put(0x3a7,(byte)1);
        b.putInt(TWO+4,pointer(0x470));
        b.put(0x471,(byte)2); b.putInt(0x478,pointer(0x490));
        b.putShort(0x498,(short)3); b.putShort(0x49a,(short)2);
        return b;
    }

    private static FireRedMapCatalog.WarpDestination warp(File path,ByteBuffer b,int slot)throws IOException{
        Files.write(path.toPath(),b.array());
        try(RandomAccessFile file=new RandomAccessFile(path,"r")){
            return FireRedMapCatalog.inspectWarpSchema(file,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1},2,0,0,slot);
        }
    }

    private static void warpKind(File p, ByteBuffer b, FireRedMapCatalog.WarpKind kind)throws IOException{
        var result=warp(p,b,0);
        check(result.kind==kind&&result.targetX==null&&result.targetY==null,"warp classification "+kind);
    }

    private static void warps()throws IOException{
        File p=File.createTempFile("studio-warp-test",".gba");
        try{
            var good=warp(p,warpFixture(),0);
            check(good.kind==FireRedMapCatalog.WarpKind.STATIC
                &&good.sourceX==7&&good.sourceY==8&&good.group==1&&good.map==0&&good.warp==1
                &&good.targetX==3&&good.targetY==2,"exact destination slot coordinates");
            check(MapWarpInspection.description(good).equals("Destino fijo · Mapa 1 · 0\nAcceso 2 · 3, 2"),
                "static detail names parsed target and exact coordinate");
            check(MapWarpInspection.canNavigate(good,true)&&!MapWarpInspection.canNavigate(good,false),
                "destination shown only when source can close without discarding a draft");
            var dynamic=warp(p,warpFixture().put(0x3a6,(byte)0x7f),0);
            check(MapWarpInspection.description(dynamic).contains("Destino dinámico")
                &&!MapWarpInspection.canNavigate(dynamic,true),"runtime-only destination cannot navigate");
            var unknownMap=warp(p,warpFixture().put(0x3a7,(byte)4),0);
            check(MapWarpInspection.description(unknownMap).contains("no está reconocido")
                &&!MapWarpInspection.canNavigate(unknownMap,true),"unrecognized row has no navigation");
            check(MapWarpInspection.description(null).startsWith("No se pudo leer")
                 &&!MapWarpInspection.canNavigate(null,true),"failed read has no navigation");
            Files.write(p.toPath(),warpFixture().put(0x301,(byte)2)
                .putShort(0x3a8,(short)7).putShort(0x3aa,(short)8).array());
            try(RandomAccessFile f=new RandomAccessFile(p,"r")){
                var rows=MapWarpInspection.rows(FireRedMapReader.decode(f,BASE+ZERO,"Origin"));
                check(rows.size()==2&&rows.get(0).slot==0&&rows.get(1).slot==1
                    &&rows.get(0).label().equals("Acceso 1 · 7, 8")
                    &&rows.get(1).label().equals("Acceso 2 · 7, 8"),
                    "ordered underlying warp slots even when two share coordinates and other overlay precedes them");
            }
            var selected=new MapWarpInspection.Selection(p);
            check(selected.permits(p,true,true),"same visible base and dialogs");
            check(!selected.permits(new File(p.getPath()),true,true),"same filename is a fresh import");
            check(!selected.permits(p,false,true)&&!selected.permits(p,true,false),"dismissed dialog denies completion");
            selected.cancel();
            check(!selected.permits(p,true,true),"cancel permanently invalidates request");
            var self=warp(p,warpFixture().put(0x3a7,(byte)0).put(0x3a5,(byte)0),0);
            check(self.kind==FireRedMapCatalog.WarpKind.STATIC&&self.targetX==7&&self.targetY==8,"self reference");
            warpKind(p,warpFixture().put(0x3a6,(byte)0x7f),FireRedMapCatalog.WarpKind.DYNAMIC);
            warpKind(p,warpFixture().put(0x3a6,(byte)0xff).put(0x3a7,(byte)0xff),FireRedMapCatalog.WarpKind.UNDEFINED);
            warpKind(p,warpFixture().put(0x3a5,(byte)0xff),FireRedMapCatalog.WarpKind.NO_WARP_SLOT);
            warpKind(p,warpFixture().put(0x3a7,(byte)4),FireRedMapCatalog.WarpKind.UNKNOWN_MAP);
            warpKind(p,warpFixture().put(0x3a5,(byte)2),FireRedMapCatalog.WarpKind.UNKNOWN_WARP);
            warpKind(p,warpFixture().put(0x3a5,(byte)0x80),FireRedMapCatalog.WarpKind.UNKNOWN_WARP);
            warpKind(p,warpFixture().putShort(0x498,(short)-1),FireRedMapCatalog.WarpKind.OFF_MAP);
            warpKind(p,warpFixture().putShort(0x3a2,(short)9),FireRedMapCatalog.WarpKind.OFF_MAP);
            try{warp(p,warpFixture(),1);throw new AssertionError("accepted nonexistent source slot");}
            catch(IOException expected){}
            try{warp(p,warpFixture().putInt(0x478,pointer(0x7fa)),0);throw new AssertionError("accepted truncated target table");}
            catch(IOException expected){}
            try{warp(p,warpFixture().putInt(0x478,pointer(0x600)),0);throw new AssertionError("accepted aliased target map grid");}
            catch(IOException expected){}
            try{FireRedMapCatalog.inspectWarp(p,0,0,0);throw new AssertionError("synthetic ROM reached production");}
            catch(IOException expected){}
        }finally{Files.delete(p.toPath());}
    }

    private static ByteBuffer redirectFixture(){
        ByteBuffer b=warpFixture();
        b.putInt(ONE+4,pointer(0x4a8));
        b.put(0x4a9,(byte)1);
        b.putInt(0x4b0,pointer(0x4c0));
        b.putShort(0x4c0,(short)5);b.putShort(0x4c2,(short)3);
        b.put(0xb2,(byte)0x96);b.put(0xbd,(byte)-(0x19+0x96));
        return b;
    }

    private static FireRedMapCatalog.RedirectWitness redirect(File file,int destGroup,int destMap,int destSlot)
            throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            return FireRedMapCatalog.previewRedirectSchema(f,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1},2,
                0,0,0,destGroup,destMap,destSlot);
        }
    }

    private static void redirectReject(File bad,ByteBuffer data,int g,int m,int w,String why)throws IOException{
        Files.write(bad.toPath(),data.array());
        try{redirect(bad,g,m,w);throw new AssertionError(why);}catch(IOException expected){
            if(why.startsWith("ownership:")){
                check(expected.getMessage().contains("comparte bytes"),"ownership proof rejected the overlap: "+why);
            }
        }
        check(Arrays.equals(data.array(),Files.readAllBytes(bad.toPath())),"read-only rejection");
    }

    private static void redirectWitness()throws IOException{
        var dir=Files.createTempDirectory("studio-warp-authoring-witness");
        File source=dir.resolve("authored.gba").toFile(), bad=dir.resolve("bad.gba").toFile(),
             target=dir.resolve("target.gba").toFile(), patch=dir.resolve("delta.bps").toFile(),
             replay=dir.resolve("replay.gba").toFile(), save=dir.resolve("unrelated.sav").toFile();
        try{
            byte[] original=redirectFixture().array();
            Files.write(source.toPath(),original);
            byte[] sentinel={45,60,12};
            Files.write(save.toPath(),sentinel);
            var plan=redirect(source,0,1,0);
            check(plan.rowOffset==0x3a0,"exact authored event slot address");
            check(Arrays.equals(plan.preimage(),Arrays.copyOfRange(original,0x3a0,0x3a8)),"checked full preimage");
            byte[] changed=original.clone();
            byte[] replacement=plan.replacement();
            replacement[2]^=1;
            check(plan.replacement()[2]==original[0x3a2],"immutable replacement");
            System.arraycopy(plan.replacement(),0,changed,(int)plan.rowOffset,8);
            for(int i=0;i<original.length;i++)
                check((original[i]!=changed[i])==(i>=0x3a5&&i<=0x3a7),"only destination triple changed");
            Files.write(target.toPath(),changed);
            var ref=CompiledBpsExport.inspectReference(source);
            check(!CompiledBpsExport.export(source,ref,target,patch).noOp,"exported authored BPS");
            BpsPatch.apply(source,patch,replay);
            check(Arrays.equals(changed,Files.readAllBytes(replay.toPath())),"BPS replays exact authored bytes");
            FireRedMapCatalog.WarpDestination arrived;
            try(RandomAccessFile f=new RandomAccessFile(replay,"r")){
                arrived=FireRedMapCatalog.inspectWarpSchema(f,BASE+ROOT,BASE+LAYOUTS,new int[]{2,1},2,0,0,0);
            }
            check(arrived.kind==FireRedMapCatalog.WarpKind.STATIC&&arrived.group==0&&arrived.map==1
                &&arrived.warp==0&&arrived.targetX==5&&arrived.targetY==3,"replayed source resolves new arrival");
            check(Arrays.equals(original,Files.readAllBytes(source.toPath())),"source unchanged");
            check(Arrays.equals(sentinel,Files.readAllBytes(save.toPath())),"unrelated save unchanged");
            redirectReject(bad,redirectFixture(),1,0,1,"unchanged target");
            redirectReject(bad,redirectFixture(),0,0,0,"self return cannot be authored");
            redirectReject(bad,redirectFixture(),0,1,2,"destination slot missing");
            redirectReject(bad,redirectFixture().putShort(0x4c0,(short)-1),0,1,0,"destination outside its map");
            redirectReject(bad,redirectFixture().put(0x3a6,(byte)0x7f),0,1,0,"dynamic source");
            redirectReject(bad,redirectFixture().putInt(0x4b0,pointer(0x3a2)),1,0,0,"ownership: partial sibling warp overlap");
            redirectReject(bad,redirectFixture().putInt(ONE+4,pointer(0x300)),1,0,0,"ownership: shared event owner");
            redirectReject(bad,redirectFixture().putInt(0x304,pointer(0x3a0)),0,1,0,"object overlap");
            redirectReject(bad,redirectFixture().putInt(TWO+8,pointer(0x3a7)),0,1,0,"ownership: script pointer enters row");
            try{BpsPatch.apply(bad,patch,dir.resolve("wrong-replay.gba").toFile());
                throw new AssertionError("BPS accepted changed source");}catch(IOException expected){}
            check(!Files.exists(dir.resolve("wrong-replay.gba")),"no partial result for wrong preimage");
            System.out.println("STUDIO_SYNTHETIC_WARP_PREFLIGHT_BPS_EXACT_OK");
        }finally{
            for(File f:new File[]{source,bad,target,patch,replay,save})Files.deleteIfExists(f.toPath());
            Files.delete(dir);
        }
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
        // Independently declared in the pinned pret map definitions, not inferred from this parser.
        var down = FireRedMapCatalog.inspectWarp(rom,4,1,0);
        var up = FireRedMapCatalog.inspectWarp(rom,4,0,2);
        check(down.kind==FireRedMapCatalog.WarpKind.STATIC&&down.group==4&&down.map==0&&down.warp==2
            &&down.sourceX==10&&down.sourceY==2&&down.targetX==10&&down.targetY==2,"bedroom stair down");
        check(up.kind==FireRedMapCatalog.WarpKind.STATIC&&up.group==4&&up.map==1&&up.warp==0
            &&up.sourceX==10&&up.sourceY==2&&up.targetX==10&&up.targetY==2,"bedroom stair up");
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
        warps();
        redirectWitness();
        if(args.length==1)exact(new File(args[0]));
        else if(args.length!=0)throw new IllegalArgumentException("optional local exact ROM only");
        System.out.println("STUDIO_MAP_CATALOG_HARNESS_OK");
    }
}
