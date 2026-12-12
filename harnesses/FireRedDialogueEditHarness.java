package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import app.gbafangame.editor.CompiledBpsExport;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

public final class FireRedDialogueEditHarness {
    static final long START=0x08000200L;
    static final int AT=0x200;
    private static byte[] bytes(int... values){
        byte[] result=new byte[values.length];
        for(int i=0;i<values.length;i++)result[i]=(byte)values[i];
        return result;
    }
    private static byte[] fixture(byte[] dialogue){
        byte[] whole=new byte[0x800];
        whole[0xb2]=(byte)0x96;whole[0xbd]=(byte)-(0x19+0x96);
        Arrays.fill(whole,AT-35,AT+45,(byte)0x7f);
        System.arraycopy(dialogue,0,whole,AT,dialogue.length);
        return whole;
    }
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static FireRedDialogueEditWitness plan(File source,int own,int start,int length,String literal,
             long p,List<FireRedDialogueStructure.Span> aliases)throws IOException {
        try(RandomAccessFile f=new RandomAccessFile(source,"r")){
            return FireRedDialogueEditWitness.plan(f,p,new FireRedDialogueStructure.Span(START,own),aliases,
                   start,length,literal);
        }
    }
    private static void deny(File file,byte[] dialogue,int start,int len,String literal,long p,
            List<FireRedDialogueStructure.Span> wait,String reason)throws IOException {
        byte[] input=fixture(dialogue);
        Files.write(file.toPath(),input);
        try{plan(file,dialogue.length,start,len,literal,p,wait);throw new AssertionError(reason);}
        catch(IOException expected){check(expected.getMessage().contains(reason),"exact cause: "+expected);}
        check(Arrays.equals(input,Files.readAllBytes(file.toPath())),"refusal never writes base");
    }

