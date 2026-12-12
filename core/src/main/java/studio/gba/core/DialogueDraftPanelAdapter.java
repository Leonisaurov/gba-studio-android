package studio.gba.core;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;

/** Binds text and selection to one confirmation in the fixture-only editor panel. */
final class DialogueDraftPanelAdapter {
    enum Literal {
        FIRST("Diálogo 1 · Inicio",0,0,2),
        FIRST_TAIL("Diálogo 1 · Final",0,5,2),
        SECOND("Diálogo 2 · Inicio",1,0,2);
        final String label;
        final int region,start,length;
        Literal(String label,int region,int start,int length){
            this.label=label;this.region=region;this.start=start;this.length=length;
        }
    }
    private final DialogueDraft draft;
    private Literal displayed;
    private String proposedText;
    private DialogueDraft.Proposal proposal;

    DialogueDraftPanelAdapter(Path sample)throws IOException{draft=DialogueDraft.openSample(sample);}

    FireRedDialogueEditWitness.Preview preview(Literal selected,String text)throws IOException{
        discard();
        proposal=draft.preview(selected.region,selected.start,selected.length,text);
        displayed=selected;
        proposedText=text;
        return proposal.preview();
    }

    void confirm(Literal selected,String text)throws IOException{
        var current=proposal;
        if(current==null||selected!=displayed||!proposedText.equals(text)){
            discard();
            throw new IOException("Vuelve a revisar la vista previa.");
        }
        clearDisplay();
        draft.confirm(current);
    }

    void discard()throws IOException{
        clearDisplay();
        draft.discardPreview();
    }

    void undo()throws IOException{
        clearDisplay();
        draft.undo();
    }

    void cancel(){
        clearDisplay();
        draft.cancel();
    }

    boolean canConfirm(){return proposal!=null;}
    boolean canUndo(){return draft.canUndo();}
    boolean canExport(){return draft.canExport();}

    void export(Path destination)throws IOException{draft.export(draft.reservePatch(),destination);}

    /** Make a bounded, verified sample patch with no user document open and no cache leftovers. */
    byte[] stageExport(Path cache)throws IOException{
        Path stage=Files.createTempFile(cache,"dialogue-sample-",".bps");
        try{
            export(stage);
            long size=Files.size(stage);
            if(size<19||size>4096)throw new IOException("Tamaño inesperado del parche de muestra.");
            return Files.readAllBytes(stage);
        }finally{Files.deleteIfExists(stage);}
    }

    private void clearDisplay(){displayed=null;proposedText=null;proposal=null;}
}
