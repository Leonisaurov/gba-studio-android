#include <gba.h>
#include <stdlib.h>
#include <string.h>

#define GBA_REG_DISPCNT (*(volatile uint16_t*)0x04000000u)
#define GBA_REG_VCOUNT (*(volatile uint16_t*)0x04000006u)
#define GBA_REG_KEYINPUT (*(volatile uint16_t*)0x04000130u)
#define GBA_VRAM ((volatile uint16_t*)0x06000000u)
#define GBA_ROM_DATA ((volatile uint32_t*)0x083C0000u)
#define GBA_EWRAM_DATA ((volatile uint32_t*)0x02000000u)

void gba_wait_vblank(void) {
    while (GBA_REG_VCOUNT >= 160) { }
    while (GBA_REG_VCOUNT < 160) { }
}

uint16_t gba_keys(void) { return (uint16_t)(~GBA_REG_KEYINPUT & 0x03FFu); }

void gba_camera_follow(int* camera_x, int* camera_y, int target_x, int target_y,
        int target_width, int target_height, unsigned world_width, unsigned world_height) {
    if (!camera_x || !camera_y) return;
    int max_x = world_width > GBA_WIDTH ? (int) world_width - GBA_WIDTH : 0;
    int max_y = world_height > GBA_HEIGHT ? (int) world_height - GBA_HEIGHT : 0;
    int x = target_x + target_width / 2 - GBA_WIDTH / 2;
    int y = target_y + target_height / 2 - GBA_HEIGHT / 2;
    if (x < 0) x = 0;
    if (y < 0) y = 0;
    if (x > max_x) x = max_x;
    if (y > max_y) y = max_y;
    *camera_x = x;
    *camera_y = y;
}

void gba_clear(uint16_t color) {
    volatile uint32_t* framebuffer = (volatile uint32_t*)GBA_VRAM;
    uint32_t fill = (uint32_t)color | ((uint32_t)color << 16);
    unsigned i;
    for (i = 0; i < (GBA_WIDTH * GBA_HEIGHT) / 2; ++i) framebuffer[i] = fill;
}

void gba_pixel(int x, int y, uint16_t color) {
    if ((unsigned)x < GBA_WIDTH && (unsigned)y < GBA_HEIGHT) GBA_VRAM[y * GBA_WIDTH + x] = color;
}

void gba_rect(int x, int y, int width, int height, uint16_t color) {
    int row, column, left, top, right, bottom;
    if (width <= 0 || height <= 0) return;
    left = x < 0 ? 0 : x;
    top = y < 0 ? 0 : y;
    right = x + width > GBA_WIDTH ? GBA_WIDTH : x + width;
    bottom = y + height > GBA_HEIGHT ? GBA_HEIGHT : y + height;
    if (right <= left || bottom <= top) return;
    for (row = top; row < bottom; ++row)
        for (column = left; column < right; ++column) GBA_VRAM[row * GBA_WIDTH + column] = color;
}