    public static void main(String[] args)throws Exception {
        byte[] dialogue=bytes(0xfc,1,0xff,0xbb,0xbc,0xfe,0xfd,1,0xbd,0xbe,0xbf,0xc0,0xff,0x71,0x05);
        var roots=Files.createTempDirectory("studio-authored-dialogue-bps");
        File source=roots.resolve("source.gba").toFile(), staged=roots.resolve("staged.gba").toFile(),
            patch=roots.resolve("texto.bps").toFile(), replay=roots.resolve("replay.gba").toFile(),
            bad=roots.resolve("bad.gba").toFile();
        try {
            byte[] original=fixture(dialogue);
            Files.write(source.toPath(),original);
            var middle=plan(source,dialogue.length,3,2,"XY",START,List.of());
            check(Arrays.equals(middle.replacement(),bytes(0xd2,0xd3)),"fixed-width middle literal");
            var shorter=plan(source,dialogue.length,8,4,"Sí",START,List.of(new FireRedDialogueStructure.Span(START-1,1)));
            check(shorter.fileOffset==AT+8&&Arrays.equals(shorter.preimage(),bytes(0xbd,0xbe,0xbf,0xc0)),
                "declared preimage and range");
            check(Arrays.equals(shorter.replacement(),bytes(0xcd,0x6f,0,0)),"Latin accents, then spaces");
            check(middle.preview.left.isEmpty()&&middle.preview.right.isEmpty()
                &&middle.preview.original.equals("AB")&&middle.preview.proposed.equals("XY")
                &&middle.preview.trailingPadding==0,"controls delimit preview");
            check(shorter.preview.original.equals("CDEF")&&shorter.preview.proposed.equals("Sí")
                &&shorter.preview.trailingPadding==2,"preview separates literal from physical padding");
            byte[] edited=original.clone();
            System.arraycopy(shorter.replacement(),0,edited,AT+8,4);
            Files.write(staged.toPath(),edited);
            var ref=CompiledBpsExport.inspectReference(source);
            check(!CompiledBpsExport.export(source,ref,staged,patch).noOp,"dialogue BPS");
            BpsPatch.apply(source,patch,replay);
            byte[] replayed=Files.readAllBytes(replay.toPath());
            check(Arrays.equals(edited,replayed),"exact BPS replay");
            for(int i=0;i<replayed.length;i++)
                check((replayed[i]!=original[i])==(i>=AT+8&&i<AT+12),"outside literal identical");
            check(Arrays.equals(original,Files.readAllBytes(source.toPath())),"base remains identical");

            try(RandomAccessFile input=new RandomAccessFile(replay,"r")){
                var again=FireRedDialogueStructure.scan(input,START,
                    new FireRedDialogueStructure.Span(START,dialogue.length),List.of());
                check(again.status==FireRedDialogueStructure.Status.COMPLETE&&again.consumed==13,"EOS stays still");
                check(again.tokens.get(0).kind==FireRedDialogueStructure.Kind.EXTENDED
                    &&Arrays.equals(again.tokens.get(0).arguments(),bytes(255)),"color operand unchanged");
                check(again.tokens.get(3).kind==FireRedDialogueStructure.Kind.LINE
                    &&again.tokens.get(4).kind==FireRedDialogueStructure.Kind.PLACEHOLDER
                    &&Arrays.equals(again.tokens.get(4).arguments(),bytes(1)),"line and placeholder unchanged");
            }

            deny(bad,dialogue,8,4,"Cinco",START,List.of(),"capacidad");
            deny(bad,dialogue,3,2,"Y",START,List.of(),"acortar el último");
            deny(bad,dialogue,3,4,"abcd",START,List.of(),"no es un literal");
            deny(bad,dialogue,2,1,"Z",START,List.of(),"cruza un argumento");
            deny(bad,dialogue,12,1,"X",START,List.of(),"fuera del texto");
            deny(bad,dialogue,8,4,"A\nB",START,List.of(),"carácter");
            deny(bad,dialogue,8,4,"😀",START,List.of(),"carácter");
            deny(bad,dialogue,8,4,"CDEF",START,List.of(),"sin cambios");
            deny(bad,dialogue,8,4,"  ",START,List.of(),"texto vacío");
            deny(bad,dialogue,8,4,"Si",START+1,List.of(),"ALIAS");
            deny(bad,dialogue,8,4,"Si",START,List.of(new FireRedDialogueStructure.Span(START+12,1)),"ALIAS");
            deny(bad,bytes(0xbb,0xfc,0x04,1,2),0,1,"X",START,List.of(),"TRUNCATED_CONTROL");
            deny(bad,bytes(0xbb,0xbc),0,1,"X",START,List.of(),"UNTERMINATED");
            deny(bad,bytes(0xfc,0x15,0xbb,0xff),2,1,"X",START,List.of(),"no es un literal latino");
            byte[] language=bytes(0xfc,0x15,0xbb,0xfc,0x16,0xbb,0xff);
            Files.write(bad.toPath(),fixture(language));
            check(plan(bad,language.length,5,1,"B",START,List.of()).replacement()[0]==(byte)0xbc,
                "explicit return to Latin allows literal");
            byte[] context=new byte[64];
            Arrays.fill(context,0,30,(byte)0xbb);
            context[30]=(byte)0xbc;
            Arrays.fill(context,31,61,(byte)0xbd);
            context[61]=(byte)0xfe;context[62]=(byte)0xbe;context[63]=(byte)0xff;
            Files.write(bad.toPath(),fixture(context));
            var bounded=plan(bad,context.length,30,1,"'",START,List.of()).preview;
            check(bounded.left.equals("A".repeat(24))&&bounded.right.equals("C".repeat(24))
                &&bounded.original.equals("B")&&bounded.proposed.equals("’"),"clip context, show encoded glyph");
            byte[] mixed=bytes(0xfc,0x15,0xbb,0xfc,0x16,0xbb,0xbc,0x71,0xbd,0xff);
            Files.write(bad.toPath(),fixture(mixed));
            var scoped=plan(bad,mixed.length,6,1,"Z",START,List.of()).preview;
            check(scoped.left.equals("A")&&scoped.right.isEmpty()
                &&scoped.original.equals("B")&&scoped.proposed.equals("Z"),
                "language changes and unsupported glyphs are context boundaries");
            check(Arrays.equals(Files.readAllBytes(bad.toPath()),fixture(mixed)),"preview makes no writes");
            System.out.println("STUDIO_SYNTHETIC_DIALOGUE_CONTEXT_PREVIEW_OK");
            System.out.println("STUDIO_SYNTHETIC_DIALOGUE_FIXED_SPAN_BPS_REPLAY_OK");
        }finally{
            for(File f:new File[]{source,staged,patch,replay,bad})Files.deleteIfExists(f.toPath());
            Files.delete(roots);
        }
    }
}
