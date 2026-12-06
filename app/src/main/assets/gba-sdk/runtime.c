#include <gba.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <stdarg.h>

#ifdef GBA_RUNTIME_HOST_TEST
static volatile uint16_t gba_test_dispcnt, gba_test_vcount, gba_test_keyinput;
static volatile uint32_t gba_test_dma3_source, gba_test_dma3_destination;
static volatile uint16_t gba_test_dma3_count, gba_test_dma3_control;
static volatile uint16_t gba_test_vram[GBA_WIDTH * GBA_HEIGHT];
static volatile uint32_t gba_test_rom_data[16], gba_test_ewram_data[16];
static volatile uint8_t gba_test_sram[4u * 8192u];
static unsigned char gba_test_heap[0x0000FBF8u] __attribute__((aligned(8)));
#define GBA_REG_DISPCNT (gba_test_dispcnt)
#define GBA_REG_VCOUNT (gba_test_vcount)
#define GBA_REG_KEYINPUT (gba_test_keyinput)
#define GBA_REG_DMA3_SOURCE (gba_test_dma3_source)
#define GBA_REG_DMA3_DESTINATION (gba_test_dma3_destination)
#define GBA_REG_DMA3_COUNT (gba_test_dma3_count)
#define GBA_REG_DMA3_CONTROL (gba_test_dma3_control)
#define GBA_VRAM (gba_test_vram)
#define GBA_ROM_DATA (gba_test_rom_data)
#define GBA_EWRAM_DATA (gba_test_ewram_data)
#define GBA_HEAP_BASE ((uintptr_t)gba_test_heap)
#else
#define GBA_REG_DISPCNT (*(volatile uint16_t*)0x04000000u)
#define GBA_REG_VCOUNT (*(volatile uint16_t*)0x04000006u)
#define GBA_REG_KEYINPUT (*(volatile uint16_t*)0x04000130u)
#define GBA_REG_DMA3_SOURCE (*(volatile uint32_t*)0x040000D4u)
#define GBA_REG_DMA3_DESTINATION (*(volatile uint32_t*)0x040000D8u)
#define GBA_REG_DMA3_COUNT (*(volatile uint16_t*)0x040000DCu)
#define GBA_REG_DMA3_CONTROL (*(volatile uint16_t*)0x040000DEu)
#define GBA_VRAM ((volatile uint16_t*)0x06000000u)
#define GBA_ROM_DATA ((volatile uint32_t*)0x083C0000u)
#define GBA_EWRAM_DATA ((volatile uint32_t*)0x02000000u)
#define GBA_HEAP_BASE 0x02030000u
#endif

static uint32_t gba_clear_fill;
static uint16_t gba_rect_dma_fill;
static bool gba_dma3_fill_enabled = true;

void gba_wait_vblank(void) {
    while (GBA_REG_VCOUNT >= 160) { }
    while (GBA_REG_VCOUNT < 160) { }
}

uint16_t gba_keys(void) { return (uint16_t)(~GBA_REG_KEYINPUT & 0x03FFu); }

void gba_camera_follow(int* camera_x, int* camera_y, int target_x, int target_y,
        int target_width, int target_height, unsigned world_width, unsigned world_height) {
    int64_t max_x, max_y, x, y;
    if (!camera_x || !camera_y) return;
    max_x = world_width > GBA_WIDTH ? (int64_t)world_width - GBA_WIDTH : 0;
    max_y = world_height > GBA_HEIGHT ? (int64_t)world_height - GBA_HEIGHT : 0;
    if (max_x > 0x7FFFFFFFLL) max_x = 0x7FFFFFFFLL;
    if (max_y > 0x7FFFFFFFLL) max_y = 0x7FFFFFFFLL;
    x = (int64_t)target_x + target_width / 2 - GBA_WIDTH / 2;
    y = (int64_t)target_y + target_height / 2 - GBA_HEIGHT / 2;
    if (x < 0) x = 0;
    if (y < 0) y = 0;
    if (x > max_x) x = max_x;
    if (y > max_y) y = max_y;
    *camera_x = (int)x;
    *camera_y = (int)y;
}

void gba_clear(uint16_t color) {
    unsigned i;
    if (!gba_dma3_fill_enabled) {
        volatile uint32_t* framebuffer = (volatile uint32_t*)GBA_VRAM;
        uint32_t fill = (uint32_t)color | ((uint32_t)color << 16);
        for (i = 0; i < (GBA_WIDTH * GBA_HEIGHT) / 2; ++i) framebuffer[i] = fill;
        return;
    }
    gba_clear_fill = (uint32_t)color | ((uint32_t)color << 16);
    GBA_REG_DMA3_CONTROL = 0;
    GBA_REG_DMA3_SOURCE = (uint32_t)(uintptr_t)&gba_clear_fill;
    GBA_REG_DMA3_DESTINATION = (uint32_t)(uintptr_t)GBA_VRAM;
    GBA_REG_DMA3_COUNT = (uint16_t)((GBA_WIDTH * GBA_HEIGHT) / 2);
    GBA_REG_DMA3_CONTROL = 0x8500u;
}

void gba_set_dma3_fill_enabled(bool enabled) { gba_dma3_fill_enabled = enabled; }

void gba_pixel(int x, int y, uint16_t color) {
    if ((unsigned)x < GBA_WIDTH && (unsigned)y < GBA_HEIGHT) GBA_VRAM[y * GBA_WIDTH + x] = color;
}

void gba_rect(int x, int y, int width, int height, uint16_t color) {
    int row, left, top, right, bottom;
    int64_t right_edge, bottom_edge;
    if (width <= 0 || height <= 0 || x >= GBA_WIDTH || y >= GBA_HEIGHT) return;
    right_edge = (int64_t)x + width;
    bottom_edge = (int64_t)y + height;
    left = x < 0 ? 0 : x;
    top = y < 0 ? 0 : y;
    right = right_edge > GBA_WIDTH ? GBA_WIDTH : (int)right_edge;
    bottom = bottom_edge > GBA_HEIGHT ? GBA_HEIGHT : (int)bottom_edge;
    if (right <= left || bottom <= top) return;
    for (row = top; row < bottom; ++row) {
        volatile uint16_t* pixel = GBA_VRAM + row * GBA_WIDTH + left;
        int count = right - left;
        if (gba_dma3_fill_enabled) {
            gba_rect_dma_fill = color;
            GBA_REG_DMA3_CONTROL = 0;
            GBA_REG_DMA3_SOURCE = (uint32_t)(uintptr_t)&gba_rect_dma_fill;
            GBA_REG_DMA3_DESTINATION = (uint32_t)(uintptr_t)pixel;
            GBA_REG_DMA3_COUNT = (uint16_t)count;
            GBA_REG_DMA3_CONTROL = 0x8100u;
        } else {
            int column;
            for (column = 0; column < count; ++column) pixel[column] = color;
        }
    }
}

static unsigned gba_line_outcode(int64_t x, int64_t y) {
    unsigned code = 0;
    if (x < 0) code |= 1u;
    else if (x >= GBA_WIDTH) code |= 2u;
    if (y < 0) code |= 4u;
    else if (y >= GBA_HEIGHT) code |= 8u;
    return code;
}

/* The ratio is in [0,1], but its product can exceed signed 32-bit range. */
static int64_t gba_line_mul_div(int64_t value, int64_t numerator, int64_t denominator) {
    bool negative;
    uint64_t magnitude, fraction, divisor, result;
    if (!denominator || !numerator || !value) return 0;
    negative = (value < 0) ^ (numerator < 0) ^ (denominator < 0);
    magnitude = value < 0 ? (uint64_t)(-(value + 1)) + 1u : (uint64_t)value;
    fraction = numerator < 0 ? (uint64_t)(-(numerator + 1)) + 1u : (uint64_t)numerator;
    divisor = denominator < 0 ? (uint64_t)(-(denominator + 1)) + 1u : (uint64_t)denominator;
    result = (magnitude * fraction) / divisor;
    return negative ? -(int64_t)result : (int64_t)result;
}

void gba_line(int x0, int y0, int x1, int y1, uint16_t color) {
    int64_t left = x0, top = y0, right = x1, bottom = y1;
    unsigned attempts;
    for (attempts = 0; attempts < 8u; ++attempts) {
        unsigned first = gba_line_outcode(left, top);
        unsigned second = gba_line_outcode(right, bottom);
        unsigned outside;
        int64_t dx, dy;
        if (!(first | second)) break;
        if (first & second) return;
        outside = first ? first : second;
        dx = right - left;
        dy = bottom - top;
        if (outside & 4u) {
            if (!dy) return;
            if (first) { left += gba_line_mul_div(dx, -top, dy); top = 0; }
            else { right = left + gba_line_mul_div(dx, -top, dy); bottom = 0; }
        } else if (outside & 8u) {
            if (!dy) return;
            if (first) { left += gba_line_mul_div(dx, (GBA_HEIGHT - 1) - top, dy); top = GBA_HEIGHT - 1; }
            else { right = left + gba_line_mul_div(dx, (GBA_HEIGHT - 1) - top, dy); bottom = GBA_HEIGHT - 1; }
        } else if (outside & 2u) {
            if (!dx) return;
            if (first) { top += gba_line_mul_div(dy, (GBA_WIDTH - 1) - left, dx); left = GBA_WIDTH - 1; }
            else { bottom = top + gba_line_mul_div(dy, (GBA_WIDTH - 1) - left, dx); right = GBA_WIDTH - 1; }
        } else {
            if (!dx) return;
            if (first) { top += gba_line_mul_div(dy, -left, dx); left = 0; }
            else { bottom = top + gba_line_mul_div(dy, -left, dx); right = 0; }
        }
    }
    if (attempts == 8u || gba_line_outcode(left, top) || gba_line_outcode(right, bottom)) return;
    int64_t dx = right >= left ? right - left : left - right;
    int64_t sx = left < right ? 1 : -1;
    int64_t dy = bottom >= top ? top - bottom : bottom - top;
    int64_t sy = top < bottom ? 1 : -1;
    int64_t error = dx + dy;
    for (;;) {
        int64_t twice;
        gba_pixel((int)left, (int)top, color);
        if (left == right && top == bottom) break;
        twice = error * 2;
        if (twice >= dy) { error += dy; left += sx; }
        if (twice <= dx) { error += dx; top += sy; }
    }
}

