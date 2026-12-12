package studio.gba.qa;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.accessibilityservice.AccessibilityService;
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

public final class MetatileDraftRunner extends Instrumentation {
    private static final String APP="studio.gba.app.metatile.romqa";
    private static final String PATCH="aspecto-habitacion.bps";
    private static final String MAP="Vista previa del mapa";
    private static final String DECORATE="Cambiar aspecto";
    private static final String BLOCK="Bloquear paso";
    private static final String UNDO="Deshacer último";
    private static final String EXPORT="Exportar BPS";
    private UiAutomation automation;
    private EditorActivity editor;
    private String stage="init";
    private final Rect fullCanvasBounds=new Rect();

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
            result.putString("studio_metatile_draft","STUDIO_METATILE_DOCUMENTSUI_OK");
            code=Activity.RESULT_OK;
        }catch(Throwable failure){
            result.putString("studio_metatile_error",stage+": "+android.util.Log.getStackTraceString(failure));
        }finally{
            if(editor!=null)runOnMainSync(editor::finish);
        }
        finish(code,result);
    }

    private void exercise()throws Exception{
        check(!patchExists(),"refusing a disposable emulator with an existing appearance BPS");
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

            stage="editor appearance affordance and draft isolation";
            openMap();
            expectCount(0);
            check(app(disabledLabel(DECORATE),false)&&app(disabledLabel(UNDO),false)
                &&app(disabledLabel(EXPORT),false),"empty draft enables controls");
            tapCell(10,2);
            check(app(disabledLabel(DECORATE),false),"warp must not allow appearance");
            tapCell(0,4);
            check(app(disabledLabel(DECORATE),false),"border must not allow appearance");
            tapCell(9,6);
            check(app(disabledLabel(DECORATE),false),"another editable floor must not allow appearance");
            tapCell(8,7);
            click(BLOCK);expectCount(1);
            check(app(disabledLabel(DECORATE),false),"collision draft enables appearance");
            click(UNDO);expectCount(0);
            check(app(enabledLabel(DECORATE),false),"undo collision did not unlock appearance");
            click(DECORATE);
            expectVisual();
            assertThumbnails();
            scroll(false);
            tapCell(9,6);
            expectVisual();
            check(app(disabledLabel(BLOCK),false)&&app(disabledLabel(DECORATE),false),
                "appearance draft permits collision or a second visual edit");
            click(UNDO);expectCount(0);
            check(!app(n->imageLabel(n,"Antes")||imageLabel(n,"Después"),false)&&app(disabledLabel(EXPORT),false),
                "undo did not clear appearance and export");
            tapCell(8,7);click(DECORATE);expectVisual();
            click("Cerrar");
            waitFor(()->!app(this::isCanvas,false)&&app(enabledLabel(MAP),false),"discard appearance draft");
            openMap();expectCount(0);
            check(app(disabledLabel(EXPORT),false),"dismissed appearance draft leaked");

            stage="cancel real BPS provider";
            createPatch();
            check(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK),"DocumentsUI back");
            waitFor(()->!picker(n->true,false)&&app(enabledLabel(MAP),false),"cancel returns to Studio");
            check(!patchExists(),"cancel left a BPS in Downloads");
            try(InputStream in=getTargetContext().getContentResolver().openInputStream(input)){
                check(in!=null&&Arrays.equals(source,in.readAllBytes()),"cancel altered the imported document");
            }

            stage="save real BPS and replay exact appearance byte";
            openMap();expectCount(0);
            createPatch();
            if(!picker(n->isLabel("Downloads",text(n))&&resource(n).endsWith(":id/breadcrumb_name"),false))
                openDownloads();
            waitFor(()->picker(this::isSave,true),"DocumentsUI Save");
            waitFor(()->app(n->isLabel("Parche guardado. No se cambió tu ROM.",text(n)),false),"written patch");
            try(InputStream in=shell("cat /sdcard/Download/"+PATCH)){Files.write(patch.toPath(),in.readAllBytes());}
            check(patch.length()>16,"no BPS in actual provider destination");
            BpsPatch.apply(base,patch,output);
            byte[] expected=source.clone();
            check((expected[0x2b8]&255)==0x5e,"unexpected authored appearance origin");
            expected[0x2b8]=(byte)0x5c;
            check(Arrays.equals(expected,Files.readAllBytes(output.toPath())),"only the appearance byte must change");
            try(InputStream in=getTargetContext().getContentResolver().openInputStream(input)){
                check(in!=null&&Arrays.equals(source,in.readAllBytes()),"imported document changed");
            }
        }finally{
            if(input!=null)getTargetContext().getContentResolver().delete(input,null,null);
            base.delete();patch.delete();output.delete();
            try(InputStream in=shell("rm -f /sdcard/Download/"+PATCH)){in.readAllBytes();}
        }
    }

    private void createPatch(){
        tapCell(8,7);click(DECORATE);expectVisual();click(EXPORT);
        waitFor(()->picker(this::isSave,false),"DocumentsUI Create");
        waitFor(()->picker(n->PATCH.equals(text(n)),false),"document has proposed appearance filename");
    }
    private boolean patchExists() throws Exception {
        try(InputStream in=shell("if test -f /sdcard/Download/"+PATCH+"; then echo present; fi")){
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.US_ASCII).trim().equals("present");
        }
    }
    private void expectVisual(){
        waitFor(()->app(n->text(n).contains("Borrador visual en 8, 7"),false),"appearance draft stays at original cell");
        check(app(enabledLabel(UNDO),false)&&app(enabledLabel(EXPORT),false),"appearance controls unavailable");
    }
    private void scroll(boolean forward){
        app(n->n.isScrollable()&&n.performAction(forward?AccessibilityNodeInfo.ACTION_SCROLL_FORWARD:
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD),false);
        waitForIdleSync();
    }
    private static boolean imageLabel(AccessibilityNodeInfo n,String label){
        return "android.widget.ImageView".contentEquals(n.getClassName())&&label.contentEquals(n.getContentDescription()==null?"":n.getContentDescription());
    }
    private boolean imageBounds(String label,Rect dst){
        return active(n->{if(!imageLabel(n,label))return false;n.getBoundsInScreen(dst);return dst.width()>32&&dst.height()>32;});
    }
    private void assertThumbnails(){
        Rect before=new Rect(),after=new Rect();
        if(!imageBounds("Antes",before)||!imageBounds("Después",after))scroll(true);
        waitFor(()->imageBounds("Antes",before)&&imageBounds("Después",after),"visible before/after artwork");
        Bitmap capture=automation.takeScreenshot();
        check(capture!=null,"screenshot unavailable");
        try{
            check(before.centerX()<after.centerX(),"thumbnail order");
            check(capture.getPixel(before.centerX(),before.centerY())==0xff14a028,"Antes does not display the authored green");
            check(capture.getPixel(after.centerX(),after.centerY())==0xffa01a29,"Después does not display the authored red");
        }finally{capture.recycle();}
    }
    private void openMap(){
        click(MAP);
        waitFor(()->active(n->{
            if(!isCanvas(n))return false;
            n.getBoundsInScreen(fullCanvasBounds);
            return completeCanvas(fullCanvasBounds);
        }),"real unclipped map canvas");
    }
    private void expectCount(int count){
        waitFor(()->app(n->text(n).endsWith("Bloqueos en borrador: "+count+"."),false),"draft count "+count);
    }
    private boolean active(Predicate<AccessibilityNodeInfo> match){
        AccessibilityNodeInfo node=automation.getRootInActiveWindow();
        return node!=null&&APP.contentEquals(pkg(node))&&find(node,match,false);
    }
    private static boolean completeCanvas(Rect canvas){
        return canvas.width()>100&&canvas.height()>70&&
            Math.abs(canvas.height()-Math.round(canvas.width()*2f/3f))<=2;
    }
    private boolean canvasAtTop(Rect bounds){
        return active(n->{if(!isCanvas(n))return false;n.getBoundsInScreen(bounds);return true;})
            &&completeCanvas(bounds)&&bounds.equals(fullCanvasBounds);
    }
    private void tapCell(int x,int y){
        Rect bounds=new Rect();
        if(!canvasAtTop(bounds))scroll(false);
        waitFor(()->canvasAtTop(bounds),"active unclipped canvas bounds");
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
        return c!=null&&c.toString().startsWith("Vista previa del fondo:");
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
