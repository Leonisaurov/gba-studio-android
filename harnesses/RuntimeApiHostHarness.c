/* Native host regression tests for arithmetic-heavy GBA SDK primitives. */
#define GBA_RUNTIME_HOST_TEST 1
#include "../app/src/main/assets/gba-sdk/runtime.c"

extern long write(int descriptor, const void* buffer, unsigned long length);

static int failures;

static void report(int descriptor, const char* message) {
    size_t length = 0;
    while (message[length]) ++length;
    write(descriptor, message, (unsigned long)length);
}

static void expect(int condition, const char* message) {
    if (condition) return;
    ++failures;
    report(2, message);
    report(2, "\n");
}

int main(void) {
    const uint16_t blit_source[4] = {0x1111u, 0x2222u, 0x3333u, 0x4444u};
    const char saved[] = "hello SRAM";
    char restored[16] = {0};
    char listing[32] = {0};
    size_t length = 0;
    int camera_x = -1, camera_y = -1;
    void *first, *second, *grown;
    size_t initial_heap;

    gba_set_dma3_fill_enabled(false);
    gba_clear(0x1234u);
    gba_line((-2147483647 - 1), (-2147483647 - 1), 2147483647, 2147483647, 0x7C00u);
    expect(gba_test_vram[0] == 0x7C00u && gba_test_vram[159 * GBA_WIDTH + 159] == 0x7C00u,
            "Clips a diagonal line with extreme endpoints to visible pixels.");
    gba_clear(0u);
    gba_line((-2147483647 - 1), 80, 2147483647, 80, 0x03E0u);
    expect(gba_test_vram[80 * GBA_WIDTH] == 0x03E0u
                    && gba_test_vram[80 * GBA_WIDTH + GBA_WIDTH - 1] == 0x03E0u,
            "Clips a horizontal line without overflowing signed 32-bit deltas.");
    gba_clear(0x1234u);
    gba_line(-100, -20, -1, -20, 0x7FFFu);
    expect(gba_test_vram[0] == 0x1234u, "Rejects a line wholly outside the viewport.");
    gba_ui_separator((-2147483647 - 1), 100, 2147483647);
    expect(gba_test_vram[100 * GBA_WIDTH] == 0x1234u, "Clips separator endpoints without overflowing x + width.");
    gba_ui_separator(-100, 101, 2147483647);
    expect(gba_test_vram[101 * GBA_WIDTH] == GBA_RGB(11, 15, 22)
                    && gba_test_vram[101 * GBA_WIDTH + GBA_WIDTH - 1] == GBA_RGB(11, 15, 22),
            "Keeps the visible portion of a large separator.");

    gba_clear(0x1234u);
    gba_blit(-1, -1, 2, 2, blit_source);
    expect(gba_test_vram[0] == blit_source[3], "Blit clips origin while retaining the source stride.");
    gba_blit(0, 0, 2147483647, 2147483647, blit_source);
    expect(gba_test_vram[0] == blit_source[3], "Rejects impossible blit dimensions before reading the source buffer.");

    gba_clear(0u);
    gba_text(230, 0, "A", 0x7FFFu, 0xFFFFFFFFu);
    expect(gba_test_vram[22 * GBA_WIDTH + 230] == 0x7FFFu,
            "Clamps huge text scale and draws the visible glyph portion.");
    gba_clear(0x1234u);
    gba_text(2147483647, 2147483647, "OUTSIDE", 0x7FFFu, 0xFFFFFFFFu);
    gba_text((-2147483647 - 1), 0, "A", 0x7FFFu, 0xFFFFFFFFu);
    gba_text(0, 0, (const char*)0, 0x7FFFu, 1u);
    expect(gba_test_vram[0] == 0x1234u && gba_test_vram[159 * GBA_WIDTH + 239] == 0x1234u,
            "Handles extreme text coordinates and a null string safely.");

    gba_camera_follow(&camera_x, &camera_y, 2147483647, 2147483647,
            2147483647, 2147483647, 0xFFFFFFFFu, 0xFFFFFFFFu);
    expect(camera_x == 2147483647 && camera_y == 2147483647,
            "Clamps a large unsigned world and target coordinates without conversion overflow.");
    gba_camera_follow(&camera_x, &camera_y, 2147483647, 2147483647, 1, 1, GBA_WIDTH, GBA_HEIGHT);
    expect(camera_x == 0 && camera_y == 0, "A screen-sized world always has camera origin zero.");
    gba_camera_follow((int*)0, &camera_y, 0, 0, 0, 0, 0, 0);

    initial_heap = gba_heap_capacity();
    expect(gba_heap_free() == initial_heap && gba_heap_largest_free() == initial_heap,
            "Initial heap metrics agree with the declared heap capacity.");
    expect(malloc(0) == (void*)0 && malloc((size_t)-1) == (void*)0,
            "Rejects zero and impossible allocations deterministically.");
    first = malloc(1u);
    second = malloc(17u);
    expect(first != (void*)0 && second != (void*)0
                    && ((uintptr_t)first & 7u) == 0u && ((uintptr_t)second & 7u) == 0u,
            "Returns correctly aligned heap blocks.");
    if (first && second) {
        ((unsigned char*)first)[0] = 0x5Au;
        grown = realloc(first, 40u);
        expect(grown != (void*)0 && ((unsigned char*)grown)[0] == 0x5Au,
                "Growing realloc preserves the original payload.");
        expect(realloc(grown, (size_t)-1) == (void*)0 && ((unsigned char*)grown)[0] == 0x5Au,
                "Failed oversized realloc leaves the original allocation intact.");
        expect(calloc((size_t)-1, 2u) == (void*)0,
                "Rejects calloc multiplication overflow.");
        free(second);
        free(grown);
        expect(gba_heap_free() == initial_heap && gba_heap_largest_free() == initial_heap,
                "Adjacent frees coalesce back into the full heap.");
    } else {
        if (first) free(first);
        if (second) free(second);
    }

    expect(gba_fs_mount(0u), "Mounts and initializes a new SRAM filesystem volume.");
    expect(gba_fs_write("/docs/readme.txt", saved, sizeof(saved) - 1u), "Writes a file under an implicit directory.");
    expect(gba_fs_list("/", listing, sizeof(listing), &length) && length == 5u
                    && listing[0] == 'd' && listing[4] == '/',
            "Lists the immediate child directory with a trailing slash.");
    expect(gba_fs_list("/docs/", listing, sizeof(listing), &length) && length == 10u
                    && listing[0] == 'r' && listing[9] == 't',
            "Lists files under a directory with or without the final slash.");
    gba_fs_unmount();
    expect(gba_fs_mount(0u) && gba_fs_read("/docs/readme.txt", restored, sizeof(restored), &length)
                    && length == sizeof(saved) - 1u && !memcmp(restored, saved, length),
            "Persists files across filesystem unmount and mount.");
    expect(!gba_fs_write("/../escape", saved, sizeof(saved) - 1u)
                    && !gba_fs_exists("/../escape"),
            "Rejects path traversal through parent-directory components.");

    if (failures) {
        report(2, "RuntimeApiHostHarness: FAILED\n");
        return 1;
    }
    report(1, "RuntimeApiHostHarness: OK — clipping, extreme inputs, heap and SRAM filesystem.\n");
    return 0;
}
