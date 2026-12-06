package studio.gba.core;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;

/** Simulador pequeño y determinista para probar eventos sin un emulador. */
public final class GameRuntime {
    private final GameProject project;
    private final Map<String, Boolean> flags = new HashMap<>();
    private final Map<String, String> variables = new HashMap<>();
    private final Map<String, Integer> inventory = new HashMap<>();
    private final Map<String, String> equipment = new LinkedHashMap<>();
    private final List<String> party = new ArrayList<>();
    private final Map<String, Boolean> savedFlags = new HashMap<>();
    private final Map<String, String> savedVariables = new HashMap<>();
    private final Map<String, Integer> savedInventory = new HashMap<>();
    private final Map<String, String> savedEquipment = new LinkedHashMap<>();
    private final List<String> savedParty = new ArrayList<>();
    private final Map<String, int[]> savedObjectPositions = new HashMap<>();
    private final Map<String, List<GameObject>> spawnedObjects = new HashMap<>();
    private final Map<String, String> spawnedTemplateIds = new HashMap<>();
    private final Map<String, Set<String>> removedObjects = new HashMap<>();
    private String currentSceneId;
    private String savedSceneId;
    private String lastMessage = "";
    private String pendingChoiceVariable = "";
    private List<String> pendingChoices = new ArrayList<>();
    private int pendingChoiceNextEvent;
    private GameEvent.Trigger pendingChoiceTrigger = GameEvent.Trigger.BUTTON;
    private String pendingChoiceTarget = "";
    private boolean battleRequested;
    private int lastToneFrequencyHz;
    private int lastToneDurationFrames;
    private String lastMusicPattern = "";
    private int lastSampleFrequencyHz;
    private int lastSampleDurationFrames;
    private String lastSampleWaveform = "";
    private boolean autoSaveEnabled;

    public GameRuntime(GameProject project) {
        this.project = project;
        GameScene start = project == null ? null : project.getStartScene();
        currentSceneId = start == null ? "" : start.getId();
        fire(GameEvent.Trigger.ON_START, "");
    }

    public String getCurrentSceneId() { return currentSceneId; }
    public String getLastMessage() { return lastMessage; }
    public List<String> getPendingChoices() { return new ArrayList<>(pendingChoices); }
    public boolean getFlag(String name) { return numberValue(name) != 0; }
    public String getVariable(String name) { return variables.getOrDefault(name, ""); }
    public int getItemCount(String name) { return inventory.containsKey(name) ? inventory.get(name) : numberValue(name); }
    public Map<String, String> getEquipment() { return new LinkedHashMap<>(equipment); }
    public List<String> getParty() { return new ArrayList<>(party); }
    public List<GameObject> getSceneObjects() {
        GameScene scene = currentScene();
        if (scene == null) return new ArrayList<>();
        List<GameObject> result = new ArrayList<>();
        Set<String> removed = removedObjects.getOrDefault(scene.getId(), java.util.Collections.emptySet());
        for (GameObject object : scene.getObjects()) if (!removed.contains(object.getId())) result.add(object);
        result.addAll(spawnedObjects.getOrDefault(scene.getId(), java.util.Collections.emptyList()));
        return result;
    }
    public int getLastToneFrequencyHz() { return lastToneFrequencyHz; }
    public int getLastToneDurationFrames() { return lastToneDurationFrames; }
    public String getLastMusicPattern() { return lastMusicPattern; }
    public int getLastSampleFrequencyHz() { return lastSampleFrequencyHz; }
    public int getLastSampleDurationFrames() { return lastSampleDurationFrames; }
    public String getLastSampleWaveform() { return lastSampleWaveform; }
    public boolean isAutoSaveEnabled() { return autoSaveEnabled; }
    public boolean consumeBattleRequest() { boolean requested = battleRequested; battleRequested = false; return requested; }

    /** Applies a zero-based menu choice and stores its one-based number in the configured variable. */
    public boolean chooseOption(int zeroBasedIndex) {
        if (zeroBasedIndex < 0 || zeroBasedIndex >= pendingChoices.size()) return false;
        variables.put(pendingChoiceVariable, String.valueOf(zeroBasedIndex + 1));
        lastMessage = pendingChoices.get(zeroBasedIndex);
        resumeAfterChoice();
        return true;
    }

    /** Cancels the pending menu and stores zero in its result variable. */
    public boolean cancelChoices() {
        if (pendingChoices.isEmpty()) return false;
        variables.put(pendingChoiceVariable, "0");
        resumeAfterChoice();
        return true;
    }

