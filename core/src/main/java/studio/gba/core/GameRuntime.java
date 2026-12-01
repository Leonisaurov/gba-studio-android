package studio.gba.core;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Simulador pequeño y determinista para probar eventos sin un emulador. */
public final class GameRuntime {
    private final GameProject project;
    private final Map<String, Boolean> flags = new HashMap<>();
    private final Map<String, String> variables = new HashMap<>();
    private final Map<String, Integer> inventory = new HashMap<>();
    private final List<String> party = new ArrayList<>();
    private String currentSceneId;
    private String lastMessage = "";
    private boolean battleRequested;

    public GameRuntime(GameProject project) {
        this.project = project;
        GameScene start = project == null ? null : project.getStartScene();
        currentSceneId = start == null ? "" : start.getId();
        fire(GameEvent.Trigger.ON_START, "");
    }

    public String getCurrentSceneId() { return currentSceneId; }
    public String getLastMessage() { return lastMessage; }
    public boolean getFlag(String name) { return Boolean.TRUE.equals(flags.get(name)); }
    public String getVariable(String name) { return variables.getOrDefault(name, ""); }
    public int getItemCount(String name) { return inventory.getOrDefault(name, 0); }
    public List<String> getParty() { return new ArrayList<>(party); }
    public boolean consumeBattleRequest() { boolean requested = battleRequested; battleRequested = false; return requested; }

    public void interact(String objectId) { fire(GameEvent.Trigger.INTERACT, objectId); }
    public void pressButton(String buttonName) { fire(GameEvent.Trigger.BUTTON, buttonName); }

    public void moveObject(String objectId, int dx, int dy) {
        GameScene scene = currentScene();
        if (scene == null) return;
        GameObject object = scene.findObject(objectId);
        if (object == null) return;
        object.setX(Math.max(0, Math.min(GameProject.SCREEN_WIDTH - object.getWidth(), object.getX() + dx)));
        object.setY(Math.max(0, Math.min(GameProject.SCREEN_HEIGHT - object.getHeight(), object.getY() + dy)));
    }

    private void fire(GameEvent.Trigger trigger, String target) {
        GameScene scene = currentScene();
        if (scene == null) return;
        for (GameEvent event : scene.getEvents()) {
            if (event.getTrigger() != trigger) continue;
            if (!event.getTargetId().isEmpty() && !event.getTargetId().equals(target)) continue;
            apply(event);
            if (!currentSceneId.equals(scene.getId())) return;
        }
    }

    private void apply(GameEvent event) {
        switch (event.getAction()) {
            case SHOW_TEXT:
                lastMessage = event.getText();
                break;
            case SET_FLAG:
                flags.put(event.getValue(), true);
                break;
            case TOGGLE_FLAG:
                flags.put(event.getValue(), !Boolean.TRUE.equals(flags.get(event.getValue())));
                break;
            case GO_TO_SCENE:
                GameScene next = project.findScene(event.getValue());
                if (next != null) {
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
                inventory.put(itemName, inventory.getOrDefault(itemName, 0) + amount);
                break;
            case ADD_CREATURE:
                String creature = event.getObjectId().isEmpty() ? "Criatura" : event.getObjectId();
                party.add(creature);
                break;
            case SET_VARIABLE:
                variables.put(event.getObjectId(), event.getValue());
                break;
            case ADD_VARIABLE:
                try {
                    int current = Integer.parseInt(variables.getOrDefault(event.getObjectId(), "0"));
                    variables.put(event.getObjectId(), String.valueOf(current + Integer.parseInt(event.getValue())));
                } catch (NumberFormatException ignored) { /* Sólo se suman variables numéricas. */ }
                break;
        }
    }

    private GameScene currentScene() { return project == null ? null : project.findScene(currentSceneId); }
}
