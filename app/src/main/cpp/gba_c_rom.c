#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include "gba_c_rom.h"

#define C_ROM_SIZE GBA_C_ROM_SIZE
#define C_ROM_DATA_OFFSET 0x003C0000u
#define C_ROM_CODE_LIMIT C_ROM_DATA_OFFSET
#define GBA_EWRAM_BASE 0x02000000u
#define GBA_ROM_BASE 0x08000000u

static uint16_t read16le(const uint8_t* p) {
    return (uint16_t)(p[0] | ((uint16_t)p[1] << 8));
}

static uint32_t read32le(const uint8_t* p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static void write32le(uint8_t* p, uint32_t value) {
    p[0] = (uint8_t)value; p[1] = (uint8_t)(value >> 8);
    p[2] = (uint8_t)(value >> 16); p[3] = (uint8_t)(value >> 24);
}

static const uint8_t NINTENDO_LOGO[156] = {
    0x24,0xFF,0xAE,0x51,0x69,0x9A,0xA2,0x21,0x3D,0x84,0x82,0x0A,0x84,0xE4,0x09,0xAD,
    0x11,0x24,0x8B,0x98,0xC0,0x81,0x7F,0x21,0xA3,0x52,0xBE,0x19,0x93,0x09,0xCE,0x20,
    0x10,0x46,0x4A,0x4A,0xF8,0x27,0x31,0xEC,0x58,0xC7,0xE8,0x33,0x82,0xE3,0xCE,0xBF,
    0x85,0xF4,0xDF,0x94,0xCE,0x4B,0x09,0xC1,0x94,0x56,0x8A,0xC0,0x13,0x72,0xA7,0xFC,
    0x9F,0x84,0x4D,0x73,0xA3,0xCA,0x9A,0x61,0x58,0x97,0xA3,0x27,0xFC,0x03,0x98,0x76,
    0x23,0x1D,0xC7,0x61,0x03,0x04,0xAE,0x56,0xBF,0x38,0x84,0x00,0x40,0xA7,0x0E,0xFD,
    0xFF,0x52,0xFE,0x03,0x6F,0x95,0x30,0xF1,0x97,0xFB,0xC0,0x85,0x60,0xD6,0x80,0x25,
    0xA9,0x63,0xBE,0x03,0x01,0x4E,0x38,0xE2,0xF9,0xA2,0x34,0xFF,0xBB,0x3E,0x03,0x44,
    0x78,0x00,0x90,0xCB,0x88,0x11,0x3A,0x94,0x65,0xC0,0x7C,0x63,0x87,0xF0,0x3C,0xAF,
    0xD6,0x25,0xE4,0x8B,0x38,0x0A,0xAC,0x72,0x21,0xD4,0xF8,0x07
};

uint8_t* gbaRomFromElf(const uint8_t* elf, size_t elfSize, char* error, size_t errorCapacity) {
    uint8_t* rom;
    uint32_t entry, phoff, phentsize, phnum;
    unsigned i, dataSegments = 0;
    uint32_t dataMemorySize = 0;
    if (elfSize < 52 || memcmp(elf, "\x7F" "ELF", 4) || elf[4] != 1 || elf[5] != 1 || read16le(elf + 18) != 40) {
        snprintf(error, errorCapacity, "El compilador no produjo un ELF ARM de 32 bits válido."); return NULL;
    }
    entry = read32le(elf + 24);
    phoff = read32le(elf + 28);
    phentsize = read16le(elf + 42);
    phnum = read16le(elf + 44);
    if (phentsize < 32 || phnum == 0 || phoff > elfSize || (uint64_t)phoff + (uint64_t)phentsize * phnum > elfSize) {
        snprintf(error, errorCapacity, "La ROM generada tiene una tabla ELF inválida."); return NULL;
    }
    if ((entry & 3u) || entry < GBA_ROM_BASE + 0x100u || entry >= GBA_ROM_BASE + C_ROM_CODE_LIMIT) {
        snprintf(error, errorCapacity, "El punto de entrada del código quedó fuera de la ROM GBA."); return NULL;
    }
    rom = (uint8_t*)calloc(1, C_ROM_SIZE);
    if (!rom) { snprintf(error, errorCapacity, "No hay memoria suficiente para generar la ROM."); return NULL; }
    for (i = 0; i < phnum; ++i) {
        const uint8_t* ph = elf + phoff + (size_t)i * phentsize;
        uint32_t type = read32le(ph);
        uint32_t offset = read32le(ph + 4);
        uint32_t address = read32le(ph + 8);
        uint32_t fileSize = read32le(ph + 16);
        uint32_t memorySize = read32le(ph + 20);
        if (type != 1) continue;
        if (offset > elfSize || fileSize > elfSize - offset || fileSize > memorySize) {
            free(rom); snprintf(error, errorCapacity, "Un segmento de código salió de los límites del ELF."); return NULL;
        }
        if (address >= GBA_ROM_BASE && address - GBA_ROM_BASE < C_ROM_CODE_LIMIT
                && fileSize <= C_ROM_CODE_LIMIT - (address - GBA_ROM_BASE)) {
            memcpy(rom + (address - GBA_ROM_BASE), elf + offset, fileSize);
        } else if (address == GBA_EWRAM_BASE) {
            if (++dataSegments > 1 || memorySize > 0x30000u || fileSize > 0x40000u) {
                free(rom); snprintf(error, errorCapacity, "Los datos globales exceden el espacio reservado de EWRAM."); return NULL;
            }
            dataMemorySize = memorySize;
            memcpy(rom + C_ROM_DATA_OFFSET, elf + offset, fileSize);
        } else {
            free(rom); snprintf(error, errorCapacity, "El proyecto usa un segmento de memoria que la toolchain GBA no puede empaquetar."); return NULL;
        }
    }
    rom[0] = 0x2E; rom[1] = 0; rom[2] = 0; rom[3] = 0xEA;
    memcpy(rom + 4, NINTENDO_LOGO, sizeof(NINTENDO_LOGO));
    memcpy(rom + 0xA0, "GBA STUDIO C", 12);
    memcpy(rom + 0xB0, "GBC0", 4);
    memcpy(rom + 0xB4, "01", 2);
    write32le(rom + 0xB8, dataMemorySize);
    rom[0xB2] = 0x96;
    rom[0xBC] = 0;
    {
        unsigned sum = 0, n;
        /* Skip BIOS setup differences: establish a known IWRAM stack then jump to C. */
        write32le(rom + 0xC0, 0xE59FD000u); /* ldr sp, [pc] */
        write32le(rom + 0xC4, 0xE59FF004u); /* ldr pc, [pc, #4] */
        write32le(rom + 0xC8, 0x03007F00u);
        write32le(rom + 0xCC, 0u);
        write32le(rom + 0xD0, entry);
        for (n = 0xA0; n <= 0xBC; ++n) sum += rom[n];
        rom[0xBD] = (uint8_t)(-(sum + 0x19u));
    }
    return rom;
}