    private void resumeAfterChoice() {
        int firstEvent = pendingChoiceNextEvent;
        GameEvent.Trigger trigger = pendingChoiceTrigger;
        String target = pendingChoiceTarget;
        pendingChoices.clear();
        pendingChoiceVariable = "";
        pendingChoiceNextEvent = 0;
        fireFrom(trigger, target, firstEvent);
    }

    /** Restores the last SAVE_GAME event in this in-memory simulation. */
    public boolean restoreSavedGame() {
        if (savedSceneId == null) return false;
        currentSceneId = savedSceneId;
        flags.clear(); flags.putAll(savedFlags);
        variables.clear(); variables.putAll(savedVariables);
        inventory.clear(); inventory.putAll(savedInventory);
        equipment.clear(); equipment.putAll(savedEquipment);
        party.clear(); party.addAll(savedParty);
        spawnedObjects.clear();
        spawnedTemplateIds.clear();
        removedObjects.clear();
        for (GameScene scene : project.getScenes()) for (GameObject object : scene.getObjects()) {
            int[] position = savedObjectPositions.get(object.getId());
            if (position != null) { object.setX(position[0]); object.setY(position[1]); }
        }
        return true;
    }

    public void interact(String objectId) {
        fire(GameEvent.Trigger.INTERACT, spawnedTemplateIds.getOrDefault(objectId, objectId));
    }
    public void pressButton(String buttonName) { fire(GameEvent.Trigger.BUTTON, buttonName); }

    public void moveObject(String objectId, int dx, int dy) {
        GameScene scene = currentScene();
        if (scene == null) return;
        GameObject object = scene.findObject(objectId);
        if (object == null) return;
        object.setX(clampWorldPosition((long) object.getX() + dx,
                scene.getMapPixelWidth() - runtimeObjectWidth(object)));
        object.setY(clampWorldPosition((long) object.getY() + dy,
                scene.getMapPixelHeight() - runtimeObjectHeight(object)));
        if (autoSaveEnabled) saveSnapshot();
    }

    private void fire(GameEvent.Trigger trigger, String target) {
        fireFrom(trigger, target, 0);
    }

    private void fireFrom(GameEvent.Trigger trigger, String target, int firstEvent) {
        GameScene scene = currentScene();
        if (scene == null) return;
        for (int index = firstEvent; index < scene.getEvents().size(); index++) {
            GameEvent event = scene.getEvents().get(index);
            if (event.getTrigger() != trigger) continue;
            if (!event.getTargetId().isEmpty() && !event.getTargetId().equals(target)) continue;
            if (!passesCondition(event)) continue;
            apply(event);
            if (event.getAction() == GameEvent.Action.SHOW_CHOICES) {
                pendingChoiceNextEvent = index + 1;
                pendingChoiceTrigger = trigger;
                pendingChoiceTarget = target;
                return;
            }
            if (!currentSceneId.equals(scene.getId())) return;
        }
        if (autoSaveEnabled) saveSnapshot();
    }

    private boolean passesCondition(GameEvent event) {
        String key = event.getConditionKey();
        switch (event.getCondition()) {
            case NONE: return true;
            case FLAG_TRUE: return getFlag(key);
            case FLAG_FALSE: return !getFlag(key);
            case VARIABLE_NONZERO:
                try { return Integer.parseInt(getVariable(key)) != 0; }
                catch (NumberFormatException ignored) { return false; }
            case VARIABLE_ZERO:
                try { return Integer.parseInt(getVariable(key)) == 0; }
                catch (NumberFormatException ignored) { return true; }
            case ITEM_AVAILABLE: return getItemCount(key) > 0;
            case VARIABLE_EQUALS:
            case VARIABLE_NOT_EQUALS:
            case VARIABLE_GREATER:
            case VARIABLE_LESS:
            case VARIABLE_AT_LEAST:
            case VARIABLE_AT_MOST:
                int variable;
                try { variable = Integer.parseInt(getVariable(key).isEmpty() ? "0" : getVariable(key)); }
                catch (NumberFormatException ignored) { return false; }
                int expected = event.getConditionValue();
                switch (event.getCondition()) {
                    case VARIABLE_EQUALS: return variable == expected;
                    case VARIABLE_NOT_EQUALS: return variable != expected;
                    case VARIABLE_GREATER: return variable > expected;
                    case VARIABLE_LESS: return variable < expected;
                    case VARIABLE_AT_LEAST: return variable >= expected;
                    case VARIABLE_AT_MOST: return variable <= expected;
                    default: return false;
                }
            default: return false;
        }
    }

