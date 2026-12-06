#include <gba.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <stdarg.h>
#include <gba_project_assets.h>
#include "c_project_helpers.h"

int initialized_global = 0x12345678;
int zero_initialized_global;
static const uint16_t blit_pixels[4] = {
    GBA_RGB(31, 0, 0), GBA_RGB(0, 31, 0),
    GBA_RGB(0, 0, 31), GBA_RGB(31, 31, 31)
};
static const char save_older[] = "OLD!!";
static const char save_newer[] = "NEW!!";

static int debug_print(const char* format, ...) {
    va_list arguments;
    va_start(arguments, format);
    int result = vprintf(format, arguments);
    va_end(arguments);
    return result;
}

static int debug_format(char* destination, size_t capacity, const char* format, ...) {
    va_list arguments;
    va_start(arguments, format);
    int result = vsnprintf(destination, capacity, format, arguments);
    va_end(arguments);
    return result;
}

void game_main(void) {
    char* memory = (char*)malloc(12);
    int* values = (int*)calloc(3, sizeof(int));
    int memory_ok = memory != 0;
    if (memory_ok && values) {
        memset(memory, 'A', 11);
        memory[11] = 0;
        values[0] = 7; values[1] = 11; values[2] = 13;
        values = (int*)realloc(values, 4 * sizeof(int));
        memory_ok = values && c_project_helper() == 37 && values[0] == 7 && values[1] == 11 && values[2] == 13
                && strlen(memory) == 11 && strcmp(memory, "AAAAAAAAAAA") == 0;
    }
    uint8_t save_buffer[8] = {0};
    uint8_t short_buffer[1] = {0};
    size_t save_length = 0, short_length = 0, empty_length = 1;
    int save_state = 0;
    if (gba_save_exists(1) && gba_save_read(1, save_buffer, sizeof(save_buffer), &save_length)) {
        if (save_length == sizeof(save_newer) - 1 && memcmp(save_buffer, save_newer, save_length) == 0) save_state = 1;
        else if (save_length == sizeof(save_older) - 1 && memcmp(save_buffer, save_older, save_length) == 0) save_state = 2;
    } else if (gba_save_write(1, save_older, sizeof(save_older) - 1)
            && gba_save_write(1, save_newer, sizeof(save_newer) - 1)
            && gba_save_read(1, save_buffer, sizeof(save_buffer), &save_length)
            && save_length == sizeof(save_newer) - 1 && memcmp(save_buffer, save_newer, save_length) == 0) {
        save_state = 3;
    }
    int save_api_ok = save_state != 0
            && !gba_save_read(1, short_buffer, sizeof(short_buffer), &short_length) && short_length == 5
            && !gba_save_exists(GBA_SAVE_SLOT_COUNT)
            && !gba_save_write(GBA_SAVE_SLOT_COUNT, "x", 1)
            && !gba_save_write(2, "x", GBA_SAVE_DATA_MAX + 1u)
            && gba_save_write(2, "OTHER", 5)
            && gba_save_read(2, save_buffer, sizeof(save_buffer), &save_length)
            && save_length == 5 && memcmp(save_buffer, "OTHER", 5) == 0
            && gba_save_write(3, 0, 0) && gba_save_read(3, 0, 0, &empty_length)
            && empty_length == 0 && gba_save_erase(3) && !gba_save_exists(3);
    if (!save_api_ok) save_state = 0;
    char formatted[80], clipped[6];
    int formatted_length = debug_format(formatted, sizeof(formatted), "score=%05d hex=%#X bin=%#b char=%c signed=%+06d", 123, 42u, 5u, '!', 42);
    int clipped_length = snprintf(clipped, sizeof(clipped), "abcdefg");
    char narrow[16];
    int narrow_length = snprintf(narrow, sizeof(narrow), "%hhd/%hu", 130, 65535);
    int stdout_ok = formatted_length == (int)strlen(formatted)
            && strcmp(formatted, "score=00123 hex=0X2A bin=0b101 char=! signed=+00042") == 0
            && clipped_length == 7 && strcmp(clipped, "abcde") == 0
            && narrow_length == 10 && strcmp(narrow, "-126/65535") == 0
            && snprintf(0, 0, "ok") == 2
            && printf("%s\n", formatted) == formatted_length + 1
            && puts("stdout ready") == 0 && debug_print("v=%u\n", 7u) == 4
            && putchar('!') == '!';
    uint16_t state_color = initialized_global == 0x12345678 && zero_initialized_global == 0 && memory_ok && stdout_ok
            ? GBA_RGB(0, 24, 3) : GBA_RGB(31, 0, 0);
    int camera_x = -1, camera_y = -1;
    gba_camera_follow(&camera_x, &camera_y, 1904, 1264, 16, 16, 1920, 1280);
    gba_draw_project_scene_camera(GBA_PROJECT_START_SCENE, camera_x, camera_y);
    volatile uint16_t* framebuffer = (volatile uint16_t*)0x06000000u;
    int camera_ok = camera_x == 1680 && camera_y == 1120
            && framebuffer[80 * GBA_WIDTH + 160] == GBA_RGB(31, 0, 0);
    gba_draw_project_scene(GBA_PROJECT_START_SCENE);
    gba_clear(GBA_RGB(1, 2, 3));
    gba_draw_project_scene(GBA_PROJECT_SCENE_01_MUNDO_AZUL);
    gba_rect(10, 10, 8, 6, GBA_RGB(12, 20, 4));
    gba_line(30, 30, 35, 35, GBA_RGB(2, 10, 28));
    gba_text(50, 50, "A", GBA_RGB(31, 31, 31), 1);
    gba_blit(70, 70, 2, 2, blit_pixels);
    gba_draw_project_tile(GBA_PROJECT_TILE_01_ROJO, 100, 20);
    gba_draw_project_sprite(GBA_PROJECT_SPRITE_001_MUNDO_AZUL_HEROE_UNO_BASE, 120, 40, 2);
    gba_draw_project_sprite(GBA_PROJECT_SPRITE_002_MUNDO_AZUL_HEROE_UNO_RIGHT, 145, 40, 2);
    gba_debug_log("c-project-ready");
    gba_debug_value("score", 12345);
    printf("%s\n", formatted);
    gba_pixel(200, 150, state_color);
    gba_pixel(201, 150, GBA_RGB(0, 24, 3));
    gba_pixel(202, 150, GBA_RGB(31, 0, 0));
    gba_pixel(203, 150, save_state == 1 ? GBA_RGB(0, 24, 3)
            : save_state == 2 ? GBA_RGB(2, 10, 28)
            : save_state == 3 ? GBA_RGB(31, 20, 0) : GBA_RGB(31, 0, 0));
    gba_pixel(220, 150, camera_ok ? GBA_RGB(0, 24, 3) : GBA_RGB(31, 0, 0));
    for (;;) {
        gba_wait_vblank();
        if (gba_keys() & GBA_KEY_A) gba_pixel(90, 90, GBA_RGB(31, 24, 2));
    }
}