void gba_delay(unsigned frames) { while (frames--) gba_wait_vblank(); }

static const unsigned char GBA_FONT[36][5] = {
    {0x7E,0x11,0x11,0x11,0x7E},{0x7F,0x49,0x49,0x49,0x36},{0x3E,0x41,0x41,0x41,0x22},
    {0x7F,0x41,0x41,0x22,0x1C},{0x7F,0x49,0x49,0x49,0x41},{0x7F,0x09,0x09,0x09,0x01},
    {0x3E,0x41,0x49,0x49,0x7A},{0x7F,0x08,0x08,0x08,0x7F},{0x00,0x41,0x7F,0x41,0x00},
    {0x20,0x40,0x41,0x3F,0x01},{0x7F,0x08,0x14,0x22,0x41},{0x7F,0x40,0x40,0x40,0x40},
    {0x7F,0x02,0x0C,0x02,0x7F},{0x7F,0x04,0x08,0x10,0x7F},{0x3E,0x41,0x41,0x41,0x3E},
    {0x7F,0x09,0x09,0x09,0x06},{0x3E,0x41,0x51,0x21,0x5E},{0x7F,0x09,0x19,0x29,0x46},
    {0x46,0x49,0x49,0x49,0x31},{0x01,0x01,0x7F,0x01,0x01},{0x3F,0x40,0x40,0x40,0x3F},
    {0x1F,0x20,0x40,0x20,0x1F},{0x3F,0x40,0x38,0x40,0x3F},{0x63,0x14,0x08,0x14,0x63},
    {0x07,0x08,0x70,0x08,0x07},{0x61,0x51,0x49,0x45,0x43},
    {0x3E,0x51,0x49,0x45,0x3E},{0x00,0x42,0x7F,0x40,0x00},{0x42,0x61,0x51,0x49,0x46},
    {0x21,0x41,0x45,0x4B,0x31},{0x18,0x14,0x12,0x7F,0x10},{0x27,0x45,0x45,0x45,0x39},
    {0x3C,0x4A,0x49,0x49,0x30},{0x01,0x71,0x09,0x05,0x03},{0x36,0x49,0x49,0x49,0x36},
    {0x06,0x49,0x49,0x29,0x1E}
};

static void gba_text_rect(int64_t x, int64_t y, int width, int height, uint16_t color) {
    int64_t right = x + width, bottom = y + height;
    int left_clip = x < 0 ? 0 : x >= GBA_WIDTH ? GBA_WIDTH : (int)x;
    int top_clip = y < 0 ? 0 : y >= GBA_HEIGHT ? GBA_HEIGHT : (int)y;
    int right_clip = right < 0 ? 0 : right >= GBA_WIDTH ? GBA_WIDTH : (int)right;
    int bottom_clip = bottom < 0 ? 0 : bottom >= GBA_HEIGHT ? GBA_HEIGHT : (int)bottom;
    if (left_clip < GBA_WIDTH && top_clip < GBA_HEIGHT && right_clip > left_clip && bottom_clip > top_clip)
        gba_rect(left_clip, top_clip, right_clip - left_clip, bottom_clip - top_clip, color);
}

void gba_text(int x, int y, const char* text, uint16_t color, unsigned scale) {
    int64_t cursor = x, top = y;
    if (!scale) scale = 1;
    if (!text) return;
    /* Larger glyphs cannot fit the 160-pixel display and made coordinate arithmetic wrap. */
    if (scale > GBA_HEIGHT / 7u) scale = GBA_HEIGHT / 7u;
    while (*text) {
        unsigned char ch = (unsigned char)*text++;
        int glyph = -1, col, row;
        if (cursor >= GBA_WIDTH) break;
        if (ch >= 'a' && ch <= 'z') ch = (unsigned char)(ch - 'a' + 'A');
        if (ch >= 'A' && ch <= 'Z') glyph = ch - 'A';
        else if (ch >= '0' && ch <= '9') glyph = 26 + ch - '0';
        if (ch == ' ') { cursor += 4 * (int64_t)scale; continue; }
        if (glyph >= 0) {
            if (scale == 1) {
                for (col = 0; col < 5; ++col) {
                    unsigned char bits = GBA_FONT[glyph][col];
                    for (row = 0; row < 7; ++row, bits >>= 1) {
                        int64_t px, py;
                        if (!(bits & 1u)) continue;
                        px = cursor + col;
                        py = top + row;
                        if (px >= 0 && px < GBA_WIDTH && py >= 0 && py < GBA_HEIGHT)
                            GBA_VRAM[(int)py * GBA_WIDTH + (int)px] = color;
                    }
                }
            } else {
                int dx, dy;
                for (col = 0; col < 5; ++col)
                    for (row = 0; row < 7; ++row)
                        if (GBA_FONT[glyph][col] & (1u << row))
                            for (dx = 0; dx < (int)scale; ++dx)
                                for (dy = 0; dy < (int)scale; ++dy) {
                                    int64_t px = cursor + (int64_t)col * scale + dx;
                                    int64_t py = top + (int64_t)row * scale + dy;
                                    if (px >= 0 && px < GBA_WIDTH && py >= 0 && py < GBA_HEIGHT)
                                        GBA_VRAM[(int)py * GBA_WIDTH + (int)px] = color;
                                }
            }
        } else if (ch == '.') gba_text_rect(cursor + scale, top + 6 * (int64_t)scale, scale, scale, color);
        else if (ch == '-') gba_text_rect(cursor + scale, top + 3 * (int64_t)scale, 3 * (int)scale, scale, color);
        else if (ch == ':') { gba_text_rect(cursor + scale, top + scale, scale, scale, color); gba_text_rect(cursor + scale, top + 5 * (int64_t)scale, scale, scale, color); }
        else if (ch == '!') { gba_text_rect(cursor + 2 * (int64_t)scale, top, scale, 5 * (int)scale, color); gba_text_rect(cursor + 2 * (int64_t)scale, top + 6 * (int64_t)scale, scale, scale, color); }
        cursor += 6 * (int64_t)scale;
    }
}

/* Small, input-aware UI primitives for games, launchers, menus and other apps. */
static uint16_t ui_current_keys;
static uint16_t ui_previous_keys;
static uint16_t ui_pressed_keys;

void gba_ui_begin_frame(void) {
    ui_previous_keys = ui_current_keys;
    ui_current_keys = gba_keys();
    ui_pressed_keys = (uint16_t)(ui_current_keys & (uint16_t)~ui_previous_keys);
}

uint16_t gba_ui_current_keys(void) { return ui_current_keys; }
uint16_t gba_ui_pressed_keys(void) { return ui_pressed_keys; }

int gba_ui_navigate(int selected, int item_count) {
    if (item_count <= 0) return -1;
    if (selected < 0 || selected >= item_count) selected = 0;
    if (ui_pressed_keys & GBA_KEY_UP) selected = selected == 0 ? item_count - 1 : selected - 1;
    else if (ui_pressed_keys & GBA_KEY_DOWN) selected = selected + 1 == item_count ? 0 : selected + 1;
    return selected;
}

int gba_ui_window(int x, int y, int width, int height, const char* title) {
    const uint16_t outer = GBA_RGB(3, 5, 11);
    if (width < 12 || height < 14 || x < 0 || y < 0 || x >= GBA_WIDTH || y >= GBA_HEIGHT
            || width > GBA_WIDTH - x || height > GBA_HEIGHT - y) return 0;
    gba_rect(x, y, width, 1, outer);
    gba_rect(x, y + height - 1, width, 1, outer);
    gba_rect(x + 1, y + 11, width - 2, 1, GBA_RGB(11, 23, 29));
    if (title) gba_text(x + 5, y + 3, title, GBA_RGB(26, 31, 25), 1);
    return 1;
}

void gba_ui_label(int x, int y, const char* text, uint16_t color, unsigned scale) {
    if (text) gba_text(x, y, text, color, scale);
}

int gba_ui_button(int x, int y, int width, int height, const char* label, int focused) {
    uint16_t edge = focused ? GBA_RGB(21, 31, 19) : GBA_RGB(11, 15, 22);
    int text_x, text_y;
    if (width < 8 || height < 8 || x < 0 || y < 0 || x >= GBA_WIDTH || y >= GBA_HEIGHT
            || width > GBA_WIDTH - x || height > GBA_HEIGHT - y) return 0;
    gba_rect(x, y, width, 1, edge);
    gba_rect(x, y + height - 1, width, 1, edge);
    if (label) {
        text_x = x + 4;
        text_y = y + (height - 7) / 2;
        gba_text(text_x, text_y, label, focused ? GBA_RGB(31, 31, 23) : GBA_RGB(24, 27, 24), 1);
    }
    if (!focused) return 0;
    return (ui_pressed_keys & GBA_KEY_A) ? 1 : 0;
}

int gba_ui_checkbox(int x, int y, const char* label, int checked, int focused) {
    const uint16_t edge = focused ? GBA_RGB(21, 31, 19) : GBA_RGB(12, 16, 23);
    if (x < 0 || y < 0 || x > GBA_WIDTH - 9 || y > GBA_HEIGHT - 9) return checked != 0;
    gba_rect(x, y, 9, 1, edge);
    gba_rect(x, y + 8, 9, 1, edge);
    gba_rect(x, y + 1, 1, 7, edge);
    gba_rect(x + 8, y + 1, 1, 7, edge);
    if (checked) {
        gba_line(x + 2, y + 4, x + 4, y + 6, GBA_RGB(31, 31, 23));
        gba_line(x + 4, y + 6, x + 7, y + 2, GBA_RGB(31, 31, 23));
    }
    if (label) gba_text(x + 13, y + 1, label, focused ? GBA_RGB(31, 31, 23) : GBA_RGB(23, 25, 22), 1);
    return checked != 0 ^ (focused && (ui_pressed_keys & GBA_KEY_A) != 0);
}

