package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only event inspector; source order and metadata are independent of the terrain image. */
public final class RomMapEventInspector {
    final int width, height;
    private final RomMapView map;
    private final RomMapEventIndex index;
    private final RomMapTileUsageIndex tileUsage;
    private final Map<Integer, Integer> objectIdCounts = new HashMap<>();

    public RomMapEventInspector(RomMapView map) {
        this.map = map;
        width = map.width;
        height = map.height;
        index = new RomMapEventIndex(map);
        tileUsage = new RomMapTileUsageIndex(map);
        for (var entry : index.entries) {
            var row = entry.overlay;
            if (row.kind == RomMapView.OverlayKind.OBJECT && row.localId != null)
                objectIdCounts.merge(row.localId, 1, Integer::sum);
        }
    }

    static RomMapEventInspector sample() {
        List<RomMapView.Cell> cells = new ArrayList<>();
        for (int y = 0; y < 3; y++) for (int x = 0; x < 4; x++)
            cells.add(new RomMapView.Cell(x, y, x == 3 && y == 1 ? 0x03ff : 0x1001));
        var map = new RomMapView("Muestra de eventos", 4, 3, null, cells, List.of(
                event(RomMapView.OverlayKind.WARP, 1, 2, true, 1),
                event(RomMapView.OverlayKind.COORDINATE, 1, 2, true, 2),
                event(RomMapView.OverlayKind.BACKGROUND, 3, 1, true, null),
                event(RomMapView.OverlayKind.OBJECT, -1, 2, false, 1),
                event(RomMapView.OverlayKind.WARP, 1, 2, false, 1)));
        return new RomMapEventInspector(map);
    }

    private static RomMapView.Overlay event(RomMapView.OverlayKind kind, int x, int y,
            boolean inside, Integer elevation) {
        return new RomMapView.Overlay(kind, x, y, inside, elevation,
                null, null, null, null, null, null, null, null);
    }

    String marker(int x, int y) {
        int count = index.at(x, y).size();
        if (!map.cell(x, y).defined) return count == 0 ? "?" : "?" + count;
        return count == 0 ? "·" : String.valueOf(count);
    }

    public String cellLabel(int x, int y) {
        RomMapView.Cell cell = map.cell(x, y);
        String label = "Casilla " + x + ", " + y + " · " + countLabel(index.at(x, y).size());
        if (!cell.defined) return label + " · Terreno sin definir";
        var usage = tileUsage.find(cell.metatileId);
        if (usage.count == 1) return label + "\nÚnico uso en este mapa";
        return label + "\n" + usage.count + " usos en este mapa · Primer uso "
                + usage.first.x + ", " + usage.first.y
                + (usage.variants.size() > 1 ? " · " + usage.variants.size() + " variantes de altura/colisión" : "");
    }

    public List<String> details(int x, int y) {
        map.cell(x, y); // Validate that this is a selectable map cell.
        return format(index.at(x, y), false);
    }

    private Integer terrainElevation(RomMapEventIndex.Entry entry) {
        if (entry.location != RomMapEventIndex.Location.DEFINED_CELL) return null;
        return map.cell(entry.overlay.x, entry.overlay.y).elevation;
    }

    /** Summary for inspecting a proposed selection, not an edit verdict. */
    public String describeFootprint(int ax, int ay, int bx, int by) {
        var area = index.footprint(ax, ay, bx, by);
        int equal = 0, different = 0, missing = 0;
        for (var entry : area.confirmed) {
            if (entry.overlay.elevation == null) missing++;
            else if (entry.overlay.elevation.equals(terrainElevation(entry))) equal++;
            else different++;
        }
        int comparable = equal + different;
        String heights = comparable + missing == 0 ? "" :
                "\nAltura registrada vs. terreno: " + equal + " iguales · " + different
                + " distintas · " + missing + " sin dato (solo comparación numérica)";
        return "Registros estáticos en la selección: " + area.confirmed.size() + " confirmados en "
                + area.confirmedCells + " casillas"
                + (area.stackedCells == 0 ? "" : " · " + area.stackedCells + (area.stackedCells == 1 ? " casilla con varios eventos" : " casillas con varios eventos"))
                + "\nSin confirmar en la selección: " + area.unresolvedInSelection.size()
                + " · Fuera del mapa: " + area.outsideLayout.size() + heights;
    }

