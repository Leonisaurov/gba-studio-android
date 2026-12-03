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
        int assetIndex;

        SpriteRef(String macro, String pixels, int accent) {
            this.macro = macro;
            this.pixels = pixels;
            this.accent = accent;
        }
    }

    private GbaCProjectAssets() { }

    public static Export generate(GameProject project) {
        List<GameTile> tiles = project == null ? new ArrayList<>() : project.getTiles();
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
        return new Export(buildHeader(tiles, sprites, uniqueImages.size()),
                buildSource(tiles, uniqueImages));
    }

    private static List<SpriteRef> collectSprites(GameProject project) {
        List<SpriteRef> result = new ArrayList<>();
        if (project == null) return result;
        int number = 1;
        for (GameScene scene : project.getScenes()) {
            for (GameObject object : scene.getObjects()) {
                String prefix = identifier(scene.getName()) + '_' + identifier(object.getName());
                int accent = gbaColor(object.getColor());
                addSprite(result, spriteMacro(number++, prefix, "BASE"), object.getSpritePixels(), accent);
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    String pixels = object.getDirectionalSprite(direction);
                    if (pixels.isEmpty()) continue;
                    addSprite(result, spriteMacro(number++, prefix, direction.name()), pixels, accent);
                }
                for (int i = 0; i < object.getWalkFrames().size(); i++) {
                    addSprite(result, spriteMacro(number++, prefix, "WALK_" + (i + 1)), object.getWalkFrames().get(i), accent);
                }
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    List<String> frames = object.getDirectionalWalkFrames(direction);
                    for (int i = 0; i < frames.size(); i++) {
                        addSprite(result, spriteMacro(number++, prefix,
                                "WALK_" + direction.name() + "_" + (i + 1)), frames.get(i), accent);
                    }
                }
            }
        }
        return result;
    }

    private static void addSprite(List<SpriteRef> output, String macro, String pixels, int accent) {
        if (output.size() >= MAX_SPRITE_REFERENCES) {
            throw new IllegalArgumentException("El proyecto expone más de 8192 poses de sprite; reduce objetos o fotogramas antes de compilar en C.");
        }
        output.add(new SpriteRef(macro, pixels, accent));
    }

    private static String buildHeader(List<GameTile> tiles, List<SpriteRef> sprites, int uniqueSpriteCount) {
        StringBuilder out = new StringBuilder(1024);
        out.append("#ifndef GBA_PROJECT_ASSETS_H\n#define GBA_PROJECT_ASSETS_H\n\n")
                .append("#include <gba.h>\n\n")
                .append("#define GBA_PROJECT_TILE_COUNT ").append(tiles.size()).append("u\n")
                .append("#define GBA_PROJECT_SPRITE_COUNT ").append(uniqueSpriteCount).append("u\n")
                .append("#define GBA_PROJECT_TILE_STORAGE ").append(Math.max(1, tiles.size())).append("u\n")
                .append("#define GBA_PROJECT_SPRITE_STORAGE ").append(Math.max(1, uniqueSpriteCount)).append("u\n\n")
                .append("extern const uint8_t gba_project_tile_pixels[GBA_PROJECT_TILE_STORAGE][32];\n")
                .append("extern const uint16_t gba_project_tile_accents[GBA_PROJECT_TILE_STORAGE];\n")
                .append("extern const uint8_t gba_project_sprite_pixels[GBA_PROJECT_SPRITE_STORAGE][32];\n")
                .append("extern const uint16_t gba_project_sprite_accents[GBA_PROJECT_SPRITE_STORAGE];\n\n")
                .append("void gba_draw_project_tile(unsigned index, int x, int y);\n")
                .append("void gba_draw_project_sprite(unsigned index, int x, int y, unsigned scale);\n\n");
        for (int i = 0; i < tiles.size(); i++) {
            out.append("#define GBA_PROJECT_TILE_").append(String.format(Locale.ROOT, "%02d", i + 1))
                    .append('_').append(identifier(tiles.get(i).getName())).append(' ').append(i).append("u\n");
        }
        if (!tiles.isEmpty() && !sprites.isEmpty()) out.append('\n');
        for (SpriteRef sprite : sprites) {
            out.append("#define ").append(sprite.macro).append(' ').append(sprite.assetIndex).append("u\n");
        }
        return out.append("\n#endif\n").toString();
    }

    private static String buildSource(List<GameTile> tiles, LinkedHashMap<String, Integer> uniqueImages) {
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
                .append("    gba_draw_project_image(gba_project_sprite_pixels[index], gba_project_sprite_accents[index], x, y, scale);\n")
                .append("}\n");
        return out.toString();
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
