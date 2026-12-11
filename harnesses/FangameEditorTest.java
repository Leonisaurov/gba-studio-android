package app.gbafangame.editor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.CRC32;

public final class FangameEditorTest {
    private static final int TABLE=65520, ENTRIES=412, SIZE=71520;

    private static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
    private static void reject(Throwing action,String text)throws Exception{
        try{action.run();throw new AssertionError("unexpected success "+text);}catch(IOException expected){}
    }
    interface Throwing{void run()throws Exception;}
    private static int row(int id){return TABLE+id*11;}
    private static void ascii(byte[] b,int from,String text){
        byte[] v=text.getBytes(StandardCharsets.US_ASCII);System.arraycopy(v,0,b,from,v.length);
    }
    private static void fixHeader(byte[] header){
        int c=0x19;for(int j=0xa0;j<0xbd;j++)c+=header[j]&255;
        header[0xbd]=(byte)-c;
    }
    private static byte[] fixture(){
        byte[] image=new byte[SIZE];
        Arrays.fill(image,(byte)0x41);
        ascii(image,0xa0,"TEST PROJECT");ascii(image,0xac,"BPRE");
        image[0xb2]=(byte)0x96;image[0xbc]=1;fixHeader(image);
        for(int id=0;id<ENTRIES;id++){
            // The fixture's names use hand-calculated cartridge bytes, not the editor encoder.
            byte[] entry={(byte)0xc0,(byte)0xd2,(byte)0xa1,(byte)0xff,0,0,0,0,0,0,0};
            System.arraycopy(entry,0,image,row(id),entry.length);
        }
        return image;
    }
    private static String sha256(byte[] b)throws Exception{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder s=new StringBuilder();
        for(int v:hash)s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));
        return s.toString();
    }
    private static long number(ByteArrayInputStream in){
        long n=0,factor=1;while(true){
            int b=in.read();
            check(b>=0,"truncated number");
            n+=(b&127)*factor;
            if((b&128)!=0)return n;
            factor*=128;n+=factor;
        }
    }
    private static long crc(byte[] a,int n){
        CRC32 c=new CRC32();c.update(a,0,n);return c.getValue();
    }
    private static long readCrc(byte[] a,int at){
        long v=0;
        for(int i=0;i<4;i++)v|=(long)(a[at+i]&255)<<(8*i);
        return v;
    }
    private static void verifyStructure(byte[] patch,byte[] source,byte[] edited,int id,byte[] expected)throws Exception{
        int end=patch.length-12;
        byte[] magic="BPS1".getBytes(StandardCharsets.US_ASCII);
        check(Arrays.equals(magic,Arrays.copyOfRange(patch,0,4)),"BPS magic");
        ByteArrayInputStream in=new ByteArrayInputStream(patch,4,end-4);
        check(number(in)==SIZE&&number(in)==SIZE&&number(in)==0,"sizes and absence of metadata");
        check(number(in)==4L*(row(id)-1),"prefix SourceRead");
        check(number(in)==41,"exactly 11 literal bytes");
        byte[] literal=new byte[11];
        check(in.read(literal)==11&&Arrays.equals(literal,expected),"only own new name payload");
        check(number(in)==4L*(SIZE-row(id)-11-1)&&in.read()==-1,"suffix and end");
        check(readCrc(patch,end)==crc(source,source.length),"base CRC");
        check(readCrc(patch,end+4)==crc(edited,edited.length),"target CRC");
        check(readCrc(patch,end+8)==crc(patch,patch.length-4),"patch CRC");
    }

    public static void main(String[] args)throws Exception{
        Path work=Files.createTempDirectory("fangame-editor-test-");
        try{
            Path original=work.resolve("original.gba"),patch=work.resolve("rename.bps"),replay=work.resolve("replay.gba");
            byte[] before=fixture();
            Files.write(original,before);
            FangameEditor.Profile profile=new FangameEditor.Profile("BPRE",1,SIZE,TABLE,ENTRIES,sha256(before));
            check(!FangameEditor.inspect(original.toFile()).supported,"synthetic profile cannot enter public edition gate");
            FangameEditor.Inspection status=FangameEditor.inspect(original.toFile(),profile);
            check(status.supported&&status.species.size()==386&&status.title.equals("TEST PROJECT"),"exact identity and catalog");
            check(status.species.get(0).id==1&&status.species.get(0).name.equals("FX0"),"table decode");
            check(status.species.get(250).id==251&&status.species.get(251).id==277&&
                status.species.get(385).id==411,"skipped placeholders and included last real row");
            check(Arrays.equals(FangameEditor.encode("Nin\u0303o"),new byte[]{
                (byte)0xc8,(byte)0xdd,0x29,(byte)0xe3,(byte)0xff,0,0,0,0,0,0}),"NFC and real text encoding");
            check(FangameEditor.encode("1234567890")[10]==(byte)0xff,"ten-byte name ends inside record");

            byte[] replacement={(byte)0xc8,(byte)0xdd,0x29,(byte)0xe3,(byte)0xff,0,0,0,0,0,0};
            for(int id:new int[]{1,251,277,411}){
                FangameEditor.exportSpeciesRename(original.toFile(),id,"Niño",patch.toFile(),profile);
                byte[] patchBytes=Files.readAllBytes(patch);
                check(patchBytes.length<=44,"sparse patch only");
                BpsPatch.apply(original.toFile(),patch.toFile(),replay.toFile());
                byte[] expected=before.clone();System.arraycopy(replacement,0,expected,row(id),11);
                byte[] actual=Files.readAllBytes(replay);
                check(Arrays.equals(expected,actual),"reapplies with only target slot modified");
                verifyStructure(patchBytes,before,actual,id,replacement);
                check(Arrays.equals(before,Files.readAllBytes(original)),"original physically unchanged");
            }
            byte[] last=Files.readAllBytes(patch);
            for(int id:new int[]{-1,0,252,276,412,501})
                reject(()->FangameEditor.exportSpeciesRename(original.toFile(),id,"Niño",patch.toFile(),profile),"placeholder or out of range");
            for(String text:new String[]{"","           ","abcdefghijk","😃","START\nSTOP","FX0"})
                reject(()->FangameEditor.exportSpeciesRename(original.toFile(),1,text,patch.toFile(),profile),"invalid/unchanged name");
            reject(()->FangameEditor.exportSpeciesRename(original.toFile(),1,"Niño",original.toFile(),profile),"same file");
            Path alias=work.resolve("alias.bps");
            Files.createLink(alias,original);
            reject(()->FangameEditor.exportSpeciesRename(original.toFile(),1,"Niño",alias.toFile(),profile),"hard link");
            byte[] mismatch=before.clone();mismatch[256]^=1;
            Files.write(original,mismatch);
            check(!FangameEditor.inspect(original.toFile(),profile).supported,"header alone cannot enable the editor");
            reject(()->FangameEditor.exportSpeciesRename(original.toFile(),1,"Niño",patch.toFile(),profile),"wrong full hash");
            mismatch[0xbc]=2;fixHeader(mismatch);Files.write(original,mismatch);
            check(!FangameEditor.inspect(original.toFile(),profile).supported,"wrong revision");
            mismatch[0xbd]^=1;Files.write(original,mismatch);
            check(!FangameEditor.inspect(original.toFile(),profile).supported,"bad header CRC");
            check(Arrays.equals(last,Files.readAllBytes(patch)),"prior good patch preserved after errors");
            try(java.util.stream.Stream<Path> files=Files.list(work)){
                check(files.noneMatch(p->p.toString().endsWith(".part")),"no transient output preserved");
            }
            System.out.println("PASS 386 species projection, 4 row-local BPS replays, exact revision/aliases/invalid text");
        }finally{
            try(java.util.stream.Stream<Path> files=Files.list(work)){
                for(Path p:(Iterable<Path>)files::iterator)Files.delete(p);
            }
            Files.delete(work);
        }
    }
}
