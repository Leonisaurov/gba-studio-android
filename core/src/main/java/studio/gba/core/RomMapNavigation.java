package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only traversal of catalog connections, not warp execution or write authority. */
public final class RomMapNavigation {
    private static final int MAX_HISTORY = 32;
    private final Map<Integer, FireRedMapCatalog.Entry> catalog;
    private final List<FireRedMapCatalog.Entry> history;
    public final FireRedMapCatalog.Entry current;

    public static final class Connection {
        public final FireRedMapCatalog.Entry target;
        public final int direction, displacement;
        private final RomMapNavigation origin;

        private Connection(RomMapNavigation origin, FireRedMapCatalog.Entry target, FireRedMapCatalog.Link link) {
            this.origin = origin;
            this.target = target;
            direction = link.direction;
            displacement = link.offset;
        }

        public String label() {
            return target.label() + " · Conexión " + direction + " · Desplazamiento " + displacement;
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
        return new RomMapNavigation(Collections.unmodifiableMap(catalog), List.of(), initial);
    }

    private RomMapNavigation(Map<Integer, FireRedMapCatalog.Entry> catalog,
                             List<FireRedMapCatalog.Entry> history, FireRedMapCatalog.Entry current) {
        this.catalog = catalog;
        this.history = history;
        this.current = current;
    }

    public List<Connection> connections() {
        List<Connection> results = new ArrayList<>();
        for (var edge : current.links) {
            var target = catalog.get(id(edge.group, edge.map));
            if (target != null) results.add(new Connection(this, target, edge));
        }
        return Collections.unmodifiableList(results);
    }

    public RomMapNavigation follow(Connection link) {
        if (link == null || link.origin != this)
            throw new IllegalArgumentException("La conexión no parte de este mapa abierto");
        // A self-link can be listed, but does not invent an extra back step.
        if (link.target == current) return this;
        List<FireRedMapCatalog.Entry> next = new ArrayList<>(MAX_HISTORY);
        next.addAll(history.subList(Math.max(0, history.size() - MAX_HISTORY + 1), history.size()));
        next.add(current);
        return new RomMapNavigation(catalog, Collections.unmodifiableList(next), link.target);
    }

    public RomMapNavigation back() {
        if (history.isEmpty()) return null;
        int last = history.size() - 1;
        return new RomMapNavigation(catalog, history.subList(0, last), history.get(last));
    }

    private static int id(int group, int map) {
        if ((group & ~255) != 0 || (map & ~255) != 0)
            throw new IllegalArgumentException("Identificador de mapa fuera de rango");
        return (group << 8) | map;
    }
}
