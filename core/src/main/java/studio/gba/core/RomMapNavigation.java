package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only traversal of catalog connections and static event links, not warp execution or write authority. */
public final class RomMapNavigation {
    private static final int MAX_HISTORY = 32;
    private final Map<Integer, FireRedMapCatalog.Entry> catalog;
    private final Map<Integer, List<IndexedConnection>> incoming;
    private final List<FireRedMapCatalog.Entry> history;
    public final FireRedMapCatalog.Entry current;
    private final Warp arrival;
    private final Object stamp = new Object();

    public enum ReturnEdge {
        RECIPROCAL, ONE_WAY, CONFLICTING, NOT_LATERAL
    }

    public static final class Connection {
        public final FireRedMapCatalog.Entry target;
        public final int direction, displacement;
        public final ReturnEdge returnEdge;
        private final RomMapNavigation origin;
        private final FireRedMapCatalog.Entry source;

        private Connection(RomMapNavigation origin, FireRedMapCatalog.Entry source,
                           FireRedMapCatalog.Entry target, FireRedMapCatalog.Link link) {
            this.origin = origin;
            this.source = source;
            this.target = target;
            direction = link.direction;
            displacement = link.offset;
            returnEdge = classifyReturn();
        }

        public String label() {
            String note = returnSummary();
            return target.label() + " · " + directionName(direction) + " · Desplazamiento " + displacement
                    + "\n" + edgeSummary() + (note.isEmpty() ? "" : "\n" + note);
        }

        public String returnSummary() {
            switch (returnEdge) {
                case RECIPROCAL: return "Regreso registrado · mismo borde";
                case ONE_WAY: return "Sin conexión lateral de regreso";
                case CONFLICTING: return "Regreso registrado · borde incompatible o ambiguo";
                default: return "";
            }
        }

        private ReturnEdge classifyReturn() {
            if (direction < 1 || direction > 4) return ReturnEdge.NOT_LATERAL;
            int opposite = ((direction - 1) ^ 1) + 1;
            int oppositeRows = 0;
            boolean lateralReturn = false, mirrored = false;
            for (var row : target.links) {
                if (row.group != source.group || row.map != source.map
                        || row.direction < 1 || row.direction > 4) continue;
                lateralReturn = true;
                if (row.direction != opposite) continue;
                oppositeRows++;
                // Do not negate a signed int; MIN_VALUE has no inverse in this format.
                if ((long) row.offset + displacement == 0) mirrored = true;
            }
            if (!lateralReturn) return ReturnEdge.ONE_WAY;
            int outgoingRows = 0;
            for (var row : source.links) {
                if (row.group == target.group && row.map == target.map && row.direction == direction)
                    outgoingRows++;
            }
            return outgoingRows == 1 && oppositeRows == 1 && mirrored && edgeEnd() > edgeStart()
                    ? ReturnEdge.RECIPROCAL : ReturnEdge.CONFLICTING;
        }

        public String edgeSummary() {
            if (direction < 1 || direction > 4) return "Sin borde lateral";
            boolean horizontal = direction <= 2;
            long start = edgeStart(), end = edgeEnd();
            if (start >= end) return "Sin solape de bordes";
            String axis = horizontal ? "X " : "Y ";
            return "Borde (geometría): " + interval(axis, start, end)
                    + " → " + interval(axis, start - displacement, end - displacement);
        }

        /** In-bounds cells on the recorded sides, without claiming a walkable crossing. */
        public TileRectangle sourceBorder() { return border(false); }
        public TileRectangle targetBorder() { return border(true); }

        /** Project only the cartographic overlap of a selected source area into the destination. */
        public TileRectangle targetBorderFor(TileRectangle selection) {
            return project(selection, source, sourceBorder(), target, targetBorder());
        }

        private static TileRectangle project(TileRectangle selection, FireRedMapCatalog.Entry source,
                                              TileRectangle from, FireRedMapCatalog.Entry target,
                                              TileRectangle to) {
            if (selection == null) return to;
            if (from == null || to == null || selection.left < 0 || selection.top < 0
                    || selection.right >= source.width || selection.bottom >= source.height) return null;
            int x0 = Math.max(selection.left, from.left), y0 = Math.max(selection.top, from.top);
            int x1 = Math.min(selection.right, from.right), y1 = Math.min(selection.bottom, from.bottom);
            if (x0 > x1 || y0 > y1) return null;
            return TileRectangle.inside(target.width, target.height, to.left + x0 - from.left,
                    to.top + y0 - from.top, to.left + x1 - from.left, to.top + y1 - from.top);
        }

        private TileRectangle border(boolean destination) {
            if (direction < 1 || direction > 4) return null;
            long start = edgeStart(), end = edgeEnd();
            if (start >= end) return null;
            var map = destination ? target : source;
            int from = (int) (destination ? start - displacement : start);
            int to = (int) (destination ? end - 1 - displacement : end - 1);
            boolean horizontal = direction <= 2;
            boolean far = destination ? direction == 2 || direction == 3
                    : direction == 1 || direction == 4;
            if (horizontal) {
                int y = far ? map.height - 1 : 0;
                return TileRectangle.inside(map.width, map.height, from, y, to, y);
            }
            int x = far ? map.width - 1 : 0;
            return TileRectangle.inside(map.width, map.height, x, from, x, to);
        }

        private long edgeStart() {
            return Math.max(0L, displacement);
        }

        private long edgeEnd() {
            int sourceLength = direction <= 2 ? source.width : source.height;
            int targetLength = direction <= 2 ? target.width : target.height;
            // Intersect [0,sourceLength) with [offset,offset+targetLength).
            return Math.min(sourceLength, (long) displacement + targetLength);
        }

        private static String interval(String axis, long start, long end) {
            return axis + start + (end - start == 1 ? "" : "–" + (end - 1));
        }
    }

    // Public FireRed schema: pret/pokefirered include/constants/global.h.
    private static String directionName(int direction) {
        switch (direction) {
            case 1: return "Sur";
            case 2: return "Norte";
            case 3: return "Oeste";
            case 4: return "Este";
            case 5: return "Sumergir";
            case 6: return "Emerger";
            default: return "Dirección " + direction;
        }
    }

    private static long connectionRecordStart(FireRedMapCatalog.Entry source, int slot) {
        return source.connectionRows + 12L * slot;
    }

    private static String connectionRecordLabel(int slot, long start) {
        return String.format(java.util.Locale.ROOT, "Fila %d · 12 bytes desde 0x%08X", slot + 1, start);
    }

    public enum ConnectionGeometry { LATERAL_OVERLAP, NO_LATERAL_OVERLAP, NON_LATERAL, DESTINATION_UNVERIFIED }

    /** One literal, zero-based row in the opened map's connection table. Not a routing decision. */
    public static final class ConnectionReference {
        public final int slot, group, map, direction, displacement;
        public final long recordStart;
        public final ConnectionGeometry geometry;
        private final Connection edge;

        private ConnectionReference(FireRedMapCatalog.Entry source, int slot, FireRedMapCatalog.Link raw, Connection edge) {
            this.slot = slot;
            recordStart = connectionRecordStart(source, slot);
            group = raw.group;
            map = raw.map;
            direction = raw.direction;
            displacement = raw.offset;
            this.edge = edge;
            geometry = edge == null ? ConnectionGeometry.DESTINATION_UNVERIFIED
                    : direction > 4 ? ConnectionGeometry.NON_LATERAL
                    : edge.sourceBorder() == null ? ConnectionGeometry.NO_LATERAL_OVERLAP
                    : ConnectionGeometry.LATERAL_OVERLAP;
        }

        public TileRectangle sourceBorder() { return edge == null ? null : edge.sourceBorder(); }
        public TileRectangle targetBorder() { return edge == null ? null : edge.targetBorder(); }

        /** Compare the origin side only. A shared interval does not establish route precedence. */
        public TileRectangle sharedOriginWith(ConnectionReference peer) {
            if (peer == null || peer == this || edge == null || peer.edge == null
                    || slot == peer.slot || direction != peer.direction || edge.origin != peer.edge.origin) return null;
            var a = sourceBorder();
            var b = peer.sourceBorder();
            if (a == null || b == null) return null;
            int left = Math.max(a.left, b.left), top = Math.max(a.top, b.top);
            int right = Math.min(a.right, b.right), bottom = Math.min(a.bottom, b.bottom);
            if (left > right || top > bottom) return null;
            return TileRectangle.inside(edge.source.width, edge.source.height, left, top, right, bottom);
        }

        public String label() {
            String recorded = connectionRecordLabel(slot, recordStart) + " → Mapa " + group + " · " + map + " · "
                    + directionName(direction) + " · Desplazamiento " + displacement;
            return recorded + "\n" + (edge == null ? "Destino no confirmado en este catálogo" : edge.edgeSummary());
        }
    }

    public List<ConnectionReference> connectionReferences() {
        List<ConnectionReference> rows = new ArrayList<>();
        for (int slot = 0; slot < current.links.size(); slot++) {
            var raw = current.links.get(slot);
            var target = catalog.get(id(raw.group, raw.map));
            rows.add(new ConnectionReference(current, slot, raw, target == null || target.catalogIdentity != current.catalogIdentity
                    ? null : new Connection(this, current, target, raw)));
        }
        return Collections.unmodifiableList(rows);
    }

    private static final class IndexedConnection {
        final FireRedMapCatalog.Entry source;
        final FireRedMapCatalog.Link link;

        final int slot;

        IndexedConnection(FireRedMapCatalog.Entry source, FireRedMapCatalog.Link link, int slot) {
            this.source = source;
            this.link = link;
            this.slot = slot;
        }
    }

    /** One recorded edge toward the current map. Opening its origin is not following a reverse edge. */
    public static final class IncomingConnection {
        public final FireRedMapCatalog.Entry source;
        public final int direction, displacement, slot;
        public final long recordStart;
        private final Connection edge;

        private IncomingConnection(RomMapNavigation origin, IndexedConnection row) {
            source = row.source;
            slot = row.slot;
            recordStart = connectionRecordStart(source, slot);
            edge = new Connection(origin, source, origin.current, row.link);
            direction = edge.direction;
            displacement = edge.displacement;
        }

        public TileRectangle sourceBorder() { return edge.sourceBorder(); }

