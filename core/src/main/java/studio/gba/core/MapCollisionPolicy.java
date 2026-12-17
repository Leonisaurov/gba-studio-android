package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Compositional connectivity check on an immutable decoded map. Uses only
 * ordinary, elevation-compatible floor; it does not infer scripted movement.
 */
final class MapCollisionPolicy {
    private final RomMapView map;
    private final int start, elevation;
    private final boolean[] guarded, floor, baseline;
    private final int baselineCount;

    MapCollisionPolicy(RomMapView map,int entryX,int entryY) {
        this(map,entryX,entryY,null);
    }

    MapCollisionPolicy(RomMapView map,int entryX,int entryY,boolean[] ordinary) {
        this.map=map;
        RomMapView.Cell entry=map.cell(entryX,entryY);
        start=index(entryX,entryY);
        elevation=entry.elevation;
        int size=map.width*map.height;
        guarded=new boolean[size];
        floor=new boolean[size];
        if(ordinary!=null&&ordinary.length!=size)throw new IllegalArgumentException("Invalid behavior grid");
        for(RomMapView.Cell cell:map.cells){
            int i=index(cell.x,cell.y);
            boolean special=ordinary!=null&&!ordinary[i];
            floor[i]=cell.defined&&cell.collision==0&&cell.elevation==elevation&&!special;
            if(special||(!floor[i]&&cell.defined&&cell.collision==0))
                guard(cell.x,cell.y);
        }
        guard(entryX,entryY);
        for(RomMapView.Overlay overlay:map.overlays)if(overlay.inMap)guard(overlay.x,overlay.y);
        baseline=reachable(new boolean[size]);
        int count=0;
        for(boolean reached:baseline)if(reached)count++;
        baselineCount=count;
    }

    private int index(int x,int y){return y*map.width+x;}
    private boolean inBounds(int x,int y){return x>=0&&y>=0&&x<map.width&&y<map.height;}

    private void guard(int x,int y) {
        for(int dy=-1;dy<=1;dy++) for(int dx=-1;dx<=1;dx++)
            if(Math.abs(dx)+Math.abs(dy)<=1&&inBounds(x+dx,y+dy))guarded[index(x+dx,y+dy)]=true;
    }

    List<RomMapView.Cell> canonicalArea(RomMapView.Cell first,RomMapView.Cell last) {
        if(first==null||last==null)return Collections.emptyList();
        TileRectangle area=TileRectangle.inside(map.width,map.height,first.x,first.y,last.x,last.y);
        // Endpoints must come from the map owned by this preview, not merely
        // look equivalent or have the same old word as an earlier preview.
        if(area==null||map.cell(first.x,first.y)!=first||map.cell(last.x,last.y)!=last)
            return Collections.emptyList();
        List<RomMapView.Cell> cells=new ArrayList<>(area.columns()*area.rows());
        for(int y=area.top;y<=area.bottom;y++)
            for(int x=area.left;x<=area.right;x++)cells.add(map.cell(x,y));
        return cells;
    }

    boolean canBlock(int x,int y) {
        return inBounds(x,y)&&canBlockAll(java.util.Collections.singletonList(map.cell(x,y)));
    }

    private static final int MAX_IMPACT_SAMPLE=16;
    enum ImpactKind { PRESERVED, INVALID_BATCH, BORDER, PROTECTED, NOT_REACHABLE, STALE_CELL, DUPLICATE, DISCONNECTED }

    /** Structural preview only: cannot establish scripted, dynamic or cross-elevation movement. */
    static final class Impact {
        final ImpactKind kind;
        final int baselineReachable, lostCount;
        final RomMapView.Cell rejectedCell;
        final List<RomMapView.Cell> lostSample;
        private Impact(ImpactKind kind,int baselineReachable,RomMapView.Cell rejectedCell,
                       int lostCount,List<RomMapView.Cell> sample) {
            this.kind=kind;this.baselineReachable=baselineReachable;this.rejectedCell=rejectedCell;
            this.lostCount=lostCount;
            this.lostSample=Collections.unmodifiableList(sample);
        }
    }

    boolean canBlockAll(List<RomMapView.Cell> cells) {
        return inspect(cells,false).kind==ImpactKind.PRESERVED;
    }

    Impact inspect(List<RomMapView.Cell> cells) {return inspect(cells,true);}

    private Impact reject(ImpactKind kind,RomMapView.Cell cell) {
        return new Impact(kind,baselineCount,cell,0,Collections.emptyList());
    }

    private Impact inspect(List<RomMapView.Cell> cells,boolean includeSample) {
        if(cells==null||cells.isEmpty()||cells.size()>=baselineCount)return reject(ImpactKind.INVALID_BATCH,null);
        boolean[] blocked=new boolean[floor.length];
        for(RomMapView.Cell cell:cells){
            if(cell==null)return reject(ImpactKind.INVALID_BATCH,null);
            int x=cell.x,y=cell.y;
            if(x<=0||y<=0||x>=map.width-1||y>=map.height-1)return reject(ImpactKind.BORDER,cell);
            int target=index(x,y);
            if(guarded[target])return reject(ImpactKind.PROTECTED,cell);
            if(!baseline[target])return reject(ImpactKind.NOT_REACHABLE,cell);
            if(blocked[target])return reject(ImpactKind.DUPLICATE,cell);
            if(map.cell(x,y).raw!=cell.raw)return reject(ImpactKind.STALE_CELL,cell);
            blocked[target]=true;
        }
        boolean[] updated=reachable(blocked);
        int lost=0;
        List<RomMapView.Cell> sample=includeSample?new ArrayList<>():Collections.emptyList();
        for(int i=0;i<baseline.length;i++){
            if(!baseline[i]||blocked[i]||updated[i])continue;
            lost++;
            if(includeSample&&sample.size()<MAX_IMPACT_SAMPLE)
                sample.add(map.cell(i%map.width,i/map.width));
        }
        return new Impact(lost==0?ImpactKind.PRESERVED:ImpactKind.DISCONNECTED,baselineCount,null,lost,sample);
    }

    private boolean[] reachable(boolean[] blocked) {
        boolean[] reached=new boolean[floor.length];
        if(!floor[start])return reached;
        int[] queue=new int[floor.length];
        int head=0,length=1;queue[0]=start;reached[start]=true;
        while(head<length) {
            int at=queue[head++], x=at%map.width,y=at/map.width;
            for(int step=0;step<4;step++) {
                int xx=x+(step==0?1:step==1?-1:0);
                int yy=y+(step==2?1:step==3?-1:0);
                if(!inBounds(xx,yy))continue;
                int next=index(xx,yy);
                if(blocked[next]||reached[next]||!floor[next])continue;
                reached[next]=true;
                queue[length++]=next;
            }
        }
        return reached;
    }
}
