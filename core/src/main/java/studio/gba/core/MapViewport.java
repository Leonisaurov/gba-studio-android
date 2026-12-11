package studio.gba.core;

/** Shared GBA canvas camera, zoom and hit geometry for projects and read-only map views. */
public final class MapViewport {
    public static final float MIN_ZOOM = 1f / 32f;
    public static final float MAX_ZOOM = 32f;

    public static final class Cells {
        public final int firstColumn, firstRow, endColumn, endRow;
        private Cells(int firstColumn, int firstRow, int endColumn, int endRow) {
            this.firstColumn = firstColumn;
            this.firstRow = firstRow;
            this.endColumn = endColumn;
            this.endRow = endRow;
        }
    }

    private final int viewWidth, viewHeight;
    public final int cameraX, cameraY, cellPixels;
    public final float zoom;

    private MapViewport(int viewWidth, int viewHeight, int cameraX, int cameraY, int cellPixels, float zoom) {
        if (cellPixels <= 0 || !(zoom >= MIN_ZOOM && zoom <= MAX_ZOOM)) {
            throw new IllegalArgumentException("Cell size or zoom outside the canvas bounds");
        }
        this.viewWidth = Math.max(1, viewWidth);
        this.viewHeight = Math.max(1, viewHeight);
        this.cameraX = Math.max(0, cameraX);
        this.cameraY = Math.max(0, cameraY);
        this.cellPixels = cellPixels;
        this.zoom = zoom;
    }

    public static MapViewport of(int viewWidth, int viewHeight, int cameraX, int cameraY, int cellPixels, float zoom) {
        return new MapViewport(viewWidth, viewHeight, cameraX, cameraY, cellPixels, zoom);
    }

    public static MapViewport forRomMap(RomMapView map, int viewWidth, int viewHeight, int cameraX, int cameraY, float zoom) {
        return of(viewWidth, viewHeight, cameraX, cameraY, map.cellPixelSize, zoom);
    }

    // The Android canvas paints in 240×160 logical display coordinates.
    // Preserve its independent axis scales when the measured view is constrained.
    public float viewScaleX() { return viewWidth / (float) GameProject.SCREEN_WIDTH; }
    public float viewScaleY() { return viewHeight / (float) GameProject.SCREEN_HEIGHT; }
    public float logicalX(float worldX) { return (worldX - cameraX) * zoom; }
    public float logicalY(float worldY) { return (worldY - cameraY) * zoom; }
    public float viewX(float worldX) { return logicalX(worldX) * viewScaleX(); }
    public float viewY(float worldY) { return logicalY(worldY) * viewScaleY(); }
    public float worldX(float viewX) { return cameraX + (viewX * GameProject.SCREEN_WIDTH / viewWidth) / zoom; }
    public float worldY(float viewY) { return cameraY + (viewY * GameProject.SCREEN_HEIGHT / viewHeight) / zoom; }

    public int columnAtWorld(float worldX) { return (int) Math.floor(worldX / cellPixels); }
    public int rowAtWorld(float worldY) { return (int) Math.floor(worldY / cellPixels); }
    public float gridStartX() { return -(cameraX % cellPixels) * zoom; }
    public float gridStartY() { return -(cameraY % cellPixels) * zoom; }
    public float gridStep() { return cellPixels * zoom; }

    /** Returns first inclusive and last exclusive cell coordinates, clipped to the map. */
    public Cells visibleCells(int columns, int rows) {
        if (columns < 0 || rows < 0) throw new IllegalArgumentException("Map dimensions must be nonnegative");
        int firstColumn = Math.min(columns, cameraX / cellPixels);
        int firstRow = Math.min(rows, cameraY / cellPixels);
        int endColumn = edge(cameraX, GameProject.SCREEN_WIDTH, columns);
        int endRow = edge(cameraY, GameProject.SCREEN_HEIGHT, rows);
        return new Cells(firstColumn, firstRow, endColumn, endRow);
    }

    private int edge(int camera, int extent, int max) {
        double halfOpenEdge = (camera + extent / (double) zoom) / cellPixels;
        return (int) Math.min(max, Math.ceil(halfOpenEdge));
    }
}
