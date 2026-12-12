package studio.gba.core;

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

    boolean canBlock(int x,int y) {
        return inBounds(x,y)&&canBlockAll(java.util.Collections.singletonList(map.cell(x,y)));
    }

    boolean canBlockAll(java.util.List<RomMapView.Cell> cells) {
        if(cells==null||cells.isEmpty()||cells.size()>=baselineCount)return false;
        boolean[] blocked=new boolean[floor.length];
        for(RomMapView.Cell cell:cells){
            if(cell==null)return false;
            int x=cell.x,y=cell.y;
            if(x<=0||y<=0||x>=map.width-1||y>=map.height-1)return false;
            int target=index(x,y);
            if(guarded[target]||!baseline[target]||blocked[target]||map.cell(x,y).raw!=cell.raw)return false;
            blocked[target]=true;
        }
        int count=0;
        for(boolean reached:reachable(blocked))if(reached)count++;
        return count==baselineCount-cells.size();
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
