package studio.gba.core;

/** Dialog draft only. Actual export must reauthenticate and check the selected preimage. */
public final class BedroomCollisionDraft {
    private final RomMapView map;
    private RomMapView.Cell selected, pending;

    public BedroomCollisionDraft(RomMapView map) { this.map = map; }

    public void select(RomMapView.Cell cell) { selected = cell; }
    public RomMapView.Cell selected() { return selected; }
    public RomMapView.Cell pending() { return pending; }
    public boolean canBlock() {
        return selected != null && pending == null && FireRedMapReader.canPreviewBedroomCollision(map, selected);
    }
    public void block() { if (canBlock()) pending = selected; }
    public void undo() { pending = null; }
}
