#include <stdio.h>
#include <string.h>
#include <mgba/core/core.h>
#include <mgba/core/log.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define DEBUG_SEQUENCE 0x0203FBFCu
#define DEBUG_SLOTS 0x0203FC00u
#define SRAM_BASE 0x0E000000u

static void discard_mgba_log(struct mLogger* logger, int category, enum mLogLevel level,
        const char* format, va_list args) {
    (void)logger; (void)category; (void)level; (void)format; (void)args;
}

static int has_debug_value(struct mCore* core, uint32_t sequence, const char* expected) {
    uint32_t count = sequence < 15u ? sequence : 15u;
    for (uint32_t offset = 0; offset < count; ++offset) {
        uint32_t current = sequence - offset;
        uint32_t slot = DEBUG_SLOTS + (current % 15u) * 64u;
        char message[60] = {0};
        for (unsigned i = 0; i < sizeof(message) - 1; ++i) {
            message[i] = (char)core->busRead8(core, slot + 4u + i);
            if (!message[i]) break;
        }
        if (strcmp(message, expected) == 0) return 1;
    }
    return 0;
}

int main(int argc, char** argv) {
    if (argc != 2) { fprintf(stderr, "Uso: MgbaCBlocksHarness bloques.gba\n"); return 2; }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    static struct mLogger quietLogger = {discard_mgba_log, NULL};
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    core->opts.logLevel = 0;
    mCoreInitConfig(core, "gba-studio-c-blocks-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    mCoreConfigSetIntValue(&core->config, "logLevel", 0);
    if (!core->init(core)) return 1;
    mLogSetDefaultLogger(&quietLogger);
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* file = VFileOpen(argv[1], O_RDONLY);
    if (!file || !core->loadROM(core, file)) {
        fprintf(stderr, "mGBA rechazó la ROM generada desde bloques visuales.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    for (unsigned i = 0; i < 32768u; ++i) core->busWrite8(core, SRAM_BASE + i, 0);
    core->reset(core);
    uint32_t sequence = 0;
    int warmupFrames = 0;
    for (; warmupFrames < 60; ++warmupFrames) {
        core->runFrame(core);
        sequence = core->busRead32(core, DEBUG_SEQUENCE);
        if (has_debug_value(core, sequence, "heap=1") && has_debug_value(core, sequence, "fs=1")
                && has_debug_value(core, sequence, "tasks=1") && has_debug_value(core, sequence, "windows=1")
                && has_debug_value(core, sequence, "arrays=1") && has_debug_value(core, sequence, "structs=1")) break;
    }
    if (warmupFrames == 60) {
        fprintf(stderr, "El arnés no pudo iniciar el heap, el volumen SRAM, las tareas, las ventanas, arrays o estructuras: sequence=%u\n", sequence);
        for (uint32_t offset = 0; offset < sequence && offset < 15u; ++offset) {
            uint32_t current = sequence - offset;
            uint32_t slot = DEBUG_SLOTS + (current % 15u) * 64u;
            char message[60] = {0};
            for (unsigned i = 0; i < sizeof(message) - 1; ++i) {
                message[i] = (char)core->busRead8(core, slot + 4u + i);
                if (!message[i]) break;
            }
            fprintf(stderr, "  trace %u: %s\n", current, message);
        }
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    for (int i = warmupFrames + 1; i < 60; ++i) core->runFrame(core);
    uint32_t background = pixels[0];
    uint16_t rectanglePixel = core->busRead16(core, 0x06000000u + (12u * WIDTH + 12u) * 2u);
    if (rectanglePixel != 31u) {
        fprintf(stderr, "El SDK no escribió el rectángulo de prueba en VRAM (color=%04x).\n", rectanglePixel);
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    if (!core->busRead16(core, 0x06000000u + (4u * WIDTH + 128u) * 2u)
            || !core->busRead16(core, 0x06000000u + (24u * WIDTH + 132u) * 2u)) {
        fprintf(stderr, "El SDK no dibujó la ventana y el botón del menú C en mGBA.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    if (core->busRead16(core, 0x06000000u + (70u * WIDTH + 134u) * 2u) != (12u | (27u << 5) | (18u << 10))) {
        fprintf(stderr, "La barra de progreso no dibujó su valor en mGBA.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->setKeys(core, 1u << 0);
    for (int i = 0; i < 3; ++i) core->runFrame(core);
    sequence = core->busRead32(core, DEBUG_SEQUENCE);
    if (!has_debug_value(core, sequence, "score=1") || !has_debug_value(core, sequence, "clicked=1")
            || !has_debug_value(core, sequence, "sound=1")) {
        for (uint32_t offset = 0; offset < sequence && offset < 15u; ++offset) {
            uint32_t current = sequence - offset;
            uint32_t slot = DEBUG_SLOTS + (current % 15u) * 64u;
            char message[60] = {0};
            for (unsigned i = 0; i < sizeof(message) - 1; ++i) {
                message[i] = (char)core->busRead8(core, slot + 4u + i);
                if (!message[i]) break;
            }
            fprintf(stderr, "  trace %u: %s\n", current, message);
        }
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    if (core->busRead16(core, 0x06000000u + (54u * WIDTH + 136u) * 2u) != (31u | (31u << 5) | (23u << 10))) {
        fprintf(stderr, "La casilla de verificación no cambió al pulsar A en mGBA.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->setKeys(core, 0);
    for (int i = 0; i < 2; ++i) core->runFrame(core);
    core->setKeys(core, 1u << 7);
    for (int i = 0; i < 3; ++i) core->runFrame(core);
    sequence = core->busRead32(core, DEBUG_SEQUENCE);
    if (!has_debug_value(core, sequence, "selection=1")) {
        fprintf(stderr, "La navegación vertical del SDK no movió la selección en mGBA: sequence=%u\n", sequence);
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->reset(core);
    warmupFrames = 0;
    for (; warmupFrames < 60; ++warmupFrames) {
        core->runFrame(core);
        sequence = core->busRead32(core, DEBUG_SEQUENCE);
        if (has_debug_value(core, sequence, "heap=1") && has_debug_value(core, sequence, "fs=2")
                && has_debug_value(core, sequence, "tasks=1") && has_debug_value(core, sequence, "windows=1")
                && has_debug_value(core, sequence, "arrays=1") && has_debug_value(core, sequence, "structs=1")) break;
    }
    if (warmupFrames == 60) {
        fprintf(stderr, "El heap o los archivos SRAM no se recuperaron tras reiniciar la aplicación: sequence=%u\n", sequence);
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    mCoreConfigDeinit(&core->config); core->deinit(core);
    printf("MgbaCBlocksHarness: OK background=%08x funciones C, arrays, estructuras escalares y por índice, for ascendente/descendente, tareas, heap, VFS SRAM, ventanas y controles UI ejecutados\n", background);
    return 0;
}