    /** Do not identify a stacked arrival by coordinates or reuse it on a reopened view. */
    String describeArrival(RomMapView view, RomMapView.Overlay overlay, int slot) {
        if (view != map) return null;
        for (var row : index.at(overlay.x, overlay.y)) {
            if (row.location == RomMapEventIndex.Location.DEFINED_CELL && row.overlay == overlay)
                return "Llegada confirmada · Acceso #" + slot + "\n" + format(row, true);
        }
        return null;
    }

    public static final class PlacedEvent {
        public final int x, y;
        public final String label;

        private PlacedEvent(int x, int y, String label) {
            this.x = x;
            this.y = y;
            this.label = label;
        }
    }

    /** Only confirmed terrain and coordinates can be picked from this list. */
    public List<PlacedEvent> placed(RomMapView.OverlayKind type) {
        List<PlacedEvent> rows = new ArrayList<>();
        for (RomMapEventIndex.Entry entry : index.entries) {
            RomMapView.Overlay overlay = entry.overlay;
            if (entry.location == RomMapEventIndex.Location.DEFINED_CELL && overlay.kind == type) {
                rows.add(new PlacedEvent(overlay.x, overlay.y, format(entry, true)));
            }
        }
        return Collections.unmodifiableList(rows);
    }

    /** Row/column order, preserving source order of all records stacked on a cell. */
    List<PlacedEvent> placedInside(TileRectangle area) {
        List<PlacedEvent> rows = new ArrayList<>();
        for (var entry : index.footprint(area.left, area.top, area.right, area.bottom).confirmed) {
            var overlay = entry.overlay;
            rows.add(new PlacedEvent(overlay.x, overlay.y, format(entry, true)));
        }
        rows.sort(Comparator.comparingInt((PlacedEvent row) -> row.y).thenComparingInt(row -> row.x));
        return Collections.unmodifiableList(rows);
    }

    public static final class AreaVariant {
        public final RomMapTileUsageIndex.Variant local;
        public final int mapCount;
        private AreaVariant(RomMapTileUsageIndex.Variant local, int mapCount) {
            this.local = local;
            this.mapCount = mapCount;
        }
        public String label() {
            return "Altura " + local.elevation + " · Colisión " + local.collision
                    + "\n" + local.count + " en el área / " + mapCount + " en el mapa"
                    + " · Primera casilla: " + local.first.x + ", " + local.first.y;
        }
    }

    public static final class AreaMetatile {
        public final RomMapTileUsageIndex.Usage local;
        public final int mapCount;

        public final List<AreaVariant> variants;

        private AreaMetatile(RomMapTileUsageIndex.Usage local, RomMapTileUsageIndex.Usage whole) {
            this.local = local;
            this.mapCount = whole.count;
            List<AreaVariant> matched = new ArrayList<>();
            int at = 0; // Both lists are sorted by exact raw word for this ID.
            for (var here : local.variants) {
                while (at < whole.variants.size() && whole.variants.get(at).first.raw < here.first.raw) at++;
                if (at == whole.variants.size() || whole.variants.get(at).first.raw != here.first.raw)
                    throw new IllegalStateException("Variante del área ausente del mapa");
                matched.add(new AreaVariant(here, whole.variants.get(at).count));
            }
            variants = Collections.unmodifiableList(matched);
        }

        public String label() {
            return "Metatile " + local.metatileId + " · " + local.count + " en el área / "
                    + mapCount + " en el mapa\nPrimero: " + local.first.x + ", " + local.first.y
                    + (local.variants.size() > 1 ? " · " + local.variants.size() + " variantes de altura/colisión" : "");
        }
    }

