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

## Window composition

The runtime can manage four windows in one Mode 3 screen. Opening a window gives it focus and raises it above the others. `gba_window_cycle_focus(-1 or 1)` changes focus by z-order; minimizing hides the window and transfers focus to a visible one, while restoring raises and focuses it. Bounds can be moved or resized and are clamped to the 240×160 display. `gba_window_render(background)` clears the desktop, draws visible windows from bottom to top and calls each window's draw callback with its content rectangle and focus state. It redraws synchronously every time; it does not reserve a second framebuffer.

```c
static int selected_item;

static void draw_launcher(int id, int x, int y, int width, int height,
        bool focused, void* context) {
    (void)id;
    (void)context;
    gba_ui_label(x + 2, y + 2, focused ? "LAUNCHER ACTIVE" : "LAUNCHER", GBA_RGB(26, 31, 25), 1);
    if (gba_ui_pressed_keys() & GBA_KEY_DOWN) selected_item = (selected_item + 1) % 3;
    gba_ui_button(x + 2, y + 14, width - 4, 14, "EDITOR", focused && selected_item == 0);
    gba_ui_button(x + 2, y + 30, width - 4, 14, "FILES", focused && selected_item == 1);
    gba_ui_button(x + 2, y + 46, width - 4, 14, "SETTINGS", focused && selected_item == 2);
    (void)height;
}

void game_main(void) {
    int launcher = gba_window_open("DESKTOP", 12, 10, 150, 112, draw_launcher, NULL);
    int status = gba_window_open("STATUS", 108, 76, 116, 72, NULL, NULL);
    if (launcher < 0 || status < 0) return;
    for (;;) {
        gba_wait_vblank();
        gba_ui_begin_frame();
        gba_tasks_update();
        if (gba_ui_pressed_keys() & GBA_KEY_L) gba_window_cycle_focus(-1);
        if (gba_ui_pressed_keys() & GBA_KEY_R) gba_window_cycle_focus(1);
        if (gba_ui_pressed_keys() & GBA_KEY_B) gba_window_set_minimized(launcher, true);
        if ((gba_ui_pressed_keys() & GBA_KEY_A) && gba_window_is_minimized(launcher))
            gba_window_set_minimized(launcher, false);
        gba_window_render(GBA_RGB(2, 5, 8));
    }
}
```

The draw callback owns its app state through `context`; it must draw inside the content rectangle passed by the compositor because direct Mode 3 drawing has no per-window clip. The callback may change manager state, but the current frame uses a snapshot and those changes appear on the next render. A shell can pair windows with `gba_task_*()` callbacks for cooperative app updates; tasks share one stack and are not isolated processes.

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

## SRAM-backed file store

`gba_fs_mount(slot)` mounts a small file volume in one save slot. A blank slot is initialized automatically; a slot containing a valid save record from `gba_save_*` is left untouched and mount fails. Files use absolute ASCII paths such as `/system/config.txt`; parent directories are implicit, path traversal (`..`) is rejected, and `gba_fs_list()` returns newline-separated immediate children with `/` on directory names. The volume supports up to 32 files and stores at most 4,080 bytes including its directory records. Writes and deletes are persisted immediately through the slot's alternating, checksummed SRAM banks.

```c
char config[64];
size_t config_size = 0;
if (gba_fs_mount(3)) {
    gba_fs_write("/system/config.txt", "theme=retro", 11);
    if (gba_fs_read("/system/config.txt", config, sizeof(config), &config_size)) {
        /* Use config[0..config_size). */
    }
}
```

Reserve the chosen slot for the file store while mounted; do not also use that same slot through `gba_save_*`. `gba_fs_format(slot)` erases and recreates a slot, so call it only when intentionally replacing its contents. `gba_fs_unmount()` switches the file APIs off without discarding data. `gba_fs_read()` reports the needed data length even when its destination is too small; `gba_fs_list()` reports the required output length excluding its terminating NUL.

## Cooperative tasks

The runtime has eight lightweight task slots for launchers, desktop-like shells, background animation and other multi-part programs. A task callback runs once each time `gba_tasks_update()` is called and returns `true` to stay active or `false` to finish. Use `gba_task_pause()`, `gba_task_resume()`, `gba_task_terminate()`, `gba_task_state()` and `gba_task_destroy()` to manage its lifecycle. The generated Blocks C loop calls `gba_tasks_update()` every frame; source C calls it once per frame after `gba_wait_vblank()`.

