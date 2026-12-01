/*
 * GBA Studio's small, freestanding ARM7TDMI scene runtime.
 * It renders the start scene in mode 3 and moves its first HERO object with
 * the GBA D-pad. This file is compiled into engine.bin and embedded in ROMs.
 */
#include <stdint.h>

#define SCREEN_W 240
#define SCREEN_H 160
#define MAX_OBJECTS 128
#define MAX_SCENES 64
#define MAX_TRANSITIONS 64
#define GBA_ROM_GAME ((const struct GameData*) 0x08010000u)
#define REG_DISPCNT (*(volatile uint16_t*) 0x04000000u)
#define REG_VCOUNT  (*(volatile uint16_t*) 0x04000006u)
#define REG_KEYINPUT (*(volatile uint16_t*) 0x04000130u)
#define VRAM ((volatile uint16_t*) 0x06000000u)

enum { OBJECT_HERO = 0, OBJECT_PORTAL = 5 };
enum {
    KEY_A = 1u << 0,
    KEY_B = 1u << 1,
    KEY_SELECT = 1u << 2,
    KEY_START = 1u << 3,
    KEY_RIGHT = 1u << 4,
    KEY_LEFT = 1u << 5,
    KEY_UP = 1u << 6,
    KEY_DOWN = 1u << 7
};

struct SceneObject {
    int16_t x;
    int16_t y;
    int16_t width;
    int16_t height;
    uint16_t color;
    uint16_t kind;
    uint16_t speed;
    uint16_t reserved;
    uint8_t sprite[32];
};

struct SceneData {
    uint16_t background;
    uint16_t objectCount;
    uint16_t transitionCount;
    uint16_t reserved;
    struct SceneObject objects[MAX_OBJECTS];
    struct SceneTransition {
        uint16_t objectIndex;
        uint16_t sceneIndex;
    } transitions[MAX_TRANSITIONS];
};

struct GameData {
    uint16_t sceneCount;
    uint16_t startScene;
    struct SceneData scenes[MAX_SCENES];
};

static void drawColorRectangle(int x, int y, int width, int height, uint16_t color) {
    int left = x < 0 ? 0 : x;
    int top = y < 0 ? 0 : y;
    int right = x + width;
    int bottom = y + height;
    if (right > SCREEN_W) right = SCREEN_W;
    if (bottom > SCREEN_H) bottom = SCREEN_H;
    if (right <= left || bottom <= top) return;
    for (int y = top; y < bottom; ++y) {
        volatile uint16_t* pixel = VRAM + y * SCREEN_W + left;
        for (int x = left; x < right; ++x) *pixel++ = color;
    }
}

static const uint16_t SPRITE_PALETTE[16] = {
    0x0000, 0x1C64, 0x38EA, 0x59B0, 0x6E96, 0x2165, 0x3269, 0x3F10,
    0x636A, 0x4626, 0x61A7, 0x6EAC, 0x26FF, 0x35BE, 0x2CF5, 0x73DF
};

static void drawObject(const struct SceneObject* object) {
    if (object->width <= 0 || object->height <= 0) return;
    for (unsigned py = 0; py < 8; ++py) {
        int top = object->y + (int) (py * (unsigned) object->height / 8u);
        int bottom = object->y + (int) ((py + 1u) * (unsigned) object->height / 8u);
        for (unsigned px = 0; px < 8; ++px) {
            unsigned packed = object->sprite[(py * 8u + px) / 2u];
            unsigned colorIndex = (px & 1u) ? packed >> 4 : packed & 0x0Fu;
            if (colorIndex == 0) continue;
            int left = object->x + (int) (px * (unsigned) object->width / 8u);
            int right = object->x + (int) ((px + 1u) * (unsigned) object->width / 8u);
            uint16_t color = colorIndex == 12 ? object->color : SPRITE_PALETTE[colorIndex];
            drawColorRectangle(left, top, right - left, bottom - top, color);
        }
    }
}

static void restoreHeroUnderlay(const struct SceneData* scene, const struct SceneObject* objects,
                                unsigned count, unsigned heroIndex, int x, int y,
                                int width, int height) {
    drawColorRectangle(x, y, width, height, scene->background);
    int right = x + width;
    int bottom = y + height;
    for (unsigned i = 0; i < count; ++i) {
        if (i == heroIndex) continue;
        const struct SceneObject* object = &objects[i];
        int left = object->x > x ? object->x : x;
        int top = object->y > y ? object->y : y;
        int clippedRight = object->x + object->width < right ? object->x + object->width : right;
        int clippedBottom = object->y + object->height < bottom ? object->y + object->height : bottom;
        if (clippedRight > left && clippedBottom > top) {
            drawObject(object);
        }
    }
}

