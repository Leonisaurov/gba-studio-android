import studio.gba.core.MapTapGesture;

public final class MapTapGestureHarness {
    private static void check(boolean yes, String label) {
        if (!yes) throw new AssertionError(label);
    }

    public static void main(String[] args) {
        var tap = new MapTapGesture(6f);
        check(!tap.end(0, 20, 20), "up without down");
        tap.begin(3, 20, 20);
        tap.sample(3, 23, 24);
        check(tap.end(3, 20, 20), "jitter inside slop");
        check(!tap.end(3, 20, 20), "one receipt per gesture");
        tap.begin(3, 20, 20);
        tap.sample(3, 60, 20);
        tap.sample(3, 20, 20);
        check(!tap.end(3, 20, 20), "a drag cannot become a tap by returning");
        tap.begin(3, 20, 20);
        check(!tap.end(3, 60, 20), "release outside slop");
        tap.begin(3, 20, 20);
        tap.cancel();
        check(!tap.end(3, 20, 20), "cancel or second pointer");
        tap.begin(3, 20, 20);
        tap.sample(4, 20, 20);
        check(!tap.end(3, 20, 20), "pointer changed mid-gesture");
        tap.begin(3, 20, 20);
        check(!tap.end(4, 20, 20), "different pointer released");
        tap.begin(4, 22, 25);
        check(tap.end(4, 22, 25), "new tap after cancellation");
        System.out.println("ROM_MAP_TAP_GESTURE_BOUNDS_CANCEL_POINTER_OK");
    }
}