    static final class AreaTerrain {
        final List<AreaMetatile> tiles;
        final int undefinedCells;

        private AreaTerrain(List<AreaMetatile> tiles, int undefinedCells) {
            this.tiles = Collections.unmodifiableList(tiles);
            this.undefinedCells = undefinedCells;
        }
    }

    AreaTerrain terrainInside(TileRectangle area) {
        var localIndex = RomMapTileUsageIndex.within(map, area);
        List<AreaMetatile> tiles = new ArrayList<>();
        for (var local : localIndex.rows) {
            tiles.add(new AreaMetatile(local, tileUsage.find(local.metatileId)));
        }
        return new AreaTerrain(tiles, localIndex.undefinedCells);
    }

    List<RomMapView.Cell> exactCells(TileRectangle area, int raw, int offset, int limit) {
        var cells = new ArrayList<RomMapView.Cell>(limit);
        for (int y = area.top; y <= area.bottom; y++) {
            for (int x = area.left; x <= area.right; x++) {
                var cell = map.cell(x, y);
                if (!cell.defined || cell.raw != raw) continue;
                if (offset > 0) {
                    offset--;
                    continue;
                }
                cells.add(cell);
                if (cells.size() == limit) return Collections.unmodifiableList(cells);
            }
        }
        return Collections.unmodifiableList(cells);
    }

    public static final class UnplacedGroup {
        public final RomMapEventIndex.Location reason;
        public final List<String> rows;

        private UnplacedGroup(RomMapEventIndex.Location reason, List<String> rows) {
            this.reason = reason;
            this.rows = rows;
        }

        public String label() {
            String name;
            switch (reason) {
                case UNDEFINED_CELL: name = "Terreno sin definir"; break;
                case OUTSIDE_LAYOUT: name = "Fuera del mapa"; break;
                case DISAGREES_WITH_MAP: name = "Ubicación contradictoria"; break;
                default: throw new AssertionError(reason);
            }
            return name + " (" + rows.size() + ")";
        }
    }

    /** Split static records by reason; an area never borrows coordinates outside the rectangle. */
    public List<UnplacedGroup> unplacedGroups(TileRectangle area) {
        var source = area == null ? index.unplaced
                : index.footprint(area.left, area.top, area.right, area.bottom).unresolvedInSelection;
        var groups = new ArrayList<UnplacedGroup>();
        for (var reason : RomMapEventIndex.Location.values()) {
            List<RomMapEventIndex.Entry> matching = new ArrayList<>();
            for (var row : source) if (row.location == reason) matching.add(row);
            if (!matching.isEmpty()) groups.add(new UnplacedGroup(reason, format(matching, true)));
        }
        return Collections.unmodifiableList(groups);
    }

    public List<String> unresolved() {
        return format(index.unplaced, true);
    }

    public int unresolvedCount() {
        return index.unplaced.size();
    }

    private static String countLabel(int count) {
        return count == 1 ? "1 evento" : count + " eventos";
    }

    private List<String> format(List<RomMapEventIndex.Entry> entries, boolean includeCoordinates) {
        List<String> lines = new ArrayList<>();
        for (RomMapEventIndex.Entry entry : entries) lines.add(format(entry, includeCoordinates));
        return Collections.unmodifiableList(lines);
    }

