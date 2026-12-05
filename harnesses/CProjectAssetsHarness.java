package studio.gba.harness;

import studio.gba.core.GbaCProjectAssets;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameTile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CProjectAssetsHarness {
    public static void main(String[] args) throws Exception {
        GameProject project = GameProject.blank("Assets C");
        project.getStartScene().setName("Mundo Azul");
        GameTile tile = GameTile.create("Rojo");
        tile.setColor("#FF0000");
        tile.setSpritePixels(("C0".repeat(4)).repeat(8));
        project.getTiles().add(tile);
        project.getStartScene().setTileAt(2, 14, 1);
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 190, 120);
        hero.setName("Héroe Uno");
        hero.setColor("#00FF00");
        hero.setSpritePixels("C".repeat(64));
        hero.setDirectionalSprite(GameObject.Direction.RIGHT, "CD".repeat(32));
        hero.addWalkFrame("C".repeat(64));
        hero.addDirectionalWalkFrame(GameObject.Direction.LEFT, "D".repeat(64));
        project.getStartScene().getObjects().add(hero);

        GbaCProjectAssets.Export assets = GbaCProjectAssets.generate(project);
        check(assets.header.contains("#define GBA_PROJECT_TILE_COUNT 1u"), "El header debe informar la cantidad de tiles.");
        check(assets.header.contains("#define GBA_PROJECT_SPRITE_COUNT 3u"), "El arte repetido debe reutilizar su imagen compilada.");
        check(assets.header.contains("GBA_PROJECT_TILE_01_ROJO 0u"), "Los nombres de tile deben exponerse como constantes C.");
        check(assets.header.contains("GBA_PROJECT_SPRITE_001_MUNDO_AZUL_HEROE_UNO_BASE 0u"), "El nombre del sprite debe transliterarse y tener un índice estable.");
        check(assets.header.contains("GBA_PROJECT_SPRITE_002_MUNDO_AZUL_HEROE_UNO_RIGHT 1u"), "Los sprites direccionales deben exportarse.");
        check(assets.header.contains("GBA_PROJECT_SPRITE_003_MUNDO_AZUL_HEROE_UNO_WALK_1 0u"), "Los fotogramas de caminata duplicados deben reutilizar datos.");
        check(assets.header.contains("GBA_PROJECT_SPRITE_004_MUNDO_AZUL_HEROE_UNO_WALK_LEFT_1 2u"), "Los ciclos por dirección también deben estar disponibles desde C.");
        check(assets.header.contains("#define GBA_PROJECT_SCENE_COUNT 1u")
                        && assets.header.contains("#define GBA_PROJECT_SCENE_01_MUNDO_AZUL 0u")
                        && assets.header.contains("#define GBA_PROJECT_START_SCENE 0u")
                        && assets.header.contains("#define GBA_PROJECT_MAP_WIDTH 30u"),
                "Los índices de escena y las dimensiones del mapa deben estar disponibles en C.");
        check(assets.source.contains("0x001Fu") && assets.source.contains("0x03E0u")
                        && assets.source.contains("0x0Cu") && assets.source.contains("0xDCu"),
                "Los colores deben convertirse a RGB555, conservar transparencia y empaquetarse en orden de píxeles GBA.");
        check(assets.source.contains("gba_draw_project_tile") && assets.source.contains("gba_draw_project_sprite")
                        && assets.source.contains("gba_draw_project_scene") && assets.source.contains("{2,14,1}")
                        && assets.source.contains("{190,120,16,16,0}"),
                "El SDK debe dibujar el mapa y los objetos colocados de una escena del editor.");

        GbaCProjectAssets.Export empty = GbaCProjectAssets.generate(GameProject.blank("Vacío"));
        check(empty.header.contains("#define GBA_PROJECT_TILE_COUNT 0u")
                        && empty.header.contains("#define GBA_PROJECT_SPRITE_COUNT 0u")
                        && empty.source.contains("gba_project_sprite_pixels[GBA_PROJECT_SPRITE_STORAGE][32]")
                        && empty.source.contains("void gba_draw_project_scene(unsigned scene_index)"),
                "Un proyecto sin gráficos debe producir arrays válidos y contar cero recursos.");

        project.getStartScene().setMapSize(240, 160);
        project.getStartScene().setTileAt(230, 150, 1);
        project.getStartScene().setTileAt(239, 159, 1);
        assets = GbaCProjectAssets.generate(project);
        check(assets.header.contains("#define GBA_PROJECT_MAP_WIDTH 240u")
                        && assets.header.contains("#define GBA_PROJECT_MAP_HEIGHT 160u")
                        && assets.header.contains("#define GBA_PROJECT_MAX_MAP_WIDTH 240u")
                        && assets.header.contains("#define GBA_PROJECT_MAX_MAP_HEIGHT 160u")
                        && assets.header.contains("void gba_draw_project_scene_camera(unsigned scene_index, int camera_x, int camera_y);"),
                "El SDK C expone las dimensiones reales y el renderer desplazable del mundo.");
        check(assets.source.contains("{230,150,1}") && assets.source.contains("{239,159,1}")
                        && assets.source.contains("gba_project_scene_width")
                        && assets.source.contains("gba_project_scene_height")
                        && assets.source.contains("int max_x = (int)scene->mapWidth * 8 - GBA_WIDTH"),
                "La exportación C conserva los tiles del borde y limita el desplazamiento al mundo.");
        boolean reservedNameRejected = false;
        try {
            project.addCFile("gba_project_assets.c");
        } catch (IllegalArgumentException expected) {
            reservedNameRejected = true;
        }
        check(reservedNameRejected, "Los archivos temporales de assets deben reservar su nombre para evitar sobrescritura.");

        if (args.length == 1) {
            Path output = Path.of(args[0]);
            Files.createDirectories(output);
            Files.writeString(output.resolve("gba_project_assets.h"), assets.header, StandardCharsets.UTF_8);
            Files.writeString(output.resolve("gba_project_assets.c"), assets.source, StandardCharsets.UTF_8);
        }
        System.out.println("CProjectAssetsHarness: OK — paletas, alias de sprites, nombres y exportación C.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
