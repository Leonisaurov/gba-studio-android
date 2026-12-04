package studio.gba.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Exports the project's editable tile and object art for the freestanding C SDK. */
public final class GbaCProjectAssets {
    private static final int MAX_UNIQUE_SPRITES = 8192;
    private static final int MAX_SPRITE_REFERENCES = 8192;
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    public static final class Export {
        public final String header;
        public final String source;

        private Export(String header, String source) {
            this.header = header;
            this.source = source;
        }
    }

    private static final class SpriteRef {
        final String macro;
        final String pixels;
        final int accent;
        final String objectId;
        int assetIndex;

        SpriteRef(String macro, String pixels, int accent, String objectId) {
            this.macro = macro;
            this.pixels = pixels;
            this.accent = accent;
            this.objectId = objectId;
        }
    }

    private GbaCProjectAssets() { }

    public static Export generate(GameProject project) {
        List<GameTile> tiles = project == null ? new ArrayList<>() : project.getTiles();
        if (project != null && project.getScenes().size() > GbaRomExporter.MAX_SCENES) {
            throw new IllegalArgumentException("El SDK C genera datos para un máximo de 64 escenas del editor.");
        }
        List<SpriteRef> sprites = collectSprites(project);
        LinkedHashMap<String, Integer> uniqueImages = new LinkedHashMap<>();
        for (SpriteRef sprite : sprites) {
            String key = sprite.pixels + ':' + sprite.accent;
            Integer index = uniqueImages.get(key);
            if (index == null) {
                if (uniqueImages.size() >= MAX_UNIQUE_SPRITES) {
                    throw new IllegalArgumentException("El proyecto tiene más de 8192 dibujos de sprite distintos; reutiliza o elimina algunos antes de compilar en C.");
                }
                index = uniqueImages.size();
                uniqueImages.put(key, index);
            }
            sprite.assetIndex = index;
        }
        return new Export(buildHeader(project, tiles, sprites, uniqueImages.size()),
                buildSource(project, tiles, sprites, uniqueImages));
    }

