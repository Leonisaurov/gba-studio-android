#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160

static int heroTop(const uint32_t* pixels, uint32_t background) {
    for (int y = 0; y < 64; ++y) {
        for (int x = 24; x < 72; ++x) {
            if (pixels[y * WIDTH + x] != background) return y;
        }
    }
    return -1;
}

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaBounceHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-bounce-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM del material rebotador.\n");
        closeCore(core);
        return 1;
    }
    core->reset(core);

    for (int frame = 0; frame < 30; ++frame) core->runFrame(core);
    uint32_t background = pixels[0];
    int previousTop = heroTop(pixels, background);
    if (previousTop < 0) {
        fprintf(stderr, "El héroe no apareció tras arrancar la ROM del material rebotador.\n");
        closeCore(core);
        return 1;
    }

    int upwardFrames = 0;
    for (int frame = 0; frame < 60; ++frame) {
        core->runFrame(core);
        background = pixels[0];
        int top = heroTop(pixels, background);
        if (top < 0) {
            fprintf(stderr, "El héroe desapareció del área de prueba en mGBA (frame=%d).\n", frame);
            closeCore(core);
            return 1;
        }
        if (frame > 10 && previousTop >= 0 && top < previousTop) ++upwardFrames;
        previousTop = top;
    }
    if (upwardFrames < 3) {
        fprintf(stderr, "El héroe no rebotó desde el tile (frames ascendentes=%d, y final=%d).\n",
                upwardFrames, previousTop);
        closeCore(core);
        return 1;
    }
    closeCore(core);
    puts("MgbaBounceHarness: OK — el material de rebote impulsa al héroe en una ROM real.");
    return 0;
}
