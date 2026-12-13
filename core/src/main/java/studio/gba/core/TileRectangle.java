package studio.gba.core;

/** A bounded inclusive selection shared by the project and imported-map editing tools. */
public final class TileRectangle {
    public final int left, top, right, bottom;
    private TileRectangle(int x0, int y0, int x1, int y1) {
        left = Math.min(x0, x1);
        top = Math.min(y0, y1);
        right = Math.max(x0, x1);
        bottom = Math.max(y0, y1);
    }

    public static TileRectangle inside(int width, int height, int x0, int y0, int x1, int y1) {
        if (x0 < 0 || x1 < 0 || y0 < 0 || y1 < 0 || x0 >= width || x1 >= width
                || y0 >= height || y1 >= height) return null;
        return new TileRectangle(x0, y0, x1, y1);
    }

    public int columns() { return right - left + 1; }
    public int rows() { return bottom - top + 1; }
}