void gba_line(int x0, int y0, int x1, int y1, uint16_t color) {
    int dx = x1 >= x0 ? x1 - x0 : x0 - x1;
    int sx = x0 < x1 ? 1 : -1;
    int dy = y1 >= y0 ? y0 - y1 : y1 - y0;
    int sy = y0 < y1 ? 1 : -1;
    int error = dx + dy;
    for (;;) {
        int twice;
        gba_pixel(x0, y0, color);
        if (x0 == x1 && y0 == y1) break;
        twice = error * 2;
        if (twice >= dy) { error += dy; x0 += sx; }
        if (twice <= dx) { error += dx; y0 += sy; }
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

void gba_text(int x, int y, const char* text, uint16_t color, unsigned scale) {
    int cursor = x;
    if (!scale) scale = 1;
    while (*text) {
        unsigned char ch = (unsigned char)*text++;
        int glyph = -1, col, row;
        if (ch >= 'a' && ch <= 'z') ch = (unsigned char)(ch - 'a' + 'A');
        if (ch >= 'A' && ch <= 'Z') glyph = ch - 'A';
        else if (ch >= '0' && ch <= '9') glyph = 26 + ch - '0';
        if (ch == ' ') { cursor += 4 * (int)scale; continue; }
        if (glyph >= 0) {
            int px, py;
            if (scale == 1) {
                for (col = 0; col < 5; ++col) {
                    unsigned char bits = GBA_FONT[glyph][col];
                    for (row = 0; row < 7; ++row, bits >>= 1) {
                        if (!(bits & 1u)) continue;
                        px = cursor + col;
                        py = y + row;
                        if ((unsigned)px < GBA_WIDTH && (unsigned)py < GBA_HEIGHT)
                            GBA_VRAM[py * GBA_WIDTH + px] = color;
                    }
                }
            } else {
                int dx, dy;
                for (col = 0; col < 5; ++col)
                    for (row = 0; row < 7; ++row)
                        if (GBA_FONT[glyph][col] & (1u << row))
                            for (dx = 0; dx < (int)scale; ++dx)
                                for (dy = 0; dy < (int)scale; ++dy) {
                                    px = cursor + col * (int)scale + dx;
                                    py = y + row * (int)scale + dy;
                                    if ((unsigned)px < GBA_WIDTH && (unsigned)py < GBA_HEIGHT)
                                        GBA_VRAM[py * GBA_WIDTH + px] = color;
                                }
            }
        } else if (ch == '.') gba_rect(cursor + scale, y + 6 * (int)scale, scale, scale, color);
        else if (ch == '-') gba_rect(cursor + scale, y + 3 * (int)scale, 3 * (int)scale, scale, color);
        else if (ch == ':') { gba_rect(cursor + scale, y + scale, scale, scale, color); gba_rect(cursor + scale, y + 5 * (int)scale, scale, scale, color); }
        else if (ch == '!') { gba_rect(cursor + 2 * (int)scale, y, scale, 5 * (int)scale, color); gba_rect(cursor + 2 * (int)scale, y + 6 * (int)scale, scale, scale, color); }
        cursor += 6 * (int)scale;
    }
}

void gba_blit(int x, int y, int width, int height, const uint16_t* pixels) {
    int row, col;
    if (!pixels || width <= 0 || height <= 0) return;
    for (row = 0; row < height; ++row)
        for (col = 0; col < width; ++col) {
            uint16_t color = pixels[row * width + col];
            if (color) gba_pixel(x + col, y + row, color);
        }
}

static unsigned int random_state = 0xC0FFEEu;
void srand(unsigned int seed) { random_state = seed ? seed : 1u; }
int rand(void) { random_state = random_state * 1103515245u + 12345u; return (int)((random_state >> 16) & 0x7FFFu); }
int abs(int value) { return value < 0 ? -value : value; }
long labs(long value) { return value < 0 ? -value : value; }

#define GBA_HEAP_BASE 0x02030000u
#define GBA_HEAP_SIZE 0x0000FC00u
static size_t game_heap_used;
struct GameAllocation { size_t size; };
void* malloc(size_t size) {
    size_t aligned, need;
    struct GameAllocation* block;
    unsigned char* heap = (unsigned char*)GBA_HEAP_BASE;
    if (!size || size > GBA_HEAP_SIZE - sizeof(struct GameAllocation) - 3u
            || game_heap_used > GBA_HEAP_SIZE) return (void*)0;
    aligned = (size + 3u) & ~3u;
    need = sizeof(struct GameAllocation) + aligned;
    if (need > GBA_HEAP_SIZE - game_heap_used) return (void*)0;
    block = (struct GameAllocation*)(heap + game_heap_used);
    block->size = size;
    game_heap_used += need;
    return (void*)(block + 1);
}
void free(void* pointer) { (void)pointer; }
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
    void* replacement;
    size_t copySize, i;
    unsigned char* out;
    const unsigned char* in;
    if (!pointer) return malloc(size);
    if (!size) return (void*)0;
    oldBlock = ((struct GameAllocation*)pointer) - 1;
    replacement = malloc(size);
    if (!replacement) return (void*)0;
    copySize = oldBlock->size < size ? oldBlock->size : size;
    out = (unsigned char*)replacement;
    in = (const unsigned char*)pointer;
    for (i = 0; i < copySize; ++i) out[i] = in[i];
    return replacement;
}

#define GBA_DEBUG_SEQUENCE ((volatile uint32_t*)0x0203FBFCu)
#define GBA_DEBUG_LOG_BASE 0x0203FC00u
#define GBA_DEBUG_LOG_SLOTS 15u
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

#define GBA_SAVE_MEMORY ((volatile uint8_t*)0x0E000000u)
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
