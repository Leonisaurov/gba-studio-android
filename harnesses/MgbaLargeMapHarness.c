#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define HERO_X 0x02000000u
#define HERO_Y 0x02000002u
#define HERO_X 0x02000000u
#define HERO_Y 0x02000002u

static void runFrames(struct mCore* core, int frames) {
    for (int i = 0; i < frames; ++i) core->runFrame(core);
}

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaLargeMapHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-large-map-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de mundo grande.\n");
        closeCore(core);
        return 1;
    }

    core->reset(core);
    runFrames(core, 8);
    uint32_t background = pixels[0];
    core->setKeys(core, 1u << 0); /* A: setpos/spawn at coordinates beyond 8-bit range. */
    runFrames(core, 2);
    core->setKeys(core, 0);
    runFrames(core, 2);
    int scriptHeroX = (int16_t) core->busRead16(core, HERO_X);
    int scriptHeroY = (int16_t) core->busRead16(core, HERO_Y);
    if (scriptHeroX != 1200 || scriptHeroY != 700) {
        fprintf(stderr, "setpos perdió sus coordenadas de mundo (x=%d y=%d).\n", scriptHeroX, scriptHeroY);
        closeCore(core);
        return 1;
    }
    int spawnedX = (int16_t) core->busRead16(core, 0x020001CCu);
    int spawnedY = (int16_t) core->busRead16(core, 0x020001CEu);
    int spawnedActive = core->busRead8(core, 0x020002AFu);
    if (spawnedX != 1224 || spawnedY != 700 || spawnedActive != 1) {
        fprintf(stderr, "spawn no conservó sus coordenadas completas del mundo (x=%d y=%d activo=%d).\n",
                spawnedX, spawnedY, spawnedActive);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 1u << 4); /* Right: cruzar el mundo más allá del primer viewport. */
    runFrames(core, 2400);
    core->setKeys(core, 1u << 7); /* Down: llevar la cámara al límite vertical. */
    runFrames(core, 2400);
    core->setKeys(core, 0);
    runFrames(core, 2);

    int heroX = (int16_t) core->busRead16(core, HERO_X);
    int heroY = (int16_t) core->busRead16(core, HERO_Y);
    if (heroX != 1904 || heroY != 1264) {
        fprintf(stderr, "El héroe no alcanzó los límites del mapa 240×160 (x=%d y=%d).\n", heroX, heroY);
        closeCore(core);
        return 1;
    }
    if (pixels[144 * WIDTH + 224] == background) {
        fprintf(stderr, "La cámara no mantuvo visible al héroe en la esquina inferior derecha.\n");
        closeCore(core);
        return 1;
    }
    if (pixels[80 * WIDTH + 160] == background) {
        fprintf(stderr, "El tile no llegó a (160,120) tras limitar la cámara al mapa (x=%d y=%d).\n", heroX, heroY);
        closeCore(core);
        return 1;
    }
    closeCore(core);
    puts("MgbaLargeMapHarness: OK — scripts setpos/spawn en coordenadas completas, cámara y límites del mundo en mGBA.");
    return 0;
}
