package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Authored 3-option menu that exposes each result by entering a distinctly colored scene. */
public final class StudioRomMenuNativeFixture {
    public static void main(String[] args)throws Exception{
        var work=Path.of(args[0]);
        String successorButton=args.length>1&&args[1].equals("resume")?"A":"SELECT";
        var project=GameProject.blank("Menú propio");
        var source=project.getStartScene();
        source.setBackgroundColor("#101010");
        source.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,
                "","0","","llave"));
        var menu=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_CHOICES,
                "A","AAAA","BB\nCCCC\nDDD","decision");
        menu.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        source.getEvents().add(menu);
        String[] colors={"#FF0000","#00FF00","#0000FF"};
        for(int i=0;i<colors.length;i++){
            var next=new GameScene("destination-"+i,"Destino",colors[i]);
            next.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(next);
            var go=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,successorButton,next.getId(),"");
            go.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"decision",i+1);
            source.getEvents().add(go);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("menu-origin.gba"),original);
        var imported=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var anchor=imported.lines().stream().filter(StudioRomDialogue.Line::choicePrompt).findFirst().orElseThrow();
        var draft=imported.draft();
        var fields=List.of("EE","FFFFF","G","HHHHHH");
        draft.replaceMenu(anchor,fields);
        var bps=work.resolve("menu.bps");
        draft.snapshot().export(bps.toFile());
        var patched=work.resolve("menu-patched.gba");
        BpsPatch.apply(base.toFile(),bps.toFile(),patched.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET
                +GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        Arrays.fill(expected,row+22,row+GbaRomExporter.EVENT_DATA_SIZE,(byte)0);
        byte[] text=(String.join("\0",fields)+"\0").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(text,0,expected,row+22,text.length);
        if(!Arrays.equals(expected,Files.readAllBytes(patched))||!Arrays.equals(original,Files.readAllBytes(base)))
            throw new AssertionError("Only the four menu strings may change");
        System.out.println("STUDIO_NATIVE_MENU_WITNESS_EXACT_BPS_BYTES_OK");
    }
}
