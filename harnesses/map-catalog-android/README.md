# Studio map-catalog Android lab

Uses an authored 8 KiB fixture with two distinct layouts. Four group slots alias the read-only layout, and group 4 contains both maps, so the exact production routing to the Bedroom at (4,1) is exercised. The six navigation entries are synthetic, not an Android test of all 425 real retail maps.

`bash harnesses/map-catalog-android/host.sh [path/to/android-35/android.jar]` verifies exact identity rejection in untouched production, fixture structure/guards in the staged tree, and optionally compiles the Android app and instrumentation against the platform jar.

The workflow (dedicated lab branch only) builds an isolated `.catalogqa` debug app on a fresh AOSP 35 emulator, imports the fixture through DocumentsUI, inspects counts and touches a read-only map cell, checks that the active modal exposes no draft controls, then opens the Bedroom through the catalog and verifies draft controls become reachable there. It confirms the input document is unchanged. This is not the separate multi-collision/export SAF test.

No binary fixture, retail ROM, saved state, native asset from a commercial ROM, secrets, or application artifact is checked in or uploaded. Staging rewrites only exact identity and table anchors in a disposable tree, never the source checkout or production releases.
