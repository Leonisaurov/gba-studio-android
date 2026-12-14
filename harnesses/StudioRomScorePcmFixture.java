package studio.gba.core;
import java.nio.file.*;
import app.gbafangame.editor.BpsPatch;
public final class StudioRomScorePcmFixture {
    public static void main(String[] args)throws Exception{
        var out=Path.of(args[0]);
        var project=GameProject.blank("Música propia");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","0","","llave"));
        var score=new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.PLAY_MUSIC,"","120|A4:1,R:2","","2,1");
        score.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(score);
        var base=Files.write(out.resolve("base.gba"),new GbaRomExporter().exportProject(project));
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(candidate->candidate.musicLimit>0).findFirst().orElseThrow();
        var patch=out.resolve("score.bps");
        source.plan(line,"240|A5:1").export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),out.resolve("patch.gba").toFile());
    }
}
