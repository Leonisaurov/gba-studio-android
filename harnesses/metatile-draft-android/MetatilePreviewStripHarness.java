package app.gbafangame.editor;

import java.util.Arrays;

/** Pure, authored RGB test for the actual Activity thumbnail extraction. */
public final class MetatilePreviewStripHarness {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        int[] pixels=new int[12*9*16*16];
        for(int yy=0;yy<16;yy++)for(int xx=0;xx<16;xx++){
            pixels[(7*16+yy)*192+8*16+xx]=0xff002000|yy<<8|xx;
            pixels[(7*16+yy)*192+7*16+xx]=0xffb00000|yy<<8|xx;
        }
        int[] saved=pixels.clone();
        MetatilePreviewStrip result=MetatilePreviewStrip.from(pixels,12,9,16,8,7,7,7);
        check(result!=null&&result.before.length==256&&result.after.length==256);
        for(int yy=0;yy<16;yy++)for(int xx=0;xx<16;xx++){
            check(result.before[yy*16+xx]==(0xff002000|yy<<8|xx));
            check(result.after[yy*16+xx]==(0xffb00000|yy<<8|xx));
        }
        result.before[0]=0;
        check(Arrays.equals(saved,pixels));
        check(MetatilePreviewStrip.from(pixels,12,9,16,8,7,8,7)==null);
        check(MetatilePreviewStrip.from(pixels,12,9,16,12,7,7,7)==null);
        check(MetatilePreviewStrip.from(pixels,12,9,16,0,0,1,0)==null);
        check(MetatilePreviewStrip.from(new int[1],12,9,16,8,7,7,7)==null);
        System.out.println("STUDIO_METATILE_PREVIEW_STRIP_AUTHORED_OK");
    }
}
