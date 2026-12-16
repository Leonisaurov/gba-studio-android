import app.gbafangame.editor.AssemblyWindowPatch;
import app.gbafangame.editor.BpsPatch;
import studio.gba.core.GbaCodeInspector;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class AssemblyWindowPatchHarness {
    static final int PC=0x080000C0;
    static final GbaCodeInspector.Mode THUMB=GbaCodeInspector.Mode.THUMB;
    static ByteArrayInputStream input(String text){
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
    static void reject(Path rom,String text,String reason)throws Exception{
        try { AssemblyWindowPatch.inspect(rom.toFile(),input(text)); }
        catch(IOException failure){
            if(!failure.getMessage().contains(reason))throw new AssertionError(failure);
            return;
        }
        throw new AssertionError("admitted: "+reason);
    }
    static String export(Path rom,int address,int count)throws Exception{
        var out=new ByteArrayOutputStream();
        GbaCodeInspector.exportAssembly(rom.toFile(),address,THUMB,count,out);
        return out.toString(StandardCharsets.UTF_8);
    }
    static void nativeSample(Path dir)throws Exception{
        // Tiny authored GBA program: ARM startup → Thumb → backdrop palette write.
        byte[] source = new byte[1024];
        var bytes = java.nio.ByteBuffer.wrap(source).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,0xEA00002E);
        source[0xb2]=(byte)0x96;source[0xbd]=(byte)-(0x19+0x96);
        bytes.position(0xc0);
        bytes.putInt(0xE59F0000).putInt(0xE12FFF10).putInt(0x080000D1).putInt(0);
        for(int op:new int[]{0x201F,0x4903,0x8008,0x2200,0x4902,0x800A,0xE7FE,0})
            bytes.putShort((short)op);
        bytes.putInt(0x05000000).putInt(0x04000000);
        Path rom=dir.resolve("asm-origin.gba"),patch=dir.resolve("asm-native.bps"),replay=dir.resolve("asm-patched.gba");
        Files.write(rom,source);
        String text=export(rom,0x080000D0,1);
        String wanted=text.replace("0x1F, 0x20","0x00, 0x20");
        AssemblyWindowPatch.inspect(rom.toFile(),input(wanted)).export(rom.toFile(),patch.toFile());
        BpsPatch.apply(rom.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=source.clone();expected[0xd0]=0;
        if(!Arrays.equals(source,Files.readAllBytes(rom))||!Arrays.equals(expected,Files.readAllBytes(replay)))
            throw new AssertionError("native fixture replay changed bytes beyond MOVS immediate");
    }
    static void nativeBatch(Path dir)throws Exception{
        byte[] source=new byte[1024];
        var bytes=java.nio.ByteBuffer.wrap(source).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,0xEA00002E);
        source[0xb2]=(byte)0x96;source[0xbd]=(byte)-(0x19+0x96);
        bytes.position(0xc0);
        bytes.putInt(0xE59F0000).putInt(0xE12FFF10).putInt(0x080000D1).putInt(0);
        // Combine red and green immediates, write palette then turn on BG mode.
        for(int op:new int[]{0x201F,0x2200,0x0152,0x4310,0x4903,0x8008,
                              0x2200,0x4903,0x800A,0xE7FE,0,0})bytes.putShort((short)op);
        bytes.putInt(0x05000000).putInt(0x04000000);
        Path rom=dir.resolve("asm-batch-origin.gba"),patch=dir.resolve("asm-batch.bps"),
                replay=dir.resolve("asm-batch-patched.gba");
        Files.write(rom,source);
        var red=AssemblyWindowPatch.inspect(rom.toFile(),input(export(rom,0x080000D0,1).replace("0x1F, 0x20","0x00, 0x20")));
        var green=AssemblyWindowPatch.inspect(rom.toFile(),input(export(rom,0x080000D2,1).replace("0x00, 0x22","0x1F, 0x22")));
        AssemblyWindowPatch.combine(java.util.List.of(green,red)).export(rom.toFile(),patch.toFile());
        BpsPatch.apply(rom.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=source.clone();expected[0xd0]=0;expected[0xd2]=31;
        if(!Arrays.equals(source,Files.readAllBytes(rom))||!Arrays.equals(expected,Files.readAllBytes(replay)))
            throw new AssertionError("batch fixture changed bytes beyond both MOVS immediates");
    }
    interface Attempt { void run()throws IOException; }
    static void refuse(Attempt attempt,String snippet)throws Exception{
        try{attempt.run();}
        catch(IOException failure){
            if(!failure.getMessage().contains(snippet))throw new AssertionError(failure);
            return;
        }
        throw new AssertionError("admitted "+snippet);
    }
    static void batchControls(Path dir,Path rom,byte[] source,Path patch,Path replay)throws Exception{
        String windowA=export(rom,PC,1).replace("0x01, 0x20","0x02, 0x20");
        String windowB=export(rom,PC+6,1).replace("0x01, 0x20","0x03, 0x20");
        var a=AssemblyWindowPatch.inspect(rom.toFile(),input(windowA));
        var b=AssemblyWindowPatch.inspect(rom.toFile(),input(windowB));
        var overlapping=AssemblyWindowPatch.inspect(rom.toFile(),input(
            export(rom,PC,4).replaceFirst("0x01, 0x20","0x08, 0x20")));
        refuse(()->AssemblyWindowPatch.combine(java.util.List.of(overlapping,b)),"se solapan");
        refuse(()->AssemblyWindowPatch.combine(java.util.Collections.nCopies(9,a)),"1 y 8");
        Path another=dir.resolve("another.gba");
        byte[] foreign=source.clone();foreign[230]^=1; Files.write(another,foreign);
        var other=AssemblyWindowPatch.inspect(another.toFile(),input(
            export(another,PC+6,1).replace("0x01, 0x20","0x03, 0x20")));
        refuse(()->AssemblyWindowPatch.combine(java.util.List.of(a,other)),"misma ROM");
        var batch=AssemblyWindowPatch.combine(java.util.List.of(b,a));
        if(batch.review().indexOf("0x080000C0:")>=batch.review().indexOf("0x080000C6:"))
            throw new AssertionError("not ordered by ROM address");
        batch.export(rom.toFile(),patch.toFile());
        BpsPatch.apply(rom.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=source.clone();expected[192]=2;expected[198]=3;
        if(!Arrays.equals(expected,Files.readAllBytes(replay)))throw new AssertionError("wrong merged bytes");
        byte[] prior=Files.readAllBytes(patch);
        var invalid=AssemblyWindowPatch.inspect(rom.toFile(),input(windowB.replace("0x03, 0x20","0x00, 0xDE")));
        refuse(()->AssemblyWindowPatch.combine(java.util.List.of(a,invalid)).export(rom.toFile(),patch.toFile()),
                "instrucción no reconocida");
        refuse(()->batch.export(another.toFile(),patch.toFile()),"No coincide");
        if(!Arrays.equals(prior,Files.readAllBytes(patch))||!Arrays.equals(source,Files.readAllBytes(rom)))
            throw new AssertionError("failed batch touched existing files");
        System.out.println("STUDIO_IMPORTED_ASM_BATCH_MIXED_OVERLAP_ATOMIC_OK");
    }
    public static void main(String[] args)throws Exception{
        if(args.length==2&&args[1].equals("--native")){
            nativeSample(Path.of(args[0]));return;
        }
        if(args.length==2&&args[1].equals("--native-batch")){
            nativeBatch(Path.of(args[0]));return;
        }
        Path dir=Path.of(args[0]),rom=dir.resolve("original.gba");
        byte[] source=new byte[249];
        source[0xb2]=(byte)0x96;source[0xbd]=(byte)-(0x19+0x96);
        for(int p=192;p+1<source.length;p+=2){source[p]=1;source[p+1]=0x20;}
        source[194]=0;source[195]=(byte)0xde; // unsupported Thumb halfword
        Files.write(rom,source);

        String text=export(rom,PC,256);
        String wanted=text.replaceFirst("0x01, 0x20","0x02, 0x20");
        var draft=AssemblyWindowPatch.inspect(rom.toFile(),input(wanted.replace("\n","\r\n")));
        if(!draft.review().equals("0x080000C0: 01 → 02\n"))throw new AssertionError(draft.review());

        Path patch=dir.resolve("edited.bps"),replay=dir.resolve("replayed.gba");
        draft.export(rom.toFile(),patch.toFile());
        BpsPatch.apply(rom.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=source.clone();expected[192]=2;
        if(!Arrays.equals(expected,Files.readAllBytes(replay))
            ||!Arrays.equals(source,Files.readAllBytes(rom))||Files.size(patch)>512)
            throw new AssertionError("unexpected replay/source bytes");
        var row=GbaCodeInspector.inspect(replay.toFile(),PC,THUMB,1).get(0);
        if(row.raw!=0x2002||!row.mnemonic.equals("MOVS"))throw new AssertionError("expected MOVS #2");

        reject(rom,text,"no contiene cambios");
        reject(rom,wanted.replace(".section", ".incbin \"../private.gba\"\n.section"),".byte");
        reject(rom,wanted.replace("0x00, 0xDE","0x01, 0xDE"),"filas opacas");
        reject(rom,wanted.replace("0x02, 0x20","0x02"),".byte");
        reject(rom,wanted.replace("0x02, 0x20","0x02, 0x20, 0x00"),".byte");
        reject(rom,wanted.replace("080000C0","080000C2"),".byte");
        reject(rom,wanted.replaceFirst("offset ROM: 0x000000C0","offset ROM: 0x000000C2"),".byte");
        reject(rom,wanted.replaceFirst("SHA-256 ROM: .","SHA-256 ROM: !"),"otra ROM");
        reject(rom,text.replace("0x01, 0x20","0x02, 0x20"),"16 bytes");
        reject(rom,export(rom,0x08000000,2),"cabecera GBA");
        reject(rom,"x".repeat(AssemblyWindowPatch.MAX_TEXT+1),"64 KiB");

        try{draft.export(rom.toFile(),rom.toFile());throw new AssertionError("output aliases base");}
        catch(IOException expectedRefusal){}
        if(!Arrays.equals(source,Files.readAllBytes(rom)))throw new AssertionError("base overwritten");

        var unsupported=AssemblyWindowPatch.inspect(rom.toFile(),input(text.replaceFirst("0x01, 0x20","0x00, 0xDE")));
        byte[] intactPatch=Files.readAllBytes(patch);
        try{unsupported.export(rom.toFile(),patch.toFile());throw new AssertionError("unknown output admitted");}
        catch(IOException expectedRefusal){
            if(!expectedRefusal.getMessage().contains("instrucción no reconocida"))throw expectedRefusal;
        }
        if(!Arrays.equals(intactPatch,Files.readAllBytes(patch)))throw new AssertionError("unknown edit touched patch");
        batchControls(dir,rom,source,patch,replay);
        byte[] different=source.clone();different[230]=4;Files.write(rom,different);
        reject(rom,wanted,"otra ROM");
        byte[] oldPatch=Files.readAllBytes(patch);
        try{draft.export(rom.toFile(),patch.toFile());throw new AssertionError("stale draft accepted");}
        catch(IOException expectedRefusal){}
        if(!Arrays.equals(different,Files.readAllBytes(rom))
            ||!Arrays.equals(oldPatch,Files.readAllBytes(patch)))throw new AssertionError("failure touched files");

        System.out.println("STUDIO_IMPORTED_ASM_MOVS_BPS_ROUNDTRIP_AND_STRICT_REFUSALS_OK");
    }
}
