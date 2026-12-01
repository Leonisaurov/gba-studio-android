package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class GameScene {
    public static final int TILE_SIZE = 8;
    public static final int TILE_MAP_WIDTH = GameProject.SCREEN_WIDTH / TILE_SIZE;
    public static final int TILE_MAP_HEIGHT = GameProject.SCREEN_HEIGHT / TILE_SIZE;
    public static final int TILE_MAP_CELLS = TILE_MAP_WIDTH * TILE_MAP_HEIGHT;
    private final String id;
    private String name;
    private String backgroundColor;
    private final List<GameObject> objects = new ArrayList<>();
    private final List<GameEvent> events = new ArrayList<>();
    private final int[] tileMap = new int[TILE_MAP_CELLS];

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
    public int[] getTileMap() { return tileMap; }

    public int getTileAt(int column, int row) {
        if (column < 0 || column >= TILE_MAP_WIDTH || row < 0 || row >= TILE_MAP_HEIGHT) return 0;
        return tileMap[row * TILE_MAP_WIDTH + column];
    }

    public boolean setTileAt(int column, int row, int tileIndex) {
        if (column < 0 || column >= TILE_MAP_WIDTH || row < 0 || row >= TILE_MAP_HEIGHT || tileIndex < 0 || tileIndex > GameProject.MAX_TILES) return false;
        tileMap[row * TILE_MAP_WIDTH + column] = tileIndex;
        return true;
    }

    public GameObject findObject(String objectId) {
        for (GameObject object : objects) if (object.getId().equals(objectId)) return object;
        return null;
    }

    public GameObject findObjectByNameOrId(String nameOrId) {
        if (nameOrId == null) return null;
        for (GameObject object : objects) {
            if (object.getId().equals(nameOrId) || object.getName().equalsIgnoreCase(nameOrId.trim())) return object;
        }
        return null;
    }
}
