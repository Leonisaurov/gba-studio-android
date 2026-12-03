#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160

static int runFrames(struct mCore* core, int frames) {
    for (int i = 0; i < frames; ++i) core->runFrame(core);
    return 0;
}

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

static int heroX(const uint32_t* pixels, uint32_t background) {
    for (int x = 0; x <= WIDTH - 16; ++x) {
        if (pixels[48 * WIDTH + x] != background) return x;
    }
    return -1;
}

static int heroAboveFloorAtLeftEdge(const uint32_t* pixels, uint32_t background) {
    for (int y = 0; y < 48; ++y) {
        for (int x = 0; x < 16; ++x) {
            if (pixels[y * WIDTH + x] != background) return 1;
        }
    }
    return 0;
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaPhysicsHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-physics-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de física.\n");
        closeCore(core);
        return 1;
    }
    core->reset(core);
    runFrames(core, 30);
    uint32_t background = pixels[0];
    uint32_t idleColor = pixels[48 * WIDTH + 40];
    if (idleColor == background || pixels[47 * WIDTH + 40] != background) {
        fprintf(stderr, "La gravedad no asentó al héroe sobre la plataforma (bg=%08x y47=%08x y48=%08x).\n",
                background, pixels[47 * WIDTH + 40], idleColor);
        closeCore(core);
        return 1;
    }

    core->setKeys(core, 1u << 0); /* A salta */
    runFrames(core, 8);
    if (pixels[40 * WIDTH + 40] == background) {
        fprintf(stderr, "El botón A no elevó al héroe desde el suelo.\n");
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 0);
    runFrames(core, 45);
    if (pixels[48 * WIDTH + 40] == background || pixels[40 * WIDTH + 40] != background) {
        fprintf(stderr, "El héroe no volvió a aterrizar en la plataforma después del salto.\n");
        closeCore(core);
        return 1;
    }

    core->setKeys(core, 1u << 5); /* facing left uses its custom sprite */
    runFrames(core, 4);
    int foundLeftSprite = 0;
    for (int y = 48; y < 64; ++y) {
        for (int x = 0; x < 80; ++x) {
            uint32_t pixel = pixels[y * WIDTH + x];
            if (pixel != background && pixel != idleColor) foundLeftSprite = 1;
        }
    }
    if (!foundLeftSprite) {
        fprintf(stderr, "La cruceta izquierda no seleccionó el sprite direccional propio.\n");
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 1u << 5);
    runFrames(core, 6);
    int directionalX1 = heroX(pixels, background);
    uint32_t directionalFrame1 = directionalX1 >= 0 ? pixels[48 * WIDTH + directionalX1] : background;
    runFrames(core, 6);
    int directionalX2 = heroX(pixels, background);
    uint32_t directionalFrame2 = directionalX2 >= 0 ? pixels[48 * WIDTH + directionalX2] : background;
    if (directionalFrame1 == background || directionalFrame2 == background
            || directionalFrame1 == directionalFrame2) {
        fprintf(stderr, "La caminata no alternó los fotogramas propios de la izquierda (%08x/%08x).\n",
                directionalFrame1, directionalFrame2);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 0);
    runFrames(core, 8);

    core->setKeys(core, 1u << 4); /* avanzar sobre la superficie rugosa */
    runFrames(core, 8);
    int positionWithInput = heroX(pixels, background);
    core->setKeys(core, 0);
    runFrames(core, 8);
    int positionAfterRelease = heroX(pixels, background);
    if (positionWithInput < 0 || positionAfterRelease - positionWithInput > 2) {
        fprintf(stderr, "La fricción rugosa no detuvo el deslizamiento (entrada=%d suelto=%d).\n",
                positionWithInput, positionAfterRelease);
        closeCore(core);
        return 1;
    }

    core->setKeys(core, 1u << 4); /* caminar a la derecha */
    int moved = 0;
    uint32_t animationColor1 = 0;
    uint32_t animationColor2 = 0;
    for (int frame = 0; frame < 48; ++frame) {
        core->runFrame(core);
        for (int x = 56; x < WIDTH - 16; ++x) {
            uint32_t pixel = pixels[48 * WIDTH + x];
            if (pixel != background) moved = 1;
            if (pixel != background && pixel != idleColor) {
                if (animationColor1 == 0) animationColor1 = pixel;
                else if (pixel != animationColor1) animationColor2 = pixel;
            }
        }
        if (animationColor2 != 0) break;
    }
    if (!moved || animationColor1 == 0 || animationColor2 == 0) {
        fprintf(stderr, "El movimiento lateral o los dos fotogramas no se ejecutaron (moved=%d frames=%08x/%08x).\n",
                moved, animationColor1, animationColor2);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 0);
    runFrames(core, 2);

    core->setKeys(core, 1u << 4);
    runFrames(core, 90);
    int rightEdgeX = heroX(pixels, background);
    if (rightEdgeX != WIDTH - 16) {
        fprintf(stderr, "El héroe rebasó o no alcanzó el límite derecho (x=%d).\n", rightEdgeX);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 1u << 5);
    runFrames(core, 90);
    int leftEdgeX = heroX(pixels, background);
    if (leftEdgeX != 0) {
        fprintf(stderr, "El héroe rebasó o no alcanzó el límite izquierdo (x=%d).\n", leftEdgeX);
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 0);
    runFrames(core, 2);
    core->setKeys(core, (1u << 5) | (1u << 0)); /* Saltar contra la esquina inferior izquierda. */
    runFrames(core, 8);
    if (!heroAboveFloorAtLeftEdge(pixels, background)) {
        fprintf(stderr, "La esquina inferior izquierda impidió saltar o dibujar al héroe.\n");
        closeCore(core);
        return 1;
    }
    core->setKeys(core, 0);
    runFrames(core, 45);
    if (heroX(pixels, background) != 0 || pixels[48 * WIDTH] == background) {
        fprintf(stderr, "El héroe no aterrizó dentro del límite izquierdo tras el salto de esquina.\n");
        closeCore(core);
        return 1;
    }
    closeCore(core);
    puts("MgbaPhysicsHarness: OK — ciclos direccionales, salto, fricción, límites y esquina en mGBA.");
    return 0;
}
