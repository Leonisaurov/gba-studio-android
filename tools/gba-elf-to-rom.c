#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <stddef.h>
#include "../app/src/main/cpp/gba_c_rom.h"

int main(int argc, char** argv) {
    FILE* input;
    FILE* output;
    long length;
    uint8_t* elf;
    uint8_t* rom;
    char error[512] = {0};
    if (argc != 3) { fprintf(stderr, "Uso: gba-elf-to-rom entrada.elf salida.gba\n"); return 2; }
    input = fopen(argv[1], "rb");
    if (!input || fseek(input, 0, SEEK_END) || (length = ftell(input)) < 0 || fseek(input, 0, SEEK_SET)) {
        fprintf(stderr, "No se pudo leer el ELF de entrada.\n"); if (input) fclose(input); return 1;
    }
    elf = (uint8_t*)malloc((size_t)length);
    if (!elf || fread(elf, 1, (size_t)length, input) != (size_t)length) {
        fprintf(stderr, "No se pudo cargar el ELF de entrada.\n"); free(elf); fclose(input); return 1;
    }
    fclose(input);
    rom = gbaRomFromElf(elf, (size_t)length, error, sizeof(error));
    free(elf);
    if (!rom) { fprintf(stderr, "%s\n", error); return 1; }
    output = fopen(argv[2], "wb");
    if (!output || fwrite(rom, 1, GBA_C_ROM_SIZE, output) != GBA_C_ROM_SIZE) {
        fprintf(stderr, "No se pudo escribir la ROM de salida.\n"); if (output) fclose(output); free(rom); return 1;
    }
    fclose(output); free(rom);
    return 0;
}
