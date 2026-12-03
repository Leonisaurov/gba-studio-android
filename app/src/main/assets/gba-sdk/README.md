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

## Project artwork

Each C build generates `gba_project_assets.h` from the current project. Include it with `#include <gba_project_assets.h>` to use the atlas tiles and object sprites already drawn in the editor. The header defines count macros, named index macros, and packed source arrays. Each object's base, directional, and walk-frame drawings are exposed separately; identical drawings with the same accent color share ROM data. The exporter supports up to 8,192 sprite poses across the project.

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

Tiles draw at 8×8 pixels. Sprites accept an integer scale from 1 to 8; transparent palette index 0 remains transparent, index 12 uses the tile/object accent color, and other indices use the shared 16-color sprite palette. The C program still decides scene layout, map scrolling, gameplay, and transitions.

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

The bundled headers are `gba.h`, `stdint.h`, `stdbool.h`, `stddef.h`, `stdlib.h`, and `string.h`. The runtime provides basic memory and string routines, integer `rand`/`srand`, `abs`/`labs`, and a 64 KiB bump allocator (`malloc`, `calloc`, `realloc`). `free` is a no-op; freed memory is not reclaimed.

There can be at most 16 `.c`/`.h` files, 128 KiB per file, and 256 KiB of source in total. Initialized data and BSS share up to 192 KiB of EWRAM; the heap occupies a separate 64 KiB EWRAM region. The ROM is 4 MiB and reserves its final 256 KiB for initialized globals, leaving about 3.75 MiB for ARM code. The stack is in IWRAM.

ARM7TDMI has no floating-point unit. The editor rejects `float`, `double`, and floating literals because TinyCC otherwise emits VFP instructions that would crash on a real GBA. This is freestanding C for the GBA: there is no operating system, filesystem, `stdio`, desktop library, threads, or dynamic module loading. The visual scene editor remains available and its tile/object artwork is accessible through `gba_project_assets.h`; scene layout, maps, events, and tables are not assembled into the C ROM. Enabling C mode makes `game_main()` control that ROM. Use integer or fixed-point arithmetic and the GBA registers when you need hardware features beyond this small 2D API.

TinyCC is distributed under the GNU Lesser General Public License 2.1; see `licenses/tcc-LGPL-2.1.txt`. Its source and local changes are in `app/src/main/cpp/tcc/`.
