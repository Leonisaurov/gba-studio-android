package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.List;

/** Same-address literal edit witness. Does not write a ROM, move an EOS, or edit a script. */
final class FireRedDialogueEditWitness {
    final long fileOffset;
    private final byte[] before, after;

    private FireRedDialogueEditWitness(long fileOffset, byte[] before, byte[] after) {
        this.fileOffset=fileOffset;this.before=before;this.after=after;
    }

    byte[] preimage(){return before.clone();}
    byte[] replacement(){return after.clone();}

    /**
     * Narrow Latin edit. Shortening is padded only at the end of the dialogue so
     * the original EOS and every following byte retain their address.
     */
    static FireRedDialogueEditWitness plan(RandomAccessFile rom,long pointer,FireRedDialogueStructure.Span owner,
           List<FireRedDialogueStructure.Span> otherOwners,int start,int length,String literal)throws IOException {
        var scan=FireRedDialogueStructure.scan(rom,pointer,owner,otherOwners);
        if(scan.status!=FireRedDialogueStructure.Status.COMPLETE)
            throw refuse("estructura "+scan.status);
        if(start<0||length<1||length>scan.consumed-1||start>scan.consumed-1-length)
            throw refuse("tramo literal fuera del texto");
        if(literal==null||literal.isEmpty()||literal.length()>length)
            throw refuse("capacidad del tramo");
        int end=start+length;
        if(literal.length()<length&&end!=scan.consumed-1)
            throw refuse("solo se puede acortar el último tramo literal");

        byte[] before=new byte[length], after=new byte[length];
        int seen=0;
        boolean latin=true;
        for(var token:scan.tokens){
            if(token.offset>=end)break;
            if(token.kind==FireRedDialogueStructure.Kind.EXTENDED){
                if(token.code==0x15)latin=false;
                if(token.code==0x16)latin=true;
            }
            if(token.offset<start)continue;
            if(token.kind!=FireRedDialogueStructure.Kind.GLYPH||!latin||!isLatin(token.code))
                throw refuse("el tramo no es un literal latino");
            if(token.offset!=start+seen)throw refuse("el tramo cruza un argumento");
            before[seen++]=(byte)token.code;
        }
        if(seen!=length)throw refuse("el tramo cruza un argumento");

        boolean visible=false, different=false;
        for(int i=0;i<length;i++){
            int code=i<literal.length()?latinCode(literal.charAt(i)):0;
            if(code<0)throw refuse("carácter no admitido");
            after[i]=(byte)code;
            visible|=code!=0;
            different|=before[i]!=after[i];
        }
        if(!visible||!different)throw refuse("texto vacío o sin cambios");

        long fileOffset=pointer-0x08000000L+start;
        byte[] current=new byte[length];
        rom.seek(fileOffset);rom.readFully(current);
        if(!java.util.Arrays.equals(current,before))throw refuse("cambió el texto de origen");
        return new FireRedDialogueEditWitness(fileOffset,before,after);
    }

    private static boolean isLatin(int b){
        return b==0||(b>=0xa1&&b<=0xaa)||(b>=0xbb&&b<=0xee)
            ||"¡¿!?.-,”’/'ÁÉÍÓÚÑáéíóúñ".codePoints().anyMatch(c->latinCode((char)c)==b);
    }

    private static int latinCode(char c){
        if(c>='A'&&c<='Z')return 0xbb+c-'A';
        if(c>='a'&&c<='z')return 0xd5+c-'a';
        if(c>='0'&&c<='9')return 0xa1+c-'0';
        switch(c){
            case ' ':return 0x00;
            case '¿':return 0x51;
            case '¡':return 0x52;
            case '!':return 0xab;
            case '?':return 0xac;
            case '.':return 0xad;
            case '-':return 0xae;
            case '”':return 0xb2;
            case '’':case '\'':return 0xb4;
            case ',':return 0xb8;
            case '/':return 0xba;
            case 'Á':return 0x02;
            case 'É':return 0x06;
            case 'Í':return 0x5a;
            case 'Ó':return 0x0e;
            case 'Ú':return 0x12;
            case 'Ñ':return 0x14;
            case 'á':return 0x17;
            case 'é':return 0x1b;
            case 'í':return 0x6f;
            case 'ó':return 0x23;
            case 'ú':return 0x27;
            case 'ñ':return 0x29;
            default:return -1;
        }
    }

    private static IOException refuse(String why){return new IOException("Borrador de diálogo rechazado: "+why+".");}
}
