package app.gbafangame.editor;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import studio.gba.core.BedroomCollisionDraft;
import studio.gba.core.BedroomMetatileDraft;
import studio.gba.core.FireRedMapReader;

public final class MetatileStageFixtureHarness {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        File base=new File(args[0]);
        byte[] before=Files.readAllBytes(base.toPath());
        check(before.length==0x2000&&before[0xac]=='S'&&before[0xad]=='Y');
        FireRedMapReader.Preview loaded=FireRedMapReader.preview(base);
        check(loaded.structure.supported&&loaded.backgroundArgb!=null);
        BedroomCollisionDraft collision=new BedroomCollisionDraft(loaded);
        BedroomMetatileDraft appearance=new BedroomMetatileDraft(loaded);
        collision.select(loaded.structure.map.cell(8,7));check(collision.canBlock());
        collision.block();check(collision.hasEdits());collision.undo();check(!collision.hasEdits());
        check(appearance.choose(8,7,0x5c)&&appearance.pending().raw==0x305c);
        appearance.undo();check(appearance.pending()==null);
        MetatilePreviewStrip buds=MetatilePreviewStrip.from(loaded.backgroundArgb,12,9,16,8,7,7,7);
        check(buds!=null&&buds.before[0]==0xff14a028&&buds.after[0]==0xffa01a29);
        Path tmp=Files.createTempDirectory("synthetic-metatile-stage");
        File patch=tmp.resolve("room.bps").toFile(),result=tmp.resolve("patched.gba").toFile();
        try{
            FangameEditor.exportBedroomMetatile(base,8,7,0x305e,0x5c,patch);
            BpsPatch.apply(base,patch,result);
            byte[] expected=before.clone();expected[0x200+2*(7*12+8)]=0x5c;
            check(Arrays.equals(expected,Files.readAllBytes(result.toPath()))
                    &&Arrays.equals(before,Files.readAllBytes(base.toPath())));
        }finally{
            Files.deleteIfExists(result.toPath());Files.deleteIfExists(patch.toPath());Files.deleteIfExists(tmp);
        }
        System.out.println("STUDIO_METATILE_STAGED_AUTHOR_FIXTURE_OK");
    }
}
