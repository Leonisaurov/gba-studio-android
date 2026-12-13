package studio.gba.core;

import java.util.ArrayList;
import java.util.List;

/** Two test crossings and one protected exit on an authored landscape; no cartridge or export. */
final class TerrainImpactSample {
    private static final String[] PLAN={
        "#########","#.......#","#...#...#","#.......#","#########"
    };
    private static final int EXIT_X=2, EXIT_Y=1;
    enum Target { UPPER_CROSSING, LOWER_CROSSING, EXIT, EXIT_APPROACH }
    private Target target;
    private final RomMapView map=authoredMap();
    private final BedroomCollisionDraft draft=new BedroomCollisionDraft(new MapCollisionPolicy(map,1,2));

    void choose(Target target){
        this.target=target;
        switch(target){
            case UPPER_CROSSING:draft.select(map.cell(4,1));break;
            case LOWER_CROSSING:draft.select(map.cell(4,3));break;
            case EXIT:draft.select(map.cell(EXIT_X,EXIT_Y));break;
            case EXIT_APPROACH:draft.select(map.cell(EXIT_X+1,EXIT_Y));break;
            default:throw new AssertionError(target);
        }
    }
    void clear(){target=null;draft.select(null);}
    void simulateBlock(){draft.block();}
    BedroomCollisionDraft.Feedback simulateCrossingPair(){
        return draft.blockBatch(List.of(map.cell(4,1),map.cell(4,3)));
    }
    BedroomCollisionDraft.Feedback simulateLowerStrip(){
        return draft.blockBatch(List.of(map.cell(3,3),map.cell(4,3)));
    }
    void undo(){draft.undo();}
    boolean canSimulate(){return draft.canBlock();}
    boolean hasSimulation(){return draft.hasEdits();}
    BedroomCollisionDraft.Feedback feedback(){return draft.selectionImpact();}

    String describe(){
        var current=feedback();
        if(current.kind!=BedroomCollisionDraft.Feedback.Kind.PROTECTED)return current.message;
        if(target==Target.EXIT)return "Salida protegida. El borrador no puede bloquearla.";
        if(target==Target.EXIT_APPROACH)return "Acceso a la salida protegido. El borrador no puede bloquearlo.";
        return current.message;
    }

    String render(){
        List<RomMapView.Cell> blocked=draft.pending();
        BedroomCollisionDraft.Feedback current=feedback();
        StringBuilder out=new StringBuilder();
        for(int y=0;y<map.height;y++){
            if(y>0)out.append('\n');
            for(int x=0;x<map.width;x++){
                if(x>0)out.append(' ');
                var cell=map.cell(x,y);
                if(blocked.contains(cell))out.append('×');
                else if(draft.selected()==cell)out.append('◆');
                else if(x==EXIT_X&&y==EXIT_Y)out.append('S');
                else if(isExitApproach(cell))out.append('+');
                else if(current.lostSample.contains(cell))out.append('!');
                else if(cell.collision!=0)out.append('■');
                else if(x==1&&y==2)out.append('E');
                else out.append('·');
            }
        }
        return out.toString();
    }

    private static boolean isExitApproach(RomMapView.Cell cell){
        return cell.collision==0&&Math.abs(cell.x-EXIT_X)+Math.abs(cell.y-EXIT_Y)==1;
    }

    private static RomMapView authoredMap(){
        List<RomMapView.Cell> cells=new ArrayList<>();
        for(int y=0;y<PLAN.length;y++)
            for(int x=0;x<PLAN[y].length();x++)
                cells.add(new RomMapView.Cell(x,y,PLAN[y].charAt(x)=='#'?0x3400:0x3000));
        var exit=new RomMapView.Overlay(RomMapView.OverlayKind.WARP,EXIT_X,EXIT_Y,true,3,
                null,null,null,null,null,null,null,null);
        return new RomMapView("Muestra de rutas",PLAN[0].length(),PLAN.length,null,cells,List.of(exit));
    }
}
