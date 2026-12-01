#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "../app/src/main/cpp/tcc/libtcc.h"

static char* readText(const char* path, size_t* length) {
    FILE* file = fopen(path, "rb");
    long size;
    char* text;
    if (!file || fseek(file, 0, SEEK_END) || (size = ftell(file)) < 0 || fseek(file, 0, SEEK_SET)) {
        if (file) fclose(file); return NULL;
    }
    text = (char*)malloc((size_t)size + 1u);
    if (!text || fread(text, 1, (size_t)size, file) != (size_t)size) {
        free(text); fclose(file); return NULL;
    }
    fclose(file); text[size] = 0; *length = (size_t)size; return text;
}

static void printError(void* opaque, const char* message) {
    FILE* output = (FILE*)opaque;
    fprintf(output ? output : stderr, "%s\n", message);
}

int main(int argc, char** argv) {
    char *runtime, *combined;
    size_t runtimeSize = 0;
    TCCState* state;
    if (argc < 7) {
        fprintf(stderr, "Uso: gba-c-host-compiler runtime.c include-dir libtcc1.a proyecto-dir salida.elf archivo.c [...]\n"); return 2;
    }
    runtime = readText(argv[1], &runtimeSize);
    if (!runtime) { fprintf(stderr, "No se pudo leer el runtime C.\n"); return 1; }
    combined = (char*)malloc(runtimeSize + 32u);
    if (!combined) { free(runtime); return 1; }
    memcpy(combined, runtime, runtimeSize);
    {
        static const char codeMode[] = "\n#define GBA_SDK_CODE_MODE 1\n";
        memcpy(combined + runtimeSize, codeMode, sizeof(codeMode));
    }
    state = tcc_new();
    if (!state) { fprintf(stderr, "No se pudo crear TinyCC.\n"); free(runtime); free(combined); return 1; }
    tcc_set_error_func(state, stderr, printError);
    tcc_set_options(state, "-O2 -nostdlib -nostdinc -static -marm -mcpu=arm7tdmi -Wl,-Ttext=0x08000100 -Wl,-Tdata=0x02000000");
    int failed = tcc_add_include_path(state, argv[2]) < 0
            || tcc_add_include_path(state, argv[4]) < 0
            || tcc_set_output_type(state, TCC_OUTPUT_EXE) < 0
            || tcc_compile_string(state, combined) < 0;
    for (int i = 6; !failed && i < argc; ++i) failed = tcc_add_file(state, argv[i]) < 0;
    if (failed || tcc_add_file(state, argv[3]) < 0 || tcc_output_file(state, argv[5]) < 0) {
        tcc_delete(state); free(runtime); free(combined); return 1;
    }
    tcc_delete(state); free(runtime); free(combined); return 0;
}
