package studio.gba.harness;

import studio.gba.core.GameProject;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.GameObject;
import studio.gba.core.GameScene;
import studio.gba.core.GameEvent;
import studio.gba.core.GameTile;
import studio.gba.core.GameDataTable;
import studio.gba.core.BattleTableAdapter;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class RomHarness {
    public static void main(String[] args) throws Exception {
        GameProject project = GameProject.blank("ROM Test");
        GameScene start = project.getStartScene();
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SHOW_TEXT, "", "", "Inicio"));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "A", "7", "", "puntos"));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SAVE_GAME, "START", "", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.PLAY_TONE, "A", "440,12", ""));
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 40, 96);
        hero.setColor("#00FF00");
        hero.setSpritePixels("C2011111" + "11111111".repeat(7));
        hero.setDirectionalSprite(GameObject.Direction.LEFT, "3".repeat(64));
        hero.addWalkFrame("2".repeat(64));
        GameObject portal = GameObject.create(GameObject.Kind.PORTAL, 0, 0);
        portal.setWidth(GameProject.SCREEN_WIDTH);
        portal.setHeight(GameProject.SCREEN_HEIGHT);
        portal.setSpritePixels("0".repeat(64));
        start.getObjects().add(hero);
        start.getObjects().add(portal);
        GameScene next = new GameScene(null, "Destino", "#123456");
        GameObject destinationHero = GameObject.create(GameObject.Kind.HERO, 20, 32);
        destinationHero.setSpritePixels("1111111111111111111111111111111111111111111111111111111111111111");
        next.getObjects().add(destinationHero);
        next.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT,
                GameEvent.Action.SHOW_TEXT, destinationHero.getId(), "", "Listo"));
        next.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.MOVE_OBJECT, "B", "-4,0", "", destinationHero.getId()));
        GameTile wall = GameTile.create("Muro");
        wall.setColor("#F26868");
        wall.setSolid(true);
        wall.setFriction(3);
        wall.setBounce(2);
        project.getTiles().add(wall);
        next.setTileAt(5, 4, 1);
        project.getScenes().add(next);
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT,
                GameEvent.Action.GO_TO_SCENE, portal.getId(), next.getId(), ""));
        GbaRomExporter exporter = new GbaRomExporter();
        byte[] rom = exporter.exportProject(project);
        List<String> issues = exporter.validate(rom);
        check(issues.isEmpty(), "La ROM generada debe pasar su autovalidación: " + issues);
        check(rom.length >= GbaRomExporter.MIN_ROM_SIZE, "La ROM debe tener sitio para el runtime y el juego completo.");
        check(read32(rom, 0) == 0xEA00002E, "El vector de entrada debe apuntar a 0x080000C0.");
        check(new String(rom, 0xAC, 4, StandardCharsets.US_ASCII).equals("GBAS"), "El identificador de homebrew debe estar en el encabezado.");
        check(read16(rom, 0x10000) == 2, "La ROM incluye las dos escenas del proyecto.");
        check(read16(rom, 0x10000 + 4) == 1, "El atlas de un tile se compila en la cabecera de datos.");
        int firstScene = 0x10000 + 8 + GbaRomExporter.MAX_TILES * 36;
        check(read16(rom, firstScene + 2) == 2, "La escena inicial incluye sus dos objetos.");
        check(read16(rom, firstScene + 4) == 1, "La transición de portal se compila.");
        check(read16(rom, firstScene + 6) == 4, "El inicio, el botón, el guardado y el tono se compilan en la escena.");
        int transition = firstScene + GbaRomExporter.TRANSITIONS_OFFSET;
        check(read16(rom, transition) == 1 && read16(rom, transition + 2) == 1,
                "El portal apunta al objeto y escena de destino correctos.");
        check((rom[firstScene + GbaRomExporter.SCENE_HEADER_SIZE + 24] & 0xFF) == 0x2C, "El sprite 4bpp se serializa con dos índices de color por byte.");
        check(read16(rom, firstScene + GbaRomExporter.SCENE_HEADER_SIZE + 8) == 0x03E0, "El color principal del sprite se puede cambiar y se compila a BGR555.");
        check(read16(rom, firstScene + GbaRomExporter.SCENE_HEADER_SIZE + 14) == 1
                        && (rom[firstScene + GbaRomExporter.SCENE_HEADER_SIZE + 56] & 0xFF) == 0x22,
                "La ROM incluye el contador y los píxeles del fotograma de caminata.");
        check((read16(rom, firstScene + GbaRomExporter.SCENE_HEADER_SIZE + 22) & 4) == 4
                        && (rom[firstScene + GbaRomExporter.SCENE_HEADER_SIZE + 120 + 32] & 0xFF) == 0x33,
                "El sprite izquierdo se guarda aparte y activa su bit direccional.");
        int destinationScene = firstScene + GbaRomExporter.SCENE_STRIDE;
        int map = GbaRomExporter.GAME_DATA_OFFSET + read32(rom, destinationScene + GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        check((rom[map + 4 * read16(rom, destinationScene + 8) + 5] & 0xFF) == 1,
                "La celda se guarda con stride compacto según el ancho real de la escena.");
        int firstMap = GbaRomExporter.GAME_DATA_OFFSET + read32(rom, firstScene + GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        check(map - firstMap == 30 * 20,
                "Los mapas de 30×20 quedan contiguos y cada escena solo ocupa sus celdas declaradas.");
        int tileFlags = read16(rom, 0x10000 + 8 + 2);
        check((tileFlags & 1) == 1 && ((tileFlags >> 1) & 7) == 3 && ((tileFlags >> 4) & 7) == 2,
                "El tile exporta colisión, fricción y fuerza de rebote.");
        check(read16(rom, destinationScene + 6) == 2, "La interacción y el evento de botón se compilan en el destino.");
        int destinationEvent = destinationScene + GbaRomExporter.EVENTS_OFFSET;
        int interactEvent = destinationEvent;
        int buttonEvent = destinationEvent + GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[interactEvent] & 0xFF) == GameEvent.Trigger.INTERACT.ordinal()
                        && (rom[interactEvent + 1] & 0xFF) == GameEvent.Action.SHOW_TEXT.ordinal()
                        && (rom[interactEvent + 3] & 0xFF) == 0,
                "La interacción de la escena destino apunta al héroe.");
        check((rom[buttonEvent] & 0xFF) == GameEvent.Trigger.BUTTON.ordinal()
                        && (rom[buttonEvent + 1] & 0xFF) == GameEvent.Action.MOVE_OBJECT.ordinal()
                        && (rom[buttonEvent + 2] & 0xFF) == 2
                        && (rom[buttonEvent + 4] & 0xFF) == 0
                        && read16(rom, buttonEvent + 8) == 0xFFFC,
                "El evento B mueve el objeto destino cuatro píxeles a la izquierda.");
        int startButtonEvent = firstScene + GbaRomExporter.EVENTS_OFFSET + GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[startButtonEvent] & 0xFF) == GameEvent.Trigger.BUTTON.ordinal()
                        && (rom[startButtonEvent + 1] & 0xFF) == GameEvent.Action.SET_VARIABLE.ordinal()
                        && read16(rom, startButtonEvent + 8) == 7
                        && read32(rom, startButtonEvent + 12) != 0,
                "El evento de botón compila una variable numérica con clave estable.");
        int saveEvent = startButtonEvent + GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[saveEvent] & 0xFF) == GameEvent.Trigger.BUTTON.ordinal()
                        && (rom[saveEvent + 1] & 0xFF) == GameEvent.Action.SAVE_GAME.ordinal()
                        && (rom[saveEvent + 2] & 0xFF) == (1 << 3),
                "El evento START de guardado se serializa para el runtime SRAM.");
        int toneEvent = saveEvent + GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[toneEvent + 1] & 0xFF) == GameEvent.Action.PLAY_TONE.ordinal()
                        && read16(rom, toneEvent + 8) == 1751
                        && read16(rom, toneEvent + 10) == 12,
                "El efecto de 440 Hz se convierte al registro de frecuencia y duración GBA.");
        check((rom[0x04] & 0xFF) == 0x24 && (rom[0x05] & 0xFF) == 0xFF,
                "El encabezado lleva el logo GBA requerido.");
        check(rom[0xC0] != 0 || rom[0xC1] != 0, "La ROM incluye el runtime ARM7TDMI compilado.");
        if (args.length > 0) Files.write(Path.of(args[0]), rom);
        if (args.length > 1) Files.write(Path.of(args[1]), physicsRom(exporter));
        if (args.length > 2) Files.write(Path.of(args[2]), saveRom(exporter));
        if (args.length > 3) Files.write(Path.of(args[3]), audioRom(exporter));
        if (args.length > 4) Files.write(Path.of(args[4]), systemsRom(exporter));
        if (args.length > 5) Files.write(Path.of(args[5]), bounceRom(exporter));
        if (args.length > 6) Files.write(Path.of(args[6]), boundaryRom(exporter));
        if (args.length > 7) Files.write(Path.of(args[7]), collisionRom(exporter));
        if (args.length > 8) Files.write(Path.of(args[8]), largeMapRom(exporter));
        if (args.length > 9) Files.write(Path.of(args[9]), tableBattleRom(exporter));

        byte[] broken = rom.clone();
        broken[0xBD] ^= 1;
        check(!exporter.validate(broken).isEmpty(), "La suma de comprobación alterada debe detectarse.");
        System.out.println("RomHarness: OK — encabezado GBA, runtime, tiles, 2 escenas, portal y eventos compilados.");
    }

    private static int read32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16) | ((bytes[offset + 3] & 0xFF) << 24);
    }
    private static int read16(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }
    private static byte[] physicsRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Physics Test");
        GameScene scene = project.getStartScene();
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 40, 16);
        hero.setSpeed(4);
        hero.setPlatformPhysics(true);
        hero.setGravity(1);
        hero.setJumpStrength(6);
        hero.setAcceleration(1);
        hero.setSpritePixels("1".repeat(64));
        hero.setDirectionalSprite(GameObject.Direction.LEFT, "3".repeat(64));
        hero.addDirectionalWalkFrame(GameObject.Direction.LEFT, "4".repeat(64));
        hero.addDirectionalWalkFrame(GameObject.Direction.LEFT, "5".repeat(64));
        hero.addWalkFrame("2".repeat(64));
        hero.addWalkFrame("3".repeat(64));
        GameObject floor = GameObject.create(GameObject.Kind.PLATFORM, 0, 64);
        floor.setWidth(GameProject.SCREEN_WIDTH);
        floor.setHeight(8);
        scene.getObjects().add(hero);
        scene.getObjects().add(floor);
        GameTile sticky = GameTile.create("Suelo rugoso");
        sticky.setFriction(4);
        project.getTiles().add(sticky);
        for (int column = 0; column < GameScene.TILE_MAP_WIDTH; column++) scene.setTileAt(column, 8, 1);
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de física y animación debe validar.");
        int sceneBase = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET;
        int objectBase = sceneBase + GbaRomExporter.SCENE_HEADER_SIZE;
        int animationOffset = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET
                + GbaRomExporter.SCENE_STRIDE + GameScene.TILE_MAP_CELLS;
        check((read16(rom, objectBase + 22) & (1 << 5)) != 0
                        && (rom[animationOffset + 64] & 0xFF) == 0x44
                        && (rom[animationOffset + 96] & 0xFF) == 0x55,
                "Los fotogramas propios de la izquierda deben usar un registro adicional de ROM (flags="
                        + Integer.toHexString(read16(rom, objectBase + 22)) + " off=" + animationOffset + " bytes="
                        + Integer.toHexString(rom[animationOffset + 64] & 0xFF) + "/"
                        + Integer.toHexString(rom[animationOffset + 96] & 0xFF) + ").");
        return rom;
    }
    private static byte[] bounceRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Bounce Test");
        GameScene scene = project.getStartScene();
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 40, 16);
        hero.setSpeed(4);
        hero.setPlatformPhysics(true);
        hero.setGravity(1);
        hero.setJumpStrength(6);
        hero.setSpritePixels("1".repeat(64));
        scene.getObjects().add(hero);
        GameTile trampoline = GameTile.create("Trampolín");
        trampoline.setSolid(true);
        trampoline.setBounce(4);
        project.getTiles().add(trampoline);
        for (int column = 0; column < GameScene.TILE_MAP_WIDTH; column++) scene.setTileAt(column, 8, 1);
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM del material rebotador debe validar.");
        check(((read16(rom, 0x10000 + 8 + 2) >> 4) & 7) == 4,
                "La fuerza máxima de rebote se serializa en el tile de la ROM.");
        return rom;
    }

    private static byte[] boundaryRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Screen Boundaries Test");
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 40, 70);
        hero.setSpeed(4);
        hero.setSpritePixels("1".repeat(64));
        project.getStartScene().getObjects().add(hero);
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de límites de pantalla debe validar.");
        return rom;
    }

    private static byte[] largeMapRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Large Map Camera Test");
        GameScene scene = project.getStartScene();
        scene.setMapSize(240, 160);
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 8, 72);
        hero.setName("Hero");
        hero.setSpeed(8);
        hero.setSpritePixels("1".repeat(64));
        scene.getObjects().add(hero);
        GameObject crate = GameObject.create(GameObject.Kind.DECORATION, 0, 0);
        crate.setName("Caja");
        crate.setColor("#FF0000");
        crate.setSpritePixels("C".repeat(64));
        scene.getObjects().add(crate);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.RUN_SCRIPT, "A", "", "setpos Hero 1200 700\nspawn Caja 1224 700"));
        GameTile landmark = GameTile.create("Punto de referencia");
        landmark.setColor("#FF0000");
        landmark.setSpritePixels("C".repeat(64));
        landmark.setSolid(false);
        project.getTiles().add(landmark);
        scene.setTileAt(230, 150, 1);
        scene.setTileAt(239, 159, 1);
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de mundo grande debe pasar su autovalidación.");
        int sceneBase = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET;
        int mapBase = GbaRomExporter.GAME_DATA_OFFSET + read32(rom, sceneBase + GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        check(read16(rom, sceneBase + 8) == 240 && read16(rom, sceneBase + 10) == 160,
                "El encabezado de escena exporta el tamaño real del mapa 240×160.");
        check((rom[mapBase + 159 * 240 + 239] & 0xFF) == 1,
                "La ROM coloca el tile del borde del mapa 240×160 con filas compactas.");
        check(rom.length == GbaRomExporter.MIN_ROM_SIZE,
                "Un proyecto de una escena conserva una ROM mínima aunque su mapa use el tamaño máximo.");
        return rom;
    }

    private static byte[] collisionRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Platform Collision Test");
        GameScene ceiling = project.getStartScene();
        GameObject ceilingHero = GameObject.create(GameObject.Kind.HERO, 24, 128);
        ceilingHero.setSpeed(4);
        ceilingHero.setPlatformPhysics(true);
        ceilingHero.setGravity(1);
        ceilingHero.setJumpStrength(6);
        ceilingHero.setSpritePixels("1".repeat(64));
        ceiling.getObjects().add(ceilingHero);
        GameObject floor = GameObject.create(GameObject.Kind.PLATFORM, 0, 144);
        floor.setWidth(GameProject.SCREEN_WIDTH);
        floor.setHeight(8);
        ceiling.getObjects().add(floor);
        GameTile roof = GameTile.create("Techo sólido");
        roof.setSpritePixels("2".repeat(64));
        project.getTiles().add(roof);
        ceiling.setTileAt(3, 14, 1);

        GameScene justTouch = new GameScene(null, "JustTouch", "#182036");
        GameObject exactHero = GameObject.create(GameObject.Kind.HERO, 64, 40);
        exactHero.setPlatformPhysics(true);
        exactHero.setGravity(1);
        exactHero.setSpritePixels("1".repeat(64));
        justTouch.getObjects().add(exactHero);
        GameObject edgePlatform = GameObject.create(GameObject.Kind.PLATFORM, 80, 96);
        edgePlatform.setWidth(32);
        edgePlatform.setHeight(8);
        justTouch.getObjects().add(edgePlatform);
        GameObject lowerFloor = GameObject.create(GameObject.Kind.PLATFORM, 0, 144);
        lowerFloor.setWidth(GameProject.SCREEN_WIDTH);
        lowerFloor.setHeight(8);
        justTouch.getObjects().add(lowerFloor);
        justTouch.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.GO_TO_SCENE, "B", "OVERLAP_ID", ""));
        ceiling.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.GO_TO_SCENE, "B", "JUST_TOUCH_ID", ""));

        GameScene overlap = new GameScene(null, "Overlap", "#182036");
        GameObject overlapHero = GameObject.create(GameObject.Kind.HERO, 65, 40);
        overlapHero.setPlatformPhysics(true);
        overlapHero.setGravity(1);
        overlapHero.setSpritePixels("1".repeat(64));
        overlap.getObjects().add(overlapHero);
        GameObject overlapPlatform = GameObject.create(GameObject.Kind.PLATFORM, 80, 96);
        overlapPlatform.setWidth(32);
        overlapPlatform.setHeight(8);
        overlap.getObjects().add(overlapPlatform);
        GameObject overlapFloor = GameObject.create(GameObject.Kind.PLATFORM, 0, 144);
        overlapFloor.setWidth(GameProject.SCREEN_WIDTH);
        overlapFloor.setHeight(8);
        overlap.getObjects().add(overlapFloor);
        justTouch.getEvents().get(0).setValue(overlap.getId());
        ceiling.getEvents().get(0).setValue(justTouch.getId());
        project.getScenes().add(justTouch);
        project.getScenes().add(overlap);

        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de colisiones de plataformas debe validar.");
        return rom;
    }

    private static byte[] saveRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("SRAM Test");
        GameScene first = project.getStartScene();
        GameObject firstHero = GameObject.create(GameObject.Kind.HERO, 40, 40);
        firstHero.setSpeed(2);
        firstHero.setSpritePixels("1".repeat(64));
        first.getObjects().add(firstHero);
        first.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.ADD_VARIABLE, "A", "1", "", "monedas"));
        first.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SAVE_GAME, "A", "", ""));
        GameScene second = new GameScene(null, "Continuación", "#146B55");
        GameObject secondHero = GameObject.create(GameObject.Kind.HERO, 80, 40);
        secondHero.setSpritePixels("1".repeat(64));
        second.getObjects().add(secondHero);
        second.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SAVE_GAME, "", "", ""));
        second.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.ADD_VARIABLE, "A", "1", "", "monedas"));
        second.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SAVE_GAME, "A", "", ""));
        first.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.GO_TO_SCENE, "B", second.getId(), ""));
        project.getScenes().add(second);
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM SRAM debe pasar su autovalidación.");
        return rom;
    }
    private static byte[] audioRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Audio Test");
        check(GbaRomExporter.supportsMusicSequence("60|C3:4,Bb4:1,R:1"), "El exportador debe aceptar notas y silencios musicales válidos.");
        check(!GbaRomExporter.supportsMusicSequence("40|C4:1"), "El exportador debe rechazar un tempo no soportado.");
        check(GbaRomExporter.supportsSample("440,8,0123456789ABCDEFEDCBA98765432100"), "El exportador debe aceptar una muestra de 32 pasos.");
        check(!GbaRomExporter.supportsSample("440,8,xyz"), "El exportador debe rechazar muestras truncadas o no hexadecimales.");
        GameScene scene = project.getStartScene();
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "1", "", "musica_activa"));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.PLAY_MUSIC, "", "240|C4:1,D4:1,E4:1", "", "1,0"));
        GameEvent conditionalTrack = new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.PLAY_MUSIC, "", "240|G4:1,A4:1,B4:1", "", "2,1");
        conditionalTrack.setCondition(GameEvent.Condition.VARIABLE_EQUALS, "musica_activa", 1);
        scene.getEvents().add(conditionalTrack);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.PLAY_TONE, "A", "440,15", ""));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.PLAY_SAMPLE, "B", "440,12,0123456789ABCDEFEDCBA98765432100", ""));
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de audio debe pasar su autovalidación.");
        int eventOffset = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET
                + GbaRomExporter.EVENTS_OFFSET;
        int firstTrackOffset = eventOffset + GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[firstTrackOffset + 1] & 0xFF) == GameEvent.Action.PLAY_MUSIC.ordinal()
                        && read16(rom, firstTrackOffset + 8) == 3 && read16(rom, firstTrackOffset + 10) == 240
                        && read16(rom, firstTrackOffset + 16) > 0 && (rom[firstTrackOffset + 18] & 0xFF) == 15,
                "La melodía debe exportar cantidad, tempo, frecuencia y duración de notas.");
        int secondTrackOffset = eventOffset + 2 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[secondTrackOffset + 1] & 0xFF) == GameEvent.Action.PLAY_MUSIC.ordinal()
                        && (read16(rom, secondTrackOffset + 6) & 0x0300) == 0x0300
                        && (read16(rom, secondTrackOffset + 6) & 0xFF) == GameEvent.Condition.VARIABLE_EQUALS.ordinal()
                        && read16(rom, secondTrackOffset + 16) == 1
                        && read16(rom, secondTrackOffset + 18) > 0,
                "La segunda pista compila en canal 2 con repetición y condición numérica.");
        int sampleOffset = eventOffset + 4 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[sampleOffset + 1] & 0xFF) == GameEvent.Action.PLAY_SAMPLE.ordinal()
                        && read16(rom, sampleOffset + 8) == 1751 && read16(rom, sampleOffset + 10) == 12
                        && (rom[sampleOffset + 16] & 0xFF) == 0x10,
                "La muestra debe exportar frecuencia, duración y forma de onda compactada.");
        return rom;
    }

    private static byte[] systemsRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Systems Test");
        GameScene scene = project.getStartScene();
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 40, 40);
        hero.setName("Jugador");
        scene.getObjects().add(hero);
        GameObject loot = GameObject.create(GameObject.Kind.ITEM, 180, 100);
        loot.setName("Loot");
        scene.getObjects().add(loot);
        GameDataTable itemCatalog = new GameDataTable(null, "Objetos", Arrays.asList("Nombre", "Efecto", "Variable", "Ranura"));
        GameDataTable.Record potion = itemCatalog.addRecord();
        potion.put("Nombre", "Potion"); potion.put("Efecto", "20"); potion.put("Variable", "salud");
        GameDataTable.Record sword = itemCatalog.addRecord();
        sword.put("Nombre", "Sword"); sword.put("Ranura", "Arma");
        project.getDataTables().add(itemCatalog);
        GameDataTable dialogs = new GameDataTable(null, "Dialogs", Arrays.asList("Name", "Text"));
        GameDataTable.Record welcome = dialogs.addRecord();
        welcome.put("Name", "Welcome"); welcome.put("Text", "GBA RULES");
        project.getDataTables().add(dialogs);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "1", "", "gate"));
        GameEvent skipped = new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "99", "", "should_skip");
        skipped.setCondition(GameEvent.Condition.VARIABLE_ZERO, "gate");
        scene.getEvents().add(skipped);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));
        GameEvent guarded = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "A", "7", "", "confirmed");
        guarded.setCondition(GameEvent.Condition.FLAG_TRUE, "gate");
        scene.getEvents().add(guarded);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.GIVE_ITEM, "A", "2", "", "Potion"));
        GameEvent usePotion = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.USE_ITEM, "UP", "", "", "Potion");
        usePotion.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Potion");
        scene.getEvents().add(usePotion);
        GameDataTable table = new GameDataTable(null, "Moves", Arrays.asList("Name", "Power"));
        GameDataTable.Record record = table.addRecord();
        record.put("Name", "Spark"); record.put("Power", "22");
        project.getDataTables().add(table);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE_FROM_TABLE, "A", table.getId() + "|" + record.getId() + "|Power", "", "power"));
        GameEvent threshold = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "A", "1", "", "strong");
        threshold.setCondition(GameEvent.Condition.VARIABLE_GREATER, "power", 20);
        scene.getEvents().add(threshold);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.OPEN_INVENTORY, "SELECT", "", ""));
        GameEvent battle = new GameEvent(null, GameEvent.Trigger.INTERACT,
                GameEvent.Action.START_BATTLE, hero.getId(), "8,4,1", "", "Rival");
        battle.setCondition(GameEvent.Condition.VARIABLE_ZERO, "no_battle");
        scene.getEvents().add(battle);
        GameEvent choices = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SHOW_CHOICES, "B", "Elige", "Seguir\nSalir", "selection");
        choices.setCondition(GameEvent.Condition.VARIABLE_GREATER, "power", 20);
        scene.getEvents().add(choices);
        GameEvent selectedBranch = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "B", "1", "", "menu_follow");
        selectedBranch.setCondition(GameEvent.Condition.VARIABLE_EQUALS, "selection", 2);
        scene.getEvents().add(selectedBranch);
        GameEvent script = new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT, "DOWN", "",
                "set gold 0\nlabel retry\nadd gold 4\nif gold < 8 jump retry\nmul gold 2\ndiv gold 4\nflag scripted on\ngive \"Potion +\" 2\nmove Jugador 6 0\nsetpos Jugador 50 60\nflag no_battle on\nspawn Loot 100 70\nspawn Loot 120 70\nremove Loot\nsetpos Jugador 100 70");
        script.setCondition(GameEvent.Condition.VARIABLE_GREATER, "power", 20);
        scene.getEvents().add(script);
        GameEvent scriptBranch = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "DOWN", "1", "", "script_follow");
        scriptBranch.setCondition(GameEvent.Condition.VARIABLE_EQUALS, "gold", 4);
        scene.getEvents().add(scriptBranch);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SET_VARIABLE,
                "DOWN", "1", "", "down_probe"));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT,
                "START", "", "scene \"Destino\""));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.SET_VARIABLE,
                loot.getId(), "1", "", "clone_interacted"));
        StringBuilder longScriptSource = new StringBuilder("set long_count 0\nif long_count == 0 jump long_loop\n");
        for (int i = 0; i < 35; i++) longScriptSource.append("add filler 0\n");
        longScriptSource.append("label long_loop\nadd long_count 1\nif long_count < 80 jump long_loop\nset long_done 1\n");
        for (int i = 0; i < 40; i++) longScriptSource.append("set wide").append(String.format("%02d", i)).append(' ').append(i).append('\n');
        longScriptSource.append("give \"Long Relic\" 1\n");
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT,
                "RIGHT", "", longScriptSource.toString()));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.GIVE_ITEM, "A", "1", "", "Sword"));
        GameEvent equipSword = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.EQUIP_ITEM, "LEFT", "", "", "Sword");
        equipSword.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Sword");
        scene.getEvents().add(equipSword);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.OPEN_EQUIPMENT, "B", "", ""));
        GameScene scriptDestination = new GameScene("script-destination", "Destino", "#253344");
        scriptDestination.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "1", "", "script_scene_entered"));
        scriptDestination.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SHOW_TEXT_FROM_TABLE, "",
                dialogs.getId() + "|" + welcome.getId() + "|Text", ""));
        project.getScenes().add(scriptDestination);
        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de sistemas debe incluir scripts, condiciones, tabla, combate y autosave.");
        int sceneHeader = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET;
        int eventOffset = sceneHeader + GbaRomExporter.EVENTS_OFFSET;
        check(read16(rom, sceneHeader + 6) == 21, "La escena de sistemas compila sus veintiún eventos.");
        check((rom[eventOffset + GbaRomExporter.EVENT_DATA_SIZE + 6] & 0xFF) == GameEvent.Condition.VARIABLE_ZERO.ordinal()
                        && read32(rom, eventOffset + GbaRomExporter.EVENT_DATA_SIZE + 12) != 0,
                "La condición se almacena en el evento sin perder su clave.");
        int useItemEvent = eventOffset + 5 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[useItemEvent + 1] & 0xFF) == GameEvent.Action.USE_ITEM.ordinal()
                        && (rom[useItemEvent + 6] & 0xFF) == GameEvent.Condition.ITEM_AVAILABLE.ordinal()
                        && read16(rom, useItemEvent + 8) == 20 && read32(rom, useItemEvent + 16) != 0
                        && read32(rom, useItemEvent + 20) != 0 && (rom[useItemEvent + 24] & 0xFF) == 'P',
                "Usar objeto compila el hash del objeto, su efecto y la variable destino.");
        int equipEvent = eventOffset + 19 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[equipEvent + 1] & 0xFF) == GameEvent.Action.EQUIP_ITEM.ordinal()
                        && (rom[equipEvent + 6] & 0xFF) == GameEvent.Condition.ITEM_AVAILABLE.ordinal()
                        && read32(rom, equipEvent + 16) != 0 && read32(rom, equipEvent + 20) != 0
                        && (rom[equipEvent + 24] & 0xFF) == 'A' && rom[equipEvent + 29] == 'S',
                "Equipar serializa objeto, ranura, etiquetas legibles y condición de disponibilidad.");
        int openEquipmentEvent = eventOffset + 20 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[openEquipmentEvent + 1] & 0xFF) == GameEvent.Action.OPEN_EQUIPMENT.ordinal(),
                "Abrir equipo se exporta como acción propia de la ROM.");
        int tableTextEvent = eventOffset + GbaRomExporter.SCENE_STRIDE + GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[tableTextEvent + 1] & 0xFF) == GameEvent.Action.SHOW_TEXT.ordinal()
                        && (rom[tableTextEvent + 2] & 0xFF) == 0
                        && new String(rom, tableTextEvent + 16, 9, java.nio.charset.StandardCharsets.US_ASCII).equals("GBA RULES"),
                "El diálogo de tabla se resuelve y compila como texto visible dentro de la ROM.");
        int tableEvent = eventOffset + 6 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[tableEvent + 1] & 0xFF) == GameEvent.Action.SET_VARIABLE.ordinal()
                        && read16(rom, tableEvent + 8) == 22,
                "Leer dato compila el número de tabla como una acción de variable ejecutable.");
        int compareEvent = eventOffset + 7 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[compareEvent + 1] & 0xFF) == GameEvent.Action.SET_VARIABLE.ordinal()
                        && (rom[compareEvent + 6] & 0xFF) == GameEvent.Condition.VARIABLE_GREATER.ordinal()
                        && read16(rom, compareEvent + 16) == 20
                        && read32(rom, compareEvent + 18) != 0,
                "La comparación compila el límite firmado y conserva la clave de la acción.");
        int battleEvent = eventOffset + 9 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[battleEvent + 1] & 0xFF) == GameEvent.Action.START_BATTLE.ordinal()
                        && read16(rom, battleEvent + 8) == 8 && read16(rom, battleEvent + 10) == 4
                        && (rom[battleEvent + 4] & 0xFF) == 1,
                "El combate compila PS, daño propio y contraataque.");
        int choicesEvent = eventOffset + 10 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[choicesEvent + 1] & 0xFF) == GameEvent.Action.SHOW_CHOICES.ordinal()
                        && read16(rom, choicesEvent + 8) == 2
                        && (rom[choicesEvent + 6] & 0xFF) == GameEvent.Condition.VARIABLE_GREATER.ordinal()
                        && read16(rom, choicesEvent + 16) == 20
                        && (rom[choicesEvent + 22] & 0xFF) == 'E' && rom[choicesEvent + 27] == 0
                        && (rom[choicesEvent + 28] & 0xFF) == 'S' && read32(rom, choicesEvent + 12) != 0,
                "El menú compila pregunta, opciones separadas y variable de selección.");
        int scriptEvent = eventOffset + 12 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[scriptEvent + 1] & 0xFF) == GameEvent.Action.RUN_SCRIPT.ordinal()
                        && read16(rom, scriptEvent + 8) == 14
                        && (rom[scriptEvent + 6] & 0xFF) == GameEvent.Condition.VARIABLE_GREATER.ordinal()
                        && (rom[scriptEvent + 18] & 0xFF) == 1
                        && (rom[scriptEvent + 34] & 0xFF) == 11
                        && (rom[scriptEvent + 35] & 0xFF) == 11
                        && (rom[scriptEvent + 74] & 0xFF) == 12 && (rom[scriptEvent + 75] & 0xFF) == 0
                        && (rom[scriptEvent + 82] & 0xFF) == 13 && (rom[scriptEvent + 83] & 0xFF) == 0
                        && (rom[scriptEvent + 90] & 0xFF) == 6
                        && (rom[scriptEvent + 98] & 0xFF) == 14 && (rom[scriptEvent + 99] & 0xFF) == 1
                        && (rom[scriptEvent + 104] & 0xFF) == 70 && (rom[scriptEvent + 105] & 0xFF) == 100
                        && (rom[scriptEvent + 106] & 0xFF) == 14 && (rom[scriptEvent + 107] & 0xFF) == 1
                        && (rom[scriptEvent + 112] & 0xFF) == 70 && (rom[scriptEvent + 113] & 0xFF) == 120
                        && (rom[scriptEvent + 114] & 0xFF) == 15 && (rom[scriptEvent + 115] & 0xFF) == 1
                        && (rom[scriptEvent + 122] & 0xFF) == 13 && (rom[scriptEvent + 123] & 0xFF) == 0
                        && (rom[scriptEvent + 128] & 0xFF) == 70 && (rom[scriptEvent + 129] & 0xFF) == 100
                        && (rom[scriptEvent + 130] & 0xFF) == 'P' && (rom[scriptEvent + 138] & 0xFF) == 0,
                "El script compila coordenadas dinámicas, plantillas, condiciones y nombres de inventario.");
        int longScriptEvent = eventOffset + 17 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[longScriptEvent + 1] & 0xFF) == GameEvent.Action.RUN_SCRIPT.ordinal()
                        && read16(rom, longScriptEvent + 8) == 81
                        && (rom[longScriptEvent + 24] & 0xFF) == 16 && (rom[longScriptEvent + 25] & 0xFF) == 37
                        && (rom[longScriptEvent + 320] & 0xFF) == 19 && (rom[longScriptEvent + 321] & 0xFF) == 37,
                "La ROM almacena bloques de más de 32 instrucciones y saltos condicionales largos.");
        int sceneChangeEvent = eventOffset + 15 * GbaRomExporter.EVENT_DATA_SIZE;
        check((rom[sceneChangeEvent + 1] & 0xFF) == GameEvent.Action.RUN_SCRIPT.ordinal()
                        && (rom[sceneChangeEvent + 16] & 0xFF) == 9
                        && (rom[sceneChangeEvent + 17] & 0xFF) == 1,
                "El bytecode resuelve un cambio de escena por nombre a su índice de ROM.");
        return rom;
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    private static byte[] tableBattleRom(GbaRomExporter exporter) {
        GameProject project = GameProject.blank("Table Battle Test");
        GameScene scene = project.getStartScene();
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 48, 48);
        hero.setName("Jugador");
        scene.getObjects().add(hero);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));

        GameDataTable table = new GameDataTable("battle-table", "Unidad", Arrays.asList(
                "Designación", "Facción", "Carga", "Potencia", "Blindaje", "Agilidad", "IA"));
        table.getRecords().addAll(Arrays.asList(
                battleRow("unit-player-1", "Astra", "Alba", "40", "40", "8", "5", "ATTACK"),
                battleRow("unit-player-2", "Médica", "Alba", "40", "20", "8", "4", "HEAL"),
                battleRow("unit-rival-1", "Drone1", "Niebla", "40", "10", "8", "3", "ATTACK"),
                battleRow("unit-rival-2", "Drone2", "Niebla", "40", "10", "8", "2", "ATTACK")));
        project.getDataTables().add(table);
        String profile = BattleTableAdapter.encodeRomProfileValue(table,
                "Designación", "Facción", "Carga", "Potencia", "Blindaje", "Agilidad", "IA");
        GameEvent encounter = new GameEvent(null, GameEvent.Trigger.INTERACT,
                GameEvent.Action.START_BATTLE, hero.getId(), profile, "", table.getId());
        scene.getEvents().add(encounter);

        byte[] rom = exporter.exportProject(project);
        check(exporter.validate(rom).isEmpty(), "La ROM de combate por tabla debe pasar su autovalidación.");
        encounter.setTrigger(GameEvent.Trigger.ON_START);
        check(exporter.getExportWarnings(project).stream().anyMatch(warning -> warning.contains("disparador «Interactuar»")),
                "Exportar debe explicar cómo corregir un combate enlazado al disparador equivocado.");
        encounter.setTrigger(GameEvent.Trigger.INTERACT);
        int sceneBase = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET;
        int eventBase = sceneBase + GbaRomExporter.EVENTS_OFFSET;
        int battle = eventBase + GbaRomExporter.EVENT_DATA_SIZE;
        int payload = battle + 16;
        check(read16(rom, battle + 8) == GbaRomExporter.BATTLE_PROFILE_MARKER
                        && read16(rom, battle + 10) == 4,
                "El evento guarda el marcador del perfil y el número de participantes.");
        check((rom[payload] & 0xFF) == 0xB7 && (rom[payload + 1] & 0xFF) == 1
                        && (rom[payload + 2] & 0xFF) == 4 && (rom[payload + 3] & 0xFF) == 2
                        && (rom[payload + 4] & 0xFF) == 0,
                "La ROM incluye la cabecera de versión, equipos y equipo controlado.");
        check((rom[payload + 5] & 0xFF) == 0 && (rom[payload + 6] & 0xFF) == 40
                        && (rom[payload + 10] & 0xFF) == 0 && read32(rom, payload + 11) != 0
                        && new String(rom, payload + 15, 5, StandardCharsets.US_ASCII).equals("ASTRA"),
                "La fila de la tabla compila equipo, atributos, hash de vitalidad y nombre.");
        int medicAction = payload + 5 + 30 + 5;
        check((rom[medicAction] & 0xFF) == 1,
                "La acción predeterminada de cada fila llega a la ROM.");
        return rom;
    }

    private static GameDataTable.Record battleRow(String id, String name, String team,
            String hp, String attack, String defense, String speed, String action) {
        GameDataTable.Record record = new GameDataTable.Record(id, null);
        record.put("Designación", name); record.put("Facción", team); record.put("Carga", hp);
        record.put("Potencia", attack); record.put("Blindaje", defense); record.put("Agilidad", speed);
        record.put("IA", action);
        return record;
    }
}
