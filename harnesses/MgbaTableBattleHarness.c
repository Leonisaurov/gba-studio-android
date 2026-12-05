#include <stdio.h>
#include <stdint.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define WIDTH 240
#define HEIGHT 160
#define SRAM_BASE 0x0E000000u

static uint32_t hashText(const char* text) {
    uint32_t hash = 2166136261u;
    for (const unsigned char* byte = (const unsigned char*) text; *byte; ++byte) hash = (hash ^ *byte) * 16777619u;
    return hash ? hash : 1u;
}
static void runFrames(struct mCore* core, int frames) { for (int i = 0; i < frames; ++i) core->runFrame(core); }
static void tap(struct mCore* core, uint16_t key) {
    core->setKeys(core, key); runFrames(core, 12); core->setKeys(core, 0); runFrames(core, 12);
}
static uint8_t sram8(struct mCore* core, uint32_t offset) { return (uint8_t) core->busRead8(core, SRAM_BASE + offset); }
static uint32_t sram32(struct mCore* core, uint32_t offset) {
    return (uint32_t) sram8(core, offset) | ((uint32_t) sram8(core, offset + 1) << 8)
            | ((uint32_t) sram8(core, offset + 2) << 16) | ((uint32_t) sram8(core, offset + 3) << 24);
}
static int savedValue(struct mCore* core, const char* key, int32_t* result) {
    uint32_t wanted = hashText(key);
    unsigned count = sram8(core, 14) | ((unsigned) sram8(core, 15) << 8);
    if (count > 128) return 0;
    for (unsigned i = 0; i < count; ++i) {
        uint32_t offset = 16 + i * 8;
        if (sram32(core, offset) == wanted) { *result = (int32_t) sram32(core, offset + 4); return 1; }
    }
    return 0;
}
static int expectValue(struct mCore* core, const char* key, int32_t expected, const char* step) {
    int32_t actual = 0;
    if (!savedValue(core, key, &actual) || actual != expected) {
        fprintf(stderr, "%s: %s=%d, esperado %d.\n", step, key, actual, (int) expected);
        return 0;
    }
    return 1;
}
static void closeCore(struct mCore* core) { mCoreConfigDeinit(&core->config); core->deinit(core); }

int main(int argc, char** argv) {
    if (argc != 2) { fprintf(stderr, "Uso: MgbaTableBattleHarness combate-tabla.gba\n"); return 2; }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false; core->opts.skipBios = true; core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-table-battle-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) { fprintf(stderr, "mGBA rechazó la ROM de combate por tabla.\n"); closeCore(core); return 1; }
    core->reset(core);
    for (unsigned i = 0; i < 4; ++i) core->busWrite8(core, SRAM_BASE + i, 0);
    runFrames(core, 60);
    tap(core, 1u << 0); /* La interacción del héroe inicia el encuentro. */
    if (pixels[12 * WIDTH + 10] == pixels[0]) {
        fprintf(stderr, "La interacción no inició ni dibujó el combate vinculado a la tabla.\n"); closeCore(core); return 1;
    }

    tap(core, 1u << 4); tap(core, 1u << 0); /* Selección y ataque de la segunda unidad. */
    if (!expectValue(core, "BATTLEHP_battle-table_unit-rival-1", 15, "Primer ataque")) { closeCore(core); return 1; }
    tap(core, 1u << 7); tap(core, 1u << 7); tap(core, 1u << 7); tap(core, 1u << 0); /* La primera espera. */
    if (!expectValue(core, "BATTLEHP_battle-table_unit-player-1", 28, "Contraataques rivales")) { closeCore(core); return 1; }
    tap(core, 1u << 4); tap(core, 1u << 6); tap(core, 1u << 6); tap(core, 1u << 0); /* Cura a su compañera. */
    if (!expectValue(core, "BATTLEHP_battle-table_unit-player-1", 40, "Acción de curación")) { closeCore(core); return 1; }
    tap(core, 1u << 6); tap(core, 1u << 0); /* Ataque de la primera unidad. */
    if (!expectValue(core, "BATTLEHP_battle-table_unit-rival-1", 0, "Segundo ataque")) { closeCore(core); return 1; }
    if (!expectValue(core, "BATTLEHP_battle-table_unit-player-1", 34, "Contraataque final")) { closeCore(core); return 1; }
    tap(core, 1u << 0); /* En el siguiente turno elimina al rival restante. */

    int32_t value = 0;
    if (!savedValue(core, "VICTORIAS", &value) || value != 1) {
        fprintf(stderr, "El combate por equipos no terminó en victoria (VICTORIAS=%d).\n", value); closeCore(core); return 1;
    }
    if (!savedValue(core, "BATTLEHP_battle-table_unit-player-1", &value) || value != 34) {
        fprintf(stderr, "La unidad herida no guardó la vitalidad esperada tras la curación (HP=%d).\n", value); closeCore(core); return 1;
    }
    if (!savedValue(core, "BATTLEHP_battle-table_unit-player-2", &value) || value != 40) {
        fprintf(stderr, "La unidad médica no conservó su vitalidad (HP=%d).\n", value); closeCore(core); return 1;
    }
    int rivalOneSaved = savedValue(core, "BATTLEHP_battle-table_unit-rival-1", &value);
    int rivalOneHp = value;
    int rivalTwoSaved = savedValue(core, "BATTLEHP_battle-table_unit-rival-2", &value);
    int rivalTwoHp = value;
    if (!rivalOneSaved || rivalOneHp != 0 || !rivalTwoSaved || rivalTwoHp != 0) {
        fprintf(stderr, "La victoria no guardó ambos rivales (rival1=%d/%d rival2=%d/%d).\n",
                rivalOneSaved, rivalOneHp, rivalTwoSaved, rivalTwoHp);
        closeCore(core); return 1;
    }
    closeCore(core);
    puts("MgbaTableBattleHarness: OK — selección de unidad y acciones, curación, victoria y vitalidad en SRAM.");
    return 0;
}
