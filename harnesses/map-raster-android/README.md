# Studio map-raster Android lab

The test generates an authored 16 KiB GBA fixture with three layouts.
Group 4 map 0 uses adjacent metatile/attribute slices and independent
compressed primary and secondary tilesets. Two visible cells have known
red and blue pixel values. Group 4 map 2 has the same geometry and an
explicitly unsupported tileset callback, so it must stay structural.

The test imports through DocumentsUI, selects both maps through Studio's
catalog, and compares canvas pixels in memory. It also checks the selected
cell values, keeps the map modal read-only, and verifies the input bytes
were not changed. No capture is saved. This does not exercise the 159
retail maps or compare gameplay or animations.

`bash harnesses/map-raster-android/host.sh /path/to/android-35/android.jar`
verifies production rejects the authored identity, validates staged
raster/fallback and checks the app and runner compile. The Android workflow
uses a disposable AOSP 35 x86_64 emulator and the isolated `.rasterqa`
package. The Gradle cache step matches the standard trusted build; a new
branch can still need its own cache warmed by that build.

Staging only replaces the exact test cartridge identity and map root
constants in a disposable copy. No binary fixture, commercial ROM, saved
state, screenshot, signing material, or build output is committed or
uploaded. The workflow checks its exact product parent and labs-only diff.
