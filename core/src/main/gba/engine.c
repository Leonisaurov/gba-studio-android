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
#define MAX_TILES 64
#define MAX_EVENTS 32
#define MAX_WALK_FRAMES 2
#define TILE_MAP_W 30
#define TILE_MAP_H 20
#define TILE_MAP_CELLS (TILE_MAP_W * TILE_MAP_H)
#define GBA_ROM_GAME ((const struct GameData*) 0x08010000u)
#define SRAM ((volatile uint8_t*) 0x0E000000u)
#define SAVE_MAGIC 0x47534241u
#define REG_DISPCNT (*(volatile uint16_t*) 0x04000000u)
#define REG_VCOUNT  (*(volatile uint16_t*) 0x04000006u)
#define REG_KEYINPUT (*(volatile uint16_t*) 0x04000130u)
#define REG_SOUNDCNT_L (*(volatile uint16_t*) 0x04000080u)
#define REG_SOUNDCNT_H (*(volatile uint16_t*) 0x04000082u)
#define REG_SOUNDCNT_X (*(volatile uint16_t*) 0x04000084u)
#define REG_SOUND1CNT_L (*(volatile uint16_t*) 0x04000060u)
#define REG_SOUND1CNT_H (*(volatile uint16_t*) 0x04000062u)
#define REG_SOUND1CNT_X (*(volatile uint16_t*) 0x04000064u)
#define REG_SOUND3CNT_L (*(volatile uint16_t*) 0x04000070u)
#define REG_SOUND3CNT_H (*(volatile uint16_t*) 0x04000072u)
#define REG_SOUND3CNT_X (*(volatile uint16_t*) 0x04000074u)
#define REG_WAVE_RAM ((volatile uint16_t*) 0x04000090u)
#define VRAM ((volatile uint16_t*) 0x06000000u)

enum { OBJECT_HERO = 0, OBJECT_PLATFORM = 3, OBJECT_PORTAL = 5 };
enum { EVENT_ON_START = 0, EVENT_INTERACT = 1, EVENT_BUTTON = 2 };
enum {
    ACTION_SHOW_TEXT = 0,
    ACTION_SET_FLAG = 1,
    ACTION_TOGGLE_FLAG = 2,
    ACTION_GO_TO_SCENE = 3,
    ACTION_MOVE_OBJECT = 4,
    ACTION_SET_VARIABLE = 8,
    ACTION_ADD_VARIABLE = 9,
    ACTION_SAVE_GAME = 10,
    ACTION_PLAY_TONE = 11,
    ACTION_PLAY_MUSIC = 12,
    ACTION_PLAY_SAMPLE = 13
};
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

struct RomObject {
    int16_t x;
    int16_t y;
    int16_t width;
    int16_t height;
    uint16_t color;
    uint16_t kind;
    uint16_t speed;
    uint16_t walkFrameCount;
    int16_t gravity;
    int16_t jumpStrength;
    uint16_t acceleration;
    uint16_t platformPhysics;
    uint8_t sprite[32];
    uint8_t walkFrames[MAX_WALK_FRAMES][32];
};

struct SceneObject {
    int16_t x;
    int16_t y;
    int16_t width;
    int16_t height;
    uint16_t color;
    uint16_t kind;
    uint16_t speed;
    uint16_t walkFrameCount;
    int16_t gravity;
    int16_t jumpStrength;
    uint16_t acceleration;
    uint16_t platformPhysics;
    uint8_t sprite[32];
    uint8_t walkFrames[MAX_WALK_FRAMES][32];
    int16_t velocityX;
    int16_t velocityY;
    uint8_t animationFrame;
    uint8_t animationTicks;
};

struct TileData {
    uint16_t color;
    uint16_t flags;
    uint8_t sprite[32];
};

struct SceneEvent {
    uint8_t trigger;
    uint8_t action;
    uint8_t buttonMask;
    uint8_t targetObject;
    uint8_t objectIndex;
    uint8_t sceneIndex;
    uint16_t reserved;
    int16_t valueX;
    int16_t valueY;
    uint32_t keyHash;
    char text[64];
};

struct SceneData {
    uint16_t background;
    uint16_t objectCount;
    uint16_t transitionCount;
    uint16_t eventCount;
    struct RomObject objects[MAX_OBJECTS];
    struct SceneTransition {
        uint16_t objectIndex;
        uint16_t sceneIndex;
    } transitions[MAX_TRANSITIONS];
    uint8_t tileMap[TILE_MAP_CELLS];
    struct SceneEvent events[MAX_EVENTS];
};

