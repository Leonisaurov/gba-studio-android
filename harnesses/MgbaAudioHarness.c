#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba/core/blip_buf.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define SOUND1CNT_H 0x04000062u
#define SOUND1CNT_X 0x04000064u
#define SOUNDCNT_X 0x04000084u

static int runAudioFrames(struct mCore* core, int frames, uint16_t* master,
                          uint16_t* frequency, uint16_t* envelope,
                          int* channelSeen) {
    short samples[4096];
    int audible = 0;
    for (int frame = 0; frame < frames; ++frame) {
        core->runFrame(core);
        *master = (uint16_t) core->busRead16(core, SOUNDCNT_X);
        *frequency = (uint16_t) core->busRead16(core, SOUND1CNT_X);
        *envelope = (uint16_t) core->busRead16(core, SOUND1CNT_H);
        if ((*master & 0x0001u) != 0) *channelSeen = 1;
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

static void closeCore(struct mCore* core) {
    mCoreConfigDeinit(&core->config);
    core->deinit(core);
}

int main(int argc, char** argv) {
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaAudioHarness archivo.gba\n");
        return 2;
    }
    struct mCore* core = GBACoreCreate();
    if (!core) return 1;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-audio-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return 1;
    mCoreLoadForeignConfig(core, &core->config);
    blip_set_rates(core->getAudioChannel(core, 0), core->frequency(core), 32768);
    blip_set_rates(core->getAudioChannel(core, 1), core->frequency(core), 32768);
    struct VFile* vf = VFileOpen(argv[1], O_RDONLY);
    if (!vf || !core->loadROM(core, vf)) {
        fprintf(stderr, "mGBA rechazó la ROM de audio.\n");
        closeCore(core);
        return 1;
    }

    core->reset(core);
    uint16_t master = 0, frequency = 0, envelope = 0;
    int channelSeen = 0;
    runAudioFrames(core, 12, &master, &frequency, &envelope, &channelSeen);
    core->setKeys(core, 1u << 0); /* A reproduce el tono */
    int audible = runAudioFrames(core, 12, &master, &frequency, &envelope, &channelSeen);
    core->setKeys(core, 0);
    runAudioFrames(core, 2, &master, &frequency, &envelope, &channelSeen);
    /* Frequency and length bits are write-only on GBA; assert channel trigger and PCM. */
    if ((master & 0x0080) == 0 || !channelSeen || (envelope & 0xFF00) != 0xF000 || !audible) {
        fprintf(stderr, "El tono no alcanzó el hardware/salida mGBA (master=%04x freq=%04x len=%04x audible=%d).\n",
                master, frequency, envelope, audible);
        closeCore(core);
        return 1;
    }
    closeCore(core);
    puts("MgbaAudioHarness: OK — un evento activó el canal de tono GBA y produjo muestras PCM en mGBA.");
    return 0;
}