    private void apply(GameEvent event) {
        switch (event.getAction()) {
            case SHOW_TEXT:
                lastMessage = event.getText();
                break;
            case SHOW_TEXT_FROM_TABLE:
                lastMessage = GbaRomExporter.resolveTextTableValue(project, event.getValue());
                break;
            case SHOW_CHOICES:
                lastMessage = event.getValue();
                pendingChoiceVariable = event.getObjectId();
                pendingChoices.clear();
                for (String option : event.getText().split("\\n")) {
                    String normalized = option.trim();
                    if (!normalized.isEmpty()) pendingChoices.add(normalized);
                }
                break;
            case RUN_SCRIPT:
                executeScript(event.getText());
                break;
            case SET_FLAG:
                setSharedValue(event.getValue(), 1);
                break;
            case TOGGLE_FLAG:
                setSharedValue(event.getValue(), numberValue(event.getValue()) == 0 ? 1 : 0);
                break;
            case GO_TO_SCENE:
                GameScene next = project.findScene(event.getValue());
                if (next != null) {
                    resetSceneObjects(currentSceneId);
                    resetSceneObjects(next.getId());
                    currentSceneId = next.getId();
                    fire(GameEvent.Trigger.ON_START, "");
                }
                break;
            case MOVE_OBJECT:
                String[] delta = event.getValue().split(",");
                if (delta.length == 2) {
                    String movedObject = event.getObjectId().isEmpty() ? event.getTargetId() : event.getObjectId();
                    try { moveObject(movedObject, Integer.parseInt(delta[0].trim()), Integer.parseInt(delta[1].trim())); }
                    catch (NumberFormatException ignored) { /* Un valor inválido no mueve el objeto. */ }
                }
                break;
            case START_BATTLE:
                battleRequested = true;
                break;
            case GIVE_ITEM:
                int amount = 1;
                try { amount = Math.max(1, Integer.parseInt(event.getValue().trim())); }
                catch (NumberFormatException ignored) { /* Una cantidad vacía equivale a un objeto. */ }
                String itemName = event.getObjectId().isEmpty() ? "Objeto" : event.getObjectId();
                int itemCount = numberValue(itemName) + amount;
                inventory.put(itemName, itemCount);
                setSharedValue(itemName, itemCount);
                break;
            case USE_ITEM:
                String usedItem = event.getObjectId().isEmpty() ? "Objeto" : event.getObjectId();
                int available = Math.max(0, numberValue(usedItem));
                if (available > 0) {
                    inventory.put(usedItem, available - 1);
                    setSharedValue(usedItem, available - 1);
                    GameDataTable.Record itemDefinition = GameItemCatalog.find(project, usedItem);
                    String variable = GameItemCatalog.effectVariable(itemDefinition, event.getText());
                    if (!variable.isEmpty()) {
                        int current = numberValue(variable);
                        int change = 0;
                        Integer manualEffect = null;
                        try { manualEffect = Integer.parseInt(event.getValue().trim()); }
                        catch (NumberFormatException ignored) { /* Un valor vacío consulta el catálogo. */ }
                        Integer resolvedEffect = GameItemCatalog.effectAmount(itemDefinition, manualEffect);
                        if (resolvedEffect != null) change = resolvedEffect;
                        setSharedValue(variable, current + change);
                    }
                }
                break;
            case EQUIP_ITEM:
                String equipmentItem = event.getObjectId().trim();
                String equipmentSlot = GameItemCatalog.equipmentSlot(
                        GameItemCatalog.find(project, equipmentItem), event.getText());
                int stock = Math.max(0, numberValue(equipmentItem));
                String previousItem = equipment.get(equipmentSlot);
                if (!equipmentSlot.isEmpty() && !equipmentItem.isEmpty() && stock > 0
                        && !equipmentItem.equals(previousItem)) {
                    inventory.put(equipmentItem, stock - 1);
                    setSharedValue(equipmentItem, stock - 1);
                    if (previousItem != null && !previousItem.isEmpty()) {
                        int returned = numberValue(previousItem) + 1;
                        inventory.put(previousItem, returned);
                        setSharedValue(previousItem, returned);
                    }
                    equipment.put(equipmentSlot, equipmentItem);
                }
                break;
            case ADD_CREATURE:
                String creature = event.getObjectId().isEmpty() ? "Criatura" : event.getObjectId();
                party.add(creature);
                break;
            case SET_VARIABLE:
                try { setSharedValue(event.getObjectId(), Integer.parseInt(event.getValue().trim())); }
                catch (NumberFormatException ignored) { setSharedValue(event.getObjectId(), 0); }
                break;
            case ADD_VARIABLE:
                try {
                    int current = numberValue(event.getObjectId());
                    setSharedValue(event.getObjectId(), current + Integer.parseInt(event.getValue()));
                } catch (NumberFormatException ignored) { /* Sólo se suman variables numéricas. */ }
                break;
            case SAVE_GAME:
                saveSnapshot();
                break;
            case PLAY_TONE:
                String[] tone = event.getValue().split(",");
                if (tone.length == 2) {
                    try {
                        lastToneFrequencyHz = Math.max(65, Math.min(2000, Integer.parseInt(tone[0].trim())));
                        lastToneDurationFrames = Math.max(1, Math.min(15, Integer.parseInt(tone[1].trim())));
                    } catch (NumberFormatException ignored) { /* El exportador marca como no compatible un tono inválido. */ }
                }
                break;
            case PLAY_MUSIC:
                lastMusicPattern = event.getValue();
                break;
            case PLAY_SAMPLE:
                String[] sample = event.getValue().split(",", 3);
                if (sample.length == 3) {
                    try {
                        lastSampleFrequencyHz = Math.max(65, Math.min(2000, Integer.parseInt(sample[0].trim())));
                        lastSampleDurationFrames = Math.max(1, Math.min(15, Integer.parseInt(sample[1].trim())));
                        lastSampleWaveform = sample[2];
                    } catch (NumberFormatException ignored) { /* El exportador rechaza frecuencias inválidas. */ }
                }
                break;
            case ENABLE_AUTOSAVE:
                autoSaveEnabled = true;
                saveSnapshot();
                break;
            case OPEN_INVENTORY:
                lastMessage = inventorySummary();
                break;
            case OPEN_EQUIPMENT:
                lastMessage = equipmentSummary();
                break;
            case OPEN_PARTY:
                lastMessage = partySummary();
                break;
            case SET_VARIABLE_FROM_TABLE:
                String tableValue = resolveTableValue(event.getValue());
                if (tableValue != null) {
                    try { setSharedValue(event.getObjectId(), Integer.parseInt(tableValue)); }
                    catch (NumberFormatException ignored) { setSharedValue(event.getObjectId(), 0); }
                }
                break;
        }
    }

