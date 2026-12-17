# Disposable AOSP portal and BPS acceptance check

Use the existing dialogue QA debug package and API 35 disposable AOSP guest.
Build the native Studio engine and both QA APKs exactly as in
`studio-dialogue-lab-ui.yml`, then replace its final command in an isolated QA
run with:

```sh
bash harnesses/dialogue-android/run-aosp.sh --portal
```

The script retains the existing CI branch/guest safety prerequisites and does
not publish anything. The explicit dialogue mode remains available separately.
The portal mode uses the AOSP image's English DocumentsUI labels. It generates
the authored GBAS fixture locally; don't supply a commercial ROM or device.

The provider is confined to the debug instrumentation APK with the platform
MANAGE_DOCUMENTS permission. The host stages and verifies one generated ROM
with run-as; DocumentsUI still conveys ordinary URI grants for real import and
export. This exercises SAF, not Downloads or MediaStore.

Acceptance requires `STUDIO_PORTAL_DEVICE_FIXTURE_STAGED_BYTES_OK`,
`STUDIO_PORTAL_UI_ATOMIC_UNDO_REAL_SAF_OK` from Android
instrumentation and `STUDIO_PORTAL_DEVICE_BPS_BYTES_AND_BASE_UNCHANGED_OK` from
the host. It imports through DocumentsUI, reviews movement to (160, 96) and a
new destination, confirms that one undo restores the old route and disables
BPS review, then reapplies the edit and saves through the real picker. It
compares both the original ROM and exported BPS byte-for-byte against the
host fixture, without using a permissive substitute picker or a direct export.

On unaccelerated AOSP, the 25-second picker check may recover a single late
accessibility tree when WindowManager already shows the exact DocumentsUI
picker, or when both focus and root are absent after a confirmed press on the
SystemUI ANR's Wait button. This gives only the existing picker request a
bounded extra settle interval. WindowManager focus alone never authorizes a
click or counts as a picker success, and known wrong activities do not
qualify. The two readiness statuses are diagnostic, not proof of import or
export; the original real SAF and independent byte checks still decide that.