struct GameData {
    uint16_t sceneCount;
    uint16_t startScene;
    uint16_t tileCount;
    uint16_t reserved;
    struct TileData tiles[MAX_TILES];
    struct SceneData scenes[MAX_SCENES];
};

typedef char RomObjectLayoutMustBe120Bytes[(sizeof(struct RomObject) == 120) ? 1 : -1];
typedef char SceneEventLayoutMustBe80Bytes[(sizeof(struct SceneEvent) == 80) ? 1 : -1];
typedef char SceneDataLayoutMustMatchExporter[(sizeof(struct SceneData) == 18784) ? 1 : -1];

struct RuntimeValue {
    uint32_t keyHash;
    int32_t value;
};

struct MusicPlayer {
    const struct SceneEvent* event;
    unsigned noteIndex;
    unsigned framesLeft;
};

struct PersistentSave {
    uint32_t magic;
    uint32_t checksum;
    uint16_t sceneIndex;
    int16_t heroX;
    int16_t heroY;
    uint16_t valueCount;
    struct RuntimeValue values[32];
};

#define MAX_RUNTIME_VALUES 32

#define MAX_MUSIC_NOTES 21

typedef char PersistentSaveLayoutMustBe272Bytes[(sizeof(struct PersistentSave) == 272) ? 1 : -1];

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
    const uint8_t* sprite = object->sprite;
    if (object->animationFrame > 0 && object->animationFrame <= object->walkFrameCount
            && object->animationFrame <= MAX_WALK_FRAMES) {
        sprite = object->walkFrames[object->animationFrame - 1u];
    }
    for (unsigned py = 0; py < 8; ++py) {
        int top = object->y + (int) (py * (unsigned) object->height / 8u);
        int bottom = object->y + (int) ((py + 1u) * (unsigned) object->height / 8u);
        for (unsigned px = 0; px < 8; ++px) {
            unsigned packed = sprite[(py * 8u + px) / 2u];
            unsigned colorIndex = (px & 1u) ? packed >> 4 : packed & 0x0Fu;
            if (colorIndex == 0) continue;
            int left = object->x + (int) (px * (unsigned) object->width / 8u);
            int right = object->x + (int) ((px + 1u) * (unsigned) object->width / 8u);
            uint16_t color = colorIndex == 12 ? object->color : SPRITE_PALETTE[colorIndex];
            drawColorRectangle(left, top, right - left, bottom - top, color);
        }
    }
}

static void drawTile(const struct GameData* game, const struct SceneData* scene,
                     unsigned column, unsigned row) {
    unsigned tileIndex = scene->tileMap[row * TILE_MAP_W + column];
    if (tileIndex == 0 || tileIndex > game->tileCount || tileIndex > MAX_TILES) return;
    const struct TileData* tile = &game->tiles[tileIndex - 1u];
    int tileX = (int) column * 8;
    int tileY = (int) row * 8;
    for (unsigned py = 0; py < 8; ++py) {
        for (unsigned px = 0; px < 8; ++px) {
            unsigned packed = tile->sprite[(py * 8u + px) / 2u];
            unsigned colorIndex = (px & 1u) ? packed >> 4 : packed & 0x0Fu;
            if (colorIndex == 0) continue;
            uint16_t color = colorIndex == 12 ? tile->color : SPRITE_PALETTE[colorIndex];
            drawColorRectangle(tileX + (int) px, tileY + (int) py, 1, 1, color);
        }
    }
}

static void drawTileMapRegion(const struct GameData* game, const struct SceneData* scene,
                              int x, int y, int width, int height) {
    int firstColumn = x / 8;
    int lastColumn = (x + width - 1) / 8;
    int firstRow = y / 8;
    int lastRow = (y + height - 1) / 8;
    for (int row = firstRow; row <= lastRow; ++row) {
        for (int column = firstColumn; column <= lastColumn; ++column) {
            if (column < 0 || column >= TILE_MAP_W || row < 0 || row >= TILE_MAP_H) continue;
            drawTile(game, scene, (unsigned) column, (unsigned) row);
        }
    }
}

static void drawTileMap(const struct GameData* game, const struct SceneData* scene) {
    drawTileMapRegion(game, scene, 0, 0, SCREEN_W, SCREEN_H);
}

