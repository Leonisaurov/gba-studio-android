package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import app.gbafangame.editor.CompiledBpsExport;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A batch draft proof restricted byte-for-byte to its own authored sample. Not a product writer. */
public final class DialogueBatchBpsHarness {
    private static final long BASE=0x08000000L;
    private static final int ONE=0x100,TWO=0x140;
    private static final FireRedDialogueStructure.Span FIRST=new FireRedDialogueStructure.Span(BASE+ONE,8),
        SECOND=new FireRedDialogueStructure.Span(BASE+TWO,7);
    record Edit(int region,int start,int length,String text){}
    static final Edit A=new Edit(0,0,2,"XY"), B=new Edit(0,5,2,"E"), C=new Edit(1,0,2,"Tu");

    static byte[] authored(){
        byte[] result=new byte[512];
        result[0xb2]=(byte)0x96;result[0xbd]=(byte)-(0x19+0x96);
        System.arraycopy(new byte[]{(byte)0xbb,(byte)0xbc,(byte)0xfc,1,(byte)0xff,(byte)0xbd,(byte)0xbe,(byte)0xff},
                         0,result,ONE,8);
        System.arraycopy(new byte[]{(byte)0xbb,(byte)0xbc,(byte)0xfe,(byte)0xbd,(byte)0xbe,(byte)0xbf,(byte)0xff},
                         0,result,TWO,7);
        return result;
    }

    private static final class Draft {
        private final List<FireRedDialogueEditWitness> edits;
        private final CompiledBpsExport.Reference reference;
        private boolean dead;
        private Draft(List<FireRedDialogueEditWitness> edits,CompiledBpsExport.Reference reference){
            this.edits=List.copyOf(edits);this.reference=reference;
        }
        void cancel(){dead=true;}
        void export(Path source,Path bps)throws IOException{
            if(dead)throw new IOException("draft closed");
            // A failed or canceled attempt cannot be retried with stale approval.
            dead=true;
            byte[] target=readAuthored(source);
            for(var edit:edits){
                int offset=(int)edit.fileOffset;
                byte[] before=edit.preimage(), after=edit.replacement();
                if(!Arrays.equals(target,offset,offset+before.length,before,0,before.length))
                    throw new IOException("preimage changed");
                System.arraycopy(after,0,target,offset,after.length);
            }
            Path stage=Files.createTempFile(bps.getParent(),".dialogue-target-",".part");
            try{
                Files.write(stage,target);
                if(CompiledBpsExport.export(source.toFile(),reference,stage.toFile(),bps.toFile()).noOp)
                    throw new IOException("unexpected no-op");
            }finally{Files.deleteIfExists(stage);}
        }
    }

    private static byte[] readAuthored(Path source)throws IOException{
        byte[] expected=authored();
        try(var file=new RandomAccessFile(source.toFile(),"r")){
            if(file.length()!=expected.length)throw new IOException("sample size changed");
            byte[] actual=new byte[expected.length];
            file.readFully(actual);
            if(file.read()!=-1||!Arrays.equals(expected,actual))throw new IOException("sample bytes changed");
            return actual;
        }
    }

    private static Draft plan(Path source,List<Edit> requested)throws IOException{
        if(requested.isEmpty()||requested.size()>8)throw new IOException("invalid batch size");
        readAuthored(source);
        var ref=CompiledBpsExport.inspectReference(source.toFile());
        var all=new ArrayList<FireRedDialogueEditWitness>();
        try(var file=new RandomAccessFile(source.toFile(),"r")){
            for(var edit:requested){
                if(edit.region<0||edit.region>1)throw new IOException("unknown owner");
                var owner=edit.region==0?FIRST:SECOND;
                var other=edit.region==0?SECOND:FIRST;
                all.add(FireRedDialogueEditWitness.plan(file,owner.address,owner,List.of(other),
                        edit.start,edit.length,edit.text));
            }
        }
        all.sort(Comparator.comparingLong(w->w.fileOffset));
        long end=-1;
        for(var edit:all){
            if(edit.fileOffset<end)throw new IOException("overlapping literal edits");
            end=edit.fileOffset+edit.preimage().length;
        }
        readAuthored(source);
        return new Draft(all,ref);
    }

