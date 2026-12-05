# GBA Studio C SDK

The code tab compiles up to 16 `.c` files together with the bundled TinyCC ARM backend. Define `void game_main(void)` in one source file; other C files can share declarations through project `.h` headers included with quotes, such as `#include "player.h"`. The ROM startup code sets the ARM7TDMI stack, copies initialized globals into EWRAM, selects mode 3, and calls `game_main`. The usual loop waits for VBlank so input and video stay in step:

```c
#include <gba.h>

void game_main(void) {
    gba_clear(GBA_RGB(2, 3, 8));
    for (;;) {
        gba_wait_vblank();
        if (gba_keys() & GBA_KEY_A)
            gba_rect(100, 70, 24, 24, GBA_RGB(31, 20, 8));
    }
}
```

## Screen and input

- The display is 240×160 pixels in 15-bit direct-color mode 3.
- `GBA_RGB(r, g, b)` packs red, green, and blue components from 0 to 31.
- `gba_pixel(x, y, color)` draws one clipped pixel.
- `gba_clear(color)`, `gba_rect(x, y, width, height, color)`, and `gba_line(x0, y0, x1, y1, color)` draw pixels directly.
- `gba_blit(x, y, width, height, pixels)` draws row-major `uint16_t` pixels; zero is transparent.
- `gba_text(x, y, text, color, scale)` draws uppercase A–Z, digits, spaces, `.`, `-`, `:`, and `!`.
- `gba_keys()` returns a bit mask: `GBA_KEY_A`, `GBA_KEY_B`, `GBA_KEY_SELECT`, `GBA_KEY_START`, `GBA_KEY_RIGHT`, `GBA_KEY_LEFT`, `GBA_KEY_UP`, `GBA_KEY_DOWN`, `GBA_KEY_R`, and `GBA_KEY_L`.
- `gba_wait_vblank()` waits for the next VBlank; `gba_delay(frames)` waits for a number of frames.

## Menus and application interfaces

The SDK includes small, genre-neutral controls for pause screens, launchers, editors, status panels and game menus. Call `gba_ui_begin_frame()` once per frame, after `gba_wait_vblank()`. The pressed-key function reports newly pressed buttons for that frame; `gba_ui_navigate()` wraps an index through a list. Keep the selected index in a project variable so it persists between frames.

```c
static int sound_enabled = 1;
static int load_progress = 40;
static int selected;

void game_main(void) {
    for (;;) {
        gba_wait_vblank();
        gba_ui_begin_frame();
        selected = gba_ui_navigate(selected, 3);
        gba_ui_window(12, 12, 216, 136, "SYSTEM MENU");
        if (gba_ui_button(20, 34, 96, 18, "START", selected == 0)) {
            /* Start an application or a new game. */
        }
        if (gba_ui_checkbox(20, 62, "SOUND", sound_enabled, selected == 1))
            sound_enabled = !sound_enabled;
        gba_ui_progress_bar(20, 92, 160, 10, load_progress, 100);
    }
}
```

`gba_ui_current_keys()` returns held buttons and `gba_ui_pressed_keys()` returns rising edges. `gba_ui_button()` returns true on A only while focused. `gba_ui_checkbox()` returns its toggled value, so assign the result back to the state variable. `gba_ui_window()` draws a lightweight frame, title and divider; the scene behind it remains visible. Labels use `gba_ui_label()`, and `gba_ui_separator()` draws a horizontal rule. Keep panels modest in Mode 3 and avoid repainting large pixel areas every frame.

`gba_clear()` and `gba_rect()` use DMA3 for synchronous fills by default. If an application needs DMA3, call `gba_set_dma3_fill_enabled(false)` before custom DMA work; the SDK then uses CPU fills. Re-enable it after the transfer if desired. DMA0–DMA2 remain available to the application.

## Project artwork

Each C build generates `gba_project_assets.h` from the current project. Include it with `#include <gba_project_assets.h>` to use the atlas tiles, object sprites, scene maps, and initial object placements already drawn in the editor. The header defines count macros, named index macros, and packed source arrays. Each object's base, directional, and walk-frame drawings are exposed separately; identical drawings with the same accent color share ROM data. The exporter supports up to 8,192 sprite poses across the project.

```c
#include <gba.h>
#include <gba_project_assets.h>

void game_main(void) {
    gba_clear(GBA_RGB(2, 3, 8));
    gba_draw_project_tile(GBA_PROJECT_TILE_01_GRASS, 40, 72);
    gba_draw_project_sprite(GBA_PROJECT_SPRITE_001_WORLD_PLAYER_BASE, 80, 64, 2);
    for (;;) gba_wait_vblank();
}
```