static void drawScene(const struct SceneData* scene, const struct SceneObject* objects, unsigned count) {
    for (unsigned i = 0; i < SCREEN_W * SCREEN_H; ++i) VRAM[i] = scene->background;
    for (unsigned i = 0; i < count; ++i) drawObject(&objects[i]);
}

static void waitForVBlank(void) {
    while (REG_VCOUNT >= SCREEN_H) { }
    while (REG_VCOUNT < SCREEN_H) { }
}

static int overlaps(const struct SceneObject* a, const struct SceneObject* b) {
    return a->x < b->x + b->width && a->x + a->width > b->x
        && a->y < b->y + b->height && a->y + a->height > b->y;
}

static void loadScene(const struct GameData* game, unsigned index,
                      struct SceneObject* objects, unsigned* count,
                      unsigned* heroIndex) {
    const struct SceneData* scene = &game->scenes[index];
    *count = scene->objectCount;
    if (*count > MAX_OBJECTS) *count = MAX_OBJECTS;
    *heroIndex = MAX_OBJECTS;
    for (unsigned i = 0; i < *count; ++i) {
        const struct SceneObject* source = &scene->objects[i];
        objects[i].x = source->x;
        objects[i].y = source->y;
        objects[i].width = source->width;
        objects[i].height = source->height;
        objects[i].color = source->color;
        objects[i].kind = source->kind;
        objects[i].speed = source->speed;
        objects[i].reserved = source->reserved;
        for (unsigned p = 0; p < sizeof(objects[i].sprite); ++p) objects[i].sprite[p] = source->sprite[p];
        if (*heroIndex == MAX_OBJECTS && objects[i].kind == OBJECT_HERO) *heroIndex = i;
    }
}

__attribute__((section(".text.start"), used, noreturn))
void _start(void) {
    const struct GameData* game = GBA_ROM_GAME;
    struct SceneObject objects[MAX_OBJECTS];
    unsigned sceneCount = game->sceneCount;
    if (sceneCount == 0 || sceneCount > MAX_SCENES) sceneCount = 1;
    unsigned sceneIndex = game->startScene < sceneCount ? game->startScene : 0;
    unsigned count;
    unsigned heroIndex;
    loadScene(game, sceneIndex, objects, &count, &heroIndex);

    REG_DISPCNT = 0x0403;
    drawScene(&game->scenes[sceneIndex], objects, count);

    uint16_t previousKeys = 0;
    for (;;) {
        waitForVBlank();
        uint16_t keys = (uint16_t) (~REG_KEYINPUT) & 0x03FF;
        if ((keys & KEY_A) && !(previousKeys & KEY_A)) {
            int changedScene = 0;
            if (heroIndex != MAX_OBJECTS) {
                const struct SceneData* scene = &game->scenes[sceneIndex];
                for (unsigned i = 0; i < count; ++i) {
                    if (objects[i].kind != OBJECT_PORTAL || !overlaps(&objects[heroIndex], &objects[i])) continue;
                    for (unsigned t = 0; t < scene->transitionCount && t < MAX_TRANSITIONS; ++t) {
                        if ((scene->transitions[t].objectIndex == i || scene->transitions[t].objectIndex == 0xFFFF)
                                && scene->transitions[t].sceneIndex < sceneCount) {
                            sceneIndex = scene->transitions[t].sceneIndex;
                            loadScene(game, sceneIndex, objects, &count, &heroIndex);
                            drawScene(&game->scenes[sceneIndex], objects, count);
                            changedScene = 1;
                            break;
                        }
                    }
                    if (changedScene) break;
                    break;
                }
            }
            if (changedScene) { previousKeys = keys; continue; }
        }
        previousKeys = keys;
        if (heroIndex == MAX_OBJECTS) continue;
        struct SceneObject* hero = &objects[heroIndex];
        int dx = ((keys & KEY_RIGHT) != 0) - ((keys & KEY_LEFT) != 0);
        int dy = ((keys & KEY_DOWN) != 0) - ((keys & KEY_UP) != 0);
        if (dx == 0 && dy == 0) continue;
        unsigned speed = hero->speed ? hero->speed : 1;
        int x = hero->x + dx * (int) speed;
        int y = hero->y + dy * (int) speed;
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x > SCREEN_W - hero->width) x = SCREEN_W - hero->width;
        if (y > SCREEN_H - hero->height) y = SCREEN_H - hero->height;
        if (x != hero->x || y != hero->y) {
            int oldX = hero->x;
            int oldY = hero->y;
            restoreHeroUnderlay(&game->scenes[sceneIndex], objects, count, heroIndex,
                    oldX, oldY, hero->width, hero->height);
            hero->x = (int16_t) x;
            hero->y = (int16_t) y;
            drawObject(hero);
        }
    }
}
