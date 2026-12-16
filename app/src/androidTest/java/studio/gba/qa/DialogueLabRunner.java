package studio.gba.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Intent;
import android.os.UserManager;
import android.provider.MediaStore;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

/** Disposable-guest proof through the real Studio dashboard and real SAF cancel. */
public final class DialogueLabRunner extends Instrumentation {
    private static final String MARKER="STUDIO_DIALOGUE_DASHBOARD_BATCH_UNDO_REAL_PICKER_CANCEL_OK";
    private static final String PORTAL_FIXTURE="studio-portal-fixture.gba";
    private static final String SAVE="Guardar BPS de muestra";
    private static final String PANEL="Borrador de diálogos · Muestra";
    private static final String READY="Cambios confirmados: listos para un BPS de muestra.";
    private static final String NOT_READY="Sin borrador listo para exportar.";
    private UiAutomation ui;
    private boolean portals;
    private String target;
    private String step="start";

    @Override public void onCreate(Bundle arguments){
        super.onCreate(arguments);
        portals=arguments!=null&&"portal".equals(arguments.getString("studio_case"));
        start();
    }

    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            test();
            result.putString("studio_dialogue",portals?"STUDIO_PORTAL_UI_ATOMIC_UNDO_REAL_SAF_OK":MARKER);
            finish(Activity.RESULT_OK,result);
        }catch(Throwable error){
            result.putString("studio_dialogue_failure",step+": "+error.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private void test()throws Exception{
        ui=getUiAutomation();
        var accessibility=ui.getServiceInfo();
        accessibility.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        ui.setServiceInfo(accessibility);
        target=getTargetContext().getPackageName();
        require(target.equals("studio.gba.app.dialogueqa"),"private debug QA package required");
        var context=getTargetContext();
        Intent launch=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(target,"studio.gba.app.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if(portals) stagePortalFixture();
        step="launch Studio dashboard";
        context.startActivity(launch);
        awaitDashboard(launch,portals?"Abrir ROM (.gba)":"Laboratorio · Diálogos de muestra");
        if(portals){testPortals();return;}
        tap("Laboratorio · Diálogos de muestra");
        await(PANEL,true);

        step="confirm first dialogue";
        enter("XY");
        tap("Ver cambios");
        await("Antes: [AB]\nDespués: [XY]",true);
        tap("Confirmar cambio");
        await(READY,true);

        step="confirm second dialogue";
        tap("Diálogo 1 · Inicio");
        tap("Diálogo 1 · Final");
        await("Diálogo 2 · Inicio",true);
        enter("Tu");
        tap("Ver cambios");
        await("Antes: [AB]\nDespués: [Tu]",true);
        tap("Confirmar cambio");
        await(READY,true);

        step="undo only the last dialogue";
        tap("Deshacer último");
        await("Se deshizo el último cambio.",true);
        await(READY,true);
        // The undone region is editable, whereas the first confirmed range stays protected.
        enter("ZZ");
        tap("Ver cambios");
        await("Antes: [AB]\nDespués: [ZZ]",true);
        tap("Diálogo 2 · Inicio");
        tap("Ver cambios");
        await("Dialogue draft: overlap",true);
        await(READY,true);

        step="launch and cancel actual DocumentsUI";
        tap(SAVE);
        awaitPicker();
        long now=SystemClock.uptimeMillis();
        require(ui.injectInputEvent(new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK,0),true),"Back down");
        require(ui.injectInputEvent(new KeyEvent(now,now,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK,0),true),"Back up");
        await("Guardado cancelado.",true);
        await(NOT_READY,true);
        require(!await(SAVE,true).isEnabled(),"cancel must not revive consumed export");
        File[] residue=context.getCacheDir().listFiles((dir,name)->name.startsWith("dialogue-sample-")&&name.endsWith(".bps"));
        require(residue!=null&&residue.length==0,"temporary patch leaked after picker cancellation");

        step="cancel draft and exit";
        tap("Cancelar borrador");
        await("Borrador cancelado. No se modificó ningún archivo de juego.",true);
        await(NOT_READY,true);
    }

    private void stagePortalFixture() throws Exception {
        step="stage generated ROM through MediaStore";
        var context=getTargetContext();
        var user=context.getSystemService(UserManager.class);
        long deadline=SystemClock.uptimeMillis()+30_000;
        while(!user.isUserUnlocked() && SystemClock.uptimeMillis()<deadline) SystemClock.sleep(250);
        require(user.isUserUnlocked(),"guest is locked");
        var fixture=new File(context.getCacheDir(),"studio-portal-origin.gba").toPath();
        byte[] expected=Files.readAllBytes(fixture);
        require(expected.length>192 && expected.length<=32*1024*1024,"unexpected synthetic ROM length");

        var resolver=context.getContentResolver();
        var values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,PORTAL_FIXTURE);
        values.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        var uri=resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        require(uri!=null,"cannot insert synthetic ROM into Downloads");
        boolean staged=false;
        try {
            try(var out=resolver.openOutputStream(uri,"w")){
                require(out!=null,"cannot open synthetic ROM for writing");
                out.write(expected);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING,0);
            require(resolver.update(uri,values,null,null)==1,"cannot finish staging Downloads entry");
            try(var in=resolver.openInputStream(uri)){
                require(in!=null && Arrays.equals(expected,in.readNBytes(expected.length+1)),
                        "Downloads differs from the synthetic ROM");
            }
            Files.delete(fixture);
            var status=new Bundle();
            status.putString("studio_fixture","STUDIO_PORTAL_DEVICE_FIXTURE_STAGED_BYTES_OK");
            sendStatus(1,status);
            staged=true;
        }finally{
            if(!staged) resolver.delete(uri,null,null);
        }
    }

    private void testPortals(){
        step="tap Studio dashboard ROM button";
        tap("Abrir ROM (.gba)");
        step="await real DocumentsUI after ROM button";
        awaitPicker();
        step="select generated ROM in DocumentsUI";
        pickerTap(node->"Show roots".contentEquals(value(node.getContentDescription())));
        pickerTap(node->"Downloads".contentEquals(value(node.getText())));
        pickerTap(node->PORTAL_FIXTURE.contentEquals(value(node.getText())));

        step="review and undo both portal fields";
        tap("Editar terreno de Studio");
        tap("Editar destinos de portales…");
        await("Portales · 0 cambios",true);
        proposePortal();
        await("Portales · 1 cambios",true);
        awaitContains("Nueva posición: (160, 96) px");
        tap("Deshacer");
        await("Portales · 0 cambios",true);
        awaitContains("(16, 16) → Escena 2");
        require(!await("Revisar BPS",true).isEnabled(),"undo must leave no patch");

        step="review again and export BPS to Downloads";
        proposePortal();
        tap("Revisar BPS");
        await("La ROM base no se modifica.",true,false);
        tap("Exportar BPS");
        awaitPicker();
        pickerTap(node->"Show roots".contentEquals(value(node.getContentDescription())));
        pickerTap(node->"Downloads".contentEquals(value(node.getText())));
        pickerTap(node->"Save".contentEquals(value(node.getText())));
        await("Parche guardado. No se cambió tu ROM.",true);
    }

    private void proposePortal(){
        click(awaitContains("(16, 16) → Escena 2"),"first portal");
        setText(awaitNode(n->"android.widget.EditText".contentEquals(n.getClassName())
                &&value(n.getHintText()).toString().startsWith("Columna"),true),"20");
        setText(awaitNode(n->"android.widget.EditText".contentEquals(n.getClassName())
                &&value(n.getHintText()).toString().startsWith("Fila"),true),"12");
        click(awaitNode(n->"Escena de destino".contentEquals(value(n.getContentDescription())),true),"destination");
        click(awaitContains("Escena 3 ·"),"Escena 3");
        tap("Vista previa");
        awaitContains("Posición: 160, 96 px");
        tap("Añadir al borrador");
    }

    private AccessibilityNodeInfo awaitContains(String text){return await(text,true,false);}
    private AccessibilityNodeInfo await(String text,boolean scroll,boolean exact){
        return awaitNode(n->n.isVisibleToUser()&&(exact?text.contentEquals(value(n.getText())):
            value(n.getText()).toString().contains(text)),scroll);
    }

    private void awaitDashboard(Intent launch,String entry) throws Exception {
        long deadline=SystemClock.uptimeMillis()+65_000;
        int polls=0,waits=0;
        while(SystemClock.uptimeMillis()<deadline){
            var active=ui.getRootInActiveWindow();
            if(active!=null && target.contentEquals(value(active.getPackageName()))){
                var action=first(active,n->n.isVisibleToUser() && entry.contentEquals(value(n.getText())));
                if(action!=null)return;
                if(++polls%4==0){
                    var container=first(active,AccessibilityNodeInfo::isScrollable);
                    if(container!=null)container.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                }
            }else if(waits<2 && active!=null && "android".contentEquals(value(active.getPackageName()))){
                var wait=first(active,n->n.isVisibleToUser() && n.isEnabled()
                    && "android:id/aerr_wait".equals(n.getViewIdResourceName()));
                if(wait!=null && focusedWindow().contains("Application Not Responding: com.android.systemui}")){
                    click(wait,"Wait for disposable guest SystemUI");
                    waits++;
                    Bundle status=new Bundle();
                    status.putInt("studio_systemui_wait",waits);
                    sendStatus(1,status);
                    SystemClock.sleep(2_000);
                    getTargetContext().startActivity(launch);
                }
            }
            SystemClock.sleep(300);
        }
        throw new AssertionError("dashboard control missing: "+entry+"; "+foreground());
    }

    private String focusedWindow() throws Exception {
        try(var in=new ParcelFileDescriptor.AutoCloseInputStream(
                ui.executeShellCommand("dumpsys -t 4 window | grep -m 1 mCurrentFocus"))){
            return new String(in.readNBytes(512),StandardCharsets.UTF_8).trim();
        }
    }

    private String foreground(){
        var active=ui.getRootInActiveWindow();
        String focus;
        try{focus=focusedWindow();}catch(Exception unavailable){focus="window focus unavailable";}
        return "root="+(active==null?"absent":value(active.getPackageName())+"/"+value(active.getClassName()))
            +"; "+focus;
    }

    private void pickerTap(Match matcher){
        long deadline=SystemClock.uptimeMillis()+15_000;
        while(SystemClock.uptimeMillis()<deadline){
            var root=ui.getRootInActiveWindow();
            if(root!=null){
                String pkg=value(root.getPackageName()).toString();
                if(pkg.equals("com.android.documentsui")||pkg.equals("com.google.android.documentsui")){
                    var found=first(root,n->n.isVisibleToUser()&&matcher.accepts(n));
                    if(found!=null){click(found,"DocumentsUI "+step);return;}
                }
            }
            SystemClock.sleep(180);
        }
        throw new AssertionError("DocumentsUI control missing for "+step+"; "+foreground());
    }

    private void enter(String text){
        var input=awaitNode(node->"android.widget.EditText".contentEquals(node.getClassName())
                && node.isVisibleToUser(),true);
        setText(input,text);
    }

    private void setText(AccessibilityNodeInfo input,String text){
        Bundle args=new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);
        require(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args),"edit text via actual accessibility node");
    }

    private void tap(String label){
        click(await(label,true),label);
    }

    private void click(AccessibilityNodeInfo control,String label){
        for(var node=control;node!=null;node=node.getParent())
            if(node.isClickable()&&node.isEnabled()){
                require(node.performAction(AccessibilityNodeInfo.ACTION_CLICK),"click rejected: "+label);
                return;
            }
        throw new AssertionError("not clickable: "+label);
    }

    private AccessibilityNodeInfo await(String text,boolean scroll){
        return awaitNode(node->text.contentEquals(value(node.getText()))&&node.isVisibleToUser(),scroll);
    }

    private interface Match {boolean accepts(AccessibilityNodeInfo node);}
    private AccessibilityNodeInfo awaitNode(Match matcher,boolean scroll){
        long deadline=SystemClock.uptimeMillis()+18_000;
        int tries=0;
        while(SystemClock.uptimeMillis()<deadline){
            var root=ui.getRootInActiveWindow();
            if(root!=null&&target.contentEquals(value(root.getPackageName()))){
                var n=first(root,matcher);
                if(n!=null)return n;
                if(scroll&&++tries%4==0){
                    boolean down=(tries/16)%2==0;
                    var container=first(root,node->node.isScrollable());
                    if(container!=null)
                        container.performAction(down?AccessibilityNodeInfo.ACTION_SCROLL_FORWARD:
                            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                }
            }
            SystemClock.sleep(180);
        }
        throw new AssertionError("expected visible Studio node; "+foreground());
    }

    private void awaitPicker(){
        long deadline=SystemClock.uptimeMillis()+25_000;
        while(SystemClock.uptimeMillis()<deadline){
            var root=ui.getRootInActiveWindow();
            String pkg=root==null?"":value(root.getPackageName()).toString();
            if(pkg.equals("com.android.documentsui")||pkg.equals("com.google.android.documentsui"))return;
            SystemClock.sleep(200);
        }
        throw new AssertionError("real DocumentsUI never took focus; "+foreground());
    }

    private static CharSequence value(CharSequence text){return text==null?"":text;}

    private static AccessibilityNodeInfo first(AccessibilityNodeInfo root,Match matcher){
        List<AccessibilityNodeInfo> queue=new ArrayList<>();
        queue.add(root);
        for(int i=0;i<queue.size()&&i<1600;i++){
            var node=queue.get(i);
            if(matcher.accepts(node))return node;
            for(int j=0;j<node.getChildCount();j++){
                var child=node.getChild(j);
                if(child!=null)queue.add(child);
            }
        }
        return null;
    }

    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