        /** Bounds in the currently inspected map; this is not a pathfinding result. */
        public TileRectangle arrivalBorder() { return edge.targetBorder(); }

        /** Two literal records reaching the same side of this map in this navigation visit. */
        public TileRectangle sharedArrivalWith(IncomingConnection peer, TileRectangle selectedArea) {
            if (peer == null || edge.origin != peer.edge.origin || direction != peer.direction
                    || (source == peer.source && slot == peer.slot)) return null;
            var a = arrivalBorder();
            var b = peer.arrivalBorder();
            if (a == null || b == null) return null;
            var map = edge.target;
            if (selectedArea != null && (selectedArea.left < 0 || selectedArea.top < 0
                    || selectedArea.right >= map.width || selectedArea.bottom >= map.height)) return null;
            int left = Math.max(a.left, b.left), top = Math.max(a.top, b.top);
            int right = Math.min(a.right, b.right), bottom = Math.min(a.bottom, b.bottom);
            if (selectedArea != null) {
                left = Math.max(left, selectedArea.left);
                top = Math.max(top, selectedArea.top);
                right = Math.min(right, selectedArea.right);
                bottom = Math.min(bottom, selectedArea.bottom);
            }
            return left > right || top > bottom ? null
                    : TileRectangle.inside(map.width, map.height, left, top, right, bottom);
        }

        /** Inspect only the origin cells corresponding to the marked receiving area. */
        public TileRectangle sourceBorderFor(TileRectangle area) {
            return Connection.project(area, edge.target, edge.targetBorder(), source, sourceBorder());
        }

        public String label() {
            return source.label() + " → este mapa · " + directionName(direction)
                    + " · Desplazamiento " + displacement + "\n"
                    + connectionRecordLabel(slot, recordStart) + "\n" + edge.edgeSummary();
        }

        public String labelWithSharedArrival(List<IncomingConnection> peers, TileRectangle selectedArea) {
            var text = new StringBuilder(label());
            boolean any = false;
            for (var peer : peers) {
                var shared = sharedArrivalWith(peer, selectedArea);
                if (shared == null) continue;
                any = true;
                text.append("\nLlegada compartida con ").append(peer.source.label()).append(" · ")
                        .append(connectionRecordLabel(peer.slot, peer.recordStart)).append(": (")
                        .append(shared.left).append(", ").append(shared.top).append(") – (")
                        .append(shared.right).append(", ").append(shared.bottom).append(")");
            }
            if (any)
                text.append("\nSolo geometría del catálogo; no confirma un cruce ni su prioridad.");
            return text.toString();
        }
    }

    public static final class Warp {
        public final FireRedMapCatalog.Entry target;
        public final int x, y, slot, targetX, targetY;
        private final Object origin;

        private Warp(RomMapNavigation origin, FireRedMapCatalog.Entry target, RomMapView.Overlay source) {
            this.origin = origin.stamp;
            this.target = target;
            x = source.x;
            y = source.y;
            slot = source.destinationWarpId;
            var landing = target.warpCells.get(slot);
            targetX = landing.x; targetY = landing.y;
        }

        public String label() {
            return "Casilla " + x + ", " + y + " → " + target.label() + " · Acceso #" + slot
                    + " (" + targetX + ", " + targetY + ")";
        }
    }

