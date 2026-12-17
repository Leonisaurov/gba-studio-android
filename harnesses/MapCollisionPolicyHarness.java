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
        var impact=routes.inspect(List.of(bottom,top));
        var reversed=routes.inspect(List.of(top,bottom));
        check(impact.kind==MapCollisionPolicy.ImpactKind.DISCONNECTED
            &&impact.baselineReachable==20&&impact.lostCount==9,"loss excludes explicitly blocked cells");
        check(impact.lostSample.equals(reversed.lostSample)&&impact.lostSample.size()==9
            &&impact.lostSample.get(0)==routeMap.cell(5,1)
            &&impact.lostSample.get(8)==routeMap.cell(7,3),"bounded row-major impact independent of edit order");
        check(routes.inspect(List.of(top)).kind==MapCollisionPolicy.ImpactKind.PRESERVED
            &&routes.inspect(List.of(top)).lostSample.isEmpty(),"reachable cells remain reachable via second route");
        check(routes.inspect(List.of(top,top)).kind==MapCollisionPolicy.ImpactKind.DUPLICATE
            &&routes.inspect(List.of(top,top)).lostCount==0,"do not preview an invalid candidate as a cut");
        check(routes.inspect(List.of(new RomMapView.Cell(4,1,top.raw^1))).kind==MapCollisionPolicy.ImpactKind.STALE_CELL,
            "identify stale preimage");
        check(routes.inspect(List.of(routeMap.cell(1,1))).kind==MapCollisionPolicy.ImpactKind.PROTECTED,
            "identify anchor protection");
        check(routes.inspect(List.of(routeMap.cell(0,1))).kind==MapCollisionPolicy.ImpactKind.BORDER,
            "identify boundary");
        check(routes.inspect(List.of(routeMap.cell(4,2))).kind==MapCollisionPolicy.ImpactKind.NOT_REACHABLE,
            "identify unreachable tile");
        check(routes.inspect(List.of()).kind==MapCollisionPolicy.ImpactKind.INVALID_BATCH,"reject empty draft");
        RomMapView larger=map(List.of(),
            "##############","#............#","#...#........#","#............#","##############");
        var large=new MapCollisionPolicy(larger,1,2).inspect(List.of(larger.cell(4,1),larger.cell(4,3)));
        check(large.lostCount==24&&large.lostSample.size()==16&&large.lostSample.get(0)==larger.cell(5,1)
            &&large.lostSample.get(15)==larger.cell(12,2),"loss count is exact while visible sample is capped");
        try{
            large.lostSample.clear();
            throw new AssertionError("preview can be mutated");
        }catch(UnsupportedOperationException expected){}
        System.out.println("STUDIO_AUTHORED_COLLISION_IMPACT_REASONS_AND_BOUNDED_LOSS_OK");
        BedroomCollisionDraft draft=new BedroomCollisionDraft(routes);
        check(draft.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.NO_SELECTION
            &&draft.selectionImpact().lostSample.isEmpty(),"empty selection has no highlight");
        draft.select(top);
        check(draft.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED
            &&draft.selectionImpact().message.contains("siguen conectadas"),"report ordinary floor routes");
        draft.block();
        check(draft.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.ALREADY_STAGED,"report staged selection");
        draft.select(bottom);
        var cut=draft.selectionImpact();
        check(cut.kind==BedroomCollisionDraft.Feedback.Kind.DISCONNECTED&&cut.message.equals("9 casillas quedarían aisladas.")
            &&cut.lostCount==9&&cut.lostSample.get(0)==routeMap.cell(5,1),"give accessible exact loss and overlay cells");
        draft.select(null);
        check(draft.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.NO_SELECTION
            &&draft.selectionImpact().lostSample.isEmpty(),"clearing selection clears old loss");
        draft.select(routeMap.cell(1,1));
        check(draft.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.PROTECTED
            &&draft.selectionImpact().message.contains("entrada")&&draft.selectionImpact().lostCount==0
            &&draft.selectionImpact().lostSample.isEmpty(),"protected selection never reuses old overlay");
        draft.select(bottom);
        check(!draft.canBlock(),"draft prevents a jointly disconnecting pair");
        draft.block();
        check(draft.pending().equals(List.of(top)),"refusal preserves earlier draft");
        draft.undo();
        check(draft.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED
            &&draft.selectionImpact().lostSample.isEmpty(),"undo recomputes instead of retaining cut");
        draft.block();
        check(draft.pending().equals(List.of(bottom)),"undo restores earlier valid topology");

        // The production area API must never accept an equivalent cell from another map.
        BedroomCollisionDraft area=new BedroomCollisionDraft(routes);
        RomMapView.Cell left=routeMap.cell(3,3),right=routeMap.cell(4,3);
        check(area.areaImpact(left,null).kind==BedroomCollisionDraft.Feedback.Kind.INVALID_SELECTION
            &&area.blockArea(left,null).kind==BedroomCollisionDraft.Feedback.Kind.INVALID_SELECTION
            &&!area.canUndo(),"incomplete region changes nothing");
        RomMapView otherMap=map(List.of(),
            "#########","#.......#","#...#...#","#.......#","#########");
        check(otherMap.cell(3,3).raw==left.raw
            &&area.blockArea(otherMap.cell(3,3),right).kind==BedroomCollisionDraft.Feedback.Kind.INVALID_SELECTION
            &&!area.hasEdits(),"reject same preimage from another preview");
        check(area.areaImpact(right,left).kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED
            &&area.blockArea(right,left).kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED
            &&area.pending().equals(List.of(left,right)),"reverse corner order yields canonical row-major cells");
        check(area.blockArea(left,right).kind==BedroomCollisionDraft.Feedback.Kind.ALREADY_STAGED
            &&area.pending().equals(List.of(left,right)),"duplicate rectangle leaves pending intact");
        check(area.blockArea(routeMap.cell(2,2),left).kind==BedroomCollisionDraft.Feedback.Kind.PROTECTED
            &&area.pending().equals(List.of(left,right)),"protected cell rejects entire rectangle");
        area.undo();
        check(!area.hasEdits()&&!area.canUndo(),"one undo clears both cells and no rejected undo exists");
        area.select(top);
        area.block();
        var regionCut=area.blockArea(left,right);
        check(regionCut.kind==BedroomCollisionDraft.Feedback.Kind.DISCONNECTED&&regionCut.lostCount==9
            &&area.pending().equals(List.of(top)),"rectangle checks accumulated changes atomically");
        area.undo();
        check(!area.hasEdits()&&!area.canUndo(),"rejection leaves the prior single-cell undo intact");
        System.out.println("STUDIO_IMPORTED_COLLISION_RECTANGLE_CANONICAL_ATOMIC_UNDO_OK");

        BedroomCollisionDraft readOnly=new BedroomCollisionDraft((MapCollisionPolicy)null);
        readOnly.select(top);
        check(readOnly.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.READ_ONLY
            &&readOnly.selectionImpact().message.contains("solo lectura")&&!readOnly.canBlock(),"read-only cannot be promoted");
        BedroomCollisionDraft stale=new BedroomCollisionDraft(routes);
        stale.select(new RomMapView.Cell(4,1,top.raw^1));
        check(stale.selectionImpact().kind==BedroomCollisionDraft.Feedback.Kind.STALE
            &&stale.selectionImpact().message.contains("Vuelve a seleccionar"),"old tile has actionable prompt");
        var sampled=BedroomCollisionDraft.Feedback.from(large);
        check(sampled.message.equals("24 casillas quedarían aisladas. Se marcan las primeras 16.")
            &&sampled.lostSample.size()==16,"visual cap is reported separately from exact total");
        check(draft.selectionImpact().lostCount==0&&cut.lostCount==9,"snapshots remain immutable across draft changes");
        System.out.println("STUDIO_COLLISION_DRAFT_SELECTION_IMPACT_NO_STALE_OVERLAY_OK");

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
