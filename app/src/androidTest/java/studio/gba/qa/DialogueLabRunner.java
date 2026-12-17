package studio.gba.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Disposable-guest proof through the real Studio dashboard and real SAF cancel. */
public final class DialogueLabRunner extends Instrumentation {
    private static final String MARKER="STUDIO_DIALOGUE_DASHBOARD_BATCH_UNDO_REAL_PICKER_CANCEL_OK";
    private static final String SAVE="Guardar BPS de muestra";
    private static final String PANEL="Borrador de diálogos · Muestra";
    private static final String READY="Cambios confirmados: listos para un BPS de muestra.";
    private static final String NOT_READY="Sin borrador listo para exportar.";
    private final DisposableSystemUiWait systemUiWait=new DisposableSystemUiWait();
    private boolean clickedExactSystemUiWait;
    private UiAutomation ui;
    private boolean portals, diagonal;
    private String target;
    private String step="start";

    @Override public void onCreate(Bundle arguments){
        super.onCreate(arguments);
        portals=arguments!=null&&"portal".equals(arguments.getString("studio_case"));
        diagonal=arguments!=null&&"diagonal".equals(arguments.getString("studio_case"));
        start();
    }

    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            test();
            result.putString("studio_dialogue",diagonal?"STUDIO_TERRAIN_DIAGONAL_TOUCH_REAL_SAF_OK":portals?"STUDIO_PORTAL_UI_ATOMIC_UNDO_REAL_SAF_OK":MARKER);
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
        step="launch Studio dashboard";
        context.startActivity(launch);
        var entry=awaitDashboard(launch,portals||diagonal?"Abrir ROM (.gba)":"Laboratorio · Diálogos de muestra");
        step=portals||diagonal?"tap Studio dashboard ROM button":"tap Studio dashboard dialogue sample";
        click(entry,step);
        if(portals){testPortals();return;}
        if(diagonal){testDiagonal();return;}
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

    private void testPortals(){
        step="await real DocumentsUI after ROM button";
        awaitPicker();
        pickerRoot("import");
        step="import: select exact fixture document";
        pickerTap(node->PortalFixtureProvider.IMPORT_NAME.contentEquals(value(node.getText())));

        step="portal: await app recognition of fixture ROM";
        awaitContains("Terreno editable · motor visual de Studio");
        step="portal: open Studio terrain editor";
        tapPortalButton("Editar terreno de Studio");
        step="portal: open fixed destination list";
        tap("Editar destinos de portales…");
        step="portal: require initial empty draft";
        await("Portales · 0 cambios",true);
        proposePortal("first");
        step="portal: check the combined draft and preview position";
        await("Portales · 1 cambios",true);
        awaitContains("Nueva posición: (160, 96) px");
        step="portal: undo both fields";
        tapPortalButton("Deshacer");
        await("Portales · 0 cambios",true);
        awaitContains("(16, 16) → Escena 2");
        require(!awaitPortalButton("Revisar BPS").isEnabled(),"undo must leave no patch");

        proposePortal("second");
        step="portal: review prospective patch";
        tapPortalButton("Revisar BPS");
        await("La ROM base no se modifica.",true,false);
        step="portal: export through real DocumentsUI";
        tapPortalButton("Exportar BPS");
        awaitPicker();
        pickerRoot("export");
        step="export: confirm the stock Save control";
        pickerTap(node->PickerNavigation.save(value(node.getPackageName()).toString(),
            node.getViewIdResourceName(),value(node.getText()).toString()));
        await("Parche guardado. No se cambió tu ROM.",true);
    }

