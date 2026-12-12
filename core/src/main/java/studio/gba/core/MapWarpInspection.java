package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read-only presentation of cartridge warp slots and the lifetime of one selection. */
public final class MapWarpInspection {
    private MapWarpInspection() {}

    public static final class Row {
        public final int slot, x, y;
        public final boolean inMap;
        private Row(int slot, RomMapView.Overlay mark) {
            this.slot=slot; x=mark.x; y=mark.y; inMap=mark.inMap;
        }
        public String label() {
            return "Acceso " + (slot+1) + " · " + x + ", " + y + (inMap?"":" · fuera del mapa");
        }
    }

    public static List<Row> rows(RomMapView map) {
        ArrayList<Row> rows=new ArrayList<>();
        for(RomMapView.Overlay mark:map.overlays)
            if(mark.kind==RomMapView.OverlayKind.WARP)rows.add(new Row(rows.size(),mark));
        return Collections.unmodifiableList(rows);
    }

    public static String description(FireRedMapCatalog.WarpDestination result) {
        if(result==null)return "No se pudo leer el destino de este acceso.";
        switch(result.kind) {
            case STATIC: return "Destino fijo · Mapa " + result.group + " · " + result.map
                + "\nAcceso " + (result.warp+1) + " · " + result.targetX + ", " + result.targetY;
            case DYNAMIC: return "Destino dinámico. Lo decide el juego durante la partida.";
            case UNDEFINED: return "Este acceso no declara un destino.";
            case NO_WARP_SLOT: return "Mapa de destino sin un acceso de llegada declarado.";
            case UNKNOWN_MAP: return "El mapa de destino no está reconocido.";
            case UNKNOWN_WARP: return "El acceso de llegada no está reconocido.";
            case OFF_MAP: return "Una de las coordenadas cae fuera de su mapa.";
            default: return "Destino no reconocido.";
        }
    }

    public static boolean canNavigate(FireRedMapCatalog.WarpDestination result, boolean mayLeaveSource) {
        return mayLeaveSource && result!=null && result.kind==FireRedMapCatalog.WarpKind.STATIC
            && result.targetX!=null && result.targetY!=null;
    }

    /** Identity, not file equality, prevents a stale result from reopening a different import. */
    public static final class Selection {
        private final Object base;
        private boolean cancelled;
        public Selection(Object base){this.base=base;}
        public void cancel(){cancelled=true;}
        public boolean permits(Object currentBase, boolean sourceVisible, boolean detailVisible){
            return !cancelled && base!=null && base==currentBase && sourceVisible && detailVisible;
        }
    }
}