Tiles draw at 8×8 pixels. Sprites accept an integer scale from 1 to 8; transparent palette index 0 remains transparent, index 12 uses the tile/object accent color, and other indices use the shared 16-color sprite palette. `gba_draw_project_scene()` imports the saved layout once; the C program decides movement, scrolling, gameplay, and transitions.

Scene maps and starting object placements can be drawn from the editor's saved data. Scene indexes are named `GBA_PROJECT_SCENE_01_<NAME>` macros; `GBA_PROJECT_SCENE_COUNT`, `GBA_PROJECT_MAP_WIDTH`, and `GBA_PROJECT_MAP_HEIGHT` describe the start scene, while `gba_project_scene_width(index)` and `gba_project_scene_height(index)` return each scene's dimensions. `gba_draw_project_scene(index)` draws the saved layout at world origin. `gba_draw_project_scene_camera(index, camera_x, camera_y)` draws that same map and its objects with a pixel camera offset, clamped to the scene bounds. `gba_camera_follow(&camera_x, &camera_y, target_x, target_y, target_width, target_height, world_width, world_height)` centers a target and clamps the camera to a world's edges. C still controls movement, collisions, events, and scene transitions.

```c
#include <gba.h>
#include <gba_project_assets.h>

void game_main(void) {
    gba_draw_project_scene(GBA_PROJECT_START_SCENE);
    for (;;) {
        gba_wait_vblank();
        if (gba_keys() & GBA_KEY_A)
            gba_debug_log("A pressed");
    }
}
```

`gba_draw_project_sprite_sized(index, x, y, width, height)` stretches one 8×8 pose to exact pixel dimensions, which is also used for objects drawn by `gba_draw_project_scene()`.

## Persistent save data

The C SDK exposes four SRAM slots. Each slot stores up to 4,080 bytes and keeps two generations with an FNV-1a checksum, so an interrupted or damaged write can fall back to the previous generation.

```c
uint8_t save[128];
size_t save_size = 0;

if (gba_save_exists(0)) {
    if (gba_save_read(0, save, sizeof(save), &save_size)) {
        /* Restore your game's state from save[0..save_size). */
    }
}
/* Later, persist a serialized state buffer. */
gba_save_write(0, save, save_size);
```

`gba_save_read(slot, destination, capacity, &size)` reports the required size even when `capacity` is too small. `gba_save_erase(slot)` invalidates both generations. This uses the cartridge's 32 KiB SRAM; it does not provide host files or directories.

## C library and limits

The bundled headers are `gba.h`, `stdint.h`, `stdbool.h`, `stddef.h`, `stdlib.h`, and `string.h`. The runtime provides basic memory and string routines, integer `rand`/`srand`, `abs`/`labs`, and a 63 KiB bump allocator (`malloc`, `calloc`, `realloc`). `free` is a no-op; freed memory is not reclaimed. `gba_debug_log(text)` and `gba_debug_value(label, value)` write short traces to an EWRAM mailbox; mGBA collects them into the preview console. The final 1 KiB of EWRAM is reserved for that mailbox.

In the C editor, SDK/project symbols appear as tap-to-insert completions. **Compile C** runs TinyCC without starting the game; compiler errors that include a source location can be tapped to open that file and line. In **Probar**, pause the emulator, advance one GBA video frame at a time, and resume. This is frame-level inspection, not ARM instruction stepping; log values explicitly with the two debug functions.

There can be at most 16 `.c`/`.h` files, 128 KiB per file, and 256 KiB of source in total. Initialized data and BSS share up to 192 KiB of EWRAM; the heap occupies a separate 63 KiB EWRAM region and the debug mailbox reserves 1 KiB. The ROM is 4 MiB and reserves its final 256 KiB for initialized globals, leaving about 3.75 MiB for ARM code. The stack is in IWRAM.

ARM7TDMI has no floating-point unit. The editor rejects `float`, `double`, and floating literals because TinyCC otherwise emits VFP instructions that would crash on a real GBA. This is freestanding C for the GBA: there is no operating system, filesystem, `stdio`, desktop library, threads, or dynamic module loading. The visual scene editor remains available and its tile/object artwork is accessible through `gba_project_assets.h`; scene layout, maps, events, and tables are not assembled into the C ROM. Enabling C mode makes `game_main()` control that ROM. Use integer or fixed-point arithmetic and the GBA registers when you need hardware features beyond this small 2D API.

TinyCC is distributed under the GNU Lesser General Public License 2.1; see `licenses/tcc-LGPL-2.1.txt`. Its source and local changes are in `app/src/main/cpp/tcc/`.
