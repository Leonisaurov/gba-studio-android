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
        MapCollisionPolicy routes=new MapCollisionPolicy(map(List.of(),
            "#########","#.......#","#...#...#","#.......#","#########"),1,2);
        check(routes.canBlock(4,1)&&routes.canBlock(4,3),"either independent edit is admissible");
        MapCollisionPolicy afterFirst=new MapCollisionPolicy(map(List.of(),
            "#########","#...#...#","#...#...#","#.......#","#########"),1,2);
        check(!afterFirst.canBlock(4,3),"revalidate the combined draft before admitting a second edit");
        System.out.println("PASS structural collision policy: "+checks+" controls");
    }
}
