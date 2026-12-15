package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable read-only cartridge map geometry. Metatiles are IDs, not decoded images. */
public final class RomMapView {
    public static final int CELL_PIXEL_SIZE = 16;

    public static final class Cell {
        public final int x, y, raw, metatileId, collision, elevation;
        public final boolean defined;

        Cell(int x, int y, int raw) {
            this.x = x;
            this.y = y;
            this.raw = raw;
            this.metatileId = raw & 0x03ff;
            this.collision = raw >>> 10 & 3;
            this.elevation = raw >>> 12 & 15;
            this.defined = raw != 0x03ff;
        }
    }

    public enum OverlayKind { OBJECT, WARP, COORDINATE, BACKGROUND }

    public enum ScriptReference { ABSENT, IN_ROM, OUTSIDE_ROM }

    public record HiddenItem(int itemId, int flagIndex, int quantity, boolean underfoot) {}

    /** Recorded target tuple only, not an established cross-map reference. */
    public record ObjectCloneTarget(int mapGroup, int mapNumber, int localId) {}

    public record ObjectMovement(int type, int rangeX, int rangeY) {}

    /** Static event metadata only. This does not identify an active character or a running script. */
    public static final class Overlay {
        public final OverlayKind kind;
        public final int x, y;
        public final boolean inMap;
        public final Integer elevation;
        public final Integer localId, graphicsId, eventType;
        public final Integer destinationMapGroup, destinationMapNumber, destinationWarpId;
        public final Integer trigger, index;
        /** Zero-based row in the ROM warp table, distinct from the destination slot. */
        public final Integer sourceWarpSlot;
        public final ScriptReference scriptReference;
        public final Long scriptAddress;
        public final ObjectMovement objectMovement;
        public final HiddenItem hiddenItem;
        public final ObjectCloneTarget objectCloneTarget;

        Overlay(OverlayKind kind, int x, int y, boolean inMap, Integer elevation, Integer localId,
                Integer graphicsId, Integer eventType, Integer destinationMapGroup,
                Integer destinationMapNumber, Integer destinationWarpId, Integer trigger, Integer index) {
            this(kind, x, y, inMap, elevation, localId, graphicsId, eventType, destinationMapGroup,
                    destinationMapNumber, destinationWarpId, trigger, index, null, null);
        }

        Overlay(OverlayKind kind, int x, int y, boolean inMap, Integer elevation, Integer localId,
                Integer graphicsId, Integer eventType, Integer destinationMapGroup,
                Integer destinationMapNumber, Integer destinationWarpId, Integer trigger, Integer index,
                ScriptReference scriptReference, Long scriptAddress) {
            this(kind, x, y, inMap, elevation, localId, graphicsId, eventType, destinationMapGroup,
                    destinationMapNumber, destinationWarpId, trigger, index, scriptReference, scriptAddress, null);
        }

        Overlay(OverlayKind kind, int x, int y, boolean inMap, Integer elevation, Integer localId,
                Integer graphicsId, Integer eventType, Integer destinationMapGroup,
                Integer destinationMapNumber, Integer destinationWarpId, Integer trigger, Integer index,
                ScriptReference scriptReference, Long scriptAddress, Integer sourceWarpSlot) {
            this(kind, x, y, inMap, elevation, localId, graphicsId, eventType, destinationMapGroup,
                    destinationMapNumber, destinationWarpId, trigger, index, scriptReference, scriptAddress, sourceWarpSlot, null, null, null);
        }

        Overlay(OverlayKind kind, int x, int y, boolean inMap, Integer elevation, Integer localId,
                Integer graphicsId, Integer eventType, Integer destinationMapGroup,
                Integer destinationMapNumber, Integer destinationWarpId, Integer trigger, Integer index,
                ScriptReference scriptReference, Long scriptAddress, Integer sourceWarpSlot, ObjectMovement objectMovement,
                HiddenItem hiddenItem, ObjectCloneTarget objectCloneTarget) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.inMap = inMap;
            this.elevation = elevation;
            this.localId = localId;
            this.graphicsId = graphicsId;
            this.eventType = eventType;
            this.destinationMapGroup = destinationMapGroup;
            this.destinationMapNumber = destinationMapNumber;
            this.destinationWarpId = destinationWarpId;
            this.trigger = trigger;
            this.index = index;
            this.scriptReference = scriptReference;
            this.scriptAddress = scriptAddress;
            this.sourceWarpSlot = sourceWarpSlot;
            this.objectMovement = objectMovement;
            this.hiddenItem = hiddenItem;
            this.objectCloneTarget = objectCloneTarget;
        }
    }

    /** Header values from the game, not inferred from map color or event contents. */
    public static final class Metadata {
        public final int layoutId, musicId, regionId, mapType, weather, floor, battleType;
        public final boolean cave;

        Metadata(int layoutId, int musicId, int regionId, int mapType, int weather,
                 int floor, int battleType, boolean cave) {
            this.layoutId = layoutId;
            this.musicId = musicId;
            this.regionId = regionId;
            this.mapType = mapType;
            this.weather = weather;
            this.floor = floor;
            this.battleType = battleType;
            this.cave = cave;
        }
    }

    public final String label;
    public final int width, height, cellPixelSize = CELL_PIXEL_SIZE;
    public final Metadata metadata;
    public final List<Cell> cells;
    public final List<Overlay> overlays;

    RomMapView(String label, int width, int height, Metadata metadata, List<Cell> cells, List<Overlay> overlays) {
        this.label = label;
        this.width = width;
        this.height = height;
        this.metadata = metadata;
        this.cells = Collections.unmodifiableList(new ArrayList<>(cells));
        this.overlays = Collections.unmodifiableList(new ArrayList<>(overlays));
    }

    public Cell cell(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) throw new IndexOutOfBoundsException("Map cell outside layout");
        return cells.get(y * width + x);
    }
}
