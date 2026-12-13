package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class StudioRomDialogueHarness {
    public static void main(String[] args)throws Exception{
        var project=GameProject.blank("Dialogo propio");
        var room=project.getStartScene();
        room.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SHOW_TEXT,"","","A0"));
        var gate=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","LUEGO");
        gate.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        room.getEvents().add(gate);
        room.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SAVE_GAME,"START","",""));
        byte[] rom=new GbaRomExporter().exportProject(project);
        Path work=Path.of(args[0]),base=Files.write(work.resolve("origin.gba"),rom),patch=work.resolve("dialogue.bps");
        Path replay=work.resolve("replay.gba");
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        var dialogue=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        require(dialogue.lines().size()==2&&dialogue.lines().get(1).original.equals("LUEGO"),"condition prefix not text");
        var onStart=dialogue.lines().get(0);
        require(onStart.original.equals("A0")&&onStart.trigger.equals("Al entrar"),"typed start event");
        refuse(()->dialogue.plan(onStart,"A0"),"no-op");
        refuse(()->dialogue.plan(onStart,"A".repeat(64)),"long");
        refuse(()->dialogue.plan(onStart,"🙂"),"unrenderable");
        refuse(()->dialogue.plan(onStart,"LINEA!?"),"unsupported glyphs");
        require(dialogue.plan(onStart,"Á1").replacement.equals("A1"),"exact normalized preview");
        var startup=dialogue.plan(onStart,"á1");
        startup.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        var expected=rom.clone();expected[at+17]='1';
        require(Arrays.equals(expected,Files.readAllBytes(replay)),"one exact text byte only");
        require(Arrays.equals(rom,Files.readAllBytes(base)),"base immutable");
        Path conditional=work.resolve("conditional.bps"), conditionalRom=work.resolve("conditional.gba");
        dialogue.plan(dialogue.lines().get(1),"EN CASA").export(conditional.toFile());
        BpsPatch.apply(base.toFile(),conditional.toFile(),conditionalRom.toFile());
        int next=at+GbaRomExporter.EVENT_DATA_SIZE;
        var guarded=rom.clone();
        System.arraycopy("EN CASA".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,guarded,next+18,7);
        require(Arrays.equals(guarded,Files.readAllBytes(conditionalRom)),"condition, trigger, other events and runtime untouched");
        require((guarded[next+16]&255)==249&&(guarded[next+17]&255)==255,"negative comparison preserved");
        var draft=dialogue.draft();
        refuse(draft::snapshot,"empty draft");
        var second=dialogue.lines().get(1);
        draft.add(startup);draft.add(dialogue.plan(second,"EN CASA"));
        var foreign=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        refuse(()->draft.add(foreign.plan(foreign.lines().get(0),"B0")),"foreign source despite identical base");
        var batch=draft.snapshot();
        draft.restore(onStart);
        require(draft.count()==1&&draft.text(onStart).equals("A0"),"restore original");
        draft.undo();
        require(draft.count()==2&&draft.text(onStart).equals("A1"),"undo restore");
        draft.add(dialogue.plan(second,"OTRO"));
        require(draft.count()==2&&draft.text(second).equals("OTRO"),"replace, not duplicate");
        draft.undo();
        require(draft.text(second).equals("EN CASA"),"undo replacement");
        draft.undo();
        require(draft.count()==1&&draft.text(second).equals("LUEGO"),"undo addition");
        Path allPatch=work.resolve("batch.bps"), allRom=work.resolve("batch.gba");
        batch.export(allPatch.toFile());
        BpsPatch.apply(base.toFile(),allPatch.toFile(),allRom.toFile());
        guarded[at+17]='1';
        require(Arrays.equals(guarded,Files.readAllBytes(allRom)),"frozen batch applies both changed texts only");
        require(Arrays.equals(rom,Files.readAllBytes(base)),"batch leaves source exact");
        var stale=rom.clone();stale[at+17]='2';Files.write(base,stale);
        byte[] kept=Files.readAllBytes(patch);
        refuse(()->startup.export(patch.toFile()),"stale base");
        require(Arrays.equals(kept,Files.readAllBytes(patch)),"no overwrite on stale base");
        var keptBatch=Files.readAllBytes(allPatch);
        refuse(()->batch.export(allPatch.toFile()),"stale batch base");
        require(Arrays.equals(keptBatch,Files.readAllBytes(allPatch)),"stale batch preserves existing BPS");
        System.out.println("STUDIO_IMPORTED_AUTHORED_DIALOGUE_BATCH_UNDO_FROZEN_BPS_IDENTITY_OK");
        var hidden=rom.clone();hidden[at+300]=1;Files.write(base,hidden);
        var less=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        require(less.lines().size()==1&&less.lines().get(0).event==1,"unknown suffix refuses only that record");
        Files.write(base,rom);
        System.out.println("STUDIO_IMPORTED_AUTHORED_DIALOGUE_EXACT_BPS_AND_CONDITION_PREFIX_OK");
    }
    private interface Throwing{void run()throws IOException;}
    private static void refuse(Throwing call,String cue)throws IOException{
        try{call.run();}catch(IOException expected){return;}
        throw new AssertionError(cue);
    }
    private static void require(boolean ok,String cue){if(!ok)throw new AssertionError(cue);}
}
