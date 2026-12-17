# Opt-in authored terrain witness

The **Studio terrain diagonal (disposable Android UI)** workflow runs only on
`studio-aosp-diagonal-qa` using hosted Ubuntu and usable KVM. Do not enable it
on the release or portal branches. It calls `run-aosp.sh --diagonal` with
`STUDIO_AOSP_REQUIRE_KVM=1`; the existing portal workflow still defaults to
`--portal`.

The diagonal lane stages an original synthetic 30×20 Studio ROM, opens it from
real DocumentsUI, taps two production canvas cells, chooses the ↘ transform,
checks the preview and draft count, and saves via real DocumentsUI. The
independent host byte oracle replays the exact device-produced BPS. Only the two
expected tile bytes may differ and the device-side base must remain identical.
No retail ROMs or release artifacts are used.
