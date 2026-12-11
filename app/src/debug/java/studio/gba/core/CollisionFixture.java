package studio.gba.core;

import java.io.File;
import java.io.IOException;

public final class CollisionFixture {
    public static final int TARGET = 0x200 + 2*(7*12+8);
    public static byte[] base() {
        byte[] bin=new byte[1024];
        bin[0xb2]=(byte)0x96; bin[0xbd]=(byte)0x51;
        put(bin,0x100,0x08000140); put(bin,0x140,12); put(bin,0x144,9);
        put(bin,0x14c,0x08000200);
        bin[TARGET]=0x34; bin[TARGET+1]=0x32;
        return bin;
    }
    public static RomMapView map(File file) throws IOException {
        return FireRedMapReader.readSchema(file,0x08000100L,"Mapa sintético");
    }
    private static void put(byte[] b,int p,int v) {
        for(int i=0;i<4;i++)b[p+i]=(byte)(v >>> (8*i));
    }
}
