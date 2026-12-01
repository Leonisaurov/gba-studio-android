package studio.gba.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Compila las escenas editables en una ROM GBA con runtime ARM7TDMI. */
public final class GbaRomExporter {
    public static final int HEADER_SIZE = 0xC0;
    public static final int MIN_ROM_SIZE = 512 * 1024;
    public static final int GAME_DATA_OFFSET = 0x10000;
    public static final int MAX_SCENES = 64;
    public static final int MAX_OBJECTS = 128;
    public static final int MAX_TRANSITIONS = 64;
    private static final int SCENE_HEADER_SIZE = 8;
    private static final int OBJECT_SIZE = 48;
    private static final int TRANSITION_SIZE = 4;
    private static final int SCENE_STRIDE = SCENE_HEADER_SIZE
            + MAX_OBJECTS * OBJECT_SIZE + MAX_TRANSITIONS * TRANSITION_SIZE;
    private static final int TRANSITIONS_OFFSET = SCENE_HEADER_SIZE + MAX_OBJECTS * OBJECT_SIZE;
    private static final int GAME_DATA_SIZE = 4 + MAX_SCENES * SCENE_STRIDE;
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
        return buildRom(oneScene, oneScene.getScenes(), scene);
    }

    /** Acciones que el runtime GBA aún no convierte en comportamiento de juego. */
    public List<String> getExportWarnings(GameProject project) {
        List<String> warnings = new ArrayList<>();
        if (project == null) return warnings;
        if (!project.getDataTables().isEmpty()) {
            warnings.add("Las tablas de datos se conservan en el proyecto editable, pero todavía no se incorporan a la ROM.");
        }
        for (GameScene scene : project.getScenes()) {
            int heroCount = 0;
            for (GameObject object : scene.getObjects()) if (object.getKind() == GameObject.Kind.HERO) heroCount++;
            if (heroCount > 1) warnings.add("En «" + scene.getName() + "» solo se mueve el primer objeto de tipo Héroe.");
            for (GameEvent event : scene.getEvents()) {
                if (event.getTrigger() == GameEvent.Trigger.INTERACT
                        && event.getAction() == GameEvent.Action.GO_TO_SCENE) {
                    if (!event.getTargetId().isEmpty()) {
                        GameObject target = scene.findObject(event.getTargetId());
                        if (target != null && target.getKind() == GameObject.Kind.PORTAL) continue;
                    } else {
                        boolean hasPortal = false;
                        for (GameObject object : scene.getObjects()) hasPortal |= object.getKind() == GameObject.Kind.PORTAL;
                        if (hasPortal) continue;
                    }
                }
                warnings.add("La ROM aún no ejecuta eventos " + event.getTrigger() + " → " + event.getAction()
                        + " de «" + scene.getName() + "».");
                break;
            }
        }
        if (!project.getScenes().isEmpty()) warnings.add("La ROM compila sprites 8×8; mapas de tiles, colisiones, físicas y animaciones aún no se compilan.");
        return warnings;
    }

    public List<String> validate(byte[] rom) {
        List<String> issues = new ArrayList<>();
        if (rom == null || rom.length < MIN_ROM_SIZE) {
            issues.add("La ROM debe medir al menos 512 KiB para incluir el runtime y las escenas con sprites.");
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
        if (rom.length < GAME_DATA_OFFSET + GAME_DATA_SIZE) issues.add("La ROM no reserva espacio para las escenas del juego.");
        if (rom.length > GAME_DATA_OFFSET && (rom[GAME_DATA_OFFSET] & 0xFF) == 0) issues.add("No hay escenas serializadas en la ROM.");
        return issues;
    }

    private static byte[] buildRom(GameProject project, List<GameScene> scenes, GameScene start) {
        byte[] code = loadEngine();
        if (code.length == 0 || code.length > GAME_DATA_OFFSET - HEADER_SIZE) {
            throw new IllegalStateException("El runtime ARM7TDMI no cabe en la zona de código.");
        }
        if (scenes.size() > MAX_SCENES) throw new IllegalArgumentException("El runtime admite hasta 64 escenas.");
        byte[] rom = new byte[MIN_ROM_SIZE];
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
        for (int i = 0; i < scenes.size(); i++) writeScene(rom, project, scenes, i, scenes.get(i));
        return rom;
    }

    private static void writeScene(byte[] rom, GameProject project, List<GameScene> scenes, int index, GameScene scene) {
        int offset = GAME_DATA_OFFSET + 4 + index * SCENE_STRIDE;
        write16(rom, offset, gbaColor(scene.getBackgroundColor()));
        write16(rom, offset + 2, scene.getObjects().size());
        int transitionCount = 0;
        for (GameEvent event : scene.getEvents()) {
            if (event.getTrigger() == GameEvent.Trigger.INTERACT && event.getAction() == GameEvent.Action.GO_TO_SCENE) transitionCount++;
        }
        write16(rom, offset + 4, transitionCount);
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
            write16(rom, objectOffset + 14, 0);
            String pixels = object.getSpritePixels();
            for (int pixel = 0; pixel < 64; pixel += 2) {
                int low = Character.digit(pixels.charAt(pixel), 16);
                int high = Character.digit(pixels.charAt(pixel + 1), 16);
                rom[objectOffset + 16 + pixel / 2] = (byte) (low | (high << 4));
            }
        }
        int transitionIndex = 0;
        for (GameEvent event : scene.getEvents()) {
            if (event.getTrigger() != GameEvent.Trigger.INTERACT || event.getAction() != GameEvent.Action.GO_TO_SCENE) continue;
            int objectIndex = findObjectIndex(scene, event.getTargetId());
            int sceneIndex = findSceneIndex(scenes, event.getValue());
            if (sceneIndex < 0) throw new IllegalArgumentException("Una transición apunta a una escena que no existe.");
            int transitionOffset = offset + TRANSITIONS_OFFSET + transitionIndex++ * TRANSITION_SIZE;
            write16(rom, transitionOffset, objectIndex < 0 ? 0xFFFF : objectIndex);
            write16(rom, transitionOffset + 2, sceneIndex);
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
        }
    }

    private static byte[] loadEngine() {
        byte[] loaded = engine;
        if (loaded != null) return loaded;
        synchronized (GbaRomExporter.class) {
            if (engine != null) return engine;
            try (InputStream input = GbaRomExporter.class.getResourceAsStream("/studio/gba/core/gba-engine.bin")) {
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
