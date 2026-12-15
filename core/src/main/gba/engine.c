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
#define DIRECTION_ANIMATION_DIRECTIONS 3
#define DIRECTION_ANIMATION_RECORD_SIZE (DIRECTION_ANIMATION_DIRECTIONS * MAX_WALK_FRAMES * 32)
#define TILE_MAP_W 240
#define TILE_MAP_H 160
#define GBA_ROM_GAME ((const struct GameData*) 0x08010000u)
#define RUNTIME_OBJECT_MEMORY 0x02000000u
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
#define REG_SOUND2CNT_L (*(volatile uint16_t*) 0x04000068u)
#define REG_SOUND2CNT_H (*(volatile uint16_t*) 0x0400006Cu)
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
    ACTION_START_BATTLE = 5,
    ACTION_GIVE_ITEM = 6,
    ACTION_ADD_CREATURE = 7,
    ACTION_SET_VARIABLE = 8,
    ACTION_ADD_VARIABLE = 9,
    ACTION_SAVE_GAME = 10,
    ACTION_PLAY_TONE = 11,
    ACTION_PLAY_MUSIC = 12,
    ACTION_PLAY_SAMPLE = 13,
    ACTION_ENABLE_AUTOSAVE = 14,
    ACTION_OPEN_INVENTORY = 15,
    ACTION_OPEN_PARTY = 16,
    ACTION_SHOW_CHOICES = 17,
    ACTION_RUN_SCRIPT = 18,
    ACTION_USE_ITEM = 20,
    ACTION_EQUIP_ITEM = 21,
    ACTION_OPEN_EQUIPMENT = 22
};
enum { CONDITION_NONE = 0, CONDITION_FLAG_TRUE = 1, CONDITION_FLAG_FALSE = 2,
       CONDITION_VARIABLE_NONZERO = 3, CONDITION_VARIABLE_ZERO = 4, CONDITION_ITEM_AVAILABLE = 5,
       CONDITION_VARIABLE_EQUALS = 6, CONDITION_VARIABLE_NOT_EQUALS = 7,
       CONDITION_VARIABLE_GREATER = 8, CONDITION_VARIABLE_LESS = 9,
       CONDITION_VARIABLE_AT_LEAST = 10, CONDITION_VARIABLE_AT_MOST = 11 };
enum { BATTLE_PROFILE_MARKER = 0x7D01, BATTLE_PROFILE_MAGIC = 0xB7, MAX_BATTLE_ACTORS = 8 };
enum { BATTLE_ATTACK = 0, BATTLE_HEAL = 1, BATTLE_DEFEND = 2, BATTLE_WAIT = 3 };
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
    uint8_t directionSprites[3][32];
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
    uint8_t directionSprites[3][32];
    uint8_t directionFlags;
    uint8_t directionWalkFrameMask;
    uint8_t directionAnimationIndex;
    int16_t velocityX;
    int16_t velocityY;
    uint8_t animationFrame;
    uint8_t animationTicks;
    uint8_t facing;
    uint8_t active;
    uint8_t templateIndex;
};

/* Reserve two words after the fixed EWRAM entity array; the ROM runtime has no .bss. */
#define cameraX (*(int32_t*) (RUNTIME_OBJECT_MEMORY + MAX_OBJECTS * sizeof(struct SceneObject)))
#define cameraY (*(int32_t*) (RUNTIME_OBJECT_MEMORY + MAX_OBJECTS * sizeof(struct SceneObject) + sizeof(int32_t)))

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
    char text[1024];
};

struct SceneData {
    uint16_t background;
    uint16_t objectCount;
    uint16_t transitionCount;
    uint16_t eventCount;
    uint16_t mapWidth;
    uint16_t mapHeight;
    uint32_t mapOffset;
    struct RomObject objects[MAX_OBJECTS];
    struct SceneTransition {
        uint16_t objectIndex;
        uint16_t sceneIndex;
    } transitions[MAX_TRANSITIONS];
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

typedef char RomObjectLayoutMustBe216Bytes[(sizeof(struct RomObject) == 216) ? 1 : -1];
typedef char SceneEventLayoutMustBe1040Bytes[(sizeof(struct SceneEvent) == 1040) ? 1 : -1];
typedef char SceneDataLayoutMustMatchExporter[(sizeof(struct SceneData) == 61200) ? 1 : -1];

static unsigned tileMapDataSize(const struct GameData* game) {
    unsigned bytes = 0;
    unsigned count = game->sceneCount < MAX_SCENES ? game->sceneCount : MAX_SCENES;
    for (unsigned i = 0; i < count; ++i) {
        const struct SceneData* scene = &game->scenes[i];
        unsigned width = scene->mapWidth;
        unsigned height = scene->mapHeight;
        if (width > TILE_MAP_W) width = TILE_MAP_W;
        if (height > TILE_MAP_H) height = TILE_MAP_H;
        bytes += width * height;
    }
    return bytes;
}

static const uint8_t* directionalAnimationData(const struct GameData* game) {
    return (const uint8_t*) game + 8u + MAX_TILES * sizeof(struct TileData)
            + (unsigned) game->sceneCount * sizeof(struct SceneData) + tileMapDataSize(game);
}

static const uint8_t* sceneTileMap(const struct GameData* game, const struct SceneData* scene) {
    return (const uint8_t*) game + scene->mapOffset;
}

struct RuntimeValue {
    uint32_t keyHash;
    int32_t value;
};

struct MusicPlayer {
    const struct SceneEvent* event;
    unsigned noteIndex;
    unsigned framesLeft;
    unsigned channel;
    unsigned loop;
};

struct BattleActor {
    uint32_t hpVariableHash;
    unsigned team;
    unsigned hp;
    unsigned maxHp;
    unsigned attack;
    unsigned defense;
    unsigned speed;
    unsigned defaultAction;
    unsigned guarding;
    unsigned acted;
    char name[20];
};

struct BattleState {
    unsigned active;
    unsigned generic;
    unsigned actorCount;
    unsigned teamCount;
    unsigned playerTeam;
    unsigned selectedAction;
    unsigned selectedActor;
    struct BattleActor actors[MAX_BATTLE_ACTORS];
    unsigned playerHp;
    unsigned playerMaxHp;
    unsigned enemyHp;
    unsigned enemyMaxHp;
    unsigned playerAttack;
    unsigned enemyAttack;
    char enemyName[24];
};

struct RuntimeState {
    struct MusicPlayer music[2];
    struct BattleState battle;
    const struct SceneEvent* choiceEvent;
    unsigned choiceIndex;
    unsigned choiceCount;
    unsigned choiceNextEventIndex;
    unsigned choiceTrigger;
    uint16_t choicePressedKeys;
    int choiceInteractObject;
};

#define MAX_RUNTIME_VALUES 128

struct LegacyPersistentSave {
    uint32_t magic;
    uint32_t checksum;
    uint16_t sceneIndex;
    int16_t heroX;
    int16_t heroY;
    uint16_t valueCount;
    struct RuntimeValue values[32];
};

struct PersistentSave {
    uint32_t magic;
    uint32_t checksum;
    uint16_t sceneIndex;
    int16_t heroX;
    int16_t heroY;
    uint16_t valueCount;
    struct RuntimeValue values[MAX_RUNTIME_VALUES];
};

#define MAX_MUSIC_NOTES 21

typedef char LegacyPersistentSaveLayoutMustBe272Bytes[(sizeof(struct LegacyPersistentSave) == 272) ? 1 : -1];
typedef char PersistentSaveLayoutMustBe1040Bytes[(sizeof(struct PersistentSave) == 1040) ? 1 : -1];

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

static int directionalAnimationIndexForFacing(uint8_t facing) {
    if (facing == 1) return 1; /* Left */
    if (facing == 2) return 2; /* Right */
    if (facing == 3) return 0; /* Up */
    return -1;
}

static unsigned activeWalkFrameCount(const struct SceneObject* object) {
    int direction = directionalAnimationIndexForFacing(object->facing);
    if (direction >= 0 && (object->directionWalkFrameMask & (1u << direction)) != 0) return MAX_WALK_FRAMES;
    return object->walkFrameCount;
}

static void drawObject(const struct GameData* game, const struct SceneObject* object) {
    if (!object->active || object->width <= 0 || object->height <= 0) return;
    const uint8_t* sprite = object->sprite;
    int flip = 0;
    int customDirection = 0;
    if (object->facing == 1) {
        if ((object->directionFlags & 2u) != 0) { sprite = object->directionSprites[1]; customDirection = 1; }
        else flip = 1;
    } else if (object->facing == 2) {
        if ((object->directionFlags & 4u) != 0) { sprite = object->directionSprites[2]; customDirection = 1; }
    } else if (object->facing == 3 && (object->directionFlags & 1u) != 0) {
        sprite = object->directionSprites[0];
        customDirection = 1;
    }
    if (object->animationFrame > 0 && object->animationFrame <= MAX_WALK_FRAMES) {
        int direction = directionalAnimationIndexForFacing(object->facing);
        if (direction >= 0 && (object->directionWalkFrameMask & (1u << direction)) != 0) {
            unsigned frameOffset = (unsigned) object->directionAnimationIndex * DIRECTION_ANIMATION_RECORD_SIZE
                    + ((unsigned) direction * MAX_WALK_FRAMES + object->animationFrame - 1u) * 32u;
            sprite = directionalAnimationData(game) + frameOffset;
            flip = 0;
        } else if (!customDirection && object->animationFrame <= object->walkFrameCount) {
            sprite = object->walkFrames[object->animationFrame - 1u];
        }
    }
    int screenObjectX = object->x - cameraX;
    int screenObjectY = object->y - cameraY;
    for (unsigned py = 0; py < 8; ++py) {
        int top = screenObjectY + (int) (py * (unsigned) object->height / 8u);
        int bottom = screenObjectY + (int) ((py + 1u) * (unsigned) object->height / 8u);
        for (unsigned px = 0; px < 8; ++px) {
            unsigned sourceX = flip ? 7u - px : px;
            unsigned packed = sprite[(py * 8u + sourceX) / 2u];
            unsigned colorIndex = (sourceX & 1u) ? packed >> 4 : packed & 0x0Fu;
            if (colorIndex == 0) continue;
            int left = screenObjectX + (int) (px * (unsigned) object->width / 8u);
            int right = screenObjectX + (int) ((px + 1u) * (unsigned) object->width / 8u);
            uint16_t color = colorIndex == 12 ? object->color : SPRITE_PALETTE[colorIndex];
            drawColorRectangle(left, top, right - left, bottom - top, color);
        }
    }
}

static void drawTile(const struct GameData* game, const struct SceneData* scene,
                     unsigned column, unsigned row) {
    unsigned tileIndex = sceneTileMap(game, scene)[row * scene->mapWidth + column];
    if (tileIndex == 0 || tileIndex > game->tileCount || tileIndex > MAX_TILES) return;
    const struct TileData* tile = &game->tiles[tileIndex - 1u];
    int tileX = (int) column * 8 - cameraX;
    int tileY = (int) row * 8 - cameraY;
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
            if (column < 0 || column >= scene->mapWidth || row < 0 || row >= scene->mapHeight) continue;
            drawTile(game, scene, (unsigned) column, (unsigned) row);
        }
    }
}

