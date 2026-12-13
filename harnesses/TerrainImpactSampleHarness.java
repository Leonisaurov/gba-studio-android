package studio.gba.core;

public final class TerrainImpactSampleHarness {
    public static void main(String[] args){
        var one=new TerrainImpactSample();
        var two=new TerrainImpactSample();
        check(one.render().equals(two.render())&&one.render().contains("E"),"same authored entry");
        one.choose(true);one.simulateBlock();one.choose(false);
        check(one.feedback().lostCount==9&&one.render().chars().filter(c->c=='!').count()==9,"loss grid");
        check(one.render().chars().filter(c->c=='×').count()==1&&!one.canSimulate(),"preview cannot commit this cut");
        String shield=one.render();
        one.simulateBlock();
        check(one.render().equals(shield),"banned cut never changes the draft");
        check(!two.render().contains("!")&&!two.render().contains("×"),"dialogs do not share previews");
        one.clear();
        check(!one.render().contains("!")&&!one.render().contains("◆")&&one.hasSimulation(),"clear stale overlay only");
        one.choose(false);one.undo();
        check(!one.render().contains("!")&&one.canSimulate()&&!one.hasSimulation(),"undo removes stale loss");
        one.simulateBlock();one.choose(true);
        check(one.feedback().lostCount==9&&one.render().chars().filter(c->c=='!').count()==9,"opposite order");
        System.out.println("STUDIO_AUTHORED_TERRAIN_SAMPLE_RENDER_AND_ISOLATION_OK");
    }
    private static void check(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
