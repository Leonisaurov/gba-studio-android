package app.gbafangame.editor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import studio.gba.app.PixelCanvasView;
import studio.gba.core.CollisionFixture;

public final class CollisionInteractionRunner extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }

    private static void check(boolean value,String fault) {
        if(!value)throw new AssertionError(fault);
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        CollisionFixtureActivity activity=null;
        try {
            activity=(CollisionFixtureActivity)startActivitySync(
                new Intent(getTargetContext(),CollisionFixtureActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            exercise(activity);
            result.putString("stream","\nSTUDIO_COLLISION_INTERACTION_AND_SAF_OK\n");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable failure) {
            result.putString("stream","\n"+android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED,result);
        } finally {
            if(activity!=null) {
                final CollisionFixtureActivity closing=activity;
                runOnMainSync(closing::finish);
            }
        }
    }

    private void exercise(CollisionFixtureActivity fixture) throws Exception {
        waitFor(()->fixture.mapDialog!=null,"fixture dialog");
        AlertDialog dialog=fixture.mapDialog;
        View root=dialog.getWindow().getDecorView();
        PixelCanvasView canvas=find(root,PixelCanvasView.class,null);
        Button block=find(root,Button.class,"Bloquear paso");
        Button undo=find(root,Button.class,"Deshacer");
        Button export=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        check(canvas!=null&&block!=null&&undo!=null,"real controls missing");
        waitFor(()->canvas.getWidth()>0&&canvas.getHeight()>0,"canvas initial layout");
        check(!block.isEnabled()&&!undo.isEnabled()&&!export.isEnabled(),"initial state");
        int initial=sample(canvas);
        tapCell(canvas,7,7);
        check(!block.isEnabled(),"other cell editable");
        tapCell(canvas,8,7);
        check(block.isEnabled()&&!export.isEnabled(),"touch must select without staging");
        click(block);
        check(!block.isEnabled()&&undo.isEnabled()&&export.isEnabled(),"draft buttons");
        check(sample(canvas)!=initial,"pending collision has no visible overlay");
        click(undo);
        check(block.isEnabled()&&!undo.isEnabled()&&!export.isEnabled(),"undo buttons");
        check(sample(canvas)==initial,"undo did not clear overlay");
        click(block);
        click(export);
        waitFor(()->clickPickerSave(getUiAutomation().getRootInActiveWindow()),"DocumentsUI Save");
        waitFor(()->fixture.exports==1&&find(fixture.getWindow().getDecorView(),
            android.widget.TextView.class,"Parche guardado. No se cambió tu ROM.")!=null,"SAF write");
        File patch=File.createTempFile("saf-readback-", ".bps",fixture.getCacheDir());
        File replay=File.createTempFile("saf-replay-", ".gba",fixture.getCacheDir());
        try {
            try(InputStream in=fixture.getContentResolver().openInputStream(fixture.savedLocation)) {
                check(in!=null,"no exported provider stream");
                Files.copy(in,patch.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            BpsPatch.apply(fixture.base,patch,replay);
            byte[] expected=CollisionFixture.base();
            check(Arrays.equals(expected,Files.readAllBytes(fixture.base.toPath())),"changed base");
            expected[CollisionFixture.TARGET+1]=0x36;
            check(Arrays.equals(expected,Files.readAllBytes(replay.toPath())),"wrong SAF content");
        } finally {
            patch.delete();replay.delete();
            try { DocumentsContract.deleteDocument(fixture.getContentResolver(),fixture.savedLocation); }
            catch(Exception ignored) { }
        }
    }

    private boolean clickPickerSave(AccessibilityNodeInfo node) {
        if(node==null||node.getPackageName()==null||
                !node.getPackageName().toString().endsWith("documentsui"))return false;
        CharSequence label=node.getText();
        String id=node.getViewIdResourceName();
        if(node.isEnabled()&&node.isClickable()&&(("Save".contentEquals(label==null?"":label))||
                (id!=null&&id.endsWith(":id/action_menu_save"))))
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        for(int i=0;i<node.getChildCount();i++)if(clickPickerSave(node.getChild(i)))return true;
        return false;
    }

    private static <T extends View> T find(View view,Class<T> type,String label) {
        if(type.isInstance(view)&&(label==null||view instanceof android.widget.TextView&&
                label.contentEquals(((android.widget.TextView)view).getText())))return type.cast(view);
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                T match=find(group.getChildAt(i),type,label);
                if(match!=null)return match;
            }
        }
        return null;
    }

    private void click(Button control) {
        runOnMainSync(()->check(control.isEnabled()&&control.performClick(),"button not clickable"));
        waitForIdleSync();
    }

    private void tapCell(PixelCanvasView canvas,int x,int y) {
        int[] position=new int[2];
        runOnMainSync(()->canvas.getLocationOnScreen(position));
        float wx=position[0]+(x+.5f)*16*canvas.getWidth()/240f;
        float wy=position[1]+(y+.5f)*16*canvas.getHeight()/160f;
        long t=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent m=MotionEvent.obtain(t,SystemClock.uptimeMillis(),action,wx,wy,0);
            try { check(getUiAutomation().injectInputEvent(m,true),"touch injection"); }
            finally { m.recycle(); }
        }
        waitForIdleSync();
    }

    private int sample(PixelCanvasView canvas) {
        int[] out=new int[1];
        runOnMainSync(()->{
            Bitmap bitmap=Bitmap.createBitmap(canvas.getWidth(),canvas.getHeight(),Bitmap.Config.ARGB_8888);
            try {
                canvas.draw(new Canvas(bitmap));
                out[0]=bitmap.getPixel(Math.round(136f*canvas.getWidth()/240),
                    Math.round(120f*canvas.getHeight()/160));
            } finally { bitmap.recycle(); }
        });
        return out[0];
    }

    private void waitFor(BooleanSupplier condition,String point) {
        long end=SystemClock.uptimeMillis()+15_000;
        do {
            waitForIdleSync();
            if(condition.getAsBoolean())return;
            SystemClock.sleep(100);
        } while(SystemClock.uptimeMillis()<end);
        throw new AssertionError("Timed out: "+point);
    }
}
