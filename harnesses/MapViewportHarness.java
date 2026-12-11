package studio.gba.core;

import java.util.Collections;

/** Existing project geometry and the ROM projection use the same coordinate transforms. */
public final class MapViewportHarness {
    private static int checks;

    private static void check(boolean ok, String reason) {
        checks++;
        if (!ok) throw new AssertionError(reason);
    }

    private static boolean close(float a, float b) {
        return Math.abs(a - b) < 0.002f;
    }

    private static void projectParity() {
        int step = GameScene.TILE_SIZE;
        for (int width : new int[]{0, 1, 179, 240, 923})
            for (int height : new int[]{0, 1, 131, 160, 587})
                for (int x : new int[]{0, 1, 7, 130, 240, 1137})
                    for (int y : new int[]{0, 1, 7, 30, 160, 1137}) {
                        MapViewport v = MapViewport.of(width, height, x, y, step, 1);
                        for (float p : new float[]{-3, -0.25f, 0, 0.1f, 19.25f, 151, 600}) {
                            float oldX = x + p * GameProject.SCREEN_WIDTH / Math.max(1f, width);
                            float oldY = y + p * GameProject.SCREEN_HEIGHT / Math.max(1f, height);
                            check(v.worldX(p) == oldX && v.worldY(p) == oldY, "project touch mapping drift");
                            if (oldX >= 0 && oldY >= 0)
                                check(v.columnAtWorld(oldX) == (int) oldX / step &&
                                      v.rowAtWorld(oldY) == (int) oldY / step, "project paint tile drift");
                        }
                        check(v.gridStep() == step && v.gridStartX() == -(x % step) &&
                              v.gridStartY() == -(y % step), "project grid drift");
                        for (int map : new int[]{0, 10, 29, 90, 160}) {
                            MapViewport.Cells cells = v.visibleCells(map, map);
                            check(cells.firstColumn == Math.min(map, x / step) &&
                                  cells.firstRow == Math.min(map, y / step), "project lower cull drift");
                            check(cells.endColumn == Math.min(map, (x + 240 + step - 1) / step) &&
                                  cells.endRow == Math.min(map, (y + 160 + step - 1) / step),
                                  "project upper cull drift");
                        }
                    }
        MapViewport origin = MapViewport.of(480, 320, -20, -10, step, 1);
        check(origin.cameraX == 0 && origin.cameraY == 0 &&
              origin.columnAtWorld(origin.worldX(-0.25f)) == -1 &&
              origin.rowAtWorld(origin.worldY(-0.25f)) == -1, "touch outside must not paint the first tile");
    }

    private static void readOnlyGeometry() {
        // The model here contains no external data or claim about a retail root.
        RomMapView map = new RomMapView("Synthetic", 16, 9, null, Collections.emptyList(), Collections.emptyList());
        for (int width : new int[]{132, 240, 335, 720})
            for (int height : new int[]{85, 160, 284, 640})
                for (float zoom : new float[]{0.125f, 0.5f, 1, 2, 5.5f, 16})
                    for (int camera : new int[]{0, 1, 15, 79, 144, 244, 340}) {
                        MapViewport v = MapViewport.forRomMap(map, width, height, camera, camera, zoom);
                        check(v.gridStep() == 16 * zoom && v.gridStartX() == -(camera % 16) * zoom &&
                              v.gridStartY() == -(camera % 16) * zoom, "ROM grid is not one metatile");
                        for (float p : new float[]{-3.5f, 0, 0.25f, 16, 63.5f, 139, 246}) {
                            check(close(v.worldX(v.viewX(p)), p) && close(v.worldY(v.viewY(p)), p),
                                  "ROM viewport transform is not reversible");
                        }
                        MapViewport.Cells visible = v.visibleCells(map.width, map.height);
                        for (int c = 0; c < map.width; c++) {
                            boolean intersects = v.logicalX(c * 16) < 240 && v.logicalX((c + 1) * 16) > 0;
                            check(intersects == (c >= visible.firstColumn && c < visible.endColumn),
                                  "ROM horizontal culling does not match drawing");
                        }
                        for (int r = 0; r < map.height; r++) {
                            boolean intersects = v.logicalY(r * 16) < 160 && v.logicalY((r + 1) * 16) > 0;
                            check(intersects == (r >= visible.firstRow && r < visible.endRow),
                                  "ROM vertical culling does not match drawing");
                        }
                        check(v.columnAtWorld(16) == 1 && v.columnAtWorld(15.99f) == 0 &&
                              v.rowAtWorld(16) == 1 && v.rowAtWorld(15.99f) == 0, "ROM half-open cells");
                    }
        MapViewport v = MapViewport.forRomMap(map, 372, 246, Integer.MAX_VALUE, Integer.MAX_VALUE, 1f);
        MapViewport.Cells offscreen = v.visibleCells(map.width, map.height);
        check(offscreen.firstColumn == offscreen.endColumn && offscreen.firstRow == offscreen.endRow,
              "no drawn cells when camera is beyond layout");
        for (float invalid : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY, 64}) {
            try {
                MapViewport.forRomMap(map, 240, 160, 0, 0, invalid);
                throw new AssertionError("invalid zoom accepted");
            } catch (IllegalArgumentException expected) { checks++; }
        }
    }

    public static void main(String[] args) {
        projectParity();
        readOnlyGeometry();
        System.out.println("PASS shared map viewport: " + checks + " transform, cull and paint geometry checks");
    }
}
