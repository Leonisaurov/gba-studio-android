package studio.gba.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static studio.gba.core.RomMapEventIndex.Location.*;
import static studio.gba.core.RomMapView.OverlayKind.*;

public final class RomMapEventIndexHarness {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static RomMapView.Overlay event(RomMapView.OverlayKind kind, int x, int y, boolean inMap, int z) {
        return new RomMapView.Overlay(kind, x, y, inMap, z, null, null, null,
                null, null, null, null, null);
    }

    private static void immutable(List<?> entries) {
        try {
            entries.clear();
            throw new AssertionError("Mutable event index");
        } catch (UnsupportedOperationException expected) {
            // Collection is immutable.
        }
    }

    public static void main(String[] args) {
        List<RomMapView.Cell> cells = new ArrayList<>();
        for (int y = 0; y < 3; y++) for (int x = 0; x < 4; x++)
            cells.add(new RomMapView.Cell(x, y, x == 3 && y == 1 ? 0x03ff : 0x1001));
        RomMapView.Overlay doorway = event(WARP, 1, 2, true, 1);
        RomMapView.Overlay trigger = event(COORDINATE, 1, 2, true, 2);
        RomMapView.Overlay sign = event(BACKGROUND, 3, 1, true, 1);
        RomMapView.Overlay npc = event(OBJECT, -1, 2, false, 1);
        RomMapView.Overlay inconsistent = event(WARP, 1, 2, false, 1);
        RomMapView.Overlay outsideButMarked = event(WARP, 4, 1, true, 1);
        List<RomMapView.Overlay> source = new ArrayList<>(Arrays.asList(
                doorway, trigger, sign, npc, inconsistent, outsideButMarked));
        RomMapView map = new RomMapView("Authored event index", 4, 3, null, cells, source);
        source.clear();
        RomMapEventIndex index = new RomMapEventIndex(map);
        check(index.entries.size() == 6);
        check(index.at(1, 2).size() == 2);
        check(index.at(1, 2).get(0).overlay == doorway);
        check(index.at(1, 2).get(1).overlay == trigger);
        check(index.at(1, 2).get(1).overlay.elevation == 2);
        check(index.at(1, 2).get(0).location == DEFINED_CELL);
        check(index.at(3, 1).get(0).overlay == sign);
        check(index.at(3, 1).get(0).location == UNDEFINED_CELL);
        check(index.unplaced.size() == 4);
        check(index.unplaced.get(0).overlay == sign && index.unplaced.get(0).location == UNDEFINED_CELL);
        check(index.unplaced.get(1).overlay == npc && index.unplaced.get(1).location == OUTSIDE_LAYOUT);
        check(index.unplaced.get(2).overlay == inconsistent && index.unplaced.get(2).location == DISAGREES_WITH_MAP);
        check(index.unplaced.get(3).overlay == outsideButMarked && index.unplaced.get(3).location == DISAGREES_WITH_MAP);
        check(index.at(-1, 2).isEmpty() && index.at(4, 1).isEmpty() && index.at(1, 1).isEmpty());
        immutable(index.at(1, 2));
        immutable(index.entries);
        immutable(index.unplaced);
        RomMapEventIndex empty = new RomMapEventIndex(
                new RomMapView("Empty", 4, 3, null, cells, Collections.emptyList()));
        check(empty.entries.isEmpty() && empty.unplaced.isEmpty() && empty.at(0, 0).isEmpty());
        System.out.println("STUDIO_AUTHORED_EVENT_INDEX_STACKED_UNDEFINED_OUTSIDE_IMMUTABLE_OK");
    }
}
