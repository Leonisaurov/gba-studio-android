#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define SRAM_BASE 0x0E000000u
#define SAVE_SLOT_BYTES 8192u
#define SAVE_BANK_BYTES 4096u
#define SAVE_HEADER_BYTES 16u

int main(int argc, char** argv) {
    if (argc != 2) { fprintf(stderr, "Uso: MgbaCSourceHarness juego-c.gba\n"); return 2; }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-c-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*)pixels, WIDTH);
    struct VFile* file = VFileOpen(argv[1], O_RDONLY);
    if (!file || !core->loadROM(core, file)) {
        fprintf(stderr, "mGBA rechazó la ROM generada desde C.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    for (unsigned i = 0; i < 4u * SAVE_SLOT_BYTES; ++i) core->busWrite8(core, SRAM_BASE + i, 0);
    core->reset(core);
    for (int i = 0; i < 60; ++i) core->runFrame(core);
    uint32_t background = pixels[0];
    if (pixels[10 * WIDTH + 10] == background || pixels[30 * WIDTH + 30] == background
            || pixels[51 * WIDTH + 50] == background || pixels[70 * WIDTH + 70] == background
            || pixels[20 * WIDTH + 100] == background || pixels[20 * WIDTH + 101] != background
            || pixels[40 * WIDTH + 120] == background
            || pixels[40 * WIDTH + 145] == background || pixels[40 * WIDTH + 147] == background
            || pixels[40 * WIDTH + 145] == pixels[40 * WIDTH + 147]
            || pixels[20 * WIDTH + 100] == pixels[40 * WIDTH + 120]
            || pixels[150 * WIDTH + 200] != pixels[150 * WIDTH + 201]
            || pixels[150 * WIDTH + 201] == pixels[150 * WIDTH + 202]
            || pixels[150 * WIDTH + 203] == background
            || pixels[150 * WIDTH + 203] == pixels[150 * WIDTH + 201]
            || pixels[150 * WIDTH + 203] == pixels[150 * WIDTH + 202]
            || pixels[150 * WIDTH + 220] != pixels[150 * WIDTH + 201]
            || pixels[112 * WIDTH + 16] == background || pixels[120 * WIDTH + 190] == background
            || core->busRead32(core, 0x0203FBFCu) < 2u) {
        int32_t pc = -1, r0 = -1;
        core->readRegister(core, "pc", &pc);
        core->readRegister(core, "r0", &r0);
        fprintf(stderr, "La ROM C no inicializó datos, memoria, gráficos, escena, cámara, depuración o SRAM (bg=%08x state=%08x green=%08x red=%08x save=%08x camera=%08x rect=%08x line=%08x text=%08x blit=%08x tile=%08x sprite=%08x right0=%08x right1=%08x pc=%08x r0=%08x mode=%04x vcount=%04x header=%08x ewram=%08x,%08x,%08x,%08x debug=%u).\n",
                background, pixels[150 * WIDTH + 200], pixels[150 * WIDTH + 201], pixels[150 * WIDTH + 202],
                pixels[150 * WIDTH + 203], pixels[150 * WIDTH + 220],
                pixels[10 * WIDTH + 10], pixels[30 * WIDTH + 30], pixels[51 * WIDTH + 50], pixels[70 * WIDTH + 70],
                pixels[20 * WIDTH + 100], pixels[40 * WIDTH + 120],
                pixels[40 * WIDTH + 145], pixels[40 * WIDTH + 147],
                (unsigned)pc, (unsigned)r0,
                core->busRead16(core, 0x04000000), core->busRead16(core, 0x04000006),
                core->busRead32(core, 0x080000B8), core->busRead32(core, 0x02000000),
                core->busRead32(core, 0x020000BC), core->busRead32(core, 0x020000C8),
                core->busRead32(core, 0x02030000), core->busRead32(core, 0x0203FBFCu));
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    uint32_t debugSequence = core->busRead32(core, 0x0203FBFCu);
    uint32_t lastDebugSlot = 0x0203FC00u + (debugSequence % 16u) * 64u;
    char debugText[60] = {0};
    for (unsigned i = 0; i < sizeof(debugText) - 1u; ++i) {
        debugText[i] = (char)core->busRead8(core, lastDebugSlot + 4u + i);
        if (!debugText[i]) break;
    }
    if (debugSequence < 7u || strcmp(debugText, "stdout> score=00123 hex=0X2A bin=0b101 char=! signed=+00042") != 0) {
        fprintf(stderr, "La consola stdout de C no llegó al mailbox de mGBA: seq=%u texto=%s.\n", debugSequence, debugText);
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->setKeys(core, 1u << 0);
    for (int i = 0; i < 12; ++i) core->runFrame(core);
    if (pixels[90 * WIDTH + 90] == background) {
        int32_t pc = -1, frame = -1, r11 = -1;
        core->readRegister(core, "pc", &pc);
        core->readRegister(core, "r11", &r11);
        core->readRegister(core, "r0", &frame);
        fprintf(stderr, "La ROM C no leyó el botón A (pc=%08x r0=%08x r11=%08x locals=%08x,%08x,%08x keys=%04x vcount=%04x).\n",
                (unsigned)pc, (unsigned)frame, (unsigned)r11,
                core->busRead32(core, (uint32_t)r11 - 4), core->busRead32(core, (uint32_t)r11 - 12),
                core->busRead32(core, (uint32_t)r11 - 16), core->busRead16(core, 0x04000130),
                core->busRead16(core, 0x04000006));
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->reset(core);
    for (int i = 0; i < 60; ++i) core->runFrame(core);
    if (pixels[150 * WIDTH + 203] != pixels[150 * WIDTH + 201]) {
        fprintf(stderr, "El guardado C no sobrevivió a un reinicio de la ROM.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    core->busWrite8(core, SRAM_BASE + SAVE_SLOT_BYTES + SAVE_BANK_BYTES + SAVE_HEADER_BYTES, 0);
    core->reset(core);
    for (int i = 0; i < 60; ++i) core->runFrame(core);
    if (pixels[150 * WIDTH + 203] != pixels[30 * WIDTH + 30]) {
        fprintf(stderr, "El guardado C no recuperó la copia anterior tras dañar el checksum.\n");
        mCoreConfigDeinit(&core->config); core->deinit(core); return 1;
    }
    mCoreConfigDeinit(&core->config); core->deinit(core);
    printf("MgbaCSourceHarness: OK bg=%08x\n", background);
    return 0;
}
