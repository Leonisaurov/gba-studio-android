package app.gbafangame.editor;

import studio.gba.core.FireRedMapReader;
import studio.gba.core.RomMapView;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;

/** Local semantic cartridge editor, no Android dependencies. Use on an I/O worker. */
public final class FangameEditor {
    private static final int ROM_MAX=32*1024*1024, HEADER=192, NAME=11, SP=0xff;
    private static final String DEFINITION="Pokémon Rojo Fuego (USA, revisión 1)";
    // Published retail cartridge SHA-256; see docs/rom-editor-profile.md.
    private static final Profile FIRE_RED=new Profile("BPRE",1,16*1024*1024,0x245f50,412,
        "729041b940afe031302d630fdbe57c0c145f3f7b6d9b8eca5e98678d0ca4d059");
    private static final char[] GLYPHS=glyphs();

    private FangameEditor(){}

    public static final class Species {
        public final int id;
        public final String name;
        private Species(int id,String name){this.id=id;this.name=name;}
        @Override public String toString(){return name;}
    }

    public static final class Inspection {
        public final String title,gameCode,reason;
        public final int revision;
        public final boolean supported;
        public final List<Species> species;
        private Inspection(String title,String gameCode,int revision,boolean supported,String reason,List<Species> species){
            this.title=title;this.gameCode=gameCode;this.revision=revision;
            this.supported=supported;this.reason=reason;this.species=Collections.unmodifiableList(species);
        }
    }

    // A host-only test can instantiate its own profile; public entry points only use FIRE_RED.
    static final class Profile {
        final String code,sha;
        final int revision,size,offset,entries;
        Profile(String code,int revision,int size,int offset,int entries,String sha){
            if(code==null||!code.matches("[A-Z0-9]{4}")||revision<0||revision>255||size<HEADER||
               size>ROM_MAX||offset<HEADER||entries<2||(long)offset+NAME*(long)entries>size||
               sha==null||!sha.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Perfil GBA inválido");
            this.code=code;this.revision=revision;this.size=size;this.offset=offset;this.entries=entries;this.sha=sha;
        }
        boolean editable(int id){return id>0&&id<entries&&(id<=251||id>=277);}
        long row(int id){return offset+(long)id*NAME;}
    }

    public static boolean validGbaHeader(File rom)throws IOException{
        try(RandomAccessFile in=open(rom)){return validHeader(header(in));}
    }

    public static Inspection inspect(File rom)throws IOException{return inspect(rom,FIRE_RED);}
    static Inspection inspect(File rom,Profile profile)throws IOException{
        try(RandomAccessFile f=open(rom)){
            byte[] h=header(f);
            String title=ascii(h,0xa0,12),code=ascii(h,0xac,4);
            int revision=h[0xbc]&255;
            String reason=match(f,profile,h);
            if(reason!=null)return new Inspection(title,code,revision,false,reason,Collections.emptyList());
            ArrayList<Species> species=new ArrayList<>();
            byte[] name=new byte[NAME];
            for(int id=1;id<profile.entries;id++){
                if(!profile.editable(id))continue;
                f.seek(profile.row(id));f.readFully(name);
                species.add(new Species(id,decode(name)));
            }
            return new Inspection(title,code,revision,true,
                profile==FIRE_RED?DEFINITION:"Perfil de prueba",species);
        }
    }

    public static void exportSpeciesRename(File original,int speciesId,String newName,File outputBps)throws IOException{
        exportSpeciesRename(original,speciesId,newName,outputBps,FIRE_RED);
    }

    static void exportSpeciesRename(File original,int speciesId,String newName,File output,Profile profile)throws IOException{
        if(!profile.editable(speciesId))throw new IOException("La especie no es editable en esta ROM");
        byte[] name=encode(newName);
        exportEdit(original,output,profile,profile.row(speciesId),name,null);
    }

    public static void exportBedroomCollision(File original,int x,int y,int seenRaw,File output) throws IOException {
        FireRedMapReader.CollisionEdit edit=FireRedMapReader.planBedroomCollision(original,x,y,seenRaw);
        exportEdits(original,output,FIRE_RED,Collections.singletonList(Edit.collision(edit)));
    }

    public static void exportBedroomCollisions(File original,List<RomMapView.Cell> cells,File output)throws IOException{
        List<Edit> edits=new ArrayList<>();
        for(FireRedMapReader.CollisionEdit e:FireRedMapReader.planBedroomCollisions(original,cells))
            edits.add(Edit.collision(e));
        exportEdits(original,output,FIRE_RED,edits);
    }

    public static void exportBedroomMetatile(File original,int x,int y,int seenRaw,int replacementId,File output)throws IOException{
        FireRedMapReader.MetatileEdit e=FireRedMapReader.planBedroomMetatile(original,x,y,seenRaw,replacementId);
        exportEdit(original,output,FIRE_RED,e.offset,Edit.word(e.replacement),Edit.word(e.original));
    }