```c
static unsigned counter;
static bool counter_task(void* context) {
    (void)context;
    ++counter;
    return counter < 60;
}
/* In game_main(), create once; update is called once per frame. */
int task_id = gba_task_spawn(counter_task, NULL);
```

Tasks are cooperative callbacks on the main stack, not preemptive threads: each callback must return promptly, and any state that must survive a frame belongs in its context or in persistent globals. A task created from another task starts on the next scheduler update. The scheduler never switches stacks or interrupts a callback.

## C library and limits

The bundled headers are `gba.h`, `stdint.h`, `stdbool.h`, `stddef.h`, `stdarg.h`, `stdio.h`, `stdlib.h`, and `string.h`. The runtime provides basic memory and string routines, integer `rand`/`srand`, `abs`/`labs`, and a 63 KiB coalescing heap (`malloc`, `calloc`, `realloc`, `free`). `realloc` preserves existing bytes; newly added bytes are unspecified as in standard C. `gba_heap_capacity()`, `gba_heap_free()`, and `gba_heap_largest_free()` report total usable capacity, free payload bytes, and the largest contiguous free block. The debug-only `stdio.h` provides `printf`, `vprintf`, `snprintf`, `vsnprintf`, `puts`, and `putchar`; it has no `FILE`, stdin, or file operations. `printf` and friends send output to the mGBA preview console, with one line per call and continuations for long output. Integer formats include `%s`, `%c`, `%d`/`%i`, `%u`, `%o`, `%x`/`%X`, the educational binary extensions `%b`/`%B`, `%p`, `%%`, width, precision, and length modifiers. Floating-point formats are not implemented. Use `gba_debug_log(text)` and `gba_debug_value(label, value)` for separately filterable trace lines. The final 1 KiB of EWRAM is reserved for that mailbox.

In the C editor, SDK/project symbols, function signatures, include files, macros, and fields after `.` or `->` appear as contextual completions. Live diagnostics flag unmatched delimiters/preprocessor blocks, missing SDK/project headers, duplicate function definitions, a missing `game_main`, GBA-incompatible floating point, desktop-only calls, and trailing whitespace. Tap a result to jump to the file and column. **Compile C** invokes TinyCC ARM and compiler errors with a source location open the corresponding line.

In **Probar**, mGBA can pause, advance one video frame, or execute one ARM7TDMI instruction. Add up to 32 PC breakpoints using hexadecimal GBA addresses. The debugger reports r0–r12, SP, LR, PC, and CPSR and can read a byte, halfword, or word from the GBA bus. Breakpoints are checked while the CPU advances, and execution pauses on a hit. Its console labels each output line with the GBA frame, separates stdout from `gba_debug_log` traces, and supports channel filters, case-insensitive search, pause/follow, auto-scroll, copy, and clear. The 512-line history is bounded and reports when older lines were discarded.

There can be at most 16 `.c`/`.h` files, 128 KiB per file, and 256 KiB of source in total. Initialized data and BSS share up to 192 KiB of EWRAM; the heap occupies a separate 63 KiB EWRAM region and the debug mailbox reserves 1 KiB. The file store uses one of the four 8 KiB SRAM save slots, so a volume uses at most 4,080 bytes for file data and metadata while preserving the other slots for `gba_save_*`. The ROM is 4 MiB and reserves its final 256 KiB for initialized globals, leaving about 3.75 MiB for ARM code. The stack is in IWRAM.

ARM7TDMI has no floating-point unit. The editor rejects `float`, `double`, and floating literals because TinyCC otherwise emits VFP instructions that would crash on a real GBA. This is freestanding C for the GBA: the SDK provides a bounded SRAM file store, not a host filesystem or operating system; `stdio.h` is only the debug console described above, with no general file streams, desktop library, threads, or dynamic module loading. The visual scene editor remains available and its tile/object artwork is accessible through `gba_project_assets.h`; scene layout, maps, events, and tables are not assembled into the C ROM. Enabling C mode makes `game_main()` control that ROM. Use integer or fixed-point arithmetic and the GBA registers when you need hardware features beyond this small 2D API.

TinyCC is distributed under the GNU Lesser General Public License 2.1; see `licenses/tcc-LGPL-2.1.txt`. Its source and local changes are in `app/src/main/cpp/tcc/`.
