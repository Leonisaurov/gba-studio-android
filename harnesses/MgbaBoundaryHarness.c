#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define HERO_SIZE 16

static void runFrames(struct mCore* core, int frames) {
    for (int i = 0; i < frames; ++i) core->runFrame(core);
}

static int heroPosition(const uint32_t* pixels, uint32_t background, int* xOut, int* yOut) {
    for (int y = 0; y <= HEIGHT - HERO_SIZE; ++y) {
        for (int x = 0; x <= WIDTH - HERO_SIZE; ++x) {
            if (pixels[y * WIDTH + x] == background) continue;
            *xOut = x;
            *yOut = y;
            return 1;
        }
    }
    return 0;
}

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaBoundaryHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-screen-boundaries-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de límites de pantalla.\n");
        closeCore(core);
        return 1;
    }
    core->reset(core);
    runFrames(core, 30);
    const uint32_t background = pixels[0];
    int x = -1;
    int y = -1;
    if (!heroPosition(pixels, background, &x, &y)) {
        fprintf(stderr, "El héroe no apareció en la ROM de límites.\n");
        closeCore(core);
        return 1;
    }

    core->setKeys(core, 1u << 6); /* Top edge */
    runFrames(core, 60);
    if (!heroPosition(pixels, background, &x, &y) || y != 0) {
        fprintf(stderr, "El límite superior no mantuvo al héroe dentro de pantalla (y=%d).\n", y);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 1u << 5); /* Left edge */
    runFrames(core, 60);
    if (!heroPosition(pixels, background, &x, &y) || x != 0 || y != 0) {
        fprintf(stderr, "La esquina superior izquierda escapó de pantalla (x=%d y=%d).\n", x, y);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, (1u << 5) | (1u << 6)); /* Push into both top-left limits */
    runFrames(core, 12);
    if (!heroPosition(pixels, background, &x, &y) || x != 0 || y != 0) {
        fprintf(stderr, "La esquina superior izquierda no resistió la entrada diagonal (x=%d y=%d).\n", x, y);
        closeCore(core);
        return 1;
    }

    core->setKeys(core, (1u << 4) | (1u << 7)); /* Bottom-right edge */
    runFrames(core, 70);
    if (!heroPosition(pixels, background, &x, &y) || x != WIDTH - HERO_SIZE || y != HEIGHT - HERO_SIZE) {
        fprintf(stderr, "La esquina inferior derecha escapó de pantalla (x=%d y=%d).\n", x, y);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 0);
    closeCore(core);
    puts("MgbaBoundaryHarness: OK — bordes superior/inferior/izquierdo/derecho y esquinas en mGBA.");
    return 0;
}
