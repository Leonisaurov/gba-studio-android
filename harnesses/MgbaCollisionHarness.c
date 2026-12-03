#include <stdio.h>
#include <stdint.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160

static void runFrames(struct mCore* core, int frames) {
    for (int i = 0; i < frames; ++i) core->runFrame(core);
}

static void tap(struct mCore* core, uint16_t key) {
    core->setKeys(core, key);
    runFrames(core, 12);
    core->setKeys(core, 0);
    runFrames(core, 12);
}

static int heroX(struct mCore* core) { return (int16_t) core->busRead16(core, 0x02000000u); }
static int heroY(struct mCore* core) { return (int16_t) core->busRead16(core, 0x02000002u); }

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaCollisionHarness colisiones.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-collision-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de colisiones.\n");
        closeCore(core);
        return 1;
    }
    core->reset(core);
    runFrames(core, 2);
    if (heroX(core) != 24 || heroY(core) != 128) {
        fprintf(stderr, "La ROM no inició al héroe bajo el techo (x=%d y=%d).\n", heroX(core), heroY(core));
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 1u << 0); /* Saltar contra el tile sólido del techo. */
    int minimumY = 160;
    for (int i = 0; i < 12; ++i) {
        core->runFrame(core);
        int y = heroY(core);
        if (y < minimumY) minimumY = y;
    }
    core->setKeys(core, 0);
    runFrames(core, 30);
    int landedY = heroY(core);
    if (minimumY != 120 || landedY != 128) {
        fprintf(stderr, "El techo sólido no detuvo el salto o el héroe no volvió al suelo (mínimo=%d final=%d).\n",
                minimumY, landedY);
        closeCore(core);
        return 1;
    }

    tap(core, 1u << 1); /* Ir a una plataforma con contacto exacto por el borde. */
    runFrames(core, 30);
    int edgeY = heroY(core);
    if (edgeY != 128) {
        fprintf(stderr, "El contacto que solo toca la esquina contó como apoyo (y=%d, se esperaba 128).\n", edgeY);
        closeCore(core);
        return 1;
    }

    tap(core, 1u << 1); /* Un píxel de solape debe apoyar al héroe en el borde. */
    runFrames(core, 30);
    int overlapY = heroY(core);
    if (overlapY != 80) {
        fprintf(stderr, "La esquina con un píxel de solape no aterrizó en la plataforma (y=%d).\n", overlapY);
        closeCore(core);
        return 1;
    }
    closeCore(core);
    puts("MgbaCollisionHarness: OK — techo sólido y contacto de plataformas en esquinas con/sin solape.");
    return 0;
}
