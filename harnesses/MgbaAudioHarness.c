#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <mgba/core/core.h>
#include <mgba/core/blip_buf.h>
#include <mgba/gba/core.h>
#include <mgba/internal/gba/gba.h>
#include <mgba-util/vfs.h>

#define SOUNDCNT_X 0x04000084u

static color_t canvas[240*160];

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
    core->setVideoBuffer(core,canvas,240);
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

struct Score { int early, lateAudible, channels; };
static struct Score measure(const char* path){
    struct Score out={0};
    struct mCore* core=openCore(path);
    if(!core)return out;
    short left[2048], discard[2048];
    int above=0;
    for(int f=0;f<85;f++){
        core->runFrame(core);
        out.channels |= core->busRead16(core,SOUNDCNT_X)&3u;
        struct blip_t* a=core->getAudioChannel(core,0), *b=core->getAudioChannel(core,1);
        int n=blip_samples_avail(a);
        if(n>2048)n=2048;
        n=blip_read_samples(a,left,n,0);
        blip_read_samples(b,discard,n,0);
        int lo=32767,hi=-32768;
        for(int j=0;j<n;j++){if(left[j]<lo)lo=left[j];if(left[j]>hi)hi=left[j];}
        if(hi-lo<100)continue;
        if(f>=45&&f<=55)out.lateAudible++;
        if(f<11||f>13)continue;
        const int mid=(hi+lo)/2, margin=(hi-lo)/5;
        for(int j=0;j<n;j++){
            if(left[j]>=mid+margin&&!above){above=1;out.early++;}
            if(left[j]<=mid-margin)above=0;
        }
    }
    closeCore(core);
    return out;
}
static int verifyScorePatch(const char* base,const char* patched){
    struct Score a=measure(base),b=measure(patched);
    printf("Música PCM: flancos %d → %d; cuadros tardíos activos %d → %d; solo canal 2: %d/%d\n",
            a.early,b.early,a.lateAudible,b.lateAudible,a.channels,b.channels);
    if(a.channels!=2||b.channels!=2||a.early<12||b.early*10<a.early*17
            ||b.early*10>a.early*23||a.lateAudible||b.lateAudible<9)return 1;
    puts("STUDIO_AUTHORED_MUSIC_BPS_NATIVE_PITCH_REST_AND_CHANNEL_OK");
    return 0;
}


struct Sample { int activeFrames, audibleFrames, edges, other, maxRange; };
static struct Sample measureSample(const char* path,uint16_t input){
    struct Sample out={0};
    struct mCore* core=openCore(path);
    if(!core)return out;
    struct blip_t* left=core->getAudioChannel(core,0);
    struct blip_t* right=core->getAudioChannel(core,1);
    short pcm[2048], scratch[2048];
    int above=0;
    for(int f=-50;f<28;f++){
        core->setKeys(core,f==0?input:0);
        core->runFrame(core);
        int available=blip_samples_avail(left);
        if(available>2048)available=2048;
        int n=blip_read_samples(left,pcm,available,0);
        blip_read_samples(right,scratch,n,0);
        if(f<0)continue;
        uint16_t status=core->busRead16(core,SOUNDCNT_X);
        if(status&4u)out.activeFrames++;
        out.other|=status&11u;
        int lo=32767,hi=-32768;
        for(int i=0;i<n;i++){if(pcm[i]<lo)lo=pcm[i];if(pcm[i]>hi)hi=pcm[i];}
        if(n>0&&hi-lo>out.maxRange)out.maxRange=hi-lo;
        if(n<1||hi-lo<8)continue;
        out.audibleFrames++;
        if(f<1||f>2)continue;
        const int mid=(hi+lo)/2,margin=(hi-lo)/5;
        for(int i=0;i<n;i++){
            if(pcm[i]>=mid+margin&&!above){above=1;out.edges++;}
            else if(pcm[i]<=mid-margin)above=0;
        }
    }
    closeCore(core);
    return out;
}
static int verifySamplePatch(const char* base,const char* patched){
    struct Sample a=measureSample(base,1u),b=measureSample(patched,1u),wrong=measureSample(patched,1u<<1);
    printf("Muestra PCM: canal %d -> %d cuadros, audible %d -> %d, flancos %d -> %d, botón B %d/%d; amplitud %d/%d\n",
            a.activeFrames,b.activeFrames,a.audibleFrames,b.audibleFrames,a.edges,b.edges,
            wrong.activeFrames,wrong.audibleFrames,a.maxRange,b.maxRange);
    if(a.other||b.other||wrong.other||wrong.activeFrames||wrong.audibleFrames||
       a.activeFrames<6||a.activeFrames>9||b.activeFrames-a.activeFrames<5||b.activeFrames-a.activeFrames>8||
       a.audibleFrames<6||b.audibleFrames<a.audibleFrames+5||
       a.edges<5||b.edges*10<a.edges*17||b.edges*10>a.edges*23)return 1;
    puts("STUDIO_AUTHORED_SAMPLE_BPS_NATIVE_PCM_RATE_DURATION_BUTTON_OK");
    return 0;
}