void gba_ui_separator(int x, int y, int width) {
    int64_t end;
    int left, right;
    if (width <= 0 || y < 0 || y >= GBA_HEIGHT) return;
    end = (int64_t)x + width;
    if (end <= 0 || x >= GBA_WIDTH) return;
    left = x < 0 ? 0 : x;
    right = end > GBA_WIDTH ? GBA_WIDTH : (int)end;
    if (right > left) gba_line(left, y, right - 1, y, GBA_RGB(11, 15, 22));
}

void gba_ui_progress_bar(int x, int y, int width, int height, int value, int maximum) {
    int inner_width, fill_width;
    if (width < 4 || height < 4 || x < 0 || y < 0 || x >= GBA_WIDTH || y >= GBA_HEIGHT
            || width > GBA_WIDTH - x || height > GBA_HEIGHT - y) return;
    gba_rect(x, y, width, height, GBA_RGB(12, 16, 23));
    gba_rect(x + 1, y + 1, width - 2, height - 2, GBA_RGB(3, 6, 12));
    inner_width = width - 4;
    if (maximum <= 0 || value <= 0) fill_width = 0;
    else if (value >= maximum) fill_width = inner_width;
    else fill_width = (int)(((int64_t)value * inner_width) / maximum);
    if (fill_width > 0) gba_rect(x + 2, y + 2, fill_width, height - 4, GBA_RGB(12, 27, 18));
}

/* Cooperative per-frame tasks share the main stack and are never preempted. */
struct GbaTask {
    GbaTaskCallback callback;
    void* context;
    uint32_t generation;
    uint32_t first_frame;
    int state;
};
static struct GbaTask gba_tasks[GBA_TASK_LIMIT];
static uint32_t gba_task_frame;
static bool gba_task_updating;

int gba_task_spawn(GbaTaskCallback callback, void* context) {
    if (!callback) return -1;
    for (unsigned i = 0; i < GBA_TASK_LIMIT; ++i) {
        struct GbaTask* task = &gba_tasks[i];
        if (task->state != GBA_TASK_UNUSED) continue;
        ++task->generation;
        if (!task->generation) ++task->generation;
        task->callback = callback;
        task->context = context;
        task->first_frame = gba_task_frame + (gba_task_updating ? 1u : 0u);
        task->state = GBA_TASK_RUNNING;
        return (int)i;
    }
    return -1;
}

bool gba_task_pause(unsigned task_id) {
    if (task_id >= GBA_TASK_LIMIT || gba_tasks[task_id].state != GBA_TASK_RUNNING) return false;
    gba_tasks[task_id].state = GBA_TASK_PAUSED;
    return true;
}

bool gba_task_resume(unsigned task_id) {
    if (task_id >= GBA_TASK_LIMIT || gba_tasks[task_id].state != GBA_TASK_PAUSED) return false;
    gba_tasks[task_id].first_frame = gba_task_frame + (gba_task_updating ? 1u : 0u);
    gba_tasks[task_id].state = GBA_TASK_RUNNING;
    return true;
}

bool gba_task_terminate(unsigned task_id) {
    if (task_id >= GBA_TASK_LIMIT || (gba_tasks[task_id].state != GBA_TASK_RUNNING
            && gba_tasks[task_id].state != GBA_TASK_PAUSED)) return false;
    gba_tasks[task_id].state = GBA_TASK_FINISHED;
    return true;
}

bool gba_task_destroy(unsigned task_id) {
    if (task_id >= GBA_TASK_LIMIT || gba_tasks[task_id].state == GBA_TASK_UNUSED) return false;
    gba_tasks[task_id].callback = (GbaTaskCallback)0;
    gba_tasks[task_id].context = (void*)0;
    gba_tasks[task_id].state = GBA_TASK_UNUSED;
    return true;
}

int gba_task_state(unsigned task_id) {
    if (task_id >= GBA_TASK_LIMIT || gba_tasks[task_id].state == GBA_TASK_UNUSED) return -1;
    return gba_tasks[task_id].state;
}

void gba_tasks_update(void) {
    if (gba_task_updating) return;
    ++gba_task_frame;
    if (!gba_task_frame) {
        gba_task_frame = 1u;
        for (unsigned i = 0; i < GBA_TASK_LIMIT; ++i)
            if (gba_tasks[i].state != GBA_TASK_UNUSED) gba_tasks[i].first_frame = 1u;
    }
    gba_task_updating = true;
    for (unsigned i = 0; i < GBA_TASK_LIMIT; ++i) {
        struct GbaTask* task = &gba_tasks[i];
        uint32_t generation;
        bool keep_running;
        if (task->state != GBA_TASK_RUNNING || task->first_frame > gba_task_frame) continue;
        generation = task->generation;
        keep_running = task->callback(task->context);
        if (task->generation == generation && task->state == GBA_TASK_RUNNING && !keep_running)
            task->state = GBA_TASK_FINISHED;
    }
    gba_task_updating = false;
}

/* Four immediate-mode windows can be composed without reserving a second 75 KiB framebuffer. */
#define GBA_WINDOW_TITLE_BYTES 24u
struct GbaWindow {
    GbaWindowDrawCallback draw;
    void* context;
    int id;
    int x, y, width, height;
    bool active, minimized;
    char title[GBA_WINDOW_TITLE_BYTES];
};
static struct GbaWindow gba_windows[GBA_WINDOW_LIMIT];
static uint8_t gba_window_z_order[GBA_WINDOW_LIMIT];
static unsigned gba_window_count_value;
static uint32_t gba_window_next_id = 1u;
static int gba_window_focused_id = -1;
static bool gba_window_rendering;

static int gba_window_find_slot(int window_id) {
    if (window_id <= 0) return -1;
    for (unsigned i = 0; i < GBA_WINDOW_LIMIT; ++i)
        if (gba_windows[i].active && gba_windows[i].id == window_id) return (int)i;
    return -1;
}

static int gba_window_generate_id(void) {
    for (unsigned attempts = 0; attempts <= GBA_WINDOW_LIMIT; ++attempts) {
        uint32_t candidate = gba_window_next_id & 0x7FFFFFFFu;
        if (!candidate) candidate = 1u;
        gba_window_next_id = candidate == 0x7FFFFFFFu ? 1u : candidate + 1u;
        if (gba_window_find_slot((int)candidate) < 0) return (int)candidate;
    }
    return -1;
}

static bool gba_window_focus_slot(int slot) {
    int position = -1;
    if (slot < 0 || slot >= (int)GBA_WINDOW_LIMIT || !gba_windows[slot].active) return false;
    gba_windows[slot].minimized = false;
    for (unsigned i = 0; i < gba_window_count_value; ++i)
        if (gba_window_z_order[i] == (uint8_t)slot) { position = (int)i; break; }
    if (position < 0) return false;
    while ((unsigned)position + 1u < gba_window_count_value) {
        gba_window_z_order[position] = gba_window_z_order[position + 1];
        ++position;
    }
    gba_window_z_order[gba_window_count_value - 1u] = (uint8_t)slot;
    gba_window_focused_id = gba_windows[slot].id;
    return true;
}

static void gba_window_focus_top_visible(void) {
    for (unsigned i = gba_window_count_value; i > 0; --i) {
        unsigned slot = gba_window_z_order[i - 1u];
        if (gba_windows[slot].active && !gba_windows[slot].minimized) {
            gba_window_focus_slot((int)slot);
            return;
        }
    }
    gba_window_focused_id = -1;
}

int gba_window_open(const char* title, int x, int y, int width, int height,
        GbaWindowDrawCallback draw, void* context) {
    int slot = -1, id;
    if (gba_window_count_value >= GBA_WINDOW_LIMIT || width < GBA_WINDOW_MIN_WIDTH
            || height < GBA_WINDOW_MIN_HEIGHT) return -1;
    if (width > GBA_WIDTH) width = GBA_WIDTH;
    if (height > GBA_HEIGHT) height = GBA_HEIGHT;
    if (x < 0) x = 0;
    if (y < 0) y = 0;
    if (x > GBA_WIDTH - width) x = GBA_WIDTH - width;
    if (y > GBA_HEIGHT - height) y = GBA_HEIGHT - height;
    for (unsigned i = 0; i < GBA_WINDOW_LIMIT; ++i)
        if (!gba_windows[i].active) { slot = (int)i; break; }
    id = gba_window_generate_id();
    if (slot < 0 || id < 0) return -1;
    struct GbaWindow* window = &gba_windows[slot];
    window->draw = draw;
    window->context = context;
    window->id = id;
    window->x = x; window->y = y; window->width = width; window->height = height;
    window->active = true; window->minimized = false;
    unsigned title_length = 0;
    if (title) while (title[title_length] && title_length + 1u < GBA_WINDOW_TITLE_BYTES) {
        window->title[title_length] = title[title_length];
        ++title_length;
    }
    window->title[title_length] = '\0';
    gba_window_z_order[gba_window_count_value++] = (uint8_t)slot;
    gba_window_focused_id = id;
    return id;
}

bool gba_window_close(int window_id) {
    int slot = gba_window_find_slot(window_id);
    if (slot < 0) return false;
    unsigned position = 0;
    while (position < gba_window_count_value && gba_window_z_order[position] != (uint8_t)slot) ++position;
    if (position == gba_window_count_value) return false;
    for (unsigned i = position; i + 1u < gba_window_count_value; ++i)
        gba_window_z_order[i] = gba_window_z_order[i + 1u];
    --gba_window_count_value;
    gba_windows[slot].active = false;
    gba_windows[slot].minimized = false;
    gba_windows[slot].id = 0;
    gba_windows[slot].draw = (GbaWindowDrawCallback)0;
    gba_windows[slot].context = (void*)0;
    gba_windows[slot].title[0] = '\0';
    if (gba_window_focused_id == window_id) gba_window_focus_top_visible();
    return true;
}

bool gba_window_focus(int window_id) { return gba_window_focus_slot(gba_window_find_slot(window_id)); }

