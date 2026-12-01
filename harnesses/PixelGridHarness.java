package studio.gba.harness;

import studio.gba.core.PixelGrid;

public final class PixelGridHarness {
    public static void main(String[] args) {
        assert PixelGrid.movedPastTouchSlop(10, 10, 15, 10, 8) == false;
        assert PixelGrid.movedPastTouchSlop(10, 10, 18, 10, 8);

        // Each move is measured from the original touch point, not the last frame.
        assert PixelGrid.dragPosition(16, 12, 16, 240) == 32;
        assert PixelGrid.dragPosition(16, 20, 16, 240) == 40;
        assert PixelGrid.dragPosition(8, -99, 16, 240) == 0;
        assert PixelGrid.dragPosition(216, 80, 24, 240) == 216;
        assert PixelGrid.snapToGrid(37, 240) == 40;

        System.out.println("PixelGridHarness: OK — umbral táctil, arrastre absoluto y límites de escena.");
    }
}