static int verifySampleButtonPatch(const char* base,const char* patched){
    struct Sample a=measureSample(base,1u),b=measureSample(patched,1u<<6);
    struct Sample before=measureSample(base,1u<<6),after=measureSample(patched,1u);
    if(a.other||b.other||before.other||after.other||
       a.activeFrames<6||a.audibleFrames<6||a.edges<5||
       a.activeFrames!=b.activeFrames||a.audibleFrames!=b.audibleFrames||
       a.maxRange!=b.maxRange||a.edges!=b.edges||
       before.activeFrames||before.audibleFrames||after.activeFrames||after.audibleFrames)return 1;
    printf("STUDIO_AUTHORED_SAMPLE_BUTTON_NATIVE_PCM_A_TO_UP_OK %d %d\n",a.activeFrames,a.audibleFrames);
    return 0;
}

// mGBA rotates the four active wave words as samples are consumed. Compare
// all 32 nibbles in playback order up to that cyclic rotation.
static unsigned waveNibble(const uint32_t* words,unsigned i){
    return (words[i/8]>>(4*((i%8)^1)))&15u;
}
static int waveMatches(const uint32_t* observed,const uint32_t* expected){
    for(unsigned shift=0;shift<32;shift++){
        unsigned i=0;
        while(i<32&&waveNibble(observed,i)==waveNibble(expected,(i+shift)%32))i++;
        if(i==32)return 1;
    }
    return 0;
}

// Inspect the uploaded PSG waveform bank while the CPU runs the authored event.
static int measureWaveBank(const char* path,uint16_t key,const uint32_t expected[4]){
    struct mCore* core=openCore(path);
    if(!core)return -1;
    struct GBA* gba=core->board;
    int active=0, mismatch=0;
    for(int f=-50;f<20;f++){
        core->setKeys(core,f==0?key:0);
        core->runFrame(core);
        if(f<0||!(core->busRead16(core,SOUNDCNT_X)&4u))continue;
        active++;
        if(!waveMatches(gba->audio.psg.ch3.wavedata32+4,expected)){
            if(!mismatch)fprintf(stderr,"Wave bank %d unexpected: %08x %08x %08x %08x\n",gba->audio.psg.ch3.bank, gba->audio.psg.ch3.wavedata32[4],gba->audio.psg.ch3.wavedata32[5],gba->audio.psg.ch3.wavedata32[6],gba->audio.psg.ch3.wavedata32[7]);
            mismatch=1;
        }
    }
    closeCore(core);
    return mismatch?-1:active;
}

static int verifySampleWaveformPatch(const char* base,const char* patched){
    const uint32_t before[]={0x76543210,0xFEDCBA98,0x789ABCDE,0x00123456};
    const uint32_t after[]={0x7654321F,0x0EDCBA98,0x7654321F,0x0EDCBA98};
    int a=measureWaveBank(base,1u,before),b=measureWaveBank(patched,1u,after);
    if(a<6||a>9||a!=b||measureWaveBank(patched,2u,after)!=0)return 1;
    printf("STUDIO_AUTHORED_SAMPLE_WAVEFORM_NATIVE_UPLOAD_BANK_EXACT_OK %d\n",a);
    return 0;
}

static int verifyPlaybackPatch(const char* base,const char* patched){
    struct Score a=measure(base),b=measure(patched);
    printf("Reproducción PCM: canales %d → %d, cuadros tardíos activos %d → %d\n",
            a.channels,b.channels,a.lateAudible,b.lateAudible);
    if(a.channels!=1||b.channels!=2||a.early<12||a.early!=b.early
            ||a.lateAudible||b.lateAudible<9)return 1;
    puts("STUDIO_AUTHORED_MUSIC_PLAYBACK_NATIVE_CHANNEL_AND_LOOP_OK");
    return 0;
}

static int verifyGroupedMusicPatch(const char* base,const char* patched){
    struct Score a=measure(base),b=measure(patched);
    printf("Música agrupada PCM: canales %d → %d, flancos %d → %d, cuadros tardíos activos %d → %d\n",
            a.channels,b.channels,a.early,b.early,a.lateAudible,b.lateAudible);
    if(a.channels!=1||b.channels!=2||a.early<12||b.early*10<a.early*17
            ||b.early*10>a.early*23||a.lateAudible||b.lateAudible<9)return 1;
    puts("STUDIO_AUTHORED_GROUPED_MUSIC_NATIVE_PITCH_CHANNEL_LOOP_OK");
    return 0;
}

int main(int argc, char** argv) {
    if(argc==4&&!strcmp(argv[1],"--grouped-music-bps"))return verifyGroupedMusicPatch(argv[2],argv[3]);
    if(argc==4&&!strcmp(argv[1],"--playback-bps"))return verifyPlaybackPatch(argv[2],argv[3]);
    if(argc==4&&!strcmp(argv[1],"--sample-bps"))return verifySamplePatch(argv[2],argv[3]);
    if(argc==4&&!strcmp(argv[1],"--sample-button-bps"))return verifySampleButtonPatch(argv[2],argv[3]);
    if(argc==4&&!strcmp(argv[1],"--sample-waveform-bps"))return verifySampleWaveformPatch(argv[2],argv[3]);
    if(argc==3)return verifyScorePatch(argv[1],argv[2]);
    if (argc != 2) {
        fprintf(stderr, "Uso: MgbaAudioHarness audio.gba\n");
        return 2;
    }
    if (!checkMusic(argv[1]) || !checkTone(argv[1]) || !checkSample(argv[1])) return 1;
    puts("MgbaAudioHarness: OK — dos pistas simultáneas con repetición, tono y muestra produjeron PCM en mGBA.");
    return 0;
}
