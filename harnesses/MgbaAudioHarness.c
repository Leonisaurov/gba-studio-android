#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/core/blip_buf.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define SOUNDCNT_X 0x04000084u

static struct mCore* openCore(const char* path) {
    struct mCore* core = GBACoreCreate();
    if (!core) return NULL;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-audio-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return NULL;
    mCoreLoadForeignConfig(core, &core->config);
    blip_set_rates(core->getAudioChannel(core, 0), core->frequency(core), 32768);
    blip_set_rates(core->getAudioChannel(core, 1), core->frequency(core), 32768);
    struct VFile* vf = VFileOpen(path, O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de audio.\n");
        mCoreConfigDeinit(&core->config);
        core->deinit(core);
        return NULL;
    }
    core->reset(core);
    return core;
}

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

static int runAudioFrames(struct mCore* core, int frames, uint16_t keys,
                          uint16_t activeChannel, int* channelSeen,
                          uint16_t* master) {
    short samples[4096];
    int audible = 0;
    core->setKeys(core, keys);
    for (int frame = 0; frame < frames; ++frame) {
        core->runFrame(core);
        *master = (uint16_t) core->busRead16(core, SOUNDCNT_X);
        if ((*master & activeChannel) != 0) *channelSeen = 1;
        struct blip_t* left = core->getAudioChannel(core, 0);
        struct blip_t* right = core->getAudioChannel(core, 1);
        int available = blip_samples_avail(left);
        int rightAvailable = blip_samples_avail(right);
        if (rightAvailable < available) available = rightAvailable;
        if (available > 2048) available = 2048;
        int count = blip_read_samples(left, samples, available, 1);
        blip_read_samples(right, samples + 1, count, 1);
        for (int i = 0; i < count * 2; ++i) if (samples[i] != 0) audible = 1;
    }
    return audible;
}

static int checkMusic(const char* path) {
    struct mCore* core = openCore(path);
    if (!core) return 0;
    int channelOneSeen = 0;
    int channelTwoSeen = 0;
    uint16_t master = 0;
    int channelOneAudible = runAudioFrames(core, 12, 0, 0x0001u, &channelOneSeen, &master);
    int channelTwoAudible = runAudioFrames(core, 60, 0, 0x0002u, &channelTwoSeen, &master);
    closeCore(core);
    if (!channelOneAudible || !channelOneSeen || !channelTwoAudible || !channelTwoSeen
            || (master & 0x0082u) != 0x0082u) {
        fprintf(stderr, "Las pistas no mantuvieron los canales 1 y 2 con PCM (master=%04x ch1=%d/%d ch2=%d/%d).\n",
                master, channelOneSeen, channelOneAudible, channelTwoSeen, channelTwoAudible);
        return 0;
    }
    return 1;
}

static int checkTone(const char* path) {
    struct mCore* core = openCore(path);
    if (!core) return 0;
    int ignoredChannel = 0;
    uint16_t master = 0;
    runAudioFrames(core, 50, 0, 0x0001u, &ignoredChannel, &master);
    int channelSeen = 0;
    int audible = runAudioFrames(core, 12, 1u << 0, 0x0001u, &channelSeen, &master);
    closeCore(core);
    if (!audible || !channelSeen || (master & 0x0080u) == 0) {
        fprintf(stderr, "El efecto de tono no produjo PCM en mGBA (master=%04x active=%d pcm=%d).\n",
                master, channelSeen, audible);
        return 0;
    }
    return 1;
}

static int checkSample(const char* path) {
    struct mCore* core = openCore(path);
    if (!core) return 0;
    int ignoredChannel = 0;
    uint16_t master = 0;
    runAudioFrames(core, 50, 0, 0x0004u, &ignoredChannel, &master);
    int channelSeen = 0;
    int audible = runAudioFrames(core, 12, 1u << 1, 0x0004u, &channelSeen, &master);
    closeCore(core);
    if (!audible || !channelSeen || (master & 0x0080u) == 0) {
        fprintf(stderr, "La muestra no activó el canal de onda 3 o no produjo PCM (master=%04x active=%d pcm=%d).\n",
                master, channelSeen, audible);
        return 0;
    }
    return 1;
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaAudioHarness audio.gba\n");
        return 2;
    }
    if (!checkMusic(argv[1]) || !checkTone(argv[1]) || !checkSample(argv[1])) return 1;
    puts("MgbaAudioHarness: OK — dos pistas simultáneas con repetición, tono y muestra produjeron PCM en mGBA.");
    return 0;
}
