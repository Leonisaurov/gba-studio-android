#include <stdio.h>
#include <string.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define DEBUG_SEQUENCE 0x0203FBFCu
#define DEBUG_SLOTS 0x0203FC00u

int main(int argc, char** argv) {
    if (argc != 2) { fprintf(stderr, "Uso: MgbaCBlocksHarness bloques.gba\n"); return 2; }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-c-blocks-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* file = VFileOpen(argv[1], O_RDONLY);
    if (!file || !core->loadROM(core, file)) {
        fprintf(stderr, "mGBA rechazó la ROM generada desde bloques visuales.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->reset(core);
    for (int i = 0; i < 60; ++i) core->runFrame(core);
    uint32_t background = pixels[0];
    if (pixels[12 * WIDTH + 12] == background) {
        unsigned changed = 0; unsigned first = 0;
        for (unsigned i = 0; i < WIDTH * HEIGHT; ++i) if (pixels[i] != background) { if (!changed) first = i; changed++; }
        int32_t pc = -1; core->readRegister(core, "pc", &pc);
        fprintf(stderr, "El bloque de rectángulo no dibujó en la pantalla de mGBA (bg=%08x pixel=%08x changed=%u first=%u pc=%08x mode=%04x).\n",
                background, pixels[12 * WIDTH + 12], changed, first, (unsigned)pc, core->busRead16(core, 0x04000000));
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->setKeys(core, 1u << 0);
    for (int i = 0; i < 3; ++i) core->runFrame(core);
    uint32_t sequence = core->busRead32(core, DEBUG_SEQUENCE);
    uint32_t slot = DEBUG_SLOTS + (sequence % 15u) * 64u;
    char debug[60] = {0};
    for (unsigned i = 0; i < sizeof(debug) - 1; ++i) {
        debug[i] = (char) core->busRead8(core, slot + 4u + i);
        if (!debug[i]) break;
    }
    if (!sequence || strcmp(debug, "score=1") != 0) {
        fprintf(stderr, "La condición/bloque de entrada no llegó al SDK C: sequence=%u mensaje=%s\n", sequence, debug);
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    mCoreConfigDeinit(&core->config); core->deinit(core);
    printf("MgbaCBlocksHarness: OK background=%08x debug=%s\n", background, debug);
    return 0;
}
