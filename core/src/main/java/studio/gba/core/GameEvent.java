package studio.gba.core;

import java.util.UUID;

/** Regla visual: un disparador activa una acción dentro de una escena. */
public final class GameEvent {
    public enum Trigger { ON_START, INTERACT, BUTTON }
    public enum Action { SHOW_TEXT, SET_FLAG, TOGGLE_FLAG, GO_TO_SCENE, MOVE_OBJECT, START_BATTLE, GIVE_ITEM, ADD_CREATURE, SET_VARIABLE, ADD_VARIABLE, SAVE_GAME, PLAY_TONE, PLAY_MUSIC, PLAY_SAMPLE, ENABLE_AUTOSAVE, OPEN_INVENTORY, OPEN_PARTY, SET_VARIABLE_FROM_TABLE }
    public enum Condition { NONE, FLAG_TRUE, FLAG_FALSE, VARIABLE_NONZERO, VARIABLE_ZERO, ITEM_AVAILABLE }

    private final String id;
    private Trigger trigger;
    private Action action;
    private String targetId;
    private String objectId;
    private String value;
    private String text;
    private Condition condition;
    private String conditionKey;

    public GameEvent(String id, Trigger trigger, Action action, String targetId, String value, String text) {
        this(id, trigger, action, targetId, value, text, "");
    }

    public GameEvent(String id, Trigger trigger, Action action, String targetId, String value, String text, String objectId) {
        this(id, trigger, action, targetId, value, text, objectId, Condition.NONE, "");
    }

    public GameEvent(String id, Trigger trigger, Action action, String targetId, String value,
                     String text, String objectId, Condition condition, String conditionKey) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.trigger = trigger == null ? Trigger.INTERACT : trigger;
        this.action = action == null ? Action.SHOW_TEXT : action;
        this.targetId = targetId == null ? "" : targetId;
        this.objectId = objectId == null ? "" : objectId;
        this.value = value == null ? "" : value;
        this.text = text == null ? "" : text;
        this.condition = condition == null ? Condition.NONE : condition;
        this.conditionKey = conditionKey == null ? "" : conditionKey;
    }

    public String getId() { return id; }
    public Trigger getTrigger() { return trigger; }
    public void setTrigger(Trigger trigger) { if (trigger != null) this.trigger = trigger; }
    public Action getAction() { return action; }
    public void setAction(Action action) { if (action != null) this.action = action; }
    public String getTargetId() { return targetId; }
    public void setTargetId(String targetId) { this.targetId = targetId == null ? "" : targetId; }
    public String getObjectId() { return objectId; }
    public void setObjectId(String objectId) { this.objectId = objectId == null ? "" : objectId; }
    public String getValue() { return value; }
    public void setValue(String value) { this.value = value == null ? "" : value; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text == null ? "" : text; }
    public Condition getCondition() { return condition; }
    public String getConditionKey() { return conditionKey; }
    public void setCondition(Condition condition, String key) {
        this.condition = condition == null ? Condition.NONE : condition;
        this.conditionKey = this.condition == Condition.NONE || key == null ? "" : key.trim();
    }
}
