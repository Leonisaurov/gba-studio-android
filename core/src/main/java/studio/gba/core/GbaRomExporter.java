package studio.gba.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Compila las escenas editables en una ROM GBA con runtime ARM7TDMI. */
public final class GbaRomExporter {
    public static final int HEADER_SIZE = 0xC0;
    public static final int MIN_ROM_SIZE = 4 * 1024 * 1024;
    public static final int GAME_DATA_OFFSET = 0x10000;
    public static final int MAX_SCENES = 64;
    public static final int MAX_OBJECTS = 128;
    public static final int MAX_TRANSITIONS = 64;
    public static final int MAX_EVENTS = 32;
    public static final int MAX_TILES = GameProject.MAX_TILES;
    public static final int MAX_MUSIC_NOTES = 21;
    public static final int BATTLE_PROFILE_MARKER = 0x7D01;
    public static final int BATTLE_PROFILE_MAX_ACTORS = BattleTableAdapter.MAX_ROM_COMBATANTS;
    public static final int SCENE_HEADER_SIZE = 16;
    public static final int MAP_DATA_OFFSET_FIELD = 12;
    static final int OBJECT_SIZE = 216;
    static final int TRANSITION_SIZE = 4;
    private static final int TILE_DATA_SIZE = 36;
    private static final int DIRECTION_ANIMATION_RECORD_SIZE = 3 * GameObject.MAX_WALK_FRAMES * 32;
    public static final int EVENT_DATA_SIZE = 1040;
    public static final int SCENE_STRIDE = SCENE_HEADER_SIZE
            + MAX_OBJECTS * OBJECT_SIZE + MAX_TRANSITIONS * TRANSITION_SIZE + MAX_EVENTS * EVENT_DATA_SIZE;
    public static final int TRANSITIONS_OFFSET = SCENE_HEADER_SIZE + MAX_OBJECTS * OBJECT_SIZE;
    public static final int EVENTS_OFFSET = TRANSITIONS_OFFSET + MAX_TRANSITIONS * TRANSITION_SIZE;
    public static final int SCENES_OFFSET = 8 + MAX_TILES * TILE_DATA_SIZE;
    private static final byte[] NINTENDO_LOGO = hex(
            "24 FF AE 51 69 9A A2 21 3D 84 82 0A 84 E4 09 AD " +
            "11 24 8B 98 C0 81 7F 21 A3 52 BE 19 93 09 CE 20 " +
            "10 46 4A 4A F8 27 31 EC 58 C7 E8 33 82 E3 CE BF " +
            "85 F4 DF 94 CE 4B 09 C1 94 56 8A C0 13 72 A7 FC " +
            "9F 84 4D 73 A3 CA 9A 61 58 97 A3 27 FC 03 98 76 " +
            "23 1D C7 61 03 04 AE 56 BF 38 84 00 40 A7 0E FD " +
            "FF 52 FE 03 6F 95 30 F1 97 FB C0 85 60 D6 80 25 " +
            "A9 63 BE 03 01 4E 38 E2 F9 A2 34 FF BB 3E 03 44 " +
            "78 00 90 CB 88 11 3A 94 65 C0 7C 63 87 F0 3C AF " +
            "D6 25 E4 8B 38 0A AC 72 21 D4 F8 07");
    private static volatile byte[] engine;

    /** Exporta el proyecto entero, con su escena inicial y sus transiciones entre escenas. */
    public byte[] exportProject(GameProject project) {
        if (project == null) throw new IllegalArgumentException("Selecciona un proyecto.");
        GameScene start = project.getStartScene();
        if (start == null) throw new IllegalArgumentException("Selecciona una escena inicial válida.");
        validateProject(project);
        return buildRom(project, project.getScenes(), start);
    }

    /** Exporta una única escena como juego independiente. */
    public byte[] exportScene(GameProject project, GameScene scene) {
        if (project == null || scene == null) throw new IllegalArgumentException("Selecciona un proyecto y una escena.");
        validateProject(project);
        GameProject oneScene = new GameProject(project.getId(), project.getName(), scene.getId(), project.getTemplate());
        oneScene.getScenes().add(scene);
        oneScene.getTiles().addAll(project.getTiles());
        return buildRom(oneScene, oneScene.getScenes(), scene);
    }

    /** Acciones que el runtime GBA aún no convierte en comportamiento de juego. */
    public List<String> getExportWarnings(GameProject project) {
        List<String> warnings = new ArrayList<>();
        if (project == null) return warnings;
        if (!project.getDataTables().isEmpty()) {
            warnings.add("La ROM compila los campos numéricos usados con «Leer dato», los textos enlazados a eventos y las filas de encuentros vinculados; el resto de los datos permanece solo en el proyecto.");
        }
        boolean hasVolatileState = false;
        boolean hasSaveEvent = false;
        for (GameScene scene : project.getScenes()) {
            int heroCount = 0;
            for (GameObject object : scene.getObjects()) {
                if (object.getKind() == GameObject.Kind.HERO) heroCount++;
                if (!object.getDirectionalSprites().isEmpty() && !object.getWalkFrames().isEmpty()) {
                    warnings.add("«" + object.getName() + "» usa sprites direccionales estáticos; los fotogramas compartidos de caminata solo se aplican a direcciones sin dibujo personalizado.");
                }
            }
            if (heroCount > 1) warnings.add("En «" + scene.getName() + "» solo se mueve el primer objeto de tipo Héroe.");
            for (GameEvent event : scene.getEvents()) {
                if (event.getAction() == GameEvent.Action.SET_FLAG || event.getAction() == GameEvent.Action.TOGGLE_FLAG
                        || event.getAction() == GameEvent.Action.SET_VARIABLE || event.getAction() == GameEvent.Action.ADD_VARIABLE
                        || event.getAction() == GameEvent.Action.GIVE_ITEM || event.getAction() == GameEvent.Action.ADD_CREATURE
                        || event.getAction() == GameEvent.Action.SHOW_CHOICES || event.getAction() == GameEvent.Action.START_BATTLE) {
                    hasVolatileState = true;
                }
                if (event.getAction() == GameEvent.Action.SAVE_GAME
                        || event.getAction() == GameEvent.Action.ENABLE_AUTOSAVE) hasSaveEvent = true;
                if (event.getAction() == GameEvent.Action.SHOW_CHOICES
                        && !isRuntimeEventSupported(scene, project, event)) {
                    warnings.add("El menú de «" + scene.getName() + "» necesita un botón, una variable de resultado, una pregunta y de 2 a 3 opciones que quepan en la pantalla GBA.");
                    break;
                }
                if (event.getAction() == GameEvent.Action.RUN_SCRIPT
                        && !isRuntimeEventSupported(scene, project, event)) {
                    warnings.add("El script de «" + scene.getName() + "» tiene una escena destino inválida o no cabe en el bloque GBA.");
                    break;
                }
                if (event.getAction() == GameEvent.Action.START_BATTLE
                        && BattleTableAdapter.isRomProfileValue(event.getValue())
                        && !isRuntimeEventSupported(scene, project, event)) {
                    try {
                        BattleTableAdapter.createRomProfile(project, event);
                        warnings.add("El combate por tabla de «" + scene.getName() + "» debe usar el disparador «Interactuar» con un objeto válido.");
                    }
                    catch (IllegalArgumentException invalid) {
                        warnings.add("El combate de «" + scene.getName() + "» no se puede compilar: " + invalid.getMessage());
                    }
                    break;
                }
                if (isPortalTransition(scene, event) || isRuntimeEventSupported(scene, project, event)) continue;
                warnings.add("La ROM aún no ejecuta eventos " + event.getTrigger() + " → " + event.getAction()
                        + " de «" + scene.getName() + "».");
                break;
            }
            for (GameEvent event : scene.getEvents()) {
                if (event.getAction() == GameEvent.Action.SHOW_TEXT
                        && event.getText().length() > (event.getCondition().comparesVariable() ? 61 : 63)) {
                    warnings.add("Un diálogo de «" + scene.getName() + "» se recortará al compilarlo en la ROM.");
                    break;
                }
                if (event.getAction() == GameEvent.Action.PLAY_MUSIC
                        && (event.getTrigger() != GameEvent.Trigger.ON_START || musicParameters(event.getValue()) == null
                        || musicParameters(event.getValue()).notes.length > musicNoteLimit(event))) {
                    warnings.add("La música de «" + scene.getName() + "» necesita una secuencia válida (hasta "
                            + (event.getCondition().comparesVariable() ? "20" : "21")
                            + " notas) y debe comenzar al entrar en la escena.");
                    break;
                }
                if (event.getAction() == GameEvent.Action.PLAY_SAMPLE
                        && (event.getTrigger() != GameEvent.Trigger.BUTTON || sampleParameters(event.getValue()) == null)) {
                    warnings.add("La muestra de «" + scene.getName() + "» necesita 32 valores hexadecimales, frecuencia de 65–2000 Hz, duración de 1–15 cuadros y un disparador de botón.");
                    break;
                }
            }
        }
        if (hasVolatileState && !hasSaveEvent) warnings.add("Las banderas, variables, inventario, equipo y vida de combatientes son temporales: añade «Guardar partida» o activa «Guardado automático» para persistir la escena, la posición del héroe y hasta 128 valores en SRAM.");
        return warnings;
    }

