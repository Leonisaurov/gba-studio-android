package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;

/** Recorded coordinate, normal-object and directional background pointers. Does not read a byte of script data. */
public final class RomMapCoordinateScripts {
    public static final class Occurrence {
        public final int slot, x, y;
        public final Integer localId;
        public final RomMapView.OverlayKind kind;
        public final RomMapEventIndex.Location location;

        private Occurrence(int slot, RomMapEventIndex.Entry entry) {
            this.slot = slot;
            kind = entry.overlay.kind;
            localId = entry.overlay.localId;
            x = entry.overlay.x;
            y = entry.overlay.y;
            location = entry.location;
        }

        public boolean canHighlight() { return location == RomMapEventIndex.Location.DEFINED_CELL; }

        public String label() {
            String state;
            switch (location) {
                case OUTSIDE_LAYOUT: state = " · Fuera del mapa"; break;
                case UNDEFINED_CELL: state = " · Terreno sin definir"; break;
                case DISAGREES_WITH_MAP: state = " · Ubicación contradictoria"; break;
                default: state = "";
            }
            String source = switch (kind) {
                case OBJECT -> "Objeto #";
                case BACKGROUND -> "Evento de fondo #";
                default -> "Disparador #";
            };
            return source + slot
                    + (localId == null ? "" : " (ID " + localId + ")") + " · " + x + ", " + y + state;
        }
    }

    public static final class Address {
        public final long value;
        public final int mapCount;
        public final List<Occurrence> occurrences;

        private Address(long value, int mapCount, List<Occurrence> occurrences) {
            this.value = value;
            this.mapCount = mapCount;
            this.occurrences = List.copyOf(occurrences);
        }

        public String label() {
            return String.format(Locale.ROOT, "0x%08X", value) + " · "
                    + occurrences.size() + " en la vista / " + mapCount + " en el mapa";
        }
    }

    private static final class Count {
        int mapCount;
        final List<Occurrence> visible = new ArrayList<>();
    }

    public final List<Address> addresses;
    public final int absent, outsideRom, unclassified;
    private final boolean includesOtherEvents;

    private RomMapCoordinateScripts(List<Address> addresses, int absent, int outsideRom, int unclassified, boolean includesOtherEvents) {
        this.addresses = List.copyOf(addresses);
        this.absent = absent;
        this.outsideRom = outsideRom;
        this.unclassified = unclassified;
        this.includesOtherEvents = includesOtherEvents;
    }

    public static RomMapCoordinateScripts read(RomMapView map, TileRectangle area) {
        return read(map, area, false);
    }

    public static RomMapCoordinateScripts read(RomMapView map, TileRectangle area, boolean includeOtherEvents) {
        Objects.requireNonNull(map, "map");
        if (area != null && TileRectangle.inside(map.width, map.height,
                area.left, area.top, area.right, area.bottom) == null)
            throw new IndexOutOfBoundsException("Área fuera del mapa");
        int slot = 0, objectSlot = 0, backgroundSlot = 0, absent = 0, outside = 0, unknown = 0;
        var counts = new TreeMap<Long, Count>();
        for (var entry : new RomMapEventIndex(map).entries) {
            var row = entry.overlay;
            int originalSlot;
            if (row.kind == RomMapView.OverlayKind.COORDINATE) originalSlot = slot++;
            else if (includeOtherEvents && row.kind == RomMapView.OverlayKind.OBJECT) originalSlot = objectSlot++;
            else if (includeOtherEvents && row.kind == RomMapView.OverlayKind.BACKGROUND) {
                originalSlot = backgroundSlot++;
                if (row.eventType == null || row.eventType < 0 || row.eventType > 4) continue;
            } else continue;
            boolean visible = area == null || row.x >= area.left && row.x <= area.right
                    && row.y >= area.top && row.y <= area.bottom;
            if (row.scriptReference == RomMapView.ScriptReference.IN_ROM && row.scriptAddress != null
                    && row.scriptAddress >= 0x08000000L && row.scriptAddress < 0x0A000000L) {
                var count = counts.computeIfAbsent(row.scriptAddress, ignored -> new Count());
                count.mapCount++;
                if (visible) count.visible.add(new Occurrence(originalSlot, entry));
            } else if (visible) {
                if (row.scriptReference == RomMapView.ScriptReference.ABSENT && Long.valueOf(0).equals(row.scriptAddress))
                    absent++;
                else if (row.scriptReference == RomMapView.ScriptReference.OUTSIDE_ROM
                        && row.scriptAddress != null && row.scriptAddress > 0 && row.scriptAddress <= 0xFFFFFFFFL)
                    outside++;
                else unknown++;
            }
        }
        var addresses = new ArrayList<Address>();
        counts.forEach((value, count) -> {
            if (!count.visible.isEmpty()) addresses.add(new Address(value, count.mapCount, count.visible));
        });
        return new RomMapCoordinateScripts(addresses, absent, outside, unknown, includeOtherEvents);
    }

    public String summary() {
        return addresses.size() + " direcciones en la ROM · " + absent + " ausentes · "
                + outsideRom + " fuera de la ROM · " + unclassified + " sin clasificar\n"
                + (includesOtherEvents ? "Disparadores, objetos normales y eventos de fondo direccionales. Otros tipos de objeto quedan sin clasificar."
                    : "Solo disparadores de coordenadas.") + " No valida el script ni autoriza su edición.";
    }
}