    private void testDiagonal(){
        step="diagonal: open synthetic ROM through DocumentsUI";
        awaitPicker();
        pickerRoot("diagonal import");
        pickerTap(node->PortalFixtureProvider.IMPORT_NAME.contentEquals(value(node.getText())));
        diagonalStage("open terrain scene list");
        awaitContains("Terreno editable · motor visual de Studio");
        tapPortalButton("Editar terreno de Studio");
        await("Terreno · 0 cambios",true);
        diagonalStage("touch exact authored scene row in the Studio ListView");
        touchDiagonalScene();
        diagonalStage("verify the authored scene panel opened");
        await("Toca la primera esquina.",false);

        diagonalStage("touch production terrain canvas at first cell (4,5)");
        touchTerrainCell(4,5);
        diagonalStage("verify first corner (4,5) and tile 2");
        await("Primera esquina: 4, 5 · Tile 2. Toca la segunda.",true);
        diagonalStage("touch production terrain canvas at second cell (6,7)");
        touchTerrainCell(6,7);
        diagonalStage("verify the second corner through the default replacement safety rule");
        await("El reemplazo cambiaría la colisión, fricción o rebote.",true);
        step="diagonal: choose top-left to bottom-right reflection";
        click(awaitNode(n->n.isVisibleToUser()
            &&"Operación sobre la zona".contentEquals(value(n.getContentDescription())),true),"terrain operation");
        var option=await("Reflejar diagonal ↘",true);
        Rect item=new Rect();
        option.getBoundsInScreen(item);
        require(!item.isEmpty(),"visible diagonal row has bounds");
        touch(item.exactCenterX(),item.exactCenterY());
        await("Vista previa: 2 casillas · 0 cambios ya añadidos.",true);
        step="diagonal: confirm two changed cells and review production BPS";
        tapPortalButton("Añadir al borrador");
        await("2 cambios en el borrador. Elige otra zona o vuelve a Mapas.",true);
        tapPortalButton("Mapas");
        await("Terreno · 2 cambios",true);
        tapPortalButton("Exportar BPS");
        await("2 casillas de terreno\nLa ROM base no se modifica.",true);
        step="diagonal: export the reviewed patch through real DocumentsUI";
        tapPortalButton("Exportar BPS");
        awaitPicker();
        pickerRoot("diagonal export");
        pickerTap(node->PickerNavigation.save(value(node.getPackageName()).toString(),
            node.getViewIdResourceName(),value(node.getText()).toString()));
        await("Parche guardado. No se cambió tu ROM.",true);
    }

    private static final String DIAGONAL_SCENE="Escena 1 · 30 × 20";

    private void diagonalStage(String name){
        step="diagonal: "+name;
        Bundle progress=new Bundle();
        progress.putString("studio_diagonal_step",step);
        sendStatus(1,progress);
    }

    private void touchDiagonalScene(){
        // AlertDialog.setItems dispatches the ListView item listener, not the
        // generic accessibility ACTION_CLICK of whichever ancestor is clickable.
        var label=awaitNode(n->n.isVisibleToUser()&&n.isEnabled()
            &&target.contentEquals(value(n.getPackageName()))
            &&DIAGONAL_SCENE.contentEquals(value(n.getText())),false);
        require(label.refresh()&&label.isVisibleToUser()&&label.isEnabled(),"exact scene row refreshed");
        Rect textBounds=new Rect();
        label.getBoundsInScreen(textBounds);
        for(var child=label;child!=null;child=child.getParent()){
            require(target.contentEquals(value(child.getPackageName())),"scene row belongs to Studio");
            if(!"android.widget.ListView".contentEquals(value(child.getClassName())))continue;
            Rect listBounds=new Rect();
            child.getBoundsInScreen(listBounds);
            require(child.isVisibleToUser()&&child.isEnabled()&&!textBounds.isEmpty()
                &&listBounds.contains(textBounds),"exact scene row fully inside focused list");
            touch(textBounds.exactCenterX(),textBounds.exactCenterY());
            return;
        }
        throw new AssertionError("exact authored scene row is not inside the Studio ListView; "+foreground());
    }

