package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Paint-only map filter; never alters source records, rectangle reports or edit permissions. */
public enum RomMapOverlayFilter {
    ALL("Todos", null),
    OBJECTS("Objetos", RomMapView.OverlayKind.OBJECT),
    WARPS("Accesos", RomMapView.OverlayKind.WARP),
    COORDINATES("Disparadores", RomMapView.OverlayKind.COORDINATE),
    BACKGROUND("Eventos de fondo", RomMapView.OverlayKind.BACKGROUND),
    NONE("Ocultos", null);

    public final String label;
    private final RomMapView.OverlayKind kind;

    RomMapOverlayFilter(String label, RomMapView.OverlayKind kind) {
        this.label = label;
        this.kind = kind;
    }

    public List<RomMapView.Overlay> visible(RomMapView map) {
        if (this == NONE) return Collections.emptyList();
        List<RomMapView.Overlay> result = new ArrayList<>();
        for (var mark : map.overlays) {
            if (!mark.inMap || mark.x < 0 || mark.x >= map.width || mark.y < 0 || mark.y >= map.height)
                continue;
            if (this == ALL || mark.kind == kind) result.add(mark);
        }
        return Collections.unmodifiableList(result);
    }
}
