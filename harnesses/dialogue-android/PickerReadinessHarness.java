package studio.gba.qa;

import static studio.gba.qa.PickerReadiness.Focus.*;

public final class PickerReadinessHarness {
    public static void main(String[] args){
        equal(PICKER,PickerReadiness.classify("mCurrentFocus=Window{76e2622 u0 com.android.documentsui/com.android.documentsui.picker.PickActivity}"));
        equal(PICKER,PickerReadiness.classify("mCurrentFocus=Window{12ef u10 com.google.android.documentsui/.picker.PickActivity}"));
        equal(OTHER,PickerReadiness.classify("mCurrentFocus=Window{12ef u10 com.google.android.documentsui/com.android.documentsui.picker.PickActivity}"));
        equal(OTHER,PickerReadiness.classify("mCurrentFocus=Window{12ef u10 com.android.documentsui/.files.FilesActivity}"));
        equal(OTHER,PickerReadiness.classify("mCurrentFocus=Window{12ef u0 studio.gba.app.dialogueqa/.MainActivity}"));
        equal(OTHER,PickerReadiness.classify("mCurrentFocus=Window{12ef u0 com.android.documentsui/.picker.PickActivity} trailing"));
        equal(NONE,PickerReadiness.classify("mCurrentFocus=null"));
        equal(UNKNOWN,PickerReadiness.classify("window focus unavailable"));
        equal(true,PickerReadiness.canWaitOnce(PICKER,"",false));
        equal(true,PickerReadiness.canWaitOnce(NONE,"",true));
        equal(false,PickerReadiness.canWaitOnce(NONE,"",false));
        equal(false,PickerReadiness.canWaitOnce(NONE,"studio.gba.app.dialogueqa",true));
        equal(false,PickerReadiness.canWaitOnce(OTHER,"",true));
        equal(false,PickerReadiness.canWaitOnce(UNKNOWN,"",true));
        equal(false,PickerReadiness.ready("com.android.documentsui.simulated"));
        equal(false,PickerReadiness.ready(""));
        equal(true,PickerReadiness.ready("com.android.documentsui"));
        equal(true,PickerReadiness.ready("com.google.android.documentsui"));
        System.out.println("STUDIO_DOCUMENTS_UI_LATE_READINESS_POLICY_OK");
    }
    private static void equal(Object a,Object b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
}
