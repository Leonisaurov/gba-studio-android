package studio.gba.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;

public final class FireRedRasterReaderHarness {
    private static final int B=0x08000000,H=0x100,L=0x140,G=0x180,P=0x200,S=0x220;
    private static final int PT=0x300,ST=0x700,PP=0x800,SP=0x940,PM=0xb00,SM=0xb20,PA=0xb40,SA=0xb50;
    private static int checks;

    private static void ok(boolean condition,String why) {
        if(!condition)throw new AssertionError(why);checks++;
    }
    private static void half(byte[] a,int p,int v){a[p]=(byte)v;a[p+1]=(byte)(v>>>8);}
    private static void word(byte[] a,int p,int v){half(a,p,v);half(a,p+2,v>>>16);}
    private static void ptr(byte[] a,int p,int off){word(a,p,B+off);}
    private static byte[] literals(byte[] decoded) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int v:new int[]{16,decoded.length,decoded.length>>>8,0})out.write(v);
        for(int i=0;i<decoded.length;i+=8){out.write(0);out.write(decoded,i,8);}
        while(out.size()%4!=0)out.write(0);
        return out.toByteArray();
    }
    private static byte[] fixture(byte[] p,byte[] s) {
        byte[] image=new byte[4096];
        ptr(image,H,L);word(image,L,2);word(image,L+4,1);ptr(image,L+12,G);
        ptr(image,L+16,P);ptr(image,L+20,S);
        half(image,G+2,640);image[P]=image[S]=image[S+1]=1;
        ptr(image,P+4,PT);ptr(image,P+8,PP);ptr(image,P+12,PM);ptr(image,P+20,PA);
        ptr(image,S+4,ST);ptr(image,S+8,SP);ptr(image,S+12,SM);ptr(image,S+20,SA);
        System.arraycopy(p,0,image,PT,p.length);System.arraycopy(s,0,image,ST,s.length);
        half(image,PP+2,31);half(image,SP+2,0x03e0);half(image,SP+7*32+2,0x7c00);
        for(int q=0;q<4;q++){half(image,PM+q*2,1);half(image,SM+q*2,0x7280);}
        word(image,SA,1<<29);
        return image;
    }

    private static FireRedRasterReader.Inspection read(File f,int p,int s) throws IOException {
        try(RandomAccessFile file=new RandomAccessFile(f,"r")){
            return FireRedRasterReader.decode(file,FireRedMapReader.readSchema(f,B+H,"synthetic"),
                B+H,B+L,1,1,p,s);
        }
    }
    private static FireRedRasterReader.Inspection inferred(File f)throws IOException {
        try(RandomAccessFile file=new RandomAccessFile(f,"r")){
            return FireRedRasterReader.decodeCatalog(file,FireRedMapReader.readSchema(f,B+H,"synthetic"),B+H);
        }
    }
    private interface Case { void run() throws IOException; }
    private static void reject(Case fn) throws IOException {
        try{fn.run();throw new AssertionError("accepted invalid resource");}
        catch(IOException expected){checks++;}
    }

    public static void main(String[] args) throws IOException {
        byte[] primary=new byte[21*32],secondary=new byte[32];
        primary[32]=1;secondary[0]=1;
        byte[] p=literals(primary),s=literals(secondary);
        byte[] image=fixture(p,s);
        File f=File.createTempFile("synth-raster",".gba");
        try{
            Files.write(f.toPath(),image);
            reject(()->FireRedMapReader.inspectRaster(f));
            FireRedMapReader.Preview unknown=FireRedMapReader.preview(f);
            ok(!unknown.structure.supported&&unknown.backgroundArgb==null,"unknown ROM has no preview");
            FireRedRasterReader.Inspection loaded=read(f,p.length,s.length);
            int[] pixel=new int[256];
            loaded.renderCell(0,0,pixel,0,16);
            ok(pixel[0]==0xffff0000&&pixel[1]==0xff000000,"primary and transparency");
            loaded.renderCell(1,0,pixel,0,16);
            ok(pixel[0]==0xff0000ff&&pixel[1]==0xff000000,"secondary starts at slot 7");
            int[] flat=loaded.renderBackground();
            ok(flat.length==512&&flat[0]==0xffff0000&&flat[16]==0xff0000ff,
                "cells have row-major offsets in UI bitmap");
            ok(flat[32]==0xff000000,"second scanline has the same stride");
            for(int[] damage:new int[][]{{ST,0x11},{ST+1,31},{ST+2,1},{ST+4,0x80},{S+1,2},
                  {G+2,0x81},{PM+1,0xd0},{SM,0x81},{SA+3,0x60},{S+17,1},{S+12,0},{L+21,2}}) {
                byte[] m=image.clone();m[damage[0]]=(byte)damage[1];
                // Bank duplication needs the complete primary pointer.
                if(damage[0]==L+21)ptr(m,L+20,P);
                Files.write(f.toPath(),m);reject(()->read(f,p.length,s.length));
            }
            Files.write(f.toPath(),image);
            reject(()->read(f,p.length,s.length-1));

            byte[] adjacent=image.clone();
            ptr(adjacent,P+20,PM+16);ptr(adjacent,S+20,SM+16);word(adjacent,SM+16,1<<29);
            // Bytes beyond the actual aligned stream are not part of the asset.
            adjacent[ST+s.length]=(byte)0xff;
            Files.write(f.toPath(),adjacent);
            ok(Arrays.equals(flat,inferred(f).renderBackground()),"bounded inferred banks equal explicit fixture");
            for(int[] damage:new int[][]{{S+16,1},{S,0},{S+1,0},
                    {SM+17,1},{G+2,0x81},{PM+1,0xd0},{ST+4,0x80}}) {
                byte[] m=adjacent.clone();m[damage[0]]=(byte)damage[1];
                if(damage[0]==SM+17)ptr(m,S+20,SM+17);
                Files.write(f.toPath(),m);reject(()->inferred(f));
            }
            byte[] overlapClaim=adjacent.clone();
            ptr(overlapClaim,S+4,SP); // LZ stream pointer aliases palette.
            Files.write(f.toPath(),overlapClaim);reject(()->inferred(f));
            byte[] overlap={0x10,32,0,0,0x60,0x51,(byte)0xf0,0,(byte)0xa0,0,0,0};
            byte[] decoded=FireRedRasterReader.decodeLzTiles(overlap,32);
            byte[] expected=new byte[32];Arrays.fill(expected,(byte)0x51);
            ok(Arrays.equals(decoded,expected),"overlapping LZ10 copies");
            overlap[8]=(byte)0xb0;reject(()->FireRedRasterReader.decodeLzTiles(overlap,32));
        }finally{Files.deleteIfExists(f.toPath());}
        System.out.println("PASS "+checks+" raster reader/LZ10 synthetic checks");
        if(args.length==1) {
            FireRedRasterReader.Inspection exact=FireRedMapReader.inspectRaster(new File(args[0]));
            ok(exact.map.width==12&&exact.map.height==9,"exact layout");
            FireRedMapReader.Preview ui=FireRedMapReader.preview(new File(args[0]));
            ok(ui.structure.supported&&ui.backgroundArgb.length==192*144,"preview dimensions");
            ok(Arrays.equals(ui.backgroundArgb,exact.renderBackground()),"preview uses stock profile raster");
            int[] out=new int[256];boolean primarySeen=false,secondarySeen=false;
            for(int y=0;y<9;y++)for(int x=0;x<12;x++){
                primarySeen|=exact.map.cell(x,y).metatileId<640;
                secondarySeen|=exact.map.cell(x,y).metatileId>=640;
                exact.renderCell(x,y,out,0,16);
                for(int c:out)ok(c>>>24==255,"opaque flattened result");
            }
            ok(primarySeen&&secondarySeen,"both banks encountered");
            FireRedMapCatalog.Preview catalog=FireRedMapCatalog.preview(new File(args[0]),4,1);
            ok(Arrays.equals(catalog.backgroundArgb,exact.renderBackground()),"inferred retail bedroom matches fixed oracle");
            FireRedMapCatalog.Preview lower=FireRedMapCatalog.preview(new File(args[0]),4,0);
            ok(lower.backgroundArgb!=null&&lower.backgroundArgb.length==13*10*256,"retail lower map raster");
            FireRedMapCatalog.Preview alternate=FireRedMapCatalog.preview(new File(args[0]),4,2);
            ok(alternate.backgroundArgb!=null&&alternate.backgroundArgb.length==13*10*256,"different secondary bank");
            FireRedMapCatalog.Preview animated=FireRedMapCatalog.preview(new File(args[0]),3,0);
            ok(animated.backgroundArgb==null&&animated.map.structure.width>0,"animated bank falls back");
            FireRedMapCatalog.Preview plain=FireRedMapCatalog.preview(new File(args[0]),0,0);
            ok(plain.backgroundArgb==null&&plain.map.structure.width>0,"uncompressed bank falls back");
            System.out.println("PASS exact local catalog backgrounds and structure fallbacks, no image persisted");
        }
    }
}
