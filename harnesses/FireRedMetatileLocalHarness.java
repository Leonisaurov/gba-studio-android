package app.gbafangame.editor;

import studio.gba.core.BedroomMetatileDraft;
import studio.gba.core.FireRedMapReader;
import studio.gba.core.RomMapView;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Exact user-authorized local proof; all derivatives remain in a disposable directory. */
public final class FireRedMetatileLocalHarness {
    private static void req(boolean b,String what){if(!b)throw new AssertionError(what);}
    private interface Op {void run() throws IOException;}
    private static void rejects(Op act)throws IOException {
        try{act.run();}catch(IOException expected){return;}
        throw new AssertionError("unsupported or unsafe edit accepted");
    }
    public static void main(String[] a)throws Exception {
        if(a.length!=2)throw new IllegalArgumentException("Exact authorized ROM and private temporary output");
        File source=new File(a[0]), output=new File(a[1]);
        Path scratch=Files.createTempDirectory("local-metatile-");
        File bps=scratch.resolve("room.bps").toFile(), clone=scratch.resolve("clone.gba").toFile();
        File alias=scratch.resolve("hardlink").toFile();
        try {
            byte[] original=Files.readAllBytes(source.toPath());
            FireRedMapReader.Preview preview=FireRedMapReader.preview(source);
            req(preview.structure.supported,"requires exact profile");
            RomMapView.Cell base=preview.structure.map.cell(8,7);
            BedroomMetatileDraft draft=new BedroomMetatileDraft(preview);
            req(!draft.choose(10,2,0x5c)&&!draft.choose(8,7,0x8e)&&!draft.choose(-1,7,0x5c)
                    &&draft.pending()==null,"protected/foreign draft accepted");
            req(draft.choose(8,7,0x5c),"profiled graphic variant absent");
            RomMapView.Cell next=draft.pending();
            req(next.collision==base.collision&&next.elevation==base.elevation
                    &&next.metatileId!=base.metatileId,"altered game behavior bits");
            draft.undo();
            req(draft.pending()==null&&base.raw==0x305e,"undo or original preview changed");
            rejects(()->FangameEditor.exportBedroomMetatile(source,10,2,0x3001,0x5c,bps));
            rejects(()->FangameEditor.exportBedroomMetatile(source,0,7,0x305e,0x5c,bps));
            rejects(()->FangameEditor.exportBedroomMetatile(source,8,7,0x305e,0x5e,bps));
            rejects(()->FangameEditor.exportBedroomMetatile(source,8,7,0x305f,0x5c,bps));
            rejects(()->FangameEditor.exportBedroomMetatile(source,8,7,base.raw,0x3ff,bps));
            rejects(()->FangameEditor.exportBedroomMetatile(source,8,7,base.raw,0x5c,source));
            Files.write(clone.toPath(),original);Files.createLink(alias.toPath(),clone.toPath());
            rejects(()->FangameEditor.exportBedroomMetatile(clone,8,7,base.raw,0x5c,alias));
            byte[] foreign=original.clone();
            foreign[foreign.length-1]^=1;Files.write(clone.toPath(),foreign);
            rejects(()->FangameEditor.exportBedroomMetatile(clone,8,7,base.raw,0x5c,bps));
            req(!bps.exists(),"rejection produced a patch");
            FangameEditor.exportBedroomMetatile(source,8,7,base.raw,0x5c,bps);
            BpsPatch.apply(source,bps,output);
            byte[] generated=Files.readAllBytes(output.toPath()), expected=original.clone();
            int grid=java.nio.ByteBuffer.wrap(original,0x2d536c+12,4)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt()-0x08000000;
            int at=grid+2*(7*12+8);
            expected[at]=(byte)next.raw;
            req(Arrays.equals(expected,generated)&&Arrays.equals(original,Files.readAllBytes(source.toPath())),
                    "unexpected BPS effect or source corruption");
            System.out.println("STUDIO_BEDROOM_METATILE_BPS_LOCAL_OK: one graphic byte, eight refusals, undo/source intact");
        }finally {
            Files.deleteIfExists(alias.toPath());Files.deleteIfExists(clone.toPath());Files.deleteIfExists(bps.toPath());Files.deleteIfExists(scratch);
        }
    }
}
