package studio.gba.qa;

/** Host coverage for the test-only AOSP recovery decision. */
public final class DisposableSystemUiWaitHarness {
    private static final String FOCUS=
        "mCurrentFocus=Window{83f0dca u0 Application Not Responding: com.android.systemui}";
    private static final String WAIT="android:id/aerr_wait";
    public static void main(String[] args){
        var state=new DisposableSystemUiWait();
        check(!state.claim("com.android.documentsui",WAIT,FOCUS,0,15_000),"picker is not a system dialog");
        check(!state.claim("android","android:id/aerr_close",FOCUS,0,15_000),"never close the app");
        check(!state.claim("android",WAIT,FOCUS.replace("com.android.systemui","studio.gba.app.dialogueqa"),
            0,15_000),"do not hide a Studio ANR");
        check(!state.claim("android",WAIT,FOCUS.replace("com.android.systemui","com.android.documentsui"),
            0,15_000),"do not hide a DocumentsUI ANR");
        check(!state.claim("android",WAIT,FOCUS+" extra",0,15_000),"require exact focus line");
        check(!state.claim("android",WAIT,null,0,15_000),"unavailable focus is not proof");
        check(!state.claim("android",WAIT,FOCUS,10_000,15_000),"reserve enough time for bounded dumpsys");
        check(state.claim("android",WAIT,FOCUS,0,15_000),"dashboard wait");
        check(!state.claim("android",WAIT,FOCUS,1_999,15_000),"cooldown without deadline reset");
        check(state.claim("android",WAIT,FOCUS,2_000,15_000),"picker wait after cooldown");
        check(state.claim("android",WAIT,FOCUS,4_000,15_000),"studio node wait after cooldown");
        check(!state.claim("android",WAIT,FOCUS,6_000,75_000),"global cap across phases");
        check(state.attempts()==3,"exact attempts");
        System.out.println("STUDIO_SYSTEMUI_WAIT_POLICY_BOUNDED_OK");
    }
    private static void check(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
    }
}
