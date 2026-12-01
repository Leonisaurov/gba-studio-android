#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160

static int checkRegionChanged(const uint32_t* pixels, int x, int y, uint32_t background) {
    return pixels[y * WIDTH + x] != background;
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaRomHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) {
        fprintf(stderr, "No se pudo inicializar el núcleo GBA.\n");
        return 1;
    }
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) {
        fprintf(stderr, "No se pudo inicializar el núcleo GBA.\n");
        return 1;
    }
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM exportada.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->reset(core);
    for (int i = 0; i < 8; ++i) core->runFrame(core);
    uint32_t background = pixels[0];
    if (!checkRegionChanged(pixels, 41, 97, background)) {
        int32_t pc = -1;
        core->readRegister(core, "pc", &pc);
        fprintf(stderr, "La escena inicial no dibujó el sprite del héroe en la posición exportada (bg=%08x hero=%08x pc=%08x disp=%04x vcount=%04x).\n",
                background, pixels[97 * WIDTH + 41], (unsigned) pc,
                core->busRead16(core, 0x04000000), core->busRead16(core, 0x04000006));
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    if (pixels[97 * WIDTH + 42] == pixels[97 * WIDTH + 41]
            || pixels[97 * WIDTH + 44] != background) {
        fprintf(stderr, "La ROM no aplicó la paleta 4bpp o la transparencia del sprite.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }

    core->setKeys(core, 1u << 4); /* GBA right */
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    if (pixels[97 * WIDTH + 41] != background || !checkRegionChanged(pixels, 70, 97, background)) {
        int32_t pc = -1;
        core->readRegister(core, "pc", &pc);
        fprintf(stderr, "La cruceta no movió el héroe en la ROM ejecutada (bg=%08x x41=%08x x57=%08x pc=%08x keys=%04x vcount=%04x).\n",
                background, pixels[97 * WIDTH + 41], pixels[97 * WIDTH + 57], (unsigned) pc,
                core->busRead16(core, 0x04000130), core->busRead16(core, 0x04000006));
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }

    for (int i = 0; i < 10; ++i) core->runFrame(core);
    core->setKeys(core, 1u << 0); /* GBA A */
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    if (!checkRegionChanged(pixels, 21, 33, background)) {
        fprintf(stderr, "El portal no cambió a la segunda escena al pulsar A.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
    puts("MgbaRomHarness: OK — mGBA arrancó la ROM, dibujó, recibió cruceta y cambió de escena.");
    return 0;
}
