package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class GameScene {
    private final String id;
    private String name;
    private String backgroundColor;
    private final List<GameObject> objects = new ArrayList<>();
    private final List<GameEvent> events = new ArrayList<>();

    public GameScene(String id, String name, String backgroundColor) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.name = name == null ? "Escena" : name;
        this.backgroundColor = backgroundColor == null ? "#17122A" : backgroundColor;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name == null ? "Escena" : name; }
    public String getBackgroundColor() { return backgroundColor; }
    public void setBackgroundColor(String color) { if (color != null) this.backgroundColor = color; }
    public List<GameObject> getObjects() { return objects; }
    public List<GameEvent> getEvents() { return events; }

    public GameObject findObject(String objectId) {
        for (GameObject object : objects) if (object.getId().equals(objectId)) return object;
        return null;
    }
}
