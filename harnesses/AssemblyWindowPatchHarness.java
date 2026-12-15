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
    public static void main(String[] args)throws Exception{
        if(args.length==2&&args[1].equals("--native")){
            nativeSample(Path.of(args[0]));return;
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
