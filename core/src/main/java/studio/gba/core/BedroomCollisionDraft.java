package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Dialog draft only. Export reauthenticates the source, topology and all preimages. */
public final class BedroomCollisionDraft {
    private final MapCollisionPolicy policy;
    private final List<RomMapView.Cell> pending = new ArrayList<>();
    private RomMapView.Cell selected;

    public BedroomCollisionDraft(FireRedMapReader.Preview preview) { this(preview.collisionPolicy); }
    BedroomCollisionDraft(MapCollisionPolicy policy) { this.policy=policy; }

    public void select(RomMapView.Cell cell) { selected=cell; }
    public RomMapView.Cell selected() { return selected; }
    public List<RomMapView.Cell> pending() {
        return Collections.unmodifiableList(new ArrayList<>(pending));
    }
    public boolean editingAvailable() { return policy!=null; }
    public boolean hasEdits() { return !pending.isEmpty(); }
    public boolean isBlockedInDraft() { return pending.contains(selected); }
    public boolean canBlock() {
        if(selected==null||policy==null||isBlockedInDraft())return false;
        List<RomMapView.Cell> combined=new ArrayList<>(pending);
        combined.add(selected);
        return policy.canBlockAll(combined);
    }
    public void block() { if(canBlock())pending.add(selected); }
    public void undo() { if(hasEdits())pending.remove(pending.size()-1); }
}
