import studio.gba.core.GbaCodeInspector;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;

public final class GbaCodeAssemblyHarness {
    public static void main(String[] args) throws Exception {
        Path directory=Path.of(args[0]);
        byte[] rom={55,66,77,88, 1,0,0,(byte)0xea, 0,0,0,(byte)0xff,
            2,0x20,0,(byte)0xf0,0,(byte)0xf8,0,(byte)0xde, 19};
        Path source=directory.resolve("synthetic.gba");
        Files.write(source,rom);
        byte[] sha=MessageDigest.getInstance("SHA-256").digest(rom);
        StringBuilder identity=new StringBuilder();
        for(byte b:sha)identity.append(String.format("%02x",b&255));
        for(GbaCodeInspector.Mode mode:GbaCodeInspector.Mode.values()){
            int start=mode==GbaCodeInspector.Mode.ARM?4:12;
            Path output=directory.resolve(mode.name()+".s");
            try(var stream=Files.newOutputStream(output)){
                GbaCodeInspector.exportAssembly(source.toFile(),0x08000000+start,mode,256,stream);
            }
            String listing=Files.readString(output);
            if(!listing.contains(identity)||!listing.contains("UNKNOWN")||!listing.contains("TRUNCATED")
                ||!listing.contains("DIRECT_BRANCH")||!listing.contains("modo: "+mode))
                throw new AssertionError(listing);
            Files.write(directory.resolve(mode.name()+".expected"),Arrays.copyOfRange(rom,start,rom.length));
        }
        ByteArrayOutputStream untouched=new ByteArrayOutputStream();
        try{
            GbaCodeInspector.exportAssembly(source.toFile(),0x08000001,GbaCodeInspector.Mode.THUMB,2,untouched);
            throw new AssertionError("misaligned address accepted");
        }catch(IllegalArgumentException expected){}
        if(untouched.size()!=0||!Arrays.equals(rom,Files.readAllBytes(source)))throw new AssertionError("dirty source or output");
        ByteArrayOutputStream bounded=new ByteArrayOutputStream();
        GbaCodeInspector.exportAssembly(source.toFile(),0x0800000C,GbaCodeInspector.Mode.THUMB,2,bounded);
        String listing=bounded.toString(StandardCharsets.UTF_8);
        if(listing.contains("UNKNOWN")||listing.contains("TRUNCATED")||!listing.contains("BL"))
            throw new AssertionError(listing);
        Files.writeString(directory.resolve("BOUND.s"),listing);
        Files.write(directory.resolve("BOUND.expected"),Arrays.copyOfRange(rom,12,18));
    }
}
