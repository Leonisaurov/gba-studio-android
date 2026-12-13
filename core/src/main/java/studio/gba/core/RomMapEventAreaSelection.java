package studio.gba.core;

/** Dialog-local read-only selection. Call cancel before programmatic cell focus. */
public final class RomMapEventAreaSelection {
    private enum Phase { INACTIVE, START, END, COMPLETE }
    private final RomMapEventInspector events;
    private Phase phase = Phase.INACTIVE;
    private int x0, y0;
    private TileRectangle preview;

    public RomMapEventAreaSelection(RomMapEventInspector events) {
        this.events = events;
    }

    public boolean active() { return phase != Phase.INACTIVE; }
    public TileRectangle preview() { return preview; }

    public void begin() {
        preview = null;
        phase = Phase.START;
    }

    public void cancel() {
        preview = null;
        phase = Phase.INACTIVE;
    }

    /** False means this is not an in-bounds user tap for a pending corner. */
    public boolean capture(int x, int y) {
        if (phase != Phase.START && phase != Phase.END) return false;
        boolean first = phase == Phase.START;
        var rectangle = TileRectangle.inside(events.width, events.height, first ? x : x0, first ? y : y0, x, y);
        if (rectangle == null) return false;
        preview = rectangle;
        if (first) {
            x0 = x; y0 = y;
            phase = Phase.END;
        } else phase = Phase.COMPLETE;
        return true;
    }

    public String label() {
        switch (phase) {
            case START: return "Toca la primera esquina.";
            case END: return "Primera esquina: " + x0 + ", " + y0 + ". Toca la segunda.";
            case COMPLETE:
                return "Área de " + preview.columns() + " × " + preview.rows() + " · Solo lectura\n"
                        + events.describeFootprint(preview.left, preview.top, preview.right, preview.bottom);
            default: return "";
        }
    }
}
