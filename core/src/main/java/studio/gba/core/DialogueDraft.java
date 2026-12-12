package studio.gba.core;

import app.gbafangame.editor.CompiledBpsExport;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Editor draft model. The only entry point currently accepts the exact authored training sample.
 * All I/O belongs on a worker; calls serialize confirmation, cancellation and export ownership.
 */
final class DialogueDraft {
    private static final long BASE=0x08000000L;
    private static final int ONE=0x100,TWO=0x140;
    private static final FireRedDialogueStructure.Span FIRST=new FireRedDialogueStructure.Span(BASE+ONE,8),
        SECOND=new FireRedDialogueStructure.Span(BASE+TWO,7);
    static byte[] authored(){
        byte[] result=new byte[512];
        result[0xb2]=(byte)0x96;result[0xbd]=(byte)-(0x19+0x96);
        System.arraycopy(new byte[]{(byte)0xbb,(byte)0xbc,(byte)0xfc,1,(byte)0xff,(byte)0xbd,(byte)0xbe,(byte)0xff},
                         0,result,ONE,8);
        System.arraycopy(new byte[]{(byte)0xbb,(byte)0xbc,(byte)0xfe,(byte)0xbd,(byte)0xbe,(byte)0xbf,(byte)0xff},
                         0,result,TWO,7);
        return result;
    }


    private static final int MAX_EDITS=8;
    private final Path source;
    private final CompiledBpsExport.Reference reference;
    private final List<FireRedDialogueEditWitness> accepted=new ArrayList<>();
    private Proposal pending;
    private PatchJob reserved;
    private boolean closed;
    private long revision;

    /** Opaque preview token. Its identity, not its displayed string, authorizes confirmation. */
    static final class Proposal {
        private final long revision;
        private final FireRedDialogueEditWitness witness;
        private Proposal(long revision,FireRedDialogueEditWitness witness){
            this.revision=revision;this.witness=witness;
        }
        FireRedDialogueEditWitness.Preview preview(){return witness.preview;}
    }

    static final class PatchJob {
        private final long revision;
        private final List<FireRedDialogueEditWitness> edits;
        private PatchJob(long revision,List<FireRedDialogueEditWitness> edits){
            this.revision=revision;this.edits=List.copyOf(edits);
        }
    }

    private DialogueDraft(Path source,CompiledBpsExport.Reference reference){
        this.source=source;this.reference=reference;
    }

    static DialogueDraft openSample(Path source)throws IOException{
        Path exact=source.toAbsolutePath().normalize();
        readSample(exact);
        var ref=CompiledBpsExport.inspectReference(exact.toFile());
        readSample(exact);
        return new DialogueDraft(exact,ref);
    }

    synchronized Proposal preview(int region,int start,int length,String text)throws IOException{
        change();
        if(accepted.size()==MAX_EDITS)throw rejected("draft limit");
        if(region!=0&&region!=1)throw rejected("unknown dialogue");
        var owner=region==0?FIRST:SECOND;
        var other=region==0?SECOND:FIRST;
        try(var file=new RandomAccessFile(source.toFile(),"r")){
            requireSample(file);
            var witness=FireRedDialogueEditWitness.plan(file,owner.address,owner,List.of(other),start,length,text);
            for(var edit:accepted){
                if(witness.fileOffset<end(edit)&&edit.fileOffset<end(witness))throw rejected("overlap");
            }
            requireSample(file);
            pending=new Proposal(revision,witness);
            return pending;
        }
    }

    synchronized void confirm(Proposal proposal)throws IOException{
        requireOpen();
        if(proposal==null||pending!=proposal||proposal.revision!=revision)throw rejected("stale preview");
        change();
        readSample(source);
        accepted.add(proposal.witness);
    }

    synchronized void discardPreview()throws IOException{change();}

    synchronized boolean canUndo(){return !closed&&!accepted.isEmpty();}

    synchronized boolean canExport(){
        return canUndo()&&pending==null&&reserved==null;
    }

    synchronized void undo()throws IOException{
        change();
        if(accepted.isEmpty())throw rejected("empty draft");
        accepted.remove(accepted.size()-1);
    }

    synchronized void cancel(){
        closed=true;pending=null;reserved=null;accepted.clear();
    }

    synchronized PatchJob reservePatch()throws IOException{
        requireOpen();
        if(pending!=null||reserved!=null||accepted.isEmpty())throw rejected("draft not ready");
        readSample(source);
        var ordered=new ArrayList<>(accepted);
        ordered.sort(Comparator.comparingLong(w->w.fileOffset));
        reserved=new PatchJob(revision,ordered);
        return reserved;
    }

    /** A cancel before this call revokes the job; an already-started atomic export completes first. */
    synchronized void export(PatchJob job,Path output)throws IOException{
        requireOpen();
        if(job==null||reserved!=job||job.revision!=revision)throw rejected("stale patch job");
        cancel();
        byte[] target=readSample(source);
        for(var edit:job.edits){
            int offset=(int)edit.fileOffset;
            byte[] before=edit.preimage(), after=edit.replacement();
            for(int i=0;i<before.length;i++){
                if(target[offset+i]!=before[i])throw rejected("preimage changed");
            }
            System.arraycopy(after,0,target,offset,after.length);
        }
        Path destination=output.toAbsolutePath().normalize();
        Path stage=Files.createTempFile(destination.getParent(),".dialogue-target-",".part");
        try{
            Files.write(stage,target);
            if(CompiledBpsExport.export(source.toFile(),reference,stage.toFile(),destination.toFile()).noOp)
                throw rejected("unexpected no-op");
        }finally{Files.deleteIfExists(stage);}
    }

    private void requireOpen()throws IOException{if(closed)throw rejected("draft closed");}

    private void change()throws IOException{
        requireOpen();
        revision++;pending=null;reserved=null;
    }

    private static long end(FireRedDialogueEditWitness edit){
        return edit.fileOffset+edit.preimage().length;
    }
    private static IOException rejected(String cause){return new IOException("Dialogue draft: "+cause);}

    private static byte[] readSample(Path source)throws IOException{
        try(var file=new RandomAccessFile(source.toFile(),"r")){return requireSample(file);}
    }

    private static byte[] requireSample(RandomAccessFile file)throws IOException{
        byte[] expected=authored();
        if(file.length()!=expected.length)throw rejected("sample size changed");
        byte[] actual=new byte[expected.length];
        file.seek(0);
        file.readFully(actual);
        if(file.read()!=-1||!Arrays.equals(expected,actual))throw rejected("sample bytes changed");
        return actual;
    }
}
