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
    /* Ignore any .sav left by a previous run so positions and transitions start deterministically. */
    for (unsigned i = 0; i < 4; ++i) core->busWrite8(core, 0x0E000000u + i, 0);
    /* Let the ARM7 runtime finish scene setup before sending the first key. */
    for (int i = 0; i < 60; ++i) core->runFrame(core);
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
    if (pixels[110 * WIDTH + 6] == background) {
        fprintf(stderr, "El evento de inicio no dibujó su cuadro de diálogo en la ROM.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->setKeys(core, 1u << 0); /* A cierra el diálogo de inicio */
    for (int i = 0; i < 2; ++i) core->runFrame(core);
    core->setKeys(core, 0);
    for (int i = 0; i < 2; ++i) core->runFrame(core);

    core->setKeys(core, 1u << 4); /* GBA right */
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    if (pixels[97 * WIDTH + 41] != background || !checkRegionChanged(pixels, 57, 97, background)) {
        int32_t pc = -1;
        core->readRegister(core, "pc", &pc);
        fprintf(stderr, "La cruceta no movió el héroe en la ROM ejecutada (bg=%08x x41=%08x x57=%08x hero=%d,%d pc=%08x keys=%04x vcount=%04x).\n",
                background, pixels[97 * WIDTH + 41], pixels[97 * WIDTH + 57],
                (int16_t) core->busRead16(core, 0x02000000), (int16_t) core->busRead16(core, 0x02000002), (unsigned) pc,
                core->busRead16(core, 0x04000130), core->busRead16(core, 0x04000006));
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }

    for (int i = 0; i < 10; ++i) core->runFrame(core);
    core->setKeys(core, 1u << 0); /* GBA A */
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    if (!checkRegionChanged(pixels, 21, 33, background)) {
        fprintf(stderr, "El portal no cambió a la segunda escena al pulsar A (bg=%08x p0=%08x p21=%08x p40=%08x keys=%04x).\n",
                background, pixels[0], pixels[33 * WIDTH + 21], pixels[97 * WIDTH + 40],
                core->busRead16(core, 0x04000130));
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    uint32_t solidTilePixel = pixels[35 * WIDTH + 44];
    if (solidTilePixel == background) {
        fprintf(stderr, "La segunda escena no dibujó el tile del mapa.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->setKeys(core, 0);
    for (int i = 0; i < 2; ++i) core->runFrame(core);
    core->setKeys(core, 1u << 0); /* A activa el evento de interacción sobre el héroe */
    for (int i = 0; i < 2; ++i) core->runFrame(core);
    uint32_t destinationBackground = pixels[0];
    if (pixels[110 * WIDTH + 6] == destinationBackground) {
        fprintf(stderr, "La interacción A no ejecutó el diálogo en la segunda escena.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->setKeys(core, 0);
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    core->setKeys(core, 1u << 1); /* B cierra el diálogo de interacción */
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    core->setKeys(core, 0);
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    if (pixels[110 * WIDTH + 6] != destinationBackground) {
        fprintf(stderr, "El diálogo de interacción no se cerró antes de probar B (bg=%08x borde=%08x key=%04x).\n",
                destinationBackground, pixels[110 * WIDTH + 6], core->busRead16(core, 0x04000130));
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->setKeys(core, 1u << 1); /* GBA B vuelve a pulsarse y mueve el héroe por evento */
    for (int i = 0; i < 10; ++i) core->runFrame(core);
    if (pixels[33 * WIDTH + 34] != pixels[0]
            || !checkRegionChanged(pixels, 17, 33, background)) {
        fprintf(stderr, "El evento del botón B no movió el objeto del destino (bg=%08x p0=%08x p17=%08x p34=%08x changed=%d key=%04x).\n",
                background, pixels[0], pixels[33 * WIDTH + 17], pixels[33 * WIDTH + 34],
                checkRegionChanged(pixels, 17, 33, background),
                core->busRead16(core, 0x04000130));
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->setKeys(core, 0);
    for (int i = 0; i < 2; ++i) core->runFrame(core);
    core->setKeys(core, 1u << 4); /* GBA right */
    for (int i = 0; i < 30; ++i) core->runFrame(core);
    if (pixels[35 * WIDTH + 44] != solidTilePixel) {
        fprintf(stderr, "El héroe atravesó el tile sólido o no se restauró el mapa al moverse.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
    puts("MgbaRomHarness: OK — mGBA ejecutó diálogos de inicio/interacción y evento B, dibujó tiles y bloqueó colisión.");
    return 0;
}