bool gba_window_cycle_focus(int direction) {
    int position = -1, step;
    if (!direction || !gba_window_count_value) return false;
    step = direction > 0 ? 1 : -1;
    for (unsigned i = 0; i < gba_window_count_value; ++i)
        if (gba_windows[gba_window_z_order[i]].id == gba_window_focused_id) { position = (int)i; break; }
    if (position < 0) position = step > 0 ? -1 : (int)gba_window_count_value;
    for (unsigned i = 0; i < gba_window_count_value; ++i) {
        position += step;
        if (position < 0) position = (int)gba_window_count_value - 1;
        else if (position >= (int)gba_window_count_value) position = 0;
        int slot = gba_window_z_order[position];
        if (gba_windows[slot].active && !gba_windows[slot].minimized)
            return gba_window_focus_slot(slot);
    }
    return false;
}

bool gba_window_set_minimized(int window_id, bool minimized) {
    int slot = gba_window_find_slot(window_id);
    if (slot < 0) return false;
    if (gba_windows[slot].minimized == minimized) return true;
    gba_windows[slot].minimized = minimized;
    if (minimized && gba_window_focused_id == window_id) gba_window_focus_top_visible();
    else if (!minimized) gba_window_focus_slot(slot);
    return true;
}

int gba_window_is_minimized(int window_id) {
    int slot = gba_window_find_slot(window_id);
    return slot < 0 ? -1 : (gba_windows[slot].minimized ? 1 : 0);
}

bool gba_window_move(int window_id, int delta_x, int delta_y) {
    int slot = gba_window_find_slot(window_id);
    int64_t x, y;
    if (slot < 0) return false;
    x = (int64_t)gba_windows[slot].x + delta_x;
    y = (int64_t)gba_windows[slot].y + delta_y;
    if (x < 0) x = 0;
    if (y < 0) y = 0;
    if (x > GBA_WIDTH - gba_windows[slot].width) x = GBA_WIDTH - gba_windows[slot].width;
    if (y > GBA_HEIGHT - gba_windows[slot].height) y = GBA_HEIGHT - gba_windows[slot].height;
    gba_windows[slot].x = (int)x;
    gba_windows[slot].y = (int)y;
    return true;
}

bool gba_window_resize(int window_id, int width, int height) {
    int slot = gba_window_find_slot(window_id);
    if (slot < 0 || width < GBA_WINDOW_MIN_WIDTH || height < GBA_WINDOW_MIN_HEIGHT) return false;
    if (width > GBA_WIDTH) width = GBA_WIDTH;
    if (height > GBA_HEIGHT) height = GBA_HEIGHT;
    gba_windows[slot].width = width;
    gba_windows[slot].height = height;
    if (gba_windows[slot].x > GBA_WIDTH - width) gba_windows[slot].x = GBA_WIDTH - width;
    if (gba_windows[slot].y > GBA_HEIGHT - height) gba_windows[slot].y = GBA_HEIGHT - height;
    return true;
}

bool gba_window_get_bounds(int window_id, int* x, int* y, int* width, int* height) {
    int slot = gba_window_find_slot(window_id);
    if (slot < 0) return false;
    if (x) *x = gba_windows[slot].x;
    if (y) *y = gba_windows[slot].y;
    if (width) *width = gba_windows[slot].width;
    if (height) *height = gba_windows[slot].height;
    return true;
}

int gba_window_focused(void) { return gba_window_focused_id; }

unsigned gba_window_count(void) { return gba_window_count_value; }

unsigned gba_window_visible_count(void) {
    unsigned visible = 0;
    for (unsigned i = 0; i < gba_window_count_value; ++i) {
        unsigned slot = gba_window_z_order[i];
        if (gba_windows[slot].active && !gba_windows[slot].minimized) ++visible;
    }
    return visible;
}

void gba_window_render(uint16_t desktop_color) {
    struct GbaWindow snapshot[GBA_WINDOW_LIMIT];
    uint8_t order[GBA_WINDOW_LIMIT];
    unsigned count;
    int focused;
    if (gba_window_rendering) return;
    gba_window_rendering = true;
    count = gba_window_count_value;
    focused = gba_window_focused_id;
    memcpy(snapshot, gba_windows, sizeof(snapshot));
    memcpy(order, gba_window_z_order, sizeof(order));
    gba_clear(desktop_color);
    for (unsigned i = 0; i < count; ++i) {
        const struct GbaWindow* window = &snapshot[order[i]];
        bool is_focused = window->id == focused;
        uint16_t border = is_focused ? GBA_RGB(21, 31, 19) : GBA_RGB(10, 15, 21);
        uint16_t title_bar = is_focused ? GBA_RGB(9, 22, 27) : GBA_RGB(8, 12, 18);
        if (!window->active || window->minimized) continue;
        gba_rect(window->x, window->y, window->width, window->height, GBA_RGB(4, 6, 10));
        gba_rect(window->x + 1, window->y + 1, window->width - 2, window->height - 2, GBA_RGB(6, 8, 13));
        gba_rect(window->x + 1, window->y + 1, window->width - 2, 10, title_bar);
        gba_rect(window->x, window->y, window->width, 1, border);
        gba_rect(window->x, window->y + window->height - 1, window->width, 1, border);
        gba_rect(window->x, window->y, 1, window->height, border);
        gba_rect(window->x + window->width - 1, window->y, 1, window->height, border);
        if (window->title[0]) gba_text(window->x + 5, window->y + 3, window->title, GBA_RGB(26, 31, 25), 1);
        if (window->draw) window->draw(window->id, window->x + 3, window->y + 14,
                window->width - 6, window->height - 16, is_focused, window->context);
    }
    gba_window_rendering = false;
}

void gba_blit(int x, int y, int width, int height, const uint16_t* pixels) {
    int64_t left, top, right, bottom;
    uint64_t source_pixels;
    if (!pixels || width <= 0 || height <= 0) return;
    source_pixels = (uint64_t)(unsigned)width * (uint64_t)(unsigned)height;
    if (source_pixels > 0x7FFFFFFFu
            || source_pixels > (uint64_t)(uintptr_t)~(uintptr_t)0 / sizeof(*pixels)) return;
    left = x < 0 ? 0 : x;
    top = y < 0 ? 0 : y;
    right = (int64_t)x + width;
    bottom = (int64_t)y + height;
    if (right > GBA_WIDTH) right = GBA_WIDTH;
    if (bottom > GBA_HEIGHT) bottom = GBA_HEIGHT;
    if (right <= left || bottom <= top) return;
    for (int64_t row = top; row < bottom; ++row) {
        size_t source_row = (size_t)(row - y) * (size_t)width;
        for (int64_t col = left; col < right; ++col) {
            size_t source_index = source_row + (size_t)(col - x);
            uint16_t color = pixels[source_index];
            if (color) GBA_VRAM[(int)row * GBA_WIDTH + (int)col] = color;
        }
    }
}

static unsigned int random_state = 0xC0FFEEu;
void srand(unsigned int seed) { random_state = seed ? seed : 1u; }
int rand(void) { random_state = random_state * 1103515245u + 12345u; return (int)((random_state >> 16) & 0x7FFFu); }
int abs(int value) { return value < 0 ? -value : value; }
long labs(long value) { return value < 0 ? -value : value; }

#ifndef GBA_RUNTIME_HOST_TEST
#define GBA_HEAP_BASE 0x02030000u
#endif
#define GBA_HEAP_SIZE 0x0000FBF8u
struct GameAllocation {
    size_t size;
    struct GameAllocation* next;
    uint32_t magic;
    uint32_t is_free;
};
#define GAME_ALLOCATION_MAGIC 0x47424C4Bu
#define GAME_HEAP_ALIGNMENT 8u
static struct GameAllocation* game_heap_first;

static size_t game_heap_align(size_t size) {
    return (size + (GAME_HEAP_ALIGNMENT - 1u)) & ~(GAME_HEAP_ALIGNMENT - 1u);
}

static void game_heap_initialize(void) {
    if (game_heap_first) return;
    game_heap_first = (struct GameAllocation*)GBA_HEAP_BASE;
    game_heap_first->size = GBA_HEAP_SIZE - sizeof(struct GameAllocation);
    game_heap_first->next = (struct GameAllocation*)0;
    game_heap_first->magic = GAME_ALLOCATION_MAGIC;
    game_heap_first->is_free = 1;
}

static int game_heap_is_valid_allocation(const void* pointer, struct GameAllocation** output) {
    uintptr_t address = (uintptr_t)pointer;
    uintptr_t heap_start = GBA_HEAP_BASE;
    uintptr_t heap_end = GBA_HEAP_BASE + GBA_HEAP_SIZE;
    struct GameAllocation* block;
    if (!pointer || address < heap_start + sizeof(struct GameAllocation)
            || address >= heap_end || (address & (GAME_HEAP_ALIGNMENT - 1u))) return 0;
    block = (struct GameAllocation*)(address - sizeof(struct GameAllocation));
    if (block->magic != GAME_ALLOCATION_MAGIC || block->is_free || block->size > GBA_HEAP_SIZE
            || (uintptr_t)(block + 1) + block->size > heap_end) return 0;
    if (output) *output = block;
    return 1;
}

static void game_heap_split(struct GameAllocation* block, size_t size) {
    size_t remainder;
    struct GameAllocation* tail;
    if (block->size < size || block->size - size < sizeof(struct GameAllocation) + GAME_HEAP_ALIGNMENT) return;
    remainder = block->size - size - sizeof(struct GameAllocation);
    tail = (struct GameAllocation*)((unsigned char*)(block + 1) + size);
    tail->size = remainder;
    tail->next = block->next;
    tail->magic = GAME_ALLOCATION_MAGIC;
    tail->is_free = 1;
    block->size = size;
    block->next = tail;
}

static void game_heap_merge_free_blocks(void) {
    struct GameAllocation* block;
    game_heap_initialize();
    block = game_heap_first;
    while (block && block->next) {
        struct GameAllocation* next = block->next;
        if (block->is_free && next->is_free
                && (unsigned char*)(block + 1) + block->size == (unsigned char*)next) {
            block->size += sizeof(struct GameAllocation) + next->size;
            block->next = next->next;
            next->magic = 0;
        } else block = next;
    }
}

void* malloc(size_t size) {
    struct GameAllocation* block;
    size_t aligned;
    if (!size || size > GBA_HEAP_SIZE - sizeof(struct GameAllocation) - (GAME_HEAP_ALIGNMENT - 1u)) return (void*)0;
    aligned = game_heap_align(size);
    game_heap_initialize();
    for (block = game_heap_first; block; block = block->next) {
        if (!block->is_free || block->size < aligned) continue;
        game_heap_split(block, aligned);
        block->is_free = 0;
        return (void*)(block + 1);
    }
    return (void*)0;
}

