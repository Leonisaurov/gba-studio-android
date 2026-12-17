#include <stdio.h>
#include <string.h>
#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>
#define W 240
#define H 160
static color_t one[W*H], two[W*H];
static struct mCore* startCore(const char* path,color_t* pixels){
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
    return c;
}
static void endCore(struct mCore* c){
    mCoreConfigDeinit(&c->config);
    c->deinit(c);
}
static int render(const char* path,color_t* pixels,int interact,color_t* before){
    struct mCore* c=startCore(path,pixels);
    if(!c)return 0;
    if(before)*before=pixels[0];
    if(interact){
        if(interact==2){
            c->setKeys(c,1u<<4);
            for(int i=0;i<38;i++)c->runFrame(c);
        }else if(interact==6){
            c->setKeys(c,(1u<<5)|(1u<<6));
            for(int i=0;i<6;i++)c->runFrame(c);
        }else if(interact==3){
            c->setKeys(c,1u<<4);
            for(int i=0;i<68;i++)c->runFrame(c);
            c->setKeys(c,1u<<7);
            for(int i=0;i<36;i++)c->runFrame(c);
        }
        c->setKeys(c,interact==5?4:interact==4?2:1);
        for(int i=0;i<12;i++)c->runFrame(c);
    }
    endCore(c);
    return 1;
}
static int box8(int x,int y,int left,int top) {
    return x>=left&&x<left+8&&y>=top&&y<top+8;
}
static int verifyMove(const char* origin,const char* patched,int spawn){
    static color_t initial[W*H], check[W*H];
    if(!render(origin,initial,0,NULL)||!render(patched,check,0,NULL)
            ||memcmp(initial,check,sizeof(initial))
            ||!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 18;
    const color_t magenta=mColorFrom555(31u|(31u<<10))&0xffffff;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x;
        int was=box8(x,y,72,40), base=box8(x,y,64,44), moved=box8(x,y,88,8);
        if(spawn){base=base||was;moved=moved||was;}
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
    puts(spawn?"STUDIO_AUTHORED_SPAWN_BPS_NATIVE_ORIGINAL_RETAINED_AND_COPY_RECTANGLES_OK"
            :"STUDIO_AUTHORED_MOVEMENT_BPS_EXACT_NATIVE_OBJECT_RECTANGLES_OK");
    return 0;
}
static int verifyScriptRemove(const char* origin,const char* patched){
    static color_t initial[W*H], check[W*H];
    if(!render(origin,initial,0,NULL)||!render(patched,check,0,NULL)
            ||memcmp(initial,check,sizeof(initial)))return 18;
    if(!render(origin,check,5,NULL)||memcmp(initial,check,sizeof(initial))
            ||!render(patched,check,5,NULL)||memcmp(initial,check,sizeof(initial)))return 20;
    if(!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 21;
    const color_t magenta=mColorFrom555(31u|(31u<<10))&0xffffff;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x, left=box8(x,y,72,40), right=box8(x,y,104,48);
        if(((initial[i]&0xffffff)==magenta)!=(left||right)
                ||((one[i]&0xffffff)==magenta)!=right||((two[i]&0xffffff)==magenta)!=left
                ||(!left&&initial[i]!=one[i])||(!right&&initial[i]!=two[i])){
            fprintf(stderr,"unexpected removal pixel %d,%d\n",x,y);
            return 22;
        }
    }
    puts("STUDIO_AUTHORED_SCRIPT_REMOVE_BPS_NATIVE_OPPOSITE_RECTANGLES_OK");
    return 0;
}
static int verifyScriptMoveTarget(const char* origin,const char* patched,int grouped){
    static color_t initial[W*H], check[W*H];
    if(!render(origin,initial,0,NULL)||!render(patched,check,0,NULL)
            ||memcmp(initial,check,sizeof(initial)))return 18;
    if(!render(origin,check,5,NULL)||memcmp(initial,check,sizeof(initial))
            ||!render(patched,check,5,NULL)||memcmp(initial,check,sizeof(initial)))return 20;
    if(!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 21;
    const color_t magenta=mColorFrom555(31u|(31u<<10))&0xffffff;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x, left=box8(x,y,72,40), right=box8(x,y,104,48);
        int destination=box8(x,y,grouped?120:96,grouped?16:52);
        if(((initial[i]&0xffffff)==magenta)!=(left||right)
                ||((one[i]&0xffffff)==magenta)!=(right||box8(x,y,64,44))
                ||((two[i]&0xffffff)==magenta)!=(left||destination)
                ||(!left&&!box8(x,y,64,44)&&initial[i]!=one[i])
                ||(!right&&!destination&&initial[i]!=two[i])){
            fprintf(stderr,"unexpected move-target pixel %d,%d\n",x,y);
            return 22;
        }
    }
    puts(grouped?"STUDIO_AUTHORED_SCRIPT_MOVE_GROUPED_BPS_NATIVE_OK":
        "STUDIO_AUTHORED_SCRIPT_MOVE_TARGET_BPS_NATIVE_BOTH_RECTANGLES_OK");
    return 0;
}
static int verifyScriptAbsoluteTarget(const char* origin,const char* patched,int spawn,int grouped){
    static color_t initial[W*H], check[W*H];
    if(!render(origin,initial,0,NULL)||!render(patched,check,0,NULL)
            ||memcmp(initial,check,sizeof(initial)))return 18;
    if(!render(origin,check,5,NULL)||memcmp(initial,check,sizeof(initial))
            ||!render(patched,check,5,NULL)||memcmp(initial,check,sizeof(initial)))return 20;
    if(!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 21;
    const color_t magenta=mColorFrom555(31u|(31u<<10))&0xffffff;
    const color_t cyan=mColorFrom555((31u<<5)|(31u<<10))&0xffffff;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x, left=box8(x,y,72,40), right=box8(x,y,104,48);
        int destination=box8(x,y,164,48), patchedDestination=box8(x,y,grouped?176:164,grouped?52:48);
        if(((initial[i]&0xffffff)==magenta)!=left||((initial[i]&0xffffff)==cyan)!=right
                ||((one[i]&0xffffff)==magenta)!=(destination||(spawn&&left))
                ||((one[i]&0xffffff)==cyan)!=right
                ||((two[i]&0xffffff)==magenta)!=left
                ||((two[i]&0xffffff)==cyan)!=(patchedDestination||(spawn&&right))
                ||(!left&&!destination&&initial[i]!=one[i])
                ||(!right&&!patchedDestination&&initial[i]!=two[i])){
            fprintf(stderr,"unexpected absolute target pixel %d,%d\n",x,y);
            return 22;
        }
    }
    puts(grouped?(spawn?"STUDIO_AUTHORED_SCRIPT_SPAWN_GROUPED_BPS_NATIVE_OK":"STUDIO_AUTHORED_SCRIPT_SETPOS_GROUPED_BPS_NATIVE_OK"):
        (spawn?"STUDIO_AUTHORED_SCRIPT_SPAWN_TEMPLATE_BPS_NATIVE_OK":"STUDIO_AUTHORED_SCRIPT_SETPOS_TARGET_BPS_NATIVE_OK"));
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
static void menuKey(struct mCore* c,unsigned key){
    c->setKeys(c,key);
    for(int i=0;i<3;i++)c->runFrame(c);
    c->setKeys(c,0);
    for(int i=0;i<3;i++)c->runFrame(c);
}
static int battleFrame(const char* path,color_t* pixels,unsigned attacks){
    struct mCore* c=startCore(path,pixels);
    if(!c)return 0;
    // Wait long enough for the software renderer to finish drawing with the
    // GBA clock, then issue a fresh button edge for each turn.
    for(unsigned i=0;i<=attacks;i++){
        menuKey(c,1);
        for(int settle=0;settle<60;settle++)c->runFrame(c);
    }
    endCore(c);
    return 1;
}
static int battleBar(const color_t* pixels,int y,int fill){
    for(int x=0;x<176;x++){
        color_t expected=mColorFrom555(x<fill?0x2CF5:0x38EA)&0xffffff;
        if((pixels[y*W+32+x]&0xffffff)!=expected)return 0;
    }
    return 1;
}
static int verifyClassicBattle(const char* origin,const char* patched){
    if(!render(origin,one,0,NULL)||!render(patched,two,0,NULL)||memcmp(one,two,sizeof(one))
            ||!battleFrame(origin,one,0)||!battleFrame(patched,two,0)
            ||!battleBar(one,48,176)||!battleBar(two,48,176)
            ||!battleBar(one,69,176)||!battleBar(two,69,176)
            ||!battleFrame(origin,one,1)||!battleFrame(patched,two,1))return 51;
    if(!battleBar(one,48,176*16/20)||!battleBar(one,69,176*18/20)
            ||!battleBar(two,48,176*21/28)||!battleBar(two,69,176*15/20))return 52;
    puts("STUDIO_AUTHORED_CLASSIC_BATTLE_NATIVE_FIRST_TURN_BARS_OK");
    return 0;
}
static int menuText(const color_t* pixels,const char* text,int x0,int y0,int limit){
    // Independent expected rows for the eight letters in this synthetic witness.
    static const unsigned font[][5]={{2,5,7,5,5},{6,5,6,5,6},{3,4,4,4,3},{6,5,5,5,6},
                                    {7,4,6,4,7},{7,4,6,4,4},{3,4,5,5,3},{5,5,7,5,5}};
    size_t count=strlen(text);
    const color_t fg=mColorFrom555(0x7fff)&0xffffff, bg=mColorFrom555(0)&0xffffff;
    for(int i=0;i<limit;i++)for(int row=0;row<5;row++)for(int col=0;col<3;col++){
        unsigned bits=i<(int)count?font[text[i]-'A'][row]:0;
        color_t color=(bits&(1u<<(2-col)))?fg:bg;
        if((pixels[(y0+row)*W+x0+4*i+col]&0xffffff)!=color)return 0;
    }
    return 1;
}
static int choiceCursor(const color_t* pixels,int selected){
    const color_t fg=mColorFrom555(0x7fff)&0xffffff, bg=0;
    for(int j=0;j<3;j++){
        for(int y=0;y<3;y++)for(int x=10;x<13;x++)
            if((pixels[(126+9*j+y)*W+x]&0xffffff)!=(selected==j?fg:bg))return 0;
    }
    return 1;
}
static int menuDestination(const color_t* pixels,color_t destination){
    // Check both the top of the new scene and the former menu area.
    for(int y=0;y<16;y++)for(int x=0;x<16;x++)
        if((pixels[y*W+x]&0xffffff)!=destination)return 0;
    return (pixels[108*W+6]&0xffffff)==destination
        &&(pixels[126*W+10]&0xffffff)==destination;
}
static int waitForMenuDestination(struct mCore* c,const color_t* pixels,color_t destination){
    // A large redraw may span several vblanks; input stays released after menuKey().
    for(int idle=0;idle<=20;idle++){
        if(menuDestination(pixels,destination))return idle;
        if(idle<20)c->runFrame(c);
    }
    return -1;
}
static int verifyMenuVariant(const char* path,int patched,color_t* pixels,int resume){
    static color_t initial[W*H];
    const char* const base[]={"AAAA","BB","CCCC","DDD"};
    const char* const edited[]={"EE","FFFFF","G","HHHHHH"};
    const char* const* expected=patched?edited:base;
    for(int choice=-1;choice<3;choice++){
        struct mCore* c=startCore(path,pixels);
        if(!c)return 24;
        memcpy(initial,pixels,sizeof(initial));
        menuKey(c,1u<<3); // START cannot open a menu triggered by A.
        int ok=memcmp(initial,pixels,sizeof(initial))==0;
        menuKey(c,1u);
        ok=ok&&menuText(pixels,expected[0],14,114,52)&&choiceCursor(pixels,0);
        for(int j=0;j<3;j++)ok=ok&&menuText(pixels,expected[j+1],17,125+9*j,51);
        if(choice<0){
            menuKey(c,1u<<1); // B cancels rather than selecting the highlighted row.
            if(!resume)menuKey(c,1u<<2); // SELECT probes the selected index independently.
            for(int idle=0;idle<12;idle++)c->runFrame(c);
            ok=ok&&memcmp(initial,pixels,sizeof(initial))==0;
        }else{
            for(int j=1;j<=choice;j++){
                menuKey(c,1u<<7); // Down documents each newly selected index.
                ok=ok&&choiceCursor(pixels,j);
            }
            menuKey(c,1u);
            if(!resume){
                // Contrast: a separate SELECT-bound successor cannot run
                // on confirmation despite the same stored choice index.
                for(int idle=0;idle<20;idle++)c->runFrame(c);
                ok=ok&&memcmp(initial,pixels,sizeof(initial))==0;
                menuKey(c,1u<<2);
            }
            color_t dest=mColorFrom555(31u<<(choice*5))&0xffffff;
            int idle=waitForMenuDestination(c,pixels,dest);
            if(idle<0)ok=0;
            else if(resume)printf("Menu A continuation patched=%d choice=%d completed after %d idle frames\n",
                    patched,choice+1,idle);
        }
        endCore(c);
        if(!ok){
            fprintf(stderr,"Whole menu screen or choice route differs (patched=%d, choice=%d, pixel=%x)\n",patched,choice,(unsigned)pixels[0]);
            return 25;
        }
    }
    return 0;
}
static int verifyWholeMenu(const char* origin,const char* patched,int resume){
    int status=verifyMenuVariant(origin,0,one,resume);
    if(!status)status=verifyMenuVariant(patched,1,two,resume);
    if(!status)puts(resume?"STUDIO_AUTHORED_WHOLE_MENU_CONTINUES_WITH_SAME_A_AFTER_RELEASE_OK"
            :"STUDIO_AUTHORED_WHOLE_MENU_NATIVE_GLYPHS_ALL_CHOICES_CANCEL_AND_ACTIVATION_OK");
    return status;
}
static int inventoryFrame(const char* path,color_t* pixels,int getItem){
    struct mCore* c=startCore(path,pixels);
    if(!c)return 0;
    if(getItem)menuKey(c,1u); // A grants the item once.
    menuKey(c,2u); // B opens the inventory.
    for(int halted=0;halted<10;halted++)c->runFrame(c);
    endCore(c);
    return 1;
}
static int verifyItemQuantity(const char* origin,const char* patched){
    if(!inventoryFrame(origin,one,0)||!inventoryFrame(patched,two,0)||memcmp(one,two,sizeof(one)))return 26;
    const color_t fg=mColorFrom555(0x7fff)&0xffffff;
    static const unsigned vGlyph[]={5,5,5,5,2}; // "OBJETOS: VACIO"
    for(int y=0;y<5;y++)for(int x=0;x<3;x++)
        if((one[(120+y)*W+50+x]&0xffffff)!=((vGlyph[y]&(1u<<(2-x)))?fg:0))return 26;
    if(!inventoryFrame(origin,one,1)||!inventoryFrame(patched,two,1))return 27;
    const int col=14+4*17, row=120; // "OBJETOS: POCION X" precedes the count.
    static const unsigned twoGlyph[]={6,1,2,4,7}, sevenGlyph[]={7,1,2,2,2};
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x;
        if(x>=col&&x<col+3&&y>=row&&y<row+5){
            unsigned bit=1u<<(col+2-x);
            if((one[i]&0xffffff)!=((twoGlyph[y-row]&bit)?fg:0)
                    ||(two[i]&0xffffff)!=((sevenGlyph[y-row]&bit)?fg:0))return 28;
        }else if(one[i]!=two[i])return 29;
    }
    puts("STUDIO_AUTHORED_ITEM_BPS_NATIVE_INVENTORY_COUNT_ONLY_OK");
    return 0;
}
static int itemGlyph(const color_t* pixels,int x0,const unsigned rows[5]){
    color_t fg=mColorFrom555(0x7fff)&0xffffff;
    for(int y=0;y<5;y++)for(int x=0;x<3;x++)
        if((pixels[(120+y)*W+x0+x]&0xffffff)!=((rows[y]&(1u<<(2-x)))?fg:0))return 0;
    return 1;
}
static int verifyScriptGrantName(const char* origin,const char* patched){
    if(!inventoryFrame(origin,one,0)||!inventoryFrame(patched,two,0)||memcmp(one,two,sizeof(one)))return 53;
    if(!inventoryFrame(origin,one,1)||!inventoryFrame(patched,two,1))return 53;
    const int left=14+4*9, top=120; // "OBJETOS: "
    static const unsigned pGlyph[]={6,5,6,4,4}, bGlyph[]={6,5,6,5,6};
    if(!itemGlyph(one,left,pGlyph)||!itemGlyph(two,left,bGlyph))return 54;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        if(x>=left&&x<left+3&&y>=top&&y<top+5)continue;
        if(one[y*W+x]!=two[y*W+x])return 55;
    }
    puts("STUDIO_AUTHORED_SCRIPT_GIVE_NATIVE_RETARGET_ONLY_OK");
    return 0;
}
static int grantResizeText(const color_t* pixels,int x,const char* text){
    static const unsigned letters[][5]={
        {0,0,0,0,0}, {2,5,7,5,5}, {6,5,6,5,6}, {3,4,4,4,3},
        {7,4,6,4,7}, {7,2,2,2,7}, {4,4,4,4,7}, {5,7,7,7,5},
        {2,5,5,5,2}, {6,5,6,4,4}, {6,5,6,5,5}, {3,4,2,1,6},
        {5,5,2,5,5}, {6,1,2,4,7}, {6,1,2,1,6}
    };
    const char* order=" ABCEILNOPRSX23";
    for(;*text;text++,x+=4){
        const char* glyph=strchr(order,*text);
        if(!glyph||!itemGlyph(pixels,x,letters[glyph-order]))return 0;
    }
    return 1;
}
static int verifyGrantResize(const char* origin,const char* patched,int editQuantities){
    if(!inventoryFrame(origin,one,0)||!inventoryFrame(patched,two,0)||memcmp(one,two,sizeof(one)))return 56;
    if(!inventoryFrame(origin,one,1)||!inventoryFrame(patched,two,1))return 56;
    const int left=14+4*9;
    if(!grantResizeText(one,left,"POCION X2  BOLSA X3")
            ||!grantResizeText(two,left,editQuantities?"ORBE X3  BOLSA X2  ":"ORBE X2  BOLSA X3  "))return 57;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        if(x>=left&&x<left+4*19&&y>=120&&y<125)continue;
        if(one[y*W+x]!=two[y*W+x])return 58;
    }
    puts(editQuantities?"STUDIO_AUTHORED_SCRIPT_GIVE_NATIVE_FORM_NAMES_AND_AMOUNTS_OK":
        "STUDIO_AUTHORED_SCRIPT_GIVE_NATIVE_RESIZED_SUFFIX_AND_SIBLING_OK");
    return 0;
}
static int useItemVariant(const char* path,color_t* pixels,int patched){
    static const unsigned oneGlyph[]={2,6,2,2,7}, vGlyph[]={5,5,5,5,2};
    struct mCore* c=startCore(path,pixels);
    if(!c)return 30;
    color_t initial=pixels[0];
    menuKey(c,1u<<2); // SELECT without any effect cannot enter either destination.
    int ok=pixels[0]==initial;
    menuKey(c,1u); // A grants one consumable.
    menuKey(c,1u<<3); // START opens the inventory.
    ok=ok&&itemGlyph(pixels,14+4*17,oneGlyph);
    menuKey(c,1u<<6); // UP dismisses the inventory.
    menuKey(c,1u<<1); // B consumes the item.
    menuKey(c,1u<<3);
    ok=ok&&itemGlyph(pixels,50,vGlyph); // "VACIO": both variants consumed the same one item.
    menuKey(c,1u<<6);
    menuKey(c,1u<<2); // SELECT enters the destination matching the observed signed variable.
    color_t expected=mColorFrom555(patched?(31u<<5):31u)&0xffffff;
    ok=ok&&waitForMenuDestination(c,pixels,expected)>=0;
    endCore(c);
    if(!ok){
        fprintf(stderr,"Item consumption/effect witness differs (patched=%d, pixel=%x)\n",patched,(unsigned)pixels[0]);
        return 31;
    }
    return 0;
}
static int verifyUseItemEffect(const char* origin,const char* patched){
    int result=useItemVariant(origin,one,0);
    if(!result)result=useItemVariant(patched,two,1);
    if(!result)puts("STUDIO_AUTHORED_USE_ITEM_NATIVE_CONSUMPTION_AND_SIGNED_EFFECT_OK");
    return result;
}
static int variableModeVariant(const char* path,color_t* pixels,int patched){
    struct mCore* c=startCore(path,pixels);
    if(!c)return 32;
    color_t initial=pixels[0];
    menuKey(c,1u<<2); // Initial state is 8; neither outcome should be selected.
    int ok=pixels[0]==initial;
    menuKey(c,1u<<1); // One B action: either fixed variable event or arithmetic script leads to -3 versus +3.
    menuKey(c,1u<<2);
    color_t expected=mColorFrom555(patched?(31u<<5):31u)&0xffffff;
    ok=ok&&waitForMenuDestination(c,pixels,expected)>=0;
    endCore(c);
    if(!ok)fprintf(stderr,"Variable operation witness differs (patched=%d, pixel=%x)\n",patched,(unsigned)pixels[0]);
    return ok?0:33;
}
static int verifyVariableMode(const char* origin,const char* patched){
    int result=variableModeVariant(origin,one,0);
    if(!result)result=variableModeVariant(patched,two,1);
    if(!result)puts("STUDIO_AUTHORED_VARIABLE_OPCODE_NATIVE_ASSIGN_VS_ADD_OK");
    return result;
}
static int eventButtonVariant(const char* path,color_t* pixels,int patched){
    struct mCore* c=startCore(path,pixels);
    if(!c)return 34;
    color_t initial=pixels[0];
    menuKey(c,patched?1u:(1u<<7)); // The old trigger is no longer valid on the patch.
    for(int idle=0;idle<16;idle++)c->runFrame(c);
    int ok=pixels[0]==initial;
    menuKey(c,patched?(1u<<7):1u);
    color_t expected=mColorFrom555(31u)&0xffffff;
    ok=ok&&waitForMenuDestination(c,pixels,expected)>=0;
    endCore(c);
    if(!ok)fprintf(stderr,"Event button witness differs (patched=%d, pixel=%x)\n",patched,(unsigned)pixels[0]);
    return ok?0:35;
}
static int verifyEventButton(const char* origin,const char* patched){
    int result=eventButtonVariant(origin,one,0);
    if(!result)result=eventButtonVariant(patched,two,1);
    if(!result)puts("STUDIO_AUTHORED_EVENT_BUTTON_NATIVE_OLD_OFF_NEW_ON_OK");
    return result;
}
static int compareDialogVariant(const char* path,color_t* pixels,int patched){
    static color_t initial[W*H];
    struct mCore* c=startCore(path,pixels);
    if(!c)return 45;
    memcpy(initial,pixels,sizeof(initial));
    menuKey(c,1u<<2); // A different button cannot activate the event.
    int ok=memcmp(initial,pixels,sizeof(initial))==0;
    menuKey(c,1u<<1); // -8 >= -7 is false; -8 < -7 is true.
    for(int i=0;i<10;i++)c->runFrame(c);
    if(patched)ok=ok&&menuText(pixels,"AAA",14,120,3);
    else ok=ok&&memcmp(initial,pixels,sizeof(initial))==0;
    endCore(c);
    return ok?0:46;
}
static int nativeFlagVariant(const char* path,color_t* pixels,int toggle){
    for(int n=0;n<3;n++){
        struct mCore* c=startCore(path,pixels);
        if(!c)return 47;
        menuKey(c,1u<<3); // START never changes the flag.
        for(int i=0;i<n;i++)menuKey(c,1u<<1);
        menuKey(c,1u<<2); // SELECT independently selects destination by flag value.
        int on=n>0&&(!toggle||n%2==1);
        color_t want=mColorFrom555(on?(31u<<5):31u)&0xffffff;
        int ok=waitForMenuDestination(c,pixels,want)>=0;
        endCore(c);
        if(!ok){
            fprintf(stderr,"flag witness toggle=%d count=%d got %x\n",toggle,n,(unsigned)pixels[0]);
            return 48;
        }
    }
    return 0;
}
static int verifyMoveTarget(const char* origin,const char* patched){
    static color_t initial[W*H], check[W*H];
    if(!render(origin,initial,5,NULL)||!render(patched,check,5,NULL)
            ||memcmp(initial,check,sizeof(initial))
            ||!render(origin,one,4,NULL)||!render(patched,two,4,NULL))return 49;
    const color_t first=mColorFrom555(31u|(31u<<10))&0xffffff;
    const color_t second=mColorFrom555(31u<<10)&0xffffff;
    for(int y=0;y<H;y++)for(int x=0;x<W;x++){
        int i=y*W+x, old1=box8(x,y,72,40), old2=box8(x,y,104,72);
        int new1=box8(x,y,88,32), new2=box8(x,y,120,64);
        if(((initial[i]&0xffffff)==first)!=old1
                ||((initial[i]&0xffffff)==second)!=old2
                ||((one[i]&0xffffff)==first)!=new1
                ||((one[i]&0xffffff)==second)!=old2
                ||((two[i]&0xffffff)==first)!=old1
                ||((two[i]&0xffffff)==second)!=new2
                ||(!old1&&!new1&&one[i]!=initial[i])
                ||(!old2&&!new2&&two[i]!=initial[i])){
            fprintf(stderr,"Retarget pixel %d,%d: %x / %x / %x\n",x,y,(unsigned)initial[i],(unsigned)one[i],(unsigned)two[i]);
            return 50;
        }
    }
    puts("STUDIO_AUTHORED_MOVEMENT_TARGET_NATIVE_SECOND_OBJECT_ONLY_OK");
    return 0;
}
int main(int argc,char**argv){
    if(argc==4&&(!strcmp(argv[3],"imported-asm")||!strcmp(argv[3],"imported-asm-batch"))){
        const int batch=!strcmp(argv[3],"imported-asm-batch");
        if(!render(argv[1],one,0,NULL)||!render(argv[2],two,0,NULL))return 58;
        const color_t red=mColorFrom555(31u)&0xffffff;
        const color_t target=batch?(mColorFrom555(31u<<5)&0xffffff):0;
        for(int i=0;i<W*H;i++)if((one[i]&0xffffff)!=red||(two[i]&0xffffff)!=target)return 59;
        puts(batch?"STUDIO_IMPORTED_ASM_BATCH_NATIVE_RED_TO_GREEN_OK":
                   "STUDIO_IMPORTED_ASM_NATIVE_BACKDROP_CHANGED_BY_REAPPLIED_BPS_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"classic-battle"))return verifyClassicBattle(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"move-target"))return verifyMoveTarget(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"flag")){
        int result=nativeFlagVariant(argv[1],one,0);
        if(!result)result=nativeFlagVariant(argv[2],two,1);
        if(!result)puts("STUDIO_AUTHORED_FLAG_ACTIVATION_AND_TWICE_TOGGLE_NATIVE_OK");
        return result;
    }
    if(argc==4&&!strcmp(argv[3],"condition-operator")){
        int result=compareDialogVariant(argv[1],one,0);
        if(!result)result=compareDialogVariant(argv[2],two,1);
        if(!result)puts("STUDIO_AUTHORED_CONDITION_OPERATOR_SIGNED_NATIVE_DIALOGUE_OK");
        return result;
    }
    if(argc==4&&!strcmp(argv[3],"event-key"))return verifyEventButton(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"script-operand")){
        int result=variableModeVariant(argv[1],one,0);
        if(!result)result=variableModeVariant(argv[2],two,1);
        if(!result)puts("STUDIO_AUTHORED_SCRIPT_OPERAND_NATIVE_SIGNED_BRANCH_OK");
        return result;
    }
    if(argc==4&&!strcmp(argv[3],"variable-mode"))return verifyVariableMode(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"item-use"))return verifyUseItemEffect(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"script-grant-resize"))return verifyGrantResize(argv[1],argv[2],0);
    if(argc==4&&!strcmp(argv[3],"script-grant-form"))return verifyGrantResize(argv[1],argv[2],1);
    if(argc==4&&!strcmp(argv[3],"script-grant-name"))return verifyScriptGrantName(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"item-quantity"))return verifyItemQuantity(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"whole-menu"))return verifyWholeMenu(argv[1],argv[2],0);
    if(argc==4&&!strcmp(argv[3],"menu-resume"))return verifyWholeMenu(argv[1],argv[2],1);
    if(argc==4&&!strcmp(argv[3],"manual-jump"))return verifyManualJump(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"movement"))return verifyMove(argv[1],argv[2],0);
    if(argc==4&&!strcmp(argv[3],"script-setpos-target"))return verifyScriptAbsoluteTarget(argv[1],argv[2],0,0);
    if(argc==4&&!strcmp(argv[3],"script-spawn-template"))return verifyScriptAbsoluteTarget(argv[1],argv[2],1,0);
    if(argc==4&&!strcmp(argv[3],"script-move-target"))return verifyScriptMoveTarget(argv[1],argv[2],0);
    if(argc==4&&!strcmp(argv[3],"script-move-target-grouped"))return verifyScriptMoveTarget(argv[1],argv[2],1);
    if(argc==4&&!strcmp(argv[3],"script-setpos-target-grouped"))return verifyScriptAbsoluteTarget(argv[1],argv[2],0,1);
    if(argc==4&&!strcmp(argv[3],"script-spawn-template-grouped"))return verifyScriptAbsoluteTarget(argv[1],argv[2],1,1);
    if(argc==4&&!strcmp(argv[3],"remove"))return verifyScriptRemove(argv[1],argv[2]);
    if(argc==4&&!strcmp(argv[3],"spawn"))return verifyMove(argv[1],argv[2],1);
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
    if(argc==4&&!strcmp(argv[3],"portal-resized")){
        color_t old=0,patched=0;
        const color_t red=mColorFrom555(31u)&0xffffff;
        if(!render(argv[1],one,1,&old)||!render(argv[2],two,1,&patched)||old!=patched||
           (one[0]&0xffffff)!=red||two[0]!=patched){
            fprintf(stderr,"resized portal at original interaction point: %x/%x\n",(unsigned)one[0],(unsigned)two[0]);
            return 61;
        }
        if(!render(argv[2],two,6,&patched)||(two[0]&0xffffff)!=red){
            fprintf(stderr,"resized portal retained its original destination: got %x\n",(unsigned)two[0]);
            return 62;
        }
        puts("STUDIO_RESIZED_PORTAL_NEW_INTERACTION_EDGE_AND_RETAINED_DESTINATION_MGBA_OK");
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
    if(argc==4&&!strcmp(argv[3],"background")){
        const color_t old=mColorFrom555(2u|6u<<5|10u<<10)&0xffffff;
        const color_t next=mColorFrom555(29u|22u<<5|5u<<10)&0xffffff;
        int changed=0;
        for(int i=0;i<W*H;i++){
            color_t a=one[i]&0xffffff,b=two[i]&0xffffff;
            if(a==old){if(b!=next)return 14;changed++;}
            else if(a!=b)return 15;
        }
        if(changed==0||changed>=W*H)return 16;
        printf("STUDIO_SCENE_BACKGROUND_STOCK_MGBA_ONLY_BACKGROUND_PIXELS_OK %d\n",changed);
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"atlas")){
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        const color_t magenta=mColorFrom555(31u|31u<<10)&0xffffff;
        int changed=0;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){
            if((one[i]&0xffffff)!=blue||(two[i]&0xffffff)!=magenta)return 17;
            changed++;
        }
        if(changed!=1)return 18;
        puts("STUDIO_ATLAS_STOCK_MGBA_ONE_CUSTOM_PIXEL_ONLY_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"art")){
        const color_t bg=mColorFrom555(2u|6u<<5|10u<<10)&0xffffff;
        const color_t ink=mColorFrom555(0x2165u)&0xffffff;
        const color_t cream=mColorFrom555(0x73dfu)&0xffffff;
        int add=0,erase=0;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){
            color_t old=one[i]&0xffffff,next=two[i]&0xffffff;
            if(old==bg&&next==ink)add++;
            else if(old==cream&&next==bg)erase++;
            else return 19;
        }
        if(add!=1||erase!=1)return 20;
        puts("STUDIO_ATLAS_ART_STOCK_MGBA_EXACT_BRUSH_AND_TRANSPARENT_ERASER_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"fill")){
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        const color_t ink=mColorFrom555(0x2165u)&0xffffff;
        const color_t bg=mColorFrom555(2u|6u<<5|10u<<10)&0xffffff;
        int anchor=-1,filled=0,erased=0;
        const int connected[]={0,2,8,9,10};
        const int removed[]={4,6,7,19};
        for(int i=0;i<W*H;i++)if((one[i]&0xffffff)==blue){anchor=i;break;}
        if(anchor<0||anchor%W+7>=W||anchor/W+2>=H)return 65;
        for(int i=0;i<W*H;i++){
            color_t old=one[i]&0xffffff, next=two[i]&0xffffff;
            int classification=0;
            for(int k=0;k<5;k++)if(i==anchor+connected[k]/8*W+connected[k]%8)classification=1;
            for(int k=0;k<4;k++)if(i==anchor+removed[k]/8*W+removed[k]%8)classification=2;
            if(classification==1){if(old!=blue||next!=ink)return 65;filled++;}
            else if(classification==2){if(old!=blue||next!=bg)return 65;erased++;}
            else if(old!=next)return 65;
        }
        if(filled!=5||erased!=4)return 65;
        puts("STUDIO_ATLAS_FILL_STOCK_MGBA_FIVE_FILLED_AND_FOUR_ERASED_PIXELS_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"atlas-index-swap")){
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        const int bluePositions[]={0,2,4,6,7,8,9,10,19};
        int anchor=-1,changed=0;
        for(int i=0;i<W*H;i++)if((one[i]&0xffffff)==blue){anchor=i;break;}
        if(anchor<0||anchor%W+7>=W||anchor/W+2>=H)return 74;
        const color_t second=one[anchor+1]&0xffffff;
        if(second==blue)return 74;
        for(int i=0;i<W*H;i++){
            color_t expected=one[i]&0xffffff;
            if(i==anchor+1){expected=blue;changed++;}
            for(int k=0;k<9;k++)if(i==anchor+bluePositions[k]/8*W+bluePositions[k]%8){
                if(expected!=blue)return 74;
                expected=second;
                changed++;
            }
            if((two[i]&0xffffff)!=expected)return 74;
        }
        if(changed!=10)return 74;
        puts("STUDIO_ATLAS_INDEX_EXCHANGE_STOCK_MGBA_TEN_PIXELS_ONLY_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"atlas-copy")){
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        int origin=-1;
        for(int i=0;i<W*H;i++)if((one[i]&0xffffff)==blue){
            if(origin>=0||i==0)return 75;
            origin=i-1;
        }
        if(origin<0||origin%W+7>=W||origin/W+7>=H)return 75;
        for(int i=0;i<W*H;i++){
            color_t expected=one[i];
            if(i>=origin+1&&i<=origin+3)expected=one[origin];
            if(i==origin+7*W)expected=one[origin+1];
            if(i==origin+7*W+7)expected=one[origin+3];
            if((expected&0xffffff)!=(two[i]&0xffffff))return 75;
        }
        puts("STUDIO_ATLAS_COPY_STOCK_MGBA_DESTINATION_PALETTE_AND_FULL_FRAME_OK");
        return 0;
    }
    if(argc==4&&strlen(argv[3])==17&&!strncmp(argv[3],"atlas-transform-",16)&&argv[3][16]>='0'&&argv[3][16]<='7'){
        const int destination[8][3]={
            {48,40,32},{62,61,60},{8,16,24},{55,47,39},
            {0,1,2},{2,3,4},{57,58,59},{9,10,11}
        };
        const int* positions=destination[argv[3][16]-'0'];
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        int origin=-1;
        for(int i=0;i<W*H;i++) if((one[i]&0xffffff)==blue) {
            if(origin>=0||i==0)return 71;
            origin=i-1;
        }
        if(origin<0||origin%W+7>=W||origin/W+7>=H)return 72;
        for(int i=0;i<W*H;i++) {
            color_t expect=one[i];
            if(i>=origin+1&&i<=origin+3)expect=one[origin];
            for(int k=0;k<3;k++) if(i==origin+positions[k]/8*W+positions[k]%8)expect=one[origin+k+1];
            if((expect&0xffffff)!=(two[i]&0xffffff))return 73;
        }
        printf("STUDIO_ATLAS_TRANSFORM_STOCK_MGBA_FULL_FRAME_OK %s\n",argv[3]);
        return 0;
    }
    if(argc==4&&strlen(argv[3])==13&&!strncmp(argv[3],"atlas-nudge-",12)&&argv[3][12]>='0'&&argv[3][12]<='3'){
        const int dx[4]={-1,1,0,0},dy[4]={0,0,-1,1};
        const int mode=argv[3][12]-'0';
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if((one[i]&0xffffff)==blue){
            if(anchor>=0||i==0)return 71;
            anchor=i-1;
        }
        if(anchor<0||anchor%W+7>=W||anchor/W+7>=H)return 72;
        const color_t clear=one[anchor];
        for(int i=0;i<W*H;i++){
            color_t expect=one[i];
            int x=i%W-anchor%W,y=i/W-anchor/W;
            if(x>=0&&x<8&&y>=0&&y<8){
                int sx=x-dx[mode],sy=y-dy[mode];
                expect=sx>=0&&sx<8&&sy>=0&&sy<8?one[anchor+sy*W+sx]:clear;
            }
            if((expect&0xffffff)!=(two[i]&0xffffff))return 73;
        }
        printf("STUDIO_ATLAS_NUDGE_STOCK_MGBA_FULL_FRAME_OK %s\n",argv[3]);
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"turn")){
        const color_t blue=mColorFrom555(31u<<10)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if((one[i]&0xffffff)==blue){
            if(anchor>=0)return 41;
            anchor=i-1;
        }
        if(anchor<0||anchor%W+7>=W||anchor/W+3>=H)return 42;
        int changed=0;
        for(int i=0;i<W*H;i++){
            color_t want=one[i];
            if(i>=anchor+1&&i<=anchor+3)want=one[anchor];
            for(int k=1;k<=3;k++)if(i==anchor+k*W+7)want=one[anchor+k];
            if((two[i]&0xffffff)!=(want&0xffffff))return 43;
            changed+=((two[i]&0xffffff)!=(one[i]&0xffffff));
        }
        if(changed!=6)return 44;
        puts("STUDIO_ATLAS_TURN_STOCK_MGBA_EXACT_SIX_PIXELS_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"checker")){
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){anchor=i;break;}
        if(anchor<0||anchor%W+24>W||anchor/W+24>H)return 83;
        const int x0=anchor%W,y0=anchor/W;
        int changed=0;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            const int i=y*W+x,dx=x-x0,dy=y-y0;
            const int selected=dx>=0&&dx<24&&dy>=0&&dy<24&&(((dx/8+dy/8)&1)==0);
            if(selected){
                if((one[i]&0xffffff)!=red||(two[i]&0xffffff)!=green)return 83;
                changed++;
            }else if(one[i]!=two[i])return 83;
        }
        if(changed!=320)return 83;
        puts("STUDIO_TERRAIN_CHECKER_STOCK_MGBA_EXACT_320_PIXELS_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"interior")){
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){anchor=i;break;}
        if(anchor<0||anchor%W+24>W||anchor/W+24>H)return 82;
        const int x0=anchor%W,y0=anchor/W;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int i=y*W+x;
            const int inside=x>=x0&&x<x0+24&&y>=y0&&y<y0+24;
            if(inside){
                if((one[i]&0xffffff)!=red||(two[i]&0xffffff)!=green)return 82;
            }else if(one[i]!=two[i])return 82;
        }
        puts("STUDIO_TERRAIN_INTERIOR_STOCK_MGBA_576_PIXELS_BORDER_INTACT_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"outline")){
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){anchor=i;break;}
        if(anchor<0||anchor%W+24>W||anchor/W+24>H)return 66;
        const int x0=anchor%W,y0=anchor/W;
        int changed=0;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int i=y*W+x;
            int dx=x-x0,dy=y-y0;
            int rim=dx>=0&&dx<24&&dy>=0&&dy<24&&(dx<8||dx>=16||dy<8||dy>=16);
            if(rim){
                if((one[i]&0xffffff)!=red||(two[i]&0xffffff)!=green)return 66;
                changed++;
            }else if(one[i]!=two[i])return 66;
        }
        if(changed!=512)return 66;
        puts("STUDIO_TERRAIN_OUTLINE_STOCK_MGBA_512_RIM_PIXELS_CENTER_INTACT_OK");
        return 0;
    }
    if(argc==4&&(!strcmp(argv[3],"mirror")||!strcmp(argv[3],"rotate"))){
        const int rotate=!strcmp(argv[3],"rotate");
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){anchor=i;break;}
        if(anchor<0||anchor%W+16>W||anchor/W+16>H)return 60;
        const int x0=anchor%W,y0=anchor/W;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            const int i=y*W+x;
            const int first=box8(x,y,x0,y0),second=box8(x,y,x0+8,rotate?y0:y0+8);
            color_t old=one[i]&0xffffff,next=two[i]&0xffffff;
            if(first){if(old!=red||next!=green)return 60;}
            else if(second){if(old!=green||next!=red)return 60;}
            else if(one[i]!=two[i])return 60;
        }
        puts(rotate?"STUDIO_TERRAIN_ROTATE_STOCK_MGBA_RED_TILE_MOVED_CLOCKWISE_OK"
                   :"STUDIO_TERRAIN_MIRROR_STOCK_MGBA_RED_TILE_MOVED_DIAGONALLY_OK");
        return 0;
    }
    if(argc==4&&(!strcmp(argv[3],"shift-right")||!strcmp(argv[3],"shift-left")
                 ||!strcmp(argv[3],"shift-down")||!strcmp(argv[3],"shift-up"))){
        const int vertical=!strcmp(argv[3],"shift-down")||!strcmp(argv[3],"shift-up");
        const int distance=!strcmp(argv[3],"shift-left")||!strcmp(argv[3],"shift-up")?16:8;
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){anchor=i;break;}
        if(anchor<0)return 68;
        const int x0=anchor%W,y0=anchor/W,x1=x0+(vertical?0:distance),y1=y0+(vertical?distance:0);
        if(x1+8>W||y1+8>H)return 68;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            const int i=y*W+x;
            const color_t old=one[i]&0xffffff,next=two[i]&0xffffff;
            if(box8(x,y,x0,y0)){if(old!=red||next!=green)return 68;}
            else if(box8(x,y,x1,y1)){if(old!=green||next!=red)return 68;}
            else if(one[i]!=two[i])return 68;
        }
        printf("STUDIO_TERRAIN_STOCK_MGBA_WRAPPED_%s_EXACT_PIXELS_OK\n",argv[3]);
        return 0;
    }
    if(argc==4&&(!strcmp(argv[3],"repeat-row")||!strcmp(argv[3],"repeat-column")
            ||!strcmp(argv[3],"repeat-bottom")||!strcmp(argv[3],"repeat-right"))){
        const int reverse=!strcmp(argv[3],"repeat-bottom")||!strcmp(argv[3],"repeat-right");
        const int repeatRow=!strcmp(argv[3],"repeat-row")||!strcmp(argv[3],"repeat-bottom");
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int anchor=-1;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){anchor=i;break;}
        if(anchor<0)return 67;
        const int x0=anchor%W,y0=anchor/W,step=reverse?8:-8;
        const int sx=x0+(repeatRow?0:step),sy=y0+(repeatRow?step:0);
        const color_t before=reverse?red:green,after=reverse?green:red;
        if(sx<0||sy<0||sx+8>W||sy+8>H||x0+8>W||y0+8>H)return 67;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            const int i=y*W+x;
            if(box8(x,y,x0,y0)){
                if((one[i]&0xffffff)!=before||(two[i]&0xffffff)!=after)return 67;
            }else if(one[i]!=two[i]||(box8(x,y,sx,sy)&&(one[i]&0xffffff)!=after))return 67;
        }
        if(reverse){printf("STUDIO_TERRAIN_%s_STOCK_MGBA_EXACT_PIXELS_OK\n",argv[3]);return 0;}
        puts(repeatRow?"STUDIO_TERRAIN_REPEAT_ROW_STOCK_MGBA_EXACT_PIXELS_OK"
                      :"STUDIO_TERRAIN_REPEAT_COLUMN_STOCK_MGBA_EXACT_PIXELS_OK");
        return 0;
    }
    if(argc==4&&!strcmp(argv[3],"swap")){
        const color_t red=mColorFrom555(31u)&0xffffff,green=mColorFrom555(31u<<5)&0xffffff;
        int redToGreen=0,greenToRed=0;
        for(int i=0;i<W*H;i++)if(one[i]!=two[i]){
            color_t old=one[i]&0xffffff,next=two[i]&0xffffff;
            if(old==red&&next==green)redToGreen++;
            else if(old==green&&next==red)greenToRed++;
            else return 59;
        }
        if(redToGreen!=128||greenToRed!=64)return 59;
        puts("STUDIO_TERRAIN_SWAP_STOCK_MGBA_RED_GREEN_BOTH_DIRECTIONS_OK");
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
