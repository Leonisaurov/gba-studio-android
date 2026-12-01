package studio.gba.harness;

import studio.gba.core.GameProject;
import studio.gba.core.GameEvent;
import studio.gba.core.GameDataTable;
import studio.gba.core.GameScene;
import studio.gba.core.GameTile;
import studio.gba.core.ProjectCodec;

public final class ProjectHarness {
    public static void main(String[] args) {
        GameProject original = GameProject.create("Criaturas: \"Rumbo al sol\" ñ", GameProject.Template.CREATURE_RPG);
        GameDataTable creatures = original.getDataTables().get(0);
        GameDataTable.Record ember = creatures.addRecord();
        ember.put("Nombre", "Brasa");
        ember.put("Tipo", "Fuego");
        ember.put("PS", "38");
        ember.put("Ataque", "12");
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.ADD_VARIABLE, "A", "2", "", "puntos"));
        GameTile grass = GameTile.create("Césped");
        grass.setSolid(true);
        original.getTiles().add(grass);
        original.getStartScene().setTileAt(4, 12, 1);
        ProjectCodec codec = new ProjectCodec();
        String json = codec.encode(original);
        GameProject restored = codec.decode(json);

        check(restored.getName().equals(original.getName()), "El nombre con Unicode y comillas debe conservarse.");
        check(restored.getTemplate() == GameProject.Template.CREATURE_RPG, "Debe conservarse la plantilla elegida.");
        check(restored.getScenes().size() == 2, "Deben conservarse las escenas del kit RPG.");
        check(restored.getTiles().size() == 1 && restored.getTiles().get(0).isSolid(), "El atlas de tiles y sus colisiones se guardan en el proyecto.");
        check(restored.getStartScene().getTileAt(4, 12) == 1, "El mapa por escena conserva las celdas pintadas.");
        GameScene scene = restored.getStartScene();
        check(scene != null && scene.getObjects().size() == 1, "El kit prepara un personaje editable.");
        String originalSprite = scene.getObjects().get(0).getSpritePixels();
        check(originalSprite.length() == 64 && !originalSprite.equals("0".repeat(64)), "Los personajes reciben un sprite pixelado inicial.");
        scene.getObjects().get(0).setSpritePixels("0123456789ABCDEF".repeat(4));
        GameProject spriteRestored = codec.decode(codec.encode(restored));
        check("0123456789ABCDEF".repeat(4).equals(spriteRestored.getStartScene().getObjects().get(0).getSpritePixels()),
                "Los píxeles personalizados sobreviven al guardado y reapertura del proyecto.");
        check(restored.getDataTables().size() == 4, "Deben conservarse las tablas de criaturas, movimientos, objetos y efectividad.");
        GameDataTable.Record restoredCreature = restored.getDataTables().get(0).getRecords().get(0);
        check("Brasa".equals(restoredCreature.get("Nombre")) && "12".equals(restoredCreature.get("Ataque")), "Los campos personalizados deben conservarse.");
        check(restored.getStartScene().getEvents().get(0).getAction() == GameEvent.Action.ADD_VARIABLE, "Las acciones nuevas deben conservarse en el archivo del proyecto.");
        GameProject blank = GameProject.blank("Juego nuevo");
        check(blank.getTemplate() == GameProject.Template.BLANK, "Crear juego vacío debe seleccionar la plantilla vacía sin exigir elección adicional.");
        check(blank.getStartScene() != null && blank.getScenes().size() == 1 && blank.getStartScene().getObjects().isEmpty() && blank.getStartScene().getEvents().isEmpty(), "Un proyecto en blanco debe abrir una escena sin objetos ni eventos precargados.");
        check(blank.getDataTables().isEmpty(), "Un proyecto en blanco debe iniciar sin datos precargados.");
        String legacy = "{\"formatVersion\":2,\"id\":\"legacy\",\"name\":\"Legacy\",\"startSceneId\":\"s\",\"template\":\"BLANK\",\"scenes\":[{\"id\":\"s\",\"name\":\"Escena\",\"backgroundColor\":\"#000000\",\"objects\":[{\"id\":\"h\",\"name\":\"Héroe\",\"kind\":\"HERO\",\"x\":0,\"y\":0,\"width\":16,\"height\":16,\"color\":\"#FFBE4A\",\"speed\":2}],\"events\":[]}],\"dataTables\":[]}";
        check(codec.decode(legacy).getStartScene().getObjects().get(0).getSpritePixels().length() == 64,
                "Los proyectos v2 siguen abriendo con un sprite base migrado.");
        String legacyV3 = "{\"formatVersion\":3,\"id\":\"legacy3\",\"name\":\"Legacy 3\",\"startSceneId\":\"s3\",\"template\":\"BLANK\",\"scenes\":[{\"id\":\"s3\",\"name\":\"Escena\",\"backgroundColor\":\"#000000\",\"objects\":[{\"id\":\"h3\",\"name\":\"Héroe\",\"kind\":\"HERO\",\"x\":0,\"y\":0,\"width\":16,\"height\":16,\"color\":\"#FFBE4A\",\"speed\":2,\"spritePixels\":\"" + "C".repeat(64) + "\"}],\"events\":[]}],\"dataTables\":[]}";
        GameProject migratedV3 = codec.decode(legacyV3);
        check(migratedV3.getStartScene().getObjects().get(0).getSpritePixels().equals("C".repeat(64))
                        && migratedV3.getTiles().isEmpty()
                        && migratedV3.getStartScene().getTileAt(0, 0) == 0,
                "Los proyectos v3 conservan sus sprites y reciben un mapa vacío compatible.");
        GameProject platformer = GameProject.create("Plataformas", GameProject.Template.PLATFORMER);
        GameProject puzzle = GameProject.create("Puzzle", GameProject.Template.PUZZLE);
        check(platformer.getStartScene().getObjects().size() == 2 && !platformer.getDataTables().isEmpty(), "El kit de plataformas prepara jugador, suelo y datos de nivel.");
        check(puzzle.getStartScene().getObjects().isEmpty() && puzzle.getDataTables().get(0).getName().equals("Piezas"), "El kit puzzle propone datos editables sin imponer personajes.");
        System.out.println("ProjectHarness: OK — plantilla, tablas y registros JSON.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