static const uint8_t FONT_3X5[36][5] = {
    {2,5,7,5,5}, {6,5,6,5,6}, {3,4,4,4,3}, {6,5,5,5,6}, {7,4,6,4,7}, {7,4,6,4,4},
    {3,4,5,5,3}, {5,5,7,5,5}, {7,2,2,2,7}, {1,1,1,5,2}, {5,5,6,5,5}, {4,4,4,4,7},
    {5,7,7,5,5}, {5,7,7,7,5}, {2,5,5,5,2}, {6,5,6,4,4}, {2,5,5,3,1}, {6,5,6,5,5},
    {3,4,2,1,6}, {7,2,2,2,2}, {5,5,5,5,7}, {5,5,5,5,2}, {5,5,7,7,5}, {5,5,2,5,5},
    {5,5,2,2,2}, {7,1,2,4,7}, {7,5,5,5,7}, {2,6,2,2,7}, {6,1,2,4,7}, {6,1,2,1,6},
    {5,5,7,1,1}, {7,4,6,1,6}, {3,4,6,5,2}, {7,1,2,2,2}, {2,5,2,5,2}, {2,5,3,1,6}
};

static uint8_t glyphRow(char value, unsigned row) {
    if (value >= 'a' && value <= 'z') value = (char) (value - 'a' + 'A');
    unsigned index;
    if (value >= 'A' && value <= 'Z') index = (unsigned) (value - 'A');
    else if (value >= '0' && value <= '9') index = (unsigned) (value - '0') + 26u;
    else return 0;
    return FONT_3X5[index][row];
}

static void drawMessage(const char* text) {
    drawColorRectangle(6, 110, 228, 44, 0x1C64);
    drawColorRectangle(8, 112, 224, 40, 0x0000);
    drawColorRectangle(6, 110, 228, 1, 0x26FF);
    drawColorRectangle(6, 153, 228, 1, 0x26FF);
    drawColorRectangle(6, 110, 1, 44, 0x26FF);
    drawColorRectangle(233, 110, 1, 44, 0x26FF);
    for (unsigned i = 0; i < 63 && text[i] != '\0'; ++i) {
        unsigned line = i / 52u;
        unsigned column = i % 52u;
        int x = 14 + (int) column * 4;
        int y = 120 + (int) line * 10;
        if (text[i] == ' ') continue;
        for (unsigned row = 0; row < 5; ++row) {
            uint8_t bits = glyphRow(text[i], row);
            for (unsigned pixel = 0; pixel < 3; ++pixel) {
                if (bits & (1u << (2u - pixel))) drawColorRectangle(x + (int) pixel, y + (int) row, 1, 1, 0x7FFF);
            }
        }
    }
}

