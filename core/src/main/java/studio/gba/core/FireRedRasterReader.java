package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/** Bounded typed reader, reachable for retail only through FireRedMapReader. */
public final class FireRedRasterReader {
    private static final long BASE=0x08000000L;

    public static final class Inspection {
        public final RomMapView map;
        private final FireRedStaticRaster raster;

        private Inspection(RomMapView map, FireRedStaticRaster raster) {
            this.map=map;this.raster=raster;
        }

        public void renderCell(int x,int y,int[] argb,int offset,int stride) {
            raster.render(map.cell(x,y).metatileId,argb,offset,stride);
        }

        /** Flatten the admitted static map at one pixel per original pixel. */
        public int[] renderBackground() {
            if (map.cellPixelSize != 16 || (long) map.width * map.height > 256) {
                throw new IllegalArgumentException("Tamaño de mapa no admitido por vista previa.");
            }
            int width = map.width * 16;
            int[] pixels = new int[width * map.height * 16];
            for (int y = 0; y < map.height; y++) {
                for (int x = 0; x < map.width; x++) {
                    renderCell(x, y, pixels, 16 * (y * width + x), width);
                }
            }
            return pixels;
        }

    }

    private static final class Bank {
        final byte[] tiles;
        final short[] palettes, meta;
        final int[] attrs;

        Bank(byte[] tiles,short[] palettes,short[] meta,int[] attrs) {
            this.tiles=tiles; this.palettes=palettes;this.meta=meta;this.attrs=attrs;
        }
    }

    private static final class Source {
        final RandomAccessFile file;
        final long size;
        final List<long[]> ranges=new ArrayList<>();

        Source(RandomAccessFile file) throws IOException {
            this.file=file;this.size=file.length();
        }

        private long claim(long address,int count,int alignment) throws IOException {
            long off=address-BASE;
            if(off<192||count<=0||off>size-count||(off&(alignment-1))!=0)
                throw new IOException("Puntero del raster fuera de la ROM.");
            long end=off+count;
            for(long[] r:ranges)
                if(off<r[1]&&r[0]<end) throw new IOException("Tramos del raster solapados.");
            ranges.add(new long[]{off,end});
            return off;
        }

        byte[] read(long address,int count,int alignment) throws IOException {
            long off=claim(address,count,alignment);
            byte[] data=new byte[count];file.seek(off);file.readFully(data);
            return data;
        }

        byte[] readLz(long address,int maxOutput) throws IOException {
            long off=address-BASE;
            if(off<192||off>size-4||(off&3)!=0)
                throw new IOException("Puntero LZ77 fuera de la ROM.");
            long limit=Math.min(size,off+((maxOutput+((maxOutput+7)/8)+7)&~3));
            for(long[] r:ranges) {
                if(off>=r[0]&&off<r[1])throw new IOException("Tramos del raster solapados.");
                if(r[0]>off)limit=Math.min(limit,r[0]);
            }
            byte[] encoded=new byte[(int)(limit-off)];
            file.seek(off);file.readFully(encoded);
            Lz result=lzPrefix(encoded,maxOutput);
            int padded=(result.used+3)&~3;
            if(padded>encoded.length)throw invalidLz();
            for(int i=result.used;i<padded;i++)if(encoded[i]!=0)throw invalidLz();
            claim(address,padded,4);
            return result.tiles;
        }
    }

    private FireRedRasterReader() {}

    static Inspection decodeCatalog(RandomAccessFile file,RomMapView map,long anchor) throws IOException {
        return decode(file,map,anchor,0,-1,-1,-1,-1);
    }

    static Inspection decode(RandomAccessFile file,RomMapView map,long anchor,long expectedLayout,
                              int primaryCount,int secondaryCount,int primaryBytes,int secondaryBytes) throws IOException {
        if(map.cellPixelSize!=16||(long)map.width*map.height>256)
            throw new IOException("Mapa demasiado grande para el fondo estático.");
        Source s=new Source(file);
        byte[] head=s.read(anchor,28,4);
        long actualLayout=u32(head,0);
        if(expectedLayout!=0&&actualLayout!=expectedLayout)throw new IOException("La disposición no coincide con el perfil.");
        byte[] layout=s.read(actualLayout,28,4);
        byte[] grid=s.read(u32(layout,12),2*map.width*map.height,2);
        if(u32(layout,0)!=map.width||u32(layout,4)!=map.height)throw new IOException("Cambió la geometría del mapa.");
        Bank primary=bank(s,u32(layout,16),primaryCount,primaryBytes,false);
        Bank secondary=bank(s,u32(layout,20),secondaryCount,secondaryBytes,true);
        if(primary.tiles.length<21*32)throw new IOException("No existe el tile de fondo del perfil.");
        for(int j=0;j<map.cells.size();j++) {
            RomMapView.Cell cell=map.cells.get(j);
            if(u16(grid,j*2)!=cell.raw||!cell.defined)throw new IOException("Cuadrícula distinta o borde no admitido.");
            int id=cell.metatileId;
            Bank b=id<640?primary:secondary;
            int local=id<640?id:id-640;
            if(local>=b.attrs.length||(b.attrs[local]>>>29&3)==3)
                throw new IOException("Metatile fuera del perfil.");
            for(int i=0;i<8;i++) {
                int d=b.meta[8*local+i]&65535, t=d&1023;
                if(d>>>12>=13||(t<640?t*32>=primary.tiles.length:(t-640)*32>=secondary.tiles.length))
                    throw new IOException("Tile o paleta no cargados por el perfil.");
            }
        }
        byte[] tiles=new byte[1024*32];
        short[] pal=new short[13*16];
        System.arraycopy(primary.tiles,0,tiles,0,primary.tiles.length);
        System.arraycopy(secondary.tiles,0,tiles,640*32,secondary.tiles.length);
        System.arraycopy(primary.palettes,0,pal,0,7*16);
        System.arraycopy(secondary.palettes,0,pal,7*16,6*16);
        return new Inspection(map,new FireRedStaticRaster(tiles,pal,
            new FireRedStaticRaster.Bank(primary.meta,primary.attrs),
            new FireRedStaticRaster.Bank(secondary.meta,secondary.attrs)));
    }

