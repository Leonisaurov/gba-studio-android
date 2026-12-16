package app.gbafangame.editor;

import studio.gba.core.RomBaseIdentity;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;

/** Offline delta from one pinned base to the exact compiled artifact. Call on an I/O worker. */
public final class CompiledBpsExport {
    private static final int HEADER=192, CHUNK=64*1024, MATCH_MIN=8;
    private static final long MAX=32L*1024*1024;
    private CompiledBpsExport(){}

    public static final class Reference {
        public final String title,gameCode,sha256;
        public final int revision;
        public final long size;
        private Reference(byte[] header,long size,byte[] digest){
            title=ascii(header,0xa0,12);
            gameCode=ascii(header,0xac,4);
            revision=header[0xbc]&255;
            sha256=hex(digest);
            this.size=size;
        }

        public RomBaseIdentity identity(){ return new RomBaseIdentity(size,sha256); }
    }

    public static final class Result {
        public final boolean noOp;
        public final long patchBytes;
        private Result(boolean noOp,long patchBytes){this.noOp=noOp;this.patchBytes=patchBytes;}
    }

    /** Record full identity when the user selects a private staged base cartridge. */
    public static Reference inspectReference(File base)throws IOException{
        Path path=base.toPath();
        long length=size(path);
        MessageDigest hash=sha();
        byte[] h=new byte[HEADER], chunk=new byte[CHUNK];
        try(DataInputStream in=readable(path)){
            in.readFully(h); requireHeader(h);
            hash.update(h);
            for(long pending=length-HEADER;pending>0;){
                int n=(int)Math.min(pending,chunk.length);
                in.readFully(chunk,0,n);hash.update(chunk,0,n);pending-=n;
            }
            if(in.read()!=-1)throw new IOException("La ROM base cambió mientras se leía");
        }
        return new Reference(h,length,hash.digest());
    }

    /** Refuse a different copy before the caller exposes confirmation or starts compiling. */
    public static Reference inspectReference(File base,RomBaseIdentity pinned)throws IOException{
        Reference ref=inspectReference(base);
        if(pinned!=null)pinned.requireMatch(ref.identity());
        return ref;
    }