    public static RomMapNavigation start(List<FireRedMapCatalog.Entry> entries, FireRedMapCatalog.Entry initial) {
        Map<Integer, FireRedMapCatalog.Entry> catalog = new HashMap<>();
        for (var entry : entries) {
            if (catalog.put(id(entry.group, entry.map), entry) != null)
                throw new IllegalArgumentException("Identificador de mapa duplicado");
        }
        if (catalog.get(id(initial.group, initial.map)) != initial)
            throw new IllegalArgumentException("Mapa inicial fuera del catálogo");
        Map<Integer, List<IndexedConnection>> incoming = new HashMap<>();
        var sources = new ArrayList<>(entries);
        sources.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        for (var source : sources) for (int slot = 0; slot < source.links.size(); slot++) {
            var link = source.links.get(slot);
            int key = id(link.group, link.map);
            var target = catalog.get(key);
            if (target != null && target.catalogIdentity == source.catalogIdentity)
                incoming.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new IndexedConnection(source, link, slot));
        }
        return new RomMapNavigation(Collections.unmodifiableMap(catalog), incoming, List.of(), initial, null);
    }

    private RomMapNavigation(Map<Integer, FireRedMapCatalog.Entry> catalog,
                             Map<Integer, List<IndexedConnection>> incoming,
                             List<FireRedMapCatalog.Entry> history, FireRedMapCatalog.Entry current, Warp arrival) {
        this.catalog = catalog;
        this.incoming = incoming;
        this.history = history;
        this.current = current;
        this.arrival = arrival;
    }

    public List<RomMapLayoutIndex.Peer> layoutPeers() {
        return layoutPeers(null);
    }

    public List<RomMapLayoutIndex.Peer> layoutPeers(TileRectangle area) {
        return new RomMapLayoutIndex(new ArrayList<>(catalog.values())).peers(current, area);
    }

    /** Inspect the other use of these bytes, not an in-game connection or teleport. */
    public RomMapNavigation inspectLayoutPeer(RomMapLayoutIndex.Peer peer) {
        if (peer == null || peer.source != current || catalog.get(id(peer.map.group, peer.map.map)) != peer.map)
            throw new IllegalArgumentException("El terreno no pertenece a este mapa abierto");
        return moveTo(peer.map, null);
    }

    /** A common storage range between two recorded border patterns, not a link in the game. */
    public static final class BorderPeer {
        public final FireRedMapCatalog.Entry map;
        public final boolean sameRange;
        public final int words, sourceX, sourceY, targetX, targetY;
        private final FireRedMapCatalog.Entry source;

        private BorderPeer(FireRedMapCatalog.Entry source, FireRedMapCatalog.Entry map,
                           long first, long end) {
            this.source = source;
            this.map = map;
            var a = source.border;
            var b = map.border;
            sameRange = a.start == b.start && a.end == b.end;
            words = (int)((end - first) / 2);
            int i = (int)((first - a.start) / 2), j = (int)((first - b.start) / 2);
            sourceX = i % a.width; sourceY = i / a.width;
            targetX = j % b.width; targetY = j / b.width;
        }

        public String label() {
            return map.label() + " · " + (sameRange ? "Mismo tramo" : "Tramo solapado")
                + " · " + words + (words == 1 ? " valor" : " valores")
                + "\nDesde (" + sourceX + ", " + sourceY + ") → (" + targetX + ", " + targetY + ")";
        }
    }

    public List<BorderPeer> borderPeers() {
        var a = current.border;
        var rows = new ArrayList<BorderPeer>();
        for (var map : catalog.values()) {
            if (map == current || map.catalogIdentity != current.catalogIdentity) continue;
            var b = map.border;
            long first = Math.max(a.start, b.start), end = Math.min(a.end, b.end);
            if (first < end) rows.add(new BorderPeer(current, map, first, end));
        }
        rows.sort(java.util.Comparator.comparingInt(row -> id(row.map.group, row.map.map)));
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectBorderPeer(BorderPeer peer) {
        if (peer == null || peer.source != current || catalog.get(id(peer.map.group, peer.map.map)) != peer.map)
            throw new IllegalArgumentException("El patrón no pertenece a este mapa abierto");
        return moveTo(peer.map, null);
    }

    /** The same bytes interpreted as a border pattern and as terrain-grid data. */
    public static final class BorderTerrainOverlap {
        public final FireRedMapCatalog.Entry map;
        public final boolean sourceBorder;
        public final int words, sourceX, sourceY, targetX, targetY;
        private final Object origin;

        private BorderTerrainOverlap(RomMapNavigation nav, FireRedMapCatalog.Entry map,
                                     boolean sourceBorder, long first, long end) {
            this.origin = nav.stamp;
            this.map = map;
            this.sourceBorder = sourceBorder;
            var source = nav.current;
            words = (int)((end - first) / 2);
            int i = (int)((first - (sourceBorder ? source.border.start : source.gridStart)) / 2);
            int j = (int)((first - (sourceBorder ? map.gridStart : map.border.start)) / 2);
            int sw = sourceBorder ? source.border.width : source.width;
            int tw = sourceBorder ? map.width : map.border.width;
            sourceX = i % sw; sourceY = i / sw;
            targetX = j % tw; targetY = j / tw;
        }

        public String label() {
            return map.label() + " · " + (sourceBorder ? "Borde → Terreno" : "Terreno → Borde")
                + " · " + words + (words == 1 ? " valor" : " valores")
                + "\nDesde (" + sourceX + ", " + sourceY + ") → (" + targetX + ", " + targetY + ")";
        }
    }

    public List<BorderTerrainOverlap> borderTerrainOverlaps() {
        var rows = new ArrayList<BorderTerrainOverlap>();
        for (var map : catalog.values()) {
            if (map.catalogIdentity != current.catalogIdentity) continue;
            long first = Math.max(current.border.start, map.gridStart);
            long end = Math.min(current.border.end, map.gridEnd);
            if (first < end) rows.add(new BorderTerrainOverlap(this, map, true, first, end));
            if (map == current) continue; // Identical pair reversed is redundant.
            first = Math.max(current.gridStart, map.border.start);
            end = Math.min(current.gridEnd, map.border.end);
            if (first < end) rows.add(new BorderTerrainOverlap(this, map, false, first, end));
        }
        rows.sort(java.util.Comparator.<BorderTerrainOverlap>comparingInt(row -> id(row.map.group, row.map.map))
                .thenComparing(row -> !row.sourceBorder));
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectBorderTerrainOverlap(BorderTerrainOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.map.group, row.map.map)) != row.map)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        if (row.map == current) return this;
        return moveTo(row.map, null);
    }

    public static final class TilesetPeer {
        public final FireRedMapCatalog.Entry map;
        private final Object origin;
        private final int roles;

        private TilesetPeer(FireRedMapCatalog.Entry map, Object origin, int roles) {
            this.map = map; this.origin = origin; this.roles = roles;
        }

        public String label() { return map.label() + " · " + tilesetRoles(roles); }
    }

    public static final class TilesetUse {
        private final int roles;
        public final List<TilesetPeer> peers;

        private TilesetUse(int roles, List<TilesetPeer> peers) {
            this.roles = roles; this.peers = List.copyOf(peers);
        }

        public String label() { return tilesetRoles(roles) + " · Otros mapas: " + peers.size(); }
    }

    private static String tilesetRoles(int roles) {
        switch (roles) {
            case 1: return "Principal";
            case 2: return "Secundario";
            case 3: return "Principal y secundario";
            default: throw new IllegalArgumentException("Rol no registrado");
        }
    }

    /** Exact references to the same validated record, not equal pixels nor shared grid bytes. */
    public List<TilesetUse> tilesetUses() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        if (current.primaryTileset == current.secondaryTileset)
            return List.of(tilesetUse(current.primaryTileset, 3, maps));
        return List.of(tilesetUse(current.primaryTileset, 1, maps),
                       tilesetUse(current.secondaryTileset, 2, maps));
    }

    private TilesetUse tilesetUse(long record, int sourceRoles, List<FireRedMapCatalog.Entry> maps) {
        List<TilesetPeer> peers = new ArrayList<>();
        for (var candidate : maps) {
            if (candidate == current || candidate.catalogIdentity != current.catalogIdentity) continue;
            int roles = (candidate.primaryTileset == record ? 1 : 0) |
                        (candidate.secondaryTileset == record ? 2 : 0);
            if (roles != 0) peers.add(new TilesetPeer(candidate, stamp, roles));
        }
        return new TilesetUse(sourceRoles, peers);
    }

    /** Follow a catalog relationship without applying a connection offset or implying travel. */
    public RomMapNavigation inspectTilesetPeer(TilesetPeer peer) {
        if (peer == null || peer.origin != stamp || catalog.get(id(peer.map.group, peer.map.map)) != peer.map)
            throw new IllegalArgumentException("El recurso no pertenece a este mapa abierto");
        return moveTo(peer.map, null);
    }

    /** An intersection of validated header ranges, not equality of data the headers reference. */
    public static final class TilesetHeaderOverlap {
        public final FireRedMapCatalog.Entry map;
        public final long sourceHeader, targetHeader, start, bytes;
        public final int sourceRoles, targetRoles;
        private final Object origin;

        private TilesetHeaderOverlap(FireRedMapCatalog.Entry map, Object origin, long sourceHeader,
                                     int sourceRoles, long targetHeader, int targetRoles, long start, long bytes) {
            this.map = map; this.origin = origin;
            this.sourceHeader = sourceHeader; this.sourceRoles = sourceRoles;
            this.targetHeader = targetHeader; this.targetRoles = targetRoles;
            this.start = start; this.bytes = bytes;
        }

        public String label() {
            return String.format(java.util.Locale.ROOT,
                    "%s · %d bytes desde 0x%08X\nEste mapa: %s, 0x%08X (+%d) → %s, 0x%08X (+%d)",
                    map.label(), bytes, start, tilesetRoles(sourceRoles), sourceHeader, start - sourceHeader,
                    tilesetRoles(targetRoles), targetHeader, start - targetHeader);
        }
    }

    public List<TilesetHeaderOverlap> tilesetHeaderOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<TilesetHeaderOverlap>();
        for (var map : maps) {
            if (map == current || map.catalogIdentity != current.catalogIdentity) continue;
            boolean oneSource = current.primaryTileset == current.secondaryTileset;
            addTilesetHeaderOverlaps(rows, map, current.primaryTileset, oneSource ? 3 : 1);
            if (!oneSource) addTilesetHeaderOverlaps(rows, map, current.secondaryTileset, 2);
        }
        return List.copyOf(rows);
    }

    private void addTilesetHeaderOverlaps(List<TilesetHeaderOverlap> rows, FireRedMapCatalog.Entry map,
                                         long source, int sourceRoles) {
        boolean oneTarget = map.primaryTileset == map.secondaryTileset;
        addTilesetHeaderOverlap(rows, map, source, sourceRoles, map.primaryTileset, oneTarget ? 3 : 1);
        if (!oneTarget) addTilesetHeaderOverlap(rows, map, source, sourceRoles, map.secondaryTileset, 2);
    }

    private void addTilesetHeaderOverlap(List<TilesetHeaderOverlap> rows, FireRedMapCatalog.Entry map,
                                        long source, int sourceRoles, long target, int targetRoles) {
        if (source == target) return; // Exact shared records are already in tilesetUses().
        long first = Math.max(source, target);
        long end = Math.min(source, target) + FireRedMapCatalog.TILESET_HEADER_BYTES;
        if (first < end)
            rows.add(new TilesetHeaderOverlap(map, stamp, source, sourceRoles, target, targetRoles, first, end - first));
    }

    public RomMapNavigation inspectTilesetHeaderOverlap(TilesetHeaderOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.map.group, row.map.map)) != row.map)
            throw new IllegalArgumentException("La cabecera no pertenece a este mapa abierto");
        return moveTo(row.map, null);
    }

    /** Validated header bytes interpreted as terrain or border words, not graphics payloads. */
    public static final class TilesetTerrainOverlap {
        public final FireRedMapCatalog.Entry map;
        public final boolean sourceHeader, border;
        public final int roles, firstX, firstY, lastX, lastY;
        public final long start, bytes;
        private final Object origin;

        private TilesetTerrainOverlap(FireRedMapCatalog.Entry map, Object origin, boolean sourceHeader,
                                      boolean border, int roles, long start, long end, long grid, int width) {
            this.map = map; this.origin = origin; this.sourceHeader = sourceHeader;
            this.border = border; this.roles = roles; this.start = start; this.bytes = end - start;
            int first = (int)((start - grid) / 2), last = (int)((end - 1 - grid) / 2);
            firstX = first % width; firstY = first / width;
            lastX = last % width; lastY = last / width;
        }

        public String label() {
            String header = "Cabecera gráfica · " + tilesetRoles(roles);
            String cells = (border ? "Borde" : "Terreno") + " (" + firstX + ", " + firstY + ")";
            if (firstX != lastX || firstY != lastY) cells += " → (" + lastX + ", " + lastY + ")";
            return map.label() + "\n" + (sourceHeader ? header + " → " + cells : cells + " → " + header)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", bytes, start);
        }
    }

    public List<TilesetTerrainOverlap> tilesetTerrainOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<TilesetTerrainOverlap>();
        for (var map : maps) {
            if (map.catalogIdentity != current.catalogIdentity) continue;
            tilesetTerrainRows(rows, map, current, map, true);
            if (map != current) tilesetTerrainRows(rows, map, map, current, false);
        }
        return List.copyOf(rows);
    }

    private void tilesetTerrainRows(List<TilesetTerrainOverlap> rows, FireRedMapCatalog.Entry map,
                                    FireRedMapCatalog.Entry headers, FireRedMapCatalog.Entry terrain,
                                    boolean sourceHeader) {
        boolean shared = headers.primaryTileset == headers.secondaryTileset;
        tilesetTerrainRow(rows, map, terrain, sourceHeader, headers.primaryTileset, shared ? 3 : 1);
        if (!shared) tilesetTerrainRow(rows, map, terrain, sourceHeader, headers.secondaryTileset, 2);
    }

    private void tilesetTerrainRow(List<TilesetTerrainOverlap> rows, FireRedMapCatalog.Entry map,
                                   FireRedMapCatalog.Entry terrain, boolean sourceHeader, long header, int roles) {
        long end = header + FireRedMapCatalog.TILESET_HEADER_BYTES;
        long lo = Math.max(header, terrain.gridStart), hi = Math.min(end, terrain.gridEnd);
        if (lo < hi) rows.add(new TilesetTerrainOverlap(map, stamp, sourceHeader, false, roles,
                lo, hi, terrain.gridStart, terrain.width));
        lo = Math.max(header, terrain.border.start); hi = Math.min(end, terrain.border.end);
        if (lo < hi) rows.add(new TilesetTerrainOverlap(map, stamp, sourceHeader, true, roles,
                lo, hi, terrain.border.start, terrain.border.width));
    }

    public RomMapNavigation inspectTilesetTerrainOverlap(TilesetTerrainOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.map.group, row.map.map)) != row.map)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.map == current ? this : moveTo(row.map, null);
    }

    public static final class EventOverlap {
        public final FireRedMapCatalog.Entry map;
        public final long start, bytes;
        public final boolean local;
        public final boolean sameSpan;
        private final Object origin;
        private final String localRows, otherRows;

        private EventOverlap(FireRedMapCatalog.Entry map, Object origin, FireRedMapCatalog.EventSpan source,
                             FireRedMapCatalog.EventSpan target, long lo, long hi, boolean local) {
            this.map = map; this.origin = origin;
            this.start = lo; this.bytes = hi - lo; this.local = local;
            this.sameSpan = source.start == target.start && source.end == target.end;
            this.localRows = source.label(lo, hi);
            this.otherRows = target.label(lo, hi);
        }

        public String label() {
            return (local ? "Este mapa · " : "") + map.label() + "\n" + localRows + " → " + otherRows
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X · ", bytes, start) + (sameSpan ? "Mismo tramo" : "Solape parcial");
        }
    }

    /** A validated graphics header physically overlaps validated event records. */
    public static final class TilesetEventOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean sourceHeader;
        public final int roles;
        public final long start, end;
        private final String events;
        private final Object origin;

        private TilesetEventOverlap(FireRedMapCatalog.Entry other, boolean sourceHeader,
                                    int roles, FireRedMapCatalog.EventSpan span,
                                    long start, long end, Object origin) {
            this.other = other; this.sourceHeader = sourceHeader; this.roles = roles;
            this.start = start; this.end = end; this.origin = origin;
            events = span.label(start, end);
        }

        public String label() {
            String header = "Cabecera gráfica · " + tilesetRoles(roles);
            return other.label() + "\n" + (sourceHeader ? header + " · " + events : events + " · " + header)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void tilesetEventRows(List<TilesetEventOverlap> rows, FireRedMapCatalog.Entry other,
                                  FireRedMapCatalog.Entry headers, FireRedMapCatalog.Entry events,
                                  boolean sourceHeader) {
        boolean shared = headers.primaryTileset == headers.secondaryTileset;
        tilesetEventRow(rows, other, events, sourceHeader, headers.primaryTileset, shared ? 3 : 1);
        if (!shared) tilesetEventRow(rows, other, events, sourceHeader, headers.secondaryTileset, 2);
    }

    private void tilesetEventRow(List<TilesetEventOverlap> rows, FireRedMapCatalog.Entry other,
                                 FireRedMapCatalog.Entry events, boolean sourceHeader, long header, int roles) {
        long end = header + FireRedMapCatalog.TILESET_HEADER_BYTES;
        for (var span : events.eventSpans) {
            long lo = Math.max(header, span.start), hi = Math.min(end, span.end);
            if (lo < hi) rows.add(new TilesetEventOverlap(other, sourceHeader, roles, span, lo, hi, stamp));
        }
    }

    public List<TilesetEventOverlap> tilesetEventOverlaps() {
        var rows = new ArrayList<TilesetEventOverlap>();
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            tilesetEventRows(rows, other, current, other, true);
            if (other != current) tilesetEventRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectTilesetEventOverlap(TilesetEventOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.other == current ? this : moveTo(row.other, null);
    }

    /** Compare validated, non-empty table spans without interpreting or executing an event. */
    public List<EventOverlap> eventOverlaps() {
        if (current.eventSpans.isEmpty()) return List.of();
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var result = new ArrayList<EventOverlap>();
        for (var candidate : maps) {
            if (candidate.catalogIdentity != current.catalogIdentity) continue;
            boolean local = candidate == current;
            for (int i = 0; i < current.eventSpans.size(); i++) {
                var source = current.eventSpans.get(i);
                // One row per pair of distinct interpretations in the same map.
                for (int j = local ? i + 1 : 0; j < candidate.eventSpans.size(); j++) {
                    var target = candidate.eventSpans.get(j);
                    long lo = Math.max(source.start, target.start), hi = Math.min(source.end, target.end);
                    if (lo < hi) result.add(new EventOverlap(candidate, stamp, source, target, lo, hi, local));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    public RomMapNavigation inspectEventOverlap(EventOverlap overlap) {
        if (overlap == null || overlap.origin != stamp || catalog.get(id(overlap.map.group, overlap.map.map)) != overlap.map)
            throw new IllegalArgumentException("El solape no pertenece a este mapa abierto");
        return overlap.local ? this : moveTo(overlap.map, null);
    }

    /** A recorded terrain/border cell overlaps opaque bytes interpreted as event rows. */
    public static final class GridEventOverlap {
        public final FireRedMapCatalog.Entry map;
        public final boolean sourceGrid, border;
        public final int firstX, firstY, lastX, lastY;
        public final long bytes;
        private final Object origin;
        private final String eventRows;

        private GridEventOverlap(RomMapNavigation nav, FireRedMapCatalog.Entry map,
                                 FireRedMapCatalog.EventSpan events, boolean sourceGrid, boolean border,
                                 long start, int width, long lo, long hi) {
            this.origin = nav.stamp; this.map = map; this.sourceGrid = sourceGrid; this.border = border;
            this.bytes = hi - lo;
            int first = (int)((lo - start) / 2), last = (int)((hi - 1 - start) / 2);
            firstX = first % width; firstY = first / width;
            lastX = last % width; lastY = last / width;
            eventRows = events.label(lo, hi);
        }

        public String label() {
            String cells = (border ? "Borde" : "Terreno") + " (" + firstX + ", " + firstY + ")";
            if (firstX != lastX || firstY != lastY) cells += " → (" + lastX + ", " + lastY + ")";
            return map.label() + "\n" + (sourceGrid ? cells + " · " + eventRows : eventRows + " · " + cells)
                    + " · " + bytes + " bytes";
        }
    }

    private void gridEventRows(List<GridEventOverlap> rows, FireRedMapCatalog.Entry candidate,
                               FireRedMapCatalog.Entry grid, List<FireRedMapCatalog.EventSpan> spans,
                               boolean sourceGrid) {
        for (var span : spans) {
            long lo = Math.max(grid.gridStart, span.start), hi = Math.min(grid.gridEnd, span.end);
            if (lo < hi) rows.add(new GridEventOverlap(this, candidate, span, sourceGrid, false,
                    grid.gridStart, grid.width, lo, hi));
            lo = Math.max(grid.border.start, span.start); hi = Math.min(grid.border.end, span.end);
            if (lo < hi) rows.add(new GridEventOverlap(this, candidate, span, sourceGrid, true,
                    grid.border.start, grid.border.width, lo, hi));
        }
    }

    public List<GridEventOverlap> gridEventOverlaps() {
        var rows = new ArrayList<GridEventOverlap>();
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        for (var candidate : maps) {
            if (candidate.catalogIdentity != current.catalogIdentity) continue;
            gridEventRows(rows, candidate, current, candidate.eventSpans, true);
            if (candidate != current) gridEventRows(rows, candidate, candidate, current.eventSpans, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectGridEventOverlap(GridEventOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.map.group, row.map.map)) != row.map)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.map == current ? this : moveTo(row.map, null);
    }

    /** Two catalog IDs resolve to the same map header, with exact directory storage provenance. */
    public static final class MapDirectoryAlias {
        public final FireRedMapCatalog.Entry map;
        public final long sourceSlot, peerSlot, header;
        private final Object origin;

        private MapDirectoryAlias(FireRedMapCatalog.Entry source, FireRedMapCatalog.Entry map, Object origin) {
            this.map = map; this.origin = origin;
            sourceSlot = source.mapPointer; peerSlot = map.mapPointer; header = source.mapHeaderAddress();
        }

        public boolean sharesPointerBytes() { return sourceSlot == peerSlot; }

        public String label() {
            String pointers = sharesPointerBytes()
                ? String.format(java.util.Locale.ROOT, "Misma entrada física: 0x%08X", sourceSlot)
                : String.format(java.util.Locale.ROOT, "Entradas distintas: 0x%08X y 0x%08X", sourceSlot, peerSlot);
            return map.label() + "\n" + pointers
                + String.format(java.util.Locale.ROOT, " · Misma cabecera: 0x%08X", header);
        }
    }

    public List<MapDirectoryAlias> mapDirectoryAliases() {
        return catalog.values().stream()
            .filter(row -> row != current && row.catalogIdentity == current.catalogIdentity
                && row.mapHeaderAddress() == current.mapHeaderAddress())
            .sorted(java.util.Comparator.comparingInt(row -> id(row.group, row.map)))
            .map(row -> new MapDirectoryAlias(current, row, stamp)).toList();
    }

    public RomMapNavigation inspectMapDirectoryAlias(MapDirectoryAlias row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.map.group, row.map.map)) != row.map)
            throw new IllegalArgumentException("La entrada no pertenece a este mapa abierto");
        return moveTo(row.map, null);
    }

    /** Header slots only: equality does not resolve downstream calls, bytes, or execution. */
    public enum HeaderSlot {
        EVENTS("Descriptor de eventos"), SCRIPTS("Inicio de scripts de mapa"),
        CONNECTIONS("Descriptor de conexiones");

        public final String label;
        HeaderSlot(String label) { this.label = label; }
        private long address(FireRedMapCatalog.Entry e) {
            switch (this) {
                case EVENTS: return e.eventRoot;
                case SCRIPTS: return e.scriptRoot;
                case CONNECTIONS: return e.connectionRoot;
                default: throw new AssertionError(this);
            }
        }
    }

    public static final class HeaderPeer {
        public final FireRedMapCatalog.Entry map;
        public final HeaderSlot source, target;
        private final Object origin;

        private HeaderPeer(FireRedMapCatalog.Entry map, HeaderSlot source, HeaderSlot target, Object origin) {
            this.map = map; this.source = source; this.target = target; this.origin = origin;
        }

        public String label() {
            return map.label() + "\n" + source.label + (source == target
                ? " · misma dirección" : " → " + target.label + " · distinto tipo, misma dirección");
        }
    }

    /** Report exact non-null targets of map-header pointers in the same catalog, not equal contents. */
    public List<HeaderPeer> sharedHeaderTargets() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var result = new ArrayList<HeaderPeer>();
        var slots = HeaderSlot.values();
        for (var candidate : maps) {
            if (candidate == current || candidate.catalogIdentity != current.catalogIdentity) continue;
            for (var source : slots) {
                long address = source.address(current);
                if (address == 0) continue;
                for (var target : slots)
                    if (target.address(candidate) == address)
                        result.add(new HeaderPeer(candidate, source, target, stamp));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public RomMapNavigation inspectHeaderPeer(HeaderPeer peer) {
        if (peer == null || peer.origin != stamp)
            throw new IllegalArgumentException("La referencia no pertenece a este mapa abierto");
        return moveTo(peer.map, null);
    }

    public static final class ConnectionListPeer {
        public final FireRedMapCatalog.Entry map;
        public final long bytes;
        public final boolean exact;
        private final Object origin;

        private ConnectionListPeer(FireRedMapCatalog.Entry map, long bytes, boolean exact, Object origin) {
            this.map = map; this.bytes = bytes; this.exact = exact; this.origin = origin;
        }

        public String label() {
            return map.label() + "\n" + (exact ? "Misma lista de registros" : "Solapamiento parcial de bytes")
                    + " · " + bytes + " bytes";
        }
    }

    /** Compare validated non-empty record ranges, independent of the descriptor address. */
    public List<ConnectionListPeer> sharedConnectionLists() {
        if (current.connectionRows == 0) return List.of();
        long from = current.connectionRows, end = from + 12L * current.links.size();
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var result = new ArrayList<ConnectionListPeer>();
        for (var candidate : maps) {
            if (candidate == current || candidate.catalogIdentity != current.catalogIdentity
                    || candidate.connectionRows == 0) continue;
            long peerFrom = candidate.connectionRows, peerEnd = peerFrom + 12L * candidate.links.size();
            long overlap = Math.min(end, peerEnd) - Math.max(from, peerFrom);
            if (overlap > 0)
                result.add(new ConnectionListPeer(candidate, overlap, from == peerFrom && end == peerEnd, stamp));
        }
        return List.copyOf(result);
    }

    public RomMapNavigation inspectConnectionListPeer(ConnectionListPeer peer) {
        if (peer == null || peer.origin != stamp)
            throw new IllegalArgumentException("La lista no pertenece a este mapa abierto");
        return moveTo(peer.map, null);
    }

    /** Intersection of validated descriptors or record tables; no travel or script inference. */
    public static final class ConnectionEventOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean sourceConnections, connectionDescriptor, eventDescriptor;
        public final long start, end;
        public final int firstConnection, lastConnection;
        private final String events;
        private final Object origin;

        private ConnectionEventOverlap(FireRedMapCatalog.Entry other, boolean sourceConnections,
                                       boolean connectionDescriptor, long connectionStart,
                                       FireRedMapCatalog.EventSpan event,
                                       long start, long end, Object origin) {
            this.other = other; this.sourceConnections = sourceConnections;
            this.connectionDescriptor = connectionDescriptor; eventDescriptor = event == null;
            this.start = start; this.end = end; this.origin = origin;
            firstConnection = connectionDescriptor ? 0 : (int)((start - connectionStart) / 12) + 1;
            lastConnection = connectionDescriptor ? 0 : (int)((end - 1 - connectionStart) / 12) + 1;
            events = eventDescriptor ? "Cabecera de eventos" : event.label(start, end);
        }

        public String label() {
            String links = connectionDescriptor ? "Cabecera de conexiones" : "Conexión #" + firstConnection;
            if (lastConnection != firstConnection) links += "–" + lastConnection;
            return other.label() + "\n" + (sourceConnections ? links + " · " + events : events + " · " + links)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void connectionEventRows(List<ConnectionEventOverlap> rows, FireRedMapCatalog.Entry other,
                                     FireRedMapCatalog.Entry connections, FireRedMapCatalog.Entry events,
                                     boolean sourceConnections) {
        for (boolean descriptor : new boolean[]{true, false}) {
            long from = descriptor ? connections.connectionRoot : connections.connectionRows;
            if (from == 0) continue;
            long end = from + (descriptor ? 8L : 12L * connections.links.size());
            if (events.eventRoot != 0)
                addConnectionEventRow(rows, other, sourceConnections, descriptor, from, end,
                        null, events.eventRoot, events.eventRoot + 20L);
            for (var event : events.eventSpans)
                addConnectionEventRow(rows, other, sourceConnections, descriptor, from, end,
                        event, event.start, event.end);
        }
    }

    private void addConnectionEventRow(List<ConnectionEventOverlap> rows, FireRedMapCatalog.Entry other,
                                      boolean sourceConnections, boolean descriptor, long from, long end,
                                      FireRedMapCatalog.EventSpan event, long eventStart, long eventEnd) {
        long lo = Math.max(from, eventStart), hi = Math.min(end, eventEnd);
        if (lo < hi) rows.add(new ConnectionEventOverlap(other, sourceConnections, descriptor,
                from, event, lo, hi, stamp));
    }

    public List<ConnectionEventOverlap> connectionEventOverlaps() {
        var rows = new ArrayList<ConnectionEventOverlap>();
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            connectionEventRows(rows, other, current, other, true);
            if (other != current) connectionEventRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectConnectionEventOverlap(ConnectionEventOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.other == current ? this : moveTo(row.other, null);
    }

    /** Connection record bytes also covered by a validated terrain or border grid. */
    public static final class ConnectionGridOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean border, sourceConnections;
        public final long start, end;
        public final int firstX, firstY, lastX, lastY, firstConnection, lastConnection;
        private final Object origin;

        private ConnectionGridOverlap(FireRedMapCatalog.Entry other, boolean border, boolean sourceConnections, long connectionStart,
                                      long gridStart, int width, long start, long end, Object origin) {
            this.other = other; this.border = border; this.sourceConnections = sourceConnections;
            this.start = start; this.end = end; this.origin = origin;
            int first = (int)((start - gridStart) / 2), last = (int)((end - 1 - gridStart) / 2);
            firstX = first % width; firstY = first / width; lastX = last % width; lastY = last / width;
            firstConnection = (int)((start - connectionStart) / 12) + 1;
            lastConnection = (int)((end - 1 - connectionStart) / 12) + 1;
        }

        public String label() {
            String links = "Conexión #" + firstConnection;
            if (lastConnection != firstConnection) links += "–" + lastConnection;
            String cells = (border ? "Borde" : "Terreno") + " (" + firstX + ", " + firstY + ")";
            if (firstX != lastX || firstY != lastY) cells += " → (" + lastX + ", " + lastY + ")";
            return other.label() + "\n" + (sourceConnections ? links + " · " + cells : cells + " · " + links)
                    + " · " + (end - start) + " bytes";
        }
    }

    private void connectionGridRows(List<ConnectionGridOverlap> rows, FireRedMapCatalog.Entry other,
                                    FireRedMapCatalog.Entry links, FireRedMapCatalog.Entry grid,
                                    boolean sourceConnections) {
        long from = links.connectionRows;
        if (from == 0) return;
        long end = from + 12L * links.links.size();
        long lo = Math.max(from, grid.gridStart), hi = Math.min(end, grid.gridEnd);
        if (lo < hi) rows.add(new ConnectionGridOverlap(other, false, sourceConnections, from,
                grid.gridStart, grid.width, lo, hi, stamp));
        lo = Math.max(from, grid.border.start); hi = Math.min(end, grid.border.end);
        if (lo < hi) rows.add(new ConnectionGridOverlap(other, true, sourceConnections, from,
                grid.border.start, grid.border.width, lo, hi, stamp));
    }

    public List<ConnectionGridOverlap> connectionGridOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<ConnectionGridOverlap>();
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            connectionGridRows(rows, other, current, other, true);
            if (other != current) connectionGridRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectConnectionGridOverlap(ConnectionGridOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return moveTo(row.other, null);
    }

    /** Bytes interpreted both as map metadata and as packed terrain or border words. */
    public static final class MapMetadataOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean layout, border, sourceMetadata;
        public final long start, end;
        public final int firstX, firstY, lastX, lastY;
        private final Object origin;

        private MapMetadataOverlap(FireRedMapCatalog.Entry other, boolean layout, boolean border,
                                   boolean sourceMetadata, long start, long end,
                                   long wordsStart, int width, Object origin) {
            this.other = other; this.layout = layout; this.border = border;
            this.sourceMetadata = sourceMetadata; this.start = start; this.end = end; this.origin = origin;
            int first = (int)((start - wordsStart) / 2), last = (int)((end - 1 - wordsStart) / 2);
            firstX = first % width; firstY = first / width; lastX = last % width; lastY = last / width;
        }

        public String label() {
            String metadata = layout ? "Disposición" : "Cabecera de mapa";
            String words = (border ? "Borde" : "Terreno") + " (" + firstX + ", " + firstY + ")";
            if (firstX != lastX || firstY != lastY) words += " → (" + lastX + ", " + lastY + ")";
            return other.label() + "\n" + (sourceMetadata ? metadata + " · " + words : words + " · " + metadata)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void mapMetadataRows(List<MapMetadataOverlap> rows, FireRedMapCatalog.Entry other,
                                 FireRedMapCatalog.Entry metadata, FireRedMapCatalog.Entry grid,
                                 boolean sourceMetadata) {
        for (boolean layout : new boolean[]{false, true}) {
            long from = layout ? metadata.layoutRecord : metadata.mapHeaderAddress();
            for (boolean border : new boolean[]{false, true}) {
                long wordsStart = border ? grid.border.start : grid.gridStart;
                long start = Math.max(from, wordsStart);
                long end = Math.min(from + 28L, border ? grid.border.end : grid.gridEnd);
                if (start < end) rows.add(new MapMetadataOverlap(other, layout, border, sourceMetadata,
                        start, end, wordsStart, border ? grid.border.width : grid.width, stamp));
            }
        }
    }

    public List<MapMetadataOverlap> mapMetadataOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<MapMetadataOverlap>();
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            mapMetadataRows(rows, other, current, other, true);
            if (other != current) mapMetadataRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectMapMetadataOverlap(MapMetadataOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return moveTo(row.other, null);
    }

    /** Shared physical bytes, not an inferred route or permission to edit either record. */
    public static final class MetadataConnectionOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean layout, sourceMetadata, descriptor;
        public final long start, end;
        public final int firstConnection, lastConnection;
        private final Object origin;

        private MetadataConnectionOverlap(FireRedMapCatalog.Entry other, boolean layout,
                boolean sourceMetadata, boolean descriptor, long connectionStart,
                long start, long end, Object origin) {
            this.other = other; this.layout = layout; this.sourceMetadata = sourceMetadata;
            this.descriptor = descriptor; this.start = start; this.end = end; this.origin = origin;
            firstConnection = descriptor ? 0 : (int)((start - connectionStart) / 12) + 1;
            lastConnection = descriptor ? 0 : (int)((end - 1 - connectionStart) / 12) + 1;
        }

        public String label() {
            String metadata = layout ? "Disposición" : "Cabecera de mapa";
            String connection = descriptor ? "Cabecera de conexiones" : "Conexión #" + firstConnection;
            if (lastConnection != firstConnection) connection += "–" + lastConnection;
            return other.label() + "\n" + (sourceMetadata ? metadata + " · " + connection : connection + " · " + metadata)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void metadataConnectionRows(List<MetadataConnectionOverlap> rows, FireRedMapCatalog.Entry other,
            FireRedMapCatalog.Entry metadata, FireRedMapCatalog.Entry connections, boolean sourceMetadata) {
        for (boolean layout : new boolean[]{false, true}) {
            long from = layout ? metadata.layoutRecord : metadata.mapHeaderAddress();
            for (boolean descriptor : new boolean[]{true, false}) {
                long connectionStart = descriptor ? connections.connectionRoot : connections.connectionRows;
                if (connectionStart == 0) continue;
                long lo = Math.max(from, connectionStart);
                long hi = Math.min(from + 28L, connectionStart + (descriptor ? 8L : 12L * connections.links.size()));
                if (lo < hi) rows.add(new MetadataConnectionOverlap(other, layout, sourceMetadata,
                        descriptor, connectionStart, lo, hi, stamp));
            }
        }
    }

    public List<MetadataConnectionOverlap> metadataConnectionOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<MetadataConnectionOverlap>();
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            metadataConnectionRows(rows, other, current, other, true);
            if (other != current) metadataConnectionRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectMetadataConnectionOverlap(MetadataConnectionOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.other == current ? this : moveTo(row.other, null);
    }

    /** Physical reuse between fixed headers; the pointed-to graphics payload is not inferred. */
    public static final class TilesetMetadataOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean sourceTileset, layout;
        public final int roles;
        public final long start, end;
        private final Object origin;

        private TilesetMetadataOverlap(FireRedMapCatalog.Entry other, boolean sourceTileset,
                boolean layout, int roles, long start, long end, Object origin) {
            this.other = other; this.sourceTileset = sourceTileset; this.layout = layout;
            this.roles = roles; this.start = start; this.end = end; this.origin = origin;
        }

        public String label() {
            String graphic = "Cabecera gráfica · " + tilesetRoles(roles);
            String metadata = layout ? "Disposición" : "Cabecera de mapa";
            return other.label() + "\n" + (sourceTileset ? graphic + " · " + metadata : metadata + " · " + graphic)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void tilesetMetadataRows(List<TilesetMetadataOverlap> rows, FireRedMapCatalog.Entry other,
            FireRedMapCatalog.Entry tileset, FireRedMapCatalog.Entry metadata, boolean sourceTileset) {
        boolean both = tileset.primaryTileset == tileset.secondaryTileset;
        for (int role = 1; role <= (both ? 1 : 2); role++) {
            long from = role == 1 ? tileset.primaryTileset : tileset.secondaryTileset;
            for (boolean layout : new boolean[]{false, true}) {
                long metadataStart = layout ? metadata.layoutRecord : metadata.mapHeaderAddress();
                long lo = Math.max(from, metadataStart);
                long hi = Math.min(from + FireRedMapCatalog.TILESET_HEADER_BYTES, metadataStart + 28L);
                if (lo < hi)
                    rows.add(new TilesetMetadataOverlap(other, sourceTileset, layout, both ? 3 : role, lo, hi, stamp));
            }
        }
    }

    public List<TilesetMetadataOverlap> tilesetMetadataOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<TilesetMetadataOverlap>();
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            tilesetMetadataRows(rows, other, current, other, true);
            if (other != current) tilesetMetadataRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectTilesetMetadataOverlap(TilesetMetadataOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.other == current ? this : moveTo(row.other, null);
    }

    /** Exact overlap of a graphics header and validated connection bytes; never route inference. */
    public static final class TilesetConnectionOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean sourceHeader, descriptor;
        public final int roles, firstRow, lastRow;
        public final long headerStart, connectionStart, start, end;
        private final Object origin;

        private TilesetConnectionOverlap(FireRedMapCatalog.Entry other, boolean sourceHeader,
                boolean descriptor, int roles, long headerStart, long connectionStart,
                long start, long end, Object origin) {
            this.other = other; this.sourceHeader = sourceHeader; this.descriptor = descriptor;
            this.roles = roles; this.headerStart = headerStart; this.connectionStart = connectionStart;
            this.start = start; this.end = end; this.origin = origin;
            firstRow = descriptor ? 0 : (int)((start - connectionStart) / 12) + 1;
            lastRow = descriptor ? 0 : (int)((end - 1 - connectionStart) / 12) + 1;
        }

        public String label() {
            String header = "Cabecera gráfica · " + tilesetRoles(roles);
            String connection = descriptor ? "Cabecera de conexiones" : "Conexión #" + firstRow;
            if (lastRow != firstRow) connection += "–" + lastRow;
            return other.label() + "\n" + (sourceHeader ? header + " · " + connection : connection + " · " + header)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void tilesetConnectionRows(List<TilesetConnectionOverlap> rows, FireRedMapCatalog.Entry other,
            FireRedMapCatalog.Entry headers, FireRedMapCatalog.Entry connections, boolean sourceHeader) {
        boolean shared = headers.primaryTileset == headers.secondaryTileset;
        tilesetConnectionRow(rows, other, connections, sourceHeader, headers.primaryTileset, shared ? 3 : 1);
        if (!shared)
            tilesetConnectionRow(rows, other, connections, sourceHeader, headers.secondaryTileset, 2);
    }

    private void tilesetConnectionRow(List<TilesetConnectionOverlap> rows, FireRedMapCatalog.Entry other,
            FireRedMapCatalog.Entry connections, boolean sourceHeader, long header, int roles) {
        for (boolean descriptor : new boolean[]{true, false}) {
            long begin = descriptor ? connections.connectionRoot : connections.connectionRows;
            if (begin == 0) continue;
            long lo = Math.max(header, begin);
            long hi = Math.min(header + FireRedMapCatalog.TILESET_HEADER_BYTES,
                    begin + (descriptor ? 8L : 12L * connections.links.size()));
            if (lo < hi) rows.add(new TilesetConnectionOverlap(other, sourceHeader, descriptor,
                    roles, header, begin, lo, hi, stamp));
        }
    }

    public List<TilesetConnectionOverlap> tilesetConnectionOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<TilesetConnectionOverlap>();
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            tilesetConnectionRows(rows, other, current, other, true);
            if (other != current) tilesetConnectionRows(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectTilesetConnectionOverlap(TilesetConnectionOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.other == current ? this : moveTo(row.other, null);
    }

    /** Exact intersection of a fixed map record and validated event storage. */
    public static final class MetadataEventOverlap {
        public final FireRedMapCatalog.Entry other;
        public final boolean layout, sourceMetadata, descriptor;
        public final long start, end;
        public final int firstRow, lastRow; // -1 for an event descriptor, not an event row.
        private final String eventLabel;
        private final Object origin;

        private MetadataEventOverlap(FireRedMapCatalog.Entry other, boolean layout,
                                     boolean sourceMetadata, FireRedMapCatalog.EventSpan event,
                                     long start, long end, Object origin) {
            this.other = other; this.layout = layout; this.sourceMetadata = sourceMetadata;
            this.start = start; this.end = end; this.origin = origin;
            descriptor = event == null;
            firstRow = descriptor ? -1 : (int)((start - event.start) / event.stride);
            lastRow = descriptor ? -1 : (int)((end - 1 - event.start) / event.stride);
            eventLabel = descriptor ? "Cabecera de eventos" : event.label(start, end);
        }

        public String label() {
            String metadata = layout ? "Disposición" : "Cabecera de mapa";
            return other.label() + "\n" + (sourceMetadata ? metadata + " · " + eventLabel : eventLabel + " · " + metadata)
                    + String.format(java.util.Locale.ROOT, " · %d bytes desde 0x%08X", end - start, start);
        }
    }

    private void metadataEventRanges(List<MetadataEventOverlap> rows, FireRedMapCatalog.Entry other,
                                     FireRedMapCatalog.Entry metadata, FireRedMapCatalog.Entry events,
                                     boolean sourceMetadata) {
        for (boolean layout : new boolean[]{false, true}) {
            long from = layout ? metadata.layoutRecord : metadata.mapHeaderAddress();
            if (events.eventRoot != 0) {
                long lo = Math.max(from, events.eventRoot), hi = Math.min(from + 28L, events.eventRoot + 20L);
                if (lo < hi) rows.add(new MetadataEventOverlap(other, layout, sourceMetadata, null, lo, hi, stamp));
            }
            for (var event : events.eventSpans) {
                long lo = Math.max(from, event.start), hi = Math.min(from + 28L, event.end);
                if (lo < hi) rows.add(new MetadataEventOverlap(other, layout, sourceMetadata, event, lo, hi, stamp));
            }
        }
    }

    public List<MetadataEventOverlap> metadataEventOverlaps() {
        var maps = new ArrayList<>(catalog.values());
        maps.sort(java.util.Comparator.comparingInt(e -> id(e.group, e.map)));
        var rows = new ArrayList<MetadataEventOverlap>();
        for (var other : maps) {
            if (other.catalogIdentity != current.catalogIdentity) continue;
            metadataEventRanges(rows, other, current, other, true);
            if (other != current) metadataEventRanges(rows, other, other, current, false);
        }
        return List.copyOf(rows);
    }

    public RomMapNavigation inspectMetadataEventOverlap(MetadataEventOverlap row) {
        if (row == null || row.origin != stamp || catalog.get(id(row.other.group, row.other.map)) != row.other)
            throw new IllegalArgumentException("El solapamiento no pertenece a este mapa abierto");
        return row.other == current ? this : moveTo(row.other, null);
    }

    public List<Connection> connections() {
        List<Connection> results = new ArrayList<>();
        for (var edge : current.links) {
            var target = catalog.get(id(edge.group, edge.map));
            if (target != null && target.catalogIdentity == current.catalogIdentity)
                results.add(new Connection(this, current, target, edge));
        }
        return Collections.unmodifiableList(results);
    }

    public List<IncomingConnection> incomingConnections() {
        var rows = incoming.get(id(current.group, current.map));
        if (rows == null) return List.of();
        List<IncomingConnection> results = new ArrayList<>(rows.size());
        for (var row : rows) results.add(new IncomingConnection(this, row));
        return Collections.unmodifiableList(results);
    }

    public RomMapNavigation inspectOrigin(IncomingConnection link) {
        if (link == null || link.edge.origin != this)
            throw new IllegalArgumentException("La conexión no llega a este mapa abierto");
        return moveTo(link.source, null);
    }

    public RomMapNavigation follow(Connection link) {
        if (link == null || link.origin != this)
            throw new IllegalArgumentException("La conexión no parte de este mapa abierto");
        return moveTo(link.target, null);
    }

    /**
     * A confirmed source cell and an indexed target/slot make a static reference.
     * The indexed landing must be defined and is checked again when opening the destination.
     */
    public List<Warp> warps(FireRedMapCatalog.MapView source) {
        return warps(source.entry, source.structure);
    }

    List<Warp> warps(FireRedMapCatalog.Entry source, RomMapView structure) {
        List<Warp> results = new ArrayList<>();
        for (var row : outgoingWarps(source, structure)) if (row.reference != null)
            results.add(row.reference);
        return Collections.unmodifiableList(results);
    }

    public enum WarpStatus {
        SOURCE_UNCONFIRMED, DYNAMIC, INVALID_RECORD, MAP_NOT_INDEXED, FOREIGN_CATALOG, SLOT_NOT_INDEXED,
        LANDING_OUTSIDE, LANDING_UNDEFINED, INDEXED
    }

    /** Comparison of literal catalog slots, not a guarantee of an in-game return. */
    public enum WarpReturn { NOT_APPLICABLE, SOURCE_CHANGED, NO_STATIC_RECORD, SAME_SLOT, DIFFERENT_SLOT }

    public static final class OutgoingWarp {
        public final int sourceSlot, x, y;
        public final WarpStatus status;
        public final WarpReturn returnRecord;
        private final RomMapView.Overlay overlay;
        private final Warp reference;
        private final FireRedMapCatalog.WarpCell landing;

        private OutgoingWarp(int sourceSlot, RomMapView.Overlay overlay, WarpStatus status, Warp reference,
                             FireRedMapCatalog.WarpCell landing, WarpReturn returnRecord) {
            this.sourceSlot = sourceSlot; this.overlay = overlay; this.status = status;
            this.reference = reference; this.landing = landing; this.returnRecord = returnRecord;
            x = overlay.x; y = overlay.y;
        }

        public boolean inside(TileRectangle area) {
            return area != null && x >= area.left && x <= area.right && y >= area.top && y <= area.bottom;
        }

        public String label() {
            String source = "Acceso #" + sourceSlot + " (" + x + ", " + y + ")";
            switch (status) {
                case SOURCE_UNCONFIRMED: return source + " · Casilla de origen no confirmada";
                case DYNAMIC: return source + " · Destino dinámico; no se puede seguir en este visor";
                case MAP_NOT_INDEXED: return source + " · Mapa " + overlay.destinationMapGroup + " · "
                        + overlay.destinationMapNumber + " fuera del catálogo";
                case FOREIGN_CATALOG: return source + " · Mapa de destino en otro catálogo; no se puede seguir";
                case SLOT_NOT_INDEXED: return source + " · Acceso #" + overlay.destinationWarpId
                        + " no registrado en el mapa " + overlay.destinationMapGroup + " · " + overlay.destinationMapNumber;
                case LANDING_OUTSIDE:
                case LANDING_UNDEFINED:
                    return source + " → Mapa " + overlay.destinationMapGroup + " · " + overlay.destinationMapNumber
                            + " · Acceso #" + overlay.destinationWarpId + " (" + landing.x + ", " + landing.y + ")"
                            + (status == WarpStatus.LANDING_OUTSIDE ? " · Fuera del trazado" : " · Terreno no definido");
                case INDEXED: return source + " → " + reference.target.label() + " · Acceso #" + reference.slot
                        + " (" + landing.x + ", " + landing.y + ")"
                        + "\n" + returnLabel() + " · Solo catálogo; no confirma tránsito en el juego.";
                default: return source + " · Registro de destino incompleto o inválido";
            }
        }

        private String returnLabel() {
            switch (returnRecord) {
                case SAME_SLOT: return "El destino referencia este mismo acceso";
                case DIFFERENT_SLOT: return "El destino referencia otro acceso";
                case NO_STATIC_RECORD: return "Sin retorno estático confirmado";
                case SOURCE_CHANGED: return "El origen no coincide con el catálogo indexado";
                default: throw new AssertionError(returnRecord);
            }
        }
    }

    private WarpReturn warpReturn(int slot, Warp reference) {
        var indexed = current.staticWarps.stream().filter(w -> w.slot == slot).findFirst().orElse(null);
        if (indexed == null || indexed.x != reference.x || indexed.y != reference.y
                || indexed.group != reference.target.group || indexed.map != reference.target.map
                || indexed.targetSlot != reference.slot
                || current.warpCells.get(slot).location != RomMapEventIndex.Location.DEFINED_CELL)
            return WarpReturn.SOURCE_CHANGED;
        var regreso = reference.target.staticWarps.stream().filter(w -> w.slot == reference.slot)
                .findFirst().orElse(null);
        if (regreso == null) return WarpReturn.NO_STATIC_RECORD;
        return regreso.group == current.group && regreso.map == current.map && regreso.targetSlot == slot
                ? WarpReturn.SAME_SLOT : WarpReturn.DIFFERENT_SLOT;
    }

    public List<OutgoingWarp> outgoingWarps(FireRedMapCatalog.MapView source) {
        return outgoingWarps(source.entry, source.structure);
    }

    /** Preserve the table's original slots even for dynamic or unresolved records. */
    List<OutgoingWarp> outgoingWarps(FireRedMapCatalog.Entry source, RomMapView structure) {
        if (!sameMap(current, source)) return List.of();
        List<OutgoingWarp> results = new ArrayList<>();
        for (var placed : new RomMapEventIndex(structure).entries) {
            var overlay = placed.overlay;
            if (overlay.kind != RomMapView.OverlayKind.WARP) continue;
            Integer group = overlay.destinationMapGroup, map = overlay.destinationMapNumber, slot = overlay.destinationWarpId;
            WarpStatus status;
            Warp reference = null;
            FireRedMapCatalog.WarpCell landing = null;
            if (placed.location != RomMapEventIndex.Location.DEFINED_CELL) status = WarpStatus.SOURCE_UNCONFIRMED;
            else if (group == null || map == null || slot == null || (group & ~255) != 0
                    || (map & ~255) != 0 || (slot & ~255) != 0) status = WarpStatus.INVALID_RECORD;
            else if (group == 255 || map == 255 || slot == 255) status = WarpStatus.DYNAMIC;
            else {
                var target = catalog.get(id(group, map));
                if (target == null) status = WarpStatus.MAP_NOT_INDEXED;
                else if (target.catalogIdentity != current.catalogIdentity) status = WarpStatus.FOREIGN_CATALOG;
                else if (slot >= target.warpCells.size()) status = WarpStatus.SLOT_NOT_INDEXED;
                else {
                    landing = target.warpCells.get(slot);
                    switch (landing.location) {
                        case OUTSIDE_LAYOUT: status = WarpStatus.LANDING_OUTSIDE; break;
                        case UNDEFINED_CELL: status = WarpStatus.LANDING_UNDEFINED; break;
                        case DEFINED_CELL:
                            status = WarpStatus.INDEXED;
                            reference = new Warp(this, target, overlay);
                            break;
                        default: status = WarpStatus.INVALID_RECORD;
                    }
                }
            }
            var returnRecord = reference == null ? WarpReturn.NOT_APPLICABLE : warpReturn(results.size(), reference);
            results.add(new OutgoingWarp(results.size(), overlay, status, reference, landing, returnRecord));
        }
        return Collections.unmodifiableList(results);
    }

    public static final class IncomingWarp {
        public final FireRedMapCatalog.Entry source;
        public final int sourceSlot, sourceX, sourceY, targetSlot, x, y;

        private IncomingWarp(FireRedMapCatalog.Entry source, FireRedMapCatalog.StaticWarp warp,
                             RomMapView.Overlay landing) {
            this.source = source;
            sourceSlot = warp.slot; sourceX = warp.x; sourceY = warp.y;
            targetSlot = warp.targetSlot; x = landing.x; y = landing.y;
        }

        public String label() {
            return source.label() + " · Acceso #" + sourceSlot + " (" + sourceX + ", " + sourceY + ")"
                    + "\n→ Acceso #" + targetSlot + " de este mapa (" + x + ", " + y + ")";
        }
    }

    public enum IncomingLanding {
        CONFIRMED, SLOT_NOT_INDEXED, OUTSIDE_LAYOUT, UNDEFINED_CELL, DISAGREES_WITH_CATALOG
    }

    /** A literal inbound record, even if its origin or landing is unusable. */
    public static final class IncomingReference {
        public final FireRedMapCatalog.Entry source;
        public final int sourceSlot, sourceX, sourceY, targetSlot;
        public final RomMapEventIndex.Location sourceLocation;
        public final IncomingLanding landing;
        private final FireRedMapCatalog.WarpCell indexed;
        private final IncomingWarp confirmed;

        private IncomingReference(FireRedMapCatalog.Entry source, FireRedMapCatalog.StaticWarp warp,
                                  RomMapEventIndex.Location sourceLocation, IncomingLanding landing,
                                  FireRedMapCatalog.WarpCell indexed, RomMapView.Overlay current) {
            this.source = source;
            sourceSlot = warp.slot; sourceX = warp.x; sourceY = warp.y; targetSlot = warp.targetSlot;
            this.sourceLocation = sourceLocation; this.landing = landing; this.indexed = indexed;
            confirmed = sourceLocation == RomMapEventIndex.Location.DEFINED_CELL
                    && landing == IncomingLanding.CONFIRMED ? new IncomingWarp(source, warp, current) : null;
        }

        /** Only these rows may highlight a cell in the opened map. */
        public IncomingWarp confirmed() { return confirmed; }

        public String label() {
            String result = source.label() + " · Acceso #" + sourceSlot + " (" + sourceX + ", " + sourceY + ")";
            switch (sourceLocation) {
                case OUTSIDE_LAYOUT: result += " · Origen fuera del trazado"; break;
                case UNDEFINED_CELL: result += " · Terreno de origen sin definir"; break;
                case DISAGREES_WITH_MAP: result += " · Origen distinto al catálogo"; break;
                default: break;
            }
            result += "\n→ Acceso #" + targetSlot + " de este mapa";
            if (indexed != null) result += " (" + indexed.x + ", " + indexed.y + ")";
            switch (landing) {
                case SLOT_NOT_INDEXED: return result + " · Acceso no registrado";
                case OUTSIDE_LAYOUT: return result + " · Llegada fuera del trazado";
                case UNDEFINED_CELL: return result + " · Terreno de llegada sin definir";
                case DISAGREES_WITH_CATALOG: return result + " · Llegada distinta al catálogo";
                case CONFIRMED: return result + " · Ubicación registrada, no tránsito confirmado";
                default: throw new AssertionError(landing);
            }
        }
    }

    public List<IncomingReference> incomingReferences(FireRedMapCatalog.MapView opened) {
        return incomingReferences(opened.entry, opened.structure);
    }

    List<IncomingReference> incomingReferences(FireRedMapCatalog.Entry opened, RomMapView structure) {
        if (!sameMap(current, opened) || current.width != structure.width || current.height != structure.height)
            return List.of();
        List<RomMapEventIndex.Entry> landings = new ArrayList<>();
        for (var row : new RomMapEventIndex(structure).entries)
            if (row.overlay.kind == RomMapView.OverlayKind.WARP) landings.add(row);
        // Do not index a possibly shifted table.
        if (landings.size() != current.warps) return List.of();
        List<IncomingReference> result = new ArrayList<>();
        for (var source : catalog.values()) for (var warp : source.staticWarps) {
            if (source.catalogIdentity != current.catalogIdentity
                    || warp.group != current.group || warp.map != current.map) continue;
            var sourceLocation = source.warpCells.get(warp.slot).location;
            if (source == current) {
                var actual = landings.get(warp.slot);
                if (actual.overlay.x != warp.x || actual.overlay.y != warp.y || actual.location != sourceLocation
                        || !Integer.valueOf(warp.group).equals(actual.overlay.destinationMapGroup)
                        || !Integer.valueOf(warp.map).equals(actual.overlay.destinationMapNumber)
                        || !Integer.valueOf(warp.targetSlot).equals(actual.overlay.destinationWarpId))
                    sourceLocation = RomMapEventIndex.Location.DISAGREES_WITH_MAP;
            }
            if (warp.targetSlot >= landings.size()) {
                result.add(new IncomingReference(source, warp, sourceLocation, IncomingLanding.SLOT_NOT_INDEXED, null, null));
                continue;
            }
            var actual = landings.get(warp.targetSlot);
            var indexed = current.warpCells.get(warp.targetSlot);
            IncomingLanding status;
            if (actual.overlay.x != indexed.x || actual.overlay.y != indexed.y || actual.location != indexed.location)
                status = IncomingLanding.DISAGREES_WITH_CATALOG;
            else {
                switch (indexed.location) {
                    case DEFINED_CELL: status = IncomingLanding.CONFIRMED; break;
                    case OUTSIDE_LAYOUT: status = IncomingLanding.OUTSIDE_LAYOUT; break;
                    case UNDEFINED_CELL: status = IncomingLanding.UNDEFINED_CELL; break;
                    default: status = IncomingLanding.DISAGREES_WITH_CATALOG; break;
                }
            }
            result.add(new IncomingReference(source, warp, sourceLocation, status, indexed, actual.overlay));
        }
        result.sort(java.util.Comparator.comparingInt((IncomingReference row) -> row.source.group)
                .thenComparingInt(row -> row.source.map).thenComparingInt(row -> row.sourceSlot));
        return Collections.unmodifiableList(result);
    }

    /** Confirmed geometry only. Unusable records remain visible in the read-only audit. */
    public List<IncomingWarp> incomingWarps(FireRedMapCatalog.MapView opened) {
        return incomingWarps(opened.entry, opened.structure);
    }

    List<IncomingWarp> incomingWarps(FireRedMapCatalog.Entry opened, RomMapView structure) {
        List<IncomingWarp> result = new ArrayList<>();
        for (var reference : incomingReferences(opened, structure))
            if (reference.confirmed() != null) result.add(reference.confirmed());
        return Collections.unmodifiableList(result);
    }

    /** A candidate from an exact opened view; not a verified destination or runtime transition. */
    public static final class CloneLink {
        private final Object origin;
        public final FireRedMapCatalog.Entry target;
        public final int sourceId, sourceX, sourceY, targetId;

        private CloneLink(Object origin, FireRedMapCatalog.Entry target, RomMapView.Overlay row) {
            this.origin = origin;
            this.target = target;
            sourceId = row.localId;
            sourceX = row.x;
            sourceY = row.y;
            targetId = row.objectCloneTarget.localId();
        }

        public String label() {
            return "Objeto " + sourceId + " · " + sourceX + ", " + sourceY
                + " → " + target.label() + " · Objeto " + targetId;
        }
    }

    public List<CloneLink> cloneLinks(FireRedMapCatalog.MapView opened) {
        return cloneLinks(opened.entry, opened.structure);
    }

    List<CloneLink> cloneLinks(FireRedMapCatalog.Entry opened, RomMapView structure) {
        if (!sameObjects(current, opened, structure)) return List.of();
        List<CloneLink> result = new ArrayList<>();
        Map<Integer, Integer> ids = new HashMap<>();
        var structureIndex = new RomMapEventIndex(structure);
        for (var placed : structureIndex.entries)
            if (placed.overlay.kind == RomMapView.OverlayKind.OBJECT && placed.overlay.localId != null)
                ids.merge(placed.overlay.localId, 1, Integer::sum);
        for (var placed : structureIndex.entries) {
            var row = placed.overlay;
            var tuple = row.objectCloneTarget;
            if (row.kind != RomMapView.OverlayKind.OBJECT || placed.location != RomMapEventIndex.Location.DEFINED_CELL
                    || tuple == null || !Integer.valueOf(255).equals(row.eventType)
                    || row.localId == null || row.localId == 0 || ids.getOrDefault(row.localId, 0) != 1) continue;
            // The ROM stores halfwords, but never silently truncate a map ID to eight bits.
            if (tuple.mapGroup() < 0 || tuple.mapGroup() > 255
                    || tuple.mapNumber() < 0 || tuple.mapNumber() > 255 || tuple.localId() <= 0) continue;
            var target = catalog.get(id(tuple.mapGroup(), tuple.mapNumber()));
            if (target != null && target.catalogIdentity == current.catalogIdentity
                    && tuple.localId() <= target.objects)
                result.add(new CloneLink(stamp, target, row));
        }
        return List.copyOf(result);
    }

    /** Validated by source handle, exact catalog destination, unique ID, ROM slot, type and terrain. */
    public CloneArrival cloneTarget(CloneLink link, FireRedMapCatalog.MapView opened) {
        return cloneTarget(link, opened.entry, opened.structure);
    }

    CloneArrival cloneTarget(CloneLink link, FireRedMapCatalog.Entry opened, RomMapView structure) {
        if (link == null || link.origin != stamp || !sameObjects(link.target, opened, structure)) return null;
        int slot = 0, matches = 0;
        RomMapView.Cell result = null;
        for (var placed : new RomMapEventIndex(structure).entries) {
            var row = placed.overlay;
            if (row.kind != RomMapView.OverlayKind.OBJECT) continue;
            slot++;
            if (!Integer.valueOf(link.targetId).equals(row.localId)) continue;
            matches++;
            // The runtime uses target ID minus one as the array index; do not search around mismatches.
            // A second-level clone is left unresolved, never traversed.
            if (slot == link.targetId && Integer.valueOf(0).equals(row.eventType)
                    && placed.location == RomMapEventIndex.Location.DEFINED_CELL)
                result = structure.cell(row.x, row.y);
        }
        return matches == 1 && result != null
                ? new CloneArrival(moveTo(link.target, null), result) : null;
    }

    public static final class CloneArrival {
        public final RomMapNavigation navigation;
        public final RomMapView.Cell cell;

        private CloneArrival(RomMapNavigation navigation, RomMapView.Cell cell) {
            this.navigation = navigation;
            this.cell = cell;
        }
    }

    private static boolean sameObjects(FireRedMapCatalog.Entry indexed, FireRedMapCatalog.Entry opened,
                                       RomMapView structure) {
        return sameMap(indexed, opened) && indexed.objects == opened.objects
            && indexed.layoutRecord == opened.layoutRecord && indexed.gridStart == opened.gridStart
            && opened.width == structure.width && opened.height == structure.height
            && structure.overlays.stream().filter(o -> o.kind == RomMapView.OverlayKind.OBJECT).count() == indexed.objects;
    }

    public RomMapNavigation follow(Warp warp) {
        if (warp == null || warp.origin != stamp)
            throw new IllegalArgumentException("El acceso no parte de este mapa abierto");
        return moveTo(warp.target, warp);
    }

    /** The activated destination is the exact record, not just any event on its cell. */
    public static final class Arrival {
        public final int slot;
        public final RomMapView.Cell cell;
        private final RomMapView view;
        private final RomMapView.Overlay overlay;

        private Arrival(int slot, RomMapView view, RomMapView.Overlay overlay) {
            this.slot = slot;
            this.view = view;
            this.overlay = overlay;
            cell = view.cell(overlay.x, overlay.y);
        }

        public String describeIn(RomMapEventInspector inspector) {
            return inspector.describeArrival(view, overlay, slot);
        }
    }

    public Arrival arrival(Warp warp, FireRedMapCatalog.MapView opened) {
        return arrival(warp, opened.entry, opened.structure);
    }

    /** A warp ID is its zero-based position among source-order warp records. */
    Arrival arrival(Warp warp, FireRedMapCatalog.Entry opened, RomMapView structure) {
        if (warp == null || (arrival != warp && (warp.origin != stamp || warp.target != current))
                || !sameMap(current, warp.target) || !sameMap(current, opened)) return null;
        int slot = 0;
        for (var placed : new RomMapEventIndex(structure).entries) {
            var overlay = placed.overlay;
            if (overlay.kind != RomMapView.OverlayKind.WARP) continue;
            if (slot++ == warp.slot) return placed.location == RomMapEventIndex.Location.DEFINED_CELL
                    && overlay.x == warp.targetX && overlay.y == warp.targetY ? new Arrival(warp.slot, structure, overlay) : null;
        }
        return null;
    }

    private static boolean sameMap(FireRedMapCatalog.Entry left, FireRedMapCatalog.Entry right) {
        return left.group == right.group && left.map == right.map && left.layoutId == right.layoutId
                && left.width == right.width && left.height == right.height && left.warps == right.warps;
    }

    private RomMapNavigation moveTo(FireRedMapCatalog.Entry target, Warp warp) {
        // Same-map inspection changes only the cell selection, not the back trail.
        if (target == current) return this;
        List<FireRedMapCatalog.Entry> next = new ArrayList<>(MAX_HISTORY);
        next.addAll(history.subList(Math.max(0, history.size() - MAX_HISTORY + 1), history.size()));
        next.add(current);
        return new RomMapNavigation(catalog, incoming, Collections.unmodifiableList(next), target, warp);
    }

    public RomMapNavigation back() {
        if (history.isEmpty()) return null;
        int last = history.size() - 1;
        return new RomMapNavigation(catalog, incoming, history.subList(0, last), history.get(last), null);
    }

    private static int id(int group, int map) {
        if ((group & ~255) != 0 || (map & ~255) != 0)
            throw new IllegalArgumentException("Identificador de mapa fuera de rango");
        return (group << 8) | map;
    }
}
