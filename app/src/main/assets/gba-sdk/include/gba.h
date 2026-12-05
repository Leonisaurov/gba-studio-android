#ifndef GBA_STUDIO_GBA_H
#define GBA_STUDIO_GBA_H
#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>

#define GBA_WIDTH 240
#define GBA_HEIGHT 160
#define GBA_RGB(r, g, b) ((uint16_t)(((r) & 31) | (((g) & 31) << 5) | (((b) & 31) << 10)))
#define GBA_KEY_A      (1u << 0)
#define GBA_KEY_B      (1u << 1)
#define GBA_KEY_SELECT (1u << 2)
#define GBA_KEY_START  (1u << 3)
#define GBA_KEY_RIGHT  (1u << 4)
#define GBA_KEY_LEFT   (1u << 5)
#define GBA_KEY_UP     (1u << 6)
#define GBA_KEY_DOWN   (1u << 7)
#define GBA_KEY_R      (1u << 8)
#define GBA_KEY_L      (1u << 9)
#define GBA_SAVE_SLOT_COUNT 4u
#define GBA_SAVE_DATA_MAX 4080u

void gba_wait_vblank(void);
uint16_t gba_keys(void);
void gba_camera_follow(int* camera_x, int* camera_y, int target_x, int target_y,
        int target_width, int target_height, unsigned world_width, unsigned world_height);
void gba_clear(uint16_t color);
void gba_set_dma3_fill_enabled(bool enabled);
void gba_pixel(int x, int y, uint16_t color);
void gba_rect(int x, int y, int width, int height, uint16_t color);
void gba_line(int x0, int y0, int x1, int y1, uint16_t color);
void gba_text(int x, int y, const char* text, uint16_t color, unsigned scale);
void gba_ui_begin_frame(void);
uint16_t gba_ui_current_keys(void);
uint16_t gba_ui_pressed_keys(void);
int gba_ui_navigate(int selected, int item_count);
int gba_ui_window(int x, int y, int width, int height, const char* title);
void gba_ui_label(int x, int y, const char* text, uint16_t color, unsigned scale);
int gba_ui_button(int x, int y, int width, int height, const char* label, int focused);
int gba_ui_checkbox(int x, int y, const char* label, int checked, int focused);
void gba_ui_separator(int x, int y, int width);
void gba_ui_progress_bar(int x, int y, int width, int height, int value, int maximum);
void gba_blit(int x, int y, int width, int height, const uint16_t* pixels);
void gba_delay(unsigned frames);
void gba_debug_log(const char* text);
void gba_debug_value(const char* label, int32_t value);
bool gba_save_exists(unsigned slot);
bool gba_save_read(unsigned slot, void* destination, size_t capacity, size_t* outLength);
bool gba_save_write(unsigned slot, const void* source, size_t length);
bool gba_save_erase(unsigned slot);

#endif
