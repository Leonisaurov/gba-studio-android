package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Groups coordinate events by recorded trigger word, independent of script pointers. */
public final class RomMapTriggerIndex {
    public record Row(int slot, int x, int y, int index, RomMapEventIndex.Location location) {
        public boolean canHighlight() { return location == RomMapEventIndex.Location.DEFINED_CELL; }
        public String label() {
            String state = switch (location) {
                case OUTSIDE_LAYOUT -> " · Fuera del mapa";
                case UNDEFINED_CELL -> " · Terreno sin definir";
                case DISAGREES_WITH_MAP -> " · Ubicación contradictoria";
                default -> "";
            };
            return String.format(Locale.ROOT, "#%d · %d, %d · Índice 0x%04X%s", slot, x, y, index, state);
        }
    }

    public record Trigger(int value, int mapCount, List<Row> rows) {
        public Trigger { rows = List.copyOf(rows); }
        public String label() {
            return String.format(Locale.ROOT, "0x%04X · %d en la vista / %d en el mapa",
                    value, rows.size(), mapCount);
        }
    }

    private static final class Count {
        int mapCount;
        final List<Row> rows = new ArrayList<>();
    }

    public static List<Trigger> read(RomMapView map, TileRectangle area) {
        if (area != null && TileRectangle.inside(map.width, map.height,
                area.left, area.top, area.right, area.bottom) == null)
            throw new IndexOutOfBoundsException("Área fuera del mapa");
        int slot = 0;
        var counts = new TreeMap<Integer, Count>();
        for (var entry : new RomMapEventIndex(map).entries) {
            var o = entry.overlay;
            if (o.kind != RomMapView.OverlayKind.COORDINATE) continue;
            int source = slot++;
            if (o.trigger == null || o.trigger < 0 || o.trigger > 0xffff
                    || o.index == null || o.index < 0 || o.index > 0xffff) continue;
            var group = counts.computeIfAbsent(o.trigger, ignored -> new Count());
            group.mapCount++;
            if (area == null || o.x >= area.left && o.x <= area.right && o.y >= area.top && o.y <= area.bottom)
                group.rows.add(new Row(source, o.x, o.y, o.index, entry.location));
        }
        var found = new ArrayList<Trigger>();
        counts.forEach((value, group) -> {
            if (!group.rows.isEmpty()) found.add(new Trigger(value, group.mapCount, group.rows));
        });
        return List.copyOf(found);
    }

    private RomMapTriggerIndex() {}
}