    public static boolean supportsMusicSequence(String value) { return musicParameters(value) != null; }
    public static boolean supportsSample(String value) { return sampleParameters(value) != null; }

    public List<String> validate(byte[] rom) {
        List<String> issues = new ArrayList<>();
        if (rom == null || rom.length < MIN_ROM_SIZE) {
            issues.add("La ROM debe medir al menos 4 MiB para incluir el runtime, mapas y scripts de las escenas.");
            return issues;
        }
        if ((rom.length & (rom.length - 1)) != 0) issues.add("El tamaño ROM debe ser una potencia de dos.");
        if (rom.length > 32 * 1024 * 1024) issues.add("La imagen supera el límite ROM de 32 MiB del GBA.");
        if (read32(rom, 0) != 0xEA00002E) issues.add("No se encontró el salto de entrada esperado a 0x080000C0.");
        if (!regionEquals(rom, 0x04, NINTENDO_LOGO)) issues.add("El logo requerido por el encabezado GBA no coincide.");
        if ((rom[0xB2] & 0xFF) != 0x96) issues.add("El byte fijo del encabezado GBA no es 0x96.");
        int sum = 0;
        for (int i = 0xA0; i <= 0xBD; i++) sum = (sum + (rom[i] & 0xFF)) & 0xFF;
        if (sum != 0xE7) issues.add("La suma de comprobación del encabezado no coincide.");
        if (rom.length < GAME_DATA_OFFSET + SCENES_OFFSET + 2) {
            issues.add("La ROM no reserva espacio para el encabezado de escenas.");
        } else {
            int sceneCount = read16(rom, GAME_DATA_OFFSET);
            if (sceneCount == 0 || sceneCount > MAX_SCENES) {
                issues.add("La ROM no contiene entre 1 y 64 escenas válidas.");
            } else {
                long sceneRecordsEnd = (long) GAME_DATA_OFFSET + SCENES_OFFSET + (long) sceneCount * SCENE_STRIDE;
                if (rom.length < sceneRecordsEnd) {
                    issues.add("La ROM no reserva espacio para todas las escenas declaradas.");
                } else {
                    int animatedObjects = 0;
                    long mapBytes = 0;
                    for (int scene = 0; scene < sceneCount; scene++) {
                        int sceneOffset = GAME_DATA_OFFSET + SCENES_OFFSET + scene * SCENE_STRIDE;
                        int mapWidth = read16(rom, sceneOffset + 8);
                        int mapHeight = read16(rom, sceneOffset + 10);
                        long mapCells = (long) mapWidth * mapHeight;
                        long expectedMapOffset = SCENES_OFFSET + (long) sceneCount * SCENE_STRIDE + mapBytes;
                        if (mapWidth < 1 || mapWidth > GameScene.MAX_TILE_MAP_WIDTH
                                || mapHeight < 1 || mapHeight > GameScene.MAX_TILE_MAP_HEIGHT) {
                            issues.add("Una escena contiene dimensiones de mapa fuera del rango 1×1–240×160.");
                            continue;
                        }
                        if (read32(rom, sceneOffset + MAP_DATA_OFFSET_FIELD) != expectedMapOffset) {
                            issues.add("El mapa compacto de una escena apunta a un desplazamiento inválido.");
                        }
                        mapBytes += mapCells;
                        int objectCount = Math.min(MAX_OBJECTS, read16(rom, sceneOffset + 2));
                        for (int object = 0; object < objectCount; object++) {
                            int flags = read16(rom, sceneOffset + SCENE_HEADER_SIZE + object * OBJECT_SIZE + 22);
                            if ((flags & 0x0070) != 0) animatedObjects++;
                        }
                    }
                    long sceneDataEnd = sceneRecordsEnd + mapBytes;
                    if (rom.length < sceneDataEnd) {
                        issues.add("La ROM no reserva espacio para los mapas compactos de las escenas.");
                    } else if (rom.length < sceneDataEnd + (long) animatedObjects * DIRECTION_ANIMATION_RECORD_SIZE) {
                        issues.add("La ROM no reserva espacio para todos los fotogramas direccionales.");
                    }
                }
            }
        }
        return issues;
    }

    static boolean matchesBundledMapRuntime(byte[] rom) {
        if (rom == null || rom.length < GAME_DATA_OFFSET || rom[0xac]!='G' || rom[0xad]!='B'
                || rom[0xae]!='A' || rom[0xaf]!='S' || rom[0xb0]!='0' || rom[0xb1]!='1' || rom[0xbc]!=0)
            return false;
        byte[] runtime = loadEngine();
        if (runtime.length == 0 || runtime.length > GAME_DATA_OFFSET - HEADER_SIZE
                || !regionEquals(rom, HEADER_SIZE, runtime)) return false;
        for (int i=HEADER_SIZE+runtime.length;i<GAME_DATA_OFFSET;i++) if(rom[i]!=0)return false;
        return true;
    }