    private void touchTerrainCell(int col,int row){
        // This fixture is exactly 240×160 GBA pixels. Accessibility can clip
        // the canvas if finding the first-corner status scrolled the panel.
        // Restore only the production terrain ScrollView; never touch an
        // estimated center until the entire exact 3:2 canvas is exposed.
        long deadline=SystemClock.uptimeMillis()+18_000;
        int tries=0;
        Rect map=new Rect();
        Rect lastSeen=new Rect();
        while(SystemClock.uptimeMillis()<deadline){
            var root=ui.getRootInActiveWindow();
            if(root!=null&&target.contentEquals(value(root.getPackageName()))){
                var canvas=first(root,n->n.isVisibleToUser()&&target.contentEquals(value(n.getPackageName()))
                    &&("Mapa de estructura: "+DIAGONAL_SCENE).contentEquals(value(n.getContentDescription())));
                if(canvas!=null){
                    canvas.getBoundsInScreen(map);
                    lastSeen.set(map);
                    if(map.width()>=120&&Math.abs(map.height()-Math.round(map.width()*2f/3f))<=1){
                        touch(map.left+(col+.5f)*map.width()/30f,map.top+(row+.5f)*map.height()/20f);
                        return;
                    }
                }
                if(++tries%4==0){
                    var scroll=first(root,n->n.isVisibleToUser()&&n.isScrollable()
                        &&target.contentEquals(value(n.getPackageName()))
                        &&"android.widget.ScrollView".contentEquals(value(n.getClassName())));
                    if(scroll!=null)scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                }
            }else waitForSystemUi(root,deadline);
            SystemClock.sleep(180);
        }
        throw new AssertionError("exact unclipped 30×20 Studio canvas unavailable; last bounds="+lastSeen+"; "+foreground());
    }

    private void touch(float x,float y){
        long down=SystemClock.uptimeMillis();
        injectPickerTouch(down,MotionEvent.ACTION_DOWN,x,y);
        injectPickerTouch(down,MotionEvent.ACTION_UP,x,y);
    }

    private void proposePortal(String pass){
        step="portal "+pass+": open original portal row";
        click(awaitContains("(16, 16) → Escena 2"),"first portal");
        step="portal "+pass+": enter column";
        setText(awaitNode(n->"android.widget.EditText".contentEquals(n.getClassName())
                &&value(n.getHintText()).toString().startsWith("Columna"),true),"20");
        step="portal "+pass+": enter row";
        setText(awaitNode(n->"android.widget.EditText".contentEquals(n.getClassName())
                &&value(n.getHintText()).toString().startsWith("Fila"),true),"12");
        step="portal "+pass+": open destination spinner";
        click(awaitNode(n->"Escena de destino".contentEquals(value(n.getContentDescription())),true),"destination");
        step="portal "+pass+": select destination scene 3";
        click(awaitContains("Escena 3 ·"),"Escena 3");
        step="portal "+pass+": verify the proposal";
        tapPortalButton("Vista previa");
        awaitContains("Posición: 160, 96 px");
        step="portal "+pass+": confirm proposal";
        tapPortalButton("Añadir al borrador");
    }

    private AccessibilityNodeInfo awaitPortalButton(String label){
        // Theme.Material Button uses textAllCaps. Android 15 TextView exposes
        // its transformed display text to accessibility, not the setText value.
        var locale=getTargetContext().getResources().getConfiguration().getLocales().get(0);
        return awaitNode(node->node.isVisibleToUser()&&PortalButtonCaption.matches(
            value(node.getClassName()).toString(),value(node.getText()).toString(),label,locale),true);
    }

    private void tapPortalButton(String label){
        var button=awaitPortalButton(label);
        require(button.isEnabled()&&button.isClickable()
            &&button.performAction(AccessibilityNodeInfo.ACTION_CLICK),"portal button rejected: "+label);
    }

    private AccessibilityNodeInfo awaitContains(String text){return await(text,true,false);}
    private AccessibilityNodeInfo await(String text,boolean scroll,boolean exact){
        return awaitNode(n->n.isVisibleToUser()&&(exact?text.contentEquals(value(n.getText())):
            value(n.getText()).toString().contains(text)),scroll);
    }

    static String dashboardCaption(String label){
        // MainActivity.actionButton stores this uppercase text in the TextView.
        return label.toUpperCase(Locale.ROOT);
    }

