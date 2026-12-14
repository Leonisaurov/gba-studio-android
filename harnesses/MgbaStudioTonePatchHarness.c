#include <stdio.h>
#include <stdlib.h>
#include <mgba/core/core.h>
#include <mgba-util/audio-buffer.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

static mColor canvas[240*160];
static struct mCore* openCore(const char* path) {
    struct mCore* core = GBACoreCreate();
    if (!core) return NULL;
    core->opts.useBios = false;
    core->opts.skipBios = true;
    core->opts.volume = 0x100;
    core->opts.sampleRate = 32768;
    core->opts.audioBuffers = 2048;
    mCoreInitConfig(core, "gba-studio-audio-test");
    mCoreConfigLoadDefaults(&core->config, &core->opts);
    if (!core->init(core)) return NULL;
    mCoreLoadForeignConfig(core, &core->config);
    core->setVideoBuffer(core,canvas,240);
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

struct Metrics {int frames, edges;};
static struct Metrics measure(const char* path){
    struct Metrics m={0};
    struct mCore* core=openCore(path);
    if(!core)return m;
    struct mAudioBuffer* audio=core->getAudioBuffer(core);
    if(!audio || audio->channels!=2){closeCore(core);return m;}
    for(int i=0;i<50;i++){core->runFrame(core);mAudioBufferClear(audio);}
    short pcm[4096];
    int above=0;
    for(int f=0;f<28;f++){
        core->setKeys(core,f==0?(1u<<1):0);
        core->runFrame(core);
        int n=(int)mAudioBufferRead(audio,pcm,2048);
        int lo=32767,hi=-32768;
        for(int j=0;j<n;j++){
            if(pcm[j*audio->channels]<lo)lo=pcm[j*audio->channels];
            if(pcm[j*audio->channels]>hi)hi=pcm[j*audio->channels];
        }
        if(n>0&&hi-lo>100)m.frames++;
        // Same early two-frame window for both tones, before either can
        // expire. Hysteresis avoids counting ringing around PCM edges.
        if(f>=1&&f<=2&&n>0&&hi-lo>100){
            int mid=(hi+lo)/2, margin=(hi-lo)/5;
            for(int j=0;j<n;j++){
                if(pcm[j*audio->channels]>=mid+margin&&!above){m.edges++;above=1;}
                if(pcm[j*audio->channels]<=mid-margin)above=0;
            }
        }
    }
    closeCore(core);
    return m;
}
int main(int argc,char**argv){
    if(argc!=3)return 2;
    struct Metrics a=measure(argv[1]),b=measure(argv[2]);
    printf("PCM base %d frames / %d edges; patched %d frames / %d edges\n",a.frames,a.edges,b.frames,b.edges);
    if(a.frames<3||a.frames>7||b.frames<a.frames+8||b.edges*10<a.edges*16||b.edges*10>a.edges*24||a.edges<5)return 1;
    puts("STUDIO_AUTHORED_TONE_BPS_CHANGES_PCM_PITCH_AND_DURATION_OK");
    return 0;
}
