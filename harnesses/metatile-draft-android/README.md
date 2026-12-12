# Metatile draft: isolated Android smoke plan

No commercial cartridge, pixels, art, or signing material. The host
check authors a tiny 8 KiB cartridge with two variants of ordinary floor
and one warp. Its staged renderer outputs flat artificial colors: the
target is green and the variant is red. The staged debug application ID
ends in .romqa. Never publish it or apply the profile swaps to production.

Run the host test with:

    bash harnesses/metatile-draft-android/check-host.sh

It checks two thumbnail pixel arrays, exact staged BPS replay and the
unchanged authored file. The Android sequence below has not been run.

1. On a clean offline Android 35 AVD, build the staged debug app created
   by the command below. Use the normal Studio build. Place the authored
   fixture in Downloads and record its SHA-256.

       python3 harnesses/metatile-draft-android/stage.py "$PWD" "$TMPDIR/staged"

2. In the real editor import the fixture through DocumentsUI, open
   “Vista previa del mapa,” and verify appearance/export are disabled with
   no selection. Neither the warp (10,2), a border nor another tile (9,6)
   may enable appearance.
3. At (8,7) stage collision and verify appearance is disabled. Undo,
   stage appearance and verify “Antes” green and “Después” red. Selecting
   another cell must leave the original appearance pending and cannot
   enable collision. Undo hides the thumbnails and disables export.
   Closing and reopening a pending draft must also reset it.
4. Stage appearance and choose “Exportar BPS.” DocumentsUI must offer
   aspecto-habitacion.bps. Cancel once and prove no output or source
   mutation. Save on the next attempt and replay the patch. Only byte
   0x2b8 changes from 0x5e to 0x5c. Verify the imported file SHA-256.
5. Independently run the existing collision Android tests. Never publish
   the QA app or its outputs.

Actual raster and stair equivalence on the authorized physical cartridge
image are separate: the explicit native local harness covers that proof.