void free(void* pointer) {
    struct GameAllocation* block;
    if (!pointer || !game_heap_is_valid_allocation(pointer, &block)) return;
    block->is_free = 1;
    game_heap_merge_free_blocks();
}

size_t gba_heap_capacity(void) { return GBA_HEAP_SIZE - sizeof(struct GameAllocation); }

size_t gba_heap_free(void) {
    struct GameAllocation* block;
    size_t total = 0;
    game_heap_initialize();
    for (block = game_heap_first; block; block = block->next) if (block->is_free) total += block->size;
    return total;
}

size_t gba_heap_largest_free(void) {
    struct GameAllocation* block;
    size_t largest = 0;
    game_heap_initialize();
    for (block = game_heap_first; block; block = block->next)
        if (block->is_free && block->size > largest) largest = block->size;
    return largest;
}

void* calloc(size_t count, size_t size) {
    size_t total = count * size;
    unsigned char* value;
    size_t i;
    if (count && total / count != size) return (void*)0;
    value = (unsigned char*)malloc(total);
    if (!value) return (void*)0;
    for (i = 0; i < total; ++i) value[i] = 0;
    return value;
}
void* realloc(void* pointer, size_t size) {
    struct GameAllocation* oldBlock;
    size_t aligned;
    void* replacement;
    size_t copySize, i;
    unsigned char* out;
    const unsigned char* in;
    if (!pointer) return malloc(size);
    if (!size) { free(pointer); return (void*)0; }
    if (!game_heap_is_valid_allocation(pointer, &oldBlock)
            || size > GBA_HEAP_SIZE - sizeof(struct GameAllocation) - (GAME_HEAP_ALIGNMENT - 1u)) return (void*)0;
    aligned = game_heap_align(size);
    if (oldBlock->size >= aligned) {
        game_heap_split(oldBlock, aligned);
        game_heap_merge_free_blocks();
        return pointer;
    }
    if (oldBlock->next && oldBlock->next->is_free
            && (unsigned char*)(oldBlock + 1) + oldBlock->size == (unsigned char*)oldBlock->next
            && oldBlock->size + sizeof(struct GameAllocation) + oldBlock->next->size >= aligned) {
        struct GameAllocation* next = oldBlock->next;
        oldBlock->size += sizeof(struct GameAllocation) + next->size;
        oldBlock->next = next->next;
        next->magic = 0;
        game_heap_split(oldBlock, aligned);
        return pointer;
    }
    replacement = malloc(size);
    if (!replacement) return (void*)0;
    copySize = oldBlock->size < size ? oldBlock->size : size;
    out = (unsigned char*)replacement;
    in = (const unsigned char*)pointer;
    for (i = 0; i < copySize; ++i) out[i] = in[i];
    free(pointer);
    return replacement;
}

#ifdef GBA_RUNTIME_HOST_TEST
static volatile uint32_t gba_test_debug_sequence;
static volatile char gba_test_debug_log[1024];
#define GBA_DEBUG_SEQUENCE (&gba_test_debug_sequence)
#define GBA_DEBUG_LOG_BASE ((uintptr_t)gba_test_debug_log)
#else
#define GBA_DEBUG_SEQUENCE ((volatile uint32_t*)0x0203FBFCu)
#define GBA_DEBUG_LOG_BASE 0x0203FC00u
#endif
#define GBA_DEBUG_LOG_SLOTS 16u
#define GBA_DEBUG_LOG_SLOT_BYTES 64u

void gba_debug_log(const char* text) {
    uint32_t sequence;
    volatile uint32_t* committed;
    volatile char* destination;
    unsigned slot, i;
    if (!text) return;
    sequence = *GBA_DEBUG_SEQUENCE + 1u;
    slot = sequence % GBA_DEBUG_LOG_SLOTS;
    committed = (volatile uint32_t*)(GBA_DEBUG_LOG_BASE + slot * GBA_DEBUG_LOG_SLOT_BYTES);
    destination = (volatile char*)((uintptr_t)committed + sizeof(uint32_t));
    *committed = 0;
    for (i = 0; i < GBA_DEBUG_LOG_SLOT_BYTES - sizeof(uint32_t) - 1u && text[i]; ++i) destination[i] = text[i];
    destination[i] = '\0';
    *committed = sequence;
    *GBA_DEBUG_SEQUENCE = sequence;
}

struct GbaFormatWriter {
    char* destination;
    size_t capacity;
    size_t length;
};

static void gba_format_char(struct GbaFormatWriter* writer, char value) {
    if (writer->destination && writer->capacity && writer->length + 1u < writer->capacity)
        writer->destination[writer->length] = value;
    if (writer->length < 0x7FFFFFFFu) ++writer->length;
}

static void gba_format_repeat(struct GbaFormatWriter* writer, char value, int count) {
    if (count <= 0) return;
    if (writer->destination && writer->capacity && writer->length < writer->capacity - 1u) {
        size_t writable = writer->capacity - 1u - writer->length;
        if ((size_t)count < writable) writable = (size_t)count;
        for (size_t i = 0; i < writable; ++i) writer->destination[writer->length + i] = value;
    }
    if ((unsigned)count > 0x7FFFFFFFu - writer->length) writer->length = 0x7FFFFFFFu;
    else writer->length += (unsigned)count;
}

static unsigned gba_format_unsigned(char* output, uint64_t value, unsigned base, bool uppercase) {
    const char* digits = uppercase ? "0123456789ABCDEF" : "0123456789abcdef";
    char reverse[65];
    unsigned count = 0;
    do {
        reverse[count++] = digits[value % base];
        value /= base;
    } while (value && count < sizeof(reverse));
    for (unsigned i = 0; i < count; ++i) output[i] = reverse[count - i - 1u];
    return count;
}

static void gba_format_field(struct GbaFormatWriter* writer, const char* value, unsigned length,
        int width, bool left, char pad) {
    int padding = width > (int)length ? width - (int)length : 0;
    if (!left) gba_format_repeat(writer, pad, padding);
    for (unsigned i = 0; i < length; ++i) gba_format_char(writer, value[i]);
    if (left) gba_format_repeat(writer, ' ', padding);
}

static void gba_format_number(struct GbaFormatWriter* writer, uint64_t number, bool negative,
        unsigned base, bool uppercase, bool alternate, bool left, bool zeroPad,
        int width, int precision, char sign) {
    char digits[65], prefix[3];
    unsigned count = gba_format_unsigned(digits, number, base, uppercase);
    unsigned prefixLength = 0;
    if (number == 0 && precision == 0) count = 0;
    if (negative) prefix[prefixLength++] = '-';
    else if (sign) prefix[prefixLength++] = sign;
    if (alternate) {
        if (number && base == 16) { prefix[prefixLength++] = '0'; prefix[prefixLength++] = uppercase ? 'X' : 'x'; }
        else if (number && base == 2) { prefix[prefixLength++] = '0'; prefix[prefixLength++] = uppercase ? 'B' : 'b'; }
        else if (base == 8 && (!count || digits[0] != '0')) prefix[prefixLength++] = '0';
    }
    int zeros = precision > (int)count ? precision - (int)count : 0;
    int padding = width > (int)(prefixLength + zeros + count) ? width - (int)(prefixLength + zeros + count) : 0;
    if (!left && !(zeroPad && precision < 0)) gba_format_repeat(writer, ' ', padding);
    for (unsigned i = 0; i < prefixLength; ++i) gba_format_char(writer, prefix[i]);
    if (!left && zeroPad && precision < 0) gba_format_repeat(writer, '0', padding);
    gba_format_repeat(writer, '0', zeros);
    for (unsigned i = 0; i < count; ++i) gba_format_char(writer, digits[i]);
    if (left) gba_format_repeat(writer, ' ', padding);
}

