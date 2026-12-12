package studio.gba.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.widget.Toast;
import app.gbafangame.editor.CompiledBpsExport;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import studio.gba.core.RomBaseIdentity;

/** Projects compile through the same existing exporter; BPS is just another delivery format. */
final class ProjectBpsFlow {
    private static final int BASE=14, SAVE=15;
    private static final long ROM_LIMIT=32L*1024*1024;
    interface Compiler { byte[] compile() throws Exception; }
    private final Activity activity;
    private Job active;
    private volatile boolean closed;
    private static final class Job {
        final String name;
        final Compiler compile;
        final BooleanSupplier current;
        final Runnable idle;
        final RomBaseIdentity pinned;
        final Consumer<RomBaseIdentity> saved;
        File base, patch;
        Uri source;
        RomBaseIdentity selected;
        Job(String name,Compiler compile,BooleanSupplier current,Runnable idle,
            RomBaseIdentity pinned,Consumer<RomBaseIdentity> saved){
            this.name=name;this.compile=compile;this.current=current;this.idle=idle;
            this.pinned=pinned;this.saved=saved;
        }
    }
    ProjectBpsFlow(Activity activity){this.activity=activity;}
    void request(String name,Compiler compile,BooleanSupplier current,Runnable idle,
                 RomBaseIdentity pinned,Consumer<RomBaseIdentity> saved){
        if(active!=null||closed){idle.run();return;}
        Job job=new Job(name,compile,current,idle,pinned,saved);active=job;
        choose(job,Intent.ACTION_OPEN_DOCUMENT,BASE);
    }
    private void choose(Job job,String action,int request){
        Intent intent=new Intent(action).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(request==BASE?"*/*":"application/octet-stream");
        if(request==SAVE)intent.putExtra(Intent.EXTRA_TITLE,job.name+".bps");
        try{activity.startActivityForResult(intent,request);}
        catch(android.content.ActivityNotFoundException unavailable){done(job,"No hay un selector de archivos disponible.");}
    }
    boolean handle(int request,int result,Intent data){
        if(request!=BASE&&request!=SAVE)return false;
        Job job=active;
        if(job==null||closed)return true;
        Uri picked=data==null?null:data.getData();
        if(result!=Activity.RESULT_OK||picked==null){done(job,null);return true;}
        if(!job.current.getAsBoolean()){done(job,"El proyecto cambió. Vuelve a elegir Exportar BPS.");return true;}
        if(request==BASE){
            job.source=picked;
            readBase(job,picked);
        }else{
            if(job.patch==null){done(job,null);return true;}
            if(sameDocument(job.source,picked)){done(job,"El parche no puede sobrescribir la ROM base.");return true;}
            write(job,picked);
        }
        return true;
    }
    private void readBase(Job job,Uri uri){
        new Thread(()->{
            File base=null;
            try{
                base=File.createTempFile("studio-base-",".gba",activity.getCacheDir());
                try(InputStream in=activity.getContentResolver().openInputStream(uri);
                    OutputStream out=new FileOutputStream(base)){
                    transfer(in,out,ROM_LIMIT);
                }
                CompiledBpsExport.Reference ref=CompiledBpsExport.inspectReference(base,job.pinned);
                RomBaseIdentity selected=ref.identity();
                final File file=base;base=null;
                activity.runOnUiThread(()->{
                    if(closed||active!=job){drop(file);return;}
                    job.base=file;job.selected=selected;
                    if(!job.current.getAsBoolean()){done(job,"El proyecto cambió. Vuelve a elegir Exportar BPS.");return;}
                    new AlertDialog.Builder(activity).setTitle("Confirmar ROM base")
                        .setMessage(ref.title+" · "+ref.gameCode+" · Rev. "+ref.revision+
                            " · SHA-256 "+selected.sha256.substring(0,12)+
                            "\n\nEl parche reproducirá tu compilación sobre esta copia exacta. No modifica la base ni convierte su código a C."+
                            (job.pinned==null?" Al guardar el parche, el proyecto recordará solo la huella de la ROM base.":""))
                        .setNegativeButton("Cancelar",(d,w)->done(job,null)).setOnCancelListener(d->done(job,null))
                        .setPositiveButton("Compilar parche",(d,w)->compile(job,ref)).show();
                });
            }catch(Exception failure){report(job,"No se abrió la ROM base",failure);}
            finally{drop(base);}
        },"studio-bps-read").start();
    }
    private void compile(Job job,CompiledBpsExport.Reference ref){
        if(closed||active!=job)return;
        if(!job.current.getAsBoolean()){done(job,"El proyecto cambió. Vuelve a elegir Exportar BPS.");return;}
        final File source=job.base;job.base=null;
        new Thread(()->{
            File compiled=null,patch=null;
            try{
                byte[] bytes=job.compile.compile();
                if(bytes==null||bytes.length<192||bytes.length>ROM_LIMIT)
                    throw new IOException("La compilación no produjo una ROM GBA válida.");
                compiled=File.createTempFile("studio-compiled-",".gba",activity.getCacheDir());
                try(OutputStream out=new FileOutputStream(compiled)){out.write(bytes);}
                patch=File.createTempFile("studio-patch-",".bps",activity.getCacheDir());
                CompiledBpsExport.Result result=CompiledBpsExport.export(source,ref,compiled,patch);
                if(result.noOp){
                    activity.runOnUiThread(()->done(job,"La compilación es idéntica a la base. No hace falta un parche."));
                    return;
                }
                final File ready=patch;patch=null;
                activity.runOnUiThread(()->{
                    if(closed||active!=job){drop(ready);return;}
                    if(!job.current.getAsBoolean()){
                        drop(ready);done(job,"El proyecto cambió. Vuelve a elegir Exportar BPS.");return;
                    }
                    job.patch=ready;
                    choose(job,Intent.ACTION_CREATE_DOCUMENT,SAVE);
                });
            }catch(Exception|LinkageError failure){report(job,"No se creó el parche",failure);}
            finally{drop(source);drop(compiled);drop(patch);}
        },"studio-bps-compile").start();
    }
    private void write(Job job,Uri uri){
        final File staged=job.patch;job.patch=null;
        new Thread(()->{
            try{
                try(InputStream in=new FileInputStream(staged);
                    OutputStream out=activity.getContentResolver().openOutputStream(uri,"wt")){
                    transfer(in,out,ROM_LIMIT+4096);
                }
                activity.runOnUiThread(()->{
                    if(!closed&&active==job&&job.current.getAsBoolean()&&job.pinned==null)
                        job.saved.accept(job.selected);
                    done(job,"Parche BPS guardado.");
                });
            }catch(Exception failure){report(job,"No se guardó el parche",failure);}
            finally{drop(staged);}
        },"studio-bps-write").start();
    }
    private static void transfer(InputStream in,OutputStream out,long max)throws IOException{
        if(in==null||out==null)throw new IOException("No se puede acceder al documento.");
        byte[] buffer=new byte[65536]; long count=0;
        for(int n;(n=in.read(buffer))!=-1;){
            if(n==0||n>max-count)throw new IOException("Documento incompleto o demasiado grande.");
            out.write(buffer,0,n); count+=n;
        }
    }
    private static boolean sameDocument(Uri a,Uri b){
        if(a==null)return false;
        if(a.equals(b))return true;
        if(!Objects.equals(a.getAuthority(),b.getAuthority()))return false;
        try{return DocumentsContract.getDocumentId(a).equals(DocumentsContract.getDocumentId(b));}
        catch(IllegalArgumentException notDocument){return false;}
    }
    private void report(Job job,String prefix,Throwable error){
        final String message=error.getMessage();
        activity.runOnUiThread(()->done(job,message==null?prefix:prefix+": "+message));
    }
    private void done(Job job,String message){
        if(active!=job)return;
        active=null;drop(job.base);drop(job.patch);job.idle.run();
        if(!closed&&message!=null)Toast.makeText(activity,message,Toast.LENGTH_LONG).show();
    }
    void close(){closed=true;if(active!=null)done(active,null);}
    private static void drop(File file){if(file!=null)file.delete();}
}