    private static byte[] buildRom(GameProject project, List<GameScene> scenes, GameScene start) {
        byte[] code = loadEngine();
        if (code.length == 0 || code.length > GAME_DATA_OFFSET - HEADER_SIZE) {
            throw new IllegalStateException("El runtime ARM7TDMI no cabe en la zona de código.");
        }
        if (scenes.size() > MAX_SCENES) throw new IllegalArgumentException("El runtime admite hasta 64 escenas.");
        byte[] rom = new byte[requiredRomSize(scenes)];
        write32(rom, 0, 0xEA00002E);
        System.arraycopy(NINTENDO_LOGO, 0, rom, 0x04, NINTENDO_LOGO.length);
        byte[] title = title(project.getName(), 12);
        System.arraycopy(title, 0, rom, 0xA0, title.length);
        putAscii(rom, 0xAC, "GBAS", 4);
        putAscii(rom, 0xB0, "01", 2);
        rom[0xB2] = (byte) 0x96;
        rom[0xBC] = 0;
        int checksum = 0;
        for (int i = 0xA0; i <= 0xBC; i++) checksum = (checksum - (rom[i] & 0xFF)) & 0xFF;
        rom[0xBD] = (byte) ((checksum - 0x19) & 0xFF);
        System.arraycopy(code, 0, rom, HEADER_SIZE, code.length);
        write16(rom, GAME_DATA_OFFSET, scenes.size());
        int startIndex = scenes.indexOf(start);
        write16(rom, GAME_DATA_OFFSET + 2, Math.max(0, startIndex));
        write16(rom, GAME_DATA_OFFSET + 4, project.getTiles().size());
        for (int i = 0; i < project.getTiles().size(); i++) {
            GameTile tile = project.getTiles().get(i);
            int tileOffset = GAME_DATA_OFFSET + 8 + i * TILE_DATA_SIZE;
            write16(rom, tileOffset, gbaColor(tile.getColor()));
            write16(rom, tileOffset + 2, (tile.isSolid() ? 1 : 0) | (tile.getFriction() << 1)
                    | (tile.getBounce() << 4));
            writeSprite(rom, tileOffset + 4, tile.getSpritePixels());
        }
        for (int i = 0; i < scenes.size(); i++) writeScene(rom, project, scenes, i, scenes.get(i));
        writeTileMaps(rom, scenes);
        writeDirectionalAnimations(rom, scenes);
        return rom;
    }

    private static void writeScene(byte[] rom, GameProject project, List<GameScene> scenes, int index, GameScene scene) {
        int offset = GAME_DATA_OFFSET + SCENES_OFFSET + index * SCENE_STRIDE;
        write16(rom, offset, gbaColor(scene.getBackgroundColor()));
        write16(rom, offset + 2, scene.getObjects().size());
        int transitionCount = 0;
        for (GameEvent event : scene.getEvents()) {
            if (isPortalTransition(scene, event)) transitionCount++;
        }
        write16(rom, offset + 4, transitionCount);
        write16(rom, offset + 8, scene.getMapWidth());
        write16(rom, offset + 10, scene.getMapHeight());
        write32(rom, offset + MAP_DATA_OFFSET_FIELD, mapDataOffset(scenes, index));
        for (int i = 0; i < scene.getObjects().size(); i++) {
            GameObject object = scene.getObjects().get(i);
            int objectOffset = offset + SCENE_HEADER_SIZE + i * OBJECT_SIZE;
            write16(rom, objectOffset, object.getX());
            write16(rom, objectOffset + 2, object.getY());
            write16(rom, objectOffset + 4, Math.min(GameProject.SCREEN_WIDTH, object.getWidth()));
            write16(rom, objectOffset + 6, Math.min(GameProject.SCREEN_HEIGHT, object.getHeight()));
            write16(rom, objectOffset + 8, gbaColor(object.getColor()));
            write16(rom, objectOffset + 10, object.getKind().ordinal());
            write16(rom, objectOffset + 12, object.getKind() == GameObject.Kind.HERO
                    ? Math.max(1, Math.min(8, object.getSpeed())) : 0);
            write16(rom, objectOffset + 14, object.getWalkFrames().size());
            write16(rom, objectOffset + 16, object.getGravity());
            write16(rom, objectOffset + 18, object.getJumpStrength());
            write16(rom, objectOffset + 20, object.getAcceleration());
            int objectFlags = object.isPlatformPhysics() ? 1 : 0;
            for (GameObject.Direction direction : GameObject.Direction.values()) {
                if (!object.getDirectionalSprite(direction).isEmpty()) objectFlags |= 1 << (direction.ordinal() + 1);
                if (!object.getDirectionalWalkFrames(direction).isEmpty()) {
                    objectFlags |= 1 << (direction.ordinal() + 4);
                }
            }
            if (hasDirectionalAnimation(object)) {
                objectFlags |= directionalAnimationIndex(scenes, index, i) << 8;
            }
            write16(rom, objectOffset + 22, objectFlags);
            writeSprite(rom, objectOffset + 24, object.getSpritePixels());
            for (int frame = 0; frame < object.getWalkFrames().size(); frame++) {
                writeSprite(rom, objectOffset + 56 + frame * 32, object.getWalkFrames().get(frame));
            }
            for (GameObject.Direction direction : GameObject.Direction.values()) {
                String pixels = object.getDirectionalSprite(direction);
                if (!pixels.isEmpty()) writeSprite(rom, objectOffset + 120 + direction.ordinal() * 32, pixels);
            }
        }
        int transitionIndex = 0;
        for (GameEvent event : scene.getEvents()) {
            if (!isPortalTransition(scene, event)) continue;
            int objectIndex = findObjectIndex(scene, event.getTargetId());
            int sceneIndex = findSceneIndex(scenes, event.getValue());
            if (sceneIndex < 0) throw new IllegalArgumentException("Una transición apunta a una escena que no existe.");
            int transitionOffset = offset + TRANSITIONS_OFFSET + transitionIndex++ * TRANSITION_SIZE;
            write16(rom, transitionOffset, objectIndex < 0 ? 0xFFFF : objectIndex);
            write16(rom, transitionOffset + 2, sceneIndex);
        }
        int eventIndex = 0;
        for (GameEvent event : scene.getEvents()) {
            if (isPortalTransition(scene, event) || !isRuntimeEventSupported(scene, project, event)) continue;
            writeEvent(rom, offset + EVENTS_OFFSET + eventIndex++ * EVENT_DATA_SIZE, project, scene, scenes, event);
        }
        write16(rom, offset + 6, eventIndex);
    }

    private static int mapDataOffset(List<GameScene> scenes, int sceneIndex) {
        long offset = SCENES_OFFSET + (long) scenes.size() * SCENE_STRIDE;
        for (int i = 0; i < sceneIndex; i++) offset += (long) scenes.get(i).getMapWidth() * scenes.get(i).getMapHeight();
        if (offset > Integer.MAX_VALUE) throw new IllegalArgumentException("Los mapas superan el espacio de direccionamiento de la ROM.");
        return (int) offset;
    }

    private static void writeTileMaps(byte[] rom, List<GameScene> scenes) {
        int offset = GAME_DATA_OFFSET + SCENES_OFFSET + scenes.size() * SCENE_STRIDE;
        for (GameScene scene : scenes) {
            for (int row = 0; row < scene.getMapHeight(); row++) {
                for (int column = 0; column < scene.getMapWidth(); column++) {
                    rom[offset + row * scene.getMapWidth() + column] = (byte) scene.getTileAt(column, row);
                }
            }
            offset += scene.getMapWidth() * scene.getMapHeight();
        }
    }

    private static boolean hasDirectionalAnimation(GameObject object) {
        for (GameObject.Direction direction : GameObject.Direction.values()) {
            if (!object.getDirectionalWalkFrames(direction).isEmpty()) return true;
        }
        return false;
    }

    private static int directionalAnimationIndex(List<GameScene> scenes, int sceneIndex, int objectIndex) {
        int result = 0;
        for (int scene = 0; scene <= sceneIndex; scene++) {
            GameScene current = scenes.get(scene);
            int limit = scene == sceneIndex ? objectIndex : current.getObjects().size();
            for (int object = 0; object < limit; object++) {
                if (hasDirectionalAnimation(current.getObjects().get(object))) result++;
            }
        }
        return result;
    }

