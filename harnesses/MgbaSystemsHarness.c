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
    for (const unsigned char* byte = (const unsigned char*) text; *byte; ++byte) {
        hash = (hash ^ *byte) * 16777619u;
    }
    return hash ? hash : 1u;
}

static void runFrames(struct mCore* core, int frames) {
    for (int i = 0; i < frames; ++i) core->runFrame(core);
}

static void tap(struct mCore* core, uint16_t key) {
    core->setKeys(core, key);
    runFrames(core, 12);
    core->setKeys(core, 0);
    runFrames(core, 12);
}

static uint8_t sram8(struct mCore* core, uint32_t offset) {
    return (uint8_t) core->busRead8(core, SRAM_BASE + offset);
}

static uint32_t sram32(struct mCore* core, uint32_t offset) {
    return (uint32_t) core->busRead8(core, SRAM_BASE + offset)
            | ((uint32_t) core->busRead8(core, SRAM_BASE + offset + 1) << 8)
            | ((uint32_t) core->busRead8(core, SRAM_BASE + offset + 2) << 16)
            | ((uint32_t) core->busRead8(core, SRAM_BASE + offset + 3) << 24);
}

static int savedValue(struct mCore* core, const char* key, int32_t* result) {
    uint32_t wanted = hashText(key);
    unsigned count = sram8(core, 14) | ((unsigned) sram8(core, 15) << 8);
    if (count > 128) return 0;
    for (unsigned i = 0; i < count; ++i) {
        uint32_t offset = 16 + i * 8;
        if (sram32(core, offset) != wanted) continue;
        *result = (int32_t) sram32(core, offset + 4);
        return 1;
    }
    return 0;
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaSystemsHarness sistemas.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-systems-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    uint32_t pixels[WIDTH * HEIGHT] = {0};
    core->setVideoBuffer(core, (color_t*) pixels, WIDTH);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de sistemas.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return 1;
    }
    core->reset(core);
    /* Start each run from a clean SRAM image; this harness tests writes, not .sav reuse. */
    for (unsigned i = 0; i < 4; ++i) core->busWrite8(core, SRAM_BASE + i, 0);
    runFrames(core, 12);
    if (sram8(core, 0) != 0x41 || sram8(core, 1) != 0x42
            || sram8(core, 2) != 0x53 || sram8(core, 3) != 0x47) {
        fprintf(stderr, "El guardado automático de inicio no escribió SRAM.\n");
        return 1;
    }

    int32_t value = 0;
    tap(core, 1u << 0); /* A runs guarded actions and starts the battle */
    tap(core, 1u << 0); /* Turn 1 */
    tap(core, 1u << 0); /* Turn 2 wins */
    runFrames(core, 4);

    if (!savedValue(core, "confirmed", &value) || value != 7) {
        fprintf(stderr, "La condición de bandera verdadera no ejecutó la acción.\n");
        return 1;
    }
    if (savedValue(core, "should_skip", &value)) {
        fprintf(stderr, "La condición falsa ejecutó un bloque que debía saltarse.\n");
        return 1;
    }
    if (!savedValue(core, "Potion", &value) || value != 2) {
        fprintf(stderr, "El inventario no persistió la cantidad de objetos.\n");
        return 1;
    }
    if (!savedValue(core, "power", &value) || value != 22) {
        fprintf(stderr, "La lectura de tabla no guardó el valor numérico.\n");
        return 1;
    }
    if (!savedValue(core, "strong", &value) || value != 1) {
        fprintf(stderr, "La comparación numérica de variable no ejecutó el bloque en mGBA.\n");
        return 1;
    }
    int hasWins = savedValue(core, "VICTORIAS", &value);
    if (!hasWins || value != 1) {
        fprintf(stderr, "El combate no terminó en victoria o el autosave no persistió el resultado (wins=%d value=%d keys=%u panel=%08x).\n",
                hasWins, value, (unsigned) sram8(core, 14) | ((unsigned) sram8(core, 15) << 8), pixels[15 * WIDTH + 13]);
        return 1;
    }
    tap(core, 1u << 0); /* Dismiss the victory message */
    tap(core, 1u << 2); /* SELECT opens the inventory message */
    if (pixels[110 * WIDTH + 6] == 0) {
        fprintf(stderr, "El bloque Abrir inventario no dibujó la ventana.\n");
        return 1;
    }
    tap(core, 1u << 0); /* Dismiss inventory */
    tap(core, 1u << 6); /* Use one Potion: consume a unit and raise salud by 20. */
    tap(core, 1u << 6);
    tap(core, 1u << 6); /* No inventory remains, so the third use is skipped. */
    if (!savedValue(core, "Potion", &value) || value != 0
            || !savedValue(core, "salud", &value) || value != 40) {
        fprintf(stderr, "Usar objeto no consumió dos unidades ni aplicó su efecto (salud=%d).\n", value);
        return 1;
    }
    tap(core, 1u << 5); /* Equip Sword in the named Arma slot. */
    if (!savedValue(core, "Sword", &value) || value != 0
            || !savedValue(core, "Arma", &value) || (uint32_t) value != hashText("Sword")) {
        fprintf(stderr, "Equipar no movió Sword a la ranura Arma (valor=%d).\n", value);
        return 1;
    }
    tap(core, 1u << 7); /* Run script bytecode on DOWN */
    runFrames(core, 120); /* Long block redraws while creating and removing entities. */
    int hasDownProbe = savedValue(core, "down_probe", &value); int downProbe = value;
    int hasGold = savedValue(core, "gold", &value); int gold = value;
    int hasScripted = savedValue(core, "scripted", &value); int scripted = value;
    int hasPotion = savedValue(core, "Potion +", &value); int potion = value;
    int hasFollow = savedValue(core, "script_follow", &value); int follow = value;
    if (sram8(core, 10) != 100 || sram8(core, 11) != 0 || sram8(core, 12) != 78
            || !hasDownProbe || downProbe != 1
            || !hasGold || gold != 4 || !hasScripted || scripted != 1
            || !hasPotion || potion != 2 || !hasFollow || follow != 1) {
        fprintf(stderr, "Script: pos=%u,%u hero=%u,%u speed=%u down=%d/%d gold=%d/%d flag=%d/%d potion=%d/%d follow=%d/%d.\n",
                (unsigned) sram8(core, 10), (unsigned) sram8(core, 12),
                core->busRead16(core, 0x02000000u), core->busRead16(core, 0x02000002u),
                core->busRead16(core, 0x0200000Cu), hasDownProbe, downProbe, hasGold, gold,
                hasScripted, scripted, hasPotion, potion, hasFollow, follow);
        return 1;
    }
    uint32_t emptyPixel = pixels[78 * WIDTH + 200];
    if (pixels[78 * WIDTH + 108] == emptyPixel || pixels[78 * WIDTH + 128] != emptyPixel
            || pixels[108 * WIDTH + 188] == emptyPixel) {
        fprintf(stderr, "spawn/remove no dejó la primera copia y la plantilla, o no quitó la última (p=%08x,%08x,%08x bg=%08x).\n",
                pixels[78 * WIDTH + 108], pixels[78 * WIDTH + 128], pixels[108 * WIDTH + 188], emptyPixel);
        return 1;
    }
    tap(core, 1u << 0); /* A interacts with the spawned Loot template */
    if (!savedValue(core, "clone_interacted", &value) || value != 1) {
        fprintf(stderr, "La copia dinámica no recibió la interacción de su plantilla.\n");
        return 1;
    }
    tap(core, 1u << 4); /* Run the long script on RIGHT. */
    unsigned wideValueCount = sram8(core, 14) | ((unsigned) sram8(core, 15) << 8);
    if (wideValueCount <= 32 || !savedValue(core, "long_count", &value) || value != 80
            || !savedValue(core, "long_done", &value) || value != 1
            || !savedValue(core, "wide39", &value) || value != 39) {
        fprintf(stderr, "El script largo no ejecutó saltos superiores al índice 31 ni guardó más de 32 variables (n=%u).\n",
                wideValueCount);
        return 1;
    }
    tap(core, 1u << 2); /* Inventory includes script-given items, even after instruction 32. */
    if (pixels[110 * WIDTH + 6] == 0 || pixels[120 * WIDTH + 102] == pixels[130 * WIDTH + 102]) {
        fprintf(stderr, "El inventario no dibujó el objeto añadido después de la instrucción 32.\n");
        return 1;
    }
    tap(core, 1u << 0); /* Dismiss inventory */
    tap(core, 1u << 1); /* Open the choice menu */
    tap(core, 1u << 7); /* Move selection to option 2 */
    tap(core, 1u << 0); /* Store option 2 */
    if (!savedValue(core, "selection", &value) || value != 2) {
        fprintf(stderr, "El menú no guardó la segunda opción en SRAM.\n");
        return 1;
    }
    if (!savedValue(core, "menu_follow", &value) || value != 1) {
        fprintf(stderr, "El menú no continuó los bloques ni ramificó con la opción elegida.\n");
        return 1;
    }
    if (pixels[120 * WIDTH + 14] == pixels[115 * WIDTH + 14]) {
        fprintf(stderr, "Abrir equipo no mostró su lista de ranuras en la ROM.\n");
        return 1;
    }
    tap(core, 1u << 0); /* Dismiss the equipment list. */
    tap(core, 1u << 3); /* Run a script scene transition on START */
    if (!savedValue(core, "script_scene_entered", &value) || value != 1) {
        fprintf(stderr, "El script no cambió a la escena destino ni ejecutó sus eventos de inicio.\n");
        return 1;
    }
    int textGlyph = 0;
    uint32_t messageFill = pixels[112 * WIDTH + 8];
    for (int y = 120; y < 125; ++y) {
        for (int x = 14; x < 18; ++x) if (pixels[y * WIDTH + x] != messageFill) textGlyph = 1;
    }
    if (pixels[110 * WIDTH + 6] == 0 || !textGlyph) {
        fprintf(stderr, "El diálogo enlazado a texto de tabla no se dibujó desde la ROM.\n");
        return 1;
    }
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
    puts("MgbaSystemsHarness: OK — scripts largos, entidades, objetos de catálogo, diálogos de tabla, menús, combate y SRAM en mGBA.");
    return 0;
}
