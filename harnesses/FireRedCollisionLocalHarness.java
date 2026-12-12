package app.gbafangame.editor;

import studio.gba.core.BedroomCollisionDraft;
import studio.gba.core.FireRedMapReader;
import studio.gba.core.RomMapView;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Runs only with a separately supplied, locally authorized exact cartridge. */
public final class FireRedCollisionLocalHarness {
    private static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private interface Operation {void run() throws IOException;}
    private static void reject(Operation op)throws IOException{
        try{op.run();}catch(IOException intended){return;}
        throw new AssertionError("ineligible edit accepted");
    }
    public static void main(String[] args)throws IOException{
        if(args.length!=1)throw new IllegalArgumentException("Exact local Rev1 only");
        File base=new File(args[0]);
        FireRedMapReader.Preview preview=FireRedMapReader.preview(base);
        require(preview.structure.supported,"requires exact Rev1");
        RomMapView map=preview.structure.map;
        Path work=Files.createTempDirectory("local-collision-");
        File patch=work.resolve("room.bps").toFile(),output=work.resolve("result.gba").toFile();
        File alias=work.resolve("alias.gba").toFile(),copy=work.resolve("copy.gba").toFile();
        try{
            byte[] before=Files.readAllBytes(base.toPath());
            RomMapView.Cell a=map.cell(8,7),b=map.cell(9,7);
            BedroomCollisionDraft draft=new BedroomCollisionDraft(preview);
            draft.select(a);draft.block();draft.select(b);draft.block();
            require(draft.pending().equals(Arrays.asList(a,b)),"both cells use structural admission");
            List<RomMapView.Cell> both=draft.pending();
            reject(()->FangameEditor.exportBedroomCollision(base,9,7,b.raw^1,patch));
            reject(()->FangameEditor.exportBedroomCollisions(base,Arrays.asList(a,map.cell(10,2)),patch));
            reject(()->FangameEditor.exportBedroomCollisions(base,Arrays.asList(a,map.cell(0,3)),patch));
            reject(()->FangameEditor.exportBedroomCollisions(base,Arrays.asList(a,a),patch));
            reject(()->FangameEditor.exportBedroomCollisions(base,Collections.emptyList(),patch));
            reject(()->FangameEditor.exportBedroomCollisions(base,both,base));
            Files.write(copy.toPath(),before);
            Files.createLink(alias.toPath(),copy.toPath());
            reject(()->FangameEditor.exportBedroomCollisions(copy,both,alias));
            require(!patch.exists(),"refusal creates no output");

            int pointer=java.nio.ByteBuffer.wrap(before,0x2d536c+12,4)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt();
            FangameEditor.exportBedroomCollisions(base,both,patch);
            BpsPatch.apply(base,patch,output);
            byte[] after=Files.readAllBytes(output.toPath());
            byte[] expected=before.clone();
            for(RomMapView.Cell cell:both)expected[pointer-0x08000000+2*(12*cell.y+cell.x)+1]|=4;
            require(Arrays.equals(expected,after),"exactly two selected collision bits must change");
            byte[] firstPatch=Files.readAllBytes(patch.toPath());
            FangameEditor.exportBedroomCollisions(base,Arrays.asList(b,a),patch);
            require(Arrays.equals(firstPatch,Files.readAllBytes(patch.toPath())),"patch is order invariant");

            ArrayList<RomMapView.Cell> choices=new ArrayList<>();
            for(RomMapView.Cell cell:map.cells){
                BedroomCollisionDraft single=new BedroomCollisionDraft(preview);
                single.select(cell);
                if(single.canBlock())choices.add(cell);
            }
            require(choices.size()>=20,"structural policy should admit more than two cells");
            List<RomMapView.Cell> bad=null;
            for(int i=0;i<choices.size()&&bad==null;i++)for(int j=i+1;j<choices.size();j++){
                BedroomCollisionDraft pair=new BedroomCollisionDraft(preview);
                pair.select(choices.get(i));pair.block();pair.select(choices.get(j));
                if(!pair.canBlock()){bad=Arrays.asList(choices.get(i),choices.get(j));break;}
            }
            require(bad!=null,"expected an internally disconnecting pair");
            final List<RomMapView.Cell> jointCut=bad;
            reject(()->FangameEditor.exportBedroomCollisions(base,jointCut,patch));
            require(Arrays.equals(firstPatch,Files.readAllBytes(patch.toPath())),"refusal must leave previous output intact");
            require(Arrays.equals(before,Files.readAllBytes(base.toPath())),"original changed");
            System.out.println("PASS exact local cartridge: "+choices.size()+" independently selectable cells, two-bit BPS replay, eight atomic refusals, original intact");
        }finally{
            Files.deleteIfExists(alias.toPath());
            Files.deleteIfExists(copy.toPath());
            Files.deleteIfExists(output.toPath());
            Files.deleteIfExists(patch.toPath());
            Files.deleteIfExists(work);
        }
    }
}
