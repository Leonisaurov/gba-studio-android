package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only event locations, not a simulation of scripts or permission to edit. */
public final class RomMapEventIndex {
    public enum Location { DEFINED_CELL, UNDEFINED_CELL, OUTSIDE_LAYOUT, DISAGREES_WITH_MAP }

    public static final class Entry {
        public final RomMapView.Overlay overlay;
        public final Location location;

        private Entry(RomMapView.Overlay overlay, Location location) {
            this.overlay = overlay;
            this.location = location;
        }
    }

    public static final class Footprint {
        public final int x0, y0, x1, y1;
        public final int confirmedCells, stackedCells;
        public final List<Entry> confirmed, unresolvedInSelection, outsideLayout;

        private Footprint(int x0, int y0, int x1, int y1, int confirmedCells, int stackedCells,
                          List<Entry> confirmed, List<Entry> unresolved, List<Entry> outside) {
            this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1;
            this.confirmedCells = confirmedCells; this.stackedCells = stackedCells;
            this.confirmed = Collections.unmodifiableList(confirmed);
            unresolvedInSelection = Collections.unmodifiableList(unresolved);
            outsideLayout = Collections.unmodifiableList(outside);
        }
    }

    public final List<Entry> entries;
    public final List<Entry> unplaced;
    private final Map<Long, List<Entry>> byCell;
    private final int width, height;

    public RomMapEventIndex(RomMapView map) {
        width = map.width;
        height = map.height;
        List<Entry> all = new ArrayList<>();
        List<Entry> unresolved = new ArrayList<>();
        Map<Long, List<Entry>> positions = new HashMap<>();
        for (RomMapView.Overlay overlay : map.overlays) {
            boolean inside = inLayout(overlay.x, overlay.y);
            Location location;
            if (inside != overlay.inMap) location = Location.DISAGREES_WITH_MAP;
            else if (!inside) location = Location.OUTSIDE_LAYOUT;
            else if (!map.cell(overlay.x, overlay.y).defined) location = Location.UNDEFINED_CELL;
            else location = Location.DEFINED_CELL;
            Entry entry = new Entry(overlay, location);
            all.add(entry);
            if (location != Location.DEFINED_CELL) unresolved.add(entry);
            // Undefined terrain may still carry meaningful static events. Keep the record
            // visible, but never place an inconsistent or out-of-bounds record on the grid.
            if (location == Location.DEFINED_CELL || location == Location.UNDEFINED_CELL) {
                positions.computeIfAbsent(key(overlay.x, overlay.y), ignored -> new ArrayList<>()).add(entry);
            }
        }
        positions.replaceAll((ignored, list) -> Collections.unmodifiableList(list));
        byCell = Collections.unmodifiableMap(positions);
        entries = Collections.unmodifiableList(all);
        unplaced = Collections.unmodifiableList(unresolved);
    }

    /** Source order, preserving stacked entries and elevations rather than picking a winner. */
    public List<Entry> at(int x, int y) {
        return byCell.getOrDefault(key(x, y), Collections.emptyList());
    }

    /**
     * Read-only spatial footprint of static records for two inclusive corners.
     * A contradictory record with in-bounds coordinates is still reported, but
     * never promoted to a confirmed placement. No statement about scripts,
     * collision or permission to edit follows from an empty result.
     */
    public Footprint footprint(int ax, int ay, int bx, int by) {
        if (!inLayout(ax, ay) || !inLayout(bx, by))
            throw new IndexOutOfBoundsException("Selección de eventos fuera del mapa");
        int x0 = Math.min(ax, bx), x1 = Math.max(ax, bx);
        int y0 = Math.min(ay, by), y1 = Math.max(ay, by);
        List<Entry> confirmed = new ArrayList<>();
        List<Entry> unresolved = new ArrayList<>();
        List<Entry> outside = new ArrayList<>();
        Map<Long, Integer> counts = new HashMap<>();
        int stacked = 0;
        for (Entry entry : entries) {
            int x = entry.overlay.x, y = entry.overlay.y;
            if (!inLayout(x, y)) outside.add(entry);
            else if (x >= x0 && x <= x1 && y >= y0 && y <= y1) {
                if (entry.location != Location.DEFINED_CELL) unresolved.add(entry);
                else {
                    confirmed.add(entry);
                    if (counts.merge(key(x, y), 1, Integer::sum) == 2) stacked++;
                }
            }
        }
        return new Footprint(x0, y0, x1, y1, counts.size(), stacked, confirmed, unresolved, outside);
    }

    private boolean inLayout(int x, int y) {
        return x >= 0 && x < width && y >= 0 && y < height;
    }

    private static long key(int x, int y) {
        return ((long) y << 32) | (x & 0xffffffffL);
    }
}