    private static void writeDirectionalAnimations(byte[] rom, List<GameScene> scenes) {
        int offset = GAME_DATA_OFFSET + mapDataOffset(scenes, scenes.size());
        for (GameScene scene : scenes) {
            for (GameObject object : scene.getObjects()) {
                if (!hasDirectionalAnimation(object)) continue;
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    List<String> frames = object.getDirectionalWalkFrames(direction);
                    String first = frames.isEmpty() ? "0".repeat(64) : frames.get(0);
                    String second = frames.size() < 2 ? first : frames.get(1);
                    writeSprite(rom, offset, first);
                    offset += 32;
                    writeSprite(rom, offset, second);
                    offset += 32;
                }
                if (offset > rom.length || offset > GAME_DATA_OFFSET + SCENES_OFFSET
                        + scenes.size() * SCENE_STRIDE + totalMapBytes(scenes) + DIRECTION_ANIMATION_RECORD_SIZE * 256) {
                    throw new IllegalArgumentException("Los ciclos direccionales superan el espacio reservado en la ROM.");
                }
            }
        }
    }

    private static int requiredRomSize(List<GameScene> scenes) {
        int animatedObjects = 0;
        for (GameScene scene : scenes) for (GameObject object : scene.getObjects()) {
            if (hasDirectionalAnimation(object)) animatedObjects++;
        }
        long required = (long) GAME_DATA_OFFSET + SCENES_OFFSET + (long) scenes.size() * SCENE_STRIDE
                + totalMapBytes(scenes) + (long) animatedObjects * DIRECTION_ANIMATION_RECORD_SIZE;
        int size = MIN_ROM_SIZE;
        while (size < required && size < 32 * 1024 * 1024) size <<= 1;
        if (size < required || size > 32 * 1024 * 1024) {
            throw new IllegalArgumentException("El mapa y las animaciones superan el máximo ROM de 32 MiB.");
        }
        return size;
    }

    private static long totalMapBytes(List<GameScene> scenes) {
        long result = 0;
        for (GameScene scene : scenes) result += (long) scene.getMapWidth() * scene.getMapHeight();
        return result;
    }

    private static void writeSprite(byte[] rom, int offset, String pixels) {
        for (int pixel = 0; pixel < 64; pixel += 2) {
            int low = Character.digit(pixels.charAt(pixel), 16);
            int high = Character.digit(pixels.charAt(pixel + 1), 16);
            rom[offset + pixel / 2] = (byte) (low | (high << 4));
        }
    }

    private static int findObjectIndex(GameScene scene, String objectId) {
        if (objectId == null || objectId.isEmpty()) return -1;
        for (int i = 0; i < scene.getObjects().size(); i++) {
            if (scene.getObjects().get(i).getId().equals(objectId)) return i;
        }
        return -1;
    }

    private static int findSceneIndex(List<GameScene> scenes, String id) {
        for (int i = 0; i < scenes.size(); i++) if (scenes.get(i).getId().equals(id)) return i;
        return -1;
    }

    private static boolean isPortalTransition(GameScene scene, GameEvent event) {
        if (event.getTrigger() != GameEvent.Trigger.INTERACT || event.getAction() != GameEvent.Action.GO_TO_SCENE) return false;
        if (!event.getTargetId().isEmpty()) {
            GameObject target = scene.findObject(event.getTargetId());
            return target != null && target.getKind() == GameObject.Kind.PORTAL;
        }
        for (GameObject object : scene.getObjects()) if (object.getKind() == GameObject.Kind.PORTAL) return true;
        return false;
    }

    private static boolean isRuntimeEventSupported(GameScene scene, GameProject project, GameEvent event) {
        if (event.getCondition() != GameEvent.Condition.NONE && event.getConditionKey().trim().isEmpty()) return false;
        switch (event.getAction()) {
            case SHOW_TEXT:
            case SET_FLAG:
            case TOGGLE_FLAG:
            case MOVE_OBJECT:
            case SET_VARIABLE:
            case ADD_VARIABLE:
            case SAVE_GAME:
                break;
            case SHOW_TEXT_FROM_TABLE:
                String tableText = resolveTextTableValue(project, event.getValue());
                if ((event.getTrigger() != GameEvent.Trigger.BUTTON && event.getTrigger() != GameEvent.Trigger.ON_START)
                        || tableText == null
                        || asciiText(tableText).length == 0 || asciiText(tableText).length > 63) return false;
                break;
            case SHOW_CHOICES:
                String[] options = choiceOptions(event);
                if (event.getTrigger() != GameEvent.Trigger.BUTTON || event.getObjectId().trim().isEmpty()
                        || event.getValue().trim().isEmpty() || options.length < 2 || options.length > 3
                        || asciiText(event.getValue()).length > 52) return false;
                for (String option : options) if (option.length() > 51 || asciiText(option).length == 0) return false;
                int dataCapacity = 64 - (event.getCondition().comparesVariable() ? 2 : 0)
                        - (event.getCondition() == GameEvent.Condition.NONE ? 0 : 4);
                if (choicePayloadLength(event, options) > dataCapacity) return false;
                break;
            case RUN_SCRIPT:
                try {
                    GameScriptCompiler.Program script = GameScriptCompiler.compile(event.getText());
                    int scriptCapacity = GameScriptCompiler.MAX_SCRIPT_BYTES
                            - (event.getCondition().comparesVariable() ? 2 : 0);
                    if (script.encodedSize() > scriptCapacity) return false;
                    for (GameScriptCompiler.Instruction instruction : script.instructions) {
                        if (instruction.op == GameScriptCompiler.Op.SCENE
                                && findSceneByNameOrId(project.getScenes(), instruction.scene) < 0) return false;
                        if (instruction.op == GameScriptCompiler.Op.MOVE || instruction.op == GameScriptCompiler.Op.SETPOS
                                || instruction.op == GameScriptCompiler.Op.SPAWN || instruction.op == GameScriptCompiler.Op.REMOVE) {
                            int objectIndex = findScriptObjectIndex(scene, instruction.key);
                            if (objectIndex < 0) return false;
                            if (instruction.op == GameScriptCompiler.Op.SPAWN
                                    && scene.getObjects().get(objectIndex).getKind() == GameObject.Kind.HERO) return false;
                        }
                    }
                } catch (IllegalArgumentException invalid) { return false; }
                break;
            case PLAY_TONE:
                if (toneParameters(event.getValue()) == null) return false;
                break;
            case PLAY_MUSIC:
                if (event.getTrigger() != GameEvent.Trigger.ON_START || musicParameters(event.getValue()) == null
                        || musicParameters(event.getValue()).notes.length > musicNoteLimit(event)
                        || musicTrackFlags(event.getObjectId()) < 0) return false;
                break;
            case PLAY_SAMPLE:
                if (event.getTrigger() != GameEvent.Trigger.BUTTON || sampleParameters(event.getValue()) == null) return false;
                break;
            case GO_TO_SCENE:
                if (findSceneIndex(project.getScenes(), event.getValue()) < 0) return false;
                break;
            case START_BATTLE:
                if (event.getTrigger() != GameEvent.Trigger.INTERACT) return false;
                if (BattleTableAdapter.isRomProfileValue(event.getValue())) {
                    try { BattleTableAdapter.createRomProfile(project, event); return true; }
                    catch (IllegalArgumentException invalid) { return false; }
                }
                if (battleParameters(event.getValue()) == null) return false;
                break;
            case GIVE_ITEM:
                if (event.getObjectId().trim().isEmpty() || itemAmount(event.getValue()) < 1) return false;
                break;
            case USE_ITEM:
                GameDataTable.Record usableItem = GameItemCatalog.find(project, event.getObjectId());
                if (event.getObjectId().trim().isEmpty()
                        || GameItemCatalog.effectAmount(usableItem, signedShort(event.getValue())) == null
                        || asciiText(GameItemCatalog.effectVariable(usableItem, event.getText())).length > 48) return false;
                break;
            case EQUIP_ITEM:
                GameDataTable.Record equippedItem = GameItemCatalog.find(project, event.getObjectId());
                String equipmentSlot = GameItemCatalog.equipmentSlot(equippedItem, event.getText());
                if (event.getObjectId().trim().isEmpty() || equipmentSlot.isEmpty()
                        || asciiText(event.getObjectId()).length > 24 || asciiText(equipmentSlot).length > 20) return false;
                break;
            case ADD_CREATURE:
                if (event.getObjectId().trim().isEmpty()) return false;
                break;
            case ENABLE_AUTOSAVE:
                if (event.getTrigger() != GameEvent.Trigger.ON_START) return false;
                break;
            case OPEN_INVENTORY:
            case OPEN_PARTY:
            case OPEN_EQUIPMENT:
                if (event.getTrigger() != GameEvent.Trigger.BUTTON) return false;
                break;
            case SET_VARIABLE_FROM_TABLE:
                if (event.getObjectId().trim().isEmpty() || resolveNumericTableValue(project, event.getValue()) == null) return false;
                break;
            default:
                return false;
        }
        if (event.getTrigger() == GameEvent.Trigger.BUTTON && buttonMask(event.getTargetId()) == 0) return false;
        if (event.getTrigger() == GameEvent.Trigger.INTERACT && !event.getTargetId().isEmpty()
                && scene.findObject(event.getTargetId()) == null) return false;
        if (event.getAction() == GameEvent.Action.MOVE_OBJECT) {
            String objectId = event.getObjectId().isEmpty() ? event.getTargetId() : event.getObjectId();
            if (findObjectIndex(scene, objectId) < 0 || delta(event.getValue()) == null) return false;
        }
        return true;
    }

    private static void writeEvent(byte[] rom, int offset, GameProject project, GameScene scene,
                                    List<GameScene> scenes, GameEvent event) {
        rom[offset] = (byte) event.getTrigger().ordinal();
        rom[offset + 1] = (byte) (event.getAction() == GameEvent.Action.SET_VARIABLE_FROM_TABLE
                ? GameEvent.Action.SET_VARIABLE.ordinal()
                : event.getAction() == GameEvent.Action.SHOW_TEXT_FROM_TABLE
                    ? GameEvent.Action.SHOW_TEXT.ordinal() : event.getAction().ordinal());
        rom[offset + 2] = (byte) buttonMask(event.getTargetId());
        int targetObject = event.getTrigger() == GameEvent.Trigger.INTERACT ? findObjectIndex(scene, event.getTargetId()) : -1;
        boolean tableBattle = event.getAction() == GameEvent.Action.START_BATTLE
                && BattleTableAdapter.isRomProfileValue(event.getValue());
        BattleTableAdapter.RomProfile battleProfile = tableBattle ? BattleTableAdapter.createRomProfile(project, event) : null;
        int object = event.getAction() == GameEvent.Action.MOVE_OBJECT
                ? findObjectIndex(scene, event.getObjectId().isEmpty() ? event.getTargetId() : event.getObjectId())
                : event.getAction() == GameEvent.Action.START_BATTLE && !tableBattle ? battleParameters(event.getValue())[2] : -1;
        rom[offset + 3] = (byte) (targetObject < 0 ? 0xFF : targetObject);
        rom[offset + 4] = (byte) (object < 0 ? 0xFF : object);
        int targetScene = event.getAction() == GameEvent.Action.GO_TO_SCENE ? findSceneIndex(scenes, event.getValue()) : -1;
        rom[offset + 5] = (byte) (targetScene < 0 ? 0xFF : targetScene);
        int[] battle = event.getAction() == GameEvent.Action.START_BATTLE && !tableBattle ? battleParameters(event.getValue()) : null;
        int[] sample = event.getAction() == GameEvent.Action.PLAY_SAMPLE ? sampleParameters(event.getValue()) : null;
        MusicData music = event.getAction() == GameEvent.Action.PLAY_MUSIC ? musicParameters(event.getValue()) : null;
        Integer tableValue = event.getAction() == GameEvent.Action.SET_VARIABLE_FROM_TABLE
                ? resolveNumericTableValue(project, event.getValue()) : null;
        int[] movement = event.getAction() == GameEvent.Action.MOVE_OBJECT ? delta(event.getValue()) : null;
        int[] tone = event.getAction() == GameEvent.Action.PLAY_TONE ? toneParameters(event.getValue()) : null;
        int valueX = 0;
        int valueY = 0;
        if (movement != null) { valueX = movement[0]; valueY = movement[1]; }
        else if (music != null) { valueX = Math.min(music.notes.length, musicNoteLimit(event)); valueY = music.bpm; }
        else if (tone != null) { valueX = tone[0]; valueY = tone[1]; }
        else if (sample != null) { valueX = sample[0]; valueY = sample[1]; }
        else if (battleProfile != null) { valueX = BATTLE_PROFILE_MARKER; valueY = battleProfile.getCombatants().size(); }
        else if (battle != null) { valueX = battle[0]; valueY = battle[1]; }
        else if (event.getAction() == GameEvent.Action.GIVE_ITEM) valueX = itemAmount(event.getValue());
        else if (event.getAction() == GameEvent.Action.ADD_CREATURE) valueX = 1;
        else if (event.getAction() == GameEvent.Action.SHOW_CHOICES) valueX = Math.min(3, Math.max(1, choiceOptions(event).length));
        else if (event.getAction() == GameEvent.Action.RUN_SCRIPT) valueX = GameScriptCompiler.compile(event.getText()).instructions.size();
        else if (event.getAction() == GameEvent.Action.SET_VARIABLE_FROM_TABLE && tableValue != null) valueX = tableValue;
        else if (event.getAction() == GameEvent.Action.SET_VARIABLE || event.getAction() == GameEvent.Action.ADD_VARIABLE) {
            valueX = parseInteger(event.getValue());
        } else if (event.getAction() == GameEvent.Action.USE_ITEM) {
            GameDataTable.Record itemDefinition = GameItemCatalog.find(project, event.getObjectId());
            valueX = GameItemCatalog.effectAmount(itemDefinition, signedShort(event.getValue()));
        }
        write16(rom, offset + 8, valueX);
        write16(rom, offset + 10, valueY);
        int condition = event.getCondition().ordinal();
        int reserved = condition;
        if (music != null) reserved |= musicTrackFlags(event.getObjectId());
        write16(rom, offset + 6, reserved);
        String key = eventUsesActionKey(event.getAction())
                ? (event.getAction() == GameEvent.Action.SET_FLAG || event.getAction() == GameEvent.Action.TOGGLE_FLAG
                    ? event.getValue() : event.getObjectId()) : "";
        int actionHash = hash(key);
        int eventHash = condition == GameEvent.Condition.NONE.ordinal() ? actionHash : hash(event.getConditionKey());
        write32(rom, offset + 12, eventHash);
        int dataOffset = offset + 16;
        if (event.getCondition().comparesVariable()) {
            write16(rom, dataOffset, event.getConditionValue());
            dataOffset += 2;
        }
        boolean actionKeyInText = condition != GameEvent.Condition.NONE.ordinal()
                && (eventUsesActionKey(event.getAction()) || event.getAction() == GameEvent.Action.START_BATTLE
                || event.getAction() == GameEvent.Action.PLAY_SAMPLE);
        if (actionKeyInText) {
            write32(rom, dataOffset, actionHash);
            dataOffset += 4;
        }
        if (event.getAction() == GameEvent.Action.USE_ITEM || event.getAction() == GameEvent.Action.EQUIP_ITEM) {
            GameDataTable.Record itemDefinition = GameItemCatalog.find(project, event.getObjectId());
            String effectVariable = event.getAction() == GameEvent.Action.USE_ITEM
                    ? GameItemCatalog.effectVariable(itemDefinition, event.getText())
                    : GameItemCatalog.equipmentSlot(itemDefinition, event.getText());
            write32(rom, dataOffset, effectVariable.isEmpty() ? 0 : hash(effectVariable));
            dataOffset += 4;
        }
        if (event.getAction() == GameEvent.Action.SHOW_TEXT) {
            byte[] text = asciiText(event.getText());
            int capacity = offset + EVENT_DATA_SIZE - dataOffset;
            int textLimit = Math.max(0, Math.min(63, capacity - 1));
            System.arraycopy(text, 0, rom, dataOffset, Math.min(textLimit, text.length));
        } else if (event.getAction() == GameEvent.Action.SHOW_TEXT_FROM_TABLE) {
            byte[] text = asciiText(resolveTextTableValue(project, event.getValue()));
            int capacity = offset + EVENT_DATA_SIZE - dataOffset;
            int textLimit = Math.max(0, Math.min(63, capacity - 1));
            System.arraycopy(text, 0, rom, dataOffset, Math.min(textLimit, text.length));
        } else if (event.getAction() == GameEvent.Action.SHOW_CHOICES) {
            String[] options = choiceOptions(event);
            int count = Math.min(3, Math.max(1, options.length));
            int end = offset + EVENT_DATA_SIZE;
            dataOffset += writeAsciiTerminated(rom, dataOffset, end, event.getValue(), count);
            for (int i = 0; i < count; i++) {
                int remainingOptions = count - i - 1;
                dataOffset += writeAsciiTerminated(rom, dataOffset, end,
                        i < options.length ? options[i] : "", remainingOptions);
            }
        } else if (music != null) {
            for (int i = 0; i < Math.min(music.notes.length, musicNoteLimit(event)); i++) {
                write16(rom, dataOffset + i * 3, music.notes[i][0]);
                rom[dataOffset + i * 3 + 2] = (byte) music.notes[i][1];
            }
        } else if (sample != null) {
            for (int i = 0; i < 16; i++) rom[dataOffset + i] = (byte) sample[i + 2];
        } else if (event.getAction() == GameEvent.Action.START_BATTLE && battleProfile != null) {
            writeBattleProfile(rom, dataOffset, battleProfile);
        } else if (event.getAction() == GameEvent.Action.GIVE_ITEM || event.getAction() == GameEvent.Action.ADD_CREATURE
                || event.getAction() == GameEvent.Action.START_BATTLE || event.getAction() == GameEvent.Action.USE_ITEM) {
            byte[] label = asciiText(event.getObjectId());
            System.arraycopy(label, 0, rom, dataOffset, Math.min(63, label.length));
        } else if (event.getAction() == GameEvent.Action.EQUIP_ITEM) {
            GameDataTable.Record itemDefinition = GameItemCatalog.find(project, event.getObjectId());
            String slot = GameItemCatalog.equipmentSlot(itemDefinition, event.getText());
            dataOffset += writeAsciiTerminated(rom, dataOffset, offset + EVENT_DATA_SIZE, slot, 0);
            writeAsciiTerminated(rom, dataOffset, offset + EVENT_DATA_SIZE, event.getObjectId(), 0);
        } else if (event.getAction() == GameEvent.Action.RUN_SCRIPT) {
            writeScript(rom, dataOffset, GameScriptCompiler.compile(event.getText()), scenes, scene);
        }
    }

    private static void writeBattleProfile(byte[] rom, int offset, BattleTableAdapter.RomProfile profile) {
        List<TurnBattleEngine.Combatant> actors = profile.getCombatants();
        rom[offset] = (byte) 0xB7;
        rom[offset + 1] = 1;
        rom[offset + 2] = (byte) actors.size();
        rom[offset + 3] = (byte) profile.getTeamCount();
        rom[offset + 4] = 0; // El primer equipo es el que controla quien juega.
        int cursor = offset + 5;
        for (int index = 0; index < actors.size(); index++) {
            TurnBattleEngine.Combatant actor = actors.get(index);
            rom[cursor++] = (byte) profile.getTeamIndex(index);
            rom[cursor++] = (byte) actor.getMaxHp();
            rom[cursor++] = (byte) actor.getAttack();
            rom[cursor++] = (byte) actor.getDefense();
            rom[cursor++] = (byte) actor.getSpeed();
            rom[cursor++] = (byte) actor.getDefaultAction().ordinal();
            write32(rom, cursor, profile.getHpVariableHash(index));
            cursor += 4;
            byte[] name = asciiText(actor.getName());
            System.arraycopy(name, 0, rom, cursor, Math.min(19, name.length));
            cursor += 20;
        }
    }

    private static void writeScript(byte[] rom, int offset, GameScriptCompiler.Program program,
                                    List<GameScene> scenes, GameScene scene) {
        int cursor = offset;
        for (GameScriptCompiler.Instruction instruction : program.instructions) {
            rom[cursor] = (byte) instruction.op.id;
            int aux = 0;
            if (instruction.op == GameScriptCompiler.Op.JUMP) aux = instruction.target;
            else if (instruction.op == GameScriptCompiler.Op.JUMP_IF) {
                aux = (instruction.target << 3) | instruction.comparison.ordinal();
            } else if (isLongConditionalJump(instruction.op)) {
                aux = instruction.target;
            } else if (instruction.op == GameScriptCompiler.Op.SCENE) {
                aux = findSceneByNameOrId(scenes, instruction.scene);
            } else if (instruction.op == GameScriptCompiler.Op.MOVE || instruction.op == GameScriptCompiler.Op.SETPOS
                    || instruction.op == GameScriptCompiler.Op.SPAWN || instruction.op == GameScriptCompiler.Op.REMOVE) {
                aux = findScriptObjectIndex(scene, instruction.key);
            }
            rom[cursor + 1] = (byte) aux;
            boolean worldPosition = instruction.op == GameScriptCompiler.Op.SETPOS
                    || instruction.op == GameScriptCompiler.Op.SPAWN;
            int keyHash = worldPosition
                    ? (instruction.value << 16) | (instruction.valueY & 0xFFFF)
                    : instruction.key.isEmpty() || instruction.op == GameScriptCompiler.Op.MOVE
                    || instruction.op == GameScriptCompiler.Op.REMOVE ? 0 : hash(instruction.key);
            write32(rom, cursor + 2, keyHash);
            int operand = instruction.value;
            if (instruction.op == GameScriptCompiler.Op.MOVE) {
                operand = (instruction.value & 0xFF) | ((instruction.valueY & 0xFF) << 8);
            } else if (instruction.op == GameScriptCompiler.Op.SETPOS) {
                operand = (instruction.value << 8) | (instruction.valueY & 0xFF);
            } else if (instruction.op == GameScriptCompiler.Op.SPAWN) {
                operand = (instruction.value << 8) | (instruction.valueY & 0xFF);
            }
            write16(rom, cursor + 6, operand);
            cursor += 8;
        }
        for (GameScriptCompiler.Instruction instruction : program.instructions) {
            if (instruction.op != GameScriptCompiler.Op.GIVE) continue;
            byte[] label = asciiText(instruction.key);
            System.arraycopy(label, 0, rom, cursor, label.length);
            cursor += label.length;
            rom[cursor++] = 0;
        }
    }

    private static boolean isLongConditionalJump(GameScriptCompiler.Op op) {
        return op == GameScriptCompiler.Op.JUMP_IF_EQ || op == GameScriptCompiler.Op.JUMP_IF_NE
                || op == GameScriptCompiler.Op.JUMP_IF_GT || op == GameScriptCompiler.Op.JUMP_IF_LT
                || op == GameScriptCompiler.Op.JUMP_IF_GE || op == GameScriptCompiler.Op.JUMP_IF_LE;
    }

    private static int findSceneByNameOrId(List<GameScene> scenes, String nameOrId) {
        if (nameOrId == null) return -1;
        for (int i = 0; i < scenes.size(); i++) {
            GameScene scene = scenes.get(i);
            if (scene.getId().equals(nameOrId) || scene.getName().equalsIgnoreCase(nameOrId.trim())) return i;
        }
        return -1;
    }

    private static int findScriptObjectIndex(GameScene scene, String nameOrId) {
        if (scene == null || nameOrId == null) return -1;
        for (int i = 0; i < scene.getObjects().size(); i++) {
            GameObject object = scene.getObjects().get(i);
            if (object.getId().equals(nameOrId) || object.getName().equalsIgnoreCase(nameOrId.trim())) return i;
        }
        return -1;
    }

    private static int musicNoteLimit(GameEvent event) {
        return MAX_MUSIC_NOTES - (event.getCondition().comparesVariable() ? 1 : 0);
    }

    private static String[] choiceOptions(GameEvent event) {
        String[] raw = event.getText().split("\\n", -1);
        List<String> options = new ArrayList<>();
        for (String option : raw) if (!option.trim().isEmpty()) options.add(option.trim());
        return options.toArray(new String[0]);
    }

    private static int choicePayloadLength(GameEvent event, String[] options) {
        int length = asciiText(event.getValue()).length + 1;
        for (String option : options) length += asciiText(option).length + 1;
        return length;
    }

    private static int writeAsciiTerminated(byte[] target, int offset, int end, String value, int reservedAfter) {
        int available = end - offset;
        byte[] bytes = asciiText(value);
        int copyLength = Math.max(0, Math.min(bytes.length, available - reservedAfter - 1));
        if (copyLength > 0) System.arraycopy(bytes, 0, target, offset, copyLength);
        target[offset + copyLength] = 0;
        return copyLength + 1;
    }

    private static boolean eventUsesActionKey(GameEvent.Action action) {
        switch (action) {
            case SET_FLAG:
            case TOGGLE_FLAG:
                return true;
            case SET_VARIABLE:
            case ADD_VARIABLE:
            case GIVE_ITEM:
            case ADD_CREATURE:
            case SHOW_CHOICES:
            case SET_VARIABLE_FROM_TABLE:
                return true;
            case USE_ITEM:
                return true;
            case EQUIP_ITEM:
                return true;
            default:
                return false;
        }
    }

    private static Integer signedShort(String value) {
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed >= Short.MIN_VALUE && parsed <= Short.MAX_VALUE ? parsed : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /** Returns enemy HP, player attack and enemy attack. */
    private static int[] battleParameters(String value) {
        if (value == null) return null;
        String[] parts = value.split(",", -1);
        if (parts.length != 3) return null;
        int enemyHp = parseInteger(parts[0]);
        int playerAttack = parseInteger(parts[1]);
        int enemyAttack = parseInteger(parts[2]);
        if (enemyHp < 1 || enemyHp > 99 || playerAttack < 1 || playerAttack > 30
                || enemyAttack < 1 || enemyAttack > 99) return null;
        return new int[]{enemyHp, playerAttack, enemyAttack};
    }

    private static int itemAmount(String value) {
        if (value == null || value.trim().isEmpty()) return 1;
        int amount = parseInteger(value);
        return amount >= 1 && amount <= 99 ? amount : 0;
    }

    /** Encodes track 1/2 and an optional loop bit, or returns -1 for an invalid configuration. */
    private static int musicTrackFlags(String value) {
        if (value == null || value.trim().isEmpty()) return 0;
        String[] parts = value.split(",", -1);
        if (parts.length > 2) return -1;
        String track = parts[0].trim();
        int flags;
        if (track.equals("1")) flags = 0;
        else if (track.equals("2")) flags = 0x0200;
        else return -1;
        if (parts.length == 1) return flags;
        String loop = parts[1].trim();
        if (loop.equals("1") || loop.equalsIgnoreCase("true")) return flags | 0x0100;
        if (loop.equals("0") || loop.equalsIgnoreCase("false")) return flags;
        return -1;
    }

    private static Integer resolveNumericTableValue(GameProject project, String reference) {
        if (project == null || reference == null) return null;
        String[] parts = reference.split("\\|", 3);
        if (parts.length != 3) return null;
        for (GameDataTable table : project.getDataTables()) {
            if (!table.getId().equals(parts[0])) continue;
            for (GameDataTable.Record record : table.getRecords()) {
                if (!record.getId().equals(parts[1])) continue;
                try {
                    int value = Integer.parseInt(record.get(parts[2]).trim());
                    return value >= Short.MIN_VALUE && value <= Short.MAX_VALUE ? value : null;
                } catch (RuntimeException invalid) {
                    return null;
                }
            }
        }
        return null;
    }

    static String resolveTextTableValue(GameProject project, String reference) {
        if (project == null || reference == null) return null;
        String[] parts = reference.split("\\|", 3);
        if (parts.length != 3) return null;
        for (GameDataTable table : project.getDataTables()) {
            if (!table.getId().equals(parts[0]) || !table.getFields().contains(parts[2])) continue;
            for (GameDataTable.Record record : table.getRecords()) {
                if (record.getId().equals(parts[1])) return record.get(parts[2]);
            }
        }
        return null;
    }

    private static int buttonMask(String name) {
        if (name == null) return 0;
        switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "A": return 1 << 0;
            case "B": return 1 << 1;
            case "SELECT": return 1 << 2;
            case "START": return 1 << 3;
            case "RIGHT": return 1 << 4;
            case "LEFT": return 1 << 5;
            case "UP": return 1 << 6;
            case "DOWN": return 1 << 7;
            default: return 0;
        }
    }

    private static int[] delta(String value) {
        String[] parts = value.split(",");
        if (parts.length != 2) return null;
        try { return new int[]{Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim())}; }
        catch (NumberFormatException invalid) { return null; }
    }

    private static int parseInteger(String value) {
        try { return Integer.parseInt(value.trim()); }
        catch (RuntimeException invalid) { return 0; }
    }

    private static int[] toneParameters(String value) {
        if (value == null) return null;
        String[] parts = value.split(",", -1);
        if (parts.length != 2) return null;
        int hz = parseInteger(parts[0]);
        int frames = parseInteger(parts[1]);
        if (hz < 65 || hz > 2000 || frames < 1 || frames > 15) return null;
        return new int[]{toneRegister(hz), frames};
    }

    static int toneRegister(int hz) { return 2048 - 131072 / hz; }

    private static final class MusicData {
        final int bpm;
        final int[][] notes;
        MusicData(int bpm, int[][] notes) { this.bpm = bpm; this.notes = notes; }
    }

    private static MusicData musicParameters(String value) {
        if (value == null) return null;
        int separator = value.indexOf('|');
        if (separator < 1 || separator == value.length() - 1) return null;
        int bpm = parseInteger(value.substring(0, separator).trim());
        if (bpm < 60 || bpm > 240) return null;
        String[] tokens = value.substring(separator + 1).split(",", -1);
        if (tokens.length == 0 || tokens.length > MAX_MUSIC_NOTES) return null;
        int[][] notes = new int[tokens.length][2];
        for (int i = 0; i < tokens.length; i++) {
            String[] noteAndBeats = tokens[i].trim().toUpperCase(Locale.ROOT).split(":", -1);
            if (noteAndBeats.length != 2) return null;
            int beats = parseInteger(noteAndBeats[1].trim());
            if (beats < 1 || beats > 4) return null;
            int register = noteAndBeats[0].trim().equals("R") || noteAndBeats[0].trim().equals("-")
                    ? 0 : noteFrequencyRegister(noteAndBeats[0].trim());
            if (register < 0) return null;
            int frames = (3600 * beats + bpm / 2) / bpm;
            if (frames < 1 || frames > 255) return null;
            notes[i][0] = register;
            notes[i][1] = frames;
        }
        return new MusicData(bpm, notes);
    }

    private static int noteFrequencyRegister(String note) {
        if (note.length() < 2 || note.length() > 4) return -1;
        int pitch;
        switch (note.charAt(0)) {
            case 'C': pitch = 0; break;
            case 'D': pitch = 2; break;
            case 'E': pitch = 4; break;
            case 'F': pitch = 5; break;
            case 'G': pitch = 7; break;
            case 'A': pitch = 9; break;
            case 'B': pitch = 11; break;
            default: return -1;
        }
        int index = 1;
        if (index < note.length() && (note.charAt(index) == '#' || note.charAt(index) == 'B')) {
            if (note.charAt(index) == '#') pitch++;
            else pitch--;
            index++;
        }
        if (index >= note.length() || index + 1 != note.length()) return -1;
        int octave = Character.digit(note.charAt(index), 10);
        if (octave < 3 || octave > 6) return -1;
        int midi = (octave + 1) * 12 + pitch;
        int hz = (int) Math.round(440.0 * Math.pow(2.0, (midi - 69) / 12.0));
        if (hz < 65 || hz > 2000) return -1;
        return 2048 - 131072 / hz;
    }

    private static int[] sampleParameters(String value) {
        if (value == null) return null;
        String[] parts = value.split(",", 3);
        if (parts.length != 3 || parts[2].length() != 32) return null;
        int hz = parseInteger(parts[0].trim());
        int frames = parseInteger(parts[1].trim());
        if (hz < 65 || hz > 2000 || frames < 1 || frames > 15) return null;
        int[] result = new int[18];
        result[0] = 2048 - 131072 / hz;
        result[1] = frames;
        for (int i = 0; i < 16; i++) {
            int low = Character.digit(parts[2].charAt(i * 2), 16);
            int high = Character.digit(parts[2].charAt(i * 2 + 1), 16);
            if (low < 0 || high < 0) return null;
            result[i + 2] = low | (high << 4);
        }
        return result;
    }

    private static int hash(String value) {
        int result = 0x811C9DC5;
        for (byte part : value.getBytes(StandardCharsets.UTF_8)) {
            result ^= part & 0xFF;
            result *= 0x01000193;
        }
        return result;
    }

    private static byte[] asciiText(String text) {
        String normalized = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toUpperCase(Locale.ROOT);
        return normalized.getBytes(StandardCharsets.US_ASCII);
    }

    private static void validateProject(GameProject project) {
        if (new ProjectValidator().hasErrors(project)) throw new IllegalArgumentException("Corrige los errores del proyecto antes de generar la ROM.");
        for (GameScene scene : project.getScenes()) {
            int transitions = 0;
            for (GameEvent event : scene.getEvents()) {
                if (event.getTrigger() == GameEvent.Trigger.INTERACT && event.getAction() == GameEvent.Action.GO_TO_SCENE) transitions++;
            }
            if (transitions > MAX_TRANSITIONS) {
                throw new IllegalArgumentException("«" + scene.getName() + "» supera las 64 transiciones GBA permitidas.");
            }
            for (GameEvent event : scene.getEvents()) {
                if (event.getAction() == GameEvent.Action.START_BATTLE
                        && BattleTableAdapter.isRomProfileValue(event.getValue())) {
                    BattleTableAdapter.createRomProfile(project, event);
                }
            }
        }
    }

    /** Optional Android asset fallback for packagers that omit JVM resources. */
    public interface BundledEngineSource { InputStream open() throws IOException; }
    private static volatile BundledEngineSource bundledEngine;
    public static void setBundledEngineSource(BundledEngineSource source) { bundledEngine = source; }

    private static InputStream openEngine() throws IOException {
        InputStream resource = GbaRomExporter.class.getResourceAsStream("/studio/gba/core/gba-engine.bin");
        if (resource != null) return resource;
        BundledEngineSource fallback = bundledEngine;
        return fallback == null ? null : fallback.open();
    }

    private static byte[] loadEngine() {
        byte[] loaded = engine;
        if (loaded != null) return loaded;
        synchronized (GbaRomExporter.class) {
            if (engine != null) return engine;
            try (InputStream input = openEngine()) {
                if (input == null) throw new IllegalStateException("Falta el runtime GBA. Ejecuta tools/build-gba-engine.sh.");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) out.write(buffer, 0, count);
                engine = out.toByteArray();
                return engine;
            } catch (IOException error) {
                throw new IllegalStateException("No se pudo leer el runtime GBA.", error);
            }
        }
    }

    private static int gbaColor(String color) {
        try {
            String value = color.startsWith("#") ? color.substring(1) : color;
            int rgb = (int) Long.parseLong(value, 16);
            int red = (rgb >> 16) & 0xFF;
            int green = (rgb >> 8) & 0xFF;
            int blue = rgb & 0xFF;
            return (red >> 3) | ((green >> 3) << 5) | ((blue >> 3) << 10);
        } catch (RuntimeException invalidColor) {
            return 0x7FFF;
        }
    }

    private static byte[] title(String name, int limit) {
        String normalized = name.toUpperCase().replaceAll("[^A-Z0-9 ]", " ").trim();
        byte[] raw = normalized.getBytes(StandardCharsets.US_ASCII);
        return Arrays.copyOf(raw, Math.min(limit, raw.length));
    }

    private static void putAscii(byte[] target, int offset, String value, int max) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, target, offset, Math.min(max, bytes.length));
    }

    private static byte[] hex(String text) {
        String[] values = text.trim().split("\\s+");
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) result[i] = (byte) Integer.parseInt(values[i], 16);
        return result;
    }

    private static void write16(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
    }

    private static void write32(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
        target[offset + 2] = (byte) (value >>> 16);
        target[offset + 3] = (byte) (value >>> 24);
    }

    private static int read16(byte[] source, int offset) {
        return (source[offset] & 0xFF) | ((source[offset + 1] & 0xFF) << 8);
    }

    private static int read32(byte[] source, int offset) {
        return (source[offset] & 0xFF) | ((source[offset + 1] & 0xFF) << 8)
                | ((source[offset + 2] & 0xFF) << 16) | ((source[offset + 3] & 0xFF) << 24);
    }

    private static boolean regionEquals(byte[] source, int offset, byte[] expected) {
        if (source.length < offset + expected.length) return false;
        for (int i = 0; i < expected.length; i++) if (source[offset + i] != expected[i]) return false;
        return true;
    }
}
