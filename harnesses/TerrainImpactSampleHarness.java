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
        System.out.println("STUDIO_AUTHORED_TERRAIN_BATCH_AND_UNDO_OK");
        System.out.println("STUDIO_AUTHORED_TERRAIN_EXIT_AND_APPROACH_PROTECTION_OK");
        System.out.println("STUDIO_AUTHORED_TERRAIN_SAMPLE_RENDER_AND_ISOLATION_OK");
    }
    private static void check(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