int vsnprintf(char* destination, size_t capacity, const char* format, va_list arguments) {
    struct GbaFormatWriter writer = { destination, capacity, 0 };
    if (!format) format = "(null format)";
    while (*format) {
        if (*format != '%') { gba_format_char(&writer, *format++); continue; }
        ++format;
        if (*format == '%') { gba_format_char(&writer, *format++); continue; }
        bool left = false, plus = false, space = false, alternate = false, zeroPad = false;
        for (;;) {
            if (*format == '-') left = true;
            else if (*format == '+') plus = true;
            else if (*format == ' ') space = true;
            else if (*format == '#') alternate = true;
            else if (*format == '0') zeroPad = true;
            else break;
            ++format;
        }
        int width = 0, precision = -1;
        if (*format == '*') {
            width = va_arg(arguments, int);
            ++format;
            if (width < 0) { left = true; width = width == (-0x7FFFFFFF - 1) ? 0x7FFFFFFF : -width; }
        }
        else while (*format >= '0' && *format <= '9') { if (width < 10000) width = width * 10 + (*format - '0'); ++format; }
        if (*format == '.') {
            ++format;
            precision = 0;
            if (*format == '*') { precision = va_arg(arguments, int); ++format; if (precision < 0) precision = -1; }
            else while (*format >= '0' && *format <= '9') { if (precision < 10000) precision = precision * 10 + (*format - '0'); ++format; }
        }
        enum { LEN_DEFAULT, LEN_CHAR, LEN_SHORT, LEN_LONG, LEN_LLONG, LEN_SIZE } length = LEN_DEFAULT;
        if (*format == 'h') { ++format; length = LEN_SHORT; if (*format == 'h') { ++format; length = LEN_CHAR; } }
        else if (*format == 'l') { ++format; length = LEN_LONG; if (*format == 'l') { ++format; length = LEN_LLONG; } }
        else if (*format == 'z' || *format == 't') { ++format; length = LEN_SIZE; }
        char specifier = *format ? *format++ : '\0';
        if (specifier == 's') {
            const char* value = va_arg(arguments, const char*);
            if (!value) value = "(null)";
            unsigned size = 0;
            while (value[size] && (precision < 0 || size < (unsigned)precision)) ++size;
            gba_format_field(&writer, value, size, width, left, ' ');
        } else if (specifier == 'c') {
            char value = (char)va_arg(arguments, int);
            gba_format_field(&writer, &value, 1, width, left, ' ');
        } else if (specifier == 'd' || specifier == 'i') {
            int64_t value;
            if (length == LEN_LLONG) value = va_arg(arguments, long long);
            else if (length == LEN_LONG) value = va_arg(arguments, long);
            else if (length == LEN_SIZE) value = va_arg(arguments, ptrdiff_t);
            else value = va_arg(arguments, int);
            if (length == LEN_CHAR) value = (signed char)value;
            else if (length == LEN_SHORT) value = (short)value;
            bool negative = value < 0;
            uint64_t magnitude = negative ? (uint64_t)(-(value + 1)) + 1u : (uint64_t)value;
            gba_format_number(&writer, magnitude, negative, 10, false, false, left, zeroPad,
                    width, precision, plus ? '+' : (space ? ' ' : 0));
        } else if (specifier == 'u' || specifier == 'o' || specifier == 'x' || specifier == 'X' || specifier == 'b' || specifier == 'B') {
            uint64_t value;
            if (length == LEN_LLONG) value = va_arg(arguments, unsigned long long);
            else if (length == LEN_LONG) value = va_arg(arguments, unsigned long);
            else if (length == LEN_SIZE) value = va_arg(arguments, size_t);
            else if (length == LEN_CHAR || length == LEN_SHORT) value = (unsigned int)va_arg(arguments, int);
            else value = va_arg(arguments, unsigned int);
            if (length == LEN_CHAR) value = (unsigned char)value;
            else if (length == LEN_SHORT) value = (unsigned short)value;
            unsigned base = specifier == 'o' ? 8u : (specifier == 'x' || specifier == 'X') ? 16u : (specifier == 'b' || specifier == 'B') ? 2u : 10u;
            gba_format_number(&writer, value, false, base, specifier == 'X' || specifier == 'B',
                    alternate, left, zeroPad, width, precision, 0);
        } else if (specifier == 'p') {
            uintptr_t value = (uintptr_t)va_arg(arguments, void*);
            gba_format_number(&writer, value, false, 16, false, true, left, zeroPad, width, precision, 0);
        } else {
            gba_format_char(&writer, '%');
            if (specifier) gba_format_char(&writer, specifier);
        }
    }
    if (capacity && destination) destination[writer.length < capacity ? writer.length : capacity - 1u] = '\0';
    return writer.length > 0x7FFFFFFFu ? 0x7FFFFFFF : (int)writer.length;
}

int snprintf(char* destination, size_t capacity, const char* format, ...) {
    va_list arguments;
    int length;
    va_start(arguments, format);
    length = vsnprintf(destination, capacity, format, arguments);
    va_end(arguments);
    return length;
}

static void gba_debug_stdout(const char* output, unsigned length) {
    unsigned cursor = 0;
    bool continuation = false;
    while (cursor < length) {
        char line[60];
        const char* prefix = continuation ? "stdout+ " : "stdout> ";
        unsigned lineLength = 8u;
        bool terminatedByNewline = false;
        memcpy(line, prefix, lineLength);
        while (cursor < length && lineLength < 59u) {
            char value = output[cursor++];
            if (value == '\n') { terminatedByNewline = true; break; }
            if (value == '\r') continue;
            line[lineLength++] = value == '\t' ? ' ' : (unsigned char)value < 0x20u ? '?' : value;
        }
        while (cursor < length && output[cursor] == '\r') cursor++;
        if (cursor < length && output[cursor] == '\n') { cursor++; terminatedByNewline = true; }
        line[lineLength] = '\0';
        gba_debug_log(line);
        continuation = !terminatedByNewline && cursor < length;
    }
}

int vprintf(const char* format, va_list arguments) {
    char output[512];
    int length = vsnprintf(output, sizeof(output), format, arguments);
    unsigned stored = (unsigned)length < sizeof(output) ? (unsigned)length : sizeof(output) - 1u;
    if (stored) gba_debug_stdout(output, stored);
    if ((unsigned)length > stored) gba_debug_log("stdout> [salida recortada a 511 caracteres]");
    return length;
}

int printf(const char* format, ...) {
    va_list arguments;
    int length;
    va_start(arguments, format);
    length = vprintf(format, arguments);
    va_end(arguments);
    return length;
}

int puts(const char* text) { return printf("%s\n", text ? text : "(null)") < 0 ? -1 : 0; }
int putchar(int character) { return printf("%c", character) < 0 ? -1 : character; }

static void gba_debug_append_char(char* output, unsigned* length, char value) {
    if (*length < 58u) output[(*length)++] = value;
}

void gba_debug_value(const char* label, int32_t value) {
    char output[60];
    unsigned length = 0, digits = 0;
    uint32_t magnitude;
    char reversed[11];
    if (label) while (*label) gba_debug_append_char(output, &length, *label++);
    gba_debug_append_char(output, &length, '=');
    magnitude = value < 0 ? (uint32_t)(-(int64_t)value) : (uint32_t)value;
    if (value < 0) gba_debug_append_char(output, &length, '-');
    do { reversed[digits++] = (char)('0' + magnitude % 10u); magnitude /= 10u; } while (magnitude && digits < sizeof(reversed));
    while (digits) gba_debug_append_char(output, &length, reversed[--digits]);
    output[length] = '\0';
    gba_debug_log(output);
}

void* memcpy(void* destination, const void* source, size_t count) {
    unsigned char* out = (unsigned char*)destination;
    const unsigned char* in = (const unsigned char*)source;
    size_t i;
    for (i = 0; i < count; ++i) out[i] = in[i];
    return destination;
}

void* memmove(void* destination, const void* source, size_t count) {
    unsigned char* out = (unsigned char*)destination;
    const unsigned char* in = (const unsigned char*)source;
    if (out < in) return memcpy(destination, source, count);
    while (count) { --count; out[count] = in[count]; }
    return destination;
}

#ifdef GBA_RUNTIME_HOST_TEST
#define GBA_SAVE_MEMORY (gba_test_sram)
#else
#define GBA_SAVE_MEMORY ((volatile uint8_t*)0x0E000000u)
#endif
#define GBA_SAVE_BANK_BYTES 4096u
#define GBA_SAVE_BANK_HEADER 16u
#define GBA_SAVE_SLOT_BYTES (GBA_SAVE_BANK_BYTES * 2u)
#define GBA_SAVE_MAGIC_0 'G'
#define GBA_SAVE_MAGIC_1 'S'
#define GBA_SAVE_MAGIC_2 'V'
#define GBA_SAVE_MAGIC_3 '1'

struct GbaSaveInfo {
    unsigned bank;
    uint32_t sequence;
    size_t length;
    int valid;
};

static uint16_t gba_save_load16(volatile const uint8_t* bytes) {
    return (uint16_t)bytes[0] | ((uint16_t)bytes[1] << 8);
}

static uint32_t gba_save_load32(volatile const uint8_t* bytes) {
    return (uint32_t)bytes[0] | ((uint32_t)bytes[1] << 8)
            | ((uint32_t)bytes[2] << 16) | ((uint32_t)bytes[3] << 24);
}

static void gba_save_store16(volatile uint8_t* bytes, uint16_t value) {
    bytes[0] = (uint8_t)value;
    bytes[1] = (uint8_t)(value >> 8);
}

static void gba_save_store32(volatile uint8_t* bytes, uint32_t value) {
    bytes[0] = (uint8_t)value;
    bytes[1] = (uint8_t)(value >> 8);
    bytes[2] = (uint8_t)(value >> 16);
    bytes[3] = (uint8_t)(value >> 24);
}

static uint32_t gba_save_checksum(const void* data, size_t length) {
    const uint8_t* bytes = (const uint8_t*)data;
    uint32_t checksum = 2166136261u;
    for (size_t i = 0; i < length; ++i) checksum = (checksum ^ bytes[i]) * 16777619u;
    return checksum;
}

static volatile uint8_t* gba_save_bank(unsigned slot, unsigned bank) {
    return GBA_SAVE_MEMORY + (size_t)slot * GBA_SAVE_SLOT_BYTES + (size_t)bank * GBA_SAVE_BANK_BYTES;
}

static int gba_save_validate_bank(unsigned slot, unsigned bank, struct GbaSaveInfo* output) {
    volatile uint8_t* bytes = gba_save_bank(slot, bank);
    size_t length;
    uint32_t checksum = 2166136261u;
    if (bytes[0] != GBA_SAVE_MAGIC_0 || bytes[1] != GBA_SAVE_MAGIC_1
            || bytes[2] != GBA_SAVE_MAGIC_2 || bytes[3] != GBA_SAVE_MAGIC_3 || bytes[4] != 1u) return 0;
    length = gba_save_load16(bytes + 6);
    if (length > GBA_SAVE_DATA_MAX) return 0;
    for (size_t i = 0; i < length; ++i) checksum = (checksum ^ bytes[GBA_SAVE_BANK_HEADER + i]) * 16777619u;
    if (checksum != gba_save_load32(bytes + 12)) return 0;
    output->bank = bank;
    output->sequence = gba_save_load32(bytes + 8);
    output->length = length;
    output->valid = 1;
    return 1;
}

static int gba_save_find(unsigned slot, struct GbaSaveInfo* output) {
    struct GbaSaveInfo first = {0, 0, 0, 0};
    struct GbaSaveInfo second = {1, 0, 0, 0};
    int firstValid, secondValid;
    if (slot >= GBA_SAVE_SLOT_COUNT || output == 0) return 0;
    firstValid = gba_save_validate_bank(slot, 0, &first);
    secondValid = gba_save_validate_bank(slot, 1, &second);
    if (!firstValid && !secondValid) {
        output->valid = 0;
        return 0;
    }
    *output = !firstValid ? second : (!secondValid ? first
            : ((int32_t)(second.sequence - first.sequence) > 0 ? second : first));
    return 1;
}

bool gba_save_exists(unsigned slot) {
    struct GbaSaveInfo info;
    return gba_save_find(slot, &info) != 0;
}

