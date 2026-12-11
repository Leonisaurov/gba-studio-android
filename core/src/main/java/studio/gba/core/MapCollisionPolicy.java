package studio.gba.core;

/**
 * Candidate discovery on an immutable decoded map, not a retail admission or movement proof.
 * Each candidate is for one edit against the original; this does not admit simultaneous edits.
 */
final class MapCollisionPolicy {
    private final RomMapView map;
    private final int start, elevation;
    private final boolean[] guarded, floor, baseline;
    private final int baselineCount;

    MapCollisionPolicy(RomMapView map,int entryX,int entryY) {
        this.map=map;
        RomMapView.Cell entry=map.cell(entryX,entryY);
        start=index(entryX,entryY);
        elevation=entry.elevation;
        int size=map.width*map.height;
        guarded=new boolean[size];
        floor=new boolean[size];
        for(RomMapView.Cell cell:map.cells)
            floor[index(cell.x,cell.y)]=cell.defined&&cell.collision==0&&cell.elevation==elevation;
        guard(entryX,entryY);
        for(RomMapView.Overlay overlay:map.overlays)if(overlay.inMap)guard(overlay.x,overlay.y);
        baseline=reachable(-1);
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
        if(x<=0||y<=0||x>=map.width-1||y>=map.height-1)return false;
        int target=index(x,y);
        if(guarded[target]||!baseline[target])return false;
        int count=0;
        for(boolean reached:reachable(target))if(reached)count++;
        return count==baselineCount-1;
    }

    private boolean[] reachable(int blocked) {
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
                if(next==blocked||reached[next]||!floor[next])continue;
                reached[next]=true;
                queue[length++]=next;
            }
        }
        return reached;
    }
}
