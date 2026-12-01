#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define SRAM_BASE 0x0E000000u

static void runFrames(struct mCore* core, int frames) {
    for (int i = 0; i < frames; ++i) core->runFrame(core);
}

static uint8_t saveByte(struct mCore* core, uint32_t offset) {
    return (uint8_t) core->busRead8(core, SRAM_BASE + offset);
}

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaSaveHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-save-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de guardado.\n");
        closeCore(core);
        return 1;
    }

    core->reset(core);
    /* Avoid inheriting SRAM from an earlier harness run. */
    for (unsigned i = 0; i < 4; ++i) core->busWrite8(core, SRAM_BASE + i, 0);
    runFrames(core, 12);
    uint32_t firstBackground = pixels[0];
    core->setKeys(core, 1u << 0); /* A suma y guarda monedas */
    runFrames(core, 12);
    core->setKeys(core, 0);
    runFrames(core, 2);
    if (saveByte(core, 0) != 0x41 || saveByte(core, 1) != 0x42
            || saveByte(core, 2) != 0x53 || saveByte(core, 3) != 0x47
            || saveByte(core, 14) != 1 || saveByte(core, 20) != 1) {
        fprintf(stderr, "El bloque Guardar partida no escribió SRAM: %02x %02x %02x %02x value=%02x.\n",
                saveByte(core, 0), saveByte(core, 1), saveByte(core, 2), saveByte(core, 3), saveByte(core, 20));
        closeCore(core);
        return 1;
    }

    core->setKeys(core, 1u << 1); /* B cambia a la escena de continuación */
    runFrames(core, 12);
    core->setKeys(core, 0);
    runFrames(core, 2);
    if (saveByte(core, 8) != 1 || saveByte(core, 10) != 80 || saveByte(core, 12) != 40 || saveByte(core, 20) != 1) {
        fprintf(stderr, "El guardado no conservó el índice de escena y la posición del héroe.\n");
        closeCore(core);
        return 1;
    }

    core->reset(core); /* simula cerrar y volver a iniciar el juego */
    runFrames(core, 12);
    uint32_t restoredBackground = pixels[0];
    if (restoredBackground == firstBackground || pixels[40 * WIDTH + 80] == restoredBackground) {
        fprintf(stderr, "El arranque no restauró escena y posición desde SRAM.\n");
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 1u << 0);
    runFrames(core, 12);
    core->setKeys(core, 0);
    runFrames(core, 2);
    if (saveByte(core, 20) != 2) {
        fprintf(stderr, "La variable guardada no se restauró antes de seguir jugando.\n");
        closeCore(core);
        return 1;
    }
    core->reset(core);
    runFrames(core, 12);
    if (saveByte(core, 20) != 2) {
        fprintf(stderr, "El segundo arranque perdió el valor actualizado en SRAM.\n");
        closeCore(core);
        return 1;
    }
    core->busWrite8(core, SRAM_BASE + 20, 0x7F); /* checksum inválido */
    core->reset(core);
    runFrames(core, 12);
    if (pixels[0] != firstBackground) {
        fprintf(stderr, "Un bloque SRAM dañado no volvió de forma segura a la escena inicial.\n");
        closeCore(core);
        return 1;
    }
    closeCore(core);
    puts("MgbaSaveHarness: OK — SRAM escribió y restauró escena, héroe y variables en mGBA.");
    return 0;
}
