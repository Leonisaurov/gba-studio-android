package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

/** Read-only object-template graphics references, not rendered sprites or active actors. */
public final class RomMapObjectGraphics {
    public static final class Occurrence {
        public final int slot, localId, x, y;

        private Occurrence(int slot, RomMapView.Overlay row) {
            this.slot = slot;
            localId = row.localId;
            x = row.x;
            y = row.y;
        }

        public String label() {
            return "Registro #" + slot + " · ID local " + localId + " · Casilla " + x + ", " + y;
        }
    }

    public static final class Graphic {
        public final int id;
        public final List<Occurrence> occurrences;

        private Graphic(int id, List<Occurrence> occurrences) {
            this.id = id;
            this.occurrences = List.copyOf(occurrences);
        }

        public String label() {
            int n = occurrences.size();
            return "ID gráfico " + id + " · " + n + (n == 1 ? " referencia" : " referencias");
        }
    }

    public final List<Graphic> graphics;
    public final int outside, undefined, disagrees, unsupported, total;

    private RomMapObjectGraphics(List<Graphic> graphics, int outside, int undefined, int disagrees, int unsupported, int total) {
        this.graphics = List.copyOf(graphics);
        this.outside = outside;
        this.undefined = undefined;
        this.disagrees = disagrees;
        this.unsupported = unsupported;
        this.total = total;
    }

    public static RomMapObjectGraphics read(RomMapView map, TileRectangle area) {
        Objects.requireNonNull(map);
        if (area != null && TileRectangle.inside(map.width, map.height,
                area.left, area.top, area.right, area.bottom) == null)
            throw new IndexOutOfBoundsException("Área fuera del mapa");
        var indexed = new TreeMap<Integer, List<Occurrence>>();
        int slot = 0, outside = 0, undefined = 0, disagrees = 0, unsupported = 0, total = 0;
        for (var entry : new RomMapEventIndex(map).entries) {
            var row = entry.overlay;
            if (row.kind != RomMapView.OverlayKind.OBJECT) continue;
            int here = slot++;
            if (area != null && (row.x < area.left || row.x > area.right || row.y < area.top || row.y > area.bottom))
                continue;
            total++;
            switch (entry.location) {
                case OUTSIDE_LAYOUT: outside++; continue;
                case UNDEFINED_CELL: undefined++; continue;
                case DISAGREES_WITH_MAP: disagrees++; continue;
                case DEFINED_CELL: break;
            }
            // Other template types use a different structure. We cannot confirm those IDs.
            if (row.eventType == null || row.eventType != 0 || row.graphicsId == null
                    || row.graphicsId < 0 || row.graphicsId > 255 || row.localId == null
                    || row.localId < 0 || row.localId > 255) {
                unsupported++;
                continue;
            }
            indexed.computeIfAbsent(row.graphicsId, ignored -> new ArrayList<>()).add(new Occurrence(here, row));
        }
        var graphics = new ArrayList<Graphic>();
        indexed.forEach((id, rows) -> graphics.add(new Graphic(id, rows)));
        return new RomMapObjectGraphics(graphics, outside, undefined, disagrees, unsupported, total);
    }

    public String summary() {
        return total + " registros · " + outside + " fuera del mapa · " + undefined + " en terreno sin definir · "
                + disagrees + " con coordenadas contradictorias · " + unsupported + " sin ID confirmado\nSon IDs registrados; no identifican una imagen decodificada.";
    }
}