bool gba_save_read(unsigned slot, void* destination, size_t capacity, size_t* outLength) {
    struct GbaSaveInfo info;
    if (outLength) *outLength = 0;
    if (!gba_save_find(slot, &info)) return false;
    if (outLength) *outLength = info.length;
    if (capacity < info.length || (info.length && !destination)) return false;
    volatile const uint8_t* source = gba_save_bank(slot, info.bank) + GBA_SAVE_BANK_HEADER;
    uint8_t* output = (uint8_t*)destination;
    for (size_t i = 0; i < info.length; ++i) output[i] = source[i];
    return true;
}

bool gba_save_write(unsigned slot, const void* source, size_t length) {
    struct GbaSaveInfo info;
    unsigned targetBank;
    uint32_t sequence, checksum;
    volatile uint8_t* target;
    const uint8_t* input = (const uint8_t*)source;
    if (slot >= GBA_SAVE_SLOT_COUNT || length > GBA_SAVE_DATA_MAX || (length && !source)) return false;
    if (gba_save_find(slot, &info)) {
        targetBank = info.bank ^ 1u;
        sequence = info.sequence + 1u;
    } else {
        targetBank = 0;
        sequence = 1u;
    }
    checksum = gba_save_checksum(source, length);
    target = gba_save_bank(slot, targetBank);
    target[4] = 0;
    for (size_t i = 0; i < length; ++i) target[GBA_SAVE_BANK_HEADER + i] = input[i];
    target[0] = GBA_SAVE_MAGIC_0;
    target[1] = GBA_SAVE_MAGIC_1;
    target[2] = GBA_SAVE_MAGIC_2;
    target[3] = GBA_SAVE_MAGIC_3;
    target[5] = 0;
    gba_save_store16(target + 6, (uint16_t)length);
    gba_save_store32(target + 8, sequence);
    gba_save_store32(target + 12, checksum);
    target[4] = 1;
    return true;
}

bool gba_save_erase(unsigned slot) {
    if (slot >= GBA_SAVE_SLOT_COUNT) return false;
    gba_save_bank(slot, 0)[4] = 0;
    gba_save_bank(slot, 1)[4] = 0;
    return true;
}

#define GBA_FS_MAGIC_0 'G'
#define GBA_FS_MAGIC_1 'F'
#define GBA_FS_MAGIC_2 'S'
#define GBA_FS_MAGIC_3 '1'
#define GBA_FS_HEADER_BYTES 8u
#define GBA_FS_RECORD_HEADER_BYTES 3u
#define GBA_FS_MAX_FILES 32u
#define GBA_FS_PATH_MAX 64u
static uint8_t gba_fs_image[GBA_SAVE_DATA_MAX];
static uint8_t gba_fs_staging[GBA_SAVE_DATA_MAX];
static char gba_fs_list_entries[GBA_FS_MAX_FILES][GBA_FS_PATH_MAX];
static size_t gba_fs_image_length;
static unsigned gba_fs_save_slot;
static int gba_fs_is_mounted;

