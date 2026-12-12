# BPS reference identity, device-only verification
Run on a **fresh disposable English AOSP 35 AVD**, with the project Android
build inputs and initialized submodules. Set `STUDIO_BASE_PIN_DISPOSABLE_AVD=1`
and an explicit `ANDROID_SERIAL=emulator-…`, then `bash harnesses/base-pin-android/run.sh`.
The script refuses existing Studio installations and keeps networking disabled.
The Gradle init file supplies the runner only for this build; no application
or release workflow is changed. Debug APKs are temporary, never upload them.

The runner seeds a blank authored project into Studio's normal saved-project
store and puts two synthetic cartridge files in Downloads. It selects the
first actual document, confirms in Studio, saves through the system picker,
and reads the BPS back to compare against the exact compiled target. Then
it closes and reopens Studio, selects the same-size/same-header wrong base
(which must finish without opening the confirmation or output picker),
reselects the right base and cancels the output picker. The persisted
identity, existing saved patch and the two source documents must be unchanged.
The ordinary Android system picker and resolver are not replaced. The only
reflection checks that Studio completed the request (so the no-confirmation
check is not just an early view snapshot).

Expected raw receipt: `studio_base_pin=STUDIO_BASE_PIN_DOCUMENTSUI_OK` and
one `INSTRUMENTATION_CODE: -1`. Real AVD execution is still required before
calling this Android validation; no device or system picker is simulated.