    private static Bank bank(Source s,long ptr,int count,int bytes,boolean secondary) throws IOException {
        int cap=secondary?384:640;
        byte[] desc=s.read(ptr,24,4);
        if(desc[0]!=1||desc[1]!=(secondary?1:0)||u32(desc,16)!=0)
            throw new IOException("Formato, rol o callback de tileset no admitido.");
        long metatileAddress=u32(desc,12),attrAddress=u32(desc,20);
        if(count==-1) {
            // Admit only an adjacent descriptor/attribute layout with an
            // explicit, bounded count; do not infer ownership from a grid ID.
            long span=attrAddress-metatileAddress;
            if(span<16||span>16L*cap||(span&15)!=0)
                throw new IOException("Tramo de metatiles no contiguo o fuera del perfil.");
            count=(int)(span/16);
        }
        if(count<1||count>cap||(bytes!=-1&&(bytes<4||bytes>cap*36+8)))
            throw new IOException("Tramo del tileset fuera del perfil.");
        int first=secondary?7:0,n=secondary?6:7;
        byte[] palette=s.read(u32(desc,8),(first+n)*32,2);
        byte[] metatiles=s.read(metatileAddress,count*16,2);
        byte[] attrs=s.read(attrAddress,count*4,4);
        byte[] tiles=bytes==-1?s.readLz(u32(desc,4),cap*32):decodeLzTiles(s.read(u32(desc,4),bytes,4),cap*32);
        short[] pal=new short[n*16],meta=new short[count*8];
        int[] attr=new int[count];
        for(int i=0;i<pal.length;i++)pal[i]=(short)u16(palette,first*32+i*2);
        for(int i=0;i<meta.length;i++)meta[i]=(short)u16(metatiles,i*2);
        for(int i=0;i<attr.length;i++)attr[i]=(int)u32(attrs,i*4);
        return new Bank(tiles,pal,meta,attr);
    }

    private static final class Lz {
        final int used;
        final byte[] tiles;
        Lz(int used,byte[] tiles){this.used=used;this.tiles=tiles;}
    }

    static byte[] decodeLzTiles(byte[] in,int max) throws IOException {
        Lz result=lzPrefix(in,max);
        if(in.length-result.used>3)throw invalidLz();
        for(int i=result.used;i<in.length;i++)if(in[i]!=0)throw invalidLz();
        return result.tiles;
    }

    private static Lz lzPrefix(byte[] in,int max) throws IOException {
        if(in.length<4||(in[0]&255)!=0x10)throw invalidLz();
        int len=u16(in,1)|((in[3]&255)<<16);
        if(len<=0||len>max||len%32!=0)throw invalidLz();
        byte[] pixels=new byte[len]; int p=4,o=0;
        while(o<len) {
            if(p>=in.length)throw invalidLz();
            int bits=in[p++]&255;
            for(int b=128;b!=0&&o<len;b>>>=1) {
                if(p>=in.length)throw invalidLz();
                int a=in[p++]&255;
                if((bits&b)==0)pixels[o++]=(byte)a;
                else {
                    if(p>=in.length)throw invalidLz();
                    int distance=((a&15)<<8|(in[p++]&255))+1;
                    int n=(a>>>4)+3;
                    if(distance>o||n>len-o)throw invalidLz();
                    while(n-->0){pixels[o]=pixels[o-distance];o++;}
                }
            }
        }
        return new Lz(p,pixels);
    }

    private static IOException invalidLz(){return new IOException("Flujo LZ77 de tiles inválido.");}
    private static int u16(byte[] b,int i){return (b[i]&255)|((b[i+1]&255)<<8);}
    private static long u32(byte[] b,int i){return u16(b,i)|((long)u16(b,i+2)<<16);}
}