static int gba_fs_path_length(const char* path, int directory, size_t* outLength) {
    size_t length = 0, component = 0;
    if (!path || path[0] != '/') return 0;
    while (path[length] && length < GBA_FS_PATH_MAX) {
        unsigned char value = (unsigned char)path[length];
        if (length && value == '/') {
            if (!component || (component == 1u && path[length - 1u] == '.')
                    || (component == 2u && path[length - 1u] == '.' && path[length - 2u] == '.')) return 0;
            component = 0;
        } else if (length) {
            if (!((value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z')
                    || (value >= '0' && value <= '9') || value == '_' || value == '-' || value == '.')) return 0;
            ++component;
        }
        ++length;
    }
    if (length == GBA_FS_PATH_MAX || length == 0) return 0;
    if (length == 1u) {
        if (!directory) return 0;
        *outLength = length;
        return 1;
    }
    if (!component && path[length - 1u] == '/') {
        size_t component_start;
        if (!directory) return 0;
        --length;
        component_start = length;
        while (component_start > 1u && path[component_start - 1u] != '/') --component_start;
        component = length - component_start;
        if ((component == 1u && path[component_start] == '.')
                || (component == 2u && path[component_start] == '.' && path[component_start + 1u] == '.')) return 0;
    } else if ((component == 1u && path[length - 1u] == '.')
            || (component == 2u && path[length - 1u] == '.' && path[length - 2u] == '.')) return 0;
    *outLength = length;
    return 1;
}

static uint16_t gba_fs_load16(const uint8_t* bytes) {
    return (uint16_t)bytes[0] | ((uint16_t)bytes[1] << 8);
}

static void gba_fs_store16(uint8_t* bytes, uint16_t value) {
    bytes[0] = (uint8_t)value;
    bytes[1] = (uint8_t)(value >> 8);
}

static unsigned gba_fs_image_count(void) { return gba_fs_load16(gba_fs_image + 5); }

static int gba_fs_validate_image(size_t length) {
    size_t position = GBA_FS_HEADER_BYTES;
    unsigned count, i;
    if (length < GBA_FS_HEADER_BYTES || length > GBA_SAVE_DATA_MAX
            || gba_fs_image[0] != GBA_FS_MAGIC_0 || gba_fs_image[1] != GBA_FS_MAGIC_1
            || gba_fs_image[2] != GBA_FS_MAGIC_2 || gba_fs_image[3] != GBA_FS_MAGIC_3
            || gba_fs_image[4] != 1u || gba_fs_image[7] != 0u) return 0;
    count = gba_fs_image_count();
    if (count > GBA_FS_MAX_FILES) return 0;
    for (i = 0; i < count; ++i) {
        size_t name_length, data_length, path_length;
        char path[GBA_FS_PATH_MAX];
        if (position + GBA_FS_RECORD_HEADER_BYTES > length) return 0;
        name_length = gba_fs_image[position];
        data_length = gba_fs_load16(gba_fs_image + position + 1u);
        position += GBA_FS_RECORD_HEADER_BYTES;
        if (!name_length || name_length >= GBA_FS_PATH_MAX || position + name_length + data_length > length) return 0;
        for (size_t n = 0; n < name_length; ++n) path[n] = (char)gba_fs_image[position + n];
        path[name_length] = '\0';
        if (!gba_fs_path_length(path, 0, &path_length) || path_length != name_length) return 0;
        position += name_length + data_length;
    }
    return position == length;
}

static int gba_fs_find(const char* path, size_t path_length, size_t* outRecord, size_t* outName,
                       size_t* outData, size_t* outLength) {
    size_t position = GBA_FS_HEADER_BYTES;
    unsigned count = gba_fs_image_count();
    for (unsigned i = 0; i < count; ++i) {
        size_t name_length = gba_fs_image[position];
        size_t data_length = gba_fs_load16(gba_fs_image + position + 1u);
        size_t record = position;
        size_t name = position + GBA_FS_RECORD_HEADER_BYTES;
        size_t data = name + name_length;
        if (name_length == path_length && memcmp(gba_fs_image + name, path, path_length) == 0) {
            if (outRecord) *outRecord = record;
            if (outName) *outName = name;
            if (outData) *outData = data;
            if (outLength) *outLength = data_length;
            return 1;
        }
        position = data + data_length;
    }
    return 0;
}

static void gba_fs_begin_staging(void) {
    gba_fs_staging[0] = GBA_FS_MAGIC_0;
    gba_fs_staging[1] = GBA_FS_MAGIC_1;
    gba_fs_staging[2] = GBA_FS_MAGIC_2;
    gba_fs_staging[3] = GBA_FS_MAGIC_3;
    gba_fs_staging[4] = 1u;
    gba_fs_store16(gba_fs_staging + 5u, 0);
    gba_fs_staging[7] = 0;
}

static int gba_fs_stage_record(const uint8_t* path, size_t path_length, const void* data, size_t data_length,
                               size_t* outStageLength) {
    size_t stage_length = *outStageLength;
    if (path_length > 255u || data_length > 65535u
            || stage_length > GBA_SAVE_DATA_MAX - GBA_FS_RECORD_HEADER_BYTES
            || path_length > GBA_SAVE_DATA_MAX - stage_length - GBA_FS_RECORD_HEADER_BYTES
            || data_length > GBA_SAVE_DATA_MAX - stage_length - GBA_FS_RECORD_HEADER_BYTES - path_length) return 0;
    gba_fs_staging[stage_length] = (uint8_t)path_length;
    gba_fs_store16(gba_fs_staging + stage_length + 1u, (uint16_t)data_length);
    memcpy(gba_fs_staging + stage_length + GBA_FS_RECORD_HEADER_BYTES, path, path_length);
    if (data_length) memcpy(gba_fs_staging + stage_length + GBA_FS_RECORD_HEADER_BYTES + path_length, data, data_length);
    *outStageLength += GBA_FS_RECORD_HEADER_BYTES + path_length + data_length;
    return 1;
}

static int gba_fs_commit_staging(size_t length) {
    if (!gba_save_write(gba_fs_save_slot, gba_fs_staging, length)) return 0;
    memcpy(gba_fs_image, gba_fs_staging, length);
    gba_fs_image_length = length;
    return 1;
}

void gba_fs_unmount(void) { gba_fs_is_mounted = 0; gba_fs_image_length = 0; }

bool gba_fs_mount(unsigned save_slot) {
    size_t length = 0;
    gba_fs_unmount();
    if (save_slot >= GBA_SAVE_SLOT_COUNT) return false;
    gba_fs_save_slot = save_slot;
    if (gba_save_exists(save_slot)) {
        if (!gba_save_read(save_slot, gba_fs_image, sizeof(gba_fs_image), &length)
                || !gba_fs_validate_image(length)) return false;
        gba_fs_image_length = length;
        gba_fs_is_mounted = 1;
        return true;
    }
    return gba_fs_format(save_slot);
}

bool gba_fs_format(unsigned save_slot) {
    size_t length = GBA_FS_HEADER_BYTES;
    if (save_slot >= GBA_SAVE_SLOT_COUNT) return false;
    gba_fs_unmount();
    if (!gba_save_erase(save_slot)) return false;
    gba_fs_save_slot = save_slot;
    gba_fs_begin_staging();
    if (!gba_save_write(save_slot, gba_fs_staging, length)) return false;
    memcpy(gba_fs_image, gba_fs_staging, length);
    gba_fs_image_length = length;
    gba_fs_is_mounted = 1;
    return true;
}

bool gba_fs_exists(const char* path) {
    size_t length;
    return gba_fs_is_mounted && gba_fs_path_length(path, 0, &length)
            && gba_fs_find(path, length, 0, 0, 0, 0);
}

size_t gba_fs_size(const char* path) {
    size_t path_length, data_length = 0;
    if (!gba_fs_is_mounted || !gba_fs_path_length(path, 0, &path_length)
            || !gba_fs_find(path, path_length, 0, 0, 0, &data_length)) return 0;
    return data_length;
}

bool gba_fs_read(const char* path, void* destination, size_t capacity, size_t* outLength) {
    size_t path_length, data_offset, data_length;
    if (outLength) *outLength = 0;
    if (!gba_fs_is_mounted || !gba_fs_path_length(path, 0, &path_length)
            || !gba_fs_find(path, path_length, 0, 0, &data_offset, &data_length)) return false;
    if (outLength) *outLength = data_length;
    if (capacity < data_length || (data_length && !destination)) return false;
    if (data_length) memcpy(destination, gba_fs_image + data_offset, data_length);
    return true;
}

bool gba_fs_write(const char* path, const void* source, size_t length) {
    size_t path_length, position = GBA_FS_HEADER_BYTES, stage_length = GBA_FS_HEADER_BYTES;
    unsigned count, written = 0;
    int found;
    if (!gba_fs_is_mounted || !gba_fs_path_length(path, 0, &path_length)
            || path_length >= GBA_FS_PATH_MAX || (length && !source) || length > GBA_SAVE_DATA_MAX) return false;
    count = gba_fs_image_count();
    found = gba_fs_find(path, path_length, 0, 0, 0, 0);
    if (!found && count >= GBA_FS_MAX_FILES) return false;
    gba_fs_begin_staging();
    for (unsigned i = 0; i < count; ++i) {
        size_t name_length = gba_fs_image[position];
        size_t data_length = gba_fs_load16(gba_fs_image + position + 1u);
        size_t name_offset = position + GBA_FS_RECORD_HEADER_BYTES;
        size_t data_offset = name_offset + name_length;
        if (name_length == path_length && memcmp(gba_fs_image + name_offset, path, path_length) == 0) {
            if (!gba_fs_stage_record((const uint8_t*)path, path_length, source, length, &stage_length)) return false;
            written = 1;
        } else if (!gba_fs_stage_record(gba_fs_image + name_offset, name_length,
                                        gba_fs_image + data_offset, data_length, &stage_length)) return false;
        position = data_offset + data_length;
    }
    if (!written && !gba_fs_stage_record((const uint8_t*)path, path_length, source, length, &stage_length)) return false;
    gba_fs_store16(gba_fs_staging + 5u, (uint16_t)(found ? count : count + 1u));
    return gba_fs_commit_staging(stage_length);
}

bool gba_fs_delete(const char* path) {
    size_t path_length, position = GBA_FS_HEADER_BYTES, stage_length = GBA_FS_HEADER_BYTES;
    unsigned count, remaining = 0;
    int found;
    if (!gba_fs_is_mounted || !gba_fs_path_length(path, 0, &path_length)) return false;
    count = gba_fs_image_count();
    found = gba_fs_find(path, path_length, 0, 0, 0, 0);
    if (!found) return false;
    gba_fs_begin_staging();
    for (unsigned i = 0; i < count; ++i) {
        size_t name_length = gba_fs_image[position];
        size_t data_length = gba_fs_load16(gba_fs_image + position + 1u);
        size_t name_offset = position + GBA_FS_RECORD_HEADER_BYTES;
        size_t data_offset = name_offset + name_length;
        if (!(name_length == path_length && memcmp(gba_fs_image + name_offset, path, path_length) == 0)) {
            if (!gba_fs_stage_record(gba_fs_image + name_offset, name_length,
                                     gba_fs_image + data_offset, data_length, &stage_length)) return false;
            ++remaining;
        }
        position = data_offset + data_length;
    }
    gba_fs_store16(gba_fs_staging + 5u, (uint16_t)remaining);
    return gba_fs_commit_staging(stage_length);
}

bool gba_fs_list(const char* directory, char* destination, size_t capacity, size_t* outLength) {
    size_t directory_length, position = GBA_FS_HEADER_BYTES, output_length = 0;
    unsigned count;
    if (outLength) *outLength = 0;
    if (!gba_fs_is_mounted || !gba_fs_path_length(directory, 1, &directory_length)) return false;
    while (directory_length > 1u && directory[directory_length - 1u] == '/') --directory_length;
    count = gba_fs_image_count();
    for (unsigned i = 0; i < count; ++i) {
        size_t name_length = gba_fs_image[position];
        size_t data_length = gba_fs_load16(gba_fs_image + position + 1u);
        size_t name_offset = position + GBA_FS_RECORD_HEADER_BYTES;
        const char* stored = (const char*)(gba_fs_image + name_offset);
        size_t prefix = directory_length == 1u ? 1u : directory_length + 1u;
        if (name_length > prefix && (directory_length == 1u
                || (memcmp(stored, directory, directory_length) == 0 && stored[directory_length] == '/'))) {
            size_t child_start = prefix, child_length = 0;
            int is_directory = 0, duplicate = 0;
            while (child_start + child_length < name_length && stored[child_start + child_length] != '/') ++child_length;
            if (child_length && child_start + child_length < name_length) is_directory = 1;
            if (child_length) {
                for (unsigned j = 0; j < output_length && j < GBA_FS_MAX_FILES; ++j)
                    if (strlen(gba_fs_list_entries[j]) == child_length + (size_t)is_directory
                            && memcmp(gba_fs_list_entries[j], stored + child_start, child_length) == 0
                            && (!is_directory || gba_fs_list_entries[j][child_length] == '/')) duplicate = 1;
                if (!duplicate && output_length < GBA_FS_MAX_FILES) {
                    for (size_t j = 0; j < child_length; ++j) gba_fs_list_entries[output_length][j] = stored[child_start + j];
                    if (is_directory) gba_fs_list_entries[output_length][child_length++] = '/';
                    gba_fs_list_entries[output_length][child_length] = '\0';
                    ++output_length;
                }
            }
        }
        position = name_offset + name_length + data_length;
    }
    {
        size_t required = 0;
        for (unsigned i = 0; i < output_length; ++i) required += strlen(gba_fs_list_entries[i]) + (i ? 1u : 0u);
        if (outLength) *outLength = required;
        if (!destination || capacity <= required) return false;
        {
            size_t offset = 0;
            for (unsigned i = 0; i < output_length; ++i) {
                size_t length = strlen(gba_fs_list_entries[i]);
                if (i) destination[offset++] = '\n';
                memcpy(destination + offset, gba_fs_list_entries[i], length);
                offset += length;
            }
            destination[offset] = '\0';
        }
    }
    return true;
}

unsigned gba_fs_file_count(void) { return gba_fs_is_mounted ? gba_fs_image_count() : 0u; }

void* memset(void* destination, int value, size_t count) {
    unsigned char* out = (unsigned char*)destination;
    size_t i;
    for (i = 0; i < count; ++i) out[i] = (unsigned char)value;
    return destination;
}

int memcmp(const void* left, const void* right, size_t count) {
    const unsigned char* a = (const unsigned char*)left;
    const unsigned char* b = (const unsigned char*)right;
    size_t i;
    for (i = 0; i < count; ++i) if (a[i] != b[i]) return a[i] < b[i] ? -1 : 1;
    return 0;
}

size_t strlen(const char* text) { size_t i = 0; while (text[i]) ++i; return i; }
int strcmp(const char* a, const char* b) { while (*a && *a == *b) { ++a; ++b; } return (unsigned char)*a - (unsigned char)*b; }
int strncmp(const char* a, const char* b, size_t n) { while (n && *a && *a == *b) { ++a; ++b; --n; } return n ? (unsigned char)*a - (unsigned char)*b : 0; }
char* strcpy(char* out, const char* in) { char* start = out; while ((*out++ = *in++)) { } return start; }
char* strncpy(char* out, const char* in, size_t n) { size_t i = 0; for (; i < n && in[i]; ++i) out[i] = in[i]; for (; i < n; ++i) out[i] = 0; return out; }

/* ARM EABI memory helpers emitted by structure copies in freestanding code. */
void __aeabi_memcpy(void* d, const void* s, size_t n) { memcpy(d, s, n); }
void __aeabi_memcpy4(void* d, const void* s, size_t n) { memcpy(d, s, n); }
void __aeabi_memcpy8(void* d, const void* s, size_t n) { memcpy(d, s, n); }
void __aeabi_memmove(void* d, const void* s, size_t n) { memmove(d, s, n); }
void __aeabi_memmove4(void* d, const void* s, size_t n) { memmove(d, s, n); }
void __aeabi_memmove8(void* d, const void* s, size_t n) { memmove(d, s, n); }
void __aeabi_memset(void* d, size_t n, int c) { memset(d, c, n); }
void __aeabi_memset4(void* d, size_t n, int c) { memset(d, c, n); }
void __aeabi_memset8(void* d, size_t n, int c) { memset(d, c, n); }
void __aeabi_memclr(void* d, size_t n) { memset(d, 0, n); }
void __aeabi_memclr4(void* d, size_t n) { memset(d, 0, n); }
void __aeabi_memclr8(void* d, size_t n) { memset(d, 0, n); }

#ifndef GBA_RUNTIME_HOST_TEST
void game_main(void);

/* The ROM header's tiny ARM stub sets SP before this C function is entered. */
void _start(void) {
    unsigned words = (*(volatile const uint32_t*)0x080000B8u + 3u) >> 2;
    unsigned i;
    for (i = 0; i < words; ++i) GBA_EWRAM_DATA[i] = GBA_ROM_DATA[i];
    GBA_REG_DISPCNT = 0x0403u;
    *GBA_DEBUG_SEQUENCE = 0;
    game_main();
    for (;;) gba_wait_vblank();
}
#endif
