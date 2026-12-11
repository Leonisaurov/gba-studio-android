package studio.gba.saffixture;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Writes only the project's authored test bytes as an ordinary MediaStore owner. */
public final class StageFixture extends Instrumentation {
    private static final String NAME="studio-authored-saf-fixture.gba";
    private static final String DIRECTORY=Environment.DIRECTORY_DOWNLOADS+"/";
    private static final Uri DOWNLOADS=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    private String mode;
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);mode=arguments.getString("mode");start();}

    private static byte[] bytes(){
        byte[] rom=new byte[512];
        byte[] title="STUDIO QA".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(title,0,rom,0xa0,title.length);
        byte[] code="SQA1".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(code,0,rom,0xac,code.length);
        rom[0xb2]=(byte)0x96;
        int sum=0x19;for(int i=0xa0;i<0xbd;i++)sum+=rom[i]&255;
        rom[0xbd]=(byte)-sum;
        ByteBuffer.wrap(rom).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0xe3a0002a).putInt(0xe2800001).putInt(0xeafffffe);
        return rom;
    }
    private static Uri find(ContentResolver resolver){
        try(Cursor c=resolver.query(DOWNLOADS,new String[]{"_id"},
            MediaStore.MediaColumns.DISPLAY_NAME+"=? AND "+MediaStore.MediaColumns.RELATIVE_PATH+"=?",
            new String[]{NAME,DIRECTORY},null)){
            if(c==null)throw new IllegalStateException();
            if(!c.moveToFirst())return null;
            Uri found=ContentUris.withAppendedId(DOWNLOADS,c.getLong(0));
            if(c.moveToNext())throw new IllegalStateException();
            return found;
        }
    }

    @Override public void onStart(){
        ContentResolver resolver=getTargetContext().getContentResolver();
        Uri inserted=null;
        Bundle report=new Bundle();
        try{
            byte[] authored=bytes();
            Uri row=find(resolver);
            if("write".equals(mode)){
                if(row!=null)throw new IllegalStateException();
                ContentValues values=new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME,NAME);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH,DIRECTORY);
                values.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
                values.put(MediaStore.MediaColumns.IS_PENDING,1);
                row=inserted=resolver.insert(DOWNLOADS,values);
                if(row==null)throw new IllegalStateException();
                try(OutputStream out=resolver.openOutputStream(row,"w")){
                    if(out==null)throw new IllegalStateException();
                    out.write(authored);
                }
                values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(resolver.update(row,values,null,null)!=1)throw new IllegalStateException();
            }else if(!"verify".equals(mode))throw new IllegalArgumentException();
            if(row==null||!row.equals(find(resolver)))throw new IllegalStateException();
            try(Cursor c=resolver.query(row,new String[]{MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.IS_PENDING},null,null,null)){
                if(c==null||!c.moveToFirst()||c.getLong(0)!=authored.length||c.getInt(1)!=0||c.moveToNext())
                    throw new IllegalStateException();
            }
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            byte[] buffer=new byte[1024];int total=0;
            try(InputStream in=resolver.openInputStream(row)){
                if(in==null)throw new IllegalStateException();
                for(int n;(n=in.read(buffer))!=-1;){total+=n;if(total>authored.length)throw new IllegalStateException();hash.update(buffer,0,n);}
            }
            byte[] actual=hash.digest();
            if(total!=authored.length||!MessageDigest.isEqual(actual,hash.digest(authored)))throw new IllegalStateException();
            StringBuilder hex=new StringBuilder();
            for(byte b:actual)hex.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
            report.putString("stream","STUDIO_AUTHORED_DOWNLOAD_OK "+total+" "+hex+"\n");
            finish(Activity.RESULT_OK,report);
        }catch(Exception rejected){
            if(inserted!=null)try{resolver.delete(inserted,null,null);}catch(RuntimeException ignored){}
            report.putString("stream","STUDIO_AUTHORED_DOWNLOAD_FAILED "+rejected.getClass().getSimpleName()+"\n");
            finish(Activity.RESULT_CANCELED,report);
        }
    }
}
