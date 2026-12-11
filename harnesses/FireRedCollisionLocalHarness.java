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
        int raw=FireRedMapReader.inspect(base).map.cell(8,7).raw;
        require(raw==0x305e,"selected stock cell");
        int offset=Math.toIntExact(FireRedMapReader.planBedroomCollision(base,8,7,raw).offset);
        Path work=Files.createTempDirectory("local-collision-");
        File patch=work.resolve("one.bps").toFile(),output=work.resolve("result.gba").toFile();
        try{
            byte[] before=Files.readAllBytes(base.toPath());
            reject(()->FangameEditor.exportBedroomCollision(base,8,7,raw^1,patch));
            reject(()->FangameEditor.exportBedroomCollision(base,10,2,raw,patch));
            reject(()->FangameEditor.exportBedroomCollision(base,8,7,raw,base));
            require(!patch.exists(),"refusal creates no output");
            FangameEditor.exportBedroomCollision(base,8,7,raw,patch);
            BpsPatch.apply(base,patch,output);
            byte[] after=Files.readAllBytes(output.toPath());
            before[offset+1]|=4;
            require(Arrays.equals(before,after),"only the collision bit may change");
            before[offset+1]&=~4;
            require(Arrays.equals(before,Files.readAllBytes(base.toPath())),"original changed");
            System.out.println("PASS exact local cartridge: one collision bit, three clean refusals, original intact");
        }finally{
            Files.deleteIfExists(output.toPath());
            Files.deleteIfExists(patch.toPath());
            Files.deleteIfExists(work);
        }
    }
}
