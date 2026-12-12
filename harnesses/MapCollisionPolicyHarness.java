package studio.gba.core;

import java.util.ArrayList;
import java.util.List;

public final class MapCollisionPolicyHarness {
    private static int checks;
    private static void check(boolean condition,String message) {
        checks++;
        if(!condition)throw new AssertionError(message);
    }

    private static RomMapView map(List<RomMapView.Overlay> events,String... rows) {
        List<RomMapView.Cell> cells=new ArrayList<>();
        for(int y=0;y<rows.length;y++)
            for(int x=0;x<rows[y].length();x++){
                char tile=rows[y].charAt(x);
                int raw=tile=='#'?0x3400:tile=='u'?0x03ff:tile=='^'?0x4000:0x3000;
                cells.add(new RomMapView.Cell(x,y,raw));
            }
        return new RomMapView("Generated fixture",rows[0].length(),rows.length,null,cells,events);
    }

    private static RomMapView.Overlay event(RomMapView.OverlayKind kind,int x,int y) {
        return new RomMapView.Overlay(kind,x,y,true,null,null,null,null,null,null,null,null,null);
    }

    public static void main(String[] args) {
        for(RomMapView.OverlayKind kind:RomMapView.OverlayKind.values()) {
            RomMapView open=map(List.of(event(kind,4,3)),
                ".......",".......",".......",".......",".......",".......",".......");
            MapCollisionPolicy p=new MapCollisionPolicy(open,1,1);
            check(p.canBlock(3,2),"alternate route stays open");
            check(!p.canBlock(4,3)&&!p.canBlock(4,2)&&!p.canBlock(4,4)&&!p.canBlock(3,3)&&!p.canBlock(5,3),
                "event and approaches retain ownership");
            check(!p.canBlock(1,1)&&!p.canBlock(2,1)&&!p.canBlock(1,2),"protect spawn and approaches");
            check(!p.canBlock(2,0)&&!p.canBlock(2,6)&&!p.canBlock(0,2)&&!p.canBlock(6,2),"protect boundaries");
            check(!p.canBlock(-1,1)&&!p.canBlock(7,1)&&!p.canBlock(1,7),"reject invalid coordinates");
        }
        MapCollisionPolicy mixed=new MapCollisionPolicy(map(List.of(),
            "#######","#...###","#.^.###","#.u...#","#..#..#","######.","#######"),1,1);
        check(!mixed.canBlock(2,2)&&!mixed.canBlock(2,3)&&!mixed.canBlock(3,4),"different elevation, undefined and solid");
        check(!mixed.canBlock(6,5),"unreachable edge");
        check(!mixed.canBlock(3,3),"denies an interior bridge");
        MapCollisionPolicy separate=new MapCollisionPolicy(map(List.of(),
            "#########","#..###.##","#..###..#","#..####.#","#..##...#","#########"),1,1);
        check(!separate.canBlock(5,4),"unreachable interior");
        MapCollisionPolicy blockedStart=new MapCollisionPolicy(map(List.of(),"#####","##..#","#...#","#####"),1,1);
        check(!blockedStart.canBlock(2,2),"blocked spawn fails closed");
        // Two parallel routes exist separately, but not after both sides are blocked.
        RomMapView routeMap=map(List.of(),
            "#########","#.......#","#...#...#","#.......#","#########");
        MapCollisionPolicy routes=new MapCollisionPolicy(routeMap,1,2);
        RomMapView.Cell top=routeMap.cell(4,1),bottom=routeMap.cell(4,3);
        check(routes.canBlock(4,1)&&routes.canBlock(4,3),"either independent edit is admissible");
        check(!routes.canBlockAll(List.of(top,bottom))&&!routes.canBlockAll(List.of(bottom,top)),
            "reject combined cut in either order");
        check(!routes.canBlockAll(List.of(top,top)),"reject duplicate");
        check(!routes.canBlockAll(List.of(new RomMapView.Cell(4,1,top.raw^1))),"reject stale preimage");
        BedroomCollisionDraft draft=new BedroomCollisionDraft(routes);
        draft.select(top);draft.block();draft.select(bottom);
        check(!draft.canBlock(),"draft prevents a jointly disconnecting pair");
        draft.block();
        check(draft.pending().equals(List.of(top)),"refusal preserves earlier draft");
        draft.undo();draft.block();
        check(draft.pending().equals(List.of(bottom)),"undo restores earlier valid topology");

        RomMapView ordinaryMap=map(List.of(),"#######","#.....#","#.....#","#.....#","#.....#","#######");
        boolean[] normal=new boolean[ordinaryMap.cells.size()];
        java.util.Arrays.fill(normal,true);
        normal[2*7+4]=false;
        MapCollisionPolicy behavior=new MapCollisionPolicy(ordinaryMap,1,1,normal);
        check(!behavior.canBlock(4,2)&&!behavior.canBlock(4,3)&&!behavior.canBlock(3,2),
            "keep special behavior and cardinal approaches");
        check(behavior.canBlock(2,3),"ordinary route remains eligible");
        System.out.println("PASS structural collision policy: "+checks+" controls");
    }
}
