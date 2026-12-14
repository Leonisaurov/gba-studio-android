package studio.gba.core;

import java.util.ArrayList;
import java.util.List;

public final class RomMapTileUsageIndexHarness {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void immutable(List<?> list) {
        try {
            list.clear();
            throw new AssertionError("usage list is mutable");
        } catch (UnsupportedOperationException expected) {}
    }

    private static RomMapView map(int width, int... words) {
        List<RomMapView.Cell> cells = new ArrayList<>();
        for (int i = 0; i < words.length; i++)
            cells.add(new RomMapView.Cell(i % width, i / width, words[i]));
        return new RomMapView("Authored metatiles", width, words.length / width, null, cells, List.of());
    }

    public static void main(String[] args) {
        var authored = map(4, 0x1005, 0x03ff, 0x1805, 0x23ff,
                              0x1006, 0x1005, 0x3805, 0x03ff,
                              0x23ff, 0x1007, 0x1805, 0x0000);
        var index = new RomMapTileUsageIndex(authored);
        var repeated = index.find(5);
        check(index.undefinedCells == 2, "undefined sentinel counted separately");
        check(index.rows.size() == 5 && index.rows.get(0).metatileId == 0
                && index.rows.get(4).metatileId == 1023, "present IDs in stable numerical order");
        check(repeated.count == 5 && repeated.first == authored.cell(0,0), "ID use and first occurrence");
        check(repeated.variants.size() == 3, "same ID with distinct flags is not one exact cell form");
        var pass = repeated.variants.get(0);
        var collision = repeated.variants.get(1);
        var elevation = repeated.variants.get(2);
        check(pass.count == 2 && pass.elevation == 1 && pass.collision == 0
                && pass.first == authored.cell(0,0), "first exact variant");
        check(collision.count == 2 && collision.elevation == 1 && collision.collision == 2
                && collision.first == authored.cell(2,0), "different collision counts independently");
        check(elevation.count == 1 && elevation.elevation == 3 && elevation.collision == 2
                && elevation.first == authored.cell(2,1), "different elevation counts independently");
        check(index.find(1023).count == 2 && index.find(1023).first == authored.cell(3,0),
                "defined words sharing sentinel ID still count");
        check(index.find(8) == null && index.find(-1) == null && index.find(1024) == null,
                "unused and invalid IDs are not aliased");
        immutable(index.rows);
        immutable(repeated.variants);
        var unrelated = new RomMapTileUsageIndex(map(1, 0x03ff, 0x1005));
        check(unrelated.find(5).count == 1 && unrelated.find(5).first.y == 1 && index.find(5).count == 5,
                "lookups are scoped to their own map snapshot");
        var inspector = new RomMapEventInspector(authored);
        check(inspector.cellLabel(2,2).contains("5 usos en este mapa · Primer uso 0, 0")
                && inspector.cellLabel(2,2).contains("3 variantes de altura/colisión"), "usable repeated tile label");
        check(inspector.cellLabel(0,1).contains("Único uso"), "usable first and only tile label");
        check(inspector.cellLabel(1,0).contains("sin definir") && !inspector.cellLabel(1,0).contains("uso"),
                "undefined cell does not borrow same-ID usage");
        var empty = new RomMapTileUsageIndex(map(2, 0x03ff, 0x03ff, 0x03ff, 0x03ff));
        check(empty.undefinedCells == 4 && empty.rows.isEmpty() && empty.find(1023) == null,
                "all-undefined grid has no usage rows");
        var bounds = TileRectangle.inside(4,3,3,2,2,0);
        var scoped = RomMapTileUsageIndex.within(authored,bounds);
        check(scoped.find(5).count == 3 && scoped.find(5).first == authored.cell(2,0)
                && scoped.find(5).variants.size() == 2, "scope does not borrow variants/first from outside");
        check(scoped.find(1023).count == 1 && scoped.undefinedCells == 1 && scoped.find(6) == null,
                "inside undefined word remains separate from live ID 1023");
        try {
            RomMapTileUsageIndex.within(authored,TileRectangle.inside(5,3,4,0,4,1));
            throw new AssertionError("larger map area was clipped silently");
        } catch (IndexOutOfBoundsException expected) {}
        var selection = new RomMapEventAreaSelection(inspector);
        selection.begin();
        check(selection.capture(3,2) && selection.terrainRows().isEmpty(), "not ready at first corner");
        check(selection.capture(2,0) && selection.terrainRows().size() == 3, "three types in completed area");
        var selected = selection.terrainRows().get(1);
        check(selected.local.metatileId == 5 && selected.mapCount == 5
                && selected.label().contains("3 en el área / 5 en el mapa")
                && selected.label().contains("Primero: 2, 0"), "uses separate local and full count");
        check(selected.variants.size() == 2, "only variants present in the marked area are selectable");
        var near=selected.variants.get(0);
        var high=selected.variants.get(1);
        check(near.local.collision==2 && near.local.elevation==1 && near.local.count==2
                && near.mapCount==2 && near.local.first==authored.cell(2,0)
                && near.label().contains("2 en el área / 2 en el mapa"), "exact same-id collision variant count");
        check(high.local.collision==2 && high.local.elevation==3 && high.mapCount==1
                && high.local.first==authored.cell(2,1), "height variant and first in bounds");
        immutable(selected.variants);
        selection.begin();
        check(selection.capture(2,2)&&selection.capture(2,2), "one-cell exact variant scope");
        var only=selection.terrainRows().get(0).variants.get(0);
        check(only.local.count==1 && only.mapCount==2 && only.local.first==authored.cell(2,2),
                "origin remains local while full-map count includes earlier same variant");
        selection.begin();
        check(selection.capture(3,2)&&selection.capture(2,0), "restore original test scope");
        check(selection.label().contains("Casillas sin definir: 1"), "visible undefined count");
        immutable(selection.terrainRows());
        selection.cancel();
        check(selection.terrainRows().isEmpty(), "cancel clears prior result");
        selection.begin();
        check(selection.capture(1,0) && selection.capture(1,0) && selection.terrainRows().isEmpty()
                && selection.label().contains("Casillas sin definir: 1"), "undefined-only area has no selectable terrain");
        System.out.println("STUDIO_AREA_METATILES_RECTANGLE_EXCLUDES_UNDEFINED_AND_OUTSIDE_USES_OK");
        System.out.println("STUDIO_METATILE_USAGE_EXACT_VARIANTS_FIRST_POSITIONS_AND_SENTINEL_OK");
    }
}
