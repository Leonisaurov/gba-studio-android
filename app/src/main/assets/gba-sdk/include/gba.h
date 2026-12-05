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
#define GBA_TASK_LIMIT 8u
#define GBA_TASK_UNUSED 0
#define GBA_TASK_RUNNING 1
#define GBA_TASK_PAUSED 2
#define GBA_TASK_FINISHED 3
#define GBA_WINDOW_LIMIT 4u
#define GBA_WINDOW_MIN_WIDTH 48
#define GBA_WINDOW_MIN_HEIGHT 24

typedef bool (*GbaTaskCallback)(void* context);
typedef void (*GbaWindowDrawCallback)(int window_id, int x, int y, int width, int height,
        bool focused, void* context);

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
int gba_window_open(const char* title, int x, int y, int width, int height,
        GbaWindowDrawCallback draw, void* context);
bool gba_window_close(int window_id);
bool gba_window_focus(int window_id);
bool gba_window_cycle_focus(int direction);
bool gba_window_set_minimized(int window_id, bool minimized);
int gba_window_is_minimized(int window_id);
bool gba_window_move(int window_id, int delta_x, int delta_y);
bool gba_window_resize(int window_id, int width, int height);
bool gba_window_get_bounds(int window_id, int* x, int* y, int* width, int* height);
int gba_window_focused(void);
unsigned gba_window_count(void);
unsigned gba_window_visible_count(void);
void gba_window_render(uint16_t desktop_color);
void gba_blit(int x, int y, int width, int height, const uint16_t* pixels);
void gba_delay(unsigned frames);
size_t gba_heap_capacity(void);
size_t gba_heap_free(void);
size_t gba_heap_largest_free(void);
void gba_debug_log(const char* text);
void gba_debug_value(const char* label, int32_t value);
bool gba_save_exists(unsigned slot);
bool gba_save_read(unsigned slot, void* destination, size_t capacity, size_t* outLength);
bool gba_save_write(unsigned slot, const void* source, size_t length);
bool gba_save_erase(unsigned slot);
bool gba_fs_mount(unsigned save_slot);
bool gba_fs_format(unsigned save_slot);
void gba_fs_unmount(void);
bool gba_fs_exists(const char* path);
size_t gba_fs_size(const char* path);
bool gba_fs_read(const char* path, void* destination, size_t capacity, size_t* outLength);
bool gba_fs_write(const char* path, const void* source, size_t length);
bool gba_fs_delete(const char* path);
bool gba_fs_list(const char* directory, char* destination, size_t capacity, size_t* outLength);
unsigned gba_fs_file_count(void);
int gba_task_spawn(GbaTaskCallback callback, void* context);
bool gba_task_pause(unsigned task_id);
bool gba_task_resume(unsigned task_id);
bool gba_task_terminate(unsigned task_id);
bool gba_task_destroy(unsigned task_id);
int gba_task_state(unsigned task_id);
void gba_tasks_update(void);

#endif
