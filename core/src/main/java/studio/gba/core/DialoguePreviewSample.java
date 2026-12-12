package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.List;

/** Fixture-only workflow for the editor component. No persistence or export API. */
final class DialoguePreviewSample {
    private static final int AT=224;
    private static final long POINTER=0x08000000L+AT;
    private static final byte[] TEXT={(byte)0xc2,(byte)0xe3,(byte)0xe0,(byte)0xd5,0,
            (byte)0xcd,(byte)0xe3,(byte)0xe0,(byte)0xff};
    private static final int START=0, LENGTH=4;
    private String pendingText;
    private FireRedDialogueEditWitness pending;

    static byte[] fixture(){
        byte[] bytes=new byte[256];
        System.arraycopy(TEXT,0,bytes,AT,TEXT.length);
        return bytes;
    }

    void cancel(){pending=null;pendingText=null;}

    FireRedDialogueEditWitness.Preview preview(RandomAccessFile file,String proposal)throws IOException{
        cancel();
        pending=read(file,proposal);
        pendingText=proposal;
        return pending.preview;
    }

    void confirm(RandomAccessFile file,String currentText)throws IOException{
        var expected=pending;
        var proposal=pendingText;
        cancel();
        if(expected==null||!proposal.equals(currentText))throw new IOException("Revisa la vista previa primero.");
        var fresh=read(file,currentText);
        if(fresh.fileOffset!=expected.fileOffset||!Arrays.equals(fresh.preimage(),expected.preimage())
                ||!Arrays.equals(fresh.replacement(),expected.replacement()))
            throw new IOException("La vista previa ya no coincide.");
    }

    private static FireRedDialogueEditWitness read(RandomAccessFile file,String proposal)throws IOException{
        byte[] authored=fixture();
        if(file.length()!=authored.length)throw new IOException("Solo está disponible la muestra de diálogo.");
        byte[] actual=new byte[authored.length];
        file.seek(0);file.readFully(actual);
        if(!Arrays.equals(actual,authored))throw new IOException("Cambió el archivo de la muestra.");
        return FireRedDialogueEditWitness.plan(file,POINTER,
                new FireRedDialogueStructure.Span(POINTER,TEXT.length),List.of(),START,LENGTH,proposal);
    }
}
