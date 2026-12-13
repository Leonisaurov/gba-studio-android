package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Read-only use of metatile IDs in one grid; no cross-map, tile-art or movement inference. */
public final class RomMapTileUsageIndex {
    private static final int IDS = 1 << 10;
    public final int undefinedCells;
    public final List<Usage> rows;
    private final Usage[] byId = new Usage[IDS];

    public static final class Variant {
        public final int collision, elevation, count;
        public final RomMapView.Cell first;

        private Variant(Count observed) {
            first = observed.first;
            collision = first.collision;
            elevation = first.elevation;
            count = observed.total;
        }
    }

    public static final class Usage {
        public final int metatileId, count;
        public final RomMapView.Cell first;
        public final List<Variant> variants;

        private Usage(Count observed, List<Variant> variants) {
            first = observed.first;
            metatileId = first.metatileId;
            count = observed.total;
            this.variants = Collections.unmodifiableList(variants);
        }
    }

    private static final class Count {
        final RomMapView.Cell first;
        int total;

        Count(RomMapView.Cell first) {
            this.first = first;
        }
    }

    public RomMapTileUsageIndex(RomMapView view) {
        Objects.requireNonNull(view, "map");
        int missing = 0;
        Count[] totals = new Count[IDS];
        Map<Integer, Count> exact = new HashMap<>();
        for (int y = 0; y < view.height; y++) for (int x = 0; x < view.width; x++) {
            RomMapView.Cell cell = view.cell(x, y);
            if (!cell.defined) {
                missing++;
                continue;
            }
            int id = cell.metatileId;
            if (totals[id] == null) totals[id] = new Count(cell);
            totals[id].total++;
            exact.computeIfAbsent(cell.raw, ignored -> new Count(cell)).total++;
        }
        undefinedCells = missing;
        List<Usage> present = new ArrayList<>();
        for (int id = 0; id < IDS; id++) {
            if (totals[id] == null) continue;
            List<Variant> variants = new ArrayList<>();
            // Ordered by (elevation, collision), stable even when a map is edited.
            for (int meta = 0; meta < 64; meta++) {
                Count observed = exact.get(id | (meta << 10));
                if (observed != null) variants.add(new Variant(observed));
            }
            byId[id] = new Usage(totals[id], variants);
            present.add(byId[id]);
        }
        rows = Collections.unmodifiableList(present);
    }

    /** Null for unused IDs, including IDs outside the format's 10-bit range. */
    public Usage find(int metatileId) {
        return metatileId < 0 || metatileId >= IDS ? null : byId[metatileId];
    }
}
