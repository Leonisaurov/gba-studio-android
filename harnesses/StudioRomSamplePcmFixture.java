package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class StudioRomSamplePcmFixture {
    public static void main(String[] args)throws Exception{
        var out=Path.of(args[0]);
        var project=GameProject.blank("Muestra PCM propia");
        var scene=project.getStartScene();
        var wave="0123456789ABCDEFEDCBA98765432100";
        var sample=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.PLAY_SAMPLE,"A","440,8,"+wave,"");
        sample.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(sample);
        var original=new GbaRomExporter().exportProject(project);
        var base=Files.write(out.resolve("base.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(line->line.tone!=null&&line.tone.sample()).toList();
        if(rows.size()!=2)throw new AssertionError("sample fields not recognized");
        var draft=source.draft();
        boolean buttons=args.length==2&&args[1].equals("buttons");
        boolean waveform=args.length==2&&args[1].equals("waveform");
        if(waveform){
            var shape=source.editorRows().stream().filter(row->row.sampleWaveform()).findFirst().orElseThrow();
            draft.add(draft.plan(shape,"F123456789ABCDE0".repeat(2)));
        }else if(buttons){
            var button=source.editorRows().stream().filter(row->row.buttonBinding()).findFirst().orElseThrow();
            draft.add(draft.plan(button,"UP"));
        }else{
            draft.add(draft.plan(rows.get(0),"880"));
            draft.add(draft.plan(rows.get(1),"15"));
        }
        var patch=out.resolve("sample.bps");
        var modified=out.resolve("patch.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),modified.toFile());
        if(!Arrays.equals(original,Files.readAllBytes(base)))throw new AssertionError("base changed");
        var expected=original.clone();
        int period=2048-131072/880;
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        if(waveform){
            byte[] samples={(byte)0x1F,0x32,0x54,0x76,(byte)0x98,(byte)0xBA,(byte)0xDC,0x0E};
            System.arraycopy(samples,0,expected,at+22,8);
            System.arraycopy(samples,0,expected,at+30,8);
        }else if(buttons)expected[at+2]=64;
        else{
            expected[at+8]=(byte)period;
            expected[at+9]=(byte)(period>>>8);
            expected[at+10]=15;
        }
        if(!Arrays.equals(expected,Files.readAllBytes(modified)))throw new AssertionError("waveform or trigger changed");
    }
}
