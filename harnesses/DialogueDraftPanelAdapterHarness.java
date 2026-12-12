package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import static studio.gba.core.DialogueDraftPanelAdapter.Literal.*;

public final class DialogueDraftPanelAdapterHarness {
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static void refuses(DialogueBatchBpsHarness.Attempt action)throws IOException{
        DialogueBatchBpsHarness.refuses(action);
    }
    public static void main(String[] args)throws Exception{
        var dir=Files.createTempDirectory("studio-panel-adapter");
        var source=dir.resolve("sample.bin");var patch=dir.resolve("sample.bps");var replay=dir.resolve("replay.bin");
        var pristine=DialogueDraft.authored();
        try{
            Files.write(source,pristine);
            var a=new DialogueDraftPanelAdapter(source);
            check(!a.canConfirm()&&!a.canUndo()&&!a.canExport(),"initially empty");
            var preview=a.preview(FIRST,"XY");
            check(preview.original.equals("AB")&&a.canConfirm()&&!a.canExport(),"first preview");
            refuses(()->a.confirm(SECOND,"XY"));
            refuses(()->a.confirm(FIRST,"XY"));
            a.preview(FIRST,"XY");a.confirm(FIRST,"XY");
            check(!a.canConfirm()&&a.canUndo()&&a.canExport(),"first confirmed");
            a.preview(SECOND,"Tu");
            check(!a.canExport(),"pending text blocks export");
            refuses(()->a.export(patch));
            a.discard();
            check(!a.canConfirm()&&a.canExport(),"typing or switching clears preview only");
            a.preview(SECOND,"Tu");a.confirm(SECOND,"Tu");
            a.undo();
            check(a.canExport(),"undo leaves first confirmed change");
            var packet=a.stageExport(dir);
            check(packet.length>=19&&packet[0]=='B'&&packet[1]=='P'&&packet[2]=='S'&&packet[3]=='1',
                    "verified patch is returned for the picker");
            try(var listing=Files.list(dir)){check(listing.count()==1,"temporary patch deleted before launch");}
            refuses(()->a.stageExport(dir));
            Files.write(patch,packet);
            check(!a.canExport()&&!a.canUndo(),"finished draft closed");
            BpsPatch.apply(source.toFile(),patch.toFile(),replay.toFile());
            var expected=pristine.clone();expected[0x100]=(byte)0xd2;expected[0x101]=(byte)0xd3;
            check(Arrays.equals(expected,Files.readAllBytes(replay)),"panel confirms only selected edit");
            var canceled=new DialogueDraftPanelAdapter(source);
            canceled.preview(FIRST_TAIL,"Z");
            canceled.confirm(FIRST_TAIL,"Z");
            canceled.preview(SECOND,"Tu");
            canceled.cancel();
            refuses(()->canceled.confirm(SECOND,"Tu"));
            refuses(()->canceled.stageExport(dir));
            check(!canceled.canConfirm()&&!canceled.canUndo()&&!canceled.canExport(),"detached panel grants nothing");
            check(Arrays.equals(pristine,Files.readAllBytes(source)),"immutable sample");
        }finally{
            Files.deleteIfExists(replay);Files.deleteIfExists(patch);Files.deleteIfExists(source);Files.deleteIfExists(dir);
        }
        System.out.println("STUDIO_DIALOGUE_PANEL_ADAPTER_SELECTION_CANCEL_UNDO_READY_OK");
    }
}
