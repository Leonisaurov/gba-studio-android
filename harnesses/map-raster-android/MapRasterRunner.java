package studio.gba.qa;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import app.gbafangame.editor.EditorActivity;
import java.io.InputStream;
import java.io.IOException;
import java.util.Set;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class MapRasterRunner extends Instrumentation {
    private static final String APP="studio.gba.app.rasterqa";
    private static final String MAP="Vista previa del mapa";
    private static final String BLOCK="Bloquear paso";
    private static final String UNDO="Deshacer último";
    private static final String EXPORT="Exportar BPS";
    private UiAutomation automation;
    private EditorActivity editor;
    private static final String LAUNCHER_ANR="Application Not Responding: com.android.launcher3";
    private String stage="init";
    private boolean launcherAnrDismissed;

    private long pickerWaitMillis=35_000, volumeWaitMillis=30_000;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        if(args!=null&&"true".equals(args.getString("slowGuest"))){
            pickerWaitMillis=120_000;
            volumeWaitMillis=100_000;
        }
        start();
    }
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
            result.putString("studio_map_raster","STUDIO_MAP_RASTER_DOCUMENTSUI_OK");
            code=Activity.RESULT_OK;
        }catch(Throwable failure){
            result.putString("studio_map_raster_windows",windowSummary());
            result.putString("studio_map_raster_error",stage+": "+android.util.Log.getStackTraceString(failure));
        }finally{
            result.putBoolean("studio_map_raster_launcher_anr_dismissed",launcherAnrDismissed);
            if(editor!=null)runOnMainSync(editor::finish);
        }
        finish(code,result);
    }

    private void exercise()throws Exception{
        String name="studio-authored-"+SystemClock.uptimeMillis()+".gba";
        Uri input=null;
        try {
            stage="import synthetic map through DocumentsUI";
            byte[] source;
            try(InputStream in=getContext().getAssets().open("authored.gba")){source=in.readAllBytes();}
            check(source.length==0x4000&&source[0xac]=='S',"unexpected authored fixture");
            stage="prepare mounted MediaStore primary Downloads for synthetic fixture";
            input=publishInput(name,source);
            stage="import synthetic map through DocumentsUI";
            editor=(EditorActivity)startActivitySync(new Intent(getTargetContext(),EditorActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitFor(()->{
                dismissActiveLauncherAnr();
                return activePicker();
            },"foreground DocumentsUI import",pickerWaitMillis);
            if(!picker(node->text(node).equals(name),true)){
                openDownloads();
                waitFor(()->picker(node->text(node).equals(name),true),"select fixture");
            }
            waitFor(()->app(enabledLabel(MAP),false),"actual import enabled map");
            stage="primary and secondary map raster pixels";
            openCatalog();
            click("Mapa 4 · 0 (6 × 4)");
            activeLabel("Solo lectura · Fondo estático · disposición 2 · 1 conexiones");
            activeLabel("1 objetos · 1 accesos · 1 eventos");
            waitFor(()->canvasPixels(true,0xffff0000,0xff0000ff),"on-screen red and blue packed tile cells");
            assertNoEditing();
            tapCell(2,1);
            activeLabel("Celda 2, 1 · Metatile 18 · Altura 5 · Colisión 1");
            assertNoEditing();
            click("Cerrar");
            waitFor(()->!active(this::isCanvas),"raster viewer closes");

            stage="unsupported flash callback fallback";
            openCatalog();
            click("Mapa 4 · 2 (6 × 4)");
            activeLabel("Solo lectura · Estructura · disposición 3 · 1 conexiones");
            waitFor(()->canvasPixels(false,0xff2a3a48,0xff2a3a48),"on-screen structural fallback is not the packed raster");
            assertNoEditing();
            tapCell(2,1);
            activeLabel("Celda 2, 1 · Metatile 18 · Altura 5 · Colisión 1");
            assertNoEditing();
            try(InputStream in=getTargetContext().getContentResolver().openInputStream(input)){
                check(in!=null&&Arrays.equals(source,in.readAllBytes()),"imported document changed");
            }
        }finally{
            if(input!=null)getTargetContext().getContentResolver().delete(input,null,null);
        }
    }

    private void openCatalog(){
        click("Explorar mapas");
        activeLabel("7 mapas · Rojo Fuego");
        click("Grupo 4 · 3 mapas");
    }
    private void activeLabel(String label){waitFor(()->active(n->isLabel(label,text(n))),label);}
    private void assertNoEditing(){
        check(!active(n->isLabel(BLOCK,text(n))||isLabel(UNDO,text(n))||isLabel(EXPORT,text(n))),
            "read-only window exposed a draft control");
    }
    private boolean active(Predicate<AccessibilityNodeInfo> match){
        AccessibilityNodeInfo node=automation.getRootInActiveWindow();
        return node!=null&&APP.contentEquals(pkg(node))&&find(node,match,false);
    }
    private void tapCell(int x,int y){
        Rect bounds=new Rect();
        check(active(n->{if(!isCanvas(n))return false;n.getBoundsInScreen(bounds);return true;})
            &&bounds.width()>100&&bounds.height()>70,"canvas bounds");
        int px=bounds.left+Math.round((x+.5f)*16*bounds.width()/240f);
        int py=bounds.top+Math.round((y+.5f)*16*bounds.height()/160f);
        check(bounds.contains(px,py),"authored cell off screen");
        long now=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,px,py,0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{
                check(automation.injectInputEvent(event,true),"touch injection "+action);
            }finally{event.recycle();}
        }
        waitFor(()->active(n->text(n).startsWith("Celda "+x+", "+y+" ·")),"touch selected expected cell");
    }
    private boolean isCanvas(AccessibilityNodeInfo n){
        return isCanvasType(n,true)||isCanvasType(n,false);
    }
    private boolean isCanvasType(AccessibilityNodeInfo n,boolean raster){
        CharSequence c=n.getContentDescription();
        return c!=null&&c.toString().startsWith(raster?"Vista previa del fondo:":"Mapa de estructura:");
    }
    private boolean canvasPixels(boolean raster,int first,int second){
        Rect bounds=new Rect();
        if(!active(n->{if(!isCanvasType(n,raster))return false;n.getBoundsInScreen(bounds);return true;})
            ||bounds.width()<=100||bounds.height()<=70)return false;
        Bitmap screen=automation.takeScreenshot();
        if(screen==null)return false;
        try{
            // Measure actual composited output and sample away from grid and overlay lines.
            // Bitmap only ever holds this authored fixture and never leaves process memory.
            int x0=bounds.left+Math.round(8*bounds.width()/240f);
            int x1=bounds.left+Math.round(24*bounds.width()/240f);
            int y=bounds.top+Math.round(8*bounds.height()/160f);
            if(x0<0||x1>=screen.getWidth()||y<0||y>=screen.getHeight())return false;
            return screen.getPixel(x0,y)==first&&screen.getPixel(x1,y)==second;
        }finally{screen.recycle();}
    }
    private void click(String label){waitFor(()->app(enabledLabel(label),true),label);}
    private Predicate<AccessibilityNodeInfo> enabledLabel(String label){return n->n.isEnabled()&&isLabel(label,text(n));}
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
    private boolean app(Predicate<AccessibilityNodeInfo> match,boolean click){
        return visit(n->APP.contentEquals(pkg(n)),match,click);
    }
    private static boolean fromPicker(AccessibilityNodeInfo n) {
        return "com.android.documentsui".contentEquals(pkg(n))
            || "com.google.android.documentsui".contentEquals(pkg(n));
    }
    private boolean activePicker(){
        AccessibilityNodeInfo n=automation.getRootInActiveWindow();
        return n!=null&&fromPicker(n)&&n.isVisibleToUser();
    }
    private boolean picker(Predicate<AccessibilityNodeInfo> match,boolean click){
        return visit(MapRasterRunner::fromPicker,match,click);
    }

    private void dismissActiveLauncherAnr(){
        // The disposable guest's unrelated Home process can steal focus during cold TCG boot.
        // Never close Studio/Picker crashes or ANRs, or any generic error dialog.
        for(AccessibilityWindowInfo w:automation.getWindows()){
            if(!w.isActive()||!w.isFocused()||w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM
                ||!LAUNCHER_ANR.contentEquals(w.getTitle()==null?"":w.getTitle()))continue;
            AccessibilityNodeInfo n=w.getRoot();
            if(n==null||!"android".contentEquals(pkg(n)))return;
            if(launcherAnrDismissed)return;
            for(AccessibilityNodeInfo close:n.findAccessibilityNodeInfosByViewId("android:id/aerr_close")){
                if(close!=null&&"android".contentEquals(pkg(close))&&close.isVisibleToUser()
                    &&close.isEnabled()&&close.isClickable()
                    &&close.performAction(AccessibilityNodeInfo.ACTION_CLICK)){
                    launcherAnrDismissed=true;
                    return;
                }
            }
        }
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
        Uri downloads=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri=null;
        String observation="storage not sampled";
        long deadline=SystemClock.elapsedRealtime()+volumeWaitMillis;
        do {
            String state=Environment.getExternalStorageState();
            Set<String> mounted=MediaStore.getExternalVolumeNames(getTargetContext());
            observation="state="+state+" volumes="+mounted;
            if (Environment.MEDIA_MOUNTED.equals(state)&&mounted.contains(MediaStore.VOLUME_EXTERNAL_PRIMARY)){
                try {
                    // MediaProvider may still be attaching the mounted volume after vold publishes it.
                    uri=getTargetContext().getContentResolver().insert(downloads,meta);
                } catch(IllegalArgumentException e) {
                    if (!"Volume external_primary not found".equals(e.getMessage()))throw e;
                    observation+="; MediaProvider volume not attached";
                }
                if(uri!=null)break;
            }
            SystemClock.sleep(1000);
        } while(SystemClock.elapsedRealtime()<deadline);
        if(uri==null)throw new IOException("Primary Downloads not writable: "+observation);
        try {
            try(OutputStream out=getTargetContext().getContentResolver().openOutputStream(uri,"wt")){
                check(out!=null,"fixture output");out.write(source);
            }
            ContentValues ready=new ContentValues();
            ready.put(MediaStore.MediaColumns.IS_PENDING,0);
            check(getTargetContext().getContentResolver().update(uri,ready,null,null)==1,"fixture not visible");
            return uri;
        } catch(Exception | AssertionError failure) {
            try {
                getTargetContext().getContentResolver().delete(uri,null,null);
            } catch(RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
    private static CharSequence pkg(AccessibilityNodeInfo n){return n.getPackageName()==null?"":n.getPackageName();}
    private static String text(AccessibilityNodeInfo n){return n.getText()==null?"":n.getText().toString().trim();}
    private static String resource(AccessibilityNodeInfo n){String id=n.getViewIdResourceName();return id==null?"":id;}
    private String windowSummary(){
        if(automation==null)return "automation unavailable";
        try{
            StringBuilder list=new StringBuilder();
            for(AccessibilityWindowInfo w:automation.getWindows()){
                AccessibilityNodeInfo root=w.getRoot();
                list.append("type=").append(w.getType()).append(" active=").append(w.isActive())
                    .append(" focused=").append(w.isFocused()).append(" title=").append(w.getTitle()).append(" pkg=")
                    .append(root==null?"(no root)":pkg(root)).append(';');
            }
            AccessibilityNodeInfo active=automation.getRootInActiveWindow();
            return list.append("active root=").append(active==null?"(none)":pkg(active)).toString();
        }catch(RuntimeException e){return "window diagnostics unavailable: "+e.getClass().getSimpleName();}
    }
    private void waitFor(BooleanSupplier goal,String label){waitFor(goal,label,35_000);}
    private void waitFor(BooleanSupplier goal,String label,long delayMillis){
        long end=SystemClock.uptimeMillis()+delayMillis;
        do{waitForIdleSync();if(goal.getAsBoolean())return;SystemClock.sleep(100);}while(SystemClock.uptimeMillis()<end);
        throw new AssertionError("Timed out: "+label);
    }
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
}
