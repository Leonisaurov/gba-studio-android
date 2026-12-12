package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class FireRedDialogueStructureHarness {
    private static final long BASE=0x08000000L,START=BASE+0x101;
    private static final int OFFSET=0x101;
    private static void check(boolean pass,String label){if(!pass)throw new AssertionError(label);}
    private static byte[] bytes(int...values){
        byte[] b=new byte[values.length];
        for(int i=0;i<values.length;i++)b[i]=(byte)values[i];
        return b;
    }
    private static FireRedDialogueStructure.Span span(long address,int len){
        return new FireRedDialogueStructure.Span(address,len);
    }
    private static FireRedDialogueStructure.Result input(File p,byte[] data,long pointer,int size,
            List<FireRedDialogueStructure.Span> others)throws IOException {
        byte[] whole=new byte[0x1800];
        System.arraycopy(data,0,whole,OFFSET,data.length);
        // An adjacent resource has a terminator. It must never complete our resource.
        whole[OFFSET+data.length]=(byte)0xff;
        Files.write(p.toPath(),whole);
        try(RandomAccessFile file=new RandomAccessFile(p,"r")){
            var result=FireRedDialogueStructure.scan(file,pointer,span(START,size),others);
            check(Arrays.equals(whole,Files.readAllBytes(p.toPath())),"input untouched");
            return result;
        }
    }
    private static void expect(File p,byte[] data,int size,FireRedDialogueStructure.Status status)
            throws IOException {
        var result=input(p,data,START,size,Collections.emptyList());
        check(result.status==status,"expected "+status+", got "+result.status);
        if(status!=FireRedDialogueStructure.Status.COMPLETE)check(result.tokens.isEmpty(),"no partial token claim");
    }
    public static void main(String[] args)throws Exception {
        File p=File.createTempFile("studio-dialogue-authored",".gba");
        try{
            byte[] original=bytes(0xbb,0xd6,0xfc,0x04,0xff,0x11,0x22,0xfe,
                 0xfd,0xff,0xf8,0x02,0xf9,0x03,0xfa,0xfb,0xfc,0x0b,0xa0,0xff,0xff,0xbb);
            var result=input(p,original,START,original.length,List.of(span(START-10,10),span(START+22,1)));
            check(result.status==FireRedDialogueStructure.Status.COMPLETE&&result.consumed==21,
                "only top-level EOS terminates, trailing storage ignored");
            check(result.tokens.size()==10&&result.tokens.get(0).kind==FireRedDialogueStructure.Kind.GLYPH
               &&result.tokens.get(0).code==0xbb,"original glyph token");
            check(result.tokens.get(2).kind==FireRedDialogueStructure.Kind.EXTENDED
               &&result.tokens.get(2).offset==2&&Arrays.equals(result.tokens.get(2).arguments(),bytes(0xff,0x11,0x22)),
               "three-byte color command including FF operand");
            check(result.tokens.get(3).kind==FireRedDialogueStructure.Kind.LINE
                &&result.tokens.get(4).kind==FireRedDialogueStructure.Kind.PLACEHOLDER
                &&result.tokens.get(5).kind==FireRedDialogueStructure.Kind.KEYPAD_ICON
                &&result.tokens.get(6).kind==FireRedDialogueStructure.Kind.EXTRA_SYMBOL
                &&result.tokens.get(7).kind==FireRedDialogueStructure.Kind.SCROLL_PROMPT
                &&result.tokens.get(8).kind==FireRedDialogueStructure.Kind.PAGE_PROMPT
                &&result.tokens.get(9).kind==FireRedDialogueStructure.Kind.EXTENDED
                &&Arrays.equals(result.tokens.get(9).arguments(),bytes(0xa0,0xff)),"typed controls and exact widths");
            byte[] copy=result.tokens.get(2).arguments();copy[0]=0;
            check((result.tokens.get(2).arguments()[0]&255)==255,"immutable argument view");
            try{result.tokens.clear();throw new AssertionError("modifiable");}catch(UnsupportedOperationException expected){}

            expect(p,bytes(0xff),1,FireRedDialogueStructure.Status.COMPLETE);
            expect(p,bytes(0xbb,0xd6),2,FireRedDialogueStructure.Status.UNTERMINATED);
            expect(p,bytes(0xfc),1,FireRedDialogueStructure.Status.TRUNCATED_CONTROL);
            expect(p,bytes(0xfc,0x04,1,2),4,FireRedDialogueStructure.Status.TRUNCATED_CONTROL);
            for(int c:new int[]{0xfd,0xf8,0xf9})expect(p,bytes(c),1,FireRedDialogueStructure.Status.TRUNCATED_CONTROL);
            expect(p,bytes(0xfc,0xff),2,FireRedDialogueStructure.Status.UNSUPPORTED_CONTROL);
            expect(p,bytes(0xfc,0x0c,0xff),3,FireRedDialogueStructure.Status.UNSUPPORTED_CONTROL);
            expect(p,bytes(0xfc,0x07,0xff),3,FireRedDialogueStructure.Status.COMPLETE);
            expect(p,bytes(0xbb,0xff),4097,FireRedDialogueStructure.Status.LIMIT);
            expect(p,bytes(0xbb,0xff),0x1800,FireRedDialogueStructure.Status.OUTSIDE_ROM);
            check(input(p,original,START+1,original.length,List.of()).status==FireRedDialogueStructure.Status.ALIAS,
                "suffix is not an authorized independent entry");
            check(input(p,original,START+original.length,original.length,List.of()).status==FireRedDialogueStructure.Status.OUTSIDE_OWNER,
                "adjacent terminator not followed");
            check(input(p,original,START-1,original.length,List.of()).status==FireRedDialogueStructure.Status.OUTSIDE_OWNER,
                "pointer before declared owner");
            check(input(p,original,BASE+0x1800,original.length,List.of()).status==FireRedDialogueStructure.Status.OUTSIDE_ROM,
                "pointer at EOF");
            check(input(p,original,START,original.length,List.of(span(START+16,10))).status==FireRedDialogueStructure.Status.ALIAS,
                "overlap with another declared resource");
            check(input(p,original,START,original.length,List.of(span(START,original.length))).status==FireRedDialogueStructure.Status.ALIAS,
                "exact alias");
            check(input(p,original,START,original.length,List.of(span(START+0x1800,10))).status==FireRedDialogueStructure.Status.OUTSIDE_ROM,
                "malformed range in owner table");
            check(input(p,original,START,original.length,Collections.nCopies(4097,span(START-10,10))).status==FireRedDialogueStructure.Status.LIMIT,
                "bounded owner table");
            System.out.println("STUDIO_SYNTHETIC_DIALOGUE_EOS_CONTROL_WIDTH_OWNERSHIP_OK");
        }finally{Files.deleteIfExists(p.toPath());}
    }
}
