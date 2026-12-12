package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** A batch draft proof restricted byte-for-byte to its own authored sample. Not a product writer. */
public final class DialogueBatchBpsHarness {
    private static final long BASE=0x08000000L;
    private static final int ONE=0x100,TWO=0x140;
    private static final FireRedDialogueStructure.Span FIRST=new FireRedDialogueStructure.Span(BASE+ONE,8),
        SECOND=new FireRedDialogueStructure.Span(BASE+TWO,7);
    record Edit(int region,int start,int length,String text){}
    static final Edit A=new Edit(0,0,2,"XY"), B=new Edit(0,5,2,"E"), C=new Edit(1,0,2,"Tu");

    private static DialogueDraft plan(Path source,List<Edit> requested)throws IOException{
        var draft=DialogueDraft.openSample(source);
        for(var edit:requested)draft.confirm(draft.preview(edit.region,edit.start,edit.length,edit.text));
        return draft;
    }

    private static void export(DialogueDraft draft,Path output)throws IOException{
        draft.export(draft.reservePatch(),output);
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
        byte[] original=DialogueDraft.authored();
        try{
            Files.write(source,original);
            var valid=plan(source,List.of(B,C,A));
            var job=valid.reservePatch();
            refuses(()->valid.reservePatch());
            valid.export(job,patch);
            export(plan(source,List.of(A,C,B)),reverse);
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
            refuses(()->valid.export(job,patch));
            refuses(()->plan(source,List.of(A,A)));
            refuses(()->plan(source,List.of(A,new Edit(0,1,1,"J"))));
            refuses(()->plan(source,List.of(C,new Edit(0,1,2,"NO")))); // control spill
            refuses(()->plan(source,List.of(A,new Edit(2,0,1,"M"))));
            refuses(()->plan(source,List.of()).reservePatch());
            var fresh=plan(source,List.of(A,C));
            var oldJob=fresh.reservePatch();
            fresh.undo();
            refuses(()->fresh.export(oldJob,patch));
            var firstPreview=fresh.preview(1,0,2,"Tu");
            var laterPreview=fresh.preview(0,5,2,"E");
            refuses(()->fresh.confirm(firstPreview));
            refuses(()->fresh.reservePatch());
            fresh.confirm(laterPreview);
            refuses(()->fresh.confirm(laterPreview));
            var foreign=plan(source,List.of(C));
            refuses(()->foreign.export(fresh.reservePatch(),patch));
            Path afterUndo=dir.resolve("after-undo.bps"), undoReplay=dir.resolve("undo.gba");
            try{
                // The failed use by another draft must not consume this draft's job.
                fresh.undo();
                export(fresh,afterUndo);
                BpsPatch.apply(source.toFile(),afterUndo.toFile(),undoReplay.toFile());
                byte[] expectedUndo=original.clone();
                expectedUndo[ONE]=(byte)0xd2;expectedUndo[ONE+1]=(byte)0xd3;
                check(Arrays.equals(Files.readAllBytes(undoReplay),expectedUndo),"undo removes only the latest confirmed edit");
            }finally{Files.deleteIfExists(undoReplay);Files.deleteIfExists(afterUndo);}
            var canceled=plan(source,List.of(A,C));canceled.cancel();
            refuses(()->export(canceled,patch));
            var prospective=DialogueDraft.openSample(source);
            var toConfirm=prospective.preview(0,0,2,"XY");
            var stale=plan(source,List.of(A,C));
            var staleJob=stale.reservePatch();
            byte[] changed=original.clone();changed[0x190]=7;
            Files.write(source,changed);
            refuses(()->stale.export(staleJob,patch));
            refuses(()->prospective.confirm(toConfirm));
            refuses(()->plan(source,List.of(A,C)));
            check(Arrays.equals(changed,Files.readAllBytes(source)),"refusal does not rewrite changed source");
            Files.write(source,original);
            refuses(()->prospective.confirm(toConfirm));
            refuses(()->stale.export(staleJob,patch));
            check(Arrays.equals(original,Files.readAllBytes(source)),"source unchanged");
            check(Arrays.equals(patchBytes,Files.readAllBytes(patch)),"prior patch preserved by all refusals");
            try(var files=Files.list(dir)){check(files.count()==4,"no staged residue");}
            System.out.println("STUDIO_AUTHORED_DIALOGUE_DRAFT_REVISION_UNDO_JOB_OK");
            System.out.println("STUDIO_AUTHORED_DIALOGUE_BATCH_BPS_EXACT_DETERMINISTIC_OK");
        }finally{
            Files.deleteIfExists(replay);Files.deleteIfExists(reverse);Files.deleteIfExists(patch);
            Files.deleteIfExists(source);Files.deleteIfExists(dir);
        }
    }
}
