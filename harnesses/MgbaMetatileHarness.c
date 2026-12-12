#include <mgba/flags.h>
#include <mgba/gba/core.h>
#include <mgba/core/core.h>
#include <mgba/core/log.h>
#include <mgba-util/vfs.h>
#include <fcntl.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#define FIELD 0x080565c9u
#define ROOM 0x0104u
#define LOWER 0x0004u

static void muted(struct mLogger*s,int c,enum mLogLevel l,const char*f,va_list a){(void)s;(void)c;(void)l;(void)f;(void)a;}
static void run(struct mCore*c,int keys,unsigned n){c->setKeys(c,(unsigned)keys);for(unsigned i=0;i<n;i++)c->runFrame(c);}
static uint32_t sb(struct mCore*c){
    uint32_t p=c->busRead32(c,0x03005008);
    if(p<0x02000000||p>0x0203fff0)return 0;
    return p;
}
static unsigned map(struct mCore*c){uint32_t p=sb(c);return p?c->busRead16(c,p+4):~0u;}
static int cursor(struct mCore*c,int index){uint32_t p=sb(c);return p?(int16_t)c->busRead16(c,p+2u*index):-999;}
static int field(struct mCore*c){return c->busRead32(c,0x030030f4)==FIELD;}
static int step(struct mCore*c,int key,int x,int y){
    unsigned m=map(c);
    for(unsigned i=0;i<40;i++){
        run(c,key,1);
        if((cursor(c,0)==x&&cursor(c,1)==y)||map(c)!=m){run(c,0,24);return 1;}
    }
    run(c,0,24);return 0;
}
int main(int argc,char**argv){
    if(argc!=3)return 2;
    FILE*f=fopen(argv[2],"r");if(!f)return 3;
    uint16_t keys[6300]={0};unsigned i,k;char line[128];
    while(fgets(line,sizeof(line),f))
        if(sscanf(line,"K%u:%x",&i,&k)==2&&i<6300)
            for(unsigned j=i;j<6300;j++)keys[j]=(uint16_t)k;
    fclose(f);
    struct mLogger logger={.log=muted};mLogSetDefaultLogger(&logger);
    struct mCore*c=GBACoreCreate();if(!c||!c->init(c))return 4;
    mCoreInitConfig(c,NULL);
    struct VFile*v=VFileOpen(argv[1],O_RDONLY);if(!v||!c->loadROM(c,v))return 5;
    color_t pixels[240*160];c->setVideoBuffer(c,pixels,240);c->reset(c);
    int fail=0;
    for(i=0;i<6300;i++)run(c,keys[i],1);
    if(map(c)!=ROOM || !field(c) || cursor(c,0)!=6 || cursor(c,1)!=6){fail=6;goto done;}
    /* Focus the visual check on a settled room. Output a checksum, no screen. */
    uint64_t hash=1469598103934665603ull;
    for(unsigned j=0;j<240*160;j++){hash^=(uint64_t)pixels[j];hash*=1099511628211ull;}
    printf("raster:%016llx\n",(unsigned long long)hash);
    if(!step(c,16,7,6)||cursor(c,0)!=7||cursor(c,1)!=6){fail=7;goto done;}
    if(!step(c,16,8,6)||cursor(c,0)!=8||cursor(c,1)!=6){fail=8;goto done;}
    // Exactly same down-key and duration in each independent trial. Observe every frame.
    int hit=0;
    for(i=0;i<18;i++){run(c,128,1);hit|=cursor(c,0)==8&&cursor(c,1)==7;}
    run(c,0,24);
    const int y=7;
    if(!hit || map(c)!=ROOM || cursor(c,0)!=8 || cursor(c,1)!=y){fail=9;goto done;}
    puts("movement reached edited cell");
    if(!step(c,16,9,y)||cursor(c,0)!=9||cursor(c,1)!=y){fail=10;goto done;}
    if(!step(c,16,10,y)||cursor(c,0)!=10||cursor(c,1)!=y){fail=11;goto done;}
    for(int r=y-1;r>=2;r--){
        if(!step(c,64,10,r)){fail=12;goto done;}
        if(r!=2 && (map(c)!=ROOM||cursor(c,0)!=10||cursor(c,1)!=r)){fail=13;goto done;}
    }
    run(c,32,12); /* DOWN_LEFT_STAIR_WARP is direction-gated west. */
    run(c,0,250);
    if(map(c)!=LOWER||!field(c)){fail=14;goto done;}
    puts("stock stair reached lower floor");
done:
    if(fail)fprintf(stderr,"step %d failed: coords (%d,%d), room %d\n",fail,cursor(c,0),cursor(c,1),map(c)==ROOM);
    c->unloadROM(c);c->deinit(c);return fail;
}