    interface Attempt {void run()throws IOException;}
    static void refuses(Attempt attempt)throws IOException{
        try{attempt.run();}catch(IOException expected){return;}
        throw new AssertionError("expected refusal");
    }
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);}

    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("studio-dialogue-batch");
        Path source=dir.resolve("source.gba"), patch=dir.resolve("draft.bps"),
            reverse=dir.resolve("reverse.bps"), replay=dir.resolve("replay.gba");
        byte[] original=authored();
        try{
            Files.write(source,original);
            var valid=plan(source,List.of(B,C,A));
            valid.export(source,patch);
            plan(source,List.of(A,C,B)).export(source,reverse);
            byte[] patchBytes=Files.readAllBytes(patch);
            check(Arrays.equals(patchBytes,Files.readAllBytes(reverse)),"deterministic BPS regardless of request order");
            BpsPatch.apply(source.toFile(),patch.toFile(),replay.toFile());
            byte[] expected=original.clone();
            expected[ONE]=(byte)0xd2;expected[ONE+1]=(byte)0xd3;expected[ONE+5]=(byte)0xbf;expected[ONE+6]=0;
            expected[TWO]=(byte)0xce;expected[TWO+1]=(byte)0xe9;
            check(Arrays.equals(Files.readAllBytes(replay),expected),"whole target byte-for-byte");
            try(var file=new RandomAccessFile(replay.toFile(),"r")){
                var a=FireRedDialogueStructure.scan(file,FIRST.address,FIRST,List.of(SECOND));
                var b=FireRedDialogueStructure.scan(file,SECOND.address,SECOND,List.of(FIRST));
                check(a.status==FireRedDialogueStructure.Status.COMPLETE&&a.consumed==8
                    &&Arrays.equals(a.tokens.get(2).arguments(),new byte[]{(byte)0xff}),"first EOS/control preserved");
                check(b.status==FireRedDialogueStructure.Status.COMPLETE&&b.consumed==7
                    &&b.tokens.get(2).kind==FireRedDialogueStructure.Kind.LINE,"second EOS/line preserved");
            }
            refuses(()->valid.export(source,patch));
            refuses(()->plan(source,List.of(A,A)));
            refuses(()->plan(source,List.of(A,new Edit(0,1,1,"J"))));
            refuses(()->plan(source,List.of(C,new Edit(0,1,2,"NO")))); // control spill
            refuses(()->plan(source,List.of(A,new Edit(2,0,1,"M"))));
            refuses(()->plan(source,List.of()));
            var canceled=plan(source,List.of(A,C));canceled.cancel();
            refuses(()->canceled.export(source,patch));
            var stale=plan(source,List.of(A,C));
            byte[] changed=original.clone();changed[0x190]=7;
            Files.write(source,changed);
            refuses(()->stale.export(source,patch));
            refuses(()->plan(source,List.of(A,C)));
            check(Arrays.equals(changed,Files.readAllBytes(source)),"refusal does not rewrite changed source");
            Files.write(source,original);
            refuses(()->stale.export(source,patch));
            check(Arrays.equals(original,Files.readAllBytes(source)),"source unchanged");
            check(Arrays.equals(patchBytes,Files.readAllBytes(patch)),"prior patch preserved by all refusals");
            try(var files=Files.list(dir)){check(files.count()==4,"no staged residue");}
            System.out.println("STUDIO_AUTHORED_DIALOGUE_BATCH_BPS_EXACT_DETERMINISTIC_OK");
        }finally{
            Files.deleteIfExists(replay);Files.deleteIfExists(reverse);Files.deleteIfExists(patch);
            Files.deleteIfExists(source);Files.deleteIfExists(dir);
        }
    }
}
