package studio.gba.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Guarda proyectos como JSON versionado para poder compartirlos entre dispositivos. */
public final class ProjectCodec {
    private static final int FORMAT_VERSION = 24;

    public String encode(GameProject project) {
        if (project == null) throw new IllegalArgumentException("El proyecto no puede ser nulo.");
        Map<String, Object> root = map();
        RomBaseIdentity base = project.getPatchBaseIdentity();
        // Old builds must not silently drop a saved identity. Unbound projects
        // remain exportable in the format older builds already understand.
        root.put("formatVersion", base == null ? 23 : FORMAT_VERSION);
        if (base != null) {
            Map<String, Object> binding = map();
            binding.put("size", base.size);
            binding.put("sha256", base.sha256);
            root.put("patchBase", binding);
        }
        root.put("id", project.getId());
        root.put("name", project.getName());
        root.put("screenWidth", GameProject.SCREEN_WIDTH);
        root.put("screenHeight", GameProject.SCREEN_HEIGHT);
        root.put("startSceneId", project.getStartSceneId());
        root.put("template", project.getTemplate().name());
        root.put("cSource", project.getCSource());
        root.put("cModeEnabled", project.isCModeEnabled());
        root.put("cBlocksEnabled", project.isCBlocksEnabled());
        List<Object> cBlocks = new ArrayList<>();
        for (CBlockProgram.Block block : project.getCBlockProgram().getBlocks()) cBlocks.add(encodeCBlock(block));
        root.put("cBlocks", cBlocks);
        Map<String, String> extraCFiles = new LinkedHashMap<>(project.getCFiles());
        extraCFiles.remove("main.c");
        root.put("cFiles", extraCFiles);
        List<Object> tiles = new ArrayList<>();
        for (GameTile tile : project.getTiles()) {
            Map<String, Object> tileJson = map();
            tileJson.put("id", tile.getId());
            tileJson.put("name", tile.getName());
            tileJson.put("color", tile.getColor());
            tileJson.put("spritePixels", tile.getSpritePixels());
            tileJson.put("solid", tile.isSolid());
            tileJson.put("friction", tile.getFriction());
            tileJson.put("bounce", tile.getBounce());
            tiles.add(tileJson);
        }
        root.put("tiles", tiles);
        List<Object> scenes = new ArrayList<>();
        for (GameScene scene : project.getScenes()) {
            Map<String, Object> sceneJson = map();
            sceneJson.put("id", scene.getId());
            sceneJson.put("name", scene.getName());
            sceneJson.put("backgroundColor", scene.getBackgroundColor());
            sceneJson.put("mapWidth", scene.getMapWidth());
            sceneJson.put("mapHeight", scene.getMapHeight());
            List<Object> objects = new ArrayList<>();
            for (GameObject object : scene.getObjects()) {
                Map<String, Object> objectJson = map();
                objectJson.put("id", object.getId());
                objectJson.put("name", object.getName());
                objectJson.put("kind", object.getKind().name());
                objectJson.put("x", object.getX());
                objectJson.put("y", object.getY());
                objectJson.put("width", object.getWidth());
                objectJson.put("height", object.getHeight());
                objectJson.put("color", object.getColor());
                objectJson.put("speed", object.getSpeed());
                objectJson.put("spritePixels", object.getSpritePixels());
                objectJson.put("walkFrames", new ArrayList<>(object.getWalkFrames()));
                Map<String, Object> directionalFrames = map();
                for (Map.Entry<GameObject.Direction, List<String>> entry : object.getDirectionalWalkFrames().entrySet()) {
                    if (!entry.getValue().isEmpty()) directionalFrames.put(entry.getKey().name(), new ArrayList<>(entry.getValue()));
                }
                objectJson.put("directionalWalkFrames", directionalFrames);
                Map<String, Object> directionSprites = map();
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    String pixels = object.getDirectionalSprite(direction);
                    if (!pixels.isEmpty()) directionSprites.put(direction.name(), pixels);
                }
                objectJson.put("directionSprites", directionSprites);
                objectJson.put("platformPhysics", object.isPlatformPhysics());
                objectJson.put("gravity", object.getGravity());
                objectJson.put("jumpStrength", object.getJumpStrength());
                objectJson.put("acceleration", object.getAcceleration());
                objects.add(objectJson);
            }
            sceneJson.put("objects", objects);
            List<Object> tileMap = new ArrayList<>(scene.getTileMap().length);
            for (int tileIndex : scene.getTileMap()) tileMap.add(tileIndex);
            sceneJson.put("tileMap", tileMap);
            List<Object> events = new ArrayList<>();
            for (GameEvent event : scene.getEvents()) {
                Map<String, Object> eventJson = map();
                eventJson.put("id", event.getId());
                eventJson.put("trigger", event.getTrigger().name());
                eventJson.put("action", event.getAction().name());
                eventJson.put("targetId", event.getTargetId());
                eventJson.put("objectId", event.getObjectId());
                eventJson.put("value", event.getValue());
                eventJson.put("text", event.getText());
                eventJson.put("condition", event.getCondition().name());
                eventJson.put("conditionKey", event.getConditionKey());
                eventJson.put("conditionValue", event.getConditionValue());
                events.add(eventJson);
            }
            sceneJson.put("events", events);
            scenes.add(sceneJson);
        }
        root.put("scenes", scenes);
        List<Object> tables = new ArrayList<>();
        for (GameDataTable table : project.getDataTables()) {
            Map<String, Object> tableJson = map();
            tableJson.put("id", table.getId());
            tableJson.put("name", table.getName());
            tableJson.put("fields", new ArrayList<>(table.getFields()));
            List<Object> records = new ArrayList<>();
            for (GameDataTable.Record record : table.getRecords()) {
                Map<String, Object> recordJson = map();
                recordJson.put("id", record.getId());
                recordJson.put("values", new LinkedHashMap<>(record.getValues()));
                records.add(recordJson);
            }
            tableJson.put("records", records);
            tables.add(tableJson);
        }
        root.put("dataTables", tables);
        return MiniJson.stringify(root);
    }

    public GameProject decode(String json) {
        Map<String, Object> root = object(MiniJson.parse(json), "proyecto");
        int version = integer(root.get("formatVersion"), 1);
        if (version > FORMAT_VERSION) throw new IllegalArgumentException("Este archivo usa una versión de proyecto más nueva.");
        GameProject.Template template = enumValue(GameProject.Template.class, string(root.get("template"), "BLANK"), GameProject.Template.BLANK);
        GameProject project = new GameProject(string(root.get("id"), ""), string(root.get("name"), "Mi juego"), string(root.get("startSceneId"), ""), template);
        if (version == FORMAT_VERSION || root.containsKey("patchBase")) {
            Map<String, Object> base = object(root.get("patchBase"), "la identidad de la ROM base");
            Object size = base.get("size");
            if (!(size instanceof Number) || ((Number) size).doubleValue() != ((Number) size).longValue())
                throw new IllegalArgumentException("Tamaño no válido para la ROM base.");
            project.setPatchBaseIdentity(new RomBaseIdentity(((Number) size).longValue(), string(base.get("sha256"), null)));
        }
        project.setCSource(string(root.get("cSource"), ""));
        project.setCModeEnabled(bool(root.get("cModeEnabled"), false));
        project.setCBlocksEnabled(bool(root.get("cBlocksEnabled"), false));
        int[] decodedBlockCount = {0};
        for (Object rawBlock : array(root.get("cBlocks"))) {
            project.getCBlockProgram().getBlocks().add(decodeCBlock(rawBlock, 1, decodedBlockCount));
        }
        if (root.get("cFiles") instanceof Map) {
            Map<String, Object> rawFiles = object(root.get("cFiles"), "archivos C");
            Map<String, String> files = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : rawFiles.entrySet()) {
                if (entry.getValue() instanceof String) files.put(entry.getKey(), (String) entry.getValue());
            }
            project.setCFiles(files);
        }
        for (Object rawTile : array(root.get("tiles"))) {
            Map<String, Object> tileJson = object(rawTile, "tile");
            project.getTiles().add(new GameTile(
                    string(tileJson.get("id"), ""), string(tileJson.get("name"), "Tile"),
                    string(tileJson.get("color"), "#4C9C60"), string(tileJson.get("spritePixels"), "C".repeat(64)),
                    bool(tileJson.get("solid"), false), integer(tileJson.get("friction"), 1),
                    integer(tileJson.get("bounce"), 0)));
        }
        for (Object rawScene : array(root.get("scenes"))) {
            Map<String, Object> sceneJson = object(rawScene, "escena");
            GameScene scene = new GameScene(string(sceneJson.get("id"), ""), string(sceneJson.get("name"), "Escena"), string(sceneJson.get("backgroundColor"), "#17122A"));
            int mapWidth = integer(sceneJson.get("mapWidth"), GameScene.TILE_MAP_WIDTH);
            int mapHeight = integer(sceneJson.get("mapHeight"), GameScene.TILE_MAP_HEIGHT);
            scene.setMapSize(mapWidth, mapHeight);
            List<Object> tileMap = array(sceneJson.get("tileMap"));
            for (int cell = 0; cell < Math.min(tileMap.size(), scene.getTileMap().length); cell++) {
                int tileIndex = integer(tileMap.get(cell), 0);
                if (tileIndex >= 0 && tileIndex <= GameProject.MAX_TILES) {
                    scene.setTileAt(cell % mapWidth, cell / mapWidth, tileIndex);
                }
            }
            for (Object rawObject : array(sceneJson.get("objects"))) {
                Map<String, Object> objectJson = object(rawObject, "objeto");
                GameObject.Kind kind = enumValue(GameObject.Kind.class, string(objectJson.get("kind"), "DECORATION"), GameObject.Kind.DECORATION);
                GameObject object = new GameObject(
                        string(objectJson.get("id"), ""), string(objectJson.get("name"), "Objeto"), kind,
                        integer(objectJson.get("x"), 0), integer(objectJson.get("y"), 0),
                        integer(objectJson.get("width"), 16), integer(objectJson.get("height"), 16),
                        string(objectJson.get("color"), "#FFBE4A"), integer(objectJson.get("speed"), 0));
                if (objectJson.get("spritePixels") instanceof String) {
                    object.setSpritePixels((String) objectJson.get("spritePixels"));
                }
                for (Object rawFrame : array(objectJson.get("walkFrames"))) {
                    if (rawFrame instanceof String && object.getWalkFrames().size() < GameObject.MAX_WALK_FRAMES) {
                        object.addWalkFrame((String) rawFrame);
                    }
                }
                Map<String, Object> directionSprites = objectJson.get("directionSprites") instanceof Map
                        ? object(objectJson.get("directionSprites"), "sprites por dirección") : new LinkedHashMap<>();
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    Object rawPixels = directionSprites.get(direction.name());
                    if (rawPixels instanceof String) object.setDirectionalSprite(direction, (String) rawPixels);
                }
                Map<String, Object> directionalFrames = objectJson.get("directionalWalkFrames") instanceof Map
                        ? object(objectJson.get("directionalWalkFrames"), "fotogramas por dirección") : new LinkedHashMap<>();
                for (GameObject.Direction direction : GameObject.Direction.values()) {
                    for (Object rawFrame : array(directionalFrames.get(direction.name()))) {
                        if (rawFrame instanceof String && object.getDirectionalWalkFrames(direction).size() < GameObject.MAX_WALK_FRAMES) {
                            object.addDirectionalWalkFrame(direction, (String) rawFrame);
                        }
                    }
                }
                object.setPlatformPhysics(bool(objectJson.get("platformPhysics"), false));
                object.setGravity(integer(objectJson.get("gravity"), 1));
                object.setJumpStrength(integer(objectJson.get("jumpStrength"), 6));
                object.setAcceleration(integer(objectJson.get("acceleration"), 1));
                scene.getObjects().add(object);
            }
            for (Object rawEvent : array(sceneJson.get("events"))) {
                Map<String, Object> eventJson = object(rawEvent, "evento");
                GameEvent event = new GameEvent(
                        string(eventJson.get("id"), ""),
                        enumValue(GameEvent.Trigger.class, string(eventJson.get("trigger"), "INTERACT"), GameEvent.Trigger.INTERACT),
                        enumValue(GameEvent.Action.class, string(eventJson.get("action"), "SHOW_TEXT"), GameEvent.Action.SHOW_TEXT),
                        string(eventJson.get("targetId"), ""), string(eventJson.get("value"), ""), string(eventJson.get("text"), ""),
                        string(eventJson.get("objectId"), ""),
                        enumValue(GameEvent.Condition.class, string(eventJson.get("condition"), "NONE"), GameEvent.Condition.NONE),
                        string(eventJson.get("conditionKey"), ""));
                event.setCondition(event.getCondition(), event.getConditionKey(), integer(eventJson.get("conditionValue"), 0));
                scene.getEvents().add(event);
            }
            project.getScenes().add(scene);
        }
        for (Object rawTable : array(root.get("dataTables"))) {
            Map<String, Object> tableJson = object(rawTable, "tabla");
            List<String> fields = new ArrayList<>();
            for (Object rawField : array(tableJson.get("fields"))) if (rawField instanceof String) fields.add((String) rawField);
            GameDataTable table = new GameDataTable(string(tableJson.get("id"), ""), string(tableJson.get("name"), "Tabla nueva"), fields);
            for (Object rawRecord : array(tableJson.get("records"))) {
                Map<String, Object> recordJson = object(rawRecord, "registro");
                Map<String, Object> rawValues = object(recordJson.get("values"), "valores");
                Map<String, String> values = new LinkedHashMap<>();
                for (Map.Entry<String, Object> entry : rawValues.entrySet()) {
                    if (entry.getValue() instanceof String) values.put(entry.getKey(), (String) entry.getValue());
                    else if (entry.getValue() != null) values.put(entry.getKey(), String.valueOf(entry.getValue()));
                }
                table.getRecords().add(new GameDataTable.Record(string(recordJson.get("id"), ""), values));
            }
            project.getDataTables().add(table);
        }
        return project;
    }

    private static Map<String, Object> map() { return new LinkedHashMap<>(); }
    private static Map<String, Object> encodeCBlock(CBlockProgram.Block block) {
        Map<String, Object> json = map();
        json.put("id", block.getId());
        json.put("type", block.getType().name());
        json.put("a", block.getA()); json.put("b", block.getB()); json.put("c", block.getC());
        json.put("d", block.getD()); json.put("e", block.getE());
        json.put("arguments", new ArrayList<>(block.getCallArguments()));
        List<Object> functionParameters = new ArrayList<>();
        for (CBlockProgram.FunctionParameter parameter : block.getFunctionParameters()) {
            Map<String, Object> encoded = map();
            encoded.put("name", parameter.getName());
            encoded.put("type", parameter.getType());
            functionParameters.add(encoded);
        }
        json.put("functionParameters", functionParameters);
        List<Object> children = new ArrayList<>();
        for (CBlockProgram.Block child : block.getChildren()) children.add(encodeCBlock(child));
        json.put("children", children);
        return json;
    }
    private static CBlockProgram.Block decodeCBlock(Object value, int depth, int[] count) {
        if (depth > CBlockProgram.MAX_DEPTH || ++count[0] > CBlockProgram.MAX_BLOCKS) {
            throw new IllegalArgumentException("El programa visual supera los límites de bloques o anidación.");
        }
        Map<String, Object> json = object(value, "bloque C");
        CBlockProgram.Type type = enumValue(CBlockProgram.Type.class, string(json.get("type"), "LOG"), CBlockProgram.Type.LOG);
        CBlockProgram.Block block = new CBlockProgram.Block(string(json.get("id"), ""), type,
                string(json.get("a"), ""), string(json.get("b"), ""), string(json.get("c"), ""),
                string(json.get("d"), ""), string(json.get("e"), ""));
        List<String> callArguments = new ArrayList<>();
        for (Object argument : array(json.get("arguments"))) {
            if (!(argument instanceof String)) throw new IllegalArgumentException("Argumento de llamada C inválido.");
            callArguments.add((String) argument);
        }
        block.setCallArguments(callArguments);
        List<CBlockProgram.FunctionParameter> parameters = new ArrayList<>();
        for (Object rawParameter : array(json.get("functionParameters"))) {
            Map<String, Object> parameter = object(rawParameter, "parámetro de función");
            parameters.add(new CBlockProgram.FunctionParameter(
                    string(parameter.get("name"), ""), string(parameter.get("type"), "int")));
        }
        block.setFunctionParameters(parameters);
        for (Object child : array(json.get("children"))) block.getChildren().add(decodeCBlock(child, depth + 1, count));
        if (!type.container && !block.getChildren().isEmpty()) throw new IllegalArgumentException("Este bloque no admite bloques anidados.");
        return block;
    }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object value, String label) {
        if (!(value instanceof Map)) throw new IllegalArgumentException("Formato inválido: falta " + label + ".");
        return (Map<String, Object>) value;
    }
    @SuppressWarnings("unchecked")
    private static List<Object> array(Object value) {
        if (!(value instanceof List)) return new ArrayList<>();
        return (List<Object>) value;
    }
    private static String string(Object value, String fallback) { return value instanceof String ? (String) value : fallback; }
    private static int integer(Object value, int fallback) { return value instanceof Number ? ((Number) value).intValue() : fallback; }
    private static boolean bool(Object value, boolean fallback) { return value instanceof Boolean ? (Boolean) value : fallback; }
    private static <T extends Enum<T>> T enumValue(Class<T> type, String value, T fallback) {
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException badValue) { return fallback; }
    }
}
