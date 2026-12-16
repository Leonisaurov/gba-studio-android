package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class StudioRomMusicPlaybackFixture {
    private static int checks;
    private static final int ROW=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        checks++;
    }
    private static StudioRomDialogue read(Path rom)throws IOException{
        return StudioRomTerrain.open(rom.toFile()).inspectDialogues();
    }
    private static GameEvent score(String track,boolean conditional){
        var event=new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.PLAY_MUSIC,
                "","240|A4:1","",track);
        if(conditional)event.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        return event;
    }
    public static void main(String[] args)throws Exception{
        var out=Path.of(args[0]);
        var modes=StudioRomDialogue.MusicPlayback.values();
        for(boolean conditional:new boolean[]{false,true})for(int i=0;i<4;i++){
            var project=GameProject.blank("Reproducción propia");
            var scene=project.getStartScene();
            scene.getEvents().add(score((i/2+1)+","+(i%2),conditional));
            scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","OTRO"));
            byte[] base=new GbaRomExporter().exportProject(project);
            Path sourcePath=Files.write(out.resolve("source.gba"),base);
            var source=read(sourcePath);
            var line=source.lines().stream().filter(l->l.musicPlayback()!=null).findFirst().orElseThrow();
            check(line.musicPlayback()==modes[i],"decode every mode");
            for(String invalid:new String[]{line.original,"Canal 3", "1,1"}){
                try{source.plan(line,invalid);throw new AssertionError("admitted malformed or unchanged setting");}
                catch(IOException expected){checks++;}
            }
            for(int j=0;j<4;j++)if(i!=j){
                var draft=source.draft();
                draft.add(draft.plan(line,modes[j].label));
                var batch=draft.snapshot();draft.undo();
                check(draft.count()==0&&draft.text(line).equals(line.original),"undo");
                Path patch=out.resolve("playback.bps"),patched=out.resolve("patched.gba");
                Files.deleteIfExists(patch);Files.deleteIfExists(patched);
                batch.export(patch.toFile());
                BpsPatch.apply(sourcePath.toFile(),patch.toFile(),patched.toFile());
                byte[] expected=base.clone();expected[ROW+7]=(byte)j;
                check(Arrays.equals(expected,Files.readAllBytes(patched)),"exact flag byte");
                check(Arrays.equals(base,Files.readAllBytes(sourcePath)),"base untouched");
                var newLines=read(patched).lines();
                final int target=j;
                check(newLines.stream().anyMatch(l->l.musicPlayback()==modes[target])
                        &&newLines.stream().anyMatch(l->l.original.equals("240|A4:1")),"roundtrip");
                if(!conditional&&i==0&&j==3){
                    Files.copy(sourcePath,out.resolve("base.gba"));
                    Files.copy(patched,out.resolve("patch.gba"));
                    var grouped=source.draft();
                    grouped.replaceMusic(line,modes[j],"120|A5:1");
                    Path both=out.resolve("grouped.bps");
                    grouped.snapshot().export(both.toFile());
                    BpsPatch.apply(sourcePath.toFile(),both.toFile(),out.resolve("grouped.gba").toFile());

                }
            }
            for(int offset:new int[]{ROW+5,ROW+7,ROW+8,ROW+12,ROW+64}){
                var altered=base.clone();altered[offset]=(byte)((offset==ROW+12||offset==ROW+5)?0:255);
                if(offset==ROW+12)Arrays.fill(altered,offset,offset+4,(byte)0);
                check(read(Files.write(sourcePath,altered)).lines().stream().noneMatch(l->l.musicPlayback()!=null),
                        "reject malformed field @"+offset);
            }
            scene.getEvents().add(score("2,0",conditional));
            var multiple=read(Files.write(sourcePath,new GbaRomExporter().exportProject(project))).lines();
            check(multiple.stream().noneMatch(l->l.musicPlayback()!=null)
                    &&multiple.stream().filter(l->l.musicLimit>0).count()==2,"don't replace another score");
        }
        System.out.println("STUDIO_AUTHORED_MUSIC_PLAYBACK_EXACT_BPS_OK "+checks);
    }
}