    private static List<SpriteRef> collectSprites(GameProject project) {
        List<SpriteRef> result = new ArrayList<>();
        if (project == null) return result;
        int number = 1;
        for (GameScene scene : project.getScenes()) {
            for (GameObject object : scene.getObjects()) {
                String prefix = identifier(scene.getName()) + '_' + identifier(object.getName());
                int accent = gbaColor(object.getColor());
                addSprite(result, spriteMacro(number++, prefix, "BASE"), object.getSpritePixels(), accent, object.getId());
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    String pixels = object.getDirectionalSprite(direction);
                    if (pixels.isEmpty()) continue;
                    addSprite(result, spriteMacro(number++, prefix, direction.name()), pixels, accent, object.getId());
                }
                for (int i = 0; i < object.getWalkFrames().size(); i++) {
                    addSprite(result, spriteMacro(number++, prefix, "WALK_" + (i + 1)), object.getWalkFrames().get(i), accent, object.getId());
                }
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    List<String> frames = object.getDirectionalWalkFrames(direction);
                    for (int i = 0; i < frames.size(); i++) {
                        addSprite(result, spriteMacro(number++, prefix,
                                "WALK_" + direction.name() + "_" + (i + 1)), frames.get(i), accent, object.getId());
                    }
                }
            }
        }
        return result;
    }

    private static void addSprite(List<SpriteRef> output, String macro, String pixels, int accent, String objectId) {
        if (output.size() >= MAX_SPRITE_REFERENCES) {
            throw new IllegalArgumentException("El proyecto expone más de 8192 poses de sprite; reduce objetos o fotogramas antes de compilar en C.");
        }
        output.add(new SpriteRef(macro, pixels, accent, objectId));
    }

    private static String buildHeader(GameProject project, List<GameTile> tiles, List<SpriteRef> sprites, int uniqueSpriteCount) {
        List<GameScene> scenes = project == null ? new ArrayList<>() : project.getScenes();
        int startScene = 0;
        if (project != null && project.getStartScene() != null) {
            for (int i = 0; i < scenes.size(); i++) if (scenes.get(i).getId().equals(project.getStartScene().getId())) startScene = i;
        }
        StringBuilder out = new StringBuilder(1024);
        out.append("#ifndef GBA_PROJECT_ASSETS_H\n#define GBA_PROJECT_ASSETS_H\n\n")
                .append("#include <gba.h>\n\n")
                .append("#define GBA_PROJECT_TILE_COUNT ").append(tiles.size()).append("u\n")
                .append("#define GBA_PROJECT_SPRITE_COUNT ").append(uniqueSpriteCount).append("u\n")
                .append("#define GBA_PROJECT_SCENE_COUNT ").append(scenes.size()).append("u\n")
                .append("#define GBA_PROJECT_START_SCENE ").append(startScene).append("u\n")
                .append("#define GBA_PROJECT_MAP_WIDTH ").append(scenes.isEmpty() ? GameScene.TILE_MAP_WIDTH : scenes.get(startScene).getMapWidth()).append("u\n")
                .append("#define GBA_PROJECT_MAP_HEIGHT ").append(scenes.isEmpty() ? GameScene.TILE_MAP_HEIGHT : scenes.get(startScene).getMapHeight()).append("u\n")
                .append("#define GBA_PROJECT_MAX_MAP_WIDTH ").append(GameScene.MAX_TILE_MAP_WIDTH).append("u\n")
                .append("#define GBA_PROJECT_MAX_MAP_HEIGHT ").append(GameScene.MAX_TILE_MAP_HEIGHT).append("u\n")
                .append("#define GBA_PROJECT_TILE_STORAGE ").append(Math.max(1, tiles.size())).append("u\n")
                .append("#define GBA_PROJECT_SPRITE_STORAGE ").append(Math.max(1, uniqueSpriteCount)).append("u\n\n")
                .append("extern const uint8_t gba_project_tile_pixels[GBA_PROJECT_TILE_STORAGE][32];\n")
                .append("extern const uint16_t gba_project_tile_accents[GBA_PROJECT_TILE_STORAGE];\n")
                .append("extern const uint8_t gba_project_sprite_pixels[GBA_PROJECT_SPRITE_STORAGE][32];\n")
                .append("extern const uint16_t gba_project_sprite_accents[GBA_PROJECT_SPRITE_STORAGE];\n\n")
                .append("void gba_draw_project_tile(unsigned index, int x, int y);\n")
                .append("void gba_draw_project_sprite(unsigned index, int x, int y, unsigned scale);\n")
                .append("void gba_draw_project_sprite_sized(unsigned index, int x, int y, unsigned width, unsigned height);\n")
                .append("unsigned gba_project_scene_width(unsigned scene_index);\n")
                .append("unsigned gba_project_scene_height(unsigned scene_index);\n")
                .append("void gba_draw_project_scene_camera(unsigned scene_index, int camera_x, int camera_y);\n")
                .append("void gba_draw_project_scene(unsigned scene_index);\n\n");
        for (int i = 0; i < tiles.size(); i++) {
            out.append("#define GBA_PROJECT_TILE_").append(String.format(Locale.ROOT, "%02d", i + 1))
                    .append('_').append(identifier(tiles.get(i).getName())).append(' ').append(i).append("u\n");
        }
        if (!tiles.isEmpty() && !sprites.isEmpty()) out.append('\n');
        for (SpriteRef sprite : sprites) {
            out.append("#define ").append(sprite.macro).append(' ').append(sprite.assetIndex).append("u\n");
        }
        for (int i = 0; i < scenes.size(); i++) {
            out.append("#define ").append(sceneMacro(i, scenes.get(i).getName())).append(' ').append(i).append("u\n");
        }
        return out.append("\n#endif\n").toString();
    }

    private static String buildSource(GameProject project, List<GameTile> tiles, List<SpriteRef> sprites,
            LinkedHashMap<String, Integer> uniqueImages) {
        List<GameScene> scenes = project == null ? new ArrayList<>() : project.getScenes();
        StringBuilder out = new StringBuilder(2048 + (tiles.size() + uniqueImages.size()) * 200);
        out.append("#include <gba_project_assets.h>\n\n");
        out.append("const uint8_t gba_project_tile_pixels[GBA_PROJECT_TILE_STORAGE][32] = {\n");
        if (tiles.isEmpty()) out.append("    {0}\n");
        for (GameTile tile : tiles) {
            out.append("    {"); appendPacked(out, tile.getSpritePixels()); out.append("},\n");
        }
        out.append("};\nconst uint16_t gba_project_tile_accents[GBA_PROJECT_TILE_STORAGE] = {");
        if (tiles.isEmpty()) out.append('0');
        for (int i = 0; i < tiles.size(); i++) {
            if (i > 0) out.append(',');
            out.append(hex16(gbaColor(tiles.get(i).getColor())));
        }
        out.append("};\n\n");

        out.append("const uint8_t gba_project_sprite_pixels[GBA_PROJECT_SPRITE_STORAGE][32] = {\n");
        if (uniqueImages.isEmpty()) out.append("    {0}\n");
        for (String key : uniqueImages.keySet()) {
            String pixels = key.substring(0, key.lastIndexOf(':'));
            out.append("    {"); appendPacked(out, pixels); out.append("},\n");
        }
        out.append("};\nconst uint16_t gba_project_sprite_accents[GBA_PROJECT_SPRITE_STORAGE] = {");
        if (uniqueImages.isEmpty()) out.append('0');
        int position = 0;
        for (String key : uniqueImages.keySet()) {
            if (position++ > 0) out.append(',');
            out.append(hex16(Integer.parseInt(key.substring(key.lastIndexOf(':') + 1))));
        }
        out.append("};\n\n");
        out.append("static const uint16_t gba_project_palette[16] = {");
        for (int i = 0; i < 16; i++) {
            if (i > 0) out.append(',');
            out.append(hex16(SpritePalette.gbaColor(i)));
        }
        out.append("};\n\n")
                .append("static void gba_draw_project_image(const uint8_t* pixels, uint16_t accent, int x, int y, unsigned scale) {\n")
                .append("    if (scale < 1u || scale > 8u) return;\n")
                .append("    for (unsigned py = 0; py < 8u; ++py) for (unsigned px = 0; px < 8u; ++px) {\n")
                .append("        unsigned packed = pixels[(py * 8u + px) >> 1];\n")
                .append("        unsigned index = (px & 1u) ? packed >> 4 : packed & 15u;\n")
                .append("        if (!index) continue;\n")
                .append("        uint16_t color = index == 12u ? accent : gba_project_palette[index];\n")
                .append("        gba_rect(x + (int)(px * scale), y + (int)(py * scale), (int)scale, (int)scale, color);\n")
                .append("    }\n}\n\n")
                .append("void gba_draw_project_tile(unsigned index, int x, int y) {\n")
                .append("    if (index >= GBA_PROJECT_TILE_COUNT) return;\n")
                .append("    gba_draw_project_image(gba_project_tile_pixels[index], gba_project_tile_accents[index], x, y, 1u);\n")
                .append("}\n\n")
                .append("void gba_draw_project_sprite(unsigned index, int x, int y, unsigned scale) {\n")
                .append("    if (index >= GBA_PROJECT_SPRITE_COUNT) return;\n")
                .append("    if (scale < 1u || scale > 8u) return;\n")
                .append("    gba_draw_project_sprite_sized(index, x, y, 8u * scale, 8u * scale);\n")
                .append("}\n\n")
                .append("void gba_draw_project_sprite_sized(unsigned index, int x, int y, unsigned width, unsigned height) {\n")
                .append("    if (index >= GBA_PROJECT_SPRITE_COUNT || !width || !height) return;\n")
                .append("    const uint8_t* pixels = gba_project_sprite_pixels[index];\n")
                .append("    uint16_t accent = gba_project_sprite_accents[index];\n")
                .append("    for (unsigned py = 0; py < 8u; ++py) for (unsigned px = 0; px < 8u; ++px) {\n")
                .append("        unsigned packed = pixels[(py * 8u + px) >> 1];\n")
                .append("        unsigned indexColor = (px & 1u) ? packed >> 4 : packed & 15u;\n")
                .append("        if (!indexColor) continue;\n")
                .append("        unsigned left = px * width / 8u, right = (px + 1u) * width / 8u;\n")
                .append("        unsigned top = py * height / 8u, bottom = (py + 1u) * height / 8u;\n")
                .append("        uint16_t color = indexColor == 12u ? accent : gba_project_palette[indexColor];\n")
                .append("        if (right > left && bottom > top) gba_rect(x + (int)left, y + (int)top, (int)(right-left), (int)(bottom-top), color);\n")
                .append("    }\n")
                .append("}\n");
        appendSceneRenderer(out, scenes, sprites);
        return out.toString();
    }

    private static void appendSceneRenderer(StringBuilder out, List<GameScene> scenes, List<SpriteRef> sprites) {
        int tileCount = 0;
        int objectCount = 0;
        for (GameScene scene : scenes) {
            for (int tile : scene.getTileMap()) if (tile > 0) tileCount++;
            objectCount += scene.getObjects().size();
        }
        out.append("\nstruct GbaProjectTilePlacement { uint8_t x, y, tile; };\n")
                .append("struct GbaProjectObjectPlacement { uint16_t x, y, width, height, sprite; };\n")
                .append("struct GbaProjectSceneInfo { uint16_t background, tileStart, tileCount, objectStart, objectCount, mapWidth, mapHeight; };\n")
                .append("static const struct GbaProjectTilePlacement gba_project_placements[")
                .append(Math.max(1, tileCount)).append("] = {\n");
        if (tileCount == 0) out.append("    {0,0,0}\n");
        else for (GameScene scene : scenes) {
            int[] map = scene.getTileMap();
            for (int cell = 0; cell < map.length; cell++) if (map[cell] > 0) {
                out.append("    {").append(cell % scene.getMapWidth()).append(',')
                        .append(cell / scene.getMapWidth()).append(',').append(map[cell]).append("},\n");
            }
        }
        out.append("};\nstatic const struct GbaProjectObjectPlacement gba_project_objects[")
                .append(Math.max(1, objectCount)).append("] = {\n");
        if (objectCount == 0) out.append("    {0,0,0,0,0}\n");
        else for (GameScene scene : scenes) for (GameObject object : scene.getObjects()) {
            int spriteIndex = findBaseSprite(sprites, object.getId());
            out.append("    {").append(object.getX()).append(',').append(object.getY()).append(',')
                    .append(Math.max(1, Math.min(65535, object.getWidth()))).append(',')
                    .append(Math.max(1, Math.min(65535, object.getHeight()))).append(',')
                    .append(spriteIndex).append("},\n");
        }
        out.append("};\nstatic const struct GbaProjectSceneInfo gba_project_scenes[")
                .append(Math.max(1, scenes.size())).append("] = {\n");
        if (scenes.isEmpty()) out.append("    {0,0,0,0,0,30,20}\n");
        int tileStart = 0, objectStart = 0;
        for (GameScene scene : scenes) {
            int sceneTiles = 0;
            for (int tile : scene.getTileMap()) if (tile > 0) sceneTiles++;
            out.append("    {").append(hex16(gbaColor(scene.getBackgroundColor()))).append(',')
                    .append(tileStart).append(',').append(sceneTiles).append(',')
                    .append(objectStart).append(',').append(scene.getObjects().size()).append(',')
                    .append(scene.getMapWidth()).append(',').append(scene.getMapHeight()).append("},\n");
            tileStart += sceneTiles;
            objectStart += scene.getObjects().size();
        }
        out.append("};\n\nunsigned gba_project_scene_width(unsigned scene_index) {\n")
                .append("    return scene_index < GBA_PROJECT_SCENE_COUNT ? gba_project_scenes[scene_index].mapWidth : 0u;\n")
                .append("}\nunsigned gba_project_scene_height(unsigned scene_index) {\n")
                .append("    return scene_index < GBA_PROJECT_SCENE_COUNT ? gba_project_scenes[scene_index].mapHeight : 0u;\n")
                .append("}\n\nvoid gba_draw_project_scene_camera(unsigned scene_index, int camera_x, int camera_y) {\n")
                .append("    if (scene_index >= GBA_PROJECT_SCENE_COUNT) return;\n")
                .append("    const struct GbaProjectSceneInfo* scene = &gba_project_scenes[scene_index];\n")
                .append("    int max_x = (int)scene->mapWidth * 8 - GBA_WIDTH;\n")
                .append("    int max_y = (int)scene->mapHeight * 8 - GBA_HEIGHT;\n")
                .append("    if (max_x < 0) max_x = 0; if (max_y < 0) max_y = 0;\n")
                .append("    if (camera_x < 0) camera_x = 0; if (camera_x > max_x) camera_x = max_x;\n")
                .append("    if (camera_y < 0) camera_y = 0; if (camera_y > max_y) camera_y = max_y;\n")
                .append("    gba_clear(scene->background);\n")
                .append("    for (unsigned i = 0; i < scene->tileCount; ++i) {\n")
                .append("        const struct GbaProjectTilePlacement* tile = &gba_project_placements[scene->tileStart + i];\n")
                .append("        if (tile->tile) gba_draw_project_tile((unsigned)tile->tile - 1u, (int)tile->x * 8 - camera_x, (int)tile->y * 8 - camera_y);\n")
                .append("    }\n")
                .append("    for (unsigned i = 0; i < scene->objectCount; ++i) {\n")
                .append("        const struct GbaProjectObjectPlacement* object = &gba_project_objects[scene->objectStart + i];\n")
                .append("        gba_draw_project_sprite_sized(object->sprite, (int)object->x - camera_x, (int)object->y - camera_y, object->width, object->height);\n")
                .append("    }\n}\n\nvoid gba_draw_project_scene(unsigned scene_index) {\n")
                .append("    gba_draw_project_scene_camera(scene_index, 0, 0);\n}\n");
    }

    private static int findBaseSprite(List<SpriteRef> sprites, String objectId) {
        for (SpriteRef sprite : sprites) if (objectId.equals(sprite.objectId) && sprite.macro.endsWith("_BASE")) return sprite.assetIndex;
        return 0;
    }

    private static String sceneMacro(int number, String name) {
        return "GBA_PROJECT_SCENE_" + String.format(Locale.ROOT, "%02d", number + 1) + '_' + identifier(name);
    }

    private static void appendPacked(StringBuilder out, String pixels) {
        for (int i = 0; i < 64; i += 2) {
            if (i > 0) out.append(',');
            int low = Character.digit(pixels.charAt(i), 16);
            int high = Character.digit(pixels.charAt(i + 1), 16);
            out.append("0x").append(HEX[(high << 4 | low) >> 4]).append(HEX[(high << 4 | low) & 15]).append('u');
        }
    }

    private static String hex16(int value) {
        return "0x" + HEX[(value >> 12) & 15] + HEX[(value >> 8) & 15]
                + HEX[(value >> 4) & 15] + HEX[value & 15] + 'u';
    }

    private static String spriteMacro(int number, String prefix, String pose) {
        return "GBA_PROJECT_SPRITE_" + String.format(Locale.ROOT, "%03d", number)
                + '_' + prefix + '_' + pose;
    }

    private static String identifier(String value) {
        String normalized = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
        normalized = normalized.replaceAll("^_+|_+$", "");
        return normalized.isEmpty() ? "SIN_NOMBRE" : normalized;
    }

    private static int gbaColor(String color) {
        try {
            String value = color.startsWith("#") ? color.substring(1) : color;
            long rgb = Long.parseLong(value, 16);
            int red = (int) (rgb >> 16) & 0xFF;
            int green = (int) (rgb >> 8) & 0xFF;
            int blue = (int) rgb & 0xFF;
            return (red >> 3) | ((green >> 3) << 5) | ((blue >> 3) << 10);
        } catch (RuntimeException invalidColor) {
            return 0x7FFF;
        }
    }
}
