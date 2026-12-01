package studio.gba.core;

/** Pixel-grid math shared by the editor and its Java harnesses. */
public final class PixelGrid {
    private static final int GRID_SIZE = 8;

    private PixelGrid() { }

    public static int snapToGrid(float value, int maxValue) {
        int maximum = Math.max(0, maxValue);
        int snapped = Math.round(value / GRID_SIZE) * GRID_SIZE;
        return Math.max(0, Math.min(maximum, snapped));
    }

    public static int dragPosition(float startPosition, float pointerDelta, int objectSize, int screenSize) {
        int maximum = Math.max(0, screenSize - Math.max(0, objectSize));
        return snapToGrid(startPosition + pointerDelta, maximum);
    }

    public static boolean movedPastTouchSlop(float startX, float startY,
                                             float currentX, float currentY,
                                             float touchSlop) {
        float dx = currentX - startX;
        float dy = currentY - startY;
        float threshold = Math.max(0f, touchSlop);
        return dx * dx + dy * dy >= threshold * threshold;
    }
}
