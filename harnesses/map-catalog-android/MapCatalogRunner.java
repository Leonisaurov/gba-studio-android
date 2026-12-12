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
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import app.gbafangame.editor.EditorActivity;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class MapCatalogRunner extends Instrumentation {
    private static final String APP="studio.gba.app.catalogqa";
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
            result.putString("studio_map_catalog","STUDIO_MAP_CATALOG_DOCUMENTSUI_OK");
            code=Activity.RESULT_OK;
        }catch(Throwable failure){
            result.putString("studio_map_catalog_error",stage+": "+android.util.Log.getStackTraceString(failure));
        }finally{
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
            check(source.length==0x2000&&source[0xac]=='S',"unexpected authored fixture");
            input=publishInput(name,source);
            editor=(EditorActivity)startActivitySync(new Intent(getTargetContext(),EditorActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitFor(()->picker(node->true,false),"DocumentsUI import");
            if(!picker(node->text(node).equals(name),true)){
                openDownloads();
                waitFor(()->picker(node->text(node).equals(name),true),"select fixture");
            }
            waitFor(()->app(enabledLabel(MAP),false),"actual import enabled map");
            stage="structural view";
            openCatalog();
            click("Mapa 4 · 0 (6 × 4)");
            activeLabel("Solo lectura · disposición 2 · 1 conexiones");
            activeLabel("1 objetos · 1 accesos · 1 eventos");
            waitFor(()->active(this::isCanvas),"active structural map canvas");
            assertNoEditing();
            tapCell(2,1);
            activeLabel("Celda 2, 1 · Metatile 18 · Altura 5 · Colisión 1");
            assertNoEditing();
            click("Cerrar");
            waitFor(()->!active(this::isCanvas),"structural viewer closes");

            stage="Bedroom route";
            openCatalog();
            click("Mapa 4 · 1 (12 × 9)");
            waitFor(()->active(this::isCanvas),"Bedroom canvas");
            waitFor(()->active(n->text(n).endsWith("Bloqueos en borrador: 0.")),"Bedroom draft status");
            check(active(n->isLabel(UNDO,text(n))&&!n.isEnabled())&&active(n->isLabel(EXPORT,text(n))&&!n.isEnabled()),
                "Bedroom should expose disabled edit tools until a draft exists");
            tapCell(8,7);
            waitFor(()->active(enabledLabel(BLOCK)),"Bedroom allows vetted cell");
            try(InputStream in=getTargetContext().getContentResolver().openInputStream(input)){
                check(in!=null&&Arrays.equals(source,in.readAllBytes()),"imported document changed");
            }
        }finally{
            if(input!=null)getTargetContext().getContentResolver().delete(input,null,null);
        }
    }

    private void openCatalog(){
        click("Explorar mapas");
        activeLabel("6 mapas · Rojo Fuego");
        click("Grupo 4 · 2 mapas");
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
        CharSequence c=n.getContentDescription();
        return c!=null&&c.toString().startsWith("Mapa de estructura:");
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