    private String format(RomMapEventIndex.Entry entry, boolean includeCoordinates) {
        RomMapView.Overlay o = entry.overlay;
        String where = includeCoordinates ? " · " + o.x + ", " + o.y : "";
        String elevation = o.elevation == null ? " · Altura no indicada" : " · Altura " + o.elevation;
        Integer terrain = terrainElevation(entry);
        if (terrain != null && o.elevation != null)
            elevation += " · Terreno " + terrain + (terrain.equals(o.elevation) ? " (igual)" : " (distinto)");
        String status;
        switch (entry.location) {
            case DEFINED_CELL: status = ""; break;
            case UNDEFINED_CELL: status = " · Terreno sin definir"; break;
            case OUTSIDE_LAYOUT: status = " · Fuera del mapa"; break;
            case DISAGREES_WITH_MAP: status = " · Ubicación contradictoria"; break;
            default: throw new AssertionError(entry.location);
        }
        String identifiers = o.localId == null ? "" : " · ID " + o.localId;
        if (o.kind == RomMapView.OverlayKind.OBJECT) {
            // Count recorded IDs across this map, including unresolved positions.
            // A repeated ID is ambiguous metadata, not a runtime or placement verdict.
            int records = objectIdCounts.getOrDefault(o.localId, 0);
            if (records > 1) identifiers += " · ID repetido (" + records + " registros del mapa)";
            if (o.graphicsId != null) identifiers += " · Gráfico registrado " + o.graphicsId;
            if (o.eventType != null) identifiers += " · Tipo registrado " + o.eventType;
        }
        if (o.objectCloneTarget != null) {
            var target = o.objectCloneTarget;
            identifiers += " · Clon: destino registrado " + target.mapGroup() + "/"
                + target.mapNumber() + " · ID objetivo " + target.localId() + " (no comprobado)";
        }
        if (o.objectMovement != null) {
            var motion = o.objectMovement;
            identifiers += " · Movimiento registrado " + motion.type() + " · Rango X "
                    + motion.rangeX() + " / Y " + motion.rangeY();
            if (entry.location == RomMapEventIndex.Location.DEFINED_CELL
                    && (o.x - motion.rangeX() < 0 || o.y - motion.rangeY() < 0
                        || o.x + motion.rangeX() >= width || o.y + motion.rangeY() >= height))
                identifiers += " · Margen del rango fuera del mapa (no es una ruta)";
        }
        if (o.kind == RomMapView.OverlayKind.COORDINATE && o.trigger != null) {
            identifiers += " · Activador " + o.trigger;
            // Keep the raw pair: an index alone does not identify a runtime condition.
            if (o.index != null) identifiers += " · Índice registrado " + o.index;
        }
        if (o.scriptReference != null) {
            if (o.scriptReference == RomMapView.ScriptReference.ABSENT) identifiers += " · Sin dirección de script";
            else identifiers += " · Dirección de script "
                + String.format(java.util.Locale.ROOT, "0x%08X", o.scriptAddress)
                + (o.scriptReference == RomMapView.ScriptReference.IN_ROM
                    ? " (en ROM; no inspeccionada)" : " (fuera de la ROM)");
        }
        if (o.kind == RomMapView.OverlayKind.BACKGROUND && o.eventType != null) {
            identifiers += " · Tipo registrado " + o.eventType;
            if (o.eventType >= 0 && o.eventType <= 4)
                identifiers += " · Orientación registrada: " + switch (o.eventType) {
                    case 1 -> "norte";
                    case 2 -> "sur";
                    case 3 -> "este";
                    case 4 -> "oeste";
                    default -> "cualquiera";
                };
        }
        if (o.hiddenItem != null) {
            var item = o.hiddenItem;
            identifiers += " · Objeto oculto registrado " + item.itemId() + " · Índice de bandera "
                + item.flagIndex() + " · Cantidad registrada " + item.quantity()
                + " · Marca bajo los pies: " + (item.underfoot() ? "sí" : "no");
        }
        if (o.sourceWarpSlot != null) identifiers += " · Ranura local #" + o.sourceWarpSlot;
        if (o.destinationMapGroup != null && o.destinationMapNumber != null && o.destinationWarpId != null)
            identifiers += " · Destino registrado " + o.destinationMapGroup + "/"
                    + o.destinationMapNumber + " #" + o.destinationWarpId;
        return kind(o.kind) + where + elevation + identifiers + status;
    }

    private static String kind(RomMapView.OverlayKind kind) {
        switch (kind) {
            case OBJECT: return "Objeto";
            case WARP: return "Acceso";
            case COORDINATE: return "Disparador";
            case BACKGROUND: return "Evento de fondo";
            default: throw new AssertionError(kind);
        }
    }
}
