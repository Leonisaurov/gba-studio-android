package studio.gba.qa;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;
import app.gbafangame.editor.BpsPatch;
import studio.gba.app.MainActivity;
import studio.gba.core.GameProject;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectCodec;
import studio.gba.core.RomBaseIdentity;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class StudioBasePinRunner extends Instrumentation {
    private static final String APP = "studio.gba.app";
    private final ProjectCodec codec = new ProjectCodec();
    private UiAutomation automation;
    private MainActivity activity;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            automation = getUiAutomation();
            AccessibilityServiceInfo info = automation.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS |
                          AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            automation.setServiceInfo(info);
            exercise();
            result.putString("studio_base_pin", "STUDIO_BASE_PIN_DOCUMENTSUI_OK");
            code = Activity.RESULT_OK;
        } catch (Throwable error) {
            android.util.Log.e("StudioBasePinLab", "Scenario failed", error);
            result.putString("studio_base_pin_error", android.util.Log.getStackTraceString(error));
        } finally {
            if (activity != null) {
                MainActivity closing = activity;
                runOnMainSync(closing::finish);
            }
        }
        finish(code, result);
    }

    private void exercise() throws Exception {
        String tag = "StudioPin" + Long.toString(SystemClock.uptimeMillis());
        GameProject base = GameProject.blank(tag);
        base.getStartScene().setBackgroundColor("#17122A");
        GbaRomExporter.setBundledEngineSource(() ->
            getTargetContext().getAssets().open("studio-engine/gba-engine.bin"));
        byte[] original = new GbaRomExporter().exportProject(base);
        byte[] wrong = original.clone();
        wrong[wrong.length-1] ^= 1; // Same GBA header and length.
        base.getStartScene().setBackgroundColor("#C048A3");
        byte[] expected = new GbaRomExporter().exportProject(base);
        check(!Arrays.equals(original, expected), "empty test delta");
        String correctName = tag + "-correct.gba", wrongName = tag + "-wrong.gba";
        String publishedName = tag + ".bps";
        Uri correct = null, mismatch = null;
        File source = File.createTempFile("base-pin-source-", ".gba", getTargetContext().getCacheDir());
        File patch = File.createTempFile("base-pin-patch-", ".bps", getTargetContext().getCacheDir());
        File replay = File.createTempFile("base-pin-replay-", ".gba", getTargetContext().getCacheDir());
        try {
            correct = publishForPicker(correctName, original);
            mismatch = publishForPicker(wrongName, wrong);
            Files.write(source.toPath(), original);
            getTargetContext().getSharedPreferences("MainActivity", 0).edit()
                .putString("project", codec.encode(base)).putBoolean("hasUserProject", true).commit();
            openSavedProject();
            check(storedProject().getPatchBaseIdentity()==null, "fixture starts pinned");

            selectBase(correctName);
            confirm();
            enterDownloadsForSave();
            waitFor(() -> clickPicker(this::isSave), "DocumentsUI Save");
            waitFor(() -> !inFlight() && storedProject().getPatchBaseIdentity()!=null, "first save and pin");
            RomBaseIdentity pin = storedProject().getPatchBaseIdentity();
            check(pin.size==original.length && pin.sha256.equals(sha(original)), "wrong persisted identity");
            try (InputStream in = shell("cat /sdcard/Download/" + publishedName)) {
                Files.copy(in,patch.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            BpsPatch.apply(source, patch, replay);
            check(Arrays.equals(expected,Files.readAllBytes(replay.toPath())), "SAF patch is not the compiled project");

            MainActivity closing = activity;
            runOnMainSync(closing::finish);
            waitFor(closing::isDestroyed,"close activity");
            activity=null;
            openSavedProject();
            check(activity!=closing,"Studio reused the destroyed Activity");
            AtomicBoolean visiblePin=new AtomicBoolean();
            runOnMainSync(() -> visiblePin.set(findView(activity.getWindow().getDecorView(),
                "ROM base guardada · SHA-256 " + pin.sha256.substring(0,12))!=null));
            check(visiblePin.get(),"reopened ROM screen did not show the persisted pin");
            pin.requireMatch(storedProject().getPatchBaseIdentity());
            selectBase(wrongName);
            // On an accepted base, ProjectBpsFlow holds compilingRom true
            // until a confirmation dialog callback, so false is stronger
            // than simply not seeing the dialog. SAVE must never open.
            waitFor(() -> !inFlight(), "wrong base rejected without confirmation");
            check(!pickerVisible()&&!appLabel("Compilar parche"),"wrong ROM reached confirm or save");
            pin.requireMatch(storedProject().getPatchBaseIdentity());

            selectBase(correctName);
            confirm();
            cancelCreatePickerWithBack();
            pin.requireMatch(storedProject().getPatchBaseIdentity());
            try (InputStream in = shell("cat /sdcard/Download/" + publishedName)) {
                check(Arrays.equals(Files.readAllBytes(patch.toPath()),in.readAllBytes()), "cancel changed saved patch");
            }
            check(Arrays.equals(original,readMedia(correct))&&Arrays.equals(wrong,readMedia(mismatch)),
                "a ROM input changed");
        } finally {
            if (mismatch!=null) getTargetContext().getContentResolver().delete(mismatch,null,null);
            if (correct!=null) getTargetContext().getContentResolver().delete(correct,null,null);
            try (InputStream cleanup=shell("rm -f /sdcard/Download/" + publishedName)) { cleanup.readAllBytes(); }
            source.delete();patch.delete();replay.delete();
        }
    }

    private void openSavedProject() {
        activity=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        clickView("Continuar último proyecto");
        clickView("ROM");
    }

    private void selectBase(String filename) {
        clickView("Exportar BPS con una ROM base");
        waitFor(this::pickerVisible, "DocumentsUI Open");
        Predicate<AccessibilityNodeInfo> file=node -> text(node).equals(filename);
        if (!clickPicker(file)) {
            openDownloads();
            waitFor(() -> clickPicker(file), "select the authored test file");
        }
    }

    private void confirm() {
        waitFor(() -> visitWindows(root -> isPackage(root,APP),
            node -> labelMatches("Compilar parche",text(node)),true),"confirm exact base");
    }

    private void openDownloads() {
        if (clickPicker(this::isDownloadsRoot)) return;
        waitFor(() -> clickPicker(this::isRootsButton),"DocumentsUI navigation drawer");
        waitFor(() -> clickPicker(this::isDownloadsRoot),"Downloads root");
    }

    private void enterDownloadsForSave() {
        waitFor(() -> pickerHas(this::isSave),"DocumentsUI Create");
        if (!pickerHas(node -> text(node).equalsIgnoreCase("downloads")
                && resource(node).endsWith(":id/breadcrumb_name"))) openDownloads();
    }

    private void cancelCreatePickerWithBack() throws Exception {
        waitFor(this::activeCreatePicker, "matching base reopened the active output picker");
        check(inFlight(), "Studio was not waiting on the real output picker");
        sendPickerBack();
        // The software keyboard may consume the first BACK. Wait for the
        // transition, then send at most one more key, only to DocumentsUI.
        long until=SystemClock.uptimeMillis()+1_200;
        while(pickerVisible()&&SystemClock.uptimeMillis()<until) SystemClock.sleep(80);
        if(pickerVisible()) sendPickerBack();
        waitFor(() -> !inFlight()&&!pickerVisible()&&isActiveStudio(), "cancel output");
    }

    private void sendPickerBack() throws Exception {
        waitFor(this::activeCreatePicker, "DocumentsUI Create owns the BACK target");
        try (InputStream input=shell("input keyevent KEYCODE_BACK && printf STUDIO_BACK_SENT")) {
            check("STUDIO_BACK_SENT".equals(new String(input.readAllBytes(),StandardCharsets.US_ASCII)),
                "could not send BACK to Android");
        }
    }

    private boolean activeCreatePicker() {
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        if(root!=null&&isPicker(root)&&findNode(root,this::isSave,false))return true;
        for(AccessibilityWindowInfo window:automation.getWindows()){
            if(window.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION||!(window.isActive()||window.isFocused()))continue;
            root=window.getRoot();
            if(root!=null&&isPicker(root)&&findNode(root,this::isSave,false))return true;
        }
        return false;
    }

    private boolean isActiveStudio() {
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        return root!=null&&isPackage(root,APP);
    }

    private boolean isRootsButton(AccessibilityNodeInfo node) {
        CharSequence d=node.getContentDescription();
        return d!=null&&("show roots".equalsIgnoreCase(d.toString()) ||
            "open navigation drawer".equalsIgnoreCase(d.toString()));
    }
    private boolean isDownloadsRoot(AccessibilityNodeInfo node) {
        return text(node).equalsIgnoreCase("downloads") &&
            !resource(node).endsWith(":id/breadcrumb_name");
    }
    private boolean isSave(AccessibilityNodeInfo node) {
        return text(node).equalsIgnoreCase("save") && (resource(node).endsWith(":id/action_menu_save") ||
            resource(node).equals("android:id/button1") || "android.widget.Button".contentEquals(node.getClassName()));
    }
    private boolean appLabel(String label) {
        return visitWindows(root -> isPackage(root,APP),node -> labelMatches(label,text(node)),false);
    }
    private boolean pickerVisible(){return pickerHas(node -> true);}
    private boolean clickPicker(Predicate<AccessibilityNodeInfo> predicate) {
        return visitWindows(this::isPicker,predicate,true);
    }
    private boolean pickerHas(Predicate<AccessibilityNodeInfo> predicate) {
        return visitWindows(this::isPicker,predicate,false);
    }
    private boolean isPicker(AccessibilityNodeInfo root) {
        return isPackage(root,"com.android.documentsui")||isPackage(root,"com.google.android.documentsui");
    }
    private boolean visitWindows(Predicate<AccessibilityNodeInfo> roots,Predicate<AccessibilityNodeInfo> content,boolean click) {
        for(AccessibilityWindowInfo window:automation.getWindows()){
            AccessibilityNodeInfo root=window.getRoot();
            if(root!=null&&roots.test(root)&&findNode(root,content,click))return true;
        }
        AccessibilityNodeInfo root=automation.getRootInActiveWindow();
        return root!=null&&roots.test(root)&&findNode(root,content,click);
    }

    private boolean findNode(AccessibilityNodeInfo node,Predicate<AccessibilityNodeInfo> match,boolean click) {
        if(node.isVisibleToUser()&&match.test(node)){
            if(!click)return true;
            for(AccessibilityNodeInfo attach=node;attach!=null;attach=attach.getParent())
                if(attach.isEnabled()&&attach.isClickable()&&attach.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    return true;
        }
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child!=null&&findNode(child,match,click))return true;
        }
        return false;
    }

    private void clickView(String label) {
        AtomicBoolean clicked = new AtomicBoolean();
        runOnMainSync(() -> {
            View v=findView(activity.getWindow().getDecorView(),label);
            if(v!=null && v.isEnabled()) clicked.set(v.performClick());
        });
        check(clicked.get(),"missing Studio control: "+label);
        waitForIdleSync();
    }

    private View findView(View view,String label) {
        if (view instanceof TextView && labelMatches(label,((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++){
                View match=findView(group.getChildAt(i),label);
                if(match!=null)return match;
            }
        }
        return null;
    }

    // Studio's pixel controls use Locale.ROOT uppercase; the platform
    // confirmation can report its original label. Keep whole-label matching.
    private static boolean labelMatches(String label,CharSequence text) {
        return text!=null && label.toUpperCase(Locale.ROOT)
            .equals(text.toString().toUpperCase(Locale.ROOT));
    }

    private boolean inFlight() {
        AtomicBoolean busy=new AtomicBoolean();
        runOnMainSync(()->{
            try{
                Field f=MainActivity.class.getDeclaredField("compilingRom");
                f.setAccessible(true);busy.set(f.getBoolean(activity));
            } catch(ReflectiveOperationException e){throw new AssertionError(e);}
        });
        return busy.get();
    }
    private GameProject storedProject() {
        return codec.decode(getTargetContext().getSharedPreferences("MainActivity",0).getString("project",null));
    }
    private Uri publishForPicker(String name,byte[] bytes)throws Exception{
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        meta.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
        meta.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/");
        meta.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=getTargetContext().getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
        check(uri!=null,"MediaStore fixture insertion");
        try(OutputStream out=getTargetContext().getContentResolver().openOutputStream(uri,"wt")){
            check(out!=null,"write authored fixture");out.write(bytes);
        }
        ContentValues ready=new ContentValues();ready.put(MediaStore.MediaColumns.IS_PENDING,0);
        check(getTargetContext().getContentResolver().update(uri,ready,null,null)==1,"publish authored fixture in Downloads");
        return uri;
    }
    private byte[] readMedia(Uri uri)throws Exception{
        try(InputStream in=getTargetContext().getContentResolver().openInputStream(uri)){
            check(in!=null,"read authored media");return in.readAllBytes();
        }
    }

    private InputStream shell(String cmd) {
        ParcelFileDescriptor fd=automation.executeShellCommand(cmd);
        return new ParcelFileDescriptor.AutoCloseInputStream(fd);
    }
    private static String sha(byte[] bytes)throws Exception{
        StringBuilder result=new StringBuilder();
        for(byte value:MessageDigest.getInstance("SHA-256").digest(bytes))
            result.append(String.format(Locale.ROOT,"%02x",value&255));
        return result.toString();
    }
    private static boolean isPackage(AccessibilityNodeInfo node,String pkg) {
        return pkg.contentEquals(node.getPackageName()==null?"":node.getPackageName());
    }
    private static String text(AccessibilityNodeInfo node) {
        return node.getText()==null?"":node.getText().toString().trim();
    }
    private static String resource(AccessibilityNodeInfo node) {
        String id=node.getViewIdResourceName();return id==null?"":id;
    }
    private void waitFor(BooleanSupplier condition,String message) {
        long until=SystemClock.uptimeMillis()+18_000;
        do {
            waitForIdleSync();
            if(condition.getAsBoolean())return;
            SystemClock.sleep(100);
        }while(SystemClock.uptimeMillis()<until);
        throw new AssertionError("Timed out: "+message);
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