    private void saveSnapshot() {
        if (project == null) return;
        savedSceneId = currentSceneId;
        savedFlags.clear(); savedFlags.putAll(flags);
        savedVariables.clear(); savedVariables.putAll(variables);
        savedInventory.clear(); savedInventory.putAll(inventory);
        savedEquipment.clear(); savedEquipment.putAll(equipment);
        savedParty.clear(); savedParty.addAll(party);
        savedObjectPositions.clear();
        for (GameScene scene : project.getScenes()) for (GameObject object : scene.getObjects()) {
            savedObjectPositions.put(object.getId(), new int[]{object.getX(), object.getY()});
        }
    }

    private void executeScript(String source) {
        GameScriptCompiler.Program program;
        try { program = GameScriptCompiler.compile(source); }
        catch (IllegalArgumentException invalid) { lastMessage = invalid.getMessage(); return; }
        List<GameScriptCompiler.Instruction> instructions = program.instructions;
        int pc = 0;
        for (int steps = 0; pc >= 0 && pc < instructions.size() && steps < GameScriptCompiler.MAX_STEPS; steps++) {
            GameScriptCompiler.Instruction instruction = instructions.get(pc);
            switch (instruction.op) {
                case SET: setScriptValue(instruction.key, instruction.value); pc++; break;
                case ADD: setScriptValue(instruction.key, numberValue(instruction.key) + instruction.value); pc++; break;
                case SUB: setScriptValue(instruction.key, numberValue(instruction.key) - instruction.value); pc++; break;
                case MUL: setScriptValue(instruction.key, numberValue(instruction.key) * instruction.value); pc++; break;
                case DIV:
                    if (instruction.value != 0) setScriptValue(instruction.key, numberValue(instruction.key) / instruction.value);
                    pc++;
                    break;
                case FLAG: setScriptValue(instruction.key, instruction.value != 0 ? 1 : 0); pc++; break;
                case TOGGLE: setScriptValue(instruction.key, getFlag(instruction.key) ? 0 : 1); pc++; break;
                case GIVE:
                    int amount = clamp16(numberValue(instruction.key) + instruction.value);
                    inventory.put(instruction.key, amount);
                    setScriptValue(instruction.key, amount);
                    pc++;
                    break;
                case JUMP: pc = instruction.target; break;
                case JUMP_IF: case JUMP_IF_EQ: case JUMP_IF_NE: case JUMP_IF_GT:
                case JUMP_IF_LT: case JUMP_IF_GE: case JUMP_IF_LE:
                    pc = compare(numberValue(instruction.key), instruction.comparison, instruction.value)
                        ? instruction.target : pc + 1; break;
                case MOVE:
                    moveScriptObject(instruction.key, instruction.value, instruction.valueY, false);
                    pc++;
                    break;
                case SETPOS:
                    moveScriptObject(instruction.key, instruction.value, instruction.valueY, true);
                    pc++;
                    break;
                case SPAWN:
                    spawnScriptObject(instruction.key, instruction.value, instruction.valueY);
                    pc++;
                    break;
                case REMOVE:
                    removeScriptObject(instruction.key);
                    pc++;
                    break;
                case SCENE:
                    GameScene next = project.findSceneByNameOrId(instruction.scene);
                    if (next != null && !next.getId().equals(currentSceneId)) {
                        resetSceneObjects(currentSceneId);
                        resetSceneObjects(next.getId());
                        currentSceneId = next.getId();
                        fire(GameEvent.Trigger.ON_START, "");
                    }
                    return;
                default: pc++;
            }
        }
    }

