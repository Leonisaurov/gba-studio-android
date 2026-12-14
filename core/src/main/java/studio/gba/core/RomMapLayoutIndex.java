package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only storage aliases within one verified catalog, not permission to mutate the ROM. */
public final class RomMapLayoutIndex {
    public enum Relation {
        SHARED_LAYOUT_RECORD, SAME_GRID_BYTES, OVERLAPPING_GRID_BYTES
    }

    public static final class Peer {
        public final FireRedMapCatalog.Entry map;
        public final Relation relation;
        public final long sharedBytes;
        public final int sourceX, sourceY, targetX, targetY;
        final FireRedMapCatalog.Entry source;

        private Peer(FireRedMapCatalog.Entry source, FireRedMapCatalog.Entry map, Relation relation,
                     long sharedBytes, long firstByte) {
            this.source = source;
            this.map = map;
            this.relation = relation;
            this.sharedBytes = sharedBytes;
            int original = (int)((firstByte - source.gridStart) / 2);
            int destination = (int)((firstByte - map.gridStart) / 2);
            sourceX = original % source.width; sourceY = original / source.width;
            targetX = destination % map.width; targetY = destination / map.width;
        }

        public String label() {
            String sharing;
            switch (relation) {
                case SHARED_LAYOUT_RECORD: sharing = "Mismo registro de disposición"; break;
                case SAME_GRID_BYTES: sharing = "Mismos bytes de cuadrícula"; break;
                default: sharing = "Cuadrículas solapadas";
            }
            return map.label() + " · Disposición " + map.layoutId + "\n" + sharing + " · " + sharedBytes + " bytes";
        }
    }

    private final Map<Integer, FireRedMapCatalog.Entry> byId;
    private final List<FireRedMapCatalog.Entry> ordered;

    /** Accept a catalog or a subset of one catalog; never mix maps across snapshots. */
    public RomMapLayoutIndex(List<FireRedMapCatalog.Entry> catalog) {
        Map<Integer, FireRedMapCatalog.Entry> entries = new HashMap<>();
        List<FireRedMapCatalog.Entry> order = new ArrayList<>();
        Object identity = null;
        for (var map : catalog) {
            if (identity == null) identity = map.catalogIdentity;
            if (map.catalogIdentity != identity) throw new IllegalArgumentException("Catálogos distintos");
            if (entries.put(id(map), map) != null) throw new IllegalArgumentException("Mapa duplicado");
            order.add(map);
        }
        order.sort(Comparator.comparingInt(RomMapLayoutIndex::id));
        byId = Collections.unmodifiableMap(entries);
        ordered = Collections.unmodifiableList(order);
    }

    /**
     * Returns exact map IDs with common layout/grid storage, ordered by group/map.
     * Identical bytes do not imply identical row shape, script, events or movement.
     */
    public List<Peer> peers(FireRedMapCatalog.Entry source) {
        return peers(source, null);
    }

    /**
     * Restricts overlap to the selected rows. The gap between successive rows
     * is not part of the selection, even when a peer range spans the gap.
     */
    public List<Peer> peers(FireRedMapCatalog.Entry source, TileRectangle area) {
        if (source == null || byId.get(id(source)) != source)
            throw new IllegalArgumentException("Mapa ajeno a este catálogo");
        if (area != null && TileRectangle.inside(source.width, source.height,
                area.left, area.top, area.right, area.bottom) == null)
            throw new IllegalArgumentException("Área ajena a este mapa");
        List<Peer> peers = new ArrayList<>();
        for (var map : ordered) {
            if (map == source) continue;
            long first = Math.max(source.gridStart, map.gridStart);
            long shared = Math.min(source.gridEnd, map.gridEnd) - first;
            if (shared <= 0) continue; // Half-open intervals; touching is not overlap.
            if (area != null) {
                shared = 0;
                for (int y = area.top; y <= area.bottom; y++) {
                    long start = source.gridStart + 2L * (y * source.width + area.left);
                    long end = start + 2L * area.columns();
                    long rowFirst = Math.max(start, map.gridStart);
                    long count = Math.min(end, map.gridEnd) - rowFirst;
                    if (count <= 0) continue;
                    if (shared == 0) first = rowFirst;
                    shared += count;
                }
                if (shared == 0) continue;
            }
            Relation relation;
            if (source.layoutRecord == map.layoutRecord) relation = Relation.SHARED_LAYOUT_RECORD;
            else if (source.gridStart == map.gridStart && source.gridEnd == map.gridEnd)
                relation = Relation.SAME_GRID_BYTES;
            else relation = Relation.OVERLAPPING_GRID_BYTES;
            peers.add(new Peer(source, map, relation, shared, first));
        }
        return Collections.unmodifiableList(peers);
    }

    private static int id(FireRedMapCatalog.Entry map) {
        return map.group << 8 | map.map;
    }
}