static void drawTileMap(const struct GameData* game, const struct SceneData* scene) {
    drawTileMapRegion(game, scene, cameraX, cameraY, SCREEN_W, SCREEN_H);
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

static unsigned appendText(char* output, unsigned length, unsigned limit, const char* input) {
    if (input == 0) return length;
    for (unsigned i = 0; input[i] != '\0' && length + 1u < limit; ++i) output[length++] = input[i];
    output[length] = '\0';
    return length;
}

static unsigned appendNumber(char* output, unsigned length, unsigned limit, unsigned value) {
    char digits[10];
    unsigned count = 0;
    do {
        digits[count++] = (char) ('0' + value % 10u);
        value /= 10u;
    } while (value != 0 && count < sizeof(digits));
    while (count > 0 && length + 1u < limit) output[length++] = digits[--count];
    output[length] = '\0';
    return length;
}

static void drawTextAt(const char* text, int x, int y, unsigned maxCharacters);

static void drawBattle(const struct BattleState* battle) {
    if (battle->generic) {
        drawColorRectangle(10, 12, 220, 94, 0x1C64);
        drawColorRectangle(12, 14, 216, 90, 0x0000);
        drawColorRectangle(10, 12, 220, 1, 0x26FF);
        drawColorRectangle(10, 105, 220, 1, 0x26FF);
        drawTextAt("COMBATE POR EQUIPOS", 18, 19, 52);
        for (unsigned index = 0; index < battle->actorCount; ++index) {
            const struct BattleActor* actor = &battle->actors[index];
            char line[64];
            unsigned length = 0;
            line[0] = '\0';
            length = appendText(line, length, sizeof(line), actor->team == battle->playerTeam ? "A " : "B ");
            if (actor->team == battle->playerTeam && !actor->acted && index == battle->selectedActor && actor->hp != 0) {
                length = appendText(line, length, sizeof(line), "> ");
            }
            length = appendText(line, length, sizeof(line), actor->name);
            length = appendText(line, length, sizeof(line), " ");
            length = appendNumber(line, length, sizeof(line), actor->hp);
            length = appendText(line, length, sizeof(line), "/");
            appendNumber(line, length, sizeof(line), actor->maxHp);
            drawTextAt(line, 18, 28 + (int) index * 8, 52);
        }
        static const char* actionLabels[] = {"ATAQUE", "CURAR", "DEFENDER", "ESPERAR"};
        unsigned action = battle->selectedAction < 4u ? battle->selectedAction : 0u;
        char selection[64];
        unsigned selectionLength = 0;
        selection[0] = '\0';
        selectionLength = appendText(selection, selectionLength, sizeof(selection), "ACCION: ");
        appendText(selection, selectionLength, sizeof(selection), actionLabels[action]);
        drawTextAt(selection, 18, 98, 52);
        drawMessage("IZQ DER UNIDAD ARR ABA ACCION A OK B HUIR");
        return;
    }
    drawColorRectangle(13, 15, 214, 82, 0x1C64);
    drawColorRectangle(16, 18, 208, 76, 0x0000);
    drawColorRectangle(20, 24, 200, 2, 0x26FF);
    drawColorRectangle(20, 88, 200, 2, 0x26FF);
    unsigned enemyWidth = 176;
    unsigned enemyFill = 0;
    for (unsigned pixel = 1; pixel <= enemyWidth; ++pixel) {
        if (battle->enemyHp * enemyWidth >= battle->enemyMaxHp * pixel) ++enemyFill;
    }
    drawColorRectangle(32, 48, (int) enemyWidth, 5, 0x38EA);
    drawColorRectangle(32, 48, (int) enemyFill, 5, battle->enemyHp * 3u > battle->enemyMaxHp ? 0x2CF5 : 0x2165);
    unsigned playerWidth = 176;
    unsigned playerFill = 0;
    for (unsigned pixel = 1; pixel <= playerWidth; ++pixel) {
        if (battle->playerHp * playerWidth >= battle->playerMaxHp * pixel) ++playerFill;
    }
    drawColorRectangle(32, 69, (int) playerWidth, 5, 0x38EA);
    drawColorRectangle(32, 69, (int) playerFill, 5, battle->playerHp * 3u > battle->playerMaxHp ? 0x2CF5 : 0x2165);
    char line[64];
    unsigned length = 0;
    line[0] = '\0';
    length = appendText(line, length, sizeof(line), battle->enemyName);
    length = appendText(line, length, sizeof(line), " ENEMIGO ");
    length = appendNumber(line, length, sizeof(line), battle->enemyHp);
    length = appendText(line, length, sizeof(line), "/");
    length = appendNumber(line, length, sizeof(line), battle->enemyMaxHp);
    length = appendText(line, length, sizeof(line), " TU ");
    length = appendNumber(line, length, sizeof(line), battle->playerHp);
    length = appendText(line, length, sizeof(line), "/");
    length = appendNumber(line, length, sizeof(line), battle->playerMaxHp);
    appendText(line, length, sizeof(line), " A ATACA B HUIR");
    drawMessage(line);
}

static void restoreHeroUnderlay(const struct GameData* game, const struct SceneData* scene,
                                const struct SceneObject* objects,
                                unsigned count, unsigned heroIndex, int x, int y,
                                int width, int height) {
    drawColorRectangle(x - cameraX, y - cameraY, width, height, scene->background);
    int right = x + width;
    int bottom = y + height;
    drawTileMapRegion(game, scene, x, y, width, height);
    for (unsigned i = 0; i < count; ++i) {
        if (i == heroIndex || !objects[i].active) continue;
        const struct SceneObject* object = &objects[i];
        int left = object->x > x ? object->x : x;
        int top = object->y > y ? object->y : y;
        int clippedRight = object->x + object->width < right ? object->x + object->width : right;
        int clippedBottom = object->y + object->height < bottom ? object->y + object->height : bottom;
        if (clippedRight > left && clippedBottom > top) {
            drawObject(game, object);
        }
    }
}

static int scenePixelWidth(const struct SceneData* scene) {
    unsigned width = scene->mapWidth;
    if (width < 1u || width > TILE_MAP_W) width = SCREEN_W / 8u;
    return (int) width * 8;
}

static int scenePixelHeight(const struct SceneData* scene) {
    unsigned height = scene->mapHeight;
    if (height < 1u || height > TILE_MAP_H) height = SCREEN_H / 8u;
    return (int) height * 8;
}

static int sceneObjectMaxX(const struct SceneData* scene, int objectWidth) {
    int maximum = scenePixelWidth(scene) - objectWidth;
    return maximum < 0 ? 0 : maximum;
}

static int sceneObjectMaxY(const struct SceneData* scene, int objectHeight) {
    int maximum = scenePixelHeight(scene) - objectHeight;
    return maximum < 0 ? 0 : maximum;
}

static void updateCamera(const struct SceneData* scene, const struct SceneObject* objects, unsigned count) {
    const struct SceneObject* hero = 0;
    for (unsigned i = 0; i < count; ++i) {
        if (objects[i].active && objects[i].kind == OBJECT_HERO) { hero = &objects[i]; break; }
    }
    int maxX = scenePixelWidth(scene) - SCREEN_W;
    int maxY = scenePixelHeight(scene) - SCREEN_H;
    if (maxX < 0) maxX = 0;
    if (maxY < 0) maxY = 0;
    if (hero != 0) {
        cameraX = hero->x + hero->width / 2 - SCREEN_W / 2;
        cameraY = hero->y + hero->height / 2 - SCREEN_H / 2;
    } else {
        cameraX = 0;
        cameraY = 0;
    }
    if (cameraX < 0) cameraX = 0;
    if (cameraY < 0) cameraY = 0;
    if (cameraX > maxX) cameraX = maxX;
    if (cameraY > maxY) cameraY = maxY;
}

static void drawScene(const struct GameData* game, unsigned sceneIndex,
                      const struct SceneObject* objects, unsigned count) {
    const struct SceneData* scene = &game->scenes[sceneIndex];
    updateCamera(scene, objects, count);
    for (unsigned i = 0; i < SCREEN_W * SCREEN_H; ++i) VRAM[i] = scene->background;
    drawTileMap(game, scene);
    for (unsigned i = 0; i < count; ++i) drawObject(game, &objects[i]);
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
            if (column < 0 || column >= scene->mapWidth || row < 0 || row >= scene->mapHeight) continue;
            unsigned tileIndex = sceneTileMap(game, scene)[row * scene->mapWidth + column];
            if (tileIndex > 0 && tileIndex <= game->tileCount && tileIndex <= MAX_TILES
                    && (game->tiles[tileIndex - 1u].flags & 1u)) return 1;
        }
    }
    for (unsigned i = 0; i < count; ++i) {
        if (i == heroIndex || !objects[i].active || objects[i].kind != OBJECT_PLATFORM) continue;
        if (!intersectsAt(x, y, width, height, &objects[i])) continue;
        if (!platformPhysics || (movementY > 0 && previousY + height <= objects[i].y
                && y + height > objects[i].y)) return 1;
    }
    return 0;
}

static unsigned surfaceFriction(const struct GameData* game, const struct SceneData* scene,
                                const struct SceneObject* hero) {
    int column = (hero->x + hero->width / 2) / 8;
    int row = (hero->y + hero->height) / 8;
    if (row >= scene->mapHeight) row = scene->mapHeight - 1;
    if (column < 0 || column >= scene->mapWidth || row < 0 || row >= scene->mapHeight) return 1;
    unsigned tileIndex = sceneTileMap(game, scene)[row * scene->mapWidth + column];
    if (tileIndex == 0 || tileIndex > game->tileCount || tileIndex > MAX_TILES) return 1;
    unsigned friction = (game->tiles[tileIndex - 1u].flags >> 1) & 7u;
    return friction > 4u ? 4u : friction;
}

static unsigned surfaceBounce(const struct GameData* game, const struct SceneData* scene,
                              const struct SceneObject* hero) {
    int column = (hero->x + hero->width / 2) / 8;
    int row = (hero->y + hero->height) / 8;
    if (row >= scene->mapHeight) row = scene->mapHeight - 1;
    if (column < 0 || column >= scene->mapWidth || row < 0 || row >= scene->mapHeight) return 0;
    unsigned tileIndex = sceneTileMap(game, scene)[row * scene->mapWidth + column];
    if (tileIndex == 0 || tileIndex > game->tileCount || tileIndex > MAX_TILES) return 0;
    unsigned bounce = (game->tiles[tileIndex - 1u].flags >> 4) & 7u;
    return bounce > 4u ? 4u : bounce;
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
        objects[i].platformPhysics = source->platformPhysics & 1u;
        objects[i].directionFlags = (uint8_t) ((source->platformPhysics >> 1) & 7u);
        objects[i].directionWalkFrameMask = (uint8_t) ((source->platformPhysics >> 4) & 7u);
        objects[i].directionAnimationIndex = (uint8_t) (source->platformPhysics >> 8);
        for (unsigned p = 0; p < sizeof(objects[i].sprite); ++p) objects[i].sprite[p] = source->sprite[p];
        for (unsigned frame = 0; frame < MAX_WALK_FRAMES; ++frame) {
            for (unsigned p = 0; p < 32; ++p) objects[i].walkFrames[frame][p] = source->walkFrames[frame][p];
        }
        for (unsigned direction = 0; direction < 3; ++direction) {
            for (unsigned p = 0; p < 32; ++p) {
                objects[i].directionSprites[direction][p] = source->directionSprites[direction][p];
            }
        }
        objects[i].velocityX = 0;
        objects[i].velocityY = 0;
        objects[i].animationFrame = 0;
        objects[i].animationTicks = 0;
        objects[i].facing = 0;
        objects[i].active = 1;
        objects[i].templateIndex = (uint8_t) i;
        if (*heroIndex == MAX_OBJECTS && objects[i].kind == OBJECT_HERO) *heroIndex = i;
    }
}