    private int numberValue(String key) {
        String value = variables.get(key);
        if (value != null) {
            try { return Integer.parseInt(value); }
            catch (NumberFormatException invalid) { return 0; }
        }
        if (Boolean.TRUE.equals(flags.get(key))) return 1;
        return inventory.getOrDefault(key, 0);
    }

    private void setScriptValue(String key, int rawValue) {
        int value = clamp16(rawValue);
        setSharedValue(key, value);
    }

    private void setSharedValue(String key, int value) {
        variables.put(key, Integer.toString(value));
        flags.put(key, value != 0);
        if (inventory.containsKey(key)) inventory.put(key, value);
    }

    private void moveScriptObject(String nameOrId, int x, int y, boolean absolute) {
        GameScene scene = currentScene();
        if (scene == null) return;
        GameObject object = findScriptObject(scene, nameOrId);
        if (object == null) return;
        int nextX = absolute ? x : object.getX() + x;
        int nextY = absolute ? y : object.getY() + y;
        object.setX(Math.max(0, Math.min(scene.getMapPixelWidth() - runtimeObjectWidth(object), nextX)));
        object.setY(Math.max(0, Math.min(scene.getMapPixelHeight() - runtimeObjectHeight(object), nextY)));
    }

    private void spawnScriptObject(String templateNameOrId, int x, int y) {
        GameScene scene = currentScene();
        if (scene == null) return;
        GameObject template = scene.findObjectByNameOrId(templateNameOrId);
        if (template == null || template.getKind() == GameObject.Kind.HERO) return;
        List<GameObject> spawned = spawnedObjects.computeIfAbsent(scene.getId(), ignored -> new ArrayList<>());
        if (scene.getObjects().size() + spawned.size() >= GbaRomExporter.MAX_OBJECTS) return;
        int boundedX = Math.max(0, Math.min(scene.getMapPixelWidth() - runtimeObjectWidth(template), x));
        int boundedY = Math.max(0, Math.min(scene.getMapPixelHeight() - runtimeObjectHeight(template), y));
        GameObject copy = template.copyAt(boundedX, boundedY);
        spawned.add(copy);
        spawnedTemplateIds.put(copy.getId(), template.getId());
    }

