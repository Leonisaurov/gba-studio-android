package studio.gba.core;

import java.util.Arrays;

public final class FireRedStaticRasterHarness {
    private static final int RED=0xffff0000,GREEN=0xff00ff00,BLUE=0xff0000ff,
        WHITE=0xffffffff,BLACK=0xff000000, SENTINEL=0x11112222;
    private static int checks;

    private static void expect(boolean good,String why) {
        ++checks;
        if(!good)throw new AssertionError(why);
    }

    private static void noWrite(int[] out,Runnable render,String why) {
        Arrays.fill(out,SENTINEL);
        try {render.run();throw new AssertionError("Expected rejection: "+why);}
        catch(IllegalArgumentException expected) {
            for(int v:out)expect(v==SENTINEL,"modified viewport after "+why);
        }
    }

    private static void put(byte[] tiles,int tile,int x,int y,int nibble) {
        int p=tile*32+y*4+x/2; int sh=x%2*4;
        tiles[p]=(byte)(tiles[p]&~(15<<sh) | nibble<<sh);
    }

    public static void main(String[] args) {
        byte[] tiles=new byte[1024*32];
        short[] palettes=new short[13*16];
        palettes[0]=0x7fff; // normal backdrop is forced black
        palettes[1]=31;
        palettes[2]=0x7c00;
        palettes[3*16+1]=0x03e0; // background sentinel tile 0x3014
        palettes[7*16+1]=0x7fff;
        palettes[12*16+1]=(short)0xfc00; // high bit ignored
        put(tiles,1,0,0,1);
        put(tiles,1,1,0,2);
        put(tiles,640,2,3,1);
        put(tiles,640,0,0,1); // overlap upper and lower at origin
        put(tiles,1023,5,6,1);
        put(tiles,20,7,7,1);
        put(tiles,0,5,6,2); // prove engine tile 0 differs from always-transparent.
        short[] a=new short[8*7];
        int[] attributes=new int[]{0,1<<29,2<<29,3<<29,0,2<<29,2<<29};
        for(int i=0;i<3;i++) {
            a[i*8+0]=1;
            a[i*8+1]=0x401;
            a[i*8+2]=0x801;
            a[i*8+3]=0xc01;
            a[i*8+4]=(short)0x7280; // palette 7, tile 640
            a[i*8+7]=(short)0xc3ff; // palette 12, tile 1023
        }
        a[4*8+7]=(short)0xd001;
        for(int i=0;i<8;i++){a[5*8+i]=2; a[6*8+i]=2;}
        // Overlay entry in bottom right becomes a red palette-7-independent pixel.
        a[5*8+7]=1;
        FireRedStaticRaster.Bank primary=new FireRedStaticRaster.Bank(a,attributes);
        short[] b=new short[384*8];
        int[] bAttrs=new int[384];
        bAttrs[383]=2<<29;
        Arrays.fill(b,383*8,384*8,(short)0x7280);
        FireRedStaticRaster raster=new FireRedStaticRaster(tiles,palettes,primary,
            new FireRedStaticRaster.Bank(b,bAttrs));
        Arrays.fill(a,(short)-1); Arrays.fill(attributes,-1); Arrays.fill(tiles,(byte)-1);
        Arrays.fill(palettes,(short)0);
        int[] out=new int[22*19];
        for(int id=0;id<3;id++) {
            Arrays.fill(out,SENTINEL);
            raster.render(id,out,24,22);
            for(int y=0;y<19;y++) for(int x=0;x<22;x++)
                if(y<1||y>=17||x<2||x>=18)expect(out[y*22+x]==SENTINEL,"viewport boundary");
            expect(at(out,0,0)==WHITE && at(out,1,0)==BLUE,"hardware priority and little-nibble order");
            expect(at(out,15,0)==RED && at(out,14,0)==BLUE,"horizontal flip");
            expect(at(out,0,15)==RED && at(out,1,15)==BLUE,"vertical flip");
            expect(at(out,15,15)==RED && at(out,14,15)==BLUE,"both flips");
            expect(at(out,2,3)==WHITE,"secondary tile and palette");
            expect(at(out,7,7)==(id==0?GREEN:BLACK),"normal fill tile or backdrop");
            expect(at(out,13,14)==BLUE,"valid high tile and RGB555 mask");
        }
        Arrays.fill(out,SENTINEL); raster.render(1023,out,24,22);
        for(int y=0;y<16;y++) for(int x=0;x<16;x++)
            expect(at(out,x,y)==((x%8==2 && y%8==3 || x%8==0 && y%8==0)?WHITE:
                x%8==5&&y%8==6?BLUE:BLACK),"secondary cell full color pattern");
        noWrite(out,()->raster.render(3,out,24,22),"invalid layer");
        noWrite(out,()->raster.render(4,out,24,22),"unavailable palette, even final descriptor");
        noWrite(out,()->raster.render(9,out,24,22),"missing metatile");
        noWrite(out,()->raster.render(-1,out,24,22),"negative ID");
        noWrite(out,()->raster.render(1024,out,24,22),"overrun ID");
        noWrite(out,()->raster.render(0,out,1,Integer.MAX_VALUE),"overflow stride");
        noWrite(out,()->raster.render(0,out,out.length,16),"overrun offset");
        expect(FireRedStaticRaster.toArgb((short)0x4210)==0xff848484,"5-bit expansion");
        System.out.println("PASS "+checks+" static packed 4bpp compositor assertions");
    }

    private static int at(int[] b,int x,int y){return b[24+y*22+x];}
}
