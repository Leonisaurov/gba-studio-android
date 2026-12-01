/* GBA Studio Android bridge for the MPL-2.0 mGBA core. */
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>

#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba/core/blip_buf.h>
#include <mgba-util/vfs.h>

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