    private void removeScriptObject(String templateNameOrId) {
        GameScene scene = currentScene();
        if (scene == null) return;
        String templateId = scriptTemplateId(scene, templateNameOrId);
        if (templateId.isEmpty()) return;
        List<GameObject> spawned = spawnedObjects.get(scene.getId());
        if (spawned != null) {
            for (int i = spawned.size() - 1; i >= 0; i--) {
                GameObject candidate = spawned.get(i);
                if (templateId.equals(spawnedTemplateIds.get(candidate.getId()))) {
                    spawned.remove(i);
                    spawnedTemplateIds.remove(candidate.getId());
                    return;
                }
            }
        }
        GameObject template = scene.findObject(templateId);
        if (template != null) removedObjects.computeIfAbsent(scene.getId(), ignored -> new HashSet<>()).add(template.getId());
    }

    private GameObject findScriptObject(GameScene scene, String nameOrId) {
        String templateId = scriptTemplateId(scene, nameOrId);
        if (templateId.isEmpty()) return null;
        List<GameObject> spawned = spawnedObjects.get(scene.getId());
        if (spawned != null) {
            for (int i = spawned.size() - 1; i >= 0; i--) {
                if (templateId.equals(spawnedTemplateIds.get(spawned.get(i).getId()))) return spawned.get(i);
            }
        }
        GameObject object = scene.findObject(templateId);
        if (object == null || removedObjects.getOrDefault(scene.getId(), java.util.Collections.emptySet()).contains(object.getId())) return null;
        return object;
    }

    private String scriptTemplateId(GameScene scene, String nameOrId) {
        String spawnedTemplateId = spawnedTemplateIds.get(nameOrId);
        if (spawnedTemplateId != null) return spawnedTemplateId;
        GameObject template = scene.findObjectByNameOrId(nameOrId);
        return template == null ? "" : template.getId();
    }

    private void resetSceneObjects(String sceneId) {
        List<GameObject> spawned = spawnedObjects.remove(sceneId);
        if (spawned != null) for (GameObject object : spawned) spawnedTemplateIds.remove(object.getId());
        removedObjects.remove(sceneId);
    }

    private static int clamp16(int value) { return Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value)); }

    private static int runtimeObjectWidth(GameObject object) {
        return Math.max(1, Math.min(GameProject.SCREEN_WIDTH, object.getWidth()));
    }

    private static int runtimeObjectHeight(GameObject object) {
        return Math.max(1, Math.min(GameProject.SCREEN_HEIGHT, object.getHeight()));
    }

    private static int clampWorldPosition(long value, int maximum) {
        return (int) Math.max(0L, Math.min(Math.max(0, maximum), value));
    }

    private static boolean compare(int actual, GameScriptCompiler.Comparison comparison, int expected) {
        switch (comparison) {
            case EQ: return actual == expected;
            case NE: return actual != expected;
            case GT: return actual > expected;
            case LT: return actual < expected;
            case GE: return actual >= expected;
            case LE: return actual <= expected;
            default: return false;
        }
    }

    private String inventorySummary() {
        StringBuilder summary = new StringBuilder("Inventario: ");
        for (Map.Entry<String, Integer> item : inventory.entrySet()) {
            if (item.getValue() <= 0) continue;
            if (summary.length() > 12) summary.append(", ");
            summary.append(item.getKey()).append(" x").append(item.getValue());
            if (summary.length() >= 60) break;
        }
        return summary.length() == 12 ? "Inventario vacío." : summary.toString();
    }

    private String partySummary() {
        if (party.isEmpty()) return "Equipo vacío.";
        StringBuilder summary = new StringBuilder("Equipo: ");
        for (String creature : party) {
            if (summary.length() > 8) summary.append(", ");
            summary.append(creature);
            if (summary.length() >= 60) break;
        }
        return summary.toString();
    }

    private String equipmentSummary() {
        if (equipment.isEmpty()) return "Sin equipo instalado.";
        StringBuilder summary = new StringBuilder("Equipo: ");
        for (Map.Entry<String, String> slot : equipment.entrySet()) {
            if (summary.length() > 8) summary.append(", ");
            summary.append(slot.getKey()).append(": ").append(slot.getValue());
            if (summary.length() >= 60) break;
        }
        return summary.toString();
    }

    private String resolveTableValue(String reference) {
        if (project == null || reference == null) return null;
        String[] parts = reference.split("\\|", 3);
        if (parts.length != 3) return null;
        for (GameDataTable table : project.getDataTables()) {
            if (!table.getId().equals(parts[0])) continue;
            for (GameDataTable.Record record : table.getRecords()) {
                if (record.getId().equals(parts[1])) return record.get(parts[2]);
            }
        }
        return null;
    }

    private GameScene currentScene() { return project == null ? null : project.findScene(currentSceneId); }
}
