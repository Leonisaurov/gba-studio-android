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

    public final List<Entry> entries;
    public final List<Entry> unplaced;
    private final Map<Long, List<Entry>> byCell;

    public RomMapEventIndex(RomMapView map) {
        List<Entry> all = new ArrayList<>();
        List<Entry> unresolved = new ArrayList<>();
        Map<Long, List<Entry>> positions = new HashMap<>();
        for (RomMapView.Overlay overlay : map.overlays) {
            boolean inside = overlay.x >= 0 && overlay.x < map.width
                    && overlay.y >= 0 && overlay.y < map.height;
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

    private static long key(int x, int y) {
        return ((long) y << 32) | (x & 0xffffffffL);
    }
}
