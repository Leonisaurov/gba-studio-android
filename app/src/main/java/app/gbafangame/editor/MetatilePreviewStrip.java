package app.gbafangame.editor;

import java.util.Arrays;

/** A copy of two cells from the locally decoded static background, never a ROM write. */
final class MetatilePreviewStrip {
    final int[] before, after;
    private MetatilePreviewStrip(int[] before,int[] after){this.before=before;this.after=after;}

    static MetatilePreviewStrip from(int[] pixels,int columns,int rows,int size,int x,int y,int donorX,int donorY){
        if(pixels==null||size!=16||columns<1||rows<1||(long)columns*rows>256||
            (long)columns*rows*size*size!=pixels.length||x<0||x>=columns||y<0||y>=rows||
            donorX<0||donorX>=columns||donorY<0||donorY>=rows||x==donorX&&y==donorY)return null;
        int stride=columns*size;
        int[] before=new int[size*size],after=new int[size*size];
        for(int row=0;row<size;row++){
            System.arraycopy(pixels,(y*size+row)*stride+x*size,before,row*size,size);
            System.arraycopy(pixels,(donorY*size+row)*stride+donorX*size,after,row*size,size);
        }
        return Arrays.equals(before,after)?null:new MetatilePreviewStrip(before,after);
    }
}
