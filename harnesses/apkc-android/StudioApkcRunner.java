package studio.gba.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Exercises unchanged APKC application code from a separate test APK. */
public final class StudioApkcRunner extends Instrumentation {
    private static final String APP = "studio.gba.app.romqa";
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity editor = null;
        int status = Activity.RESULT_CANCELED;
        try {
            require(APP.equals(getTargetContext().getPackageName()), "not the isolated APKC target");
            android.util.Log.i("StudioApkcQA", "launch editor");
            editor = startActivitySync(new Intent().setClassName(APP, "studio.gba.app.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            exercise(editor);
            result.putString("studio_apkc", "STUDIO_APKC_V051_C_AND_BLOCKS_OK");
            status = Activity.RESULT_OK;
        } catch (Throwable failure) {
            android.util.Log.e("StudioApkcQA", "editor check failed", failure);
            result.putString("studio_apkc_error", failure.getClass().getName());
        } finally {
            if (editor != null) {
                final Activity closing = editor;
                runOnMainSync(closing::finish);
            }
        }
        finish(status, result);
    }

    private static void require(boolean ok, String fault) { if (!ok) throw new AssertionError(fault); }
    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method m = type.getDeclaredMethod(name, parameters);
        m.setAccessible(true);
        return m;
    }
    private static void step(Method step, Object emulator, int[] frame, int count) throws Exception {
        for (int i = 0; i < count; i++) require(Boolean.TRUE.equals(step.invoke(emulator, (Object)frame)),
                "native frame failure");
    }
    private static void exercise(Activity activity) throws Exception {
        ClassLoader loader = activity.getClassLoader();
        Class<?> project = loader.loadClass("studio.gba.core.GameProject");
        Class<?> catalog = loader.loadClass("studio.gba.core.ExampleProjectCatalog");
        Class<?> nativeOwner = loader.loadClass("studio.gba.app.NativeGbaEmulator");
        Method example = method(catalog, "create", String.class, String.class);
        Method editorCompile = method(activity.getClass(), "compileProjectRom", project);
        Method open = method(nativeOwner, "open", byte[].class);
        Method step = method(nativeOwner, "step", int[].class);
        Method keys = method(nativeOwner, "setKeys", int.class);
        Method close = method(nativeOwner, "close");
        Method log = method(nativeOwner, "pullDebugLog");
        Constructor<?> createNative = nativeOwner.getDeclaredConstructor();
        createNative.setAccessible(true);

        for (String id : new String[]{"c-multifile", "c-blocks"}) {
            Object submission = example.invoke(null, id, "APKC " + id);
            if ("c-blocks".equals(id)) {
                Method put = method(project, "setCFile", String.class, String.class);
                for (String reserved : new String[]{"blocks_generated.c", "BLOCKS_GENERATED.c"}) {
                    try {
                        put.invoke(submission, reserved, "void game_main(void) {}");
                        throw new AssertionError("accepted user-owned compiled-block name");
                    } catch (java.lang.reflect.InvocationTargetException expected) {
                        require(expected.getCause() instanceof IllegalArgumentException,
                                "unexpected reserved-name result");
                    }
                }
            }
            android.util.Log.i("StudioApkcQA", "compile " + id);
            byte[] rom = (byte[])editorCompile.invoke(activity, submission);
            require(rom != null && rom.length >= 0xc0 && (rom[0xb2] & 255) == 0x96,
                    "bad authored cartridge header " + id);
            Object emulator = createNative.newInstance();
            int[] frame = new int[240 * 160];
            try {
                android.util.Log.i("StudioApkcQA", "run " + id);
                require(Boolean.TRUE.equals(open.invoke(emulator, (Object)rom)), "native open " + id);
                step(step, emulator, frame, 12);
                if ("c-multifile".equals(id)) {
                    int start = frame[76 * 240 + 114], background = frame[76 * 240 + 2];
                    require(start != background, "visible sprite missing");
                    keys.invoke(emulator, 16);
                    step(step, emulator, frame, 16);
                    int rightPixelCount = 0;
                    for (int x = 118; x <= 143; x++) if (frame[76 * 240 + x] == start) rightPixelCount++;
                    require(frame[76 * 240 + 114] == background && rightPixelCount == 8,
                            "C movement did not match the displayed player");
                } else {
                    String initial = drain(log, emulator);
                    require(initial.contains("Juego iniciado: prueba A") && !initial.contains("puntos="),
                            "block startup/pre-input mismatch");
                    keys.invoke(emulator, 1);
                    step(step, emulator, frame, 8);
                    keys.invoke(emulator, 0);
                    step(step, emulator, frame, 3);
                    String after = drain(log, emulator);
                    require(after.trim().equals("puntos=1"),
                            "block input must produce one increment");
                }
            } finally { close.invoke(emulator); }
        }
    }
    private static String drain(Method pull, Object nativeCore) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            String next = (String)pull.invoke(nativeCore);
            if (next == null || next.isEmpty()) break;
            b.append(next).append('\n');
        }
        return b.toString();
    }
}
