/* GBA Studio Android bridge for the MPL-2.0 mGBA core. */
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <ctype.h>

#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba/core/blip_buf.h>
#include <mgba-util/vfs.h>
#include <libtcc.h>
#include "gba_c_rom.h"

#define GBA_WIDTH 240
#define GBA_HEIGHT 160
#define AUDIO_CAPACITY 8192

struct AndroidGba {
    struct mCore* core;
    struct mAVStream av;
    uint8_t* rom;
    uint32_t pixels[GBA_WIDTH * GBA_HEIGHT];
    int16_t audio[AUDIO_CAPACITY * 2];
    unsigned audioRead;
    unsigned audioWrite;
    unsigned sampleRate;
    bool configInitialized;
    bool coreInitialized;
};

static void audioRateChanged(struct mAVStream* stream, unsigned rate) {
    struct AndroidGba* gba = (struct AndroidGba*) ((char*) stream - offsetof(struct AndroidGba, av));
    gba->sampleRate = rate;
}

static void postAudioFrame(struct mAVStream* stream, int16_t left, int16_t right) {
    struct AndroidGba* gba = (struct AndroidGba*) ((char*) stream - offsetof(struct AndroidGba, av));
    unsigned next = (gba->audioWrite + 1) % AUDIO_CAPACITY;
    if (next == gba->audioRead) gba->audioRead = (gba->audioRead + 1) % AUDIO_CAPACITY;
    gba->audio[2 * gba->audioWrite] = left;
    gba->audio[2 * gba->audioWrite + 1] = right;
    gba->audioWrite = next;
}

static void destroy(struct AndroidGba* gba) {
    if (!gba) return;
    if (gba->core) {
        if (gba->configInitialized) mCoreConfigDeinit(&gba->core->config);
        if (gba->coreInitialized) gba->core->deinit(gba->core);
        else free(gba->core);
    }
    free(gba->rom);
    free(gba);
}

JNIEXPORT jlong JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativeOpen(JNIEnv* env, jobject self, jbyteArray romArray) {
    (void) self;
    if (!romArray) return 0;
    jsize romSize = (*env)->GetArrayLength(env, romArray);
    if (romSize < 0xC0 || (romSize & (romSize - 1)) != 0) return 0;

    struct AndroidGba* gba = calloc(1, sizeof(*gba));
    if (!gba) return 0;
    gba->rom = malloc((size_t) romSize);
    if (!gba->rom) { destroy(gba); return 0; }
    (*env)->GetByteArrayRegion(env, romArray, 0, romSize, (jbyte*) gba->rom);
    if ((*env)->ExceptionCheck(env)) { destroy(gba); return 0; }

    gba->core = GBACoreCreate();
    if (!gba->core) { destroy(gba); return 0; }
    gba->core->opts.useBios = false;
    gba->core->opts.skipBios = true;
    gba->core->opts.volume = 0x100;
    gba->core->opts.audioBuffers = 2048;
    mCoreInitConfig(gba->core, "gba-studio");
    gba->configInitialized = true;
    mCoreConfigLoadDefaults(&gba->core->config, &gba->core->opts);
    if (!gba->core->init(gba->core)) { destroy(gba); return 0; }
    gba->coreInitialized = true;
    mCoreLoadForeignConfig(gba->core, &gba->core->config);
    gba->av.audioRateChanged = audioRateChanged;
    gba->av.postAudioFrame = postAudioFrame;
    gba->core->setAVStream(gba->core, &gba->av);

    struct VFile* vf = VFileFromConstMemory(gba->rom, (size_t) romSize);
    if (!vf || !gba->core->loadROM(gba->core, vf)) {
        if (vf) vf->close(vf);
        destroy(gba);
        return 0;
    }
    gba->core->setVideoBuffer(gba->core, (color_t*) gba->pixels, GBA_WIDTH);
    gba->core->reset(gba->core);
    return (jlong) (intptr_t) gba;
}

JNIEXPORT void JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativeClose(JNIEnv* env, jobject self, jlong handle) {
    (void) env; (void) self;
    destroy((struct AndroidGba*) (intptr_t) handle);
}

JNIEXPORT void JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativeSetKeys(JNIEnv* env, jobject self, jlong handle, jint keys) {
    (void) env; (void) self;
    struct AndroidGba* gba = (struct AndroidGba*) (intptr_t) handle;
    if (gba) gba->core->setKeys(gba->core, (uint32_t) keys & 0x03FFu);
}