    private AccessibilityNodeInfo awaitDashboard(Intent launch,String entry) throws Exception {
        String caption=dashboardCaption(entry);
        long deadline=SystemClock.uptimeMillis()+65_000;
        int polls=0;
        while(SystemClock.uptimeMillis()<deadline){
            var active=ui.getRootInActiveWindow();
            if(active!=null && target.contentEquals(value(active.getPackageName()))){
                var action=first(active,n->n.isVisibleToUser() && n.isEnabled()
                    && n.isClickable() && caption.contentEquals(value(n.getText())));
                if(action!=null)return action;
                if(++polls%4==0){
                    // A late activity redraw can expose a scroll offset from a
                    // previous poll. Search both directions, not just downward.
                    boolean forward=((polls-1)/16)%2==0;
                    var container=first(active,n->n.isVisibleToUser()&&n.isScrollable());
                    if(container!=null)container.performAction(forward?
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD:AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                }
            }else if(waitForSystemUi(active,deadline)){
                polls=0;
                SystemClock.sleep(2_000);
                getTargetContext().startActivity(launch); // initial dashboard only
            }
            SystemClock.sleep(300);
        }
        throw new AssertionError("dashboard control missing: "+caption+"; "+foreground()
            +"; "+dashboardNodes(ui.getRootInActiveWindow()));
    }

    private boolean waitForSystemUi(AccessibilityNodeInfo root,long deadline){
        if(root==null)return false;
        String pkg=value(root.getPackageName()).toString();
        if(!systemUiWait.canInspect(pkg,SystemClock.uptimeMillis(),deadline))return false;
        var wait=first(root,n->n.isVisibleToUser()&&n.isEnabled()&&n.isClickable()
            &&"android".contentEquals(value(n.getPackageName()))
            &&"android:id/aerr_wait".equals(n.getViewIdResourceName()));
        if(wait==null)return false;
        String focus;
        try{focus=focusedWindow();}catch(Exception unavailable){return false;}
        if(!systemUiWait.claim(pkg,wait.getViewIdResourceName(),focus,
                SystemClock.uptimeMillis(),deadline))return false;
        // A concurrent dismissal can make the exact node stale. Do not click
        // a parent or relaunch after any in-flight picker or modal.
        boolean clicked=wait.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        clickedExactSystemUiWait|=clicked;
        Bundle status=new Bundle();
        status.putInt("studio_systemui_wait",systemUiWait.attempts());
        status.putString("studio_systemui_wait_step",step);
        status.putBoolean("studio_systemui_wait_clicked",clicked);
        sendStatus(1,status);
        return clicked;
    }

    private String dashboardNodes(AccessibilityNodeInfo root){
        // Never collect editable fields, content descriptions, or another app's
        // text. Report a short list of visible controls on the fresh QA home.
        if(root==null||!target.contentEquals(value(root.getPackageName())))return "dashboard nodes unavailable";
        var captions=new ArrayList<String>();
        first(root,n->{
            if(captions.size()<12&&n.isVisibleToUser()&&n.isClickable()&&!n.isEditable()
                    &&target.contentEquals(value(n.getPackageName()))){
                var text=value(n.getText());
                if(text.length()>0)captions.add(text.subSequence(0,Math.min(72,text.length()))
                    .toString().replaceAll("[\\p{Cntrl}\\p{Cf}]", " "));
            }
            return captions.size()==12;
        });
        return "visible dashboard controls="+captions;
    }

    private String focusedWindow() throws Exception {
        // UiAutomation does not interpret shell pipelines. Bound dumpsys by time
        // and bytes, and accept only a complete, short focus line.
        try(var in=new ParcelFileDescriptor.AutoCloseInputStream(
                ui.executeShellCommand("dumpsys -t 4 window"))){
            return parseFocus(new String(in.readNBytes(256*1024),StandardCharsets.UTF_8));
        }
    }

    static String parseFocus(String dump){
        for(int from=0;from<dump.length();){
            int end=dump.indexOf('\n',from);
            if(end<0)break; // A bounded capture may stop partway through a line.
            if(end-from<=512){
                String line=dump.substring(from,end).trim();
                if(line.startsWith("mCurrentFocus="))return line;
            }
            from=end+1;
        }
        return "window focus unavailable";
    }

    private String foreground(){
        var active=ui.getRootInActiveWindow();
        String focus;
        try{focus=focusedWindow();}catch(Exception unavailable){focus="window focus unavailable";}
        return "root="+(active==null?"absent":value(active.getPackageName())+"/"+value(active.getClassName()))
            +"; "+focus;
    }

    private AccessibilityNodeInfo exactPickerListRow(AccessibilityNodeInfo label){
        if(!PortalFixtureProvider.TITLE.contentEquals(value(label.getText())))return null;
        String pkg=value(label.getPackageName()).toString();
        if(!PickerNavigation.documents(pkg))return null;
        var child=label;
        for(var parent=label.getParent();parent!=null;parent=parent.getParent()){
            if(!pkg.contentEquals(value(parent.getPackageName())))return null;
            if(PickerNavigation.rootsList(pkg,parent.getViewIdResourceName()))
                return child.isVisibleToUser()&&child.isEnabled()?child:null;
            child=parent;
        }
        return null;
    }

    private boolean pickerRootRow(AccessibilityNodeInfo n){return exactPickerListRow(n)!=null;}

    private void tapExactPickerRow(AccessibilityNodeInfo label){
        // ListView owns item clicks; its accessibility ACTION_CLICK is not the
        // item's action. Tap the center of the exact label within its row.
        require(label.refresh(), "refresh exact provider label");
        var row=exactPickerListRow(label);
        require(row!=null && label.isVisibleToUser() && label.isEnabled()
            && pickerFocus()==PickerReadiness.Focus.PICKER,"exact provider row in focused picker");
        Rect bounds=new Rect(), item=new Rect(), list=new Rect();
        label.getBoundsInScreen(bounds);
        row.getBoundsInScreen(item);
        var roots=row.getParent();
        require(roots!=null && PickerNavigation.rootsList(value(roots.getPackageName()).toString(),
            roots.getViewIdResourceName()),"provider row still has the exact roots list");
        roots.getBoundsInScreen(list);
        require(!bounds.isEmpty() && item.contains(bounds) && list.contains(bounds),
            "exact provider label bounds lie inside item and roots list");
        long down=SystemClock.uptimeMillis();
        injectPickerTouch(down,MotionEvent.ACTION_DOWN,bounds.exactCenterX(),bounds.exactCenterY());
        injectPickerTouch(down,MotionEvent.ACTION_UP,bounds.exactCenterX(),bounds.exactCenterY());
    }

    private void injectPickerTouch(long down,int action,float x,float y){
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
        try{
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            require(ui.injectInputEvent(event,true),"inject exact provider label touch "+action);
        }finally{event.recycle();}
    }

    private void pickerRoot(String phase){
        step=phase+": find provider row or open roots drawer";
        pickerTap(n->pickerRootRow(n)||pickerDrawer(n),true);
        // The first action can select an already visible roots row.
        if(pickerSelectedRoot)return;
        step=phase+": select exact provider in roots drawer";
        pickerTap(this::pickerRootRow);
    }

    private boolean pickerSelectedRoot;
    private boolean pickerDrawer(AccessibilityNodeInfo n){
        if(!n.isClickable())return false;
        String pkg=value(n.getPackageName()).toString();
        String label="Show roots";
        try{
            var res=getContext().getPackageManager().getResourcesForApplication(pkg);
            int id=res.getIdentifier("drawer_open","string",pkg);
            if(id!=0)label=res.getString(id);
        }catch(android.content.pm.PackageManager.NameNotFoundException
               |android.content.res.Resources.NotFoundException ignored){}
        return PickerNavigation.drawer(pkg,value(n.getContentDescription()).toString(),label);
    }

    private void pickerTap(Match matcher){pickerTap(matcher,false);}

    private void pickerTap(Match matcher,boolean openingRoots){
        long deadline=SystemClock.uptimeMillis()+15_000;
        while(SystemClock.uptimeMillis()<deadline){
            var root=ui.getRootInActiveWindow();
            if(root!=null){
                String pkg=value(root.getPackageName()).toString();
                if(pkg.equals("com.android.documentsui")||pkg.equals("com.google.android.documentsui")){
                    Match visible=n->n.isVisibleToUser()&&n.isEnabled()
                        &&pkg.contentEquals(value(n.getPackageName()))&&matcher.accepts(n);
                    var found=openingRoots?first(root,n->visible.accepts(n)&&pickerRootRow(n)):null;
                    if(found==null)found=first(root,visible);
                    if(found!=null){
                        if(openingRoots)pickerSelectedRoot=pickerRootRow(found);
                        if(pickerRootRow(found))tapExactPickerRow(found);
                        else click(found,"DocumentsUI "+step);
                        Bundle progress=new Bundle();
                        progress.putString("studio_picker_step",step);
                        if(openingRoots)progress.putString("studio_picker_action",pickerSelectedRoot?"visible provider":"drawer");
                        sendStatus(1,progress);
                        return;
                    }
                }else waitForSystemUi(root,deadline);
            }
            SystemClock.sleep(180);
        }
        var root=ui.getRootInActiveWindow();
        // Report presence only; never print document names or arbitrary UI text.
        String state=root!=null&&PickerNavigation.documents(value(root.getPackageName()).toString())
            ? "; drawer="+(first(root,n->n.isVisibleToUser()&&pickerDrawer(n))!=null)
                +"; provider="+(first(root,n->n.isVisibleToUser()&&pickerRootRow(n))!=null) : "";
        throw new AssertionError("DocumentsUI control missing for "+step+"; "+foreground()+state);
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
            }else waitForSystemUi(root,deadline);
            SystemClock.sleep(180);
        }
        throw new AssertionError("expected visible Studio node; "+foreground());
    }

    private void awaitPicker(){
        long deadline=SystemClock.uptimeMillis()+PickerReadiness.INITIAL_MS;
        String pkg=awaitPickerRoot(deadline);
        if(PickerReadiness.ready(pkg))return;
        // A collapsed transition or wrong foreground route does not earn a
        // second attempt. Only wait for the already-issued request.
        var first=pickerFocus();
        if(PickerReadiness.canWaitOnce(first,pkg,clickedExactSystemUiWait)){
            Bundle progress=new Bundle();
            progress.putString("studio_picker_readiness_extension",first.name());
            sendStatus(1,progress);
            pkg=awaitPickerRoot(deadline+PickerReadiness.FOCUS_SAMPLE_MS+PickerReadiness.LATE_MS);
            if(PickerReadiness.ready(pkg)){
                progress=new Bundle();
                progress.putString("studio_picker_readiness_recovered","active picker accessibility root");
                sendStatus(1,progress);
                return;
            }
        }
        throw new AssertionError("real DocumentsUI never exposed its active accessibility root"
            +"; initialFocus="+first+"; finalFocus="+pickerFocus()
            +"; finalRoot="+(pkg.isEmpty()?"absent":PickerReadiness.ready(pkg)?"picker":"other"));
    }

    private String awaitPickerRoot(long deadline){
        while(SystemClock.uptimeMillis()<deadline){
            var root=ui.getRootInActiveWindow();
            String pkg=root==null?"":value(root.getPackageName()).toString();
            if(PickerReadiness.ready(pkg))return pkg;
            waitForSystemUi(root,deadline);
            SystemClock.sleep(200);
        }
        var root=ui.getRootInActiveWindow();
        return root==null?"":value(root.getPackageName()).toString();
    }

    private PickerReadiness.Focus pickerFocus(){
        try{return PickerReadiness.classify(focusedWindow());}
        catch(Exception unavailable){return PickerReadiness.Focus.UNKNOWN;}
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
