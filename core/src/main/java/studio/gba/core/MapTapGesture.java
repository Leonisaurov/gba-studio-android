package studio.gba.core;

/** A single-pointer tap that cannot become valid again after leaving touch slop. */
public final class MapTapGesture {
    private int pointer = -1;
    private float downX, downY;
    private final float slop;

    public MapTapGesture(float slop) {
        this.slop = slop;
    }

    public void begin(int id, float x, float y) {
        pointer = id;
        downX = x;
        downY = y;
    }

    public void sample(int id, float x, float y) {
        if (pointer != id || PixelGrid.movedPastTouchSlop(downX, downY, x, y, slop)) cancel();
    }

    public boolean end(int id, float x, float y) {
        sample(id, x, y);
        boolean tapped = pointer >= 0;
        cancel();
        return tapped;
    }

    public void cancel() {
        pointer = -1;
    }
}
