package studio.gba.core;

import java.util.Collections;
import java.util.List;

/** Dialog-local read-only selection. Call cancel before programmatic cell focus. */
public final class RomMapEventAreaSelection {
    private enum Phase { INACTIVE, START, END, COMPLETE }
    private final RomMapEventInspector events;
    private final List<RomMapNavigation.IncomingWarp> incoming;
    private Phase phase = Phase.INACTIVE;
    private int x0, y0;
    private long revision;
    private TileRectangle preview;
    private RomMapEventInspector.AreaTerrain terrain;
    private List<RomMapEventInspector.PlacedEvent> confirmedRows = Collections.emptyList();

    public RomMapEventAreaSelection(RomMapEventInspector events) {
        this(events, Collections.emptyList());
    }

    public RomMapEventAreaSelection(RomMapEventInspector events, List<RomMapNavigation.IncomingWarp> incoming) {
        this.events = events;
        this.incoming = List.copyOf(incoming);
    }

    /** Invalidates dialog receipts even if an area is cleared or the same corners are tapped again. */
    public long revision() { return revision; }

    public boolean complete() { return phase == Phase.COMPLETE; }
    public boolean active() { return phase != Phase.INACTIVE; }
    public TileRectangle preview() { return preview; }
    public List<RomMapEventInspector.PlacedEvent> confirmedRows() { return confirmedRows; }
    public List<RomMapEventInspector.AreaMetatile> terrainRows() {
        return terrain == null ? Collections.emptyList() : terrain.tiles;
    }

    public static final int VARIANT_PAGE_SIZE = 32;

    /** Exact raw-word matches, in reading order, for the current selection only. */
    public List<RomMapView.Cell> variantCells(RomMapEventInspector.AreaVariant variant, int page) {
        if (!complete() || variant == null || page < 0
                || page > (variant.local.count - 1) / VARIANT_PAGE_SIZE) return Collections.emptyList();
        for (var tile : terrain.tiles) {
            if (tile.local.metatileId == variant.local.first.metatileId && tile.variants.contains(variant))
                return events.exactCells(preview, variant.local.first.raw, page * VARIANT_PAGE_SIZE, VARIANT_PAGE_SIZE);
        }
        return Collections.emptyList();
    }

    public List<RomMapNavigation.IncomingWarp> incomingRows() {
        if (phase != Phase.COMPLETE) return Collections.emptyList();
        var matches = new java.util.ArrayList<RomMapNavigation.IncomingWarp>();
        for (var row : incoming) if (row.x >= preview.left && row.x <= preview.right
                && row.y >= preview.top && row.y <= preview.bottom) matches.add(row);
        return Collections.unmodifiableList(matches);
    }

    public void begin() {
        revision++;
        preview = null;
        terrain = null;
        confirmedRows = Collections.emptyList();
        phase = Phase.START;
    }

    public void cancel() {
        revision++;
        preview = null;
        terrain = null;
        confirmedRows = Collections.emptyList();
        phase = Phase.INACTIVE;
    }

    /** False means this is not an in-bounds user tap for a pending corner. */
    public boolean capture(int x, int y) {
        if (phase != Phase.START && phase != Phase.END) return false;
        boolean first = phase == Phase.START;
        var rectangle = TileRectangle.inside(events.width, events.height, first ? x : x0, first ? y : y0, x, y);
        if (rectangle == null) return false;
        revision++;
        preview = rectangle;
        if (first) {
            x0 = x; y0 = y;
            phase = Phase.END;
        } else {
            confirmedRows = events.placedInside(preview);
            terrain = events.terrainInside(preview);
            phase = Phase.COMPLETE;
        }
        return true;
    }

    public String label() {
        switch (phase) {
            case START: return "Toca la primera esquina.";
            case END: return "Primera esquina: " + x0 + ", " + y0 + ". Toca la segunda.";
            case COMPLETE:
                return "Área de " + preview.columns() + " × " + preview.rows() + " · Solo lectura\n"
                        + events.describeFootprint(preview.left, preview.top, preview.right, preview.bottom)
                        + "\nTipos de metatile: " + terrain.tiles.size() + " · Casillas sin definir: " + terrain.undefinedCells
                        + "\nAccesos estáticos entrantes confirmados: " + incomingRows().size();
            default: return "";
        }
    }
}
