package studio.gba.core;

import static studio.gba.core.TerrainImpactSample.Target.*;

public final class TerrainImpactSampleHarness {
    public static void main(String[] args){
        var one=new TerrainImpactSample();
        var two=new TerrainImpactSample();
        check(one.render().equals(two.render())&&one.render().contains("E"),"same authored entry");
        one.choose(UPPER_CROSSING);one.simulateBlock();one.choose(LOWER_CROSSING);
        check(one.feedback().lostCount==9&&one.render().chars().filter(c->c=='!').count()==9,"loss grid");
        check(one.render().chars().filter(c->c=='×').count()==1&&!one.canSimulate(),"preview cannot commit this cut");
        String shield=one.render();
        one.simulateBlock();
        check(one.render().equals(shield),"banned cut never changes the draft");
        check(!two.render().contains("!")&&!two.render().contains("×"),"dialogs do not share previews");
        one.clear();
        check(!one.render().contains("!")&&!one.render().contains("◆")&&one.hasSimulation(),"clear stale overlay only");
        one.choose(LOWER_CROSSING);one.undo();
        check(!one.render().contains("!")&&one.canSimulate()&&!one.hasSimulation(),"undo removes stale loss");
        one.simulateBlock();one.choose(UPPER_CROSSING);
        check(one.feedback().lostCount==9&&one.render().chars().filter(c->c=='!').count()==9,"opposite order");
        check(two.render().chars().filter(c->c=='+').count()==3&&two.render().chars().filter(c->c=='S').count()==1,
            "marker describes the authored exit and its ordinary cardinal approaches");
        one.choose(EXIT);
        check(!one.canSimulate()&&one.feedback().lostCount==0&&one.render().indexOf('!')<0
            &&one.describe().equals("Salida protegida. El borrador no puede bloquearla."),"exit is protected, no stale cut");
        String exitPreview=one.render();
        one.simulateBlock();
        check(one.render().equals(exitPreview),"guard refuses exit even if invoked without enabled button");
        one.choose(EXIT_APPROACH);
        check(!one.canSimulate()&&one.describe().startsWith("Acceso a la salida protegido"),"adjacent approach explained");
        one.clear();
        check(one.render().contains("S")&&!one.render().contains("◆")&&!one.render().contains("!"),"clear restores the exit marker");
        var batch=new TerrainImpactSample();
        String clean=batch.render();
        check(batch.simulateCrossingPair().lostCount==9&&!batch.hasSimulation(),
            "jointly disconnecting batch reports exact lost tiles and stages nothing");
        batch.undo();
        check(batch.render().equals(clean),"rejected batch never creates an undo action");
        check(batch.simulateLowerStrip().lostCount==0
            &&batch.render().chars().filter(c->c=='×').count()==2,
            "connected two-tile strip stages both cells");
        batch.choose(UPPER_CROSSING);
        var beforeRejected=batch.render();
        check(batch.simulateCrossingPair().kind==BedroomCollisionDraft.Feedback.Kind.ALREADY_STAGED
            &&batch.render().equals(beforeRejected),"batch checks existing draft and leaves it unchanged");
        batch.clear();
        batch.undo();
        check(batch.render().equals(clean),"one undo clears both cells of the accepted strip");
        batch.choose(UPPER_CROSSING);
        batch.simulateBlock();
        check(batch.hasSimulation()&&!batch.canSimulate(),"single action still stages normally");
        check(batch.simulateLowerStrip().lostCount==9
            &&batch.render().chars().filter(c->c=='×').count()==1,
            "the prior action participates in connectivity checks");
        batch.undo();
        check(!batch.hasSimulation()&&batch.canSimulate(),"rejected stroke does not disturb earlier undo");
        var chosen=new TerrainImpactSample();
        check(chosen.width()==9&&chosen.height()==5,"grid bounds");
        chosen.toggle(-1,3);chosen.toggle(9,3);chosen.toggle(4,5);
        check(chosen.markedCount()==0&&!chosen.canSimulate(),"outside taps do not alias the grid");
        chosen.toggle(4,1);chosen.toggle(4,3);
        check(chosen.markedCount()==2&&!chosen.canSimulate()&&chosen.feedback().lostCount==9,"touch selection previews whole cut");
        chosen.simulateBlock();
        check(!chosen.hasSimulation()&&chosen.markedCount()==2,"rejected touch batch changes neither the draft nor marks");
        chosen.toggle(4,1);chosen.toggle(3,3);chosen.toggle(5,3);
        check(chosen.markedCount()==3&&chosen.canSimulate(),"three manually selected cells leave upper routes open");
        chosen.simulateBlock();
        check(chosen.markedCount()==0&&chosen.render().chars().filter(c->c=='×').count()==3,"one touch action stages all three");
        chosen.undo();
        check(chosen.render().equals(clean),"one touch batch undo restores the exact map");
        chosen.toggle(2,1);chosen.toggle(4,3);
        check(!chosen.canSimulate()&&chosen.feedback().kind==BedroomCollisionDraft.Feedback.Kind.PROTECTED,"a marked exit blocks the entire batch");
        chosen.clear();
        check(chosen.markedCount()==0&&chosen.render().equals(clean),"clear restores protected exit");
        var restored=new TerrainImpactSample();
        check(restored.simulateLowerStrip().kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED,"restoration starting draft");
        restored.toggle(3,3);restored.toggle(2,1);
        check(!restored.canRestore()&&!restored.restore()&&restored.markedCount()==2,"cannot mix draft block with protected base");
        restored.toggle(2,1);
        check(restored.canRestore()&&restored.render().contains("◈")&&restored.restore(),"restore an individually selected block");
        check(restored.render().chars().filter(c->c=='×').count()==1,"only one of two restored");
        restored.toggle(4,3);
        check(restored.restore()&&!restored.hasSimulation()&&restored.canUndo(),"restore last change while keeping undo");
        restored.undo();
        check(restored.render().chars().filter(c->c=='×').count()==1,"undo last restoration");
        restored.undo();
        check(restored.render().chars().filter(c->c=='×').count()==2,"undo first restoration");
        restored.undo();
        check(restored.render().equals(clean)&&!restored.canUndo(),"undo original stroke exactly");
        var painting=new TerrainImpactSample();
        painting.toggle(4,3);painting.toggle(2,1);
        check(!painting.canPaint()&&!painting.paint()&&!painting.hasSimulation(),"paint cannot touch a protected exit in a mixed selection");
        painting.toggle(2,1);painting.toggle(3,3);
        check(painting.canPaint()&&painting.paint()&&painting.markedCount()==0,"whole allowed sample brush commits");
        check(painting.render().chars().filter(c->c=='▧').count()==2,"new tile appearance visible but passable");
        painting.choose(LOWER_CROSSING);
        check(painting.canSimulate(),"visual paint leaves navigation unchanged");
        painting.simulateBlock();
        check(painting.render().chars().filter(c->c=='×').count()==1&&painting.render().chars().filter(c->c=='▧').count()==1,
            "collision covers only its painted tile");
        painting.clear();
        painting.undo();
        check(painting.render().chars().filter(c->c=='▧').count()==2,"undo latest collision without undoing earlier paint");
        painting.undo();
        check(painting.render().equals(clean)&&!painting.canUndo(),"undo brush restores both original metatiles");
        System.out.println("STUDIO_AUTHORED_TERRAIN_BRUSH_AND_COLLISION_UNDO_ORDER_OK");
        System.out.println("STUDIO_AUTHORED_SELECTIVE_RESTORE_AND_UNDO_OK");
        System.out.println("STUDIO_AUTHORED_TOUCH_SELECTION_THREE_CELLS_ATOMIC_OK");
        System.out.println("STUDIO_AUTHORED_TERRAIN_BATCH_AND_UNDO_OK");
        System.out.println("STUDIO_AUTHORED_TERRAIN_EXIT_AND_APPROACH_PROTECTION_OK");
        System.out.println("STUDIO_AUTHORED_TERRAIN_SAMPLE_RENDER_AND_ISOLATION_OK");
    }
    private static void check(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
