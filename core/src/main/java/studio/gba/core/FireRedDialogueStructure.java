package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Conservative text tokenization for a supplied ownership interval, not a ROM text finder or executor. */
final class FireRedDialogueStructure {
    private static final long ROM_BASE=0x08000000L;
    private static final int MAX_ROM=32*1024*1024, MAX_REGION=4096, MAX_OWNERS=4096;
    enum Status { COMPLETE, OUTSIDE_ROM, OUTSIDE_OWNER, ALIAS, LIMIT, UNTERMINATED, TRUNCATED_CONTROL, UNSUPPORTED_CONTROL }
    enum Kind { GLYPH, LINE, SCROLL_PROMPT, PAGE_PROMPT, PLACEHOLDER, EXTENDED, EXTRA_SYMBOL, KEYPAD_ICON }
    static final class Span {
        final long address;
        final int bytes;
        Span(long address,int bytes){this.address=address;this.bytes=bytes;}
    }
    static final class Token {
        final Kind kind;
        final int code, offset;
        private final byte[] args;
        private Token(Kind kind,int code,int offset,byte[] args){
            this.kind=kind;this.code=code;this.offset=offset;this.args=args;
        }
        byte[] arguments(){return args.clone();}
    }
    static final class Result {
        final Status status;
        final int consumed;
        final List<Token> tokens;
        private Result(Status status,int consumed,List<Token> tokens){
            this.status=status;this.consumed=consumed;this.tokens=tokens;
        }
    }
    private FireRedDialogueStructure(){}
    private static Result failure(Status status,int consumed){
        return new Result(status,consumed,Collections.emptyList());
    }

    /** Interior pointers and overlaps remain ambiguous; never search beyond the trusted interval for EOS. */
    static Result scan(RandomAccessFile rom,long pointer,Span owned,List<Span> otherOwners)throws IOException {
        long fileSize=rom.length();
        if(fileSize<192||fileSize>MAX_ROM||!inRom(owned,fileSize)||
                pointer<ROM_BASE+192||pointer>=ROM_BASE+fileSize)
            return failure(Status.OUTSIDE_ROM,0);
        if(pointer!=owned.address){
            boolean interior=pointer>owned.address&&pointer<owned.address+owned.bytes;
            return failure(interior?Status.ALIAS:Status.OUTSIDE_OWNER,0);
        }
        if(owned.bytes>MAX_REGION||otherOwners==null||otherOwners.size()>MAX_OWNERS)
            return failure(Status.LIMIT,0);
        for(Span other:otherOwners){
            if(!inRom(other,fileSize))return failure(Status.OUTSIDE_ROM,0);
            if(owned.address<other.address+other.bytes&&other.address<owned.address+owned.bytes)
                return failure(Status.ALIAS,0);
        }
        byte[] buf=new byte[owned.bytes];
        rom.seek(pointer-ROM_BASE);
        rom.readFully(buf);
        List<Token> tokens=new ArrayList<>();
        for(int p=0;p<buf.length;){
            int start=p, value=buf[p++]&255;
            if(value==0xff)return new Result(Status.COMPLETE,p,Collections.unmodifiableList(tokens));
            Kind kind=Kind.GLYPH;
            int code=value, argc=0;
            switch(value){
                case 0xfe:kind=Kind.LINE;break;
                case 0xfa:kind=Kind.SCROLL_PROMPT;break;
                case 0xfb:kind=Kind.PAGE_PROMPT;break;
                case 0xfd:kind=Kind.PLACEHOLDER;argc=1;break;
                case 0xf9:kind=Kind.EXTRA_SYMBOL;argc=1;break;
                case 0xf8:kind=Kind.KEYPAD_ICON;argc=1;break;
                case 0xfc:
                    kind=Kind.EXTENDED;
                    if(p==buf.length)return failure(Status.TRUNCATED_CONTROL,start);
                    code=buf[p++]&255;
                    argc=extendedWidth(code);
                    if(argc<0)return failure(Status.UNSUPPORTED_CONTROL,start);
                    break;
                default:break;
            }
            if(argc>buf.length-p)return failure(Status.TRUNCATED_CONTROL,start);
            byte[] args=new byte[argc];
            System.arraycopy(buf,p,args,0,argc);
            p+=argc;
            tokens.add(new Token(kind,code,start,args));
        }
        return failure(Status.UNTERMINATED,buf.length);
    }

    private static boolean inRom(Span s,long fileSize){
        return s!=null&&s.bytes>0&&s.address>=ROM_BASE+192&&s.address<=ROM_BASE+fileSize-s.bytes;
    }

    private static int extendedWidth(int code){
        // FireRed's GetExtCtrlCodeLength includes the opcode, not the FC prefix.
        // ESCAPE (0x0c) is excluded because its renderer also looks ahead.
        switch(code){
            case 0x01:case 0x02:case 0x03:case 0x05:case 0x06:case 0x08:case 0x0d:
            case 0x0e:case 0x11:case 0x12:case 0x13:case 0x14:return 1;
            case 0x0b:case 0x10:return 2;
            case 0x04:return 3;
            case 0x07:case 0x09:case 0x0a:case 0x0f:case 0x15:case 0x16:case 0x17:case 0x18:return 0;
            default:return -1;
        }
    }
}
