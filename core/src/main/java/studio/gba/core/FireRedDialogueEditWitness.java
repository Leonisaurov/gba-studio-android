package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.List;

/** Same-address literal edit witness. Does not write a ROM, move an EOS, or edit a script. */
final class FireRedDialogueEditWitness {
    static final int MAX_CONTEXT_GLYPHS=24;
    final long fileOffset;
    final Preview preview;
    /** Plain text only, not a rendering of controls or proof the dialogue will fit its box. */
    static final class Preview {
        final String left, original, proposed, right;
        final int trailingPadding;
        private Preview(String left,String original,String proposed,String right,int trailingPadding){
            this.left=left;this.original=original;this.proposed=proposed;this.right=right;
            this.trailingPadding=trailingPadding;
        }
    }
    private final byte[] before, after;

    private FireRedDialogueEditWitness(long fileOffset, byte[] before, byte[] after,Preview preview) {
        this.fileOffset=fileOffset;this.before=before;this.after=after;this.preview=preview;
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
        var preview=preview(scan.tokens,start,end,before,after,literal.length());
        return new FireRedDialogueEditWitness(fileOffset,before,after,preview);
    }

    private static final String EXTRA_LATIN=" ¡¿!?.-,”’/ÁÉÍÓÚÑáéíóúñ";

    private static boolean isLatin(int code){return latinGlyph(code)!=0;}

    private static char latinGlyph(int code){
        if(code>=0xbb&&code<=0xd4)return (char)('A'+code-0xbb);
        if(code>=0xd5&&code<=0xee)return (char)('a'+code-0xd5);
        if(code>=0xa1&&code<=0xaa)return (char)('0'+code-0xa1);
        for(int i=0;i<EXTRA_LATIN.length();i++){
            char c=EXTRA_LATIN.charAt(i);
            if(latinCode(c)==code)return c;
        }
        return 0;
    }

    private static Preview preview(List<FireRedDialogueStructure.Token> tokens,int start,int end,
                                  byte[] before,byte[] after,int glyphCount){
        var left=new StringBuilder(MAX_CONTEXT_GLYPHS);
        var right=new StringBuilder(MAX_CONTEXT_GLYPHS);
        boolean latin=true;
        for(var token:tokens){
            char glyph=latin&&token.kind==FireRedDialogueStructure.Kind.GLYPH?latinGlyph(token.code):0;
            if(token.offset<start){
                if(glyph==0)left.setLength(0);
                else{
                    if(left.length()==MAX_CONTEXT_GLYPHS)left.deleteCharAt(0);
                    left.append(glyph);
                }
            }else if(token.offset>=end){
                if(glyph==0||right.length()==MAX_CONTEXT_GLYPHS)break;
                right.append(glyph);
            }
            if(token.kind==FireRedDialogueStructure.Kind.EXTENDED){
                if(token.code==0x15)latin=false;
                if(token.code==0x16)latin=true;
            }
        }
        return new Preview(left.toString(),decode(before,before.length),decode(after,glyphCount),
                           right.toString(),after.length-glyphCount);
    }
    private static String decode(byte[] bytes,int length){
        var out=new StringBuilder(length);
        for(int i=0;i<length;i++)out.append(latinGlyph(bytes[i]&255));
        return out.toString();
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
