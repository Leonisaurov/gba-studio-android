#include <stdio.h>
#include <string.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>
#define W 240
#define H 160
static color_t one[W*H], two[W*H];
static int render(const char* path,color_t* pixels,int interact,color_t* before){
    struct mCore* c=GBACoreCreate();
    if(!c)return 0;
    c->opts.useBios=false;c->opts.skipBios=true;
    mCoreInitConfig(c,"studio-authored-terrain");
    mCoreConfigLoadDefaults(&c->config,&c->opts);
    if(!c->init(c))return 0;
    mCoreLoadForeignConfig(c,&c->config);
    c->setVideoBuffer(c,pixels,W);
    struct VFile* f=VFileOpen(path,O_RDONLY);
    if(!f||!c->loadROM(c,f)){if(f)f->close(f);mCoreConfigDeinit(&c->config);c->deinit(c);return 0;}
    c->reset(c);
    for(int i=0;i<12;i++)c->runFrame(c);
    if(before)*before=pixels[0];
    if(interact){
        if(interact==2){
            c->setKeys(c,1u<<4);
            for(int i=0;i<38;i++)c->runFrame(c);
        }else if(interact==3){
            c->setKeys(c,1u<<4);
            for(int i=0;i<68;i++)c->runFrame(c);
            c->setKeys(c,1u<<7);
            for(int i=0;i<36;i++)c->runFrame(c);
        }
        c->setKeys(c,interact==5?4:interact==4?2:1);
        for(int i=0;i<12;i++)c->runFrame(c);
    }
    mCoreConfigDeinit(&c->config);c->deinit(c);
    return 1;
}
static int box8(int x,int y,int left,int top) {
    return x>=left&&x<left+8&&y>=top&&y<top+8;
}
static int verifyMove(const char* origin,const char* patched){
    static color_t initial[W*H], check[W*H];
    if(!render(origin,initial,0,NULL)||!render(patched,check,0,NULL)
            ||memcmp(initial,check,sizeof(initial))
            ||!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 18;
    const color_t magenta=mColorFrom555(31u|(31u<<10))&0xffffff;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x;
        int was=box8(x,y,72,40), base=box8(x,y,64,44), moved=box8(x,y,88,8);
        if(((initial[i]&0xffffff)==magenta)!=was
                ||((one[i]&0xffffff)==magenta)!=base
                ||((two[i]&0xffffff)==magenta)!=moved
                ||(!was&&!base&&initial[i]!=one[i])
                ||(!was&&!moved&&initial[i]!=two[i])){
            fprintf(stderr,"unexpected movement pixel %d,%d: %x / %x / %x\n",
                    x,y,(unsigned)initial[i],(unsigned)one[i],(unsigned)two[i]);
            return 19;
        }
    }
    puts("STUDIO_AUTHORED_MOVEMENT_BPS_EXACT_NATIVE_OBJECT_RECTANGLES_OK");
    return 0;
}
static int verifyManualJump(const char* origin,const char* patched){
    static color_t initial[W*H], current[W*H];
    if(!render(origin,initial,0,NULL)||!render(patched,current,0,NULL)
            ||memcmp(initial,current,sizeof(initial)))return 20;
    // SELECT is unrelated to the authored B event. It must not affect either scene.
    if(!render(origin,current,5,NULL)||memcmp(initial,current,sizeof(initial))
            ||!render(patched,current,5,NULL)||memcmp(initial,current,sizeof(initial)))return 21;
    if(!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 22;
    const color_t red=mColorFrom555(31u)&0xffffff, green=mColorFrom555(31u<<5)&0xffffff;
    for(int y=0;y<16;y++)for(int x=0;x<16;x++){
        int i=y*W+x;
        if((one[i]&0xffffff)!=red||(two[i]&0xffffff)!=green
                ||initial[i]==one[i]||initial[i]==two[i]){
            fprintf(stderr,"unexpected scene pixel %d,%d: %x / %x / %x\n",
                    x,y,(unsigned)initial[i],(unsigned)one[i],(unsigned)two[i]);
            return 23;
        }
    }
    puts("STUDIO_AUTHORED_MANUAL_SCENE_JUMP_BPS_NATIVE_BUTTON_AND_DESTINATION_OK");
    return 0;
}
int main(int argc,char**argv){
    if(argc==4&&!strcmp(argv[3],"manual-jump"))return verifyManualJump(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"movement"))return verifyMove(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"variables")){
        if(!render(argv[1],one,0,NULL)||!render(argv[2],two,0,NULL))return 14;
        static const unsigned letterO[]={2,5,5,5,2}, letterK[]={5,5,6,5,5};
        color_t fg=two[120*W+18], bg=two[120*W+14];
        if(fg==bg)return 15;
        for(int row=0;row<5;row++)for(int col=0;col<3;col++){
            const unsigned mask=1u<<(2-col);
            if(two[(120+row)*W+14+col]!=((letterO[row]&mask)?fg:bg)
                    ||two[(120+row)*W+18+col]!=((letterK[row]&mask)?fg:bg))return 16;
        }
        if(one[120*W+15]==fg||one[120*W+18]==fg)return 17;
        puts("STUDIO_AUTHORED_VARIABLE_PATCH_CHANGES_CONDITIONAL_RUNTIME_DIALOGUE_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"portal-moved")){
        color_t base=0,patched=0;
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        if(!render(argv[1],one,1,&base)||!render(argv[2],two,1,&patched)||base!=patched||
           (one[0]&0xffffff)!=red||two[0]!=patched){
            fprintf(stderr,"old portal position: expected red and neutral; got %x/%x\n",(unsigned)one[0],(unsigned)two[0]);
            return 12;
        }
        if(!render(argv[1],one,3,&base)||!render(argv[2],two,3,&patched)||base!=patched||
           one[0]!=base||(two[0]&0xffffff)!=green){
            fprintf(stderr,"new portal position: expected neutral and green; got %x/%x\n",(unsigned)one[0],(unsigned)two[0]);
            return 13;
        }
        puts("STUDIO_MOVED_PORTAL_OLD_POSITION_INACTIVE_AND_NEW_POSITION_WORKS_IN_STOCK_MGBA_OK");
        return 0;
    }
    int portal=argc==4&&!strcmp(argv[3],"portal")?1:
               argc==4&&!strcmp(argv[3],"portal-east")?2:0;
    color_t beforeA=0,beforeB=0;
    if((argc!=3&&argc!=4)||!render(argv[1],one,portal,&beforeA)||!render(argv[2],two,portal,&beforeB))return 2;
    if(portal){
        unsigned old=portal==2?31u<<5:31u, changed=portal==2?31u:31u<<5;
        if(beforeA!=beforeB||beforeA==one[0]||beforeB==two[0]||
                (one[0]&0xFFFFFF)!=(mColorFrom555(old)&0xFFFFFF)||
                (two[0]&0xFFFFFF)!=(mColorFrom555(changed)&0xFFFFFF)){
            fprintf(stderr,"portal baseline=%x/%x land=%x/%x\n",beforeA,beforeB,one[0],two[0]);
            return 10;
        }
        printf("STUDIO_AUTHORED_PORTAL_%s_STOCK_MGBA_OLD_AND_NEW_DESTINATION_OK\n",portal==1?"WEST":"EAST");
        return 0;
    }
    if(argc==4&&(!strcmp(argv[3],"dialogue")||!strcmp(argv[3],"mixed"))){
        int mixed=!strcmp(argv[3],"mixed");
        int mapPixels=0,mapL=W,mapT=H,mapR=-1,mapB=-1;
        color_t oldTile=0,newTile=0;
        // The second glyph changes from 0 (111,101,101,101,111)
        // to 1 (010,110,010,010,111), at fixed coordinates in the authored fixture.
        static const unsigned n0[]={7,5,5,5,7},n1[]={2,6,2,2,7};
        color_t fg=one[120*W+18], bg=one[121*W+19];
        if(fg==bg)return 5;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int i=y*W+x;
            if(x>=18&&x<21&&y>=120&&y<125){
                int bit=1<<(20-x);
                if(one[i]!=((n0[y-120]&bit)?fg:bg)||two[i]!=((n1[y-120]&bit)?fg:bg))return 6;
            }else if(one[i]!=two[i]){
                if(!mixed)return 7;
                if(!mapPixels){oldTile=one[i];newTile=two[i];}
                if(one[i]!=oldTile||two[i]!=newTile)return 8;
                if(x<mapL)mapL=x;
                if(x>mapR)mapR=x;
                if(y<mapT)mapT=y;
                if(y>mapB)mapB=y;
                mapPixels++;
            }
        }
        if(mixed){
            if(mapPixels!=128||mapR-mapL!=15||mapB-mapT!=7){
                fprintf(stderr,"unexpected mixed map diff %d (%d,%d)-(%d,%d)\n",mapPixels,mapL,mapT,mapR,mapB);
                return 9;
            }
            printf("STUDIO_MIXED_BPS_EXACT_GLYPH_AND_128_MAP_PIXELS_OK %d,%d\n",mapL,mapT);
        }else puts("STUDIO_IMPORTED_AUTHORED_DIALOGUE_NATIVE_EXACT_GLYPH_OK");
        return 0;
    }
    int selective=argc==4&&!strcmp(argv[3],"selective");
    int left=W,top=H,right=-1,bottom=-1,count=0;
    color_t before=0,after=0;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x;
        if(one[i]==two[i])continue;
        if(!count){before=one[i];after=two[i];}
        if(one[i]!=before||two[i]!=after)return 3;
        if(x<left)left=x;
        if(x>right)right=x;
        if(y<top)top=y;
        if(y>bottom)bottom=y;
        count++;
    }
    if(count!=(selective?192:128)||right-left!=15||bottom-top!=(selective?15:7)||
            (before&0xffffff)!=(mColorFrom555(31u)&0xffffff)||
            (after&0xffffff)!=(mColorFrom555(31u<<5)&0xffffff)){
        fprintf(stderr,"diff=%d box=(%d,%d)-(%d,%d) colors=%x/%x\n",count,left,top,right,bottom,(unsigned)before,(unsigned)after);
        return 4;
    }
    if(selective){
        for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++)
            if((one[y*W+x]!=two[y*W+x])!=(y<top+8||x<left+8))return 11;
        printf("STUDIO_SELECTIVE_BPS_STOCK_MGBA_EXACT_192_PIXELS_AND_ROCK_UNCHANGED_OK %d,%d\n",left,top);
        return 0;
    }
    printf("STUDIO_AUTHORED_IMPORTED_BPS_STOCK_MGBA_ONLY_128_EXPECTED_PIXELS_OK %d,%d\n",left,top);
    return 0;
}
