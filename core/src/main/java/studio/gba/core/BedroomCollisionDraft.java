package studio.gba.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Dialog draft only. Export reauthenticates the source, topology and all preimages. */
public final class BedroomCollisionDraft {
    private final MapCollisionPolicy policy;
    private final List<RomMapView.Cell> pending = new ArrayList<>();
    private final ArrayDeque<Runnable> undoActions = new ArrayDeque<>();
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
    /**
     * Current structural feedback; never reuse an earlier snapshot after selection, undo or block.
     * Does not change the existing write gate.
     */
    public Feedback selectionImpact() {
        if(selected==null)return Feedback.noSelection();
        if(policy==null)return Feedback.readOnly();
        if(isBlockedInDraft())return Feedback.staged();
        List<RomMapView.Cell> combined=new ArrayList<>(pending);
        combined.add(selected);
        return Feedback.from(policy.inspect(combined));
    }

    public boolean canBlock() {
        if(selected==null||policy==null||isBlockedInDraft())return false;
        List<RomMapView.Cell> combined=new ArrayList<>(pending);
        combined.add(selected);
        return policy.canBlockAll(combined);
    }
    public void block() {
        if(canBlock())stage(Collections.singletonList(selected));
    }

    public Feedback areaImpact(RomMapView.Cell first,RomMapView.Cell last) {
        if(policy==null)return Feedback.readOnly();
        List<RomMapView.Cell> area=policy.canonicalArea(first,last);
        return area.isEmpty()?Feedback.invalidArea():batchImpact(area);
    }

    /** Adds the whole rectangle as one undoable change or leaves the draft alone. */
    public Feedback blockArea(RomMapView.Cell first,RomMapView.Cell last) {
        if(policy==null)return Feedback.readOnly();
        List<RomMapView.Cell> area=policy.canonicalArea(first,last);
        return area.isEmpty()?Feedback.invalidArea():blockBatch(area);
    }

    Feedback batchImpact(List<RomMapView.Cell> cells) {
        if(policy==null)return Feedback.readOnly();
        if(cells==null||cells.isEmpty())return Feedback.noSelection();
        List<RomMapView.Cell> combined=new ArrayList<>(pending);
        combined.addAll(cells);
        return Feedback.from(policy.inspect(combined));
    }

    // Validate the entire operation, including the edits staged before it.
    // A rejected batch must not change either pending cells or the undo stack.
    Feedback blockBatch(List<RomMapView.Cell> cells) {
        if(policy==null)return Feedback.readOnly();
        if(cells==null||cells.isEmpty())
            return Feedback.from(policy.inspect(Collections.emptyList()));
        List<RomMapView.Cell> batch=new ArrayList<>(cells);
        Feedback impact=batchImpact(batch);
        if(impact.kind==Feedback.Kind.STRUCTURE_PRESERVED)stage(batch);
        return impact;
    }

    private void stage(List<RomMapView.Cell> batch) {
        int start=pending.size();
        pending.addAll(batch);
        undoActions.push(()->pending.subList(start,pending.size()).clear());
    }

    // Only restore our own draft changes, never unblock a cell in the base map.
    boolean canRestoreBatch(List<RomMapView.Cell> cells) {
        if(policy==null||cells==null||cells.isEmpty()||
                cells.stream().distinct().count()!=cells.size()||!pending.containsAll(cells))return false;
        List<RomMapView.Cell> after=new ArrayList<>(pending);
        after.removeAll(cells);
        // Reopening could expose a disconnected pocket; re-check the whole draft.
        return after.isEmpty()||policy.canBlockAll(after);
    }

    boolean restoreBatch(List<RomMapView.Cell> cells) {
        if(!canRestoreBatch(cells))return false;
        List<RomMapView.Cell> before=new ArrayList<>(pending);
        pending.removeAll(cells);
        undoActions.push(()->{pending.clear();pending.addAll(before);});
        return true;
    }

    boolean canUndo(){return !undoActions.isEmpty();}

    public void undo() {
        if(!undoActions.isEmpty())undoActions.pop().run();
    }

    /** A text and map-overlay snapshot for Studio. Never authorizes edits or persists a map. */
    public static final class Feedback {
        public enum Kind {
            NO_SELECTION, READ_ONLY, ALREADY_STAGED, STRUCTURE_PRESERVED, INVALID_SELECTION,
            MAP_EDGE, PROTECTED, NOT_REACHABLE, STALE, DISCONNECTED
        }

        public final Kind kind;
        public final String message;
        public final int lostCount;
        /** Row-major sample only; the exact total is lostCount. */
        public final List<RomMapView.Cell> lostSample;

        private Feedback(Kind kind, String message, int lostCount, List<RomMapView.Cell> lostSample) {
            this.kind=kind;
            this.message=message;
            this.lostCount=lostCount;
            this.lostSample=lostSample;
        }

        private static Feedback plain(Kind kind,String message) {
            return new Feedback(kind,message,0,Collections.emptyList());
        }

        static Feedback noSelection(){return plain(Kind.NO_SELECTION,"Selecciona una casilla.");}
        static Feedback readOnly(){return plain(Kind.READ_ONLY,"Este mapa es de solo lectura.");}
        static Feedback invalidArea(){return plain(Kind.INVALID_SELECTION,"Marca dos esquinas del mapa actual.");}
        static Feedback staged(){return plain(Kind.ALREADY_STAGED,"Esta casilla ya está bloqueada en el borrador.");}

        static Feedback from(MapCollisionPolicy.Impact impact) {
            switch(impact.kind) {
                case PRESERVED:return plain(Kind.STRUCTURE_PRESERVED,"Las rutas de suelo comprobadas siguen conectadas.");
                case INVALID_BATCH:return plain(Kind.INVALID_SELECTION,"No se puede comprobar esta selección.");
                case BORDER:return plain(Kind.MAP_EDGE,"Los bordes del mapa no se pueden bloquear.");
                case PROTECTED:return plain(Kind.PROTECTED,"La casilla protege una entrada, un evento o una transición.");
                case NOT_REACHABLE:return plain(Kind.NOT_REACHABLE,"La casilla no está en una ruta de suelo comprobada.");
                case STALE_CELL:return plain(Kind.STALE,"El mapa cambió. Vuelve a seleccionar la casilla.");
                case DUPLICATE:return staged();
                case DISCONNECTED:
                    String loss=impact.lostCount==1?"1 casilla quedaría aislada.":impact.lostCount+" casillas quedarían aisladas.";
                    if(impact.lostCount>impact.lostSample.size())loss+=" Se marcan las primeras "+impact.lostSample.size()+".";
                    return new Feedback(Kind.DISCONNECTED,loss,impact.lostCount,impact.lostSample);
                default:throw new AssertionError(impact.kind);
            }
        }
    }
}
