package studio.gba.qa;

import java.util.regex.Pattern;

/** Narrow recovery allowance for an AOSP lab's SystemUI, never the tested app. */
final class DisposableSystemUiWait {
    private static final Pattern DIALOG=Pattern.compile(
        "mCurrentFocus=Window\\{[0-9a-fA-F]+ u[0-9]+ Application Not Responding: com\\.android\\.systemui\\}");
    private static final int LIMIT=3;
    private static final long COOLDOWN_MS=2_000;
    private static final long FOCUS_CHECK_RESERVE_MS=5_000; // dumpsys -t 4 plus one poll
    private int attempts;
    private long earliest;

    boolean canInspect(String packageName,long now,long deadline){
        return "android".equals(packageName)&&attempts<LIMIT&&now>=earliest
            &&deadline-now>FOCUS_CHECK_RESERVE_MS;
    }

    boolean claim(String packageName,String resourceId,String focus,long now,long deadline){
        if(!canInspect(packageName,now,deadline)||!"android:id/aerr_wait".equals(resourceId)
                ||focus==null||!DIALOG.matcher(focus).matches())return false;
        attempts++;
        earliest=now+COOLDOWN_MS;
        return true;
    }

    int attempts(){return attempts;}
}
