package studio.gba.qa;

import java.util.regex.Pattern;

/** Only used by the disposable AOSP test; no app-side picker shortcut. */
final class PickerReadiness {
    static final long INITIAL_MS=25_000;
    static final long LATE_MS=15_000;
    static final long FOCUS_SAMPLE_MS=4_000;
    private static final Pattern PICKER=Pattern.compile(
        "mCurrentFocus=Window\\{[0-9a-fA-F]+ u[0-9]+ (com\\.(?:android|google\\.android)\\.documentsui)/(?:\\1)?\\.picker\\.PickActivity\\}");
    enum Focus {PICKER, NONE, UNKNOWN, OTHER}

    static Focus classify(String line){
        if(line==null||"window focus unavailable".equals(line))return Focus.UNKNOWN;
        if("mCurrentFocus=null".equals(line))return Focus.NONE;
        return PICKER.matcher(line).matches()?Focus.PICKER:Focus.OTHER;
    }

    static boolean canWaitOnce(Focus focus,String rootPackage,boolean exactSystemUiWaitClicked){
        // Exact picker focus without its accessibility tree is worth waiting
        // for. After a confirmed SystemUI ANR dismissal, no focus and no
        // active root can also mean the system is still processing the request.
        return focus==Focus.PICKER||
            (focus==Focus.NONE&&rootPackage.isEmpty()&&exactSystemUiWaitClicked);
    }

    static boolean ready(String rootPackage){
        // Focus is only a reason to wait, never evidence of a usable picker.
        return PickerNavigation.documents(rootPackage);
    }
}
