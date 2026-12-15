package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Counts observed packed terrain flags. These flags alone do not establish traversability. */
public final class RomMapTerrainProfile {
    public static final class Row {
        public final int elevation, collision, count;

        private Row(int elevation, int collision, int count) {
            this.elevation = elevation;
            this.collision = collision;
            this.count = count;
        }

        public String label() {
            return "Altura " + elevation + " · Colisión " + collision + " · " + count + (count == 1 ? " casilla" : " casillas");
        }
    }

    public final int defined, undefined;
    public final List<Row> rows;

    public static RomMapTerrainProfile read(RomMapView map, TileRectangle area) {
        return new RomMapTerrainProfile(Objects.requireNonNull(map), area);
    }

    private RomMapTerrainProfile(RomMapView map, TileRectangle area) {
        if (area != null && TileRectangle.inside(map.width, map.height,
                area.left, area.top, area.right, area.bottom) == null)
            throw new IndexOutOfBoundsException("Área de terreno fuera del mapa");
        int left = area == null ? 0 : area.left;
        int top = area == null ? 0 : area.top;
        int right = area == null ? map.width - 1 : area.right;
        int bottom = area == null ? map.height - 1 : area.bottom;
        int[][] counts = new int[16][4];
        int definedCount = 0, undefinedCount = 0;
        for (int y = top; y <= bottom; y++) for (int x = left; x <= right; x++) {
            var cell = map.cell(x, y);
            if (cell.defined) {
                counts[cell.elevation][cell.collision]++;
                definedCount++;
            } else undefinedCount++;
        }
        List<Row> observed = new ArrayList<>();
        for (int elevation = 0; elevation < counts.length; elevation++)
            for (int collision = 0; collision < counts[elevation].length; collision++)
                if (counts[elevation][collision] > 0)
                    observed.add(new Row(elevation, collision, counts[elevation][collision]));
        defined = definedCount;
        undefined = undefinedCount;
        rows = List.copyOf(observed);
    }

    public String summary() {
        StringBuilder text = new StringBuilder().append(defined).append(" definidas · ")
                .append(undefined).append(" sin definir");
        for (Row row : rows) text.append('\n').append(row.label());
        return text.append("\n\nValores registrados. No confirman si se puede pasar.").toString();
    }
}