static void restoreHeroUnderlay(const struct GameData* game, const struct SceneData* scene,
                                const struct SceneObject* objects,
                                unsigned count, unsigned heroIndex, int x, int y,
                                int width, int height) {
    drawColorRectangle(x, y, width, height, scene->background);
    int right = x + width;
    int bottom = y + height;
    drawTileMapRegion(game, scene, x, y, width, height);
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

static void drawScene(const struct GameData* game, unsigned sceneIndex,
                      const struct SceneObject* objects, unsigned count) {
    const struct SceneData* scene = &game->scenes[sceneIndex];
    for (unsigned i = 0; i < SCREEN_W * SCREEN_H; ++i) VRAM[i] = scene->background;
    drawTileMap(game, scene);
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

static int intersectsAt(int x, int y, int width, int height, const struct SceneObject* object) {
    return x < object->x + object->width && x + width > object->x
        && y < object->y + object->height && y + height > object->y;
}

static int collidesWithWorld(const struct GameData* game, const struct SceneData* scene,
                             const struct SceneObject* objects, unsigned count,
                             unsigned heroIndex, int x, int y, int width, int height,
                             int platformPhysics, int movementY, int previousY) {
    int firstColumn = x / 8;
    int lastColumn = (x + width - 1) / 8;
    int firstRow = y / 8;
    int lastRow = (y + height - 1) / 8;
    for (int row = firstRow; row <= lastRow; ++row) {
        for (int column = firstColumn; column <= lastColumn; ++column) {
            if (column < 0 || column >= TILE_MAP_W || row < 0 || row >= TILE_MAP_H) continue;
            unsigned tileIndex = scene->tileMap[row * TILE_MAP_W + column];
            if (tileIndex > 0 && tileIndex <= game->tileCount && tileIndex <= MAX_TILES
                    && (game->tiles[tileIndex - 1u].flags & 1u)) return 1;
        }
    }
    for (unsigned i = 0; i < count; ++i) {
        if (i == heroIndex || objects[i].kind != OBJECT_PLATFORM) continue;
        if (!intersectsAt(x, y, width, height, &objects[i])) continue;
        if (!platformPhysics || (movementY > 0 && previousY + height <= objects[i].y
                && y + height > objects[i].y)) return 1;
    }
    return 0;
}

static void loadScene(const struct GameData* game, unsigned index,
                      struct SceneObject* objects, unsigned* count,
                      unsigned* heroIndex) {
    const struct SceneData* scene = &game->scenes[index];
    *count = scene->objectCount;
    if (*count > MAX_OBJECTS) *count = MAX_OBJECTS;
    *heroIndex = MAX_OBJECTS;
    for (unsigned i = 0; i < *count; ++i) {
        const struct RomObject* source = &scene->objects[i];
        objects[i].x = source->x;
        objects[i].y = source->y;
        objects[i].width = source->width;
        objects[i].height = source->height;
        objects[i].color = source->color;
        objects[i].kind = source->kind;
        objects[i].speed = source->speed;
        objects[i].walkFrameCount = source->walkFrameCount > MAX_WALK_FRAMES ? MAX_WALK_FRAMES : source->walkFrameCount;
        objects[i].gravity = source->gravity;
        objects[i].jumpStrength = source->jumpStrength;
        objects[i].acceleration = source->acceleration;
        objects[i].platformPhysics = source->platformPhysics;
        for (unsigned p = 0; p < sizeof(objects[i].sprite); ++p) objects[i].sprite[p] = source->sprite[p];
        for (unsigned frame = 0; frame < MAX_WALK_FRAMES; ++frame) {
            for (unsigned p = 0; p < 32; ++p) objects[i].walkFrames[frame][p] = source->walkFrames[frame][p];
        }
        objects[i].velocityX = 0;
        objects[i].velocityY = 0;
        objects[i].animationFrame = 0;
        objects[i].animationTicks = 0;
        if (*heroIndex == MAX_OBJECTS && objects[i].kind == OBJECT_HERO) *heroIndex = i;
    }
}

static uint32_t persistentChecksum(const struct PersistentSave* save) {
    const uint8_t* bytes = (const uint8_t*) save;
    uint32_t hash = 2166136261u;
    for (unsigned i = 8; i < sizeof(*save); ++i) hash = (hash ^ bytes[i]) * 16777619u;
    return hash;
}

static int loadPersistentGame(const struct GameData* game, unsigned* sceneIndex,
                              struct RuntimeValue* values, int* heroX, int* heroY) {
    struct PersistentSave save;
    uint8_t* bytes = (uint8_t*) &save;
    for (unsigned i = 0; i < sizeof(save); ++i) bytes[i] = SRAM[i];
    if (save.magic != SAVE_MAGIC || save.checksum != persistentChecksum(&save)
            || save.valueCount > MAX_RUNTIME_VALUES || save.sceneIndex >= game->sceneCount) return 0;
    *sceneIndex = save.sceneIndex;
    *heroX = save.heroX;
    *heroY = save.heroY;
    for (unsigned i = 0; i < save.valueCount; ++i) values[i] = save.values[i];
    return 1;
}

static void savePersistentGame(unsigned sceneIndex, const struct SceneObject* objects,
                               unsigned count, unsigned heroIndex,
                               const struct RuntimeValue* values) {
    struct PersistentSave save;
    uint8_t* bytes = (uint8_t*) &save;
    for (unsigned i = 0; i < sizeof(save); ++i) bytes[i] = 0;
    save.magic = SAVE_MAGIC;
    save.sceneIndex = (uint16_t) sceneIndex;
    if (heroIndex < count) {
        save.heroX = objects[heroIndex].x;
        save.heroY = objects[heroIndex].y;
    }
    for (unsigned i = 0; i < MAX_RUNTIME_VALUES; ++i) {
        if (values[i].keyHash == 0 || save.valueCount >= MAX_RUNTIME_VALUES) continue;
        save.values[save.valueCount++] = values[i];
    }
    save.checksum = persistentChecksum(&save);
    for (unsigned i = 0; i < 4; ++i) SRAM[i] = 0;
    for (unsigned i = 4; i < sizeof(save); ++i) SRAM[i] = bytes[i];
    for (unsigned i = 0; i < 4; ++i) SRAM[i] = bytes[i];
}

static void playTone(struct MusicPlayer* music, unsigned frequencyRegister, unsigned durationFrames) {
    if (frequencyRegister == 0 || frequencyRegister > 2047 || durationFrames == 0) return;
    music->event = 0;
    unsigned lengthUnits = durationFrames * 4u;
    if (lengthUnits > 64) lengthUnits = 64;
    REG_SOUNDCNT_X = 0x0080;
    REG_SOUNDCNT_L = 0x1177;
    REG_SOUNDCNT_H = 0x0002;
    REG_SOUND1CNT_L = 0;
    REG_SOUND1CNT_H = (uint16_t) (0xF080u | (64u - lengthUnits));
    REG_SOUND1CNT_X = (uint16_t) (0xC000u | (frequencyRegister & 0x07FFu));
}

static void stopMusic(struct MusicPlayer* music) {
    music->event = 0;
    music->noteIndex = 0;
    music->framesLeft = 0;
    REG_SOUND1CNT_H = 0x0080u;
}

static void startMusic(struct MusicPlayer* music, const struct SceneEvent* event) {
    unsigned count = (unsigned) event->valueX;
    if (count == 0 || count > MAX_MUSIC_NOTES) return;
    REG_SOUNDCNT_X = 0x0080u;
    REG_SOUNDCNT_L = 0x1177u;
    REG_SOUNDCNT_H = 0x0002u;
    music->event = event;
    music->noteIndex = 0;
    music->framesLeft = 0;
}

static void updateMusic(struct MusicPlayer* music) {
    if (music->event == 0) return;
    if (music->framesLeft > 0) {
        --music->framesLeft;
        if (music->framesLeft > 0) return;
    }
    unsigned count = (unsigned) music->event->valueX;
    if (music->noteIndex >= count || music->noteIndex >= MAX_MUSIC_NOTES) {
        stopMusic(music);
        return;
    }
    unsigned dataOffset = music->noteIndex * 3u;
    const uint8_t* data = (const uint8_t*) music->event->text;
    unsigned frequencyRegister = (unsigned) data[dataOffset]
            | ((unsigned) data[dataOffset + 1u] << 8);
    unsigned frames = data[dataOffset + 2u];
    if (frames == 0) frames = 1;
    music->framesLeft = frames;
    ++music->noteIndex;
    if (frequencyRegister == 0) {
        REG_SOUND1CNT_H = 0x0080u;
        return;
    }
    REG_SOUNDCNT_X = 0x0080u;
    REG_SOUNDCNT_L = 0x1177u;
    REG_SOUNDCNT_H = 0x0002u;
    REG_SOUND1CNT_L = 0;
    REG_SOUND1CNT_H = 0xF080u;
    REG_SOUND1CNT_X = (uint16_t) (0x8000u | (frequencyRegister & 0x07FFu));
}

static void playSample(struct MusicPlayer* music, unsigned frequencyRegister, unsigned durationFrames,
                       const char* packedSamples) {
    if (frequencyRegister == 0 || frequencyRegister > 2047 || durationFrames == 0) return;
    music->event = 0;
    REG_SOUNDCNT_X = 0x0080u;
    REG_SOUNDCNT_L = 0x4477u;
    REG_SOUNDCNT_H = 0;
    REG_SOUND3CNT_L = 0;
    for (unsigned i = 0; i < 8; ++i) {
        unsigned low = (uint8_t) packedSamples[i * 2u];
        unsigned high = (uint8_t) packedSamples[i * 2u + 1u];
        REG_WAVE_RAM[i] = (uint16_t) (low | (high << 8));
    }
    unsigned lengthUnits = durationFrames * 4u;
    if (lengthUnits > 64u) lengthUnits = 64u;
    REG_SOUND3CNT_L = 0x0080u;
    REG_SOUND3CNT_H = (uint16_t) (0x2000u | (256u - lengthUnits));
    REG_SOUND3CNT_X = (uint16_t) (0xC000u | (frequencyRegister & 0x07FFu));
}

static struct RuntimeValue* runtimeValue(struct RuntimeValue* values, uint32_t keyHash, int create) {
    if (keyHash == 0) keyHash = 1;
    struct RuntimeValue* empty = 0;
    for (unsigned i = 0; i < MAX_RUNTIME_VALUES; ++i) {
        if (values[i].keyHash == keyHash) return &values[i];
        if (values[i].keyHash == 0 && empty == 0) empty = &values[i];
    }
    if (!create || empty == 0) return 0;
    empty->keyHash = keyHash;
    empty->value = 0;
    return empty;
}

static int applyEvent(const struct GameData* game, struct MusicPlayer* music, unsigned* sceneIndex,
                      struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                      struct RuntimeValue* values, int* messageOpen,
                      const struct SceneEvent* event) {
    if (event->action == ACTION_SHOW_TEXT) {
        drawMessage(event->text);
        *messageOpen = 1;
    } else if (event->action == ACTION_SET_FLAG || event->action == ACTION_TOGGLE_FLAG) {
        struct RuntimeValue* value = runtimeValue(values, event->keyHash, 1);
        if (value != 0) value->value = event->action == ACTION_SET_FLAG ? 1 : !value->value;
    } else if (event->action == ACTION_SET_VARIABLE || event->action == ACTION_ADD_VARIABLE) {
        struct RuntimeValue* value = runtimeValue(values, event->keyHash, 1);
        if (value != 0) value->value = event->action == ACTION_SET_VARIABLE
                ? event->valueX : value->value + event->valueX;
    } else if (event->action == ACTION_SAVE_GAME) {
        savePersistentGame(*sceneIndex, objects, *count, *heroIndex, values);
    } else if (event->action == ACTION_PLAY_TONE) {
        playTone(music, (unsigned) event->valueX, (unsigned) event->valueY);
    } else if (event->action == ACTION_PLAY_MUSIC) {
        startMusic(music, event);
    } else if (event->action == ACTION_PLAY_SAMPLE) {
        playSample(music, (unsigned) event->valueX, (unsigned) event->valueY, event->text);
    } else if (event->action == ACTION_MOVE_OBJECT) {
        if (event->objectIndex >= *count) return 0;
        struct SceneObject* object = &objects[event->objectIndex];
        int x = object->x + event->valueX;
        int y = object->y + event->valueY;
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x > SCREEN_W - object->width) x = SCREEN_W - object->width;
        if (y > SCREEN_H - object->height) y = SCREEN_H - object->height;
        const struct SceneData* scene = &game->scenes[*sceneIndex];
        if (object->kind == OBJECT_HERO && collidesWithWorld(game, scene, objects, *count,
                event->objectIndex, x, y, object->width, object->height,
                object->platformPhysics, event->valueY, object->y)) return 0;
        object->x = (int16_t) x;
        object->y = (int16_t) y;
        drawScene(game, *sceneIndex, objects, *count);
    } else if (event->action == ACTION_GO_TO_SCENE && event->sceneIndex < game->sceneCount
            && event->sceneIndex < MAX_SCENES) {
        *sceneIndex = event->sceneIndex;
        loadScene(game, *sceneIndex, objects, count, heroIndex);
        drawScene(game, *sceneIndex, objects, *count);
        return 1;
    }
    return 0;
}

static int runEvents(const struct GameData* game, struct MusicPlayer* music, unsigned* sceneIndex,
                     struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                     struct RuntimeValue* values, int* messageOpen,
                     unsigned trigger, uint16_t pressedKeys, int interactObject) {
    const struct SceneData* scene = &game->scenes[*sceneIndex];
    unsigned eventCount = scene->eventCount;
    if (eventCount > MAX_EVENTS) eventCount = MAX_EVENTS;
    for (unsigned i = 0; i < eventCount; ++i) {
        const struct SceneEvent* event = &scene->events[i];
        if (event->trigger != trigger) continue;
        if (trigger == EVENT_BUTTON && (event->buttonMask & pressedKeys) == 0) continue;
        if (trigger == EVENT_INTERACT && event->targetObject != 0xFF
                && event->targetObject != (unsigned) interactObject) continue;
        if (applyEvent(game, music, sceneIndex, objects, count, heroIndex, values, messageOpen, event)) return 1;
        if (*messageOpen) return 0;
    }
    return 0;
}

static void runStartEvents(const struct GameData* game, struct MusicPlayer* music, unsigned* sceneIndex,
                           struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                           struct RuntimeValue* values, int* messageOpen) {
    stopMusic(music);
    for (unsigned chained = 0; chained < MAX_SCENES; ++chained) {
        if (!runEvents(game, music, sceneIndex, objects, count, heroIndex, values, messageOpen,
                       EVENT_ON_START, 0, -1)) return;
    }
}

static void updateHero(const struct GameData* game, unsigned sceneIndex,
                       struct SceneObject* objects, unsigned count, unsigned heroIndex,
                       uint16_t keys, uint16_t newlyPressed) {
    if (heroIndex == MAX_OBJECTS) return;
    const struct SceneData* scene = &game->scenes[sceneIndex];
    struct SceneObject* hero = &objects[heroIndex];
    int oldX = hero->x;
    int oldY = hero->y;
    uint8_t oldFrame = hero->animationFrame;
    int dx = ((keys & KEY_RIGHT) != 0) - ((keys & KEY_LEFT) != 0);

    if (hero->platformPhysics) {
        int maximum = hero->speed > 0 ? hero->speed : 1;
        int acceleration = hero->acceleration > 0 ? hero->acceleration : 1;
        if (dx != 0) {
            hero->velocityX += dx * acceleration;
            if (hero->velocityX > maximum) hero->velocityX = (int16_t) maximum;
            if (hero->velocityX < -maximum) hero->velocityX = (int16_t) -maximum;
        } else if (hero->velocityX > 0) {
            hero->velocityX -= acceleration;
            if (hero->velocityX < 0) hero->velocityX = 0;
        } else if (hero->velocityX < 0) {
            hero->velocityX += acceleration;
            if (hero->velocityX > 0) hero->velocityX = 0;
        }

        int grounded = hero->y + hero->height >= SCREEN_H
                || collidesWithWorld(game, scene, objects, count, heroIndex,
                        hero->x, hero->y + 1, hero->width, hero->height, 1, 1, hero->y);
        if ((newlyPressed & KEY_A) != 0 && grounded) hero->velocityY = (int16_t) -hero->jumpStrength;
        else if (grounded && hero->velocityY > 0) hero->velocityY = 0;
        int gravity = hero->gravity;
        if (gravity > 0) {
            hero->velocityY += (int16_t) gravity;
            if (hero->velocityY > 10) hero->velocityY = 10;
        }

        int xSteps = hero->velocityX < 0 ? -hero->velocityX : hero->velocityX;
        int xDirection = (hero->velocityX > 0) - (hero->velocityX < 0);
        for (int step = 0; step < xSteps; ++step) {
            int nextX = hero->x + xDirection;
            if (nextX < 0 || nextX > SCREEN_W - hero->width
                    || collidesWithWorld(game, scene, objects, count, heroIndex,
                            nextX, hero->y, hero->width, hero->height, 1, 0, hero->y)) {
                hero->velocityX = 0;
                break;
            }
            hero->x = (int16_t) nextX;
        }

        int ySteps = hero->velocityY < 0 ? -hero->velocityY : hero->velocityY;
        int yDirection = (hero->velocityY > 0) - (hero->velocityY < 0);
        for (int step = 0; step < ySteps; ++step) {
            int nextY = hero->y + yDirection;
            if (nextY < 0 || nextY > SCREEN_H - hero->height
                    || collidesWithWorld(game, scene, objects, count, heroIndex,
                            hero->x, nextY, hero->width, hero->height, 1, yDirection, hero->y)) {
                hero->velocityY = 0;
                break;
            }
            hero->y = (int16_t) nextY;
        }
        if (hero->y > SCREEN_H - hero->height) {
            hero->y = (int16_t) (SCREEN_H - hero->height);
            hero->velocityY = 0;
        }
    } else {
        int dy = ((keys & KEY_DOWN) != 0) - ((keys & KEY_UP) != 0);
        int speed = hero->speed > 0 ? hero->speed : 1;
        int x = hero->x + dx * speed;
        int y = hero->y + dy * speed;
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x > SCREEN_W - hero->width) x = SCREEN_W - hero->width;
        if (y > SCREEN_H - hero->height) y = SCREEN_H - hero->height;
        if (collidesWithWorld(game, scene, objects, count, heroIndex, x, hero->y,
                hero->width, hero->height, 0, 0, hero->y)) x = hero->x;
        if (collidesWithWorld(game, scene, objects, count, heroIndex, x, y,
                hero->width, hero->height, 0, dy, hero->y)) y = hero->y;
        hero->x = (int16_t) x;
        hero->y = (int16_t) y;
    }

    if (hero->walkFrameCount > 0 && dx != 0 && oldX != hero->x) {
        if (++hero->animationTicks >= 6) {
            hero->animationTicks = 0;
            hero->animationFrame = hero->animationFrame >= hero->walkFrameCount
                    ? 1 : (uint8_t) (hero->animationFrame + 1u);
        }
    } else {
        hero->animationTicks = 0;
        hero->animationFrame = 0;
    }

    if (oldX != hero->x || oldY != hero->y || oldFrame != hero->animationFrame) {
        restoreHeroUnderlay(game, scene, objects, count, heroIndex,
                oldX, oldY, hero->width, hero->height);
        drawObject(hero);
    }
}

