#ifndef GBA_STUDIO_GBA_C_ROM_H
#define GBA_STUDIO_GBA_C_ROM_H
#include <stddef.h>
#include <stdint.h>
#define GBA_C_ROM_SIZE (4u * 1024u * 1024u)
uint8_t* gbaRomFromElf(const uint8_t* elf, size_t elfSize, char* error, size_t errorCapacity);
#endif
