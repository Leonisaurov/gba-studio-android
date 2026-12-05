package studio.gba.harness;

import studio.gba.core.GameProject;
import studio.gba.core.GameObject;
import studio.gba.core.GameEvent;
import studio.gba.core.GameDataTable;
import studio.gba.core.GameScene;
import studio.gba.core.GameTile;
import studio.gba.core.ProjectCodec;

public final class ProjectHarness {
    public static void main(String[] args) {
        GameProject original = GameProject.create("Criaturas: \"Rumbo al sol\" ñ", GameProject.Template.CREATURE_RPG);
        GameObject originalHero = original.getStartScene().getObjects().get(0);
        originalHero.setPlatformPhysics(true);
        originalHero.setGravity(2);
        originalHero.setJumpStrength(8);
        originalHero.setAcceleration(2);
        originalHero.addWalkFrame("2".repeat(64));
        originalHero.addWalkFrame("3".repeat(64));
        originalHero.setDirectionalSprite(GameObject.Direction.LEFT, "4".repeat(64));
        originalHero.addDirectionalWalkFrame(GameObject.Direction.LEFT, "5".repeat(64));
        originalHero.addDirectionalWalkFrame(GameObject.Direction.LEFT, "6".repeat(64));
        GameDataTable creatures = original.getDataTables().get(0);
        GameDataTable.Record ember = creatures.addRecord();
        ember.put("Nombre", "Brasa");
        ember.put("Tipo", "Fuego");
        ember.put("PS", "38");
        ember.put("Ataque", "12");
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.ADD_VARIABLE, "A", "2", "", "puntos"));
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SAVE_GAME, "START", "", ""));
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.PLAY_MUSIC, "", "120|C4:1,D4:2,R:1", ""));
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.PLAY_SAMPLE, "B", "440,8,0123456789ABCDEFEDCBA98765432100", ""));
        original.getStartScene().getEvents().get(2).setCondition(GameEvent.Condition.FLAG_TRUE, "llave");
        GameEvent compared = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "A", "1", "", "barrera");
        compared.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST, "experiencia", -5);
        original.getStartScene().getEvents().add(compared);
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SHOW_CHOICES, "A", "¿Qué haces?", "Mirar\nSalir", "opcion"));
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.RUN_SCRIPT, "A", "", "set score 3\nadd score 2\nflag listo on"));
        GameEvent usePotion = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.USE_ITEM, "A", "20", "salud", "Poción");
        usePotion.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Poción");
        original.getStartScene().getEvents().add(usePotion);
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.EQUIP_ITEM, "A", "", "Mano", "Espada"));
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.OPEN_EQUIPMENT, "SELECT", "", ""));
        GameDataTable dialogs = new GameDataTable(null, "Diálogos", java.util.Arrays.asList("Clave", "Texto"));
        GameDataTable.Record welcome = dialogs.addRecord();
        welcome.put("Clave", "Inicio"); welcome.put("Texto", "Un mundo nuevo");
        original.getDataTables().add(dialogs);
        original.getStartScene().getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SHOW_TEXT_FROM_TABLE, "A", dialogs.getId() + "|" + welcome.getId() + "|Texto", ""));
        GameTile grass = GameTile.create("Césped");
        grass.setSolid(true);
        grass.setFriction(4);
        grass.setBounce(3);
        original.getTiles().add(grass);
        original.getStartScene().setTileAt(4, 12, 1);
        original.setCSource("#include <gba.h>\nvoid game_main(void) { gba_clear(GBA_RGB(2, 4, 8)); }\n");
        original.addCFile("game.c");
        original.setCFile("game.c", "#include \"world.h\"\nint starting_lives(void) { return 3; }\n");
        original.addCFile("world.h");
        original.setCFile("world.h", "#define WORLD_NAME \"Mundo\"\n");
        original.setCModeEnabled(true);
        ProjectCodec codec = new ProjectCodec();
        String json = codec.encode(original);
        GameProject restored = codec.decode(json);

        check(restored.getName().equals(original.getName()), "El nombre con Unicode y comillas debe conservarse.");
        check(restored.getCSource().equals(original.getCSource()) && restored.isCModeEnabled(),
                "El código C y el modo de compilación se conservan al guardar el proyecto.");
        check(restored.getCFiles().size() == 3
                        && restored.getCFile("game.c").contains("starting_lives")
                        && restored.getCFile("world.h").contains("WORLD_NAME"),
                "Las unidades fuente C y cabeceras adicionales se guardan y restauran en orden.");
        check(restored.getTemplate() == GameProject.Template.CREATURE_RPG, "Debe conservarse la plantilla elegida.");
        check(restored.getScenes().size() == 2, "Deben conservarse las escenas del kit RPG.");
        check(restored.getTiles().size() == 1 && restored.getTiles().get(0).isSolid()
                        && restored.getTiles().get(0).getFriction() == 4
                        && restored.getTiles().get(0).getBounce() == 3,
                "El atlas, la colisión, la fricción y el rebote se guardan en el proyecto.");
        check(restored.getStartScene().getTileAt(4, 12) == 1, "El mapa por escena conserva las celdas pintadas.");
        GameProject expandedProject = GameProject.blank("Mundo grande");
        GameScene expanded = expandedProject.getStartScene();
        expanded.setTileAt(4, 12, 2);
        expanded.setMapSize(60, 40);
        expanded.setTileAt(59, 39, 3);
        GameScene expandedRestored = codec.decode(codec.encode(expandedProject)).getStartScene();
        check(expandedRestored.getMapWidth() == 60 && expandedRestored.getMapHeight() == 40
                        && expandedRestored.getTileAt(4, 12) == 2 && expandedRestored.getTileAt(59, 39) == 3,
                "El tamaño 60×40 y las celdas del borde sobreviven al guardado del mundo.");
        expandedRestored.setMapSize(30, 20);
        check(expandedRestored.getTileAt(4, 12) == 2 && expandedRestored.getTileAt(29, 19) == 0,
                "Al reducir el mundo, conserva la zona superpuesta y descarta el exterior.");
        expanded.setMapSize(177, 119);
        expanded.setTileAt(176, 118, 5);
        GameScene customMap = codec.decode(codec.encode(expandedProject)).getStartScene();
        check(customMap.getMapWidth() == 177 && customMap.getMapHeight() == 119
                        && customMap.getTileAt(176, 118) == 5,
                "Las dimensiones personalizadas y su última celda sobreviven al guardar y abrir el proyecto.");
        expanded.setMapSize(240, 160);
        expanded.setTileAt(239, 159, 4);
        GameScene maximumRestored = codec.decode(codec.encode(expandedProject)).getStartScene();
        check(maximumRestored.getMapWidth() == 240 && maximumRestored.getMapHeight() == 160
                        && maximumRestored.getTileAt(239, 159) == 4,
                "El mundo máximo 240×160 y su última celda sobreviven al guardado del proyecto.");
        boolean rejectsOversizedMap = false;
        try { maximumRestored.setMapSize(241, 160); }
        catch (IllegalArgumentException expected) { rejectsOversizedMap = true; }
        check(rejectsOversizedMap, "El proyecto rechaza dimensiones fuera de la capacidad exportada.");
        GameScene scene = restored.getStartScene();
        check(scene != null && scene.getObjects().size() == 1, "El kit prepara un personaje editable.");
        GameObject restoredHero = scene.getObjects().get(0);
        check(restoredHero.isPlatformPhysics() && restoredHero.getGravity() == 2
                        && restoredHero.getJumpStrength() == 8 && restoredHero.getAcceleration() == 2,
                "La configuración de gravedad, salto y aceleración sobrevive al guardado.");
        check(restoredHero.getWalkFrames().size() == 2
                        && restoredHero.getWalkFrames().get(0).equals("2".repeat(64))
                        && restoredHero.getWalkFrames().get(1).equals("3".repeat(64)),
                "Los fotogramas de caminata se guardan y restauran en orden.");
        check(restoredHero.getDirectionalSprite(GameObject.Direction.LEFT).equals("4".repeat(64)),
                "Los sprites direccionales también sobreviven a la serialización del proyecto.");
        String originalSprite = scene.getObjects().get(0).getSpritePixels();
        check(originalSprite.length() == 64 && !originalSprite.equals("0".repeat(64)), "Los personajes reciben un sprite pixelado inicial.");
        scene.getObjects().get(0).setSpritePixels("0123456789ABCDEF".repeat(4));
        GameProject spriteRestored = codec.decode(codec.encode(restored));
        check("0123456789ABCDEF".repeat(4).equals(spriteRestored.getStartScene().getObjects().get(0).getSpritePixels()),
                "Los píxeles personalizados sobreviven al guardado y reapertura del proyecto.");
        check(restored.getDataTables().size() == 5, "Deben conservarse las tablas de plantilla y diálogo personalizado.");
        GameDataTable.Record restoredCreature = restored.getDataTables().get(0).getRecords().get(0);
        check("Brasa".equals(restoredCreature.get("Nombre")) && "12".equals(restoredCreature.get("Ataque")), "Los campos personalizados deben conservarse.");
        check(restored.getStartScene().getObjects().get(0).getDirectionalWalkFrames(GameObject.Direction.LEFT)
                        .equals(java.util.Arrays.asList("5".repeat(64), "6".repeat(64))),
                "Los ciclos de caminata por dirección deben conservarse al guardar y abrir el proyecto.");
        check(restored.getStartScene().getEvents().get(0).getAction() == GameEvent.Action.ADD_VARIABLE, "Las acciones nuevas deben conservarse en el archivo del proyecto.");
        check(restored.getStartScene().getEvents().get(1).getAction() == GameEvent.Action.SAVE_GAME,
                "El bloque de guardado SRAM debe conservarse en el proyecto.");
        check(restored.getStartScene().getEvents().get(2).getAction() == GameEvent.Action.PLAY_MUSIC
                        && restored.getStartScene().getEvents().get(2).getValue().equals("120|C4:1,D4:2,R:1")
                        && restored.getStartScene().getEvents().get(3).getAction() == GameEvent.Action.PLAY_SAMPLE
                        && restored.getStartScene().getEvents().get(3).getValue().endsWith("0123456789ABCDEFEDCBA98765432100")
                        && restored.getStartScene().getEvents().get(2).getCondition() == GameEvent.Condition.FLAG_TRUE
                        && restored.getStartScene().getEvents().get(2).getConditionKey().equals("llave")
                        && restored.getStartScene().getEvents().get(4).getCondition() == GameEvent.Condition.VARIABLE_AT_LEAST
                        && restored.getStartScene().getEvents().get(4).getConditionKey().equals("experiencia")
                        && restored.getStartScene().getEvents().get(4).getConditionValue() == -5
                        && restored.getStartScene().getEvents().get(5).getAction() == GameEvent.Action.SHOW_CHOICES
                        && restored.getStartScene().getEvents().get(5).getText().equals("Mirar\nSalir")
                        && restored.getStartScene().getEvents().get(6).getAction() == GameEvent.Action.RUN_SCRIPT
                        && restored.getStartScene().getEvents().get(6).getText().contains("flag listo on")
                        && restored.getStartScene().getEvents().get(7).getAction() == GameEvent.Action.USE_ITEM
                        && restored.getStartScene().getEvents().get(7).getText().equals("salud")
                        && restored.getStartScene().getEvents().get(7).getCondition() == GameEvent.Condition.ITEM_AVAILABLE
                        && restored.getStartScene().getEvents().get(8).getAction() == GameEvent.Action.EQUIP_ITEM
                        && restored.getStartScene().getEvents().get(8).getText().equals("Mano")
                        && restored.getStartScene().getEvents().get(9).getAction() == GameEvent.Action.OPEN_EQUIPMENT
                        && restored.getStartScene().getEvents().get(10).getAction() == GameEvent.Action.SHOW_TEXT_FROM_TABLE
                        && restored.getStartScene().getEvents().get(10).getValue().equals(
                            restored.getDataTables().get(4).getId() + "|" + restored.getDataTables().get(4).getRecords().get(0).getId() + "|Texto"),
                "Las melodías, condiciones, scripts, equipo y referencias a texto sobreviven la serialización.");
        GameProject blank = GameProject.blank("Juego nuevo");
        check(blank.getTemplate() == GameProject.Template.BLANK, "Crear juego vacío debe seleccionar la plantilla vacía sin exigir elección adicional.");
        check(blank.getStartScene() != null && blank.getScenes().size() == 1 && blank.getStartScene().getObjects().isEmpty() && blank.getStartScene().getEvents().isEmpty(), "Un proyecto en blanco debe abrir una escena sin objetos ni eventos precargados.");
        check(blank.getDataTables().isEmpty(), "Un proyecto en blanco debe iniciar sin datos precargados.");
        String legacy = "{\"formatVersion\":2,\"id\":\"legacy\",\"name\":\"Legacy\",\"startSceneId\":\"s\",\"template\":\"BLANK\",\"scenes\":[{\"id\":\"s\",\"name\":\"Escena\",\"backgroundColor\":\"#000000\",\"objects\":[{\"id\":\"h\",\"name\":\"Héroe\",\"kind\":\"HERO\",\"x\":0,\"y\":0,\"width\":16,\"height\":16,\"color\":\"#FFBE4A\",\"speed\":2}],\"events\":[]}],\"dataTables\":[]}";
        check(codec.decode(legacy).getStartScene().getObjects().get(0).getSpritePixels().length() == 64,
                "Los proyectos v2 siguen abriendo con un sprite base migrado.");
        check(!codec.decode(legacy).isCModeEnabled() && codec.decode(legacy).getCSource().isEmpty(),
                "Los proyectos anteriores conservan el modo visual al migrar.");
        String legacyV3 = "{\"formatVersion\":3,\"id\":\"legacy3\",\"name\":\"Legacy 3\",\"startSceneId\":\"s3\",\"template\":\"BLANK\",\"scenes\":[{\"id\":\"s3\",\"name\":\"Escena\",\"backgroundColor\":\"#000000\",\"objects\":[{\"id\":\"h3\",\"name\":\"Héroe\",\"kind\":\"HERO\",\"x\":0,\"y\":0,\"width\":16,\"height\":16,\"color\":\"#FFBE4A\",\"speed\":2,\"spritePixels\":\"" + "C".repeat(64) + "\"}],\"events\":[]}],\"dataTables\":[]}";
        GameProject migratedV3 = codec.decode(legacyV3);
        check(migratedV3.getStartScene().getObjects().get(0).getSpritePixels().equals("C".repeat(64))
                        && migratedV3.getTiles().isEmpty()
                        && migratedV3.getStartScene().getTileAt(0, 0) == 0
                        && !migratedV3.getStartScene().getObjects().get(0).isPlatformPhysics()
                        && migratedV3.getStartScene().getObjects().get(0).getWalkFrames().isEmpty(),
                "Los proyectos v3 conservan sus sprites y reciben un mapa vacío compatible.");
        GameProject versionFourSource = GameProject.blank("Proyecto v4");
        versionFourSource.getStartScene().getObjects().add(GameObject.create(GameObject.Kind.HERO, 8, 8));
        versionFourSource.getTiles().add(GameTile.create("Piso"));
        versionFourSource.getStartScene().setTileAt(2, 3, 1);
        String versionFourJson = codec.encode(versionFourSource)
                .replace("\"formatVersion\":23", "\"formatVersion\":4")
                .replace(",\"friction\":1", "")
                .replace(",\"bounce\":0", "")
                .replace(",\"directionSprites\":{}", "")
                .replace(",\"walkFrames\":[],\"platformPhysics\":false,\"gravity\":1,\"jumpStrength\":6,\"acceleration\":1", "");
        GameProject migratedV4 = codec.decode(versionFourJson);
        check(migratedV4.getStartScene().getObjects().get(0).getWalkFrames().isEmpty()
                        && !migratedV4.getStartScene().getObjects().get(0).isPlatformPhysics()
                        && migratedV4.getStartScene().getTileAt(2, 3) == 1,
                "Los proyectos v4 conservan mapas y reciben valores base para física y animación.");
        GameProject frictionV6 = GameProject.blank("Proyecto v6");
        frictionV6.getTiles().add(GameTile.create("Hielo"));
        String versionSixJson = codec.encode(frictionV6)
                .replace("\"formatVersion\":23", "\"formatVersion\":6")
                .replace(",\"friction\":1", "")
                .replace(",\"bounce\":0", "")
                .replace(",\"directionSprites\":{}", "");
        check(codec.decode(versionSixJson).getTiles().get(0).getFriction() == 1,
                "Los proyectos v6 migran a fricción normal por defecto.");
        GameProject oldCodeProject = GameProject.blank("C de versión anterior");
        oldCodeProject.setCSource("void game_main(void) {}\n");
        String versionTenJson = codec.encode(oldCodeProject).replace("\"formatVersion\":23", "\"formatVersion\":10")
                .replace(",\"cFiles\":{}", "");
        check("void game_main(void) {}\n".equals(codec.decode(versionTenJson).getCFile("main.c")),
                "Los proyectos v10 migran su fuente única a main.c.");
        GameProject oldMaterialProject = GameProject.blank("Proyecto v11");
        oldMaterialProject.getTiles().add(GameTile.create("Suelo anterior"));
        String versionElevenJson = codec.encode(oldMaterialProject)
                .replace("\"formatVersion\":23", "\"formatVersion\":11")
                .replace(",\"bounce\":0", "");
        check(codec.decode(versionElevenJson).getTiles().get(0).getBounce() == 0,
                "Los proyectos v11 migran con rebote desactivado.");
        GameProject platformer = GameProject.create("Plataformas", GameProject.Template.PLATFORMER);
        GameProject puzzle = GameProject.create("Puzzle", GameProject.Template.PUZZLE);
        check(platformer.getStartScene().getObjects().size() == 2
                        && platformer.getStartScene().getObjects().get(0).isPlatformPhysics()
                        && !platformer.getDataTables().isEmpty(),
                "El kit de plataformas prepara un jugador con física, suelo y datos de nivel.");
        check(puzzle.getStartScene().getObjects().isEmpty() && puzzle.getDataTables().get(0).getName().equals("Piezas"), "El kit puzzle propone datos editables sin imponer personajes.");
        System.out.println("ProjectHarness: OK — plantilla, tablas y registros JSON.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
