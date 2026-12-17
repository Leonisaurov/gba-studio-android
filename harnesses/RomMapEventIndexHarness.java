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

    private static void authoredInspector() {
        RomMapEventInspector inspector = RomMapEventInspector.sample();
        check(inspector.width == 4 && inspector.height == 3);
        check(inspector.marker(1, 2).equals("2") && inspector.marker(3, 1).equals("?1"));
        check(inspector.marker(0, 0).equals("·"));
        check(inspector.cellLabel(1, 2).equals("Casilla 1, 2 · 2 eventos\n11 usos en este mapa · Primer uso 0, 0"));
        check(inspector.cellLabel(3, 1).contains("Terreno sin definir"));
        check(inspector.details(1, 2).equals(List.of("Acceso · Altura 1 · Terreno 1 (igual)", "Disparador · Altura 2 · Terreno 1 (distinto)")));
        check(inspector.details(3, 1).equals(List.of(
                "Evento de fondo · Altura no indicada · Terreno sin definir")));
        check(inspector.details(0, 0).isEmpty());
        check(inspector.unresolvedCount() == 3);
        check(inspector.unresolved().equals(List.of(
                "Evento de fondo · 3, 1 · Altura no indicada · Terreno sin definir",
                "Objeto · -1, 2 · Altura 1 · Fuera del mapa",
                "Acceso · 1, 2 · Altura 1 · Ubicación contradictoria")));
        var access = inspector.placed(WARP);
        check(access.size() == 1);
        check(access.get(0).x == 1 && access.get(0).y == 2);
        check(access.get(0).label.equals("Acceso · 1, 2 · Altura 1 · Terreno 1 (igual)"));
        check(inspector.placed(COORDINATE).get(0).label.equals("Disparador · 1, 2 · Altura 2 · Terreno 1 (distinto)"));
        check(inspector.placed(BACKGROUND).isEmpty() && inspector.placed(OBJECT).isEmpty());
        immutable(access);
        System.out.println("STUDIO_MAP_EVENT_PICKER_FILTERS_UNRESOLVED_AND_KEEPS_STACKS_OK");
        immutable(inspector.details(1, 2));
        immutable(inspector.unresolved());
        try {
            inspector.details(-1, 2);
            throw new AssertionError("Accepted an out-of-bounds selection");
        } catch (IndexOutOfBoundsException expected) {
            // The outside object is described only in the separate unresolved list.
        }
        System.out.println("STUDIO_AUTHORED_EVENT_INSPECTOR_LABELS_STACKS_AND_STATUS_OK");
    }

    private static void authoredMetadata() {
        var warp = new RomMapView.Overlay(WARP, 0, 0, true, 1, null, null, null, 4, 2, 0, null, null);
        var trigger = new RomMapView.Overlay(COORDINATE, 0, 0, true, 2, null, null, null,
                null, null, null, 9, null);
        var npc = new RomMapView.Overlay(OBJECT, 0, 0, true, 3, 7, 2, null, null, null, null, null, null);
        var secondWarp = new RomMapView.Overlay(WARP, 0, 0, true, 4, null, null, null, 3, 5, 2, null, null);
        var incomplete = new RomMapView.Overlay(WARP, 1, 0, true, 1, null, null, null, 4, null, 0,
                null, null);
        var inspector = new RomMapEventInspector(new RomMapView("Metadata fixture", 1, 1, null,
                List.of(new RomMapView.Cell(0, 0, 0x1001)), List.of(warp, trigger, npc, secondWarp, incomplete)));
        check(inspector.details(0, 0).equals(List.of(
                "Acceso · Altura 1 · Terreno 1 (igual) · Destino registrado 4/2 #0",
                "Disparador · Altura 2 · Terreno 1 (distinto) · Activador 9",
                "Objeto · Altura 3 · Terreno 1 (distinto) · ID 7 · Gráfico registrado 2",
                "Acceso · Altura 4 · Terreno 1 (distinto) · Destino registrado 3/5 #2")));
        var access = inspector.placed(WARP);
        check(access.size() == 2);
        check(access.get(0).label.equals("Acceso · 0, 0 · Altura 1 · Terreno 1 (igual) · Destino registrado 4/2 #0"));
        check(access.get(1).label.equals("Acceso · 0, 0 · Altura 4 · Terreno 1 (distinto) · Destino registrado 3/5 #2"));
        check(inspector.unresolved().equals(List.of("Acceso · 1, 0 · Altura 1 · Ubicación contradictoria")));
        System.out.println("STUDIO_MAP_EVENT_METADATA_CONSERVATIVE_LABELS_OK");
    }

    private static void footprint() {
        var cells = new ArrayList<RomMapView.Cell>();
        for (int y = 0; y < 3; y++) for (int x = 0; x < 4; x++)
            cells.add(new RomMapView.Cell(x, y, x == 3 && y == 1 ? 0x03ff : 0x1001));
        var first = event(WARP, 1, 2, true, 2);
        var undefined = event(BACKGROUND, 3, 1, true, 4);
        var outside = event(BACKGROUND, -1, 2, false, 1);
        var contradictory = event(OBJECT, 2, 1, false, 5);
        var stacked = event(COORDINATE, 1, 2, true, 6);
        var sameHeight = event(OBJECT, 1, 2, true, 2);
        var separate = event(COORDINATE, 2, 2, true, 1);
        var flaggedOutside = event(OBJECT, 0, 3, true, 1);
        var notSelected = event(WARP, 0, 0, true, 1);
        var map = new RomMapView("Authored event areas", 4, 3, null, cells, List.of(
                first, undefined, outside, contradictory, stacked, sameHeight, separate, flaggedOutside, notSelected));
        var index = new RomMapEventIndex(map);
        var area = index.footprint(3, 2, 1, 1);
        check(area.x0 == 1 && area.y0 == 1 && area.x1 == 3 && area.y1 == 2);
        check(area.confirmedCells == 2 && area.stackedCells == 1);
        check(area.confirmed.size() == 4 && area.confirmed.get(0).overlay == first
                && area.confirmed.get(1).overlay == stacked && area.confirmed.get(2).overlay == sameHeight
                && area.confirmed.get(3).overlay == separate);
        check(area.unresolvedInSelection.size() == 2 && area.unresolvedInSelection.get(0).overlay == undefined
                && area.unresolvedInSelection.get(1).location == DISAGREES_WITH_MAP);
        check(area.outsideLayout.size() == 2 && area.outsideLayout.get(0).overlay == outside
                && area.outsideLayout.get(1).overlay == flaggedOutside);
        check(index.footprint(3, 1, 3, 1).unresolvedInSelection.size() == 1);
        var empty = index.footprint(3, 0, 3, 0);
        check(empty.confirmed.isEmpty() && empty.unresolvedInSelection.isEmpty() && empty.outsideLayout.size() == 2);
        var inspector = new RomMapEventInspector(map);
        check(inspector.describeFootprint(1, 1, 3, 2).equals(
                "Registros estáticos en la selección: 4 confirmados en 2 casillas · 1 casilla con varios eventos\n"
                        + "Sin confirmar en la selección: 2 · Fuera del mapa: 2\n"
                        + "Altura registrada vs. terreno: 1 iguales · 3 distintas · 0 sin dato (solo comparación numérica)"));
        try { index.footprint(0, 0, 4, 2); throw new AssertionError("accepted an invalid corner"); }
        catch (IndexOutOfBoundsException expected) {}
        immutable(area.confirmed); immutable(area.unresolvedInSelection); immutable(area.outsideLayout);
        System.out.println("STUDIO_EVENT_RECTANGLE_RESOLVES_STACKS_UNCERTAIN_AND_OUTSIDE_SEPARATELY_OK");
    }

    private static void areaSelection() {
        var inspector = RomMapEventInspector.sample();
        var selection = new RomMapEventAreaSelection(inspector);
        long entireMapReport = selection.revision();
        check(!selection.active() && !selection.capture(1,2) && selection.preview() == null);
        check(entireMapReport == selection.revision());
        selection.begin();
        check(selection.revision() != entireMapReport);
        long firstCorner = selection.revision();
        check(selection.active() && selection.label().startsWith("Toca la primera"));
        check(!selection.capture(4,0) && selection.preview() == null);
        check(firstCorner == selection.revision());
        check(selection.capture(3,2) && selection.preview().columns() == 1
                && selection.label().contains("3, 2"));
        check(!selection.capture(-1,1) && selection.label().contains("segunda"));
        check(selection.capture(1,1) && selection.preview().left == 1 && selection.preview().top == 1
                && selection.preview().columns() == 3 && selection.preview().rows() == 2);
        check(selection.label().contains("2 confirmados") && selection.label().contains("Sin confirmar en la selección: 2"));
        check(!selection.capture(0,0) && selection.preview().columns() == 3);
        long areaReport = selection.revision();
        // Programmatic move (Locate/Follow) must first clear the mode.
        selection.cancel();
        check(!selection.capture(3,1) && selection.preview() == null && selection.label().isEmpty());
        check(selection.revision() != entireMapReport && selection.revision() != areaReport);
        selection.begin();
        check(selection.capture(3,1) && selection.capture(3,1)
                && selection.preview().columns() == 1 && selection.preview().rows() == 1
                && selection.label().contains("Sin confirmar en la selección: 1"));
        selection.begin();
        check(selection.preview() == null && selection.label().startsWith("Toca la primera"));
        System.out.println("STUDIO_READONLY_AREA_TWO_TAPS_ONE_CELL_CANCEL_AND_FOCUS_RESET_OK");
    }

    private static void areaEventRows() {
        List<RomMapView.Cell> cells = new ArrayList<>();
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++)
            cells.add(new RomMapView.Cell(x,y,x == 1 && y == 2 ? 0x03ff : 0x1001));
        var map = new RomMapView("Authored area rows",4,4,null,cells,List.of(
                event(OBJECT,2,2,true,4), event(OBJECT,0,0,true,3), event(WARP,1,1,true,2),
                event(COORDINATE,1,1,true,5), event(OBJECT,2,1,false,4),
                event(BACKGROUND,1,2,true,1), event(WARP,1,1,true,2),
                event(OBJECT,3,1,true,8)));
        var selection = new RomMapEventAreaSelection(new RomMapEventInspector(map));
        selection.begin();
        check(selection.capture(2,2) && selection.confirmedRows().isEmpty());
        check(selection.capture(1,1));
        var rows = selection.confirmedRows();
        check(rows.size()==4);
        check(rows.get(0).label.equals("Acceso · 1, 1 · Altura 2 · Terreno 1 (distinto)")
                && rows.get(1).label.equals("Disparador · 1, 1 · Altura 5 · Terreno 1 (distinto)")
                && rows.get(2).label.equals(rows.get(0).label)
                && rows.get(3).label.equals("Objeto · 2, 2 · Altura 4 · Terreno 1 (distinto)"));
        check(rows.get(0)!=rows.get(2) && rows.get(0).x==1 && rows.get(0).y==1);
        immutable(rows);
        var earlier = selection.preview();
        selection.cancel();
        check(selection.confirmedRows().isEmpty());
        selection.begin();
        check(selection.capture(2,2) && selection.capture(1,1));
        check(selection.preview()!=earlier);
        selection.begin();
        check(selection.capture(1,2) && selection.capture(1,2) && selection.confirmedRows().isEmpty());
        System.out.println("STUDIO_AREA_ROWS_SORTED_EXACT_STACKS_AND_NO_UNCONFIRMED_NAVIGATION_OK");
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
        check(RomMapOverlayFilter.ALL.visible(map).equals(List.of(doorway,trigger,sign)));
        check(RomMapOverlayFilter.WARPS.visible(map).equals(List.of(doorway)));
        check(RomMapOverlayFilter.OBJECTS.visible(map).isEmpty());
        check(RomMapOverlayFilter.COORDINATES.visible(map).equals(List.of(trigger)));
        check(RomMapOverlayFilter.BACKGROUND.visible(map).equals(List.of(sign)));
        check(RomMapOverlayFilter.NONE.visible(map).isEmpty());
        immutable(RomMapOverlayFilter.ALL.visible(map));
        check(index.entries.size()==6&&index.at(1,2).size()==2); // Never filters inspection records.
        System.out.println("STUDIO_MAP_MARKER_FILTER_KEEPS_STACKED_ORDER_AND_LEAVES_INDEX_INTACT_OK");
        System.out.println("STUDIO_AUTHORED_EVENT_INDEX_STACKED_UNDEFINED_OUTSIDE_IMMUTABLE_OK");
        var inspector = new RomMapEventInspector(map);
        var whole = inspector.unplacedGroups(null);
        check(whole.size()==3 && whole.get(0).label().equals("Terreno sin definir (1)")
                && whole.get(1).label().equals("Fuera del mapa (1)")
                && whole.get(2).label().equals("Ubicación contradictoria (2)"));
        check(whole.get(2).rows.get(0).startsWith("Acceso · 1, 2")
                && whole.get(2).rows.get(1).startsWith("Acceso · 4, 1"));
        var scoped = inspector.unplacedGroups(TileRectangle.inside(4,3,3,2,1,1));
        check(scoped.size()==2
                && scoped.get(0).reason==RomMapEventIndex.Location.UNDEFINED_CELL && scoped.get(0).rows.get(0).contains("3, 1")
                && scoped.get(1).reason==RomMapEventIndex.Location.DISAGREES_WITH_MAP && scoped.get(1).rows.size()==1
                && scoped.get(1).rows.get(0).contains("1, 2"));
        check(inspector.unplacedGroups(TileRectangle.inside(4,3,0,0,0,0)).isEmpty());
        immutable(whole);
        immutable(whole.get(2).rows);
        check(inspector.placed(WARP).size()==1 && inspector.unresolvedCount()==4);
        System.out.println("STUDIO_UNCONFIRMED_LOCATIONS_BY_REASON_GLOBAL_AND_SELECTED_AREA_OK");
        authoredInspector();
        authoredMetadata();
        footprint();
        areaSelection();
        areaEventRows();
    }
}