JNIEXPORT jboolean JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativeStep(JNIEnv* env, jobject self, jlong handle, jintArray output) {
    (void) self;
    struct AndroidGba* gba = (struct AndroidGba*) (intptr_t) handle;
    if (!gba || !output || (*env)->GetArrayLength(env, output) < GBA_WIDTH * GBA_HEIGHT) return JNI_FALSE;
    gba->core->runFrame(gba->core);
    jint frame[GBA_WIDTH * GBA_HEIGHT];
    for (unsigned i = 0; i < GBA_WIDTH * GBA_HEIGHT; ++i) {
        uint32_t c = gba->pixels[i];
        uint32_t red = c & 0xFFu;
        uint32_t green = (c >> 8) & 0xFFu;
        uint32_t blue = (c >> 16) & 0xFFu;
        frame[i] = (jint) (0xFF000000u | (red << 16) | (green << 8) | blue);
    }
    (*env)->SetIntArrayRegion(env, output, 0, GBA_WIDTH * GBA_HEIGHT, frame);
    return (*env)->ExceptionCheck(env) ? JNI_FALSE : JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativePullAudio(JNIEnv* env, jobject self, jlong handle, jshortArray output) {
    (void) self;
    struct AndroidGba* gba = (struct AndroidGba*) (intptr_t) handle;
    if (!gba || !output) return 0;
    jsize capacity = (*env)->GetArrayLength(env, output) / 2;
    unsigned count = (gba->audioWrite + AUDIO_CAPACITY - gba->audioRead) % AUDIO_CAPACITY;
    if (count > (unsigned) capacity) count = (unsigned) capacity;
    jshort samples[AUDIO_CAPACITY * 2];
    for (unsigned i = 0; i < count; ++i) {
        samples[2 * i] = gba->audio[2 * gba->audioRead];
        samples[2 * i + 1] = gba->audio[2 * gba->audioRead + 1];
        gba->audioRead = (gba->audioRead + 1) % AUDIO_CAPACITY;
    }
    (*env)->SetShortArrayRegion(env, output, 0, (jsize) (count * 2), samples);
    return (jint) (count * 2);
}

JNIEXPORT jint JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativeGetAudioRate(JNIEnv* env, jobject self, jlong handle) {
    (void) env; (void) self;
    struct AndroidGba* gba = (struct AndroidGba*) (intptr_t) handle;
    return gba && gba->sampleRate ? (jint) gba->sampleRate : 32768;
}

struct TccMessage { char text[512]; };

static void tccMessage(void* opaque, const char* message) {
    struct TccMessage* result = (struct TccMessage*) opaque;
    if (!result || !message || result->text[0]) return;
    snprintf(result->text, sizeof(result->text), "%s", message);
}

static void throwCompileError(JNIEnv* env, const char* message) {
    jclass type = (*env)->FindClass(env, "java/lang/IllegalArgumentException");
    if (type) (*env)->ThrowNew(env, type, message && *message ? message : "No se pudo compilar la ROM GBA.");
}

static int rejectFloatSyntax(const char* source, char* error, size_t capacity) {
    enum { CODE, LINE_COMMENT, BLOCK_COMMENT, STRING, CHARACTER } state = CODE;
    const unsigned char* p = (const unsigned char*)source;
    while (*p) {
        if (state == LINE_COMMENT) { if (*p == '\n') state = CODE; ++p; continue; }
        if (state == BLOCK_COMMENT) {
            if (p[0] == '*' && p[1] == '/') { state = CODE; p += 2; }
            else ++p;
            continue;
        }
        if (state == STRING || state == CHARACTER) {
            if (*p == '\\' && p[1]) p += 2;
            else { if ((state == STRING && *p == '"') || (state == CHARACTER && *p == '\'')) state = CODE; ++p; }
            continue;
        }
        if (p[0] == '/' && p[1] == '/') { state = LINE_COMMENT; p += 2; continue; }
        if (p[0] == '/' && p[1] == '*') { state = BLOCK_COMMENT; p += 2; continue; }
        if (*p == '"') { state = STRING; ++p; continue; }
        if (*p == '\'') { state = CHARACTER; ++p; continue; }
        if (isalpha(*p) || *p == '_') {
            const unsigned char* start = p++;
            size_t length;
            while (isalnum(*p) || *p == '_') ++p;
            length = (size_t)(p - start);
            if ((length == 5 && !memcmp(start, "float", 5)) || (length == 6 && !memcmp(start, "double", 6))) {
                snprintf(error, capacity, "El GBA no tiene coprocesador de coma flotante: usa enteros o punto fijo en lugar de float/double.");
                return 1;
            }
            continue;
        }
        if (isdigit(*p) || (*p == '.' && isdigit(p[1]))) {
            const unsigned char* start = p;
            int isHex = p[0] == '0' && (p[1] == 'x' || p[1] == 'X');
            int floating = 0;
            while (isalnum(*p) || *p == '.' || ((*p == '+' || *p == '-') && p > start
                    && (p[-1] == 'e' || p[-1] == 'E' || p[-1] == 'p' || p[-1] == 'P'))) {
                if (*p == '.' || (!isHex && (*p == 'e' || *p == 'E')) || (isHex && (*p == 'p' || *p == 'P'))) floating = 1;
                ++p;
            }
            if (floating) {
                snprintf(error, capacity, "El GBA no tiene coprocesador de coma flotante: usa enteros o punto fijo.");
                return 1;
            }
            continue;
        }
        ++p;
    }
    return 0;
}

static uint8_t* readFileBytes(const char* path, size_t* outSize) {
    FILE* input = fopen(path, "rb");
    long length;
    uint8_t* bytes;
    if (!input) return NULL;
    if (fseek(input, 0, SEEK_END) != 0 || (length = ftell(input)) < 0 || fseek(input, 0, SEEK_SET) != 0) {
        fclose(input); return NULL;
    }
    if (length > 8 * 1024 * 1024) { fclose(input); return NULL; }
    bytes = (uint8_t*)malloc((size_t)length ? (size_t)length : 1);
    if (!bytes) { fclose(input); return NULL; }
    if ((size_t)length && fread(bytes, 1, (size_t)length, input) != (size_t)length) {
        free(bytes); fclose(input); return NULL;
    }
    fclose(input);
    *outSize = (size_t)length;
    return bytes;
}

JNIEXPORT jbyteArray JNICALL
Java_studio_gba_app_NativeGbaEmulator_nativeCompileGbaC(JNIEnv* env, jclass type,
        jstring gameSource, jstring runtimePath, jstring includePath, jstring libraryPath, jstring elfPath) {
    (void)type;
    const char *source = NULL, *runtimeFile = NULL, *includes = NULL, *library = NULL, *output = NULL;
    char compileError[512] = {0};
    size_t runtimeSize = 0, elfSize = 0;
    uint8_t *runtimeBytes = NULL, *elfBytes = NULL, *romBytes = NULL;
    char *combined = NULL;
    TCCState* state = NULL;
    jbyteArray result = NULL;
    struct TccMessage tccError = {{0}};

    if (!gameSource || !runtimePath || !includePath || !libraryPath || !elfPath) {
        throwCompileError(env, "Faltan datos para compilar la ROM."); return NULL;
    }
    source = (*env)->GetStringUTFChars(env, gameSource, NULL);
    runtimeFile = (*env)->GetStringUTFChars(env, runtimePath, NULL);
    includes = (*env)->GetStringUTFChars(env, includePath, NULL);
    library = (*env)->GetStringUTFChars(env, libraryPath, NULL);
    output = (*env)->GetStringUTFChars(env, elfPath, NULL);
    if (!source || !runtimeFile || !includes || !library || !output) goto cleanup;
    if (strlen(source) > 131072u) { snprintf(compileError, sizeof(compileError), "El código fuente supera el límite de 128 KiB."); goto fail; }
    if (rejectFloatSyntax(source, compileError, sizeof(compileError))) goto fail;

    runtimeBytes = readFileBytes(runtimeFile, &runtimeSize);
    if (!runtimeBytes || runtimeSize > 256u * 1024u) { snprintf(compileError, sizeof(compileError), "No se pudo cargar el runtime del SDK GBA."); goto fail; }
    combined = (char*)malloc(runtimeSize + strlen(source) + 256u);
    if (!combined) { snprintf(compileError, sizeof(compileError), "No hay memoria suficiente para compilar."); goto fail; }
    memcpy(combined, runtimeBytes, runtimeSize);
    combined[runtimeSize] = '\n';
    snprintf(combined + runtimeSize + 1, strlen(source) + 255u,
            "#define GBA_SDK_CODE_MODE 1\n%s\n", source);

    state = tcc_new();
    if (!state) { snprintf(compileError, sizeof(compileError), "No se pudo iniciar TinyCC."); goto fail; }
    tcc_set_error_func(state, &tccError, tccMessage);
    tcc_set_options(state, "-O2 -nostdlib -nostdinc -static -marm -mcpu=arm7tdmi -Wl,-Ttext=0x08000100 -Wl,-Tdata=0x02000000");
    if (tcc_add_include_path(state, includes) < 0 || tcc_set_output_type(state, TCC_OUTPUT_EXE) < 0
            || tcc_compile_string(state, combined) < 0 || tcc_add_file(state, library) < 0
            || tcc_output_file(state, output) < 0) {
        snprintf(compileError, sizeof(compileError), "%s", tccError.text[0] ? tccError.text : "Error de compilación C.");
        goto fail;
    }
    elfBytes = readFileBytes(output, &elfSize);
    if (!elfBytes) { snprintf(compileError, sizeof(compileError), "TinyCC no produjo una ROM ejecutable."); goto fail; }
    romBytes = gbaRomFromElf(elfBytes, elfSize, compileError, sizeof(compileError));
    if (!romBytes) goto fail;
    result = (*env)->NewByteArray(env, GBA_C_ROM_SIZE);
    if (!result) goto cleanup;
    (*env)->SetByteArrayRegion(env, result, 0, GBA_C_ROM_SIZE, (const jbyte*)romBytes);
    if ((*env)->ExceptionCheck(env)) result = NULL;
    goto cleanup;

fail:
    throwCompileError(env, compileError[0] ? compileError : "Error de compilación C.");
cleanup:
    if (state) tcc_delete(state);
    if (source) (*env)->ReleaseStringUTFChars(env, gameSource, source);
    if (runtimeFile) (*env)->ReleaseStringUTFChars(env, runtimePath, runtimeFile);
    if (includes) (*env)->ReleaseStringUTFChars(env, includePath, includes);
    if (library) (*env)->ReleaseStringUTFChars(env, libraryPath, library);
    if (output) (*env)->ReleaseStringUTFChars(env, elfPath, output);
    free(runtimeBytes); free(elfBytes); free(romBytes); free(combined);
    return result;
}