static uint32_t persistentChecksumBytes(const void* data, unsigned size) {
    const uint8_t* bytes = (const uint8_t*) data;
    uint32_t hash = 2166136261u;
    for (unsigned i = 8; i < size; ++i) hash = (hash ^ bytes[i]) * 16777619u;
    return hash;
}

static uint32_t persistentChecksum(const struct PersistentSave* save) {
    return persistentChecksumBytes(save, sizeof(*save));
}

static int loadPersistentGame(const struct GameData* game, unsigned* sceneIndex,
                              struct RuntimeValue* values, int* heroX, int* heroY) {
    struct PersistentSave save;
    uint8_t* bytes = (uint8_t*) &save;
    for (unsigned i = 0; i < sizeof(save); ++i) bytes[i] = SRAM[i];
    if (save.magic == SAVE_MAGIC && save.checksum == persistentChecksum(&save)
            && save.valueCount <= MAX_RUNTIME_VALUES && save.sceneIndex < game->sceneCount) {
        *sceneIndex = save.sceneIndex;
        *heroX = save.heroX;
        *heroY = save.heroY;
        for (unsigned i = 0; i < save.valueCount; ++i) values[i] = save.values[i];
        return 1;
    }

    /* Preserve SRAM saves created before the 32-to-128 value capacity change. */
    struct LegacyPersistentSave legacy;
    uint8_t* legacyBytes = (uint8_t*) &legacy;
    for (unsigned i = 0; i < sizeof(legacy); ++i) legacyBytes[i] = SRAM[i];
    if (legacy.magic != SAVE_MAGIC || legacy.checksum != persistentChecksumBytes(&legacy, sizeof(legacy))
            || legacy.valueCount > 32 || legacy.sceneIndex >= game->sceneCount) return 0;
    *sceneIndex = legacy.sceneIndex;
    *heroX = legacy.heroX;
    *heroY = legacy.heroY;
    for (unsigned i = 0; i < legacy.valueCount; ++i) values[i] = legacy.values[i];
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
    if (heroIndex < count && objects[heroIndex].active) {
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

static void playTone(struct RuntimeState* state, unsigned frequencyRegister, unsigned durationFrames) {
    if (frequencyRegister == 0 || frequencyRegister > 2047 || durationFrames == 0) return;
    state->music[0].event = 0;
    state->music[0].framesLeft = 0;
    unsigned lengthUnits = durationFrames * 4u;
    if (lengthUnits > 64) lengthUnits = 64;
    REG_SOUNDCNT_X = 0x0080;
    REG_SOUNDCNT_L = 0x1177;
    REG_SOUNDCNT_H = 0x0002;
    REG_SOUND1CNT_L = 0;
    REG_SOUND1CNT_H = (uint16_t) (0xF080u | (64u - lengthUnits));
    REG_SOUND1CNT_X = (uint16_t) (0xC000u | (frequencyRegister & 0x07FFu));
}

static void muteMusicTrack(const struct MusicPlayer* music) {
    if (music->channel == 2) REG_SOUND2CNT_L = 0x0080u;
    else REG_SOUND1CNT_H = 0x0080u;
}

static void stopMusic(struct RuntimeState* state) {
    for (unsigned i = 0; i < 2; ++i) {
        state->music[i].event = 0;
        state->music[i].noteIndex = 0;
        state->music[i].framesLeft = 0;
        state->music[i].channel = i + 1u;
    }
    REG_SOUND1CNT_H = 0x0080u;
    REG_SOUND2CNT_L = 0x0080u;
}

static const char* eventLabel(const struct SceneEvent* event);

static void startMusic(struct RuntimeState* state, const struct SceneEvent* event) {
    unsigned count = (unsigned) event->valueX;
    unsigned limit = MAX_MUSIC_NOTES - ((event->reserved & 0x00FFu) >= CONDITION_VARIABLE_EQUALS ? 1u : 0u);
    if (count == 0 || count > limit) return;
    REG_SOUNDCNT_X = 0x0080u;
    REG_SOUNDCNT_L = 0x3377u;
    REG_SOUNDCNT_H = 0x0002u;
    unsigned channel = (event->reserved & 0x0200u) != 0 ? 2u : 1u;
    struct MusicPlayer* music = &state->music[channel - 1u];
    music->event = event;
    music->noteIndex = 0;
    music->framesLeft = 0;
    music->channel = channel;
    music->loop = (event->reserved & 0x0100u) != 0;
}

static void updateMusic(struct RuntimeState* state) {
    for (unsigned track = 0; track < 2; ++track) {
        struct MusicPlayer* music = &state->music[track];
        if (music->event == 0) continue;
        if (music->framesLeft > 0) {
            --music->framesLeft;
            if (music->framesLeft > 0) continue;
        }
        unsigned count = (unsigned) music->event->valueX;
        if (music->noteIndex >= count || music->noteIndex >= MAX_MUSIC_NOTES) {
            if (music->loop) music->noteIndex = 0;
            else {
                music->event = 0;
                muteMusicTrack(music);
                continue;
            }
        }
        unsigned dataOffset = music->noteIndex * 3u;
        const uint8_t* data = (const uint8_t*) eventLabel(music->event);
        unsigned frequencyRegister = (unsigned) data[dataOffset]
                | ((unsigned) data[dataOffset + 1u] << 8);
        unsigned frames = data[dataOffset + 2u];
        if (frames == 0) frames = 1;
        music->framesLeft = frames;
        ++music->noteIndex;
        if (frequencyRegister == 0) {
            muteMusicTrack(music);
            continue;
        }
        REG_SOUNDCNT_X = 0x0080u;
        REG_SOUNDCNT_L = 0x3377u;
        REG_SOUNDCNT_H = 0x0002u;
        if (music->channel == 2) {
            REG_SOUND2CNT_L = 0xF080u;
            REG_SOUND2CNT_H = (uint16_t) (0x8000u | (frequencyRegister & 0x07FFu));
        } else {
            REG_SOUND1CNT_L = 0;
            REG_SOUND1CNT_H = 0xF080u;
            REG_SOUND1CNT_X = (uint16_t) (0x8000u | (frequencyRegister & 0x07FFu));
        }
    }
}

static void playSample(struct RuntimeState* state, unsigned frequencyRegister, unsigned durationFrames,
                       const char* packedSamples) {
    if (frequencyRegister == 0 || frequencyRegister > 2047 || durationFrames == 0) return;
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
    // CPU writes the bank not selected for playback. The upload above
    // selected bank 0, so start the 32-sample wave from the filled bank 1.
    REG_SOUND3CNT_L = 0x00C0u;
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

static uint32_t hashText(const char* text) {
    uint32_t hash = 2166136261u;
    for (unsigned i = 0; text[i] != '\0'; ++i) hash = (hash ^ (uint8_t) text[i]) * 16777619u;
    return hash == 0 ? 1 : hash;
}

static uint32_t actionKeyHash(const struct SceneEvent* event) {
    if ((event->reserved & 0x00FFu) == CONDITION_NONE) return event->keyHash;
    const uint8_t* bytes = (const uint8_t*) event->text;
    if ((event->reserved & 0x00FFu) >= CONDITION_VARIABLE_EQUALS) bytes += 2;
    return (uint32_t) bytes[0] | ((uint32_t) bytes[1] << 8)
            | ((uint32_t) bytes[2] << 16) | ((uint32_t) bytes[3] << 24);
}

static int conditionMatches(const struct SceneEvent* event, const struct RuntimeValue* values) {
    unsigned condition = event->reserved & 0x00FFu;
    if (condition == CONDITION_NONE) return 1;
    const struct RuntimeValue* match = 0;
    for (unsigned i = 0; i < MAX_RUNTIME_VALUES; ++i) {
        if (values[i].keyHash == event->keyHash) { match = &values[i]; break; }
    }
    int32_t value = match == 0 ? 0 : match->value;
    if (condition == CONDITION_FLAG_TRUE || condition == CONDITION_VARIABLE_NONZERO) return value != 0;
    if (condition == CONDITION_FLAG_FALSE || condition == CONDITION_VARIABLE_ZERO) return value == 0;
    if (condition == CONDITION_ITEM_AVAILABLE) return value > 0;
    if (condition >= CONDITION_VARIABLE_EQUALS && condition <= CONDITION_VARIABLE_AT_MOST) {
        const uint8_t* bytes = (const uint8_t*) event->text;
        int16_t expected = (int16_t) ((uint16_t) bytes[0] | ((uint16_t) bytes[1] << 8));
        if (condition == CONDITION_VARIABLE_EQUALS) return value == expected;
        if (condition == CONDITION_VARIABLE_NOT_EQUALS) return value != expected;
        if (condition == CONDITION_VARIABLE_GREATER) return value > expected;
        if (condition == CONDITION_VARIABLE_LESS) return value < expected;
        if (condition == CONDITION_VARIABLE_AT_LEAST) return value >= expected;
        if (condition == CONDITION_VARIABLE_AT_MOST) return value <= expected;
    }
    return 0;
}

static int eventHasActionKeyPrefix(const struct SceneEvent* event) {
    if ((event->reserved & 0x00FFu) == CONDITION_NONE) return 0;
    return event->action == ACTION_SET_FLAG || event->action == ACTION_TOGGLE_FLAG
            || event->action == ACTION_SET_VARIABLE || event->action == ACTION_ADD_VARIABLE
            || event->action == ACTION_GIVE_ITEM || event->action == ACTION_ADD_CREATURE
            || event->action == ACTION_START_BATTLE || event->action == ACTION_PLAY_SAMPLE
            || event->action == ACTION_USE_ITEM || event->action == ACTION_EQUIP_ITEM
            || event->action == ACTION_SHOW_CHOICES;
}

enum { SCRIPT_SET = 1, SCRIPT_ADD = 2, SCRIPT_SUB = 3, SCRIPT_MUL = 4, SCRIPT_DIV = 5,
       SCRIPT_FLAG = 6, SCRIPT_TOGGLE = 7, SCRIPT_GIVE = 8, SCRIPT_SCENE = 9,
       SCRIPT_JUMP = 10, SCRIPT_JUMP_IF = 11, SCRIPT_MOVE = 12, SCRIPT_SETPOS = 13,
       SCRIPT_SPAWN = 14, SCRIPT_REMOVE = 15, SCRIPT_JUMP_IF_EQ = 16,
       SCRIPT_JUMP_IF_NE = 17, SCRIPT_JUMP_IF_GT = 18, SCRIPT_JUMP_IF_LT = 19,
       SCRIPT_JUMP_IF_GE = 20, SCRIPT_JUMP_IF_LE = 21 };
enum { SCRIPT_EQ = 0, SCRIPT_NE = 1, SCRIPT_GT = 2, SCRIPT_LT = 3, SCRIPT_GE = 4, SCRIPT_LE = 5 };

static unsigned scriptObjectIndex(const struct SceneObject* objects, unsigned count, unsigned templateIndex) {
    for (unsigned i = count; i > 0; --i) {
        unsigned index = i - 1u;
        if (objects[index].active && objects[index].templateIndex == templateIndex) return index;
    }
    return MAX_OBJECTS;
}

static void copySceneObject(struct SceneObject* target, const struct SceneObject* source) {
    target->x = source->x;
    target->y = source->y;
    target->width = source->width;
    target->height = source->height;
    target->color = source->color;
    target->kind = source->kind;
    target->speed = source->speed;
    target->walkFrameCount = source->walkFrameCount;
    target->gravity = source->gravity;
    target->jumpStrength = source->jumpStrength;
    target->acceleration = source->acceleration;
    target->platformPhysics = source->platformPhysics;
    for (unsigned i = 0; i < sizeof(target->sprite); ++i) target->sprite[i] = source->sprite[i];
    for (unsigned frame = 0; frame < MAX_WALK_FRAMES; ++frame) {
        for (unsigned i = 0; i < 32; ++i) target->walkFrames[frame][i] = source->walkFrames[frame][i];
    }
    for (unsigned direction = 0; direction < 3; ++direction) {
        for (unsigned i = 0; i < 32; ++i) target->directionSprites[direction][i] = source->directionSprites[direction][i];
    }
    target->directionFlags = source->directionFlags;
    target->directionWalkFrameMask = source->directionWalkFrameMask;
    target->directionAnimationIndex = source->directionAnimationIndex;
    target->velocityX = source->velocityX;
    target->velocityY = source->velocityY;
    target->animationFrame = source->animationFrame;
    target->animationTicks = source->animationTicks;
    target->facing = source->facing;
    target->active = source->active;
    target->templateIndex = source->templateIndex;
}

static void spawnScriptObject(const struct GameData* game, unsigned sceneIndex,
                              struct SceneObject* objects, unsigned* count, unsigned templateIndex,
                              int x, int y) {
    const struct SceneData* scene = &game->scenes[sceneIndex];
    if (templateIndex >= scene->objectCount || templateIndex >= *count
            || scene->objects[templateIndex].kind == OBJECT_HERO) return;
    unsigned slot = MAX_OBJECTS;
    for (unsigned i = scene->objectCount; i < *count; ++i) {
        if (!objects[i].active) { slot = i; break; }
    }
    if (slot == MAX_OBJECTS) {
        if (*count >= MAX_OBJECTS) return;
        slot = *count;
        ++*count;
    }
    copySceneObject(&objects[slot], &objects[templateIndex]);
    objects[slot].active = 1;
    objects[slot].templateIndex = (uint8_t) templateIndex;
    objects[slot].x = (int16_t) x;
    objects[slot].y = (int16_t) y;
    objects[slot].velocityX = 0;
    objects[slot].velocityY = 0;
    objects[slot].animationFrame = 0;
    objects[slot].animationTicks = 0;
    objects[slot].facing = 0;
}

static void removeScriptObject(struct SceneObject* objects, unsigned count, unsigned templateIndex) {
    unsigned index = scriptObjectIndex(objects, count, templateIndex);
    if (index >= count) return;
    objects[index].active = 0;
}

static int16_t clampScriptValue(int32_t value) {
    if (value < -32768) return -32768;
    if (value > 32767) return 32767;
    return (int16_t) value;
}

static int32_t divideScriptValue(int32_t dividend, int32_t divisor) {
    if (divisor == 0) return dividend;
    uint32_t numerator = dividend < 0 ? (uint32_t) -dividend : (uint32_t) dividend;
    uint32_t denominator = divisor < 0 ? (uint32_t) -divisor : (uint32_t) divisor;
    uint32_t quotient = 0;
    uint32_t remainder = 0;
    for (int bit = 15; bit >= 0; --bit) {
        remainder = (remainder << 1) | ((numerator >> bit) & 1u);
        if (remainder >= denominator) {
            remainder -= denominator;
            quotient |= 1u << bit;
        }
    }
    return (dividend < 0) != (divisor < 0) ? -(int32_t) quotient : (int32_t) quotient;
}

static int scriptComparison(int32_t actual, int32_t expected, unsigned comparison) {
    if (comparison == SCRIPT_EQ) return actual == expected;
    if (comparison == SCRIPT_NE) return actual != expected;
    if (comparison == SCRIPT_GT) return actual > expected;
    if (comparison == SCRIPT_LT) return actual < expected;
    if (comparison == SCRIPT_GE) return actual >= expected;
    if (comparison == SCRIPT_LE) return actual <= expected;
    return 0;
}

static int runScript(const struct GameData* game, unsigned* sceneIndex,
                     struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                     struct RuntimeValue* values, int* messageOpen,
                     const struct SceneEvent* event) {
    unsigned instructionCount = event->valueX > 0 ? (unsigned) event->valueX : 0;
    if (instructionCount > 128) instructionCount = 128;
    const uint8_t* code = (const uint8_t*) event->text;
    if ((event->reserved & 0x00FFu) >= CONDITION_VARIABLE_EQUALS) code += 2;
    unsigned pc = 0;
    int redraw = 0;
    for (unsigned steps = 0; pc < instructionCount && steps < 4096; ++steps) {
        const uint8_t* instruction = code + pc * 8u;
        unsigned opcode = instruction[0];
        unsigned aux = instruction[1];
        uint32_t keyHash = (uint32_t) instruction[2] | ((uint32_t) instruction[3] << 8)
                | ((uint32_t) instruction[4] << 16) | ((uint32_t) instruction[5] << 24);
        int16_t operand = (int16_t) ((uint16_t) instruction[6] | ((uint16_t) instruction[7] << 8));
        if (opcode == SCRIPT_JUMP) { pc = aux; continue; }
        if (opcode == SCRIPT_JUMP_IF || (opcode >= SCRIPT_JUMP_IF_EQ && opcode <= SCRIPT_JUMP_IF_LE)) {
            struct RuntimeValue* value = runtimeValue(values, keyHash, 0);
            int32_t actual = value == 0 ? 0 : clampScriptValue(value->value);
            unsigned comparison = opcode == SCRIPT_JUMP_IF ? aux & 7u : opcode - SCRIPT_JUMP_IF_EQ;
            unsigned target = opcode == SCRIPT_JUMP_IF ? aux >> 3 : aux;
            pc = scriptComparison(actual, operand, comparison) ? target : pc + 1u;
            continue;
        }
        if (opcode == SCRIPT_SCENE) {
            if (aux >= game->sceneCount || aux >= MAX_SCENES) return 0;
            if (aux == *sceneIndex) return 0;
            *sceneIndex = aux;
            loadScene(game, *sceneIndex, objects, count, heroIndex);
            drawScene(game, *sceneIndex, objects, *count);
            *messageOpen = 0;
            return 1;
        }
        if (opcode == SCRIPT_SPAWN) {
            int x = keyHash != 0 ? (int) (keyHash >> 16) : (uint16_t) operand >> 8;
            int y = keyHash != 0 ? (int) (keyHash & 0xFFFFu) : (uint16_t) operand & 0xFFu;
            const struct SceneData* scene = &game->scenes[*sceneIndex];
            if (aux < scene->objectCount && aux < *count) {
                int maxX = sceneObjectMaxX(scene, objects[aux].width);
                int maxY = sceneObjectMaxY(scene, objects[aux].height);
                if (x > maxX) x = maxX;
                if (y > maxY) y = maxY;
                spawnScriptObject(game, *sceneIndex, objects, count, aux, x, y);
                redraw = 1;
            }
            ++pc;
            continue;
        }
        if (opcode == SCRIPT_REMOVE) {
            removeScriptObject(objects, *count, aux);
            redraw = 1;
            ++pc;
            continue;
        }
        if (opcode == SCRIPT_MOVE || opcode == SCRIPT_SETPOS) {
            unsigned objectIndex = scriptObjectIndex(objects, *count, aux);
            if (objectIndex >= *count) { ++pc; continue; }
            struct SceneObject* object = &objects[objectIndex];
            int oldX = object->x;
            int oldY = object->y;
            int x = opcode == SCRIPT_MOVE ? oldX + (int8_t) operand
                    : keyHash != 0 ? (int) (keyHash >> 16) : ((uint16_t) operand >> 8);
            int y = opcode == SCRIPT_MOVE ? oldY + (int8_t) ((uint16_t) operand >> 8)
                    : keyHash != 0 ? (int) (keyHash & 0xFFFFu) : ((uint16_t) operand & 0xFFu);
            if (x < 0) x = 0;
            if (y < 0) y = 0;
            const struct SceneData* scene = &game->scenes[*sceneIndex];
            int maxX = sceneObjectMaxX(scene, object->width);
            int maxY = sceneObjectMaxY(scene, object->height);
            if (x > maxX) x = maxX;
            if (y > maxY) y = maxY;
            if (object->kind == OBJECT_HERO && collidesWithWorld(game, scene, objects, *count,
                    objectIndex, x, y, object->width, object->height, object->platformPhysics, y - oldY, oldY)) {
                ++pc;
                continue;
            }
            object->x = (int16_t) x;
            object->y = (int16_t) y;
            redraw = 1;
            ++pc;
            continue;
        }
        struct RuntimeValue* value = runtimeValue(values, keyHash, 1);
        if (value == 0) { ++pc; continue; }
        int32_t current = clampScriptValue(value->value);
        if (opcode == SCRIPT_SET) value->value = operand;
        else if (opcode == SCRIPT_ADD) value->value = clampScriptValue(current + operand);
        else if (opcode == SCRIPT_SUB) value->value = clampScriptValue(current - operand);
        else if (opcode == SCRIPT_MUL) value->value = clampScriptValue(current * operand);
        else if (opcode == SCRIPT_DIV) { if (operand != 0) value->value = clampScriptValue(divideScriptValue(current, operand)); }
        else if (opcode == SCRIPT_FLAG) value->value = operand != 0;
        else if (opcode == SCRIPT_TOGGLE) value->value = value->value == 0;
        else if (opcode == SCRIPT_GIVE) value->value = clampScriptValue(current + operand);
        ++pc;
    }
    if (redraw) drawScene(game, *sceneIndex, objects, *count);
    return 0;
}

static const char* eventLabel(const struct SceneEvent* event) {
    unsigned condition = event->reserved & 0x00FFu;
    unsigned offset = condition >= CONDITION_VARIABLE_EQUALS ? 2u : 0u;
    if (eventHasActionKeyPrefix(event)) offset += 4u;
    if (event->action == ACTION_USE_ITEM || event->action == ACTION_EQUIP_ITEM) offset += 4u;
    const char* label = event->text + offset;
    if (event->action == ACTION_EQUIP_ITEM) {
        while (*label != '\0') ++label;
        ++label;
    }
    return label;
}

static uint32_t itemEffectVariableHash(const struct SceneEvent* event) {
    const uint8_t* bytes = (const uint8_t*) event->text;
    unsigned condition = event->reserved & 0x00FFu;
    if (condition >= CONDITION_VARIABLE_EQUALS) bytes += 2;
    if (eventHasActionKeyPrefix(event)) bytes += 4;
    return (uint32_t) bytes[0] | ((uint32_t) bytes[1] << 8)
            | ((uint32_t) bytes[2] << 16) | ((uint32_t) bytes[3] << 24);
}

static const char* equipmentSlotLabel(const struct SceneEvent* event) {
    unsigned condition = event->reserved & 0x00FFu;
    unsigned offset = condition >= CONDITION_VARIABLE_EQUALS ? 2u : 0u;
    if (eventHasActionKeyPrefix(event)) offset += 4u;
    return event->text + offset + 4u;
}

static void drawTextAt(const char* text, int x, int y, unsigned maxCharacters) {
    for (unsigned i = 0; i < maxCharacters && text[i] != '\0'; ++i) {
        if (text[i] == ' ') continue;
        for (unsigned row = 0; row < 5; ++row) {
            uint8_t bits = glyphRow(text[i], row);
            for (unsigned pixel = 0; pixel < 3; ++pixel) {
                if (bits & (1u << (2u - pixel))) {
                    drawColorRectangle(x + (int) (i * 4u + pixel), y + (int) row, 1, 1, 0x7FFF);
                }
            }
        }
    }
}

static void drawChoiceMenu(const struct SceneEvent* event, unsigned selected) {
    const char* prompt = eventLabel(event);
    drawColorRectangle(6, 108, 228, 46, 0x1C64);
    drawColorRectangle(8, 110, 224, 42, 0x0000);
    drawColorRectangle(6, 108, 228, 1, 0x26FF);
    drawColorRectangle(6, 153, 228, 1, 0x26FF);
    drawColorRectangle(6, 108, 1, 46, 0x26FF);
    drawColorRectangle(233, 108, 1, 46, 0x26FF);
    drawTextAt(prompt, 14, 114, 52);
    const char* option = prompt;
    while (*option != '\0') ++option;
    ++option;
    unsigned count = event->valueX > 0 ? (unsigned) event->valueX : 0;
    if (count == 0) count = 1;
    if (count > 3) count = 3;
    for (unsigned i = 0; i < count; ++i) {
        int y = 125 + (int) i * 9;
        drawColorRectangle(10, y + 1, 3, 3, i == selected ? 0x7FFF : 0x0000);
        drawTextAt(option, 17, y, 51);
        while (*option != '\0') ++option;
        ++option;
    }
}

static unsigned appendCollectionItem(char* summary, unsigned length, uint32_t* seen,
                                     unsigned* seenCount, struct RuntimeValue* values,
                                     uint32_t key, const char* label) {
    for (unsigned i = 0; i < *seenCount; ++i) if (seen[i] == key) return length;
    if (*seenCount < MAX_RUNTIME_VALUES) seen[(*seenCount)++] = key;
    struct RuntimeValue* value = runtimeValue(values, key, 0);
    if (value == 0 || value->value <= 0) return length;
    if (length > 9u) length = appendText(summary, length, 64, ", ");
    length = appendText(summary, length, 64, label);
    length = appendText(summary, length, 64, " X");
    return appendNumber(summary, length, 64, (unsigned) value->value);
}

static unsigned appendEquippedItem(char* summary, unsigned length, uint32_t* seen,
                                   unsigned* seenCount, struct RuntimeValue* values,
                                   const struct SceneEvent* event) {
    uint32_t slotHash = itemEffectVariableHash(event);
    struct RuntimeValue* equipped = runtimeValue(values, slotHash, 0);
    if (equipped == 0 || equipped->value == 0
            || (uint32_t) equipped->value != actionKeyHash(event)) return length;
    for (unsigned i = 0; i < *seenCount; ++i) if (seen[i] == slotHash) return length;
    if (*seenCount < MAX_RUNTIME_VALUES) seen[(*seenCount)++] = slotHash;
    if (length > 10u) length = appendText(summary, length, 64, ", ");
    length = appendText(summary, length, 64, equipmentSlotLabel(event));
    length = appendText(summary, length, 64, ": ");
    return appendText(summary, length, 64, eventLabel(event));
}

static void drawCollection(const struct GameData* game, struct RuntimeValue* values,
                           uint8_t itemAction, int* messageOpen) {
    char summary[64];
    uint32_t seen[MAX_RUNTIME_VALUES];
    unsigned seenCount = 0;
    unsigned length = 0;
    summary[0] = '\0';
    const char* heading = itemAction == ACTION_GIVE_ITEM ? "OBJETOS: "
            : itemAction == ACTION_ADD_CREATURE ? "EQUIPO: " : "EQUIPADO: ";
    length = appendText(summary, length, sizeof(summary), heading);
    unsigned emptyLength = length;
    for (unsigned sceneIndex = 0; sceneIndex < game->sceneCount && sceneIndex < MAX_SCENES; ++sceneIndex) {
        const struct SceneData* scene = &game->scenes[sceneIndex];
        unsigned eventCount = scene->eventCount > MAX_EVENTS ? MAX_EVENTS : scene->eventCount;
        for (unsigned eventIndex = 0; eventIndex < eventCount; ++eventIndex) {
            const struct SceneEvent* event = &scene->events[eventIndex];
            if (event->action == itemAction) {
                if (itemAction == ACTION_EQUIP_ITEM) {
                    length = appendEquippedItem(summary, length, seen, &seenCount, values, event);
                } else {
                    length = appendCollectionItem(summary, length, seen, &seenCount, values,
                            actionKeyHash(event), eventLabel(event));
                }
            } else if (itemAction == ACTION_GIVE_ITEM && event->action == ACTION_RUN_SCRIPT) {
                const uint8_t* code = (const uint8_t*) event->text;
                if ((event->reserved & 0x00FFu) >= CONDITION_VARIABLE_EQUALS) code += 2;
                unsigned instructions = event->valueX > 0 ? (unsigned) event->valueX : 0;
                if (instructions > 128) instructions = 128;
                const uint8_t* names = code + instructions * 8u;
                for (unsigned i = 0; i < instructions; ++i) {
                    const uint8_t* instruction = code + i * 8u;
                    if (instruction[0] == SCRIPT_GIVE) {
                        uint32_t key = (uint32_t) instruction[2] | ((uint32_t) instruction[3] << 8)
                                | ((uint32_t) instruction[4] << 16) | ((uint32_t) instruction[5] << 24);
                        length = appendCollectionItem(summary, length, seen, &seenCount, values,
                                key, (const char*) names);
                        while (*names != 0) ++names;
                        ++names;
                    }
                }
            }
            if (length >= 58u) break;
        }
        if (length >= 58u) break;
    }
    if (length == emptyLength) appendText(summary, length, sizeof(summary), "VACIO");
    drawMessage(summary);
    *messageOpen = 1;
}

static void saveIfAutosave(const struct GameData* game, unsigned sceneIndex,
                           const struct SceneObject* objects, unsigned count, unsigned heroIndex,
                           struct RuntimeValue* values) {
    struct RuntimeValue* enabled = runtimeValue(values, hashText("AUTOSAVE"), 0);
    if (enabled != 0 && enabled->value != 0) {
        savePersistentGame(sceneIndex, objects, count, heroIndex, values);
    }
}

static uint32_t read32Bytes(const uint8_t* bytes) {
    return (uint32_t) bytes[0] | ((uint32_t) bytes[1] << 8)
            | ((uint32_t) bytes[2] << 16) | ((uint32_t) bytes[3] << 24);
}

static unsigned divideUnsigned(unsigned numerator, unsigned denominator) {
    if (denominator == 0) return 0;
    unsigned quotient = 0;
    unsigned remainder = 0;
    for (unsigned bit = 32; bit > 0; --bit) {
        remainder = (remainder << 1) | ((numerator >> (bit - 1u)) & 1u);
        if (remainder >= denominator) {
            remainder -= denominator;
            quotient |= 1u << (bit - 1u);
        }
    }
    return quotient;
}

static void storeBattleUnits(struct BattleState* battle, struct RuntimeValue* values) {
    struct RuntimeValue* playerHp = 0;
    for (unsigned index = 0; index < battle->actorCount; ++index) {
        struct BattleActor* actor = &battle->actors[index];
        struct RuntimeValue* savedHp = runtimeValue(values, actor->hpVariableHash, 1);
        if (savedHp != 0) savedHp->value = (int32_t) actor->hp;
        if (actor->team == battle->playerTeam && playerHp == 0) playerHp = runtimeValue(values, hashText("PLAYERHP"), 1);
    }
    if (playerHp != 0) {
        for (unsigned index = 0; index < battle->actorCount; ++index) {
            if (battle->actors[index].team == battle->playerTeam) {
                playerHp->value = (int32_t) battle->actors[index].hp;
                break;
            }
        }
    }
}

static int startTableBattle(struct BattleState* battle, struct RuntimeValue* values,
                            const struct SceneEvent* event, int* messageOpen) {
    battle->active = 0;
    const uint8_t* payload = (const uint8_t*) eventLabel(event);
    unsigned actorCount = payload[2];
    unsigned teamCount = payload[3];
    unsigned playerTeam = payload[4];
    if (payload[0] != BATTLE_PROFILE_MAGIC || payload[1] != 1u
            || actorCount < 2u || actorCount > MAX_BATTLE_ACTORS
            || actorCount != (unsigned) event->valueY || teamCount != 2u || playerTeam >= teamCount) {
        drawMessage("PERFIL DE COMBATE INVALIDO");
        *messageOpen = 1;
        return 0;
    }
    battle->generic = 1;
    battle->actorCount = actorCount;
    battle->teamCount = teamCount;
    battle->playerTeam = playerTeam;
    battle->selectedAction = BATTLE_ATTACK;
    battle->selectedActor = MAX_BATTLE_ACTORS;
    unsigned teamSeen[2] = {0, 0};
    const uint8_t* cursor = payload + 5;
    for (unsigned index = 0; index < actorCount; ++index) {
        struct BattleActor* actor = &battle->actors[index];
        actor->team = cursor[0];
        actor->maxHp = cursor[1];
        actor->hp = actor->maxHp;
        actor->attack = cursor[2];
        actor->defense = cursor[3];
        actor->speed = cursor[4];
        actor->defaultAction = cursor[5] <= BATTLE_WAIT ? cursor[5] : BATTLE_ATTACK;
        actor->hpVariableHash = read32Bytes(cursor + 6);
        for (unsigned nameIndex = 0; nameIndex < sizeof(actor->name); ++nameIndex) actor->name[nameIndex] = (char) cursor[10 + nameIndex];
        actor->name[sizeof(actor->name) - 1u] = '\0';
        actor->guarding = 0;
        actor->acted = 0;
        if (actor->team >= teamCount || actor->maxHp == 0 || actor->attack == 0 || actor->defense == 0
                || actor->speed > 99u || actor->name[0] == '\0' || actor->hpVariableHash == 0) {
            battle->generic = 0;
            drawMessage("DATOS DE COMBATE INVALIDOS");
            *messageOpen = 1;
            return 0;
        }
        teamSeen[actor->team] = 1;
        if (actor->team == playerTeam && battle->selectedActor == MAX_BATTLE_ACTORS) battle->selectedActor = index;
        struct RuntimeValue* savedHp = runtimeValue(values, actor->hpVariableHash, 0);
        if (savedHp != 0 && savedHp->value > 0 && savedHp->value <= (int32_t) actor->maxHp) actor->hp = (unsigned) savedHp->value;
        cursor += 30;
    }
    if (!teamSeen[0] || !teamSeen[1] || battle->selectedActor >= actorCount) {
        battle->generic = 0;
        drawMessage("FALTAN EQUIPOS DE COMBATE");
        *messageOpen = 1;
        return 0;
    }
    battle->active = 1;
    storeBattleUnits(battle, values);
    drawBattle(battle);
    return 1;
}

static void startBattle(struct RuntimeState* state, struct RuntimeValue* values,
                        const struct SceneEvent* event, int* messageOpen) {
    struct BattleState* battle = &state->battle;
    battle->generic = 0;
    battle->actorCount = 0;
    if ((uint16_t) event->valueX == BATTLE_PROFILE_MARKER) {
        startTableBattle(battle, values, event, messageOpen);
        return;
    }
    battle->active = 1;
    battle->enemyMaxHp = (unsigned) event->valueX;
    if (battle->enemyMaxHp == 0 || battle->enemyMaxHp > 99) battle->enemyMaxHp = 12;
    battle->enemyHp = battle->enemyMaxHp;
    battle->playerMaxHp = 20;
    struct RuntimeValue* playerHp = runtimeValue(values, hashText("PLAYERHP"), 1);
    if (playerHp == 0 || playerHp->value <= 0 || playerHp->value > 99) {
        if (playerHp != 0) playerHp->value = (int32_t) battle->playerMaxHp;
        battle->playerHp = battle->playerMaxHp;
    } else {
        battle->playerHp = (unsigned) playerHp->value;
        battle->playerMaxHp = playerHp->value > 20 ? (unsigned) playerHp->value : 20u;
    }
    battle->playerAttack = event->valueY > 0 ? (unsigned) event->valueY : 4u;
    if (battle->playerAttack > 30u) battle->playerAttack = 30u;
    battle->enemyAttack = event->objectIndex > 0 && event->objectIndex < 100 ? event->objectIndex : 2u;
    const char* label = eventLabel(event);
    unsigned i = 0;
    for (; i + 1u < sizeof(battle->enemyName) && label[i] != '\0'; ++i) battle->enemyName[i] = label[i];
    battle->enemyName[i] = '\0';
    drawBattle(battle);
}

static unsigned battleTarget(const struct BattleState* battle, unsigned team, int injuredAlly) {
    int target = -1;
    unsigned best = 0;
    for (unsigned index = 0; index < battle->actorCount; ++index) {
        const struct BattleActor* candidate = &battle->actors[index];
        if (candidate->hp == 0 || ((candidate->team == team) != injuredAlly)) continue;
        unsigned score = injuredAlly ? candidate->maxHp - candidate->hp : candidate->hp;
        if ((injuredAlly && score > best) || (!injuredAlly && (target < 0 || score < best))) {
            target = (int) index;
            best = score;
        }
    }
    return target < 0 ? MAX_BATTLE_ACTORS : (unsigned) target;
}

static void runBattleActorAction(struct BattleState* battle, unsigned actorIndex, unsigned action) {
    struct BattleActor* actor = &battle->actors[actorIndex];
    if (actor->hp == 0) return;
    if (action == BATTLE_ATTACK) {
        unsigned targetIndex = battleTarget(battle, actor->team, 0);
        if (targetIndex >= battle->actorCount) return;
        struct BattleActor* target = &battle->actors[targetIndex];
        unsigned damage = divideUnsigned(actor->attack * actor->attack, 2u * target->defense);
        if (damage == 0) damage = 1;
        if (target->guarding) { damage = (damage + 1u) / 2u; if (damage == 0) damage = 1; target->guarding = 0; }
        target->hp = target->hp > damage ? target->hp - damage : 0;
    } else if (action == BATTLE_HEAL) {
        unsigned targetIndex = battleTarget(battle, actor->team, 1);
        if (targetIndex >= battle->actorCount) return;
        struct BattleActor* target = &battle->actors[targetIndex];
        unsigned missing = target->maxHp - target->hp;
        unsigned recovered = actor->attack < missing ? actor->attack : missing;
        target->hp += recovered;
    } else if (action == BATTLE_DEFEND) {
        actor->guarding = 1;
    }
}

static int battleTeamAlive(const struct BattleState* battle, unsigned team) {
    for (unsigned index = 0; index < battle->actorCount; ++index) {
        if (battle->actors[index].team == team && battle->actors[index].hp > 0) return 1;
    }
    return 0;
}

static void finishTableBattle(struct BattleState* battle, struct RuntimeValue* values, int* messageOpen) {
    storeBattleUnits(battle, values);
    int playerAlive = battleTeamAlive(battle, battle->playerTeam);
    int enemyAlive = battleTeamAlive(battle, battle->playerTeam == 0 ? 1u : 0u);
    if (!enemyAlive) {
        struct RuntimeValue* wins = runtimeValue(values, hashText("VICTORIAS"), 1);
        if (wins != 0) ++wins->value;
        battle->active = 0;
        drawMessage("VICTORIA");
        *messageOpen = 1;
    } else if (!playerAlive) {
        battle->active = 0;
        drawMessage("DERROTA");
        *messageOpen = 1;
    }
}

static unsigned nextPlayerActor(const struct BattleState* battle, unsigned current, int direction) {
    if (battle->actorCount == 0) return MAX_BATTLE_ACTORS;
    for (unsigned step = 0; step < battle->actorCount; ++step) {
        unsigned index = direction > 0
                ? current + step + 1u
                : current + battle->actorCount - (step + 1u);
        if (index >= battle->actorCount) index -= battle->actorCount;
        const struct BattleActor* actor = &battle->actors[index];
        if (actor->team == battle->playerTeam && actor->hp > 0 && !actor->acted) return index;
    }
    return MAX_BATTLE_ACTORS;
}

static int playerActionsRemain(const struct BattleState* battle) {
    for (unsigned index = 0; index < battle->actorCount; ++index) {
        const struct BattleActor* actor = &battle->actors[index];
        if (actor->team == battle->playerTeam && actor->hp > 0 && !actor->acted) return 1;
    }
    return 0;
}

static int enemyActionOrder(const struct BattleState* battle, uint8_t* acted) {
    int fastest = -1;
    for (unsigned index = 0; index < battle->actorCount; ++index) {
        const struct BattleActor* actor = &battle->actors[index];
        if (acted[index] || actor->team == battle->playerTeam || actor->hp == 0) continue;
        if (fastest < 0 || actor->speed > battle->actors[fastest].speed) fastest = (int) index;
    }
    return fastest;
}

static void battleAction(struct RuntimeState* state, struct RuntimeValue* values,
                         const struct GameData* game, unsigned sceneIndex,
                         struct SceneObject* objects, unsigned count, unsigned heroIndex,
                         uint16_t key, int* messageOpen) {
    struct BattleState* battle = &state->battle;
    if (!battle->active) return;
    if (battle->generic) {
        if (key == KEY_B) {
            battle->active = 0;
            drawScene(game, sceneIndex, objects, count);
            return;
        }
        if (key == KEY_UP || key == KEY_DOWN) {
            battle->selectedAction = key == KEY_UP
                    ? (battle->selectedAction == 0 ? 3u : battle->selectedAction - 1u)
                    : (battle->selectedAction + 1u) & 3u;
            drawBattle(battle);
            return;
        }
        if (key == KEY_LEFT || key == KEY_RIGHT) {
            unsigned next = nextPlayerActor(battle, battle->selectedActor, key == KEY_RIGHT ? 1 : -1);
            if (next < battle->actorCount) battle->selectedActor = next;
            drawBattle(battle);
            return;
        }
        if (key != KEY_A) return;
        if (battle->selectedActor >= battle->actorCount
                || battle->actors[battle->selectedActor].team != battle->playerTeam
                || battle->actors[battle->selectedActor].hp == 0
                || battle->actors[battle->selectedActor].acted) {
            battle->selectedActor = nextPlayerActor(battle, battle->actorCount - 1u, 1);
        }
        if (battle->selectedActor < battle->actorCount) {
            runBattleActorAction(battle, battle->selectedActor, battle->selectedAction);
            battle->actors[battle->selectedActor].acted = 1;
        }
        finishTableBattle(battle, values, messageOpen);
        if (battle->active && !playerActionsRemain(battle)) {
            uint8_t enemyActed[MAX_BATTLE_ACTORS] = {0};
            for (unsigned turn = 0; turn < battle->actorCount && battle->active; ++turn) {
                int enemy = enemyActionOrder(battle, enemyActed);
                if (enemy < 0) break;
                enemyActed[enemy] = 1;
                runBattleActorAction(battle, (unsigned) enemy, battle->actors[enemy].defaultAction);
                finishTableBattle(battle, values, messageOpen);
            }
            if (battle->active) {
                for (unsigned index = 0; index < battle->actorCount; ++index) {
                    if (battle->actors[index].team == battle->playerTeam) battle->actors[index].acted = 0;
                }
                battle->selectedActor = nextPlayerActor(battle, battle->actorCount - 1u, 1);
            }
        } else if (battle->active) {
            unsigned next = nextPlayerActor(battle, battle->selectedActor, 1);
            if (next < battle->actorCount) battle->selectedActor = next;
        }
        if (battle->active) drawBattle(battle);
        return;
    }
    if (key == KEY_B) {
        battle->active = 0;
        drawScene(game, sceneIndex, objects, count);
        return;
    }
    if (key != KEY_A) return;
    if (battle->enemyHp > battle->playerAttack) battle->enemyHp -= battle->playerAttack;
    else battle->enemyHp = 0;
    if (battle->enemyHp == 0) {
        struct RuntimeValue* wins = runtimeValue(values, hashText("VICTORIAS"), 1);
        if (wins != 0) ++wins->value;
        battle->active = 0;
        drawMessage("VICTORIA");
        *messageOpen = 1;
        return;
    }
    if (battle->playerHp > battle->enemyAttack) battle->playerHp -= battle->enemyAttack;
    else battle->playerHp = 0;
    struct RuntimeValue* playerHp = runtimeValue(values, hashText("PLAYERHP"), 1);
    if (playerHp != 0) playerHp->value = (int32_t) battle->playerHp;
    if (battle->playerHp == 0) {
        battle->active = 0;
        drawMessage("DERROTA");
        *messageOpen = 1;
        return;
    }
    drawBattle(battle);
}

static int applyEvent(const struct GameData* game, struct RuntimeState* state, unsigned* sceneIndex,
                      struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                      struct RuntimeValue* values, int* messageOpen,
                      const struct SceneEvent* event) {
    if (event->action == ACTION_SHOW_TEXT) {
        drawMessage(eventLabel(event));
        *messageOpen = 1;
    } else if (event->action == ACTION_SHOW_CHOICES) {
        state->choiceEvent = event;
        state->choiceIndex = 0;
        state->choiceCount = event->valueX > 0 ? (unsigned) event->valueX : 1;
        if (state->choiceCount > 3) state->choiceCount = 3;
        drawChoiceMenu(event, state->choiceIndex);
        *messageOpen = 1;
    } else if (event->action == ACTION_RUN_SCRIPT) {
        return runScript(game, sceneIndex, objects, count, heroIndex, values, messageOpen, event);
    } else if (event->action == ACTION_SET_FLAG || event->action == ACTION_TOGGLE_FLAG) {
        struct RuntimeValue* value = runtimeValue(values, actionKeyHash(event), 1);
        if (value != 0) value->value = event->action == ACTION_SET_FLAG ? 1 : !value->value;
    } else if (event->action == ACTION_SET_VARIABLE || event->action == ACTION_ADD_VARIABLE) {
        struct RuntimeValue* value = runtimeValue(values, actionKeyHash(event), 1);
        if (value != 0) value->value = event->action == ACTION_SET_VARIABLE
                ? event->valueX : value->value + event->valueX;
    } else if (event->action == ACTION_SAVE_GAME) {
        savePersistentGame(*sceneIndex, objects, *count, *heroIndex, values);
    } else if (event->action == ACTION_PLAY_TONE) {
        playTone(state, (unsigned) event->valueX, (unsigned) event->valueY);
    } else if (event->action == ACTION_PLAY_MUSIC) {
        startMusic(state, event);
    } else if (event->action == ACTION_PLAY_SAMPLE) {
        playSample(state, (unsigned) event->valueX, (unsigned) event->valueY, eventLabel(event));
    } else if (event->action == ACTION_START_BATTLE) {
        startBattle(state, values, event, messageOpen);
        return 2;
    } else if (event->action == ACTION_GIVE_ITEM || event->action == ACTION_ADD_CREATURE) {
        struct RuntimeValue* count = runtimeValue(values, actionKeyHash(event), 1);
        if (count != 0) count->value += event->valueX > 0 ? event->valueX : 1;
    } else if (event->action == ACTION_USE_ITEM) {
        struct RuntimeValue* item = runtimeValue(values, actionKeyHash(event), 0);
        if (item == 0 || item->value <= 0) {
            drawMessage("OBJETO NO DISPONIBLE");
            *messageOpen = 1;
        } else {
            --item->value;
            uint32_t targetHash = itemEffectVariableHash(event);
            if (targetHash != 0) {
                struct RuntimeValue* target = runtimeValue(values, targetHash, 1);
                if (target != 0) target->value += event->valueX;
            }
            saveIfAutosave(game, *sceneIndex, objects, *count, *heroIndex, values);
        }
    } else if (event->action == ACTION_EQUIP_ITEM) {
        uint32_t itemHash = actionKeyHash(event);
        uint32_t slotHash = itemEffectVariableHash(event);
        struct RuntimeValue* item = runtimeValue(values, itemHash, 0);
        struct RuntimeValue* slot = runtimeValue(values, slotHash, 1);
        if (item != 0 && slot != 0 && item->value > 0
                && (uint32_t) slot->value != itemHash) {
            uint32_t previousItemHash = (uint32_t) slot->value;
            --item->value;
            if (previousItemHash != 0) {
                struct RuntimeValue* previousItem = runtimeValue(values, previousItemHash, 1);
                if (previousItem != 0) ++previousItem->value;
            }
            slot->value = (int32_t) itemHash;
            saveIfAutosave(game, *sceneIndex, objects, *count, *heroIndex, values);
        }
    } else if (event->action == ACTION_ENABLE_AUTOSAVE) {
        struct RuntimeValue* autosave = runtimeValue(values, hashText("AUTOSAVE"), 1);
        if (autosave != 0) autosave->value = 1;
        saveIfAutosave(game, *sceneIndex, objects, *count, *heroIndex, values);
    } else if (event->action == ACTION_OPEN_INVENTORY) {
        drawCollection(game, values, 6, messageOpen);
    } else if (event->action == ACTION_OPEN_PARTY) {
        drawCollection(game, values, 7, messageOpen);
    } else if (event->action == ACTION_OPEN_EQUIPMENT) {
        drawCollection(game, values, ACTION_EQUIP_ITEM, messageOpen);
    } else if (event->action == ACTION_MOVE_OBJECT) {
        if (event->objectIndex >= *count || !objects[event->objectIndex].active) return 0;
        struct SceneObject* object = &objects[event->objectIndex];
        int x = object->x + event->valueX;
        int y = object->y + event->valueY;
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        const struct SceneData* scene = &game->scenes[*sceneIndex];
        if (x > sceneObjectMaxX(scene, object->width)) x = sceneObjectMaxX(scene, object->width);
        if (y > sceneObjectMaxY(scene, object->height)) y = sceneObjectMaxY(scene, object->height);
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

static int runEventsFrom(const struct GameData* game, struct RuntimeState* state, unsigned* sceneIndex,
                         struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                         struct RuntimeValue* values, int* messageOpen,
                         unsigned trigger, uint16_t pressedKeys, int interactObject, unsigned firstEvent) {
    const struct SceneData* scene = &game->scenes[*sceneIndex];
    unsigned eventCount = scene->eventCount;
    if (eventCount > MAX_EVENTS) eventCount = MAX_EVENTS;
    for (unsigned i = firstEvent; i < eventCount; ++i) {
        const struct SceneEvent* event = &scene->events[i];
        if (event->trigger != trigger) continue;
        if (!conditionMatches(event, values)) continue;
        if (trigger == EVENT_BUTTON && (event->buttonMask & pressedKeys) == 0) continue;
        if (trigger == EVENT_INTERACT && event->targetObject != 0xFF
                && event->targetObject != (unsigned) interactObject) continue;
        int result = applyEvent(game, state, sceneIndex, objects, count, heroIndex, values, messageOpen, event);
        if (result != 0) return result;
        if (event->action == ACTION_SHOW_CHOICES && *messageOpen) {
            state->choiceNextEventIndex = i + 1u;
            state->choiceTrigger = trigger;
            state->choicePressedKeys = pressedKeys;
            state->choiceInteractObject = interactObject;
        }
        if (*messageOpen) return 0;
    }
    return 0;
}

static int runEvents(const struct GameData* game, struct RuntimeState* state, unsigned* sceneIndex,
                     struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                     struct RuntimeValue* values, int* messageOpen,
                     unsigned trigger, uint16_t pressedKeys, int interactObject) {
    return runEventsFrom(game, state, sceneIndex, objects, count, heroIndex, values, messageOpen,
            trigger, pressedKeys, interactObject, 0);
}

static void runStartEvents(const struct GameData* game, struct RuntimeState* state, unsigned* sceneIndex,
                           struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                           struct RuntimeValue* values, int* messageOpen) {
    stopMusic(state);
    for (unsigned chained = 0; chained < MAX_SCENES; ++chained) {
        int result = runEvents(game, state, sceneIndex, objects, count, heroIndex, values, messageOpen,
                               EVENT_ON_START, 0, -1);
        if (result == 0 || result == 2) return;
    }
}

static void updateHero(const struct GameData* game, unsigned sceneIndex,
                       struct SceneObject* objects, unsigned count, unsigned heroIndex,
                       uint16_t keys, uint16_t newlyPressed) {
    if (heroIndex == MAX_OBJECTS || heroIndex >= count || !objects[heroIndex].active) return;
    const struct SceneData* scene = &game->scenes[sceneIndex];
    struct SceneObject* hero = &objects[heroIndex];
    int worldWidth = scenePixelWidth(scene);
    int worldHeight = scenePixelHeight(scene);
    int oldX = hero->x;
    int oldY = hero->y;
    uint8_t oldFrame = hero->animationFrame;
    uint8_t oldFacing = hero->facing;
    int dx = ((keys & KEY_RIGHT) != 0) - ((keys & KEY_LEFT) != 0);
    int dy = 0;
    if (!hero->platformPhysics) dy = ((keys & KEY_DOWN) != 0) - ((keys & KEY_UP) != 0);
    if (dx < 0) hero->facing = 1;
    else if (dx > 0) hero->facing = 2;
    else if (dy < 0) hero->facing = 3;
    else if (dy > 0) hero->facing = 0;

    if (hero->platformPhysics) {
        int maximum = hero->speed > 0 ? hero->speed : 1;
        int acceleration = hero->acceleration > 0 ? hero->acceleration : 1;
        if (dx != 0) {
            hero->velocityX += dx * acceleration;
            if (hero->velocityX > maximum) hero->velocityX = (int16_t) maximum;
            if (hero->velocityX < -maximum) hero->velocityX = (int16_t) -maximum;
        } else if (hero->velocityX > 0) {
            unsigned friction = surfaceFriction(game, scene, hero);
            hero->velocityX -= (int16_t) (acceleration * friction);
            if (hero->velocityX < 0) hero->velocityX = 0;
        } else if (hero->velocityX < 0) {
            unsigned friction = surfaceFriction(game, scene, hero);
            hero->velocityX += (int16_t) (acceleration * friction);
            if (hero->velocityX > 0) hero->velocityX = 0;
        }

        int grounded = hero->y + hero->height >= worldHeight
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
            if (nextX < 0 || nextX > sceneObjectMaxX(scene, hero->width)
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
            if (nextY < 0 || nextY > sceneObjectMaxY(scene, hero->height)) {
                hero->velocityY = 0;
                break;
            }
            if (collidesWithWorld(game, scene, objects, count, heroIndex,
                    hero->x, nextY, hero->width, hero->height, 1, yDirection, hero->y)) {
                unsigned bounce = yDirection > 0 ? surfaceBounce(game, scene, hero) : 0;
                if (bounce > 0) {
                    int strength = hero->jumpStrength > 0 ? hero->jumpStrength : 6;
                    int impulse = (strength * (int) bounce + 3) / 4;
                    if (impulse < 1) impulse = 1;
                    hero->velocityY = (int16_t) -impulse;
                } else {
                    hero->velocityY = 0;
                }
                break;
            }
            hero->y = (int16_t) nextY;
        }
        if (hero->y > sceneObjectMaxY(scene, hero->height)) {
            hero->y = (int16_t) sceneObjectMaxY(scene, hero->height);
            hero->velocityY = 0;
        }
    } else {
        int speed = hero->speed > 0 ? hero->speed : 1;
        int x = hero->x + dx * speed;
        int y = hero->y + dy * speed;
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x > sceneObjectMaxX(scene, hero->width)) x = sceneObjectMaxX(scene, hero->width);
        if (y > sceneObjectMaxY(scene, hero->height)) y = sceneObjectMaxY(scene, hero->height);
        if (collidesWithWorld(game, scene, objects, count, heroIndex, x, hero->y,
                hero->width, hero->height, 0, 0, hero->y)) x = hero->x;
        if (collidesWithWorld(game, scene, objects, count, heroIndex, x, y,
                hero->width, hero->height, 0, dy, hero->y)) y = hero->y;
        hero->x = (int16_t) x;
        hero->y = (int16_t) y;
    }

    unsigned activeFrameCount = activeWalkFrameCount(hero);
    if (activeFrameCount > 0 && ((dx != 0 && oldX != hero->x) || (dy != 0 && oldY != hero->y))) {
        if (++hero->animationTicks >= 6) {
            hero->animationTicks = 0;
            hero->animationFrame = hero->animationFrame >= activeFrameCount
                    ? 1 : (uint8_t) (hero->animationFrame + 1u);
        }
    } else {
        hero->animationTicks = 0;
        hero->animationFrame = 0;
    }

    if (oldX != hero->x || oldY != hero->y || oldFrame != hero->animationFrame || oldFacing != hero->facing) {
        int previousCameraX = cameraX;
        int previousCameraY = cameraY;
        updateCamera(scene, objects, count);
        if (cameraX != previousCameraX || cameraY != previousCameraY) {
            drawScene(game, sceneIndex, objects, count);
        } else {
            restoreHeroUnderlay(game, scene, objects, count, heroIndex,
                    oldX, oldY, hero->width, hero->height);
            drawObject(game, hero);
        }
    }
}

static int runInteractionEvents(const struct GameData* game, struct RuntimeState* state, unsigned* sceneIndex,
                                struct SceneObject* objects, unsigned* count, unsigned* heroIndex,
                                struct RuntimeValue* values, int* messageOpen) {
    if (*heroIndex == MAX_OBJECTS || *heroIndex >= *count || !objects[*heroIndex].active) return 0;
    const struct SceneData* scene = &game->scenes[*sceneIndex];
    unsigned eventCount = scene->eventCount;
    if (eventCount > MAX_EVENTS) eventCount = MAX_EVENTS;
    for (unsigned i = 0; i < eventCount; ++i) {
        const struct SceneEvent* event = &scene->events[i];
        if (event->trigger != EVENT_INTERACT) continue;
        if (!conditionMatches(event, values)) continue;
        int targetOverlapped = event->targetObject == 0xFF;
        if (!targetOverlapped && event->targetObject < MAX_OBJECTS) {
            for (unsigned objectIndex = 0; objectIndex < *count; ++objectIndex) {
                if (!objects[objectIndex].active || objects[objectIndex].templateIndex != event->targetObject) continue;
                if (overlaps(&objects[*heroIndex], &objects[objectIndex])) {
                    targetOverlapped = 1;
                    break;
                }
            }
        }
        if (!targetOverlapped) continue;
        int result = applyEvent(game, state, sceneIndex, objects, count, heroIndex, values, messageOpen, event);
        if (result != 0) return result;
        if (*messageOpen) return 0;
    }
    return 0;
}

__attribute__((section(".text.start"), used, noreturn))
void _start(void) {
    const struct GameData* game = GBA_ROM_GAME;
    /* Keep the 128 runtime entities in EWRAM; the GBA IWRAM stack is too small for this array. */
    struct SceneObject* objects = (struct SceneObject*) RUNTIME_OBJECT_MEMORY;
    struct RuntimeValue values[MAX_RUNTIME_VALUES];
    struct RuntimeState state;
    for (unsigned track = 0; track < 2; ++track) {
        state.music[track].event = 0;
        state.music[track].noteIndex = 0;
        state.music[track].framesLeft = 0;
        state.music[track].channel = track + 1u;
        state.music[track].loop = 0;
    }
    state.battle.active = 0;
    state.choiceEvent = 0;
    state.choiceIndex = 0;
    state.choiceCount = 0;
    state.choiceNextEventIndex = 0;
    state.choiceTrigger = EVENT_BUTTON;
    state.choicePressedKeys = 0;
    state.choiceInteractObject = -1;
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
        if (savedHeroX > sceneObjectMaxX(&game->scenes[sceneIndex], objects[heroIndex].width))
            savedHeroX = sceneObjectMaxX(&game->scenes[sceneIndex], objects[heroIndex].width);
        if (savedHeroY > sceneObjectMaxY(&game->scenes[sceneIndex], objects[heroIndex].height))
            savedHeroY = sceneObjectMaxY(&game->scenes[sceneIndex], objects[heroIndex].height);
        objects[heroIndex].x = (int16_t) savedHeroX;
        objects[heroIndex].y = (int16_t) savedHeroY;
    }

    REG_DISPCNT = 0x0403;
    drawScene(game, sceneIndex, objects, count);
    runStartEvents(game, &state, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
    saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);

    uint16_t previousKeys = 0;
    for (;;) {
        waitForVBlank();
        updateMusic(&state);
        uint16_t keys = (uint16_t) (~REG_KEYINPUT) & 0x03FF;
        uint16_t newlyPressed = keys & (uint16_t) ~previousKeys;
        previousKeys = keys;
        if (messageOpen) {
            if (state.choiceEvent != 0) {
                if (keys == 0) messageReadyToDismiss = 1;
                if (messageReadyToDismiss && (newlyPressed & KEY_UP) != 0) {
                    state.choiceIndex = state.choiceIndex == 0 ? state.choiceCount - 1u : state.choiceIndex - 1u;
                    drawChoiceMenu(state.choiceEvent, state.choiceIndex);
                } else if (messageReadyToDismiss && (newlyPressed & KEY_DOWN) != 0) {
                    ++state.choiceIndex;
                    if (state.choiceIndex >= state.choiceCount) state.choiceIndex = 0;
                    drawChoiceMenu(state.choiceEvent, state.choiceIndex);
                } else if (messageReadyToDismiss && (newlyPressed & (KEY_A | KEY_B)) != 0) {
                    unsigned firstEvent = state.choiceNextEventIndex;
                    unsigned trigger = state.choiceTrigger;
                    uint16_t triggerKeys = state.choicePressedKeys;
                    int interactObject = state.choiceInteractObject;
                    struct RuntimeValue* result = runtimeValue(values, actionKeyHash(state.choiceEvent), 1);
                    if (result != 0) result->value = (newlyPressed & KEY_B) != 0
                            ? 0 : (int32_t) state.choiceIndex + 1;
                    state.choiceEvent = 0;
                    state.choiceIndex = 0;
                    state.choiceCount = 0;
                    messageOpen = 0;
                    messageReadyToDismiss = 0;
                    drawScene(game, sceneIndex, objects, count);
                    int eventResult = runEventsFrom(game, &state, &sceneIndex, objects, &count, &heroIndex,
                            values, &messageOpen, trigger, triggerKeys, interactObject, firstEvent);
                    if (eventResult == 1) {
                        runStartEvents(game, &state, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                        saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                        continue;
                    }
                    if (eventResult == 2) {
                        saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                        continue;
                    }
                    saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                }
                continue;
            }
            if (keys == 0) messageReadyToDismiss = 1;
            if (messageReadyToDismiss && keys != 0) {
                messageOpen = 0;
                messageReadyToDismiss = 0;
                drawScene(game, sceneIndex, objects, count);
            }
            continue;
        }
        if (state.battle.active) {
            uint16_t battleMask = state.battle.generic
                    ? (KEY_A | KEY_B | KEY_UP | KEY_DOWN | KEY_LEFT | KEY_RIGHT)
                    : (KEY_A | KEY_B);
            if ((newlyPressed & battleMask) != 0) {
                uint16_t battleKey = (newlyPressed & KEY_B) != 0 ? KEY_B
                        : (newlyPressed & KEY_A) != 0 ? KEY_A
                        : (newlyPressed & KEY_UP) != 0 ? KEY_UP
                        : (newlyPressed & KEY_DOWN) != 0 ? KEY_DOWN
                        : (newlyPressed & KEY_LEFT) != 0 ? KEY_LEFT : KEY_RIGHT;
                battleAction(&state, values, game, sceneIndex, objects, count, heroIndex, battleKey, &messageOpen);
                saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
            }
            continue;
        }
        if (newlyPressed != 0) {
            int result = runEvents(game, &state, &sceneIndex, objects, &count, &heroIndex,
                    values, &messageOpen, EVENT_BUTTON, newlyPressed, -1);
            if (result == 1) {
                runStartEvents(game, &state, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                continue;
            }
            if (result == 2) { saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values); continue; }
            saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
            if (messageOpen) continue;
        }
        if ((newlyPressed & KEY_A) != 0) {
            int result = 0;
            if (heroIndex != MAX_OBJECTS && heroIndex < count && objects[heroIndex].active) {
                result = runInteractionEvents(game, &state, &sceneIndex, objects, &count, &heroIndex,
                        values, &messageOpen);
                if (result == 1) {
                    runStartEvents(game, &state, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                    saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                    continue;
                }
                if (result == 2) { saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values); continue; }
                saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                if (messageOpen) continue;
                if (heroIndex == MAX_OBJECTS || heroIndex >= count || !objects[heroIndex].active) continue;
                const struct SceneData* scene = &game->scenes[sceneIndex];
                for (unsigned i = 0; i < count; ++i) {
                    if (!objects[i].active || objects[i].kind != OBJECT_PORTAL
                            || !overlaps(&objects[heroIndex], &objects[i])) continue;
                    for (unsigned t = 0; t < scene->transitionCount && t < MAX_TRANSITIONS; ++t) {
                        if ((scene->transitions[t].objectIndex == objects[i].templateIndex
                                || scene->transitions[t].objectIndex == 0xFFFF)
                                && scene->transitions[t].sceneIndex < sceneCount) {
                            sceneIndex = scene->transitions[t].sceneIndex;
                            loadScene(game, sceneIndex, objects, &count, &heroIndex);
                            drawScene(game, sceneIndex, objects, count);
                            result = 1;
                            break;
                        }
                    }
                    if (result == 1) break;
                    break;
                }
            }
            if (result == 1) {
                runStartEvents(game, &state, &sceneIndex, objects, &count, &heroIndex, values, &messageOpen);
                saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
                continue;
            }
        }
        if (heroIndex == MAX_OBJECTS || heroIndex >= count || !objects[heroIndex].active) continue;
        int oldHeroX = objects[heroIndex].x;
        int oldHeroY = objects[heroIndex].y;
        updateHero(game, sceneIndex, objects, count, heroIndex, keys, newlyPressed);
        if (objects[heroIndex].x != oldHeroX || objects[heroIndex].y != oldHeroY) {
            saveIfAutosave(game, sceneIndex, objects, count, heroIndex, values);
        }
    }
}