    private static final class Edit {
        final long offset;
        final byte[] replacement,expected;
        Edit(long offset,byte[] replacement,byte[] expected){
            this.offset=offset;this.replacement=replacement;this.expected=expected;
        }
        static Edit collision(FireRedMapReader.CollisionEdit e){
            return new Edit(e.offset,word(e.replacement),word(e.original));
        }
        private static byte[] word(int value){return new byte[]{(byte)value,(byte)(value>>>8)};}
    }

    private static void exportEdit(File original,File output,Profile profile,long offset,
                                   byte[] replacement,byte[] expectedBefore)throws IOException{
        exportEdits(original,output,profile,Collections.singletonList(new Edit(offset,replacement,expectedBefore)));
    }

    private static void exportEdits(File original,File output,Profile profile,List<Edit> draft)throws IOException{
        if(draft.isEmpty())throw new IOException("No hay cambios para exportar");
        List<Edit> edits=new ArrayList<>(draft);
        edits.sort(java.util.Comparator.comparingLong(e->e.offset));
        long previous=HEADER;
        for(Edit e:edits){
            if(e.replacement.length<1||e.replacement.length>NAME||
                    e.offset<previous||e.offset>profile.size-e.replacement.length)
                throw new IOException("La edición se solapa o está fuera del perfil de la ROM");
            previous=e.offset+e.replacement.length;
        }
        Path source=original.toPath(),dest=output.toPath().toAbsolutePath().normalize();
        if(original.getCanonicalFile().equals(output.getCanonicalFile()) ||
                (Files.exists(dest)&&Files.isSameFile(source,dest)))
            throw new IOException("El parche no puede sobrescribir la ROM original");

        Path patch=null,replay=null;
        try(RandomAccessFile rom=open(original)){
            byte[] h=header(rom);
            String reason=match(rom,profile,h);
            if(reason!=null)throw new IOException(reason);
            for(Edit e:edits){
                byte[] before=new byte[e.replacement.length];rom.seek(e.offset);rom.readFully(before);
                if(e.expected==null){
                    if(decode(before).equals(decode(e.replacement)))throw new IOException("La especie ya tiene ese nombre");
                }else if(!MessageDigest.isEqual(e.expected,before))throw new IOException("Cambió una celda del borrador");
            }
            patch=Files.createTempFile(dest.getParent(),".fangame-patch-",".part");
            byte[] expected=writePatch(rom,edits,profile,patch);
            replay=Files.createTempFile(dest.getParent(),".fangame-replay-",".part");
            BpsPatch.apply(original,patch.toFile(),replay.toFile());
            if(Files.size(replay)!=profile.size||!MessageDigest.isEqual(expected,sha256(replay)))
                throw new IOException("El parche aplicado no coincide con la edición");
            Files.delete(replay);replay=null;
            Files.move(patch,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{
            try{if(replay!=null)Files.deleteIfExists(replay);}
            finally{if(patch!=null)Files.deleteIfExists(patch);}
        }
    }

    private static RandomAccessFile open(File original)throws IOException{
        if(!Files.isRegularFile(original.toPath()))throw new IOException("Elige un archivo GBA local");
        return new RandomAccessFile(original,"r");
    }

    private static byte[] header(RandomAccessFile rom)throws IOException{
        if(rom.length()<HEADER||rom.length()>ROM_MAX)throw new IOException("La ROM debe medir entre 192 bytes y 32 MiB");
        byte[] h=new byte[HEADER];rom.seek(0);rom.readFully(h);return h;
    }
    private static String ascii(byte[] bytes,int offset,int count){
        StringBuilder out=new StringBuilder();
        for(int i=offset;i<offset+count&&bytes[i]!=0;i++){
            int c=bytes[i]&255;
            out.append((char)(c>=32&&c<=126?c:'?'));
        }
        return out.toString().trim();
    }
    private static boolean validHeader(byte[] h){
        int check=0x19;
        for(int i=0xa0;i<=0xbd;i++)check+=h[i]&255;
        return (h[0xb2]&255)==0x96&&(check&255)==0;
    }

    private static String match(RandomAccessFile rom,Profile profile,byte[] h)throws IOException{
        if(!validHeader(h))return "La cabecera GBA es inválida";
        if(!profile.code.equals(ascii(h,0xac,4))||(h[0xbc]&255)!=profile.revision||rom.length()!=profile.size)
            return "Esta edición o revisión de la ROM aún no es editable";
        MessageDigest sha=digest("SHA-256");
        byte[] block=new byte[65536];rom.seek(0);
        for(long pending=profile.size;pending>0;){
            int n=(int)Math.min(pending,block.length);
            rom.readFully(block,0,n);sha.update(block,0,n);pending-=n;
        }
        return rom.read()==-1&&profile.sha.equals(hex(sha.digest()))?null:"La ROM no coincide con la edición original sin modificar";
    }

    private static byte[] writePatch(RandomAccessFile rom,List<Edit> edits,Profile profile,Path patch)throws IOException{
        CRC32 sourceCrc=new CRC32(),targetCrc=new CRC32(),patchCrc=new CRC32();
        MessageDigest sourceHash=digest("SHA-256"),targetHash=digest("SHA-256");
        byte[] block=new byte[65536];rom.seek(0);
        for(long offset=0;offset<profile.size;){
            int n=(int)Math.min(block.length,profile.size-offset);
            rom.readFully(block,0,n);
            sourceCrc.update(block,0,n);sourceHash.update(block,0,n);
            for(Edit e:edits){
                long from=Math.max(e.offset,offset),to=Math.min(e.offset+e.replacement.length,offset+n);
                if(from<to)System.arraycopy(e.replacement,(int)(from-e.offset),block,(int)(from-offset),(int)(to-from));
            }
            targetCrc.update(block,0,n);targetHash.update(block,0,n);
            offset+=n;
        }
        if(rom.read()!=-1||!profile.sha.equals(hex(sourceHash.digest())))
            throw new IOException("La ROM de origen cambió durante la edición");
        try(OutputStream out=new CheckedOutputStream(new BufferedOutputStream(Files.newOutputStream(patch)),patchCrc)){
            out.write("BPS1".getBytes(StandardCharsets.US_ASCII));
            writeNumber(out,profile.size);writeNumber(out,profile.size);writeNumber(out,0);
            long afterLast=0;
            for(Edit e:edits){
                sourceRead(out,e.offset-afterLast);
                writeNumber(out,((e.replacement.length-1L)<<2)|1);out.write(e.replacement);
                afterLast=e.offset+e.replacement.length;
            }
            sourceRead(out,profile.size-afterLast);
            writeCrc(out,sourceCrc.getValue());writeCrc(out,targetCrc.getValue());
            writeCrc(out,patchCrc.getValue());
        }
        return targetHash.digest();
    }
    private static void sourceRead(OutputStream out,long count)throws IOException{
        if(count>0)writeNumber(out,(count-1)<<2);
    }
    private static void writeNumber(OutputStream out,long n)throws IOException{
        while(n>=128){out.write((int)n&127);n=(n>>>7)-1;}
        out.write((int)n|128);
    }
    private static void writeCrc(OutputStream out,long n)throws IOException{
        for(int i=0;i<4;i++)out.write((int)(n>>>(i*8))&255);
    }
    private static MessageDigest digest(String algorithm){
        try{return MessageDigest.getInstance(algorithm);}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static byte[] sha256(Path path)throws IOException{
        MessageDigest sha=digest("SHA-256");
        byte[] buffer=new byte[65536];
        try(BufferedInputStream in=new BufferedInputStream(Files.newInputStream(path))){
            for(int n;(n=in.read(buffer))!=-1;)sha.update(buffer,0,n);
        }
        return sha.digest();
    }
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes)out.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
        return out.toString();
    }
    static byte[] encode(String input)throws IOException{
        String text=Normalizer.normalize(input==null?"":input.trim(),Normalizer.Form.NFC);
        if(text.length()<1||text.length()>=NAME)throw new IOException("Escribe un nombre de 1 a 10 caracteres");
        byte[] result=new byte[NAME];
        for(int i=0;i<text.length();i++){
            boolean matched=false;
            for(int k=0;k<GLYPHS.length;k++){
                char value=text.charAt(i);
                if(value=='’')value='\'';
                if(GLYPHS[k]!=0&&GLYPHS[k]==value){result[i]=(byte)k;matched=true;break;}
            }
            if(!matched)throw new IOException("El nombre incluye caracteres no admitidos por esta edición");
        }
        result[text.length()]=(byte)SP;
        return result;
    }
    private static String decode(byte[] slot)throws IOException{
        StringBuilder text=new StringBuilder();
        for(byte b:slot){
            int code=b&255;
            if(code==SP){
                if(text.length()==0)break;
                return text.toString();
            }
            if(GLYPHS[code]==0)break;
            text.append(GLYPHS[code]);
        }
        throw new IOException("La tabla de nombres no coincide con el perfil auditado");
    }
    private static char[] glyphs(){
        char[] result=new char[256];
        assign(result,0x00," ÀÁÂÇÈÉÊËÌ");
        assign(result,0x0b,"ÎÏÒÓÔŒÙÚÛÑßàá");
        assign(result,0x19,"çèéêëì");
        assign(result,0x20,"îïòóôœùúûñºª");
        assign(result,0x2d,"&+");
        assign(result,0x51,"¿¡");
        assign(result,0x5a,"Í%()");
        assign(result,0x68,"â");assign(result,0x6f,"í");
        assign(result,0xa1,"0123456789!?.-·…“”‘'♂♀¥,×/");
        assign(result,0xbb,"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz");
        assign(result,0xf0,":ÄÖÜäöü");
        return result;
    }
    private static void assign(char[] map,int start,String text){
        for(int i=0;i<text.length();i++)map[start+i]=text.charAt(i);
    }
}