static int runInteractionEvents(const struct GameData* game, struct MusicPlayer* music, unsigned* sceneIndex,
                                struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                                struct RuntimeValue* values, int* messageOpen) {
    if (*heroIndex == MAX_OBJECTS) return 0;
    const struct SceneData* scene = &game->scenes[*sceneIndex];
    unsigned eventCount = scene->eventCount;
    if (eventCount > MAX_EVENTS) eventCount = MAX_EVENTS;
    for (unsigned i = 0; i < eventCount; ++i) {
        const struct SceneEvent* event = &scene->events[i];
        if (event->trigger != EVENT_INTERACT) continue;
        int targetOverlapped = event->targetObject == 0xFF;
        if (!targetOverlapped && event->targetObject < *count) {
            targetOverlapped = overlaps(&objects[*heroIndex], &objects[event->targetObject]);
        }
        if (!targetOverlapped) continue;
        if (applyEvent(game, music, sceneIndex, objects, count, heroIndex, values, messageOpen, event)) return 1;
        if (*messageOpen) return 0;
    }
    return 0;
}

__attribute__((section(".text.start"), used, noreturn))
void _start(void) {
    const struct GameData* game = GBA_ROM_GAME;
    struct SceneObject objects[MAX_OBJECTS];
    struct RuntimeValue values[MAX_RUNTIME_VALUES];
    struct MusicPlayer music = {0, 0, 0};
    int messageOpen = 0;
    int messageReadyToDismiss = 0;
    for (unsigned i = 0; i < MAX_RUNTIME_VALUES; ++i) {
        values[i].keyHash = 0;
        values[i].value = 0;
    }
    unsigned sceneCount = game->sceneCount;
    if (sceneCount == 0 || sceneCount > MAX_SCENES) sceneCount = 1;
    unsigned sceneIndex = game->startScene < sceneCount ? game->startScene : 0;
    int savedHeroX = 0;
    int savedHeroY = 0;
    int restoredSave = loadPersistentGame(game, &sceneIndex, values, &savedHeroX, &savedHeroY);
    unsigned count;
    unsigned heroIndex;
    loadScene(game, sceneIndex, objects, &count, &heroIndex);
    if (restoredSave && heroIndex < count) {
        if (savedHeroX < 0) savedHeroX = 0;
        if (savedHeroY < 0) savedHeroY = 0;
        if (savedHeroX > SCREEN_W - objects[heroIndex].width) savedHeroX = SCREEN_W - objects[heroIndex].width;
        if (savedHeroY > SCREEN_H - objects[heroIndex].height) savedHeroY = SCREEN_H - objects[heroIndex].height;
        objects[heroIndex].x = (int16_t) savedHeroX;
        objects[heroIndex].y = (int16_t) savedHeroY;
    }

    REG_DISPCNT = 0x0403;
    drawScene(game, sceneIndex, objects, count);
    runStartEvents(game, &music, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);

    uint16_t previousKeys = 0;
    for (;;) {
        waitForVBlank();
        updateMusic(&music);
        uint16_t keys = (uint16_t) (~REG_KEYINPUT) & 0x03FF;
        uint16_t newlyPressed = keys & (uint16_t) ~previousKeys;
        previousKeys = keys;
        if (messageOpen) {
            if (keys == 0) messageReadyToDismiss = 1;
            if (messageReadyToDismiss && keys != 0) {
                messageOpen = 0;
                messageReadyToDismiss = 0;
                drawScene(game, sceneIndex, objects, count);
            }
            continue;
        }
        if (newlyPressed != 0) {
            int changedScene = runEvents(game, &music, &sceneIndex, objects, &count, &heroIndex,
                    values, &messageOpen, EVENT_BUTTON, newlyPressed, -1);
            if (changedScene) {
                runStartEvents(game, &music, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                continue;
            }
            if (messageOpen) continue;
        }
        if ((newlyPressed & KEY_A) != 0) {
            int changedScene = 0;
            if (heroIndex != MAX_OBJECTS) {
                changedScene = runInteractionEvents(game, &music, &sceneIndex, objects, &count, &heroIndex,
                        values, &messageOpen);
                if (changedScene) {
                    runStartEvents(game, &music, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                    continue;
                }
                if (messageOpen) continue;
                const struct SceneData* scene = &game->scenes[sceneIndex];
                for (unsigned i = 0; i < count; ++i) {
                    if (objects[i].kind != OBJECT_PORTAL || !overlaps(&objects[heroIndex], &objects[i])) continue;
                    for (unsigned t = 0; t < scene->transitionCount && t < MAX_TRANSITIONS; ++t) {
                        if ((scene->transitions[t].objectIndex == i || scene->transitions[t].objectIndex == 0xFFFF)
                                && scene->transitions[t].sceneIndex < sceneCount) {
                            sceneIndex = scene->transitions[t].sceneIndex;
                            loadScene(game, sceneIndex, objects, &count, &heroIndex);
                            drawScene(game, sceneIndex, objects, count);
                            changedScene = 1;
                            break;
                        }
                    }
                    if (changedScene) break;
                    break;
                }
            }
            if (changedScene) {
                runStartEvents(game, &music, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                continue;
            }
        }
        if (heroIndex == MAX_OBJECTS) continue;
        updateHero(game, sceneIndex, objects, count, heroIndex, keys, newlyPressed);
    }
}
