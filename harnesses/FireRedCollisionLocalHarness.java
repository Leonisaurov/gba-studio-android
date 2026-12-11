package app.gbafangame.editor;

import studio.gba.core.FireRedMapReader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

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
        studio.gba.core.RomMapView map=FireRedMapReader.inspect(base).map;
        require(map.cell(8,7).raw==0x305e,"original supported cell");
        int raw=map.cell(9,6).raw;
        Path work=Files.createTempDirectory("local-collision-");
        File patch=work.resolve("one.bps").toFile(),output=work.resolve("result.gba").toFile();
        try{
            byte[] before=Files.readAllBytes(base.toPath());
            reject(()->FangameEditor.exportBedroomCollision(base,9,6,raw^1,patch));
            reject(()->FangameEditor.exportBedroomCollision(base,10,2,map.cell(10,2).raw,patch));
            reject(()->FangameEditor.exportBedroomCollision(base,9,7,map.cell(9,7).raw,patch));
            reject(()->FangameEditor.exportBedroomCollision(base,9,6,raw,base));
            require(!patch.exists(),"refusal creates no output");
            // Derive the expected grid independently from the profile's known layout field.
            int pointer=java.nio.ByteBuffer.wrap(before,0x2d536c+12,4)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt();
            for(int[] cell:new int[][]{{8,7},{9,6}}){
                int x=cell[0],y=cell[1];
                int expected=pointer-0x08000000+2*(12*y+x)+1;
                FangameEditor.exportBedroomCollision(base,x,y,map.cell(x,y).raw,patch);
                BpsPatch.apply(base,patch,output);
                byte[] after=Files.readAllBytes(output.toPath());
                before[expected]|=4;
                require(Arrays.equals(before,after),"only the selected collision bit may change");
                before[expected]&=~4;
                require(Arrays.equals(before,Files.readAllBytes(base.toPath())),"original changed");
            }
            System.out.println("PASS exact local cartridge: two independent one-bit BPS replays, four refusals, original intact");

        }finally{
            Files.deleteIfExists(output.toPath());
            Files.deleteIfExists(patch.toPath());
            Files.deleteIfExists(work);
        }
    }
}
