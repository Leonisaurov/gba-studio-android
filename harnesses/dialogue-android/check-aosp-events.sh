#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
actual=$(python3 summarize-aosp-events.py <<'LOG'
I/am_anr  ( 67): [0,144,com.android.systemui,9,private activity message]
I/am_proc_died(67): [0,155,com.android.documentsui,6,9]
I/wm_create_activity( 67): [0,7,1,com.android.documentsui/.picker.PickActivity,android.intent.action.OPEN_DOCUMENT,NULL,NULL,0]
I/wm_finish_activity(67): [0,7,1,studio.gba.app.dialogueqa/.MainActivity,unused file]
I/am_proc_start(67): [0,158,20000,studio.gba.app.dialogueqa.test:remote,service,studio.gba.app.dialogueqa.test/.PrivateService]
I/wm_resume_activity(67): [0,7,1,other.com.android.documentsui/.picker.PickActivity]
I/wm_resume_activity(67): [0,7,1,com.android.documentsui.evil/.picker.PickActivity]
I/am_proc_died(67): [0,5,ignore foo com.android.systemui,private]
I/am_activity_launch_time(67): [0,7,com.android.documentsui/.picker.PickActivity,100]
LOG
)
expected=$'studio.gba.app.dialogueqa wm_finish_activity=1\nstudio.gba.app.dialogueqa.test am_proc_start=1\ncom.android.documentsui am_proc_died=1 wm_create_activity=1\ncom.android.systemui am_anr=1'
test "$actual" = "$expected"
test "$(python3 summarize-aosp-events.py </dev/null)" = "No matching package lifecycle events in bounded guest buffer."
echo 'Studio lifecycle diagnostics: only exact known packages and approved event counts'
