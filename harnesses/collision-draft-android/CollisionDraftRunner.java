package studio.gba.qa;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import app.gbafangame.editor.BpsPatch;
import app.gbafangame.editor.EditorActivity;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class CollisionDraftRunner extends Instrumentation {
    private static final String APP="studio.gba.app.collisionqa";
    private static final String PATCH="colision-habitacion.bps";
    private static final String MAP="Vista previa del mapa";
    private static final String BLOCK="Bloquear paso";
    private static final String UNDO="Deshacer último";
    private static final String EXPORT="Exportar BPS";
    private UiAutomation automation;
    private EditorActivity editor;
    private String stage="init";

    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            check(APP.equals(getTargetContext().getPackageName()),"refusing production app");
            automation=getUiAutomation();
            AccessibilityServiceInfo info=automation.getServiceInfo();
            info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS |
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            automation.setServiceInfo(info);
            exercise();
            result.putString("studio_collision_draft","STUDIO_MULTI_COLLISION_DOCUMENTSUI_OK");
            code=Activity.RESULT_OK;
        }catch(Throwable failure){
            result.putString("studio_collision_error",stage+": "+android.util.Log.getStackTraceString(failure));
        }finally{
            if(editor!=null)runOnMainSync(editor::finish);
        }
        finish(code,result);
    }

    private void exercise()throws Exception{
        String name="studio-authored-"+SystemClock.uptimeMillis()+".gba";
        Uri input=null;
        File base=File.createTempFile("synthetic-base-", ".gba",getTargetContext().getCacheDir());
        File patch=File.createTempFile("provider-out-", ".bps",getTargetContext().getCacheDir());
        File output=File.createTempFile("synthetic-replay-", ".gba",getTargetContext().getCacheDir());
        try{
            stage="import fixture";
            byte[] source;
            try(InputStream in=getContext().getAssets().open("authored.gba")){source=in.readAllBytes();}
            check(source.length==0x2000&&source[0xac]=='S',"unexpected authored fixture");
            Files.write(base.toPath(),source);
            input=publishInput(name,source);
            editor=(EditorActivity)startActivitySync(new Intent(getTargetContext(),EditorActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitFor(()->picker(node->true,false),"DocumentsUI import");
            if(!picker(node->text(node).equals(name),true)){
                openDownloads();
                waitFor(()->picker(node->text(node).equals(name),true),"select fixture");
            }
            waitFor(()->app(enabledLabel(MAP),false),"actual import enabled map");

            stage="stage/undo/cancel draft";
            openMap();
            expectCount(0);
            check(app(disabledLabel(UNDO),false)&&app(disabledLabel(EXPORT),false),"empty draft enables controls");
            tapCell(10,2);
            check(app(disabledLabel(BLOCK),false),"warp must not allow collision");
            tapCell(2,2);
            check(app(disabledLabel(BLOCK),false),"metatile behavior must not allow collision");
            stagePair();
            click(UNDO);
            expectCount(1);
            check(app(enabledLabel(EXPORT),false)&&app(enabledLabel(BLOCK),false),
                "undo should leave first block and free second");
            tapCell(8,7);
            check(app(disabledLabel(BLOCK),false),"first block missing after undo");
            click("Cerrar");
            waitFor(()->!app(this::isCanvas,false)&&app(enabledLabel(MAP),false),"discard draft");
            openMap();expectCount(0);
            check(app(disabledLabel(EXPORT),false),"canceled draft leaked");

            stage="save actual BPS";
            stagePair();
            click(EXPORT);
            waitFor(()->picker(this::isSave,false),"DocumentsUI Create");
            if(!picker(n->isLabel("Downloads",text(n))&&resource(n).endsWith(":id/breadcrumb_name"),false))
                openDownloads();
            waitFor(()->picker(this::isSave,true),"DocumentsUI Save");
            waitFor(()->app(n->isLabel("Parche guardado. No se cambió tu ROM.",text(n)),false),"written patch");
            try(InputStream in=shell("cat /sdcard/Download/"+PATCH)){Files.write(patch.toPath(),in.readAllBytes());}
            check(patch.length()>16,"no BPS in actual provider destination");
            BpsPatch.apply(base,patch,output);
            byte[] expected=source.clone();
            expected[0x200+2*(7*12+8)+1]|=4;
            expected[0x200+2*(6*12+9)+1]|=4;
            check(Arrays.equals(expected,Files.readAllBytes(output.toPath())),"only the two selected bits must change");
            try(InputStream in=getTargetContext().getContentResolver().openInputStream(input)){
                check(in!=null&&Arrays.equals(source,in.readAllBytes()),"imported document changed");
            }
        }finally{
            if(input!=null)getTargetContext().getContentResolver().delete(input,null,null);
            base.delete();patch.delete();output.delete();
            try(InputStream in=shell("rm -f /sdcard/Download/"+PATCH)){in.readAllBytes();}
        }
    }

    private void stagePair()throws Exception{
        tapCell(8,7);click(BLOCK);expectCount(1);
        tapCell(9,6);
        check(app(enabledLabel(BLOCK),false),"second safe cell not editable with first staged");
        click(BLOCK);expectCount(2);
        check(app(disabledLabel(BLOCK),false)&&app(enabledLabel(UNDO),false)&&app(enabledLabel(EXPORT),false),
            "two-cell draft controls incorrect");
    }
    private void openMap(){
        click(MAP);
        waitFor(()->app(this::isCanvas,false),"real map canvas");
    }
    private void expectCount(int count){
        waitFor(()->app(n->text(n).endsWith("Bloqueos en borrador: "+count+"."),false),"draft count "+count);
    }
    private boolean active(Predicate<AccessibilityNodeInfo> match){
        AccessibilityNodeInfo node=automation.getRootInActiveWindow();
        return node!=null&&APP.contentEquals(pkg(node))&&find(node,match,false);
    }
    private void tapCell(int x,int y){
        Rect bounds=new Rect();
        waitFor(()->active(n->{if(!isCanvas(n))return false;n.getBoundsInScreen(bounds);return true;})
            &&bounds.width()>100&&bounds.height()>70,"active canvas bounds");
        int px=bounds.left+Math.round((x+.5f)*16*bounds.width()/240f);
        int py=bounds.top+Math.round((y+.5f)*16*bounds.height()/160f);
        check(bounds.contains(px,py),"authored cell off screen");
        long now=SystemClock.uptimeMillis();
        // Same real Android touchscreen stream proven by MapCatalogRunner.
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,px,py,0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{
                check(automation.injectInputEvent(event,true),"touch injection "+action+" at cell "+x+","+y);
            }finally{event.recycle();}
        }
        waitFor(()->active(n->text(n).startsWith("Celda "+x+", "+y+" ·")),"touch selected expected cell");
    }
    private boolean isCanvas(AccessibilityNodeInfo n){
        CharSequence c=n.getContentDescription();
        return c!=null&&c.toString().startsWith("Mapa de estructura:");
    }
    private void click(String label){waitFor(()->app(enabledLabel(label),true),label);}
    private Predicate<AccessibilityNodeInfo> enabledLabel(String label){return n->n.isEnabled()&&isLabel(label,text(n));}
    private Predicate<AccessibilityNodeInfo> disabledLabel(String label){return n->!n.isEnabled()&&isLabel(label,text(n));}
    private static boolean isLabel(String expected,String rendered){
        return expected.toUpperCase(Locale.ROOT).equals(rendered.toUpperCase(Locale.ROOT));
    }
    private void openDownloads(){
        Predicate<AccessibilityNodeInfo> root=n->isLabel("Downloads",text(n))&&!resource(n).endsWith(":id/breadcrumb_name");
        if(picker(root,true))return;
        waitFor(()->picker(n->{
            CharSequence d=n.getContentDescription();
            return d!=null&&(isLabel("Show roots",d.toString())||isLabel("Open navigation drawer",d.toString()));
        },true),"DocumentsUI navigation drawer");
        waitFor(()->picker(root,true),"Downloads root");
    }
    private boolean isSave(AccessibilityNodeInfo node){
        String id=resource(node);
        return isLabel("Save",text(node))&&("android.widget.Button".contentEquals(node.getClassName())
            ||id.endsWith(":id/action_menu_save")||id.equals("android:id/button1"));
    }
    private boolean app(Predicate<AccessibilityNodeInfo> match,boolean click){
        return visit(n->APP.contentEquals(pkg(n)),match,click);
    }
    private boolean picker(Predicate<AccessibilityNodeInfo> match,boolean click){
        return visit(n->"com.android.documentsui".contentEquals(pkg(n))
            ||"com.google.android.documentsui".contentEquals(pkg(n)),match,click);
    }
    private boolean visit(Predicate<AccessibilityNodeInfo> ownership,Predicate<AccessibilityNodeInfo> match,boolean click){
        for(AccessibilityWindowInfo w:automation.getWindows()){
            AccessibilityNodeInfo n=w.getRoot();
            if(n!=null&&ownership.test(n)&&find(n,match,click))return true;
        }
        AccessibilityNodeInfo n=automation.getRootInActiveWindow();
        return n!=null&&ownership.test(n)&&find(n,match,click);
    }
    private boolean find(AccessibilityNodeInfo n,Predicate<AccessibilityNodeInfo> match,boolean click){
        if(n.isVisibleToUser()&&match.test(n)){
            if(!click)return true;
            for(AccessibilityNodeInfo p=n;p!=null;p=p.getParent()){
                if(p.isEnabled()&&p.isClickable()&&p.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
            }
        }
        for(int i=0;i<n.getChildCount();i++){
            AccessibilityNodeInfo child=n.getChild(i);
            if(child!=null&&find(child,match,click))return true;
        }
        return false;
    }
    private Uri publishInput(String name,byte[] source)throws Exception{
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        meta.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
        meta.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/");
        meta.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=getTargetContext().getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
        check(uri!=null,"cannot publish fixture");
        try(OutputStream out=getTargetContext().getContentResolver().openOutputStream(uri,"wt")){
            check(out!=null,"fixture output");out.write(source);
        }
        ContentValues ready=new ContentValues();
        ready.put(MediaStore.MediaColumns.IS_PENDING,0);
        check(getTargetContext().getContentResolver().update(uri,ready,null,null)==1,"fixture not visible");
        return uri;
    }
    private InputStream shell(String command){
        ParcelFileDescriptor fd=automation.executeShellCommand(command);
        return new ParcelFileDescriptor.AutoCloseInputStream(fd);
    }
    private static CharSequence pkg(AccessibilityNodeInfo n){return n.getPackageName()==null?"":n.getPackageName();}
    private static String text(AccessibilityNodeInfo n){return n.getText()==null?"":n.getText().toString().trim();}
    private static String resource(AccessibilityNodeInfo n){String id=n.getViewIdResourceName();return id==null?"":id;}
    private void waitFor(BooleanSupplier goal,String label){
        long end=SystemClock.uptimeMillis()+18_000;
        do{waitForIdleSync();if(goal.getAsBoolean())return;SystemClock.sleep(100);}while(SystemClock.uptimeMillis()<end);
        throw new AssertionError("Timed out: "+label);
    }
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
}