    /** The original and compiled artifacts are never opened for writing. */
    public static Result export(File base,Reference expectedReference,File compiled,File outputBps)throws IOException{
        if(expectedReference==null)throw new IOException("Selecciona primero la ROM base exacta");
        Path source=base.toPath(),target=compiled.toPath(),out=outputBps.toPath().toAbsolutePath().normalize();
        requireDestination(source,target,out);
        long sourceSize=size(source),targetSize=size(target);
        if(sourceSize!=expectedReference.size)throw new IOException("La ROM base cambió desde su selección");

        Path patch=Files.createTempFile(out.getParent(),".studio-bps-",".part"), replay=null;
        try{
            Encoded encoded=encode(source,target,patch,sourceSize,targetSize,expectedReference.sha256);
            if(encoded.identical){
                requireUnchanged(source,target,sourceSize,targetSize,expectedReference,encoded);
                return new Result(true,0);
            }
            replay=Files.createTempFile(out.getParent(),".studio-bps-replay-",".part");
            BpsPatch.apply(base,patch.toFile(),replay.toFile());
            if(Files.size(replay)!=targetSize||!MessageDigest.isEqual(encoded.targetSha,digest(replay,targetSize)))
                throw new IOException("El parche no reproduce la compilación exacta");
            Files.delete(replay);replay=null;
            requireUnchanged(source,target,sourceSize,targetSize,expectedReference,encoded);
            long count=Files.size(patch);
            requireDestination(source,target,out);
            Files.move(patch,out,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            return new Result(false,count);
        }finally{
            try{if(replay!=null)Files.deleteIfExists(replay);}
            finally{Files.deleteIfExists(patch);}
        }
    }

    private static void requireUnchanged(Path source,Path target,long sourceSize,long targetSize,
                                         Reference expected,Encoded encoded)throws IOException{
        if(!hex(digest(source,sourceSize)).equals(expected.sha256)||
           !MessageDigest.isEqual(digest(target,targetSize),encoded.targetSha))
            throw new IOException("Una ROM cambió antes de verificar el parche");
    }

    private static void requireDestination(Path source,Path target,Path out)throws IOException{
        if(Files.isSymbolicLink(out)||
            out.equals(source.toAbsolutePath().normalize())||out.equals(target.toAbsolutePath().normalize())||
            (Files.exists(out)&&(Files.isSameFile(out,source)||Files.isSameFile(out,target))))
            throw new IOException("El parche no puede sobrescribir una entrada");
    }

    private static long size(Path path)throws IOException{
        if(!Files.isRegularFile(path))throw new IOException("Se requiere una ROM GBA local");
        long n=Files.size(path);
        if(n<HEADER||n>MAX)throw new IOException("La ROM GBA debe medir entre 192 bytes y 32 MiB");
        return n;
    }
    private static void requireHeader(byte[] data)throws IOException{
        int sum=0x19;
        for(int i=0xa0;i<=0xbd;i++)sum+=data[i]&255;
        if((data[0xb2]&255)!=0x96||(sum&255)!=0)throw new IOException("La cabecera GBA no es válida");
    }

    private static String ascii(byte[] data,int at,int length){
        StringBuilder b=new StringBuilder();
        for(int i=at;i<at+length&&data[i]!=0;i++){
            int c=data[i]&255;b.append((char)(c>=32&&c<=126?c:'?'));
        }
        return b.toString().trim();
    }

    private static final class Encoded{
        final boolean identical; final byte[] targetSha;
        Encoded(boolean identical,byte[] targetSha){this.identical=identical;this.targetSha=targetSha;}
    }

    private static Encoded encode(Path src,Path tgt,Path patch,long srcSize,long tgtSize,String referenceSha)throws IOException{
        byte[] left=new byte[CHUNK],right=new byte[CHUNK];
        CRC32 sourceCrc=new CRC32(),targetCrc=new CRC32(),patchCrc=new CRC32();
        MessageDigest sourceSha=sha(),targetSha=sha();
        boolean identical=srcSize==tgtSize;
        try(DataInputStream original=readable(src);DataInputStream modified=readable(tgt);
            FileOutputStream file=new FileOutputStream(patch.toFile());
            OutputStream out=new CheckedOutputStream(new BufferedOutputStream(file,CHUNK),patchCrc)){
            out.write(new byte[]{'B','P','S','1'});
            number(out,srcSize);number(out,tgtSize);number(out,0); // No input names or paths.
            long at=0, consumedSource=0;
            long targetCopyPosition=0;
            while(at<tgtSize){
                int n=(int)Math.min(CHUNK,tgtSize-at);
                int available=(int)Math.min(n,srcSize-consumedSource);
                original.readFully(left,0,available);
                modified.readFully(right,0,n);
                if(at==0){requireHeader(left);requireHeader(right);}
                sourceCrc.update(left,0,available);sourceSha.update(left,0,available);
                targetCrc.update(right,0,n);targetSha.update(right,0,n);
                if(identical&&!equalPrefix(left,right,n))identical=false;
                targetCopyPosition=emitBlock(left,available,right,n,out,at,targetCopyPosition);
                at+=n;consumedSource+=available;
            }
            while(consumedSource<srcSize){
                int n=(int)Math.min(CHUNK,srcSize-consumedSource);
                original.readFully(left,0,n);
                sourceCrc.update(left,0,n);sourceSha.update(left,0,n);
                consumedSource+=n;
            }
            if(original.read()!=-1||modified.read()!=-1)
                throw new IOException("Una ROM cambió de tamaño durante la exportación");
            if(!hex(sourceSha.digest()).equals(referenceSha))
                throw new IOException("La ROM base no coincide con la referencia exacta seleccionada");
            little(out,sourceCrc.getValue());little(out,targetCrc.getValue());little(out,patchCrc.getValue());
            out.flush();file.getFD().sync();
        }
        return new Encoded(identical,targetSha.digest());
    }

    private static boolean equalPrefix(byte[] a,byte[] b,int n){
        for(int i=0;i<n;i++)if(a[i]!=b[i])return false;
        return true;
    }

    private static long emitBlock(byte[] source,int available,byte[] target,int count,OutputStream out,long offset,long targetCopyPosition)throws IOException{
        int at=0,literal=0;
        while(at<available){
            int start=at;
            while(at<available&&source[at]==target[at])at++;
            int length=at-start;
            if(length>=MATCH_MIN||(length>0&&start==0&&at==count)){
                targetCopyPosition=emitLiteral(target,literal,start-literal,out,offset,targetCopyPosition);
                number(out,((long)length-1)<<2); // SourceRead
                literal=at;
            }
            if(at<available)at++;
        }
        return emitLiteral(target,literal,count-literal,out,offset,targetCopyPosition);
    }
    private static long emitLiteral(byte[] target,int begin,int len,OutputStream out,
                                    long offset,long targetCopyPosition)throws IOException{
        int end=begin+len, literal=begin;
        for(int i=begin;i<end;){
            int next=i+1;
            while(next<end&&target[next]==target[i])next++;
            if(next-i>=16){
                // Emit one seed byte, then copy from that byte at distance one.
                writeLiteral(target,literal,i+1-literal,out);
                int copyLength=next-i-1;
                long source=offset+i, delta=source-targetCopyPosition;
                number(out,(((long)copyLength-1)<<2)|3);
                number(out,(Math.abs(delta)<<1)|(delta<0?1:0));
                targetCopyPosition=source+copyLength;
                literal=next;
            }
            i=next;
        }
        writeLiteral(target,literal,end-literal,out);
        return targetCopyPosition;
    }
    private static void writeLiteral(byte[] target,int begin,int len,OutputStream out)throws IOException{
        if(len>0){number(out,(((long)len-1)<<2)|1);out.write(target,begin,len);}
    }
    private static void number(OutputStream out,long n)throws IOException{
        while(n>=128){out.write((int)(n&127));n=(n>>>7)-1;}
        out.write((int)n|128);
    }
    private static void little(OutputStream out,long n)throws IOException{
        for(int i=0;i<4;i++)out.write((int)(n>>>(8*i))&255);
    }
    private static DataInputStream readable(Path path)throws IOException{
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(path)));
    }
    private static MessageDigest sha(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static byte[] digest(Path path,long length)throws IOException{
        MessageDigest md=sha();byte[] b=new byte[CHUNK];
        try(DataInputStream in=readable(path)){
            for(long pending=length;pending>0;){
                int n=(int)Math.min(pending,b.length);
                in.readFully(b,0,n);md.update(b,0,n);pending-=n;
            }
            if(in.read()!=-1)throw new IOException("La ROM verificada cambió durante la relectura");
        }
        return md.digest();
    }
    private static String hex(byte[] data){
        StringBuilder out=new StringBuilder(data.length*2);
        for(byte b:data)out.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
        return out.toString();
    }
}
