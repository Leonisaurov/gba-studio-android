package studio.gba.core;

import java.util.Arrays;

/** Atomic rectangular edit for an authored project scene. Owned by the editor thread. */
public final class SceneTileFill {
    private final GameScene scene;
    private final int[] storage, before;
    private final int stride, height, tile;
    private final TileRectangle area;
    private boolean undone;

    private SceneTileFill(GameScene scene, TileRectangle area, int tile) {
        this.scene = scene;
        this.area = area;
        this.tile = tile;
        stride = scene.getMapWidth();
        height = scene.getMapHeight();
        storage = scene.getTileMap();
        before = new int[area.columns() * area.rows()];
    }

    public static SceneTileFill apply(GameProject project, GameScene scene, TileRectangle area, int tile) {
        if (project == null || scene == null || !project.getScenes().contains(scene) || area == null
                || area.right >= scene.getMapWidth() || area.bottom >= scene.getMapHeight()
                || tile < 0 || tile > project.getTiles().size() || tile > GameProject.MAX_TILES) return null;
        SceneTileFill change = new SceneTileFill(scene, area, tile);
        boolean changed = false;
        for (int row = area.top; row <= area.bottom; row++) {
            int start = change.start(row);
            System.arraycopy(change.storage, start, change.before, change.saved(row), area.columns());
            for (int col = 0; col < area.columns(); col++) changed |= change.storage[start + col] != tile;
        }
        if (!changed) return null;
        for (int row = area.top; row <= area.bottom; row++)
            Arrays.fill(change.storage, change.start(row), change.start(row) + area.columns(), tile);
        return change;
    }

    public boolean undo() {
        if (undone || scene.getTileMap() != storage || scene.getMapWidth() != stride
                || scene.getMapHeight() != height) return false;
        for (int row = area.top; row <= area.bottom; row++) {
            int start = start(row);
            for (int col = 0; col < area.columns(); col++) if (storage[start + col] != tile) return false;
        }
        for (int row = area.top; row <= area.bottom; row++)
            System.arraycopy(before, saved(row), storage, start(row), area.columns());
        undone = true;
        return true;
    }

    private int start(int row) { return row * stride + area.left; }
    private int saved(int row) { return (row - area.top) * area.columns(); }
}
