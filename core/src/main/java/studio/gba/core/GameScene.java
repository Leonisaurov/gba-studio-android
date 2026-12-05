package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class GameScene {
    public static final int TILE_SIZE = 8;
    /** Default screen-sized map retained for older projects. */
    public static final int TILE_MAP_WIDTH = GameProject.SCREEN_WIDTH / TILE_SIZE;
    public static final int TILE_MAP_HEIGHT = GameProject.SCREEN_HEIGHT / TILE_SIZE;
    public static final int TILE_MAP_CELLS = TILE_MAP_WIDTH * TILE_MAP_HEIGHT;
    /** Maximum serialized map capacity supported by the GBA runtime. */
    public static final int MAX_TILE_MAP_WIDTH = 240;
    public static final int MAX_TILE_MAP_HEIGHT = 160;
    public static final int MAX_TILE_MAP_CELLS = MAX_TILE_MAP_WIDTH * MAX_TILE_MAP_HEIGHT;
    private final String id;
    private String name;
    private String backgroundColor;
    private final List<GameObject> objects = new ArrayList<>();
    private final List<GameEvent> events = new ArrayList<>();
    private int mapWidth = TILE_MAP_WIDTH;
    private int mapHeight = TILE_MAP_HEIGHT;
    private int[] tileMap = new int[TILE_MAP_CELLS];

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
    public int getMapWidth() { return mapWidth; }
    public int getMapHeight() { return mapHeight; }
    public int getMapPixelWidth() { return mapWidth * TILE_SIZE; }
    public int getMapPixelHeight() { return mapHeight * TILE_SIZE; }

    /** Resizes the world map, preserving the top-left overlap. */
    public void setMapSize(int width, int height) {
        if (width < 1 || width > MAX_TILE_MAP_WIDTH || height < 1 || height > MAX_TILE_MAP_HEIGHT) {
            throw new IllegalArgumentException("El mapa debe medir entre 1×1 y "
                    + MAX_TILE_MAP_WIDTH + "×" + MAX_TILE_MAP_HEIGHT + " tiles.");
        }
        if (width == mapWidth && height == mapHeight) return;
        int[] resized = new int[width * height];
        int copyWidth = Math.min(width, mapWidth);
        int copyHeight = Math.min(height, mapHeight);
        for (int row = 0; row < copyHeight; row++) {
            System.arraycopy(tileMap, row * mapWidth, resized, row * width, copyWidth);
        }
        tileMap = resized;
        mapWidth = width;
        mapHeight = height;
    }

    public int getTileAt(int column, int row) {
        if (column < 0 || column >= mapWidth || row < 0 || row >= mapHeight) return 0;
        return tileMap[row * mapWidth + column];
    }

    public boolean setTileAt(int column, int row, int tileIndex) {
        if (column < 0 || column >= mapWidth || row < 0 || row >= mapHeight || tileIndex < 0 || tileIndex > GameProject.MAX_TILES) return false;
        tileMap[row * mapWidth + column] = tileIndex;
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
