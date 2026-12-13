package studio.gba.core;

import java.util.ArrayList;
import java.util.List;

/** Two test crossings on an authored landscape, with no cartridge or export path. */
final class TerrainImpactSample {
    private static final String[] PLAN={
        "#########","#.......#","#...#...#","#.......#","#########"
    };
    private final RomMapView map=authoredMap();
    private final BedroomCollisionDraft draft=new BedroomCollisionDraft(new MapCollisionPolicy(map,1,2));

    void choose(boolean top){draft.select(map.cell(4,top?1:3));}
    void clear(){draft.select(null);}
    void simulateBlock(){draft.block();}
    void undo(){draft.undo();}
    boolean canSimulate(){return draft.canBlock();}
    boolean hasSimulation(){return draft.hasEdits();}
    BedroomCollisionDraft.Feedback feedback(){return draft.selectionImpact();}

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
                else if(current.lostSample.contains(cell))out.append('!');
                else if(cell.collision!=0)out.append('■');
                else if(x==1&&y==2)out.append('E');
                else out.append('·');
            }
        }
        return out.toString();
    }

    private static RomMapView authoredMap(){
        List<RomMapView.Cell> cells=new ArrayList<>();
        for(int y=0;y<PLAN.length;y++)
            for(int x=0;x<PLAN[y].length();x++)
                cells.add(new RomMapView.Cell(x,y,PLAN[y].charAt(x)=='#'?0x3400:0x3000));
        return new RomMapView("Muestra de rutas",PLAN[0].length(),PLAN.length,null,cells,List.of());
    }
}
