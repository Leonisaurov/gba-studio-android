package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class StudioRomDialogueHarness {
    private static void choicePrompt(Path work)throws Exception{
        var project=GameProject.blank("Opción propia");
        var scene=project.getStartScene();
        var menu=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_CHOICES,
                "A","ELIGE BIEN","SEGUIR\nSALIR","decision");
        menu.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(menu);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"B","","OTRO"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SAVE_GAME,"START","",""));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("choice-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        require(source.lines().size()==7,"choice prompt, both options and independent text are indexed");
        var prompt=source.lines().get(0);
        require(prompt.choicePrompt()&&prompt.maxChars==44&&prompt.original.equals("ELIGE BIEN"),"typed choice prompt");
        refuse(()->source.plan(prompt,"A".repeat(45)),"prompt fits visible width");
        refuse(()->source.plan(prompt,"ELIGE!"),"unsupported glyph");
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        int start=row+22;
        for(String replacement:new String[]{"VA","A".repeat(44)}){
            var patch=work.resolve("choice-"+replacement.length()+".bps");
            var output=work.resolve("choice-"+replacement.length()+".gba");
            var draft=source.draft();
            draft.add(source.plan(prompt,replacement));
            draft.snapshot().export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
            byte[] expected=original.clone();
            Arrays.fill(expected,start,row+GbaRomExporter.EVENT_DATA_SIZE,(byte)0);
            byte[] data=(replacement+"\0SEGUIR\0SALIR\0").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            System.arraycopy(data,0,expected,start,data.length);
            require(Arrays.equals(expected,Files.readAllBytes(output)),"exact relocated option strings and unchanged condition/next event");
            var back=StudioRomTerrain.open(output.toFile()).inspectDialogues();
            require(back.lines().get(0).original.equals(replacement)&&back.lines().get(4).original.equals("OTRO"),"read back");
            require(Arrays.equals(original,Files.readAllBytes(base)),"base untouched");
            Files.delete(output); Files.delete(patch);
        }
        var first=source.lines().get(1);
        var second=source.lines().get(2);
        require(first.optionNumber()==1&&second.optionNumber()==2&&first.original.equals("SEGUIR")
                &&second.original.equals("SALIR"),"typed options in original order");
        var draft=source.draft();
        var staleOption=source.plan(second,"O".repeat(second.maxChars));
        draft.add(draft.plan(prompt,"VA"));
        int expanded=draft.limit(first);
        require(expanded>first.maxChars,"shrinking heading frees shared bytes");
        draft.add(draft.plan(first,"B".repeat(expanded)));
        require(draft.limit(second)==5,"full shared budget accounts for already staged edits");
        refuse(()->draft.add(staleOption),"individually valid edit can overflow current draft");
        refuse(()->draft.restore(prompt),"restore that would overflow is rejected");
        refuse(()->draft.plan(second,"OTRA LARGA"),"draft preview rejects overlong text");
        require(draft.count()==2&&draft.text(prompt).equals("VA")&&draft.text(second).equals("SALIR"),
                "failed edit and restore are atomic");
        draft.add(draft.plan(second,"NO"));
        var condition=source.lines().get(3);
        require("≥".equals(condition.conditionOperator)&&condition.original.equals("-7"),"typed signed choice condition");
        for(String bad:new String[]{"32768","-32769","--7","7.1","-00007"})
            refuse(()->draft.plan(condition,bad),"reject invalid and normalized no-op signed thresholds");
        require(draft.plan(condition,"-32768").replacement.equals("-32768"),"allows exact minimum");
        draft.add(draft.plan(condition,"32767"));
        var patch=work.resolve("options.bps");
        var output=work.resolve("options.gba");
        var batch=draft.snapshot();
        draft.undo();
        require(draft.text(condition).equals("-7")&&draft.text(second).equals("NO"),"condition undo leaves option edit");
        draft.undo();
        require(draft.text(second).equals("SALIR"),"undo only last field");
        batch.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        byte[] expected=original.clone();
        Arrays.fill(expected,start,row+GbaRomExporter.EVENT_DATA_SIZE,(byte)0);
        byte[] fields=("VA\0"+"B".repeat(expanded)+"\0NO\0").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(fields,0,expected,start,fields.length);
        expected[row+16]=(byte)255;expected[row+17]=127;
        require(Arrays.equals(expected,Files.readAllBytes(output)),"both options and heading patched atomically; all other bytes unchanged");
        System.out.println("STUDIO_AUTHORED_CHOICE_OPTIONS_COMPOSE_WITHIN_BUDGET_EXACT_BPS_OK");
        var button=source.lines().get(5);
        var otherButton=source.lines().get(6);
        require(button.buttonBinding()&&otherButton.buttonBinding()&&button.original.equals("A")
                &&otherButton.original.equals("B"),"editable single-key events");
        for(String key:new String[]{"B","START","L","AB"})
            refuse(()->source.plan(button,key),"outside free single keys including other action");
        var bindings=source.draft();
        require(bindings.buttonChoices(button).contains("UP")&&!bindings.buttonChoices(button).contains("START"),
                "only free buttons are shown");
        bindings.add(bindings.plan(button,"UP"));
        require(!bindings.buttonChoices(otherButton).contains("UP"),"planned binding immediately reserves its key");
        refuse(()->bindings.add(bindings.plan(otherButton,"UP")),"same-draft overlap");
        bindings.add(bindings.plan(otherButton,"LEFT"));
        var keyPatch=work.resolve("keys.bps");
        var keyRom=work.resolve("keys.gba");
        var keyBatch=bindings.snapshot();
        bindings.undo();
        require(bindings.text(otherButton).equals("B")&&bindings.text(button).equals("UP"),"undo leaves other key staged");
        keyBatch.export(keyPatch.toFile());
        BpsPatch.apply(base.toFile(),keyPatch.toFile(),keyRom.toFile());
        byte[] exactKeys=original.clone();
        exactKeys[row+2]=64;exactKeys[row+GbaRomExporter.EVENT_DATA_SIZE+2]=32;
        require(Arrays.equals(exactKeys,Files.readAllBytes(keyRom))&&Arrays.equals(original,Files.readAllBytes(base)),
                "only supported button mask bytes change");
        var multi=original.clone();
        multi[row+2]=3;
        Files.write(base,multi);
        require(StudioRomTerrain.open(base.toFile()).inspectDialogues().lines().stream()
                .noneMatch(candidate->candidate.buttonBinding()&&candidate.event==0),"multikey original remains unchanged");
        Files.delete(output); Files.delete(patch);
        Files.delete(keyRom); Files.delete(keyPatch);
        System.out.println("STUDIO_AUTHORED_DIALOGUE_SINGLE_KEY_REMAP_CONFLICT_GUARD_EXACT_BPS_OK");
        for(int broken:new int[]{row+8,start+"ELIGE BIEN".length()+1,start+120}){
            var unclear=original.clone();unclear[broken]=(byte)(broken==row+8?4:broken==start+120?1:0);
            Files.write(base,unclear);
            var read=StudioRomTerrain.open(base.toFile()).inspectDialogues();
            require(read.lines().size()==2&&!read.lines().get(0).choicePrompt(),"reject ambiguous menu only");
        }
        Files.delete(base);
        System.out.println("STUDIO_AUTHORED_CHOICE_PROMPT_SHORT_LONG_EXACT_BPS_PRESERVES_OPTIONS_OK");
    }

    private static void wholeMenu(Path work)throws Exception{
        for(boolean three:new boolean[]{false,true}){
            var project=GameProject.blank("Menú completo");
            var scene=project.getStartScene();
            var menu=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_CHOICES,
                    "A","ESCOGE UNA OPCION",three?"PRIMERO\nSEGUNDO\nTERCERO":"PRIMERO\nSEGUNDO","decision");
            menu.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
            scene.getEvents().add(menu);
            scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"B","","NO CAMBIA"));
            byte[] original=new GbaRomExporter().exportProject(project);
            var base=Files.write(work.resolve("whole-origin.gba"),original);
            var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
            var anchor=source.lines().get(1);
            var draft=source.draft();
            var fields=draft.menuFields(anchor);
            require(fields.size()==(three?4:3)&&fields.get(0).choicePrompt(),"menu order incl. heading");
            var rows=source.editorRows();
            require(rows.stream().filter(x->x.choicePrompt()).count()==1
                    &&rows.stream().noneMatch(x->x.optionNumber()>0)
                    &&rows.stream().anyMatch(x->x.conditionOperator!=null)
                    &&rows.stream().anyMatch(x->x.event==1&&x.original.equals("NO CAMBIA")),
                    "picker groups only menu text, not its independent condition or neighboring event");
            var heading=fields.get(0);
            require(draft.editorLabel(heading).contains("Menú de "+(fields.size()-1)+" opciones")
                    &&!draft.editorLabel(heading).contains("cambios"),"picker shows menu kind and option count, no false dirty flag");
            var values=three?java.util.List.of("A","A".repeat(51),"B","C"):java.util.List.of("A","A".repeat(51),"B");
            require(draft.limit(anchor)<51,"original long options temporarily prevent first field growth");
            draft.replaceMenu(anchor,values);
            require(draft.count()==fields.size()&&draft.text(anchor).length()==51,"joint replace uses final byte budget");
            require(draft.editorLabel(heading).contains(" · "+fields.size()+" cambios\nA"),
                    "summary reflects grouped draft and current heading");
            var snapshot=draft.snapshot();
            var tooLong=three?java.util.List.of("PREPARADO","A".repeat(51),"B","C"):java.util.List.of("PREPARADO","A".repeat(51),"B");
            refuse(()->draft.replaceMenu(anchor,tooLong),"reject combined overflow without changing draft");
            refuse(()->draft.replaceMenu(anchor,java.util.List.of("X","Y")),"reject event shape changes");
            refuse(()->draft.replaceMenu(anchor,three?java.util.List.of("VA","!","B","C"):java.util.List.of("VA","!","B")),"reject unsupported glyph");
            draft.replaceMenu(anchor,values);
            draft.undo();
            require(draft.count()==0&&!draft.canUndo()&&draft.text(anchor).equals("PRIMERO"),"one undo; no failed/no-op history steps");
            require(!draft.editorLabel(heading).contains("cambios"),"undo clears the menu's draft badge");
            var patch=work.resolve("whole.bps");var replay=work.resolve("whole.gba");
            snapshot.export(patch.toFile());BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
            int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
            int start=row+22;
            var expected=original.clone();
            Arrays.fill(expected,start,row+GbaRomExporter.EVENT_DATA_SIZE,(byte)0);
            byte[] payload=(String.join("\0",values)+"\0").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            System.arraycopy(payload,0,expected,start,payload.length);
            require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(original,Files.readAllBytes(base)),
                    "exact BPS: preserves condition, variable, next event and base");
            var roundTrip=StudioRomTerrain.open(replay.toFile()).inspectDialogues();
            require(roundTrip.draft().menuFields(roundTrip.lines().get(0)).stream().map(x->x.original).toList().equals(values),
                    "reimport sees complete updated menu");
            Files.delete(replay);Files.delete(patch);Files.delete(base);
        }
        System.out.println("STUDIO_AUTHORED_CHOICES_JOINT_EDIT_EXACT_BPS_AND_SINGLE_UNDO_OK");
    }

    private static void variableActions(Path work)throws Exception{
        var project=GameProject.blank("Variables propias");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","-3","","gate"));
        var inc=new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.ADD_VARIABLE,"","1","","gate");
        inc.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"gate",-4);
        scene.getEvents().add(inc);
        var success=new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SHOW_TEXT,"","","OK");
        success.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"gate",0);
        scene.getEvents().add(success);
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("variable-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var values=source.lines().stream().filter(line->line.variableAction!=null).toList();
        require(values.size()==2&&values.get(0).original.equals("-3")&&values.get(1).original.equals("1"),
                "standalone assignment and conditional addition expose signed values");
        var set=values.get(0);
        var add=values.get(1);
        var draft=source.draft();
        for(String bad:new String[]{"32768","-32769","0.0","FIRST"})
            refuse(()->draft.plan(set,bad),"signed family bound");
        draft.add(draft.plan(set,"5"));
        draft.add(draft.plan(add,"-5"));
        var patch=work.resolve("variable.bps");
        var output=work.resolve("variable-patched.gba");
        var batch=draft.snapshot();
        draft.undo();
        require(draft.text(set).equals("5")&&draft.text(add).equals("1"),"history preserves other variable action");
        batch.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        int next=row+GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+8]=5; expected[row+9]=0;
        expected[next+8]=(byte)251; expected[next+9]=(byte)255;
        require(Arrays.equals(expected,Files.readAllBytes(output)),"only assignment and addition operands changed");
        require(Arrays.equals(original,Files.readAllBytes(base)),"immutable source");
        var malformed=original.clone();malformed[next+25]=1;
        var rejected=Files.write(work.resolve("variable-malformed.gba"),malformed);
        var again=StudioRomTerrain.open(rejected.toFile()).inspectDialogues();
        require(again.lines().stream().filter(line->line.variableAction!=null).count()==1,
                "unexpected payload suppresses only ambiguous action");
        Files.delete(rejected);Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_VARIABLE_OPERANDS_SET_ADD_CONDITION_EXACT_BPS_OK");
    }

    private static void toneActions(Path work,boolean keepPcmWitnesses)throws Exception{
        var project=GameProject.blank("Tono propio");
        var scene=project.getStartScene();
        var tone=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.PLAY_TONE,"B","440,4","");
        tone.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(tone);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,
                "","0","","llave"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","OTRO"));
        byte[] raw=new GbaRomExporter().exportProject(project);
        var input=Files.write(work.resolve("tone-origin.gba"),raw);
        var source=StudioRomTerrain.open(input.toFile()).inspectDialogues();
        var fields=source.lines().stream().filter(line->line.tone!=null).toList();
        require(fields.size()==2&&fields.get(0).original.equals("441")&&fields.get(1).original.equals("4"),
                "canonical nominal frequency and duration recovered");
        var frequency=fields.get(0);
        var duration=fields.get(1);
        var draft=source.draft();
        for(String hz:new String[]{"64","2001","-65","440","441","A4"})
            refuse(()->draft.plan(frequency,hz),"out-of-format or equivalent frequency");
        for(String frames:new String[]{"0","16","-1","2.0"})
            refuse(()->draft.plan(duration,frames),"out-of-format duration");
        draft.add(draft.plan(frequency,"880"));
        draft.add(draft.plan(duration,"15"));
        var batch=draft.snapshot();
        draft.undo();
        require(draft.text(duration).equals("4")&&draft.text(frequency).equals("885"),"undo leaves frequency staged");
        var output=work.resolve("tone-patched.gba");
        var bps=work.resolve("tone.bps");
        batch.export(bps.toFile());
        BpsPatch.apply(input.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        byte[] expected=raw.clone();
        int reg=1900; // 2048 - floor(131072 / 880).
        expected[row+8]=(byte)reg;expected[row+9]=(byte)(reg>>>8);expected[row+10]=15;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(raw,Files.readAllBytes(input)),
                "only typed tone words changed, including preservation of negative condition");
        var reread=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        require(reread.lines().stream().anyMatch(line->line.tone==StudioRomDialogue.ToneField.DURATION&&line.original.equals("15")),
                "patched tones remain editable");
        if(!keepPcmWitnesses)for(int field:new int[]{row+9,row+10,row+35}){
            byte[] bad=raw.clone();bad[field]=(byte)(field==row+9?8:field==row+10?0:1);
            Files.write(input,bad);
            var ambiguous=StudioRomTerrain.open(input.toFile()).inspectDialogues();
            require(ambiguous.lines().stream().noneMatch(line->line.tone!=null),"invalid encoded tone is not admitted");
            require(ambiguous.lines().stream().anyMatch(line->line.original.equals("OTRO")),"neighbor remains editable");
        }
        if(!keepPcmWitnesses){Files.delete(input);Files.delete(output);}
        Files.delete(bps);
        System.out.println("STUDIO_AUTHORED_TONE_RANGE_QUANTIZATION_CONDITION_EXACT_BPS_OK");
    }

    private static void movementActions(Path work,boolean keepNativeWitnesses)throws Exception{
        var project=GameProject.blank("Desplazamiento propio");
        var scene=project.getStartScene();
        var npc=GameObject.create(GameObject.Kind.DECORATION,72,40);
        npc.setWidth(8);npc.setHeight(8);npc.setColor("#FF00FF");
        npc.setSpritePixels("c".repeat(64));
        scene.getObjects().add(npc);
        var move=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.MOVE_OBJECT,"B","-8,4","",npc.getId());
        move.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(move);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,
                "","0","","llave"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","OTRO"));
        var original=new GbaRomExporter().exportProject(project);
        var input=Files.write(work.resolve("move-origin.gba"),original);
        var source=StudioRomTerrain.open(input.toFile()).inspectDialogues();
        var movements=source.lines().stream().filter(line->line.movement!=null).toList();
        require(movements.size()==1&&movements.get(0).original.equals("-8,4"),"typed complete signed vector");
        var line=movements.get(0);
        var draft=source.draft();
        for(String bad:new String[]{"8","8.0,2","8,2,1","32768,-1","-8, 04","-9999,2","1, 9999"})
            refuse(()->draft.plan(line,bad),"invalid, no-op or oversized atomic vector");
        require(draft.count()==0,"failed parsing leaves both operands untouched");
        draft.add(draft.plan(line," 16, -32 "));
        var patch=work.resolve("move.bps");
        var output=work.resolve("move-patched.gba");
        var batch=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.text(line).equals("-8,4"),"one undo restores both axes");
        batch.export(patch.toFile());
        BpsPatch.apply(input.toFile(),patch.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        require((original[row+4]&255)==line.movement.object(),"same indexed object");
        byte[] expected=original.clone();
        expected[row+8]=16;expected[row+9]=0;expected[row+10]=(byte)224;expected[row+11]=(byte)255;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(input)),
                "only vector words changed; condition, action, trigger, object and neighbor remain exact");
        var moved=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        require(moved.lines().stream().anyMatch(l->l.movement!=null&&l.original.equals("16,-32")),"reopen edited movement");
        if(!keepNativeWitnesses)for(int field:new int[]{row+4,row+9,row+33}){
            byte[] bad=original.clone();bad[field]=(byte)255;
            if(field==row+9)bad[field]=127;
            Files.write(input,bad);
            var reread=StudioRomTerrain.open(input.toFile()).inspectDialogues();
            require(reread.lines().stream().noneMatch(l->l.movement!=null),"bad index, vector or unknown suffix fails closed");
            require(reread.lines().stream().anyMatch(l->l.original.equals("OTRO")),"neighbor still editable");
        }
        if(!keepNativeWitnesses){Files.delete(input);Files.delete(output);}
        Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_MOVEMENT_VECTOR_ATOMIC_BPS_AND_IDENTITY_OK");
    }

    private static void targetActions(Path work,boolean nativeWitness)throws Exception{
        var project=GameProject.blank("Objetivo propio");
        var scene=project.getStartScene();
        scene.setBackgroundColor("#101820");
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        GameObject first=null;
        for(int i=0;i<2;i++){
            var obj=GameObject.create(GameObject.Kind.DECORATION,i==0?72:104,i==0?40:72);
            obj.setWidth(8);obj.setHeight(8);obj.setColor(i==0?"#FF00FF":"#0000FF");
            obj.setSpritePixels("c".repeat(64));scene.getObjects().add(obj);
            if(i==0)first=obj;
        }
        var event=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.MOVE_OBJECT,"B","16,-8","",first.getId());
        event.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(event);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","0","","llave"));
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("target-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var target=source.lines().stream().filter(l->l.movementTarget()).findFirst().orElseThrow();
        var vector=source.lines().stream().filter(l->l.movement!=null).findFirst().orElseThrow();
        var draft=source.draft();
        require(target.moveObjects.size()==2&&target.original.equals("2")
                &&target.moveObjects.get(1).label().contains("104, 72"),"both verified objects; no hero or arbitrary index");
        for(String denied:new String[]{"1","2","4","03","-1","256"})
            refuse(()->draft.plan(target,denied),"reject hero, unknown, unsigned overflow or no-op retarget");
        draft.add(draft.plan(target,"3"));
        require(draft.editorLabel(target).contains("104, 72"),"draft labels actual new target");
        var snapshot=draft.snapshot();
        draft.add(draft.plan(vector,"-2,3"));
        require(draft.count()==2,"moving target and vector compose");
        var bps=work.resolve("target.bps");
        var output=work.resolve("target-patched.gba");
        draft.snapshot().export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        byte[] expected=original.clone();
        expected[row+4]=2;
        expected[row+8]=(byte)254;expected[row+9]=(byte)255;expected[row+10]=3;expected[row+11]=0;
        require(Arrays.equals(expected,Files.readAllBytes(output)),"exact combined target and vector edit");
        draft.undo();
        require(draft.count()==1&&draft.text(vector).equals("16,-8"),"undo vector retains target");
        draft.undo();
        require(draft.count()==0&&draft.text(target).equals("2"),"undo target is independent");
        snapshot.export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        expected=original.clone();expected[row+4]=2;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "pure target edit changes only object index");
        var reopen=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        require(reopen.lines().stream().anyMatch(l->l.movementTarget()&&l.original.equals("3")),"reopens as selected object");
        Files.delete(bps);
        if(!nativeWitness){
            for(int bad:new int[]{row+2,row+4,row+28}){
                byte[] malformed=original.clone();
                malformed[bad]=(byte)(bad==row+4?0:3);
                Files.write(origin,malformed);
                require(StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines().stream()
                        .noneMatch(l->l.movementTarget()),"ambiguous button, hero target or opaque tail refused");
            }
            Files.delete(origin);Files.delete(output);
        }
        System.out.println("STUDIO_AUTHORED_MOVEMENT_TARGET_ONLY_EXACT_BPS_AND_UNDO_OK");
    }

    private static void sceneJumpActions(Path work,boolean keepNativeWitnesses)throws Exception{
        var project=GameProject.blank("Salto propio");
        var from=project.getStartScene();
        var oldScene=new GameScene("old","Vieja","#FF0000");
        var newScene=new GameScene("new","Nueva","#00FF00");
        var noHero=new GameScene("empty","Vacía","#0000FF");
        var blocked=new GameScene("blocked","Bloqueada","#000000");
        project.getScenes().addAll(java.util.List.of(oldScene,newScene,noHero,blocked));
        for(var scene:java.util.List.of(oldScene,newScene,blocked))
            scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        var solid=GameTile.create("Muro");solid.setSolid(true);project.getTiles().add(solid);
        blocked.setTileAt(4,4,1);
        var go=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"B",oldScene.getId(),"");
        go.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        from.getEvents().add(go);
        from.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","OTRO"));
        noHero.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.GO_TO_SCENE,"",oldScene.getId(),""));
        from.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,
                "","0","","llave"));
        var original=new GbaRomExporter().exportProject(project);
        var input=Files.write(work.resolve("jump-origin.gba"),original);
        var source=StudioRomTerrain.open(input.toFile()).inspectDialogues();
        var jumps=source.lines().stream().filter(StudioRomDialogue.Line::sceneJump).toList();
        require(jumps.size()==1&&jumps.get(0).original.equals("2"),"typed manual jump only, not automatic chain");
        var jump=jumps.get(0);
        var draft=source.draft();
        require(draft.sceneChoices(jump).equals(java.util.List.of(2,3)),"empty/solid hero destinations and same scene are hidden");
        for(String bad:new String[]{"0","1","2","4","5","9","3x"})
            refuse(()->draft.plan(jump,bad),"only distinct live scene admitted");
        draft.add(draft.plan(jump,"3"));
        var text=source.lines().stream().filter(l->l.original.equals("OTRO")).findFirst().orElseThrow();
        draft.add(draft.plan(text,"OTRA"));
        var patch=work.resolve("jump.bps");
        var output=work.resolve("jump-patched.gba");
        var batch=draft.snapshot();
        draft.undo();
        require(draft.text(jump).equals("3")&&draft.text(text).equals("OTRO"),"text undo leaves the independent jump");
        batch.export(patch.toFile());
        BpsPatch.apply(input.toFile(),patch.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        byte[] expected=original.clone();
        expected[row+5]=2;
        expected[row+GbaRomExporter.EVENT_DATA_SIZE+19]='A';
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(input)),
                "only intended scene byte and neighboring selected text changed");
        var patched=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        require(patched.lines().stream().anyMatch(l->l.sceneJump()&&l.original.equals("3")),"reopen edited destination");
        if(!keepNativeWitnesses)for(int altered:new int[]{row+2,row+5,row+22}){
            byte[] malformed=original.clone();malformed[altered]=(byte)255;
            Files.write(input,malformed);
            require(StudioRomTerrain.open(input.toFile()).inspectDialogues().lines().stream().noneMatch(StudioRomDialogue.Line::sceneJump),
                    "ambiguous mask, invalid scene or opaque suffix fails closed");
        }
        if(!keepNativeWitnesses){Files.delete(input);Files.delete(output);}
        Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_MANUAL_SCENE_JUMP_SAFE_ENTRY_AND_EXACT_BPS_OK");
    }

    private static void musicActions(Path work)throws Exception{
        var project=GameProject.blank("Música propia");
        var scene=project.getStartScene();
        var song=new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.PLAY_MUSIC,
                "","120|A4:1,R:2","","2,1");
        song.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(song);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","OTRO"));
        var original=new GbaRomExporter().exportProject(project);
        var input=Files.write(work.resolve("music-origin.gba"),original);
        var source=StudioRomTerrain.open(input.toFile()).inspectDialogues();
        var scores=source.lines().stream().filter(line->line.musicLimit>0).toList();
        require(scores.size()==1&&scores.get(0).musicLimit==20&&scores.get(0).original.equals("120|A4:1,R:2"),
                "authored channel-two loop, signed condition and rest decode");
        var line=scores.get(0);
        var draft=source.draft();
        for(String bad:new String[]{"59|A4:1","241|A4:1","120|A4:5","120|A7:1","120|A4:1,-:2",
                "60|"+"A4:1,".repeat(20)+"A4:1"})
            refuse(()->draft.plan(line,bad),"invalid sequence or encoding-equivalent edit");
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        require((original[row+7]&255)==3&&(original[row+16]&255)==249&&(original[row+17]&255)==255,
                "fixture includes channel/loop flags and negative comparison");
        var playback=draft.musicPartner(line);
        require(playback!=null&&draft.musicPartner(playback)==line,"score and playback pair within the same event");
        var mode=StudioRomDialogue.MusicPlayback.TRACK_ONE_ONCE;
        refuse(()->draft.replaceMusic(playback,mode,"59|A4:1"),"invalid score preserves the entire action");
        require(draft.count()==0&&!draft.canUndo(),"rejected pair leaves no draft or undo");
        for(boolean grow:new boolean[]{false,true}){
            String replacement=grow?"60|"+"A4:1,".repeat(19)+"A4:1":"240|A5:1";
            draft.replaceMusic(grow?line:playback,mode,replacement);
            require(draft.count()==2&&draft.text(playback).equals(mode.label),"score and playback form one draft edit");
            var batch=draft.snapshot();
            draft.undo();
            require(draft.count()==0&&!draft.canUndo(),"one undo restores score and playback");
            var patch=work.resolve("music.bps");
            var output=work.resolve("music-patched.gba");
            batch.export(patch.toFile());
            BpsPatch.apply(input.toFile(),patch.toFile(),output.toFile());
            byte[] expected=original.clone();
            expected[row+7]=(byte)(original[row+7]&~3);
            expected[row+8]=(byte)(grow?20:1);expected[row+10]=(byte)(grow?60:240);
            Arrays.fill(expected,row+18,row+78,(byte)0);
            for(int i=0;i<(grow?20:1);i++){
                int at=row+18+i*3, register=grow?1751:1900;
                expected[at]=(byte)register;expected[at+1]=(byte)(register>>>8);expected[at+2]=(byte)(grow?60:15);
            }
            require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(input)),
                    "exact payload and header operands only, preserving the condition and neighboring event");
            require(StudioRomTerrain.open(output.toFile()).inspectDialogues().lines().stream()
                    .anyMatch(l->l.musicLimit==20&&l.original.equals(replacement)),"readback preserves canonical score");
            Files.delete(output);Files.delete(patch);
        }
        for(int altered:new int[]{row+7,row+20,row+82}){
            byte[] malformed=original.clone();malformed[altered]=(byte)255;
            Files.write(input,malformed);
            var again=StudioRomTerrain.open(input.toFile()).inspectDialogues().lines();
            require(again.stream().noneMatch(l->l.musicLimit>0)&&again.stream().anyMatch(l->l.original.equals("OTRO")),
                    "opaque flags, non-roundtrippable duration, or suffix reject only the music event");
        }
        Files.delete(input);
        System.out.println("STUDIO_AUTHORED_MUSIC_SEQUENCE_GROW_SHRINK_CONDITION_EXACT_BPS_OK");
    }

    private static void itemActions(Path work,boolean retain)throws Exception{
        var project=GameProject.blank("Inventario propio");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,
                "","0","","llave"));
        var grant=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GIVE_ITEM,"A","2","","pocion");
        grant.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(grant);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GIVE_ITEM,"SELECT","99","","bolsa"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.OPEN_INVENTORY,"B","",""));
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("item-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var grants=source.lines().stream().filter(line->line.item!=null).toList();
        require(grants.size()==2&&grants.get(0).item.equals("POCION")&&grants.get(0).original.equals("2")
                &&grants.get(1).item.equals("BOLSA")&&grants.get(1).original.equals("99"),"guarded and plain item quantity typed");
        var line=grants.get(0);
        var draft=source.draft();
        for(String bad:new String[]{"0","100","-1","7.0","02","+"})
            refuse(()->draft.plan(line,bad),"quantity bounds/no-op");
        require(draft.plan(line,"99").replacement.equals("99"),"upper bound");
        draft.add(draft.plan(line,"07"));
        var batch=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.text(line).equals("2"),"undo only the intended item");
        var patch=work.resolve("item.bps");
        var output=work.resolve("item-patched.gba");
        batch.export(patch.toFile());
        BpsPatch.apply(origin.toFile(),patch.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET
                +GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+8]=7;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only item amount byte changed, retaining item hash, label, condition, trigger and neighboring inventory");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().lines().stream()
                .anyMatch(l->"POCION".equals(l.item)&&l.original.equals("7")),"read back exact quantity");
        if(!retain){
            for(int field:new int[]{row+2,row+8,row+22,row+100}){
                byte[] invalid=original.clone();invalid[field]=(byte)(field==row+2?3:0);
                if(field==row+100)invalid[field]=1;
                Files.write(origin,invalid);
                var again=StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines();
                require(again.stream().noneMatch(l->"POCION".equals(l.item))
                        &&again.stream().anyMatch(l->"BOLSA".equals(l.item)),"malformed item hidden independently");
            }
            Files.delete(origin);Files.delete(output);
        }
        Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_ITEM_QUANTITY_CONDITION_EXACT_BPS_OK");
    }

    private static void itemEffectActions(Path work,boolean retain)throws Exception{
        var project=GameProject.blank("Usar objeto propio");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,
                "","0","","llave"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GIVE_ITEM,
                "A","1","","pocion"));
        var use=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.USE_ITEM,"B","2","salud","pocion");
        use.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(use);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.OPEN_INVENTORY,"START","",""));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.USE_ITEM,
                "RIGHT","4","","bolsa")); // no effect variable; do not expose an unused operand.
        String[] colors={"#FF0000","#00FF00"};
        for(int i=0;i<colors.length;i++){
            var target=new GameScene("test-health-"+i,"Destino",colors[i]);
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var event=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            event.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"salud",i==0?2:-3);
            scene.getEvents().add(event);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("use-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var effects=source.lines().stream().filter(line->line.itemEffect).toList();
        require(effects.size()==1&&effects.get(0).item.equals("POCION")&&effects.get(0).signedNumber()
                &&effects.get(0).original.equals("2"),"only a real item effect is eligible");
        var line=effects.get(0);
        var draft=source.draft();
        for(String bad:new String[]{"32768","-32769","2","2.0","+"})
            refuse(()->draft.plan(line,bad),"reject invalid signed effect");
        require(draft.plan(line,"-32768").replacement.equals("-32768")
                &&draft.plan(line,"32767").replacement.equals("32767")
                &&draft.plan(line,"0").replacement.equals("0"),"exact signed range and zero");
        draft.add(draft.plan(line,"-3"));
        var batch=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.text(line).equals("2"),"undo the item effect");
        var patch=work.resolve("use.bps");
        var output=work.resolve("use-patched.gba");
        batch.export(patch.toFile());
        BpsPatch.apply(origin.toFile(),patch.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET
                +2*GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+8]=(byte)253;expected[row+9]=(byte)255;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only signed item effect changed; preserving object key, effect key, trigger, condition and event neighbors");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().lines().stream()
                .anyMatch(l->l.itemEffect&&l.original.equals("-3")),"negative effect reopens exactly");
        if(!retain){
            for(int offset:new int[]{row+2,row+22,row+26,row+100}){
                var malformed=original.clone();
                if(offset==row+22)Arrays.fill(malformed,offset,offset+4,(byte)0);
                else malformed[offset]=(byte)(offset==row+2?3:offset==row+26?0:1);
                Files.write(origin,malformed);
                var lines=StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines();
                require(lines.stream().noneMatch(l->l.itemEffect)
                        &&lines.stream().anyMatch(l->"POCION".equals(l.item)&&!l.itemEffect),
                        "unrecognized used-item event cannot affect the separate grant");
            }
            Files.delete(origin);Files.delete(output);
        }
        Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_USE_ITEM_SIGNED_EFFECT_EXACT_BPS_OK");
    }

    private static void flagActions(Path work,boolean nativeWitness)throws Exception{
        var project=GameProject.blank("Bandera propia");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","5","","llave"));
        var flag=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SET_FLAG,"B","paso","");
        flag.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",5);
        scene.getEvents().add(flag);
        String[] colors={"#FF0000","#00FF00"};
        for(int i=0;i<colors.length;i++){
            var target=new GameScene("flag-probe-"+i,"Resultado",colors[i]);
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(i==0?GameEvent.Condition.FLAG_FALSE:GameEvent.Condition.FLAG_TRUE,"paso");
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("flag-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(l->l.flagMode!=null&&l.event==1).findFirst().orElseThrow();
        var draft=source.draft();
        var set=StudioRomDialogue.FlagMode.SET;
        var toggle=StudioRomDialogue.FlagMode.TOGGLE;
        require(draft.flagMode(line)==set,"recognizes authored conditional flag");
        refuse(()->draft.planFlag(line,set),"refuse no-op");
        refuse(()->draft.planFlag(line,null),"refuse unsupported operation");
        refuse(()->draft.plan(line,"activacion arbitraria"),"refuse arbitrary text from UI/API");
        draft.add(draft.planFlag(line,toggle));
        require(draft.count()==1&&draft.flagMode(line)==toggle&&draft.editorLabel(line).contains("Alternar"),"reflects selected operation");
        draft.restore(line);
        require(draft.count()==0&&draft.flagMode(line)==set,"explicit restore");
        draft.undo();
        var snapshot=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&!draft.canUndo(),"one undo reverts one action change");
        var bps=work.resolve("flag.bps");
        var output=work.resolve("flag-patched.gba");
        snapshot.export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+1]=(byte)GameEvent.Action.TOGGLE_FLAG.ordinal();
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only action opcode changes; signed guard, guard key, flag key, trigger and neighbors remain exact");
        var reopened=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        var reverse=reopened.lines().stream().filter(l->l.flagMode==toggle&&l.event==1).findFirst().orElseThrow();
        reopened.draft().planFlag(reverse,set).export(bps.toFile());
        var restored=work.resolve("flag-restored.gba");
        BpsPatch.apply(output.toFile(),bps.toFile(),restored.toFile());
        require(Arrays.equals(original,Files.readAllBytes(restored)),"reopened flag reverses to exact original bytes");
        Files.delete(restored);Files.delete(bps);
        if(!nativeWitness){
            for(int at:new int[]{row+2,row+4,row+12,row+18,row+30}){
                byte[] malformed=original.clone();
                if(at==row+12||at==row+18)Arrays.fill(malformed,at,at+4,(byte)0);
                else malformed[at]=(byte)(at==row+2?3:1);
                Files.write(origin,malformed);
                require(StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines().stream()
                        .noneMatch(l->l.event==1&&l.flagMode!=null),"invalid B binding/target/key/opaque suffix cannot expose flag");
            }
            Files.delete(origin);Files.delete(output);
        }
        System.out.println("STUDIO_AUTHORED_FLAG_SET_TOGGLE_EXACT_BPS_UNDO_AND_GUARDS_OK");
    }

    private static void comparisonActions(Path work,boolean nativeWitness)throws Exception{
        var project=GameProject.blank("Comparación propia");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","-8","","estado"));
        var event=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"B","","AAA");
        event.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"estado",-7);
        scene.getEvents().add(event);
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("comparison-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(l->l.comparison()!=null).findFirst().orElseThrow();
        var draft=source.draft();
        var least=StudioRomDialogue.Comparison.AT_LEAST;
        var less=StudioRomDialogue.Comparison.LESS;
        require(draft.comparison(line)==least&&draft.text(line).equals("-7"),"source operator and signed operand");
        refuse(()->draft.planComparison(line,least,"-07"),"no-op after normalization");
        refuse(()->draft.planComparison(line,less,"-32769"),"signed underflow");
        refuse(()->draft.planComparison(line,null,"-7"),"unsupported operator");
        for(var operator:StudioRomDialogue.Comparison.values()){
            draft.add(draft.planComparison(line,operator,"-32768"));
            require(draft.comparison(line)==operator&&draft.text(line).equals("-32768"),"all supported operators");
            draft.undo();
        }
        draft.add(draft.planComparison(line,less,"-7"));
        require(draft.count()==1&&draft.editorLabel(line).contains("< -7"),"operator-only edit is listed");
        draft.add(draft.plan(line,"12"));
        require(draft.comparison(line)==less&&draft.text(line).equals("12"),"operand edit keeps staged operator");
        draft.undo();
        var snapshot=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.comparison(line)==least&&!draft.canUndo(),"comparison restores atomically");
        var bps=work.resolve("comparison.bps");
        var output=work.resolve("comparison-patched.gba");
        snapshot.export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+6]=(byte)GameEvent.Condition.VARIABLE_LESS.ordinal();
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only comparison opcode changes; key, operand, action and text stay byte-exact");
        var reopen=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        require(reopen.lines().stream().anyMatch(l->l.comparison()==less&&l.original.equals("-7")),"reopen patched operator");
        Files.delete(bps);
        if(!nativeWitness){
            byte[] corrupt=original.clone();
            Arrays.fill(corrupt,row+12,row+16,(byte)0);
            Files.write(origin,corrupt);
            require(StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(l->l.comparison()!=null),"no write to a comparison with missing variable key");
            Files.delete(origin);Files.delete(output);
        }
        System.out.println("STUDIO_AUTHORED_COMPARISON_OPERATOR_OPERAND_ATOMIC_EXACT_BPS_OK");
    }

    private static void variableModeActions(Path work,boolean nativeWitness)throws Exception{
        var project=GameProject.blank("Operación propia");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","8","","estado"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","0","","llave"));
        var event=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SET_VARIABLE,"B","-3","","estado");
        event.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(event);
        String[] colors={"#FF0000","#00FF00"};
        for(int i=0;i<colors.length;i++){
            var target=new GameScene("operation-"+i,"Resultado",colors[i]);
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("variable-mode-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(l->l.variableMode()!=null&&l.event==2).findFirst().orElseThrow();
        var draft=source.draft();
        var assign=StudioRomDialogue.VariableMode.ASSIGN;
        var add=StudioRomDialogue.VariableMode.ADD;
        require(draft.variableMode(line)==assign&&draft.text(line).equals("-3"),"original assignment retained");
        refuse(()->draft.planVariable(line,assign,"-03"),"reject fully normalized no-op");
        refuse(()->draft.planVariable(line,add,"32768"),"reject overflow before staging");
        draft.add(draft.planVariable(line,add,"-3"));
        require(draft.count()==1&&draft.editorLabel(line).contains("Sumar -3"),"operation-only change is visible and counted");
        draft.add(draft.plan(line,"-5"));
        require(draft.variableMode(line)==add&&draft.text(line).equals("-5"),"operand edits retain staged operation");
        draft.add(draft.planVariable(line,assign,"-5"));
        require(draft.variableMode(line)==assign&&draft.text(line).equals("-5"),"same operand can still change operation");
        draft.undo();draft.undo();draft.undo();
        require(draft.count()==0&&!draft.canUndo(),"undo restores each pair");
        draft.add(draft.planVariable(line,add,"-5"));
        var snapshot=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.variableMode(line)==assign&&draft.text(line).equals("-3"),"one undo restores opcode and operand");
        var bps=work.resolve("variable-mode.bps");
        var output=work.resolve("variable-mode-patched.gba");
        snapshot.export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET
                +2*GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+1]=(byte)GameEvent.Action.ADD_VARIABLE.ordinal();
        expected[row+8]=(byte)251;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only opcode and changed operand byte differ");
        var reopened=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        var swapped=reopened.lines().stream().filter(l->l.variableMode()!=null&&l.event==2).findFirst().orElseThrow();
        require(swapped.variableMode()==add&&swapped.original.equals("-5"),"patched variable operation reopens");
        var roundTrip=work.resolve("variable-mode-reverse.bps");
        reopened.draft().planVariable(swapped,assign,"-3").export(roundTrip.toFile());
        var reversed=work.resolve("variable-mode-reversed.gba");
        BpsPatch.apply(output.toFile(),roundTrip.toFile(),reversed.toFile());
        require(Arrays.equals(original,Files.readAllBytes(reversed)),"switch works in both directions with exact reversal");
        Files.delete(roundTrip);Files.delete(reversed);Files.delete(bps);
        if(!nativeWitness){
            for(int field:new int[]{row+2,row+4,row+24}){
                byte[] corrupted=original.clone();corrupted[field]=(byte)(field==row+2?3:1);
                Files.write(origin,corrupted);
                require(StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines().stream()
                        .noneMatch(l->l.event==2&&l.variableMode()!=null),"ambiguous trigger, target or opaque suffix is refused");
            }
            Files.delete(origin);Files.delete(output);
        }
        System.out.println("STUDIO_AUTHORED_VARIABLE_MODE_AND_OPERAND_ATOMIC_EXACT_BPS_OK");
    }

    private static void eventButtonActions(Path work,boolean nativeWitness)throws Exception{
        var project=GameProject.blank("Botones propios");
        var scene=project.getStartScene();
        var red=new GameScene("destination","Destino","#FF0000");
        red.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        project.getScenes().add(red);
        var object=GameObject.create(GameObject.Kind.DECORATION,72,40);
        scene.getObjects().add(object);
        var jump=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"A",red.getId(),"");
        scene.getEvents().add(jump);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GIVE_ITEM,"B","1","","pocion"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.PLAY_TONE,"UP","440,4",""));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SET_VARIABLE,"LEFT","5","","estado"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.MOVE_OBJECT,"RIGHT","8,-4","",object.getId()));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.USE_ITEM,"SELECT","2","estado","pocion"));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SAVE_GAME,"START","",""));
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("event-key-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var keys=source.lines().stream().filter(StudioRomDialogue.Line::buttonBinding).toList();
        require(keys.stream().map(l->l.original).toList().equals(java.util.List.of("A","B","UP","LEFT","RIGHT","SELECT")),
                "approved independent jumps, grants, tone, variables, movement and item use share one button editor");
        var line=keys.get(0);
        var draft=source.draft();
        require(draft.buttonChoices(line).equals(java.util.List.of("A","DOWN")),"only unused key, even with uneditable SAVE_GAME");
        for(String occupied:new String[]{"B","SELECT","START","UP","RIGHT","LEFT"})
            refuse(()->draft.plan(line,occupied),"cannot steal any occupied key");
        draft.add(draft.plan(line,"DOWN"));
        require(!draft.buttonChoices(keys.get(1)).contains("DOWN"),"planned keys cannot collide");
        refuse(()->draft.add(draft.plan(keys.get(1),"DOWN")),"draft collision");
        var bps=work.resolve("event-key.bps");
        var output=work.resolve("event-key-patched.gba");
        var snapshot=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.text(line).equals("A"),"undo exact remap");
        snapshot.export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        byte[] expected=original.clone();
        expected[row+2]=(byte)128;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only the validated mask byte changed");
        var reopened=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        require(reopened.lines().stream().anyMatch(l->l.buttonBinding()&&l.event==0&&l.original.equals("DOWN")),
                "patched action reopens intact");
        Files.delete(bps);
        if(!nativeWitness){
            scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","OTRO"));
            byte[] chain=new GbaRomExporter().exportProject(project);
            Files.write(origin,chain);
            var chained=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
            require(chained.lines().stream().noneMatch(l->l.buttonBinding()&&l.original.equals("A"))
                    &&chained.lines().stream().anyMatch(l->l.original.equals("OTRO")),"same-key chains are kept together");
            byte[] malformed=original.clone();malformed[row+30]=1;
            Files.write(origin,malformed);
            require(StudioRomTerrain.open(origin.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(l->l.buttonBinding()&&l.event==0),"opaque action cannot expose its common header for writes");
            Files.delete(origin);Files.delete(output);
        }
        System.out.println("STUDIO_AUTHORED_EVENT_BUTTONS_SHARED_GUARDS_AND_EXACT_BPS_OK");
    }

    private static void scriptButton(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Botón de script");
        var scene=project.getStartScene();
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,24,80));
        var red=new GameScene("red","Roja","#FF0000");
        red.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        project.getScenes().add(red);
        var script=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,
                "A","","set estado 8\nadd estado 3\nscene red");
        script.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",0);
        scene.getEvents().add(script);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SAVE_GAME,"START","",""));
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("script-button-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(l->l.event==0&&l.buttonBinding()).findFirst().orElseThrow();
        var operand=source.lines().stream().filter(l->l.event==0&&l.scriptOperand!=null).findFirst().orElseThrow();
        var draft=source.draft();
        require(line.original.equals("A")&&line.label().contains("Ejecutar script")
                &&draft.buttonChoices(line).contains("DOWN")&&!draft.buttonChoices(line).contains("START"),
                "verified script may move only to a free button, including opaque event occupancy");
        for(String invalid:new String[]{"A","START","L","A+B"})
            refuse(()->draft.plan(line,invalid),"unchanged, occupied, unsupported and combined keys refused");
        draft.add(draft.plan(line,"DOWN"));
        draft.add(draft.plan(operand,"10"));
        var both=draft.snapshot();
        require(draft.restoreEvent(line)&&draft.count()==0
                &&draft.text(line).equals("A")&&draft.text(operand).equals("8"),
                "restoring the event removes both header and script edits");
        refuse(draft::snapshot,"restored draft contains no BPS edits");
        require(!draft.restoreEvent(line),"restoring a clean event is a no-op");
        draft.undo();
        require(draft.count()==2&&draft.text(line).equals("DOWN")&&draft.text(operand).equals("10"),
                "one undo restores both edits");
        draft.undo();
        require(draft.text(line).equals("DOWN")&&draft.text(operand).equals("8"),"undo preserves new button");
        var patch=work.resolve("script-button.bps");
        var patched=work.resolve("script-button-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(origin.toFile(),patch.toFile(),patched.toFile());
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        byte[] exact=original.clone();exact[at+2]=(byte)128;
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "only the trigger mask changed; numeric precondition and complete script stay identical");
        require(StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines().stream()
                .anyMatch(l->l.event==0&&l.buttonBinding()&&l.original.equals("DOWN")),"reopening identifies new button");
        var composed=work.resolve("script-button-composed.gba");
        both.export(patch.toFile());BpsPatch.apply(origin.toFile(),patch.toFile(),composed.toFile());
        exact[at+18+6]=10;
        require(Arrays.equals(exact,Files.readAllBytes(composed)),"button and independent script operand compose exactly");
        var guard=work.resolve("script-button-guard.gba");
        for(int relative:new int[]{2,3,18+8,18+24}){
            byte[] bad=original.clone();bad[at+relative]=(byte)(relative==2?3:relative==3?0:99);
            Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(l->l.event==0&&l.buttonBinding()),"multi-key, bound object, unknown opcode or opaque suffix refused");
        }
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","CADENA"));
        Files.write(guard,new GbaRomExporter().exportProject(project));
        require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                .noneMatch(l->l.event==0&&l.buttonBinding()),"shared-button script sequence cannot be split");
        for(var file:java.util.List.of(guard,composed,patch))Files.delete(file);
        if(!nativeWitness)for(var file:java.util.List.of(origin,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_BUTTON_EXACT_MASK_DRAFT_AND_GUARDS_OK");
    }

    private static void classicBattleActions(Path work)throws Exception{
        var project=GameProject.blank("Combate propio");
        var scene=project.getStartScene();
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","4","","llave"));
        var event=new GameEvent(null,GameEvent.Trigger.INTERACT,GameEvent.Action.START_BATTLE,
                "","20,4,2","","RIVAL");
        event.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",3);
        scene.getEvents().add(event);
        byte[] original=new GbaRomExporter().exportProject(project);
        var origin=Files.write(work.resolve("classic-battle-origin.gba"),original);
        var source=StudioRomTerrain.open(origin.toFile()).inspectDialogues();
        var field=source.editorRows().stream().filter(l->l.classicBattle).findFirst().orElseThrow();
        var draft=source.draft();
        require(field.original.equals("20,4,2"),"classic battle parameters");
        for(String invalid:java.util.List.of("0,4,2","20,31,2","20,4,100","20,4", " 20, 04, 02 ","20,-1,2"))
            refuse(()->draft.plan(field,invalid),"unsupported battle values and normalized no-op");
        draft.add(draft.plan(field,"28,7,5"));
        var snapshot=draft.snapshot();
        draft.undo();
        require(draft.count()==0&&draft.text(field).equals("20,4,2"),"atomic undo keeps original battle");
        var bps=work.resolve("classic-battle.bps");
        var output=work.resolve("classic-battle-patched.gba");
        snapshot.export(bps.toFile());
        BpsPatch.apply(origin.toFile(),bps.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET
                +GbaRomExporter.EVENT_DATA_SIZE;
        byte[] expected=original.clone();
        expected[row+4]=5;expected[row+8]=28;expected[row+10]=7;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(origin)),
                "three stat bytes only; gate, action-key prefix, title and source remain unchanged");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().editorRows().stream()
                .anyMatch(l->l.classicBattle&&l.original.equals("28,7,5")),"BPS result opens as classic battle");
        for(int offset:new int[]{4,8,12,18,50}){
            byte[] bad=original.clone();
            bad[row+offset]=0;
            if(offset==8){bad[row+8]=1;bad[row+9]=0x7D;}
            if(offset==12)Arrays.fill(bad,row+12,row+16,(byte)0);
            if(offset==50)bad[row+offset]=1;
            var badFile=Files.write(work.resolve("classic-battle-opaque.gba"),bad);
            require(StudioRomTerrain.open(badFile.toFile()).inspectDialogues().editorRows().stream()
                    .noneMatch(l->l.classicBattle),"opaque battle ABI must not be editable: "+offset);
            Files.delete(badFile);
        }
        System.out.println("STUDIO_AUTHORED_CLASSIC_BATTLE_EXACT_BPS_GUARDS_OK");
    }

    private static void sampleActions(Path work)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Muestra propia");
        var scene=project.getStartScene();
        String wave="0123456789ABCDEFEDCBA98765432100";
        var gated=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.PLAY_SAMPLE,
                "A","440,8,"+wave,"");
        gated.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"puntos",-7);
        scene.getEvents().add(gated);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.PLAY_SAMPLE,
                "B","65,1,"+wave,""));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("sample-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(line->line.tone!=null&&line.tone.sample()).toList();
        require(rows.size()==4&&rows.get(0).tone==StudioRomDialogue.ToneField.SAMPLE_FREQUENCY
                &&rows.get(1).tone==StudioRomDialogue.ToneField.SAMPLE_DURATION
                &&rows.get(0).original.equals("441")&&rows.get(2).original.equals("65"),"both sample ABI variants");
        var frequency=rows.get(0);
        var duration=rows.get(1);
        var binding=source.editorRows().stream().filter(line->line.event==0&&line.buttonBinding())
                .findFirst().orElseThrow();
        require(binding.original.equals("A"),"gated sample button is recognized");
        var draft=source.draft();
        for(String bad:new String[]{"064","2001","440","441","2.5","-8"})
            refuse(()->draft.plan(frequency,bad),"sample frequency bounds and quantized no-op");
        for(String bad:new String[]{"0","16","8","-1"})
            refuse(()->draft.plan(duration,bad),"sample duration bounds and no-op");
        draft.add(draft.plan(frequency,"880"));
        draft.add(draft.plan(duration,"15"));
        var snapshot=draft.snapshot();
        draft.undo();
        require(draft.count()==1&&draft.text(duration).equals("8"),"sample duration undo is independent");
        var patch=work.resolve("sample.bps");
        var output=work.resolve("sample-patched.gba");
        snapshot.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        byte[] expected=original.clone();
        int period=2048-131072/880;
        expected[at+8]=(byte)period;expected[at+9]=(byte)(period>>>8);expected[at+10]=15;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "only encoded pitch and duration change, not waveform, condition, button, second sample or source");
        var replay=StudioRomTerrain.open(output.toFile()).inspectDialogues().lines();
        require(replay.get(0).original.equals(Integer.toString(131072/(2048-period)))&&replay.get(1).original.equals("15"),
                "sample edit opens again as typed data");
        for(int offset:new int[]{at+2,at+18,at+38}){
            byte[] bad=original.clone();bad[offset]=(byte)(offset==at+2?3:1);
            Files.write(base,bad);
            var limited=StudioRomTerrain.open(base.toFile()).inspectDialogues().lines();
            require(limited.stream().noneMatch(line->line.event==0&&
                            (line.buttonBinding()||line.sampleWaveform()||line.tone!=null&&line.tone.sample()))
                    &&limited.stream().anyMatch(line->line.event==1&&line.tone!=null&&line.tone.sample()),
                    "bad button, condition payload or padding is not edited");
        }
        Files.write(base,original);
        var shapes=source.editorRows().stream().filter(StudioRomDialogue.Line::sampleWaveform).toList();
        require(shapes.size()==2&&shapes.stream().allMatch(l->l.original.equals(wave)),
                "both PCM layouts recover samples in exporter order");
        var shapeDraft=source.draft();
        for(String bad:new String[]{null,"a".repeat(31),"a".repeat(33),"g".repeat(32),
                "０".repeat(32),wave.toLowerCase(java.util.Locale.ROOT)})
            refuse(()->shapeDraft.plan(shapes.get(0),bad),"invalid or unchanged waveform");
        String first="1a".repeat(16),second="c3".repeat(16);
        shapeDraft.add(shapeDraft.plan(shapes.get(0),first));
        shapeDraft.add(shapeDraft.plan(shapes.get(1),second));
        shapeDraft.undo();
        require(shapeDraft.text(shapes.get(1)).equals(wave)&&shapeDraft.text(shapes.get(0)).equals(first.toUpperCase(java.util.Locale.ROOT)),
                "waveform undo does not change another event");
        shapeDraft.add(shapeDraft.plan(shapes.get(1),second));
        shapeDraft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        expected=original.clone();
        int gatedWave=at+22, unconditionalWave=at+GbaRomExporter.EVENT_DATA_SIZE+16;
        Arrays.fill(expected,gatedWave,gatedWave+16,(byte)0xA1);
        Arrays.fill(expected,unconditionalWave,unconditionalWave+16,(byte)0x3C);
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "only the two 16-byte waveform spans change");
        var replayShapes=StudioRomTerrain.open(output.toFile()).inspectDialogues().editorRows().stream()
                .filter(StudioRomDialogue.Line::sampleWaveform).toList();
        require(replayShapes.size()==2&&replayShapes.get(0).original.equals("1A".repeat(16))
                &&replayShapes.get(1).original.equals("C3".repeat(16)),"patched waveforms round-trip in Studio sample order");
        System.out.println("STUDIO_AUTHORED_SAMPLE_WAVEFORM_EXACT_BPS_GUARDS_OK");
        var remap=source.draft();
        refuse(()->remap.plan(binding,"B"),"must not displace second PCM event");
        refuse(()->remap.plan(binding,"A"),"same button is not an edit");
        remap.add(remap.plan(binding,"UP"));
        remap.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        expected=original.clone();expected[at+2]=64;
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "PCM remap changes only the button byte");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().editorRows().stream()
                .anyMatch(line->line.event==0&&line.buttonBinding()&&"UP".equals(line.original)),
                "PCM remap still inspects after BPS replay");
        byte[] chain=original.clone();
        chain[at+GbaRomExporter.EVENT_DATA_SIZE+2]=1;
        Files.write(base,chain);
        require(StudioRomTerrain.open(base.toFile()).inspectDialogues().editorRows().stream()
                .noneMatch(line->line.buttonBinding()),"preserve shared-button sequence");
        Files.delete(base);Files.delete(patch);Files.delete(output);
        System.out.println("STUDIO_AUTHORED_SAMPLE_RATE_DURATION_EXACT_BPS_WAVEFORM_AND_GUARDS_OK");
        System.out.println("STUDIO_AUTHORED_SAMPLE_BUTTON_EXACT_BPS_AND_CONFLICT_GUARDS_OK");
    }
    private static void scriptRemoval(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Retirar decoración");
        var scene=project.getStartScene();
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,24,80));
        var left=GameObject.create(GameObject.Kind.DECORATION,72,40);
        left.setWidth(8);left.setHeight(8);left.setColor("#FF00FF");left.setSpritePixels("c".repeat(64));
        scene.getObjects().add(left);
        var right=GameObject.create(GameObject.Kind.DECORATION,104,48);
        right.setWidth(8);right.setHeight(8);right.setColor("#FF00FF");right.setSpritePixels("c".repeat(64));
        scene.getObjects().add(right);
        if(!nativeWitness)scene.getObjects().add(GameObject.create(GameObject.Kind.ITEM,152,72));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\nremove "+left.getId()+"\nadd estado 3"));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("remove-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==3,"removal and surrounding script steps verified");
        var line=rows.get(1);var draft=source.draft();
        require(line.removalTarget()&&!line.numeric()&&line.original.equals("2")&&line.moveObjects.size()==2,
                "both decoration templates offered without hero or item");
        for(String bad:new String[]{"0","1","2","4","255","65536","3,4"})
            refuse(()->draft.plan(line,bad),"noncandidate or unchanged decoration rejected");
        draft.add(draft.plan(line,"3"));
        require(draft.editorLabel(line).contains("Retirar decoración")&&draft.editorLabel(line).contains("104, 48"),"draft labels the selected decoration");
        draft.add(draft.plan(rows.get(0),"9"));
        draft.undo();
        require(draft.text(line).equals("3")&&draft.text(rows.get(0)).equals("8"),"undo is independent");
        var patch=work.resolve("remove.bps");var patched=work.resolve("remove-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16;
        byte[] expected=original.clone();expected[start+9]=2;
        require(Arrays.equals(expected,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "exactly one template byte changed in copy only");
        require(StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines().stream()
                .anyMatch(row->row.removalTarget()&&row.original.equals("3")),"patched selection reopens");
        var guard=work.resolve("remove-guard.gba");
        for(int relative:new int[]{9,10,14,16,24}){
            byte[] bad=original.clone();
            bad[start+relative]=(byte)(relative==9?0:99);
            Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(row->row.scriptOperand!=null),
                    "nondecoration, noncanonical attributes, unknown neighbor or opaque suffix refuse editing");
        }
        Files.delete(guard);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_REMOVE_DECORATION_EXACT_TARGET_AND_GUARDS_OK");
    }

    private static void scriptMoveTarget(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Objeto que se mueve");
        var scene=project.getStartScene();
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,24,80));
        var left=GameObject.create(GameObject.Kind.DECORATION,72,40);
        left.setWidth(8);left.setHeight(8);left.setColor("#FF00FF");left.setSpritePixels("c".repeat(64));
        scene.getObjects().add(left);
        var right=GameObject.create(GameObject.Kind.DECORATION,104,48);
        right.setWidth(8);right.setHeight(8);right.setColor("#FF00FF");right.setSpritePixels("c".repeat(64));
        scene.getObjects().add(right);
        if(!nativeWitness)scene.getObjects().add(GameObject.create(GameObject.Kind.ITEM,152,72));
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\nmove "+left.getId()+" -8 4\nadd estado 3"));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("move-target-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==4,"target, vector and surrounding script steps verified");
        var line=rows.get(1);var draft=source.draft();
        require(line.scriptMoveTarget()&&!line.numeric()&&line.original.equals("2")&&line.moveObjects.size()==2,
                "both decoration templates offered without hero or item");
        for(String bad:new String[]{"0","1","2","4","255","65536","3,4"})
            refuse(()->draft.plan(line,bad),"noncandidate or unchanged decoration rejected");
        draft.add(draft.plan(line,"3"));
        require(draft.editorLabel(line).contains("Objeto que se mueve")&&draft.editorLabel(line).contains("104, 48"),"draft labels the selected decoration");
        draft.add(draft.plan(rows.get(0),"9"));
        draft.undo();
        require(draft.text(line).equals("3")&&draft.text(rows.get(0)).equals("8"),"undo is independent");
        var vector=rows.get(2);
        require(vector.movement!=null&&vector.original.equals("-8,4"),"target retains the signed vector");
        refuse(()->draft.planMovement(line,"3","128,-32"),"signed vector bound retained by grouped review");
        draft.applyMovement(draft.planMovement(vector,"3","16,-32"));
        var pair=work.resolve("both.bps");
        var paired=work.resolve("both.gba");
        draft.snapshot().export(pair.toFile());
        BpsPatch.apply(base.toFile(),pair.toFile(),paired.toFile());
        draft.undo();
        var patch=work.resolve("move-target.bps");var patched=work.resolve("move-target-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16;
        byte[] expected=original.clone();expected[start+9]=2;
        require(Arrays.equals(expected,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "exactly one template byte changed in copy only");
        require(StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines().stream()
                .anyMatch(row->row.scriptMoveTarget()&&row.original.equals("3")),"patched selection reopens");
        expected[start+14]=16;expected[start+15]=(byte)-32;
        require(Arrays.equals(expected,Files.readAllBytes(paired)),"target and vector patches compose in one BPS");
        if(nativeWitness)Files.move(paired,work.resolve("move-target-grouped.gba"));
        else Files.delete(paired);
        Files.delete(pair);
        var guard=work.resolve("move-target-guard.gba");
        for(int relative:new int[]{9,10,16,24}){
            byte[] bad=original.clone();
            bad[start+relative]=(byte)(relative==9?0:99);
            Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(row->row.scriptOperand!=null),
                    "hero template, noncanonical attributes, unknown neighbor or opaque suffix refuse editing");
        }
        Files.delete(guard);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_MOVE_EXACT_TARGET_AND_GUARDS_OK");
    }

    private static void scriptAbsoluteTarget(Path work,boolean nativeWitness,boolean spawn)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Objeto que se mueve");
        var scene=project.getStartScene();
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,24,80));
        var left=GameObject.create(GameObject.Kind.DECORATION,72,40);
        left.setWidth(8);left.setHeight(8);left.setColor("#FF00FF");left.setSpritePixels("c".repeat(64));
        scene.getObjects().add(left);
        var right=GameObject.create(GameObject.Kind.DECORATION,104,48);
        right.setWidth(8);right.setHeight(8);right.setColor("#00FFFF");right.setSpritePixels("c".repeat(64));
        scene.getObjects().add(right);
        if(!nativeWitness){
            scene.getObjects().add(GameObject.create(GameObject.Kind.ITEM,152,72));
            var taller=GameObject.create(GameObject.Kind.DECORATION,152,72);
            taller.setHeight(16);taller.setWidth(8);
            scene.getObjects().add(taller);
        }
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\n"+(spawn?"spawn ":"setpos ")+left.getId()+" 164 48\nadd estado 3"));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("absolute-target-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==4,"target, coordinates and surrounding script steps verified");
        var line=rows.get(1);var draft=source.draft();
        require(line.scriptMoveTarget()&&!line.numeric()&&line.original.equals("2")&&line.moveObjects.size()==2,
                "both decoration templates offered without hero, item or taller template");
        for(String bad:new String[]{"0","1","2","4","5","255","65536","3,4"})
            refuse(()->draft.plan(line,bad),"noncandidate or unchanged decoration rejected");
        var position=rows.get(2);
        require(draft.movementPartner(line)==position&&draft.movementPartner(position)==line
                &&draft.movementPartner(rows.get(0))==null,"only matching movement instruction is grouped");
        var atomic=draft.planMovement(position,"3","176, 52");
        refuse(()->source.draft().applyMovement(atomic),"foreign reviewed draft blocked");
        refuse(()->draft.planMovement(line,"4","176,52"),"incompatible object blocked");
        refuse(()->draft.planMovement(line,"3","-1,52"),"invalid position blocked");
        var atomicPatch=work.resolve("atomic.bps");var atomicOutput=work.resolve("atomic.gba");
        draft.applyMovement(atomic);
        draft.snapshot().export(atomicPatch.toFile());
        BpsPatch.apply(base.toFile(),atomicPatch.toFile(),atomicOutput.toFile());
        int atomicAt=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16;
        byte[] atomicExpected=original.clone();atomicExpected[atomicAt+9]=2;
        atomicExpected[atomicAt+10]=52;atomicExpected[atomicAt+12]=(byte)176;
        atomicExpected[atomicAt+14]=52;atomicExpected[atomicAt+15]=(byte)176;
        require(Arrays.equals(atomicExpected,Files.readAllBytes(atomicOutput)),"atomic patch changes exactly the target and position");
        Files.delete(atomicPatch);
        if(nativeWitness)Files.move(atomicOutput,work.resolve("absolute-target-grouped.gba"));
        else Files.delete(atomicOutput);
        draft.undo();
        require(draft.text(line).equals("2")&&draft.text(position).equals("164,48"),"one undo restores both values");
        draft.add(draft.plan(position,"175,52"));
        refuse(()->draft.applyMovement(atomic),"stale review cannot overwrite either value");
        require(draft.text(line).equals("2")&&draft.text(position).equals("175,52"),"stale refusal changes neither row");
        draft.undo();
        System.out.println("STUDIO_AUTHORED_MOVEMENT_TARGET_AND_POSITION_ATOMIC_OK");
        draft.add(draft.plan(line,"3"));
        require(draft.editorLabel(line).contains(spawn?"Objeto que se copia":"Objeto que se recoloca")&&draft.editorLabel(line).contains("104, 48"),"draft labels the selected decoration");
        draft.add(draft.plan(rows.get(0),"9"));
        draft.undo();
        require(draft.text(line).equals("3")&&draft.text(rows.get(0)).equals("8"),"undo is independent");
        var vector=rows.get(2);
        require(vector.movement!=null&&vector.original.equals("164,48"),"target retains both coordinates");
        draft.add(draft.plan(vector,"176,52"));
        var pair=work.resolve("both.bps");
        var paired=work.resolve("both.gba");
        draft.snapshot().export(pair.toFile());
        BpsPatch.apply(base.toFile(),pair.toFile(),paired.toFile());
        draft.undo();
        var patch=work.resolve("absolute-target.bps");var patched=work.resolve("absolute-target-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16;
        byte[] expected=original.clone();expected[start+9]=2;
        require(Arrays.equals(expected,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "exactly one template byte changed in copy only");
        require(StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines().stream()
                .anyMatch(row->row.scriptMoveTarget()&&row.original.equals("3")),"patched selection reopens");
        expected[start+10]=52;expected[start+12]=(byte)176;expected[start+14]=52;expected[start+15]=(byte)176;
        require(Arrays.equals(expected,Files.readAllBytes(paired)),"target and coordinate patches compose in one BPS");
        Files.delete(pair);Files.delete(paired);
        var guard=work.resolve("absolute-target-guard.gba");
        for(int relative:new int[]{9,10,16,24}){
            byte[] bad=original.clone();
            bad[start+relative]=(byte)(relative==9?0:99);
            Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(row->row.scriptOperand!=null),
                    "hero template, noncanonical attributes, unknown neighbor or opaque suffix refuse editing");
        }
        Files.delete(guard);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_ABSOLUTE_EXACT_TARGET_AND_GUARDS_OK");
    }

    private static void scriptAbsolutePosition(Path work,boolean nativeWitness,boolean wide,boolean spawn)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Posición de script");
        var scene=project.getStartScene();
        if(wide)scene.setMapSize(80,80);
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,24,80));
        var prop=GameObject.create(GameObject.Kind.DECORATION,72,40);
        prop.setWidth(8);prop.setHeight(8);prop.setColor("#FF00FF");prop.setSpritePixels("c".repeat(64));
        scene.getObjects().add(prop);
        int x0=wide?320:64,y0=wide?280:44,x1=wide?527:88,y1=wide?535:8;
        var script=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\n"+(spawn?"spawn":"setpos")+" "+prop.getId()+" "+x0+" "+y0+"\nadd estado 3");
        script.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(script);
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("move-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==3&&rows.get(1).movement!=null&&rows.get(1).scriptOperand.absolutePosition()
                &&rows.get(1).scriptOperand.spawnPosition()==spawn
                &&rows.get(1).original.equals(x0+","+y0),"canonical absolute world coordinates and adjacent operands appear");
        var line=rows.get(1);var draft=source.draft();
        int maxX=line.movement.maxX(),maxY=line.movement.maxY();
        for(String bad:new String[]{"-1,0","0,-1",(maxX+1)+",0","0,"+(maxY+1),line.original,"1,2,3"})
            refuse(()->draft.plan(line,bad),"invalid or unchanged positions are rejected");
        require(draft.plan(line,maxX+","+maxY).replacement.equals(maxX+","+maxY),"last point with whole prop inside");
        if(wide)require(draft.plan(line,"0,0").replacement.equals("0,0"),"origin is a valid canonical position");
        draft.add(draft.plan(line,x1+","+y1));
        draft.add(draft.plan(rows.get(0),"9"));
        var paired=draft.snapshot();
        draft.undo();
        require(draft.text(rows.get(0)).equals("8")&&draft.text(line).equals(x1+","+y1),"undo neighbor preserves position");
        var patch=work.resolve("move.bps");var patched=work.resolve("move-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+18;
        int at=start+8;
        byte[] exact=original.clone();
        exact[at+2]=(byte)y1;exact[at+3]=(byte)(y1>>>8);
        exact[at+4]=(byte)x1;exact[at+5]=(byte)(x1>>>8);
        exact[at+6]=(byte)y1;exact[at+7]=(byte)x1;
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "full and compact coordinates agree; other fields and base remain exact");
        var replay=StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines();
        require(replay.stream().anyMatch(row->row.scriptOperand!=null&&row.scriptOperand.absolutePosition()
                &&row.scriptOperand.spawnPosition()==spawn&&row.original.equals(x1+","+y1)),"patched position reopens with no coordinate truncation");
        var pair=work.resolve("both.bps");var both=work.resolve("both.gba");
        paired.export(pair.toFile());BpsPatch.apply(base.toFile(),pair.toFile(),both.toFile());
        exact[start+6]=9;
        require(Arrays.equals(exact,Files.readAllBytes(both)),"position and adjacent arithmetic compose");
        var guard=work.resolve("guard.gba");
        for(int offset:new int[]{at+1,at+4,at+6,at+8}){
            byte[] bad=original.clone();bad[offset]=(byte)(offset==at+1?0:99);Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"hero, conflicting coordinates or unknown neighbor refuses script");
        }
        for(var file:java.util.List.of(guard,pair,both))Files.delete(file);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_"+(spawn?"SPAWN":"SETPOS")+"_EXACT_DUAL_COORDINATES_AND_GUARDS_OK "+(wide?"wide":"normal"));
    }

    private static void scriptMoveVector(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Movimiento de script");
        var scene=project.getStartScene();
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,24,80));
        var prop=GameObject.create(GameObject.Kind.DECORATION,72,40);
        prop.setWidth(8);prop.setHeight(8);prop.setColor("#FF00FF");prop.setSpritePixels("c".repeat(64));
        scene.getObjects().add(prop);
        var script=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\nmove "+prop.getId()+" -8 4\nadd estado 3");
        script.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(script);
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("move-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==3&&rows.get(1).movement!=null&&rows.get(1).scriptOperand.relativeMovement()
                &&rows.get(1).original.equals("-8,4"),"packed signed script vector and adjacent operands appear");
        var line=rows.get(1);var draft=source.draft();
        for(String bad:new String[]{"-129,0","0,-129","128,0","0,128","-8,04","1,2,3","3"})
            refuse(()->draft.plan(line,bad),"bad signed axes and no-op are rejected");
        require(draft.plan(line,"-128,127").replacement.equals("-128,127"),"both signed endpoints are accepted");
        draft.add(draft.plan(line,"16,-32"));
        draft.add(draft.plan(rows.get(0),"9"));
        var paired=draft.snapshot();
        draft.undo();
        require(draft.text(line).equals("16,-32")&&draft.text(rows.get(0)).equals("8"),"undo adjacent row keeps movement");
        var patch=work.resolve("move.bps");var patched=work.resolve("move-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+18;
        byte[] exact=original.clone();exact[start+14]=16;exact[start+15]=(byte)-32;
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "only two signed axis bytes change, preserving object, trigger, condition, neighbors and ROM base");
        var replay=StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines();
        require(replay.stream().anyMatch(row->row.scriptOperand!=null&&row.scriptOperand.relativeMovement()
                &&row.original.equals("16,-32")),"patched vector reopens");
        var pair=work.resolve("both.bps");var both=work.resolve("both.gba");
        paired.export(pair.toFile());BpsPatch.apply(base.toFile(),pair.toFile(),both.toFile());
        exact[start+6]=9;
        require(Arrays.equals(exact,Files.readAllBytes(both)),"packed vector and adjacent arithmetic compose");
        var guard=work.resolve("guard.gba");
        for(int at:new int[]{start+9,start+10,start+16,start+24}){
            byte[] bad=original.clone();bad[at]=(byte)(at==start+9?255:99);Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"bad target, reserved bytes or unknown suffix refuses entire script");
        }
        byte[] playerTarget=original.clone();
        playerTarget[start+9]=0;Files.write(guard,playerTarget);
        require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                .noneMatch(row->row.event==0&&row.scriptOperand!=null),"the player target remains outside this editor");
        for(var file:java.util.List.of(guard,pair,both))Files.delete(file);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_MOVE_PACKED_SIGNED_VECTOR_EXACT_BPS_AND_GUARDS_OK");
    }

    private static void scriptSceneDestination(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Destino propio");
        var scene=project.getStartScene();
        var oldScene=new GameScene("old","Original","#FF0000");
        var newScene=new GameScene("new","Alternativa","#00FF00");
        var noHero=new GameScene("empty","No utilizable","#0000FF");
        var blocked=new GameScene("blocked","Bloqueada","#000000");
        project.getScenes().addAll(java.util.List.of(oldScene,newScene,noHero,blocked));
        for(var target:java.util.List.of(oldScene,newScene,blocked))
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        var solid=GameTile.create("Muro");solid.setSolid(true);project.getTiles().add(solid);
        blocked.setTileAt(4,4,1);
        var script=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\nscene old\nset estado 11");
        script.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(script);
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("jump-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==3&&rows.get(1).sceneJump()&&rows.get(1).scriptOperand.sceneDestination()
                &&rows.get(1).original.equals("2"),"canonical script scene target and adjacent operands appear");
        var line=rows.get(1);var draft=source.draft();
        require(draft.sceneChoices(line).equals(java.util.List.of(2,3)),"original and only one viable alternative");
        for(String bad:new String[]{"0","1","2","4","5","6","3x","-3"})
            refuse(()->draft.plan(line,bad),"refuse unchanged, same-scene, malformed and nonviable destinations");
        draft.add(draft.plan(line,"3"));
        draft.add(draft.plan(rows.get(0),"9"));
        var paired=draft.snapshot();
        draft.undo();
        require(draft.sceneChoices(line).equals(java.util.List.of(2,3))&&draft.text(line).equals("3")
                &&draft.text(rows.get(0)).equals("8"),"undo adjacent arithmetic preserves scene choice");
        var patch=work.resolve("jump.bps");var patched=work.resolve("jump-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+18;
        byte[] exact=original.clone();exact[start+9]=2;
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "one destination byte changes, preserving trigger, condition, opcodes and base");
        var replay=StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines();
        require(replay.stream().anyMatch(row->row.sceneJump()&&row.scriptOperand!=null&&row.original.equals("3")),
                "patched destination reopens");
        var pair=work.resolve("both.bps");var both=work.resolve("both.gba");
        paired.export(pair.toFile());BpsPatch.apply(base.toFile(),pair.toFile(),both.toFile());
        exact[start+6]=9;
        require(Arrays.equals(exact,Files.readAllBytes(both)),"adjacent arithmetic and destination combine");
        var guard=work.resolve("guard.gba");
        for(int target:new int[]{0,3,4,255}){
            byte[] bad=original.clone();bad[start+9]=(byte)target;Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"bad original destination refuses entire script");
        }
        for(int at:new int[]{start+10,start+14,start+16,start+24}){
            byte[] bad=original.clone();bad[at]=99;Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"reserved bytes, opaque instructions or footer refuse script");
        }
        for(var file:java.util.List.of(guard,pair,both))Files.delete(file);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_SCENE_TARGET_EXACT_ONE_BYTE_BPS_AND_GUARDS_OK");
    }

    private static void scriptGiveAmount(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Entregas propias");
        var scene=project.getStartScene();
        var grant=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"A","",
                "give POCION 2\nset puntos 11\ngive BOLSA 3");
        grant.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(grant);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.OPEN_INVENTORY,"B","",""));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("item-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null&&row.scriptOperand.item()!=null).toList();
        require(rows.size()==2&&rows.get(0).scriptOperand.item().equals("POCION")&&rows.get(0).original.equals("2")
                &&rows.get(1).scriptOperand.item().equals("BOLSA")&&rows.get(1).original.equals("3"),
                "script item names are associated with instructions in order");
        var draft=source.draft();var line=rows.get(0);
        for(String bad:new String[]{"-1","0","32768","02","7.1"})
            refuse(()->draft.plan(line,bad),"reject bad or unchanged script quantities");
        require(draft.plan(line,"32767").replacement.equals("32767"),"accept positive signed-16 bound");
        draft.add(draft.plan(line,"7"));
        draft.add(draft.plan(rows.get(1),"32767"));
        var paired=draft.snapshot();
        draft.undo();
        require(draft.count()==1&&draft.text(line).equals("7")&&draft.text(rows.get(1)).equals("3"),"undo one grant");
        var patch=work.resolve("item.bps");var patched=work.resolve("item-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+18;
        int labels=start+24;
        byte[] exact=original.clone();exact[start+6]=7;
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "only requested amount changes, not its item label, key, condition, other instructions or base");
        var replay=StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines();
        require(replay.stream().anyMatch(row->row.scriptOperand!=null&&"POCION".equals(row.scriptOperand.item())
                &&row.original.equals("7")),"edited quantity reopens");
        var pair=work.resolve("both.bps");var both=work.resolve("both.gba");
        paired.export(pair.toFile());BpsPatch.apply(base.toFile(),pair.toFile(),both.toFile());
        exact[start+22]=(byte)255;exact[start+23]=127;
        require(Arrays.equals(exact,Files.readAllBytes(both)),"two named grants stay independent in one BPS");
        var guard=work.resolve("guard.gba");
        for(int i:new int[]{start+1,start+2,start+6,start+8,labels+1,labels+6,labels+7,labels+12,labels+13}){
            byte[] bad=original.clone();
            bad[i]=(byte)(i==start+6?0:i==labels+7?0:i==start+8?99:'Z');
            Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"reject malformed script or mismatched name suffix as a whole");
        }
        for(var file:java.util.List.of(guard,pair,both))Files.delete(file);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_GIVE_NAMES_ORDERED_EXACT_BPS_AND_GUARDS_OK");
    }

    private static void scriptGiveName(Path work)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Objeto de script");
        var scene=project.getStartScene();
        var give=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"A","",
                "give POCION 2\ngive BOLSA 3");
        give.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(give);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.OPEN_INVENTORY,"B","",""));
        byte[] original=new GbaRomExporter().exportProject(project), exact=original.clone();
        var base=Files.write(work.resolve("grant-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var names=source.lines().stream().filter(StudioRomDialogue.Line::scriptItemName).toList();
        require(names.size()==2&&names.get(0).original.equals("POCION")&&names.get(1).original.equals("BOLSA")
                &&!names.get(0).numeric(),"give names in instruction order are text fields");
        var name=names.get(0);
        var quantity=source.lines().stream().filter(l->l.scriptOperand!=null&&"POCION".equals(l.scriptOperand.item())).findFirst().orElseThrow();
        int start=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+18;
        byte[] label="BOCION".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        int key=0x811c9dc5;
        for(byte b:label)key=(key^(b&255))*0x01000193;
        java.nio.ByteBuffer.wrap(exact).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(start+2,key);
        System.arraycopy(label,0,exact,start+16,label.length);
        var patched=work.resolve("grant-patched.gba");var patch=work.resolve("grant.bps");
        var draft=source.draft();
        for(String bad:new String[]{"A".repeat(64),"BOC!ON","poción","      "})
            refuse(()->draft.plan(name,bad),"wrong size, invalid or equivalent canonical label");
        draft.add(draft.plan(name,"boción"));
        require(draft.scriptGrantItem(quantity).equals("BOCION")&&draft.editorLabel(quantity).contains("Entregar BOCION"),"quantity editor reflects pending retarget");
        draft.snapshot().export(patch.toFile());BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "exact fingerprint and name only; preserves quantity, terminators, next grant, condition and ROM");
        var reread=StudioRomTerrain.open(patched.toFile()).inspectDialogues().lines();
        require(reread.stream().anyMatch(l->l.scriptItemName()&&l.original.equals("BOCION"))
                &&reread.stream().anyMatch(l->l.scriptOperand!=null&&"BOCION".equals(l.scriptOperand.item())&&l.original.equals("2")),
                "name and quantity both point at the retargeted item");
        exact[start+6]=7;
        var composed=work.resolve("composed.gba");
        for(boolean nameFirst:new boolean[]{false,true}){
            var pair=source.draft();
            for(var line:nameFirst?java.util.List.of(name,quantity):java.util.List.of(quantity,name))
                pair.add(pair.plan(line,line==name?"BOCION":"7"));
            pair.snapshot().export(patch.toFile());BpsPatch.apply(base.toFile(),patch.toFile(),composed.toFile());
            require(Arrays.equals(Files.readAllBytes(composed),exact),"name and amount compose in either order");
            Files.delete(composed);
            pair.undo();
            require(pair.count()==1&&pair.text(nameFirst?quantity:name).equals(nameFirst?"2":"POCION"),"undo keeps the independent edit");
        }
        Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_SCRIPT_GIVE_RETARGET_EXACT_BPS_AND_COMPOSITION_OK");
    }

    private static void scriptGiveResize(Path work,boolean editQuantities)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Mover nombres de entrega");
        var scene=project.getStartScene();
        var grant=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"A","",
                "give POCION 2\ngive BOLSA 3");
        grant.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(grant);
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.OPEN_INVENTORY,"B","",""));
        byte[] original=new GbaRomExporter().exportProject(project), exact=original.clone();
        var base=Files.write(work.resolve("grant-resize-origin.gba"),original);
        var out=work.resolve("grant-resize-patched.gba");var patch=work.resolve("resize.bps");
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(StudioRomDialogue.Line::scriptItemName).toList();
        require(rows.size()==2,"two names are editable");
        int event=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        int code=event+18,suffix=code+16;
        var draft=source.draft();
        if(editQuantities)draft.replaceGrants(rows.get(0),java.util.List.of("ORBE","BOLSA"),java.util.List.of("3","2"));
        else draft.add(draft.plan(rows.get(0),"ORBE"));
        draft.snapshot().export(patch.toFile());BpsPatch.apply(base.toFile(),patch.toFile(),out.toFile());
        expectedGrantNames(exact,event,code,suffix,"ORBE","BOLSA",false);
        if(editQuantities){
            exact[code+6]=3;
            exact[code+14]=2;
            require(Arrays.equals(exact,Files.readAllBytes(out))&&Arrays.equals(original,Files.readAllBytes(base)),
                    "combined form produces exact name and quantity bytes");
            var amounts=draft.grantQuantityFields(rows.get(0));
            require(draft.text(amounts.get(0)).equals("3")&&draft.text(amounts.get(1)).equals("2"),
                    "both current quantities visible in form");
            draft.undo();
            require(draft.count()==0&&draft.text(rows.get(0)).equals("POCION")
                    &&draft.text(amounts.get(0)).equals("2")&&draft.text(amounts.get(1)).equals("3"),
                    "one undo restores name and both quantities");
            System.out.println("STUDIO_AUTHORED_SCRIPT_GIVE_FORM_NAMES_AND_AMOUNTS_EXACT_BPS_OK");
            return;
        }
        require(Arrays.equals(exact,Files.readAllBytes(out))&&Arrays.equals(original,Files.readAllBytes(base)),
                "shrink shifts only the valid names and updates only the edited key");
        var reread=StudioRomTerrain.open(out.toFile()).inspectDialogues();
        require(reread.lines().stream().filter(StudioRomDialogue.Line::scriptItemName).map(l->l.original).toList()
                .equals(java.util.List.of("ORBE","BOLSA")),"reopens shifted sibling by its original key");
        var reordered=work.resolve("order.gba");
        for(boolean first:new boolean[]{true,false}){
            var multi=source.draft();
            for(int i:first?new int[]{0,1}:new int[]{1,0})
                multi.add(multi.plan(rows.get(i),i==0?"POCIONES AZULES":"SOL"));
            multi.snapshot().export(patch.toFile());BpsPatch.apply(base.toFile(),patch.toFile(),reordered.toFile());
            expectedGrantNames(exact,event,code,suffix,"POCIONES AZULES","SOL",true);
            require(Arrays.equals(exact,Files.readAllBytes(reordered)),"grow and shrink are independent of edit order");
            Files.delete(reordered);
        }
        grant.setText("add puntos 0\n".repeat(124)+"give POCION 2\ngive BOLSA 3");
        var tight=Files.write(work.resolve("tight.gba"),new GbaRomExporter().exportProject(project));
        var tightDialogues=StudioRomTerrain.open(tight.toFile()).inspectDialogues();
        var tightRows=tightDialogues.lines().stream().filter(StudioRomDialogue.Line::scriptItemName).toList();
        require(tightRows.size()==2,"exact-capacity check has two active rows");
        var capped=tightDialogues.draft();
        require(capped.limit(tightRows.get(0))==7&&capped.limit(tightRows.get(1))==6,"uses only unused bytes after terminators");
        var stale=capped.plan(tightRows.get(1),"BOLSAS");
        capped.add(capped.plan(tightRows.get(0),"POCIMOS"));
        refuse(()->capped.add(stale),"reject stale plan after another name uses the last byte");
        capped.add(capped.plan(tightRows.get(0),"PEZ"));
        capped.add(capped.plan(tightRows.get(1),"BOLSAS"));
        capped.add(capped.plan(tightRows.get(1),"BOLSONES"));
        refuse(()->capped.restore(tightRows.get(0)),"restoration cannot exceed shared suffix capacity");
        capped.undo();
        require(capped.text(tightRows.get(1)).equals("BOLSAS"),"undo recovers last valid layout");
        Files.delete(tight);Files.delete(patch);
        System.out.println("STUDIO_AUTHORED_SCRIPT_GIVE_RESIZE_SUFFIX_EXACT_BPS_AND_BUDGET_OK");
    }

    private static void scriptGiveGroup(Path work)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Editar entregas juntas");
        var grant=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"A","",
                "add puntos 0\n".repeat(124)+"give POCION 2\ngive BOLSA 3");
        grant.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        project.getStartScene().getEvents().add(grant);
        var tight=Files.write(work.resolve("tight.gba"),new GbaRomExporter().exportProject(project));
        var tightDialogues=StudioRomTerrain.open(tight.toFile()).inspectDialogues();
        var tightRows=tightDialogues.lines().stream().filter(StudioRomDialogue.Line::scriptItemName).toList();
        require(tightRows.size()==2,"group has two verified names");
        int event=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        int code=event+18;
        var grouped=tightDialogues.draft();
        var amount=tightDialogues.lines().stream().filter(l->l.scriptOperand!=null&&l.scriptOperand.item()!=null).findFirst().orElseThrow();
        grouped.add(grouped.plan(amount,"9"));
        refuse(()->grouped.plan(tightRows.get(0),"POCIONES"),"the first edit alone cannot fit");
        refuse(()->grouped.replaceGrantNames(tightRows.get(1),java.util.List.of("POCIONES","BOLSONES")),
                "reject oversized grouped script");
        require(grouped.count()==1&&grouped.text(tightRows.get(0)).equals("POCION"),"rejected group leaves draft unchanged");
        refuse(()->grouped.replaceGrants(tightRows.get(0),java.util.List.of("POCIONES","PEZ"),java.util.List.of("4","0")),
                "invalid later amount rejects complete name and amount transaction");
        require(grouped.count()==1&&grouped.text(tightRows.get(0)).equals("POCION")&&grouped.text(amount).equals("9"),
                "amount failure cannot partially write either name or quantity");
        grouped.replaceGrantNames(tightRows.get(1),java.util.List.of("POCIONES","PEZ"));
        var groupedPatch=work.resolve("grouped.bps");var groupedRom=work.resolve("grouped.gba");
        grouped.snapshot().export(groupedPatch.toFile());
        BpsPatch.apply(tight.toFile(),groupedPatch.toFile(),groupedRom.toFile());
        byte[] tightBytes=Files.readAllBytes(tight), groupExpected=tightBytes.clone();
        int firstGive=code+124*8;
        expectedGrantNames(groupExpected,event,firstGive,firstGive+16,"POCIONES","PEZ",true);
        groupExpected[firstGive+6]=9;
        require(Arrays.equals(groupExpected,Files.readAllBytes(groupedRom)),
                "group BPS only changes exact suffix, two keys, and separately edited count");
        grouped.replaceGrantNames(tightRows.get(0),java.util.List.of("POCION","BOLSA"));
        require(grouped.count()==1&&grouped.text(amount).equals("9"),"restore original names together without touching amount");
        grouped.undo();
        require(grouped.count()==3&&grouped.text(tightRows.get(0)).equals("POCIONES")
                &&grouped.text(tightRows.get(1)).equals("PEZ"),"undo whole restoration");
        grouped.undo();
        require(grouped.count()==1&&grouped.text(tightRows.get(0)).equals("POCION")
                &&grouped.text(tightRows.get(1)).equals("BOLSA"),"undo both names in one step");
        require(Arrays.equals(tightBytes,Files.readAllBytes(tight)),"group never modifies original ROM");
        Files.delete(groupedPatch);Files.delete(groupedRom);
        Files.delete(tight);
        System.out.println("STUDIO_AUTHORED_SCRIPT_GIVE_GROUP_BUDGET_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void expectedGrantNames(byte[] expected,int event,int code,int suffix,String first,String second,boolean both){
        var words=java.nio.ByteBuffer.wrap(expected).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        java.util.Arrays.fill(expected,suffix,event+GbaRomExporter.EVENT_DATA_SIZE,(byte)0);
        int offset=suffix;
        String[] labels={first,second};
        for(int i=0;i<labels.length;i++){
            byte[] label=labels[i].getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            int key=0x811c9dc5;
            for(byte value:label)key=(key^(value&255))*0x01000193;
            if(i==0||both)words.putInt(code+8*i+2,key);
            System.arraycopy(label,0,expected,offset,label.length);offset+=label.length+1;
        }
    }

    private static void scriptFlagToggle(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Alternancia de script");
        var scene=project.getStartScene();
        var script=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "flag puerta on\nadd contador 1");
        scene.getEvents().add(script);
        for(int i=0;i<2;i++){
            var target=new GameScene("toggle-"+i,"Resultado",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(i==0?GameEvent.Condition.FLAG_FALSE:GameEvent.Condition.FLAG_TRUE,"puerta",0);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("flag-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(row->row.scriptOperand!=null).toList();
        require(rows.size()==2,"flag and adjacent arithmetic available");
        var line=rows.get(0);var draft=source.draft();
        var on=StudioRomDialogue.ScriptFlagMode.ON;var toggle=StudioRomDialogue.ScriptFlagMode.TOGGLE;
        var off=StudioRomDialogue.ScriptFlagMode.OFF;
        require(line.originalScriptFlagMode()==on&&draft.scriptFlagMode(line)==on,"original is ON");
        refuse(()->draft.planScriptFlag(line,on),"no-op is refused");
        refuse(()->draft.planScriptFlag(rows.get(1),toggle),"cannot toggle an arithmetic row");
        refuse(()->draft.plan(line,"2"),"numeric API does not disguise a toggle as value 2");
        draft.add(draft.planScriptFlag(line,toggle));
        require(draft.scriptFlagMode(line)==toggle&&draft.editorLabel(line).contains("Alternar"),"typed toggle in draft");
        var frozen=draft.snapshot();
        draft.add(draft.planScriptFlag(line,off));draft.undo();
        require(draft.scriptFlagMode(line)==toggle,"undo to toggle");
        draft.restore(line);
        require(draft.scriptFlagMode(line)==on,"restore original on");
        var patch=work.resolve("flag.bps");var patched=work.resolve("flag-patched.gba");
        frozen.export(patch.toFile());BpsPatch.apply(base.toFile(),patch.toFile(),patched.toFile());
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16;
        byte[] exact=original.clone();exact[at]=(byte)GameScriptCompiler.Op.TOGGLE.id;exact[at+6]=0;
        require(Arrays.equals(exact,Files.readAllBytes(patched))&&Arrays.equals(original,Files.readAllBytes(base)),
                "toggle changes only opcode and low operand, preserving flag key and other fields");
        var replay=StudioRomTerrain.open(patched.toFile()).inspectDialogues();
        var current=replay.lines().stream().filter(row->row.originalScriptFlagMode()==toggle).findFirst().orElseThrow();
        var back=replay.draft();
        back.add(back.plan(current,"1"));
        var reverse=work.resolve("reverse.bps");var reversed=work.resolve("reverse.gba");
        back.snapshot().export(reverse.toFile());BpsPatch.apply(patched.toFile(),reverse.toFile(),reversed.toFile());
        require(Arrays.equals(original,Files.readAllBytes(reversed)),"explicit ON reverses toggle byte for byte");
        var guard=work.resolve("guard.gba");
        for(int offset:new int[]{at+1,at+6,at+7,at+8}){
            byte[] bad=exact.clone();bad[offset]=(byte)(offset==at+8?99:1);Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"noncanonical toggle/adjacent opcode refuses whole script");
        }
        for(var file:java.util.List.of(guard,reverse,reversed))Files.delete(file);
        if(!nativeWitness)for(var file:java.util.List.of(base,patch,patched))Files.delete(file);
        System.out.println("STUDIO_AUTHORED_SCRIPT_TOGGLE_EXACT_OP_AND_OPERAND_BPS_OK");
    }

    private static void scriptFlagState(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Bandera propia");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "flag estado off\nmul estado 6\nsub estado 3"));
        for(int i=0;i<2;i++){
            var target=new GameScene("flag-branch-"+i,"Resultado",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("branch-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(line->line.scriptOperand!=null&&line.event==0).toList();
        require(rows.size()==3,"boolean flag and adjacent arithmetic are recognized");
        var line=rows.get(0);
        var draft=source.draft();
        require(line.scriptOperand.flagState()&&line.original.equals("0")&&line.scriptMode()==null,"typed flag is not an arithmetic mode");
        require(draft.editorLabel(line).contains("Apagada"),"shows current flag state");
        for(String bad:new String[]{"-1","2","32768","00","on"})
            refuse(()->draft.plan(line,bad),"reject invalid or unchanged flags");
        draft.add(draft.plan(line,"1"));
        require(draft.editorLabel(line).contains("Encendida"),"shows draft state");
        var first=draft.snapshot();
        draft.restore(line);
        require(draft.count()==0&&draft.text(line).equals("0"),"restoring clears the change");
        draft.undo();
        require(draft.count()==1&&draft.text(line).equals("1"),"undo restores requested flag state");
        var patch=work.resolve("branch.bps");var output=work.resolve("branch-patched.gba");
        first.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16;
        byte[] exact=original.clone();exact[at+6]=1;
        require(Arrays.equals(exact,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "only the flag operand changes; all other data and the source remain exact");
        var on=StudioRomTerrain.open(output.toFile()).inspectDialogues();
        var reopened=on.lines().stream().filter(row->row.scriptOperand!=null&&row.scriptOperand.flagState()).findFirst().orElseThrow();
        require(reopened.original.equals("1"),"patched flag reopens");
        var back=on.draft();back.add(back.plan(reopened,"0"));
        var reverse=work.resolve("reverse.bps");var reversed=work.resolve("reversed.gba");
        back.snapshot().export(reverse.toFile());BpsPatch.apply(output.toFile(),reverse.toFile(),reversed.toFile());
        require(Arrays.equals(original,Files.readAllBytes(reversed)),"reverse patch recreates base exactly");
        var guard=work.resolve("guard.gba");
        for(int i:new int[]{at+1,at+2,at+6,at+7,at+8}){
            byte[] bad=original.clone();
            if(i==at+2)Arrays.fill(bad,at+2,at+6,(byte)0);
            else bad[i]=(byte)(i==at+6?2:i==at+8?99:1);
            Files.write(guard,bad);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream()
                    .noneMatch(row->row.event==0&&row.scriptOperand!=null),"noncanonical script is not partially editable");
        }
        Files.delete(guard);
        if(!nativeWitness){Files.delete(base);Files.delete(patch);Files.delete(output);Files.delete(reverse);Files.delete(reversed);}
        System.out.println("STUDIO_AUTHORED_SCRIPT_FLAG_BOTH_STATES_ONE_BYTE_BPS_AND_GUARDS_OK");
    }
    private static void scriptOperands(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Operandos propios");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SET_VARIABLE,"","0","","llave"));
        var script=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado 8\nadd estado -11\nsub estado 0\nmul estado 1\ndiv estado 1");
        script.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        scene.getEvents().add(script);
        var branch=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"START","",
                "set extra 1\njump final\nset extra 2\nlabel final\nadd extra 0");
        scene.getEvents().add(branch);
        for(int i=0;i<2;i++){
            var target=new GameScene("script-"+i,"Resultado",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("script-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(line->line.scriptOperand!=null&&line.event==1).toList();
        require(rows.size()==5&&rows.stream().allMatch(line->line.event==1),"all scalar operations in the selected script");
        var addition=rows.get(1);
        var divisor=rows.get(4);
        var draft=source.draft();
        require(addition.scriptOperand.instruction()==2&&addition.scriptOperand.operation()==GameScriptCompiler.Op.ADD
                &&addition.original.equals("-11")&&addition.numeric()&&addition.variableMode()==null,"typed signed script value");
        for(String bad:new String[]{"0","-00","32768","-32769"})refuse(()->draft.plan(divisor,bad),"cannot divide by zero or overflow");
        refuse(()->draft.plan(addition,"-011"),"numeric no-op is refused");
        draft.add(draft.plan(addition,"-5"));
        draft.add(draft.plan(divisor,"-32768"));
        draft.undo();
        require(draft.text(divisor).equals("1")&&draft.text(addition).equals("-5"),"undo targets one operand");
        var patch=work.resolve("script.bps");var output=work.resolve("script-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET
                +GbaRomExporter.EVENT_DATA_SIZE;
        int payload=row+18;
        byte[] exact=original.clone();
        exact[payload+8+6]=(byte)-5;
        require(Arrays.equals(exact,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "one operand byte changes while condition, opcodes, keys, trigger and other instructions stay exact");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().lines().stream().anyMatch(
                line->line.scriptOperand!=null&&line.scriptOperand.instruction()==2&&line.original.equals("-5")),"patched operand reopens");
        var guard=work.resolve("script-guard.gba");
        for(int offset:new int[]{row+2,row+8,payload+8,payload+1,payload+38,payload+40}){
            byte[] mutated=original.clone();mutated[offset]=(byte)(offset==payload+8?99:offset==row+2?3:offset==row+8?127:offset==payload+38?0:1);
            Files.write(guard,mutated);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(line->line.scriptOperand!=null&&line.event==1),
                    "unknown opcode, auxiliary byte, zero divisor, button, count or trailing payload hides entire script");
        }
        Files.delete(guard);
        if(!nativeWitness){Files.delete(base);Files.delete(patch);Files.delete(output);}
        System.out.println("STUDIO_AUTHORED_SCRIPT_OPERANDS_SIGNED_TYPES_GUARDS_AND_EXACT_BPS_OK");
    }
    private static void scriptArithmeticModes(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Operaciones de script");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado -6\nadd estado 3"));
        for(int i=0;i<2;i++){
            var target=new GameScene("arithmetic-"+i,"Resultado",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(work.resolve("branch-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(r->r.scriptOperand!=null&&r.scriptOperand.instruction()==2).findFirst().orElseThrow();
        var draft=source.draft();
        var modes=StudioRomDialogue.ScriptMode.values();
        require(line.scriptMode()==StudioRomDialogue.ScriptMode.ADD&&line.original.equals("3"),"typed ADD");
        refuse(()->draft.planScriptMode(line,null,"3"),"no unknown operations");
        refuse(()->draft.planScriptMode(line,modes[1],"03"),"no equivalent edits");
        refuse(()->draft.planScriptMode(line,modes[4],"-00"),"new operation cannot divide by zero");
        refuse(()->draft.planScriptMode(line,modes[0],"32768"),"no out-of-range signed operand");
        if(!nativeWitness){
            draft.add(draft.planScriptMode(line,modes[4],"-1"));
            refuse(()->draft.plan(line,"0"),"operand-only plan respects changed operation");
            draft.undo();
            require(draft.scriptMode(line)==modes[1]&&draft.text(line).equals("3"),"undo restores mode and value together");
        }
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16+8;
        var patch=work.resolve("arithmetic.bps");var output=work.resolve("branch-patched.gba");
        for(int i=0;i<(nativeWitness?1:modes.length);i++){
            String value=nativeWitness?"3":"-2";
            draft.add(draft.planScriptMode(line,modes[i],value));
            require(draft.scriptMode(line)==modes[i]&&draft.text(line).equals(value),"draft exposes selected operation and operand");
            draft.snapshot().export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
            byte[] expected=original.clone();
            expected[at]=(byte)(i+1);
            if(!nativeWitness){expected[at+6]=(byte)-2;expected[at+7]=(byte)-1;}
            require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                    "only opcode and requested operand bytes change; base is unchanged");
            var reopened=StudioRomTerrain.open(output.toFile()).inspectDialogues();
            final int index=i;
            require(reopened.lines().stream().anyMatch(r->r.scriptOperand!=null&&r.scriptOperand.instruction()==2
                    &&r.scriptMode()==modes[index]&&r.original.equals(value)),"patched operation reopens");
            if(!nativeWitness){
                Files.delete(patch);Files.delete(output);draft.restore(line);
                require(draft.scriptMode(line)==modes[1]&&draft.text(line).equals("3"),"restore original mode and operand");
            }
        }
        if(!nativeWitness)Files.delete(base);
        System.out.println("STUDIO_AUTHORED_SCRIPT_ARITHMETIC_MODES_EXACT_BPS_OK");
    }
    private static void scriptComparisons(Path work,boolean nativeWitness,boolean changeOperator)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Umbral de script");
        var scene=project.getStartScene();
        String[] symbols={"==","!=",">","<",">=","<="}, labels={"=","≠",">","<","≥","≤"};
        for(int i=0;i<(nativeWitness?1:12);i++){
            int comparison=nativeWitness?4:i%6;
            String steps=i>=6?"add estado 0\n".repeat(29):"";
            scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                    "set estado -3\nset puntos 0\nif puntos "+symbols[comparison]+" -7 jump final\n"
                            +steps+"set estado 3\nlabel final\nadd estado 0"));
        }
        for(int i=0;i<2;i++){
            var target=new GameScene("branch-"+i,"Destino",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project), exact=original.clone();
        var base=Files.write(work.resolve("branch-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(line->line.scriptOperand!=null&&line.scriptOperand.comparator()!=null&&!line.scriptOperand.jumpDestination()).toList();
        require(rows.size()==(nativeWitness?1:12),"all six packed and wide comparisons are visible");
        var draft=source.draft();
        int eventStart=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        for(int i=0;i<rows.size();i++){
            var line=rows.get(i);
            var operand=line.scriptOperand;
            require(line.event==i&&operand.instruction()==3&&operand.targetStep()==(i<6?5:34)
                    &&operand.comparator().equals(labels[nativeWitness?4:i%6])
                    &&line.signedNumber()&&line.original.equals("-7"),"typed comparator, forward target and signed threshold");
            refuse(()->draft.plan(line,"32768"),"reject overflow");
            refuse(()->draft.plan(line,"-007"),"reject equivalent numeric input");
            int instruction=eventStart+i*GbaRomExporter.EVENT_DATA_SIZE+16+2*8;
            if(changeOperator){
                require(line.comparison()==StudioRomDialogue.Comparison.AT_LEAST,"packed original comparator exposed");
                draft.add(draft.planComparison(line,StudioRomDialogue.Comparison.LESS,line.original));
                exact[instruction+1]=(byte)((original[instruction+1]&0xf8)|3);
            }else{
                draft.add(draft.plan(line,"5"));
                exact[instruction+6]=5;exact[instruction+7]=0;
            }
        }
        var patch=work.resolve("branch.bps");var output=work.resolve("branch-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        require(Arrays.equals(exact,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "exact threshold or comparison selector only: preserves key, target, trigger and other events");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().lines().stream().filter(
                line->line.scriptOperand!=null&&line.scriptOperand.comparator()!=null&&!line.scriptOperand.jumpDestination()
                        &&(changeOperator?line.comparison()==StudioRomDialogue.Comparison.LESS&&line.original.equals("-7"):line.original.equals("5"))).count()==rows.size(),
                "all patched thresholds reopen individually");
        if(!nativeWitness){
            var guard=work.resolve("branch-guard.gba");
            int shortBranch=eventStart+16+2*8, wideBranch=shortBranch+6*GbaRomExporter.EVENT_DATA_SIZE;
            // Packed comparator 6, back-edge, absent target, noncanonical wide short target,
            // wide out-of-bounds, unfamiliar preceding opcode and an empty variable fingerprint.
            int[][] bad={{0,shortBranch+1,38},{0,shortBranch+1,8},{0,shortBranch+1,40},
                    {6,wideBranch+1,31},{6,wideBranch+1,34},{0,shortBranch-8,99}};
            for(int[] mutant:bad){
                byte[] invalid=original.clone();invalid[mutant[1]]=(byte)mutant[2];Files.write(guard,invalid);
                require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(
                        line->line.event==mutant[0]&&line.scriptOperand!=null),"invalid branch hides the entire program");
            }
            byte[] empty=original.clone();Arrays.fill(empty,shortBranch+2,shortBranch+6,(byte)0);Files.write(guard,empty);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(
                    line->line.event==0&&line.scriptOperand!=null),"zero variable hides the entire program");
            Files.delete(guard);Files.delete(base);Files.delete(patch);Files.delete(output);
        }
        System.out.println(changeOperator?"STUDIO_AUTHORED_SCRIPT_COMPARATOR_SELECTOR_ONLY_EXACT_BPS_OK"
                :"STUDIO_AUTHORED_SCRIPT_COMPARISON_THRESHOLDS_PACKED_WIDE_EXACT_BPS_OK");
    }
    private static void scriptConditionalDestinations(Path work,boolean nativeWitness)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Destinos condicionales");
        var scene=project.getStartScene();
        String[] symbols={"==","!=",">","<",">=","<="};
        for(int i=0;i<(nativeWitness?1:12);i++){
            int comparison=nativeWitness?4:i%6;
            // Exercise both directions across the canonical encoding boundary (steps 32/33).
            // The native witness moves from step 33 to 32, making the skipped SET execute.
            String before="add estado 0\n".repeat(nativeWitness?28:i>=6?29:27);
            scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                    "set estado -3\nset puntos 0\nif puntos "+symbols[comparison]+" -7 jump final\n"
                            +before+"set estado 3\nlabel final\nadd estado 0\nadd estado 0"));
        }
        for(int i=0;i<2;i++){
            var target=new GameScene("conditional-target-"+i,"Destino",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project), expected=original.clone();
        var base=Files.write(work.resolve("branch-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var rows=source.lines().stream().filter(r->r.scriptOperand!=null
                &&r.scriptOperand.comparator()!=null&&r.scriptOperand.jumpDestination()).toList();
        require(rows.size()==(nativeWitness?1:12),"six comparators in both target encodings");
        var draft=source.draft();
        int eventStart=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        for(int i=0;i<rows.size();i++){
            var line=rows.get(i);
            var meta=line.scriptOperand;
            boolean packed=!nativeWitness&&i<6;
            int old=nativeWitness?33:packed?32:34, replacement=packed?33:32;
            int limit=nativeWitness?34:packed?33:35;
            require(line.event==i&&meta.instruction()==3&&meta.targetStep()==old
                    &&meta.firstDestination()==4&&meta.destinationLimit()==limit,
                    "typed bounds span the entire forward script");
            for(String illegal:new String[]{"-1","3",Integer.toString(old),Integer.toString(limit+1),"1e1"})
                refuse(()->draft.plan(line,illegal),"reject backwards, unchanged and missing targets");
            int at=eventStart+i*GbaRomExporter.EVENT_DATA_SIZE+16+2*8;
            var targetEdit=draft.plan(line,Integer.toString(replacement));
            int selector=nativeWitness?4:i%6;
            expected[at]=(byte)(packed?GameScriptCompiler.Op.JUMP_IF_EQ.id+selector:GameScriptCompiler.Op.JUMP_IF.id);
            expected[at+1]=(byte)(packed?replacement-1:((replacement-1)<<3)|selector);
            if(!nativeWitness){
                var threshold=source.lines().stream().filter(r->r.event==line.event&&r.scriptOperand!=null
                        &&r.scriptOperand.comparator()!=null&&!r.scriptOperand.jumpDestination()).findFirst().orElseThrow();
                var operations=StudioRomDialogue.Comparison.values();
                var next=operations[(i+1)%operations.length];
                require(threshold.comparison()==operations[i%operations.length]&&line.comparison()==null,
                        "changes on threshold row, not the destination row");
                refuse(()->draft.planComparison(line,next,"-8"),"destination does not own the operator");
                refuse(()->draft.planComparison(threshold,null,"-8"),"null operator");
                var edit=draft.planComparison(threshold,next,"-8");
                draft.add(edit);
                draft.restore(threshold);
                require(draft.comparison(threshold)==threshold.comparison(),"restore original comparator");
                draft.undo();
                require(draft.comparison(threshold)==next&&draft.text(threshold).equals("-8"),"undo restores both operands");
                draft.restore(threshold);
                if(i%3==0){
                    require(draft.branchDestination(threshold)==line&&draft.branchDestination(line)==null,
                            "only pair exact condition and destination row");
                    int unchanged=draft.count();
                    refuse(()->draft.planBranch(threshold,next,"-8","3"),"reject backwards without staging condition");
                    refuse(()->draft.planBranch(threshold,next,"32768",Integer.toString(replacement)),
                            "reject invalid condition without staging target");
                    var group=draft.planBranch(threshold,next,"-8",Integer.toString(replacement));
                    refuse(()->source.draft().applyBranch(group),"cannot apply another draft's branch review");
                    require(draft.count()==unchanged,"invalid preview cannot change draft");
                    draft.add(targetEdit);
                    refuse(()->draft.applyBranch(group),"new draft changes invalidate older review");
                    draft.undo();
                    draft.applyBranch(group);
                    require(draft.count()==unchanged+2&&draft.text(line).equals(Integer.toString(replacement))
                            &&draft.comparison(threshold)==next,"both changes apply in one step");
                    draft.undo();
                    require(draft.count()==unchanged&&draft.text(line).equals(line.original)
                            &&draft.comparison(threshold)==threshold.comparison(),"one undo restores both rows");
                    draft.applyBranch(draft.planBranch(threshold,next,"-8",Integer.toString(replacement)));
                    draft.applyBranch(draft.planBranch(threshold,threshold.comparison(),threshold.original,line.original));
                    require(draft.count()==unchanged,"group can restore original as one step");
                    draft.undo();
                    require(draft.count()==unchanged+2,"undo restoration restores both prior rows");
                }else if(i%2==0){draft.add(edit);draft.add(targetEdit);}
                else{draft.add(targetEdit);draft.add(edit);}
                if(!packed)expected[at+1]=(byte)((expected[at+1]&0xf8)|next.ordinal());
                else expected[at]=(byte)(GameScriptCompiler.Op.JUMP_IF_EQ.id+next.ordinal());
                expected[at+6]=(byte)-8;
            }else{
                var threshold=source.lines().stream().filter(r->r.event==line.event&&r.comparison()!=null
                        &&r.scriptOperand!=null&&!r.scriptOperand.jumpDestination()).findFirst().orElseThrow();
                // Zero satisfies both the original >= -7 and the new <= 0.
                // Changing the paired destination makes the green SET run.
                var mode=StudioRomDialogue.Comparison.AT_MOST;
                draft.applyBranch(draft.planBranch(threshold,mode,"0",Integer.toString(replacement)));
                expected[at+1]=(byte)(((replacement-1)<<3)|mode.ordinal());
                expected[at+6]=0;
                expected[at+7]=0;
            }
        }
        var patch=work.resolve("conditional-destination.bps");
        var output=work.resolve("branch-patched.gba");
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        require(Arrays.equals(expected,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "exact independent target/threshold writes and unchanged original");
        var reopened=StudioRomTerrain.open(output.toFile()).inspectDialogues().lines();
        require(reopened.stream().filter(r->r.scriptOperand!=null&&r.scriptOperand.comparator()!=null
                &&r.scriptOperand.jumpDestination()&&r.original.equals(!nativeWitness&&r.event<6?"33":"32")).count()==rows.size(),
                "patched targets reopen");
        if(!nativeWitness){
            var malformed=work.resolve("conditional-destination-malformed.gba");
            byte[] invalid=original.clone();
            int at=eventStart+16+2*8;invalid[at+1]=(byte)((invalid[at+1]&248)|6);
            Files.write(malformed,invalid);
            require(StudioRomTerrain.open(malformed.toFile()).inspectDialogues().lines().stream().noneMatch(
                    row->row.event==0&&row.scriptOperand!=null),"reserved comparator hides every row in its script");
            Files.delete(malformed);Files.delete(base);Files.delete(patch);Files.delete(output);
        }
        System.out.println("STUDIO_AUTHORED_CONDITIONAL_DESTINATIONS_CROSS_ENCODING_EXACT_BPS_OK");
    }
    private static void scriptDestination(Path work)throws Exception{
        Files.createDirectories(work);
        var project=GameProject.blank("Destino directo");
        var scene=project.getStartScene();
        scene.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.RUN_SCRIPT,"B","",
                "set estado -3\njump final\nset estado 3\nlabel final\nadd estado 0"));
        for(int i=0;i<2;i++){
            var target=new GameScene("branch-"+i,"Destino",i==0?"#FF0000":"#00FF00");
            target.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
            project.getScenes().add(target);
            var probe=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.GO_TO_SCENE,"SELECT",target.getId(),"");
            probe.setCondition(GameEvent.Condition.VARIABLE_EQUALS,"estado",i==0?-3:3);
            scene.getEvents().add(probe);
        }
        byte[] original=new GbaRomExporter().exportProject(project), exact=original.clone();
        var base=Files.write(work.resolve("branch-origin.gba"),original);
        var source=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        var line=source.lines().stream().filter(row->row.scriptOperand!=null&&row.scriptOperand.jumpDestination()).findFirst().orElseThrow();
        require(line.scriptOperand.instruction()==2&&line.original.equals("4")&&line.scriptOperand.destinationLimit()==4,
                "typed one-based step and exact instruction count");
        var draft=source.draft();
        for(String invalid:new String[]{"-1","1","2","4","5","32768","3e0"})
            refuse(()->draft.plan(line,invalid),"cannot target a previous, current, absent or unchanged step");
        int instruction=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET+16+8;
        var guard=work.resolve("direct-guard.gba");
        for(int[] mutation:new int[][]{{1,0},{1,1},{1,4},{2,1},{6,1}}){
            byte[] changed=original.clone();changed[instruction+mutation[0]]=(byte)mutation[1];
            Files.write(guard,changed);
            require(StudioRomTerrain.open(guard.toFile()).inspectDialogues().lines().stream().noneMatch(row->row.scriptOperand!=null),
                    "invalid destination or noncanonical reserved bytes hide entire script");
        }
        Files.delete(guard);
        var patch=work.resolve("branch.bps");var output=work.resolve("branch-patched.gba");
        draft.add(draft.plan(line,"3"));
        draft.snapshot().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),output.toFile());
        exact[instruction+1]=2;
        require(Arrays.equals(exact,Files.readAllBytes(output))&&Arrays.equals(original,Files.readAllBytes(base)),
                "changes one destination byte and preserves exact base");
        require(StudioRomTerrain.open(output.toFile()).inspectDialogues().lines().stream().anyMatch(
                row->row.scriptOperand!=null&&row.scriptOperand.jumpDestination()&&row.original.equals("3")),
                "patched destination reopens");
        System.out.println("STUDIO_AUTHORED_FORWARD_DIRECT_JUMP_DESTINATION_EXACT_BPS_OK");
    }
    public static void main(String[] args)throws Exception{
        if(args.length>1&&args[1].equals("script-setpos-target-native")){scriptAbsoluteTarget(Path.of(args[0]),true,false);return;}
        if(args.length>1&&args[1].equals("script-spawn-template-native")){scriptAbsoluteTarget(Path.of(args[0]),true,true);return;}
        if(args.length==1){
            scriptAbsoluteTarget(Path.of(args[0]).resolve("setpos-target"),false,false);
            scriptAbsoluteTarget(Path.of(args[0]).resolve("spawn-template"),false,true);
        }
        if(args.length>1&&args[1].equals("script-move-target-native")){scriptMoveTarget(Path.of(args[0]),true);return;}
        if(args.length==1)scriptMoveTarget(Path.of(args[0]).resolve("move-target"),false);
        if(args.length>1&&args[1].equals("script-remove-native")){scriptRemoval(Path.of(args[0]),true);return;}
        if(args.length==1)scriptRemoval(Path.of(args[0]).resolve("remove"),false);
        if(args.length>1&&args[1].equals("script-spawn-native")){scriptAbsolutePosition(Path.of(args[0]),true,false,true);return;}
        if(args.length==1){scriptAbsolutePosition(Path.of(args[0]).resolve("spawn"),false,false,true);scriptAbsolutePosition(Path.of(args[0]).resolve("spawn-wide"),false,true,true);}
        if(args.length>1&&args[1].equals("script-setpos-native")){scriptAbsolutePosition(Path.of(args[0]),true,false,false);return;}
        if(args.length==1){scriptAbsolutePosition(Path.of(args[0]).resolve("setpos"),false,false,false);scriptAbsolutePosition(Path.of(args[0]).resolve("setpos-wide"),false,true,false);}
        if(args.length>1&&args[1].equals("script-move-native")){scriptMoveVector(Path.of(args[0]),true);return;}
        if(args.length==1)scriptMoveVector(Path.of(args[0]).resolve("script-move"),false);
        if(args.length>1&&args[1].equals("script-scene-native")){scriptSceneDestination(Path.of(args[0]),true);return;}
        if(args.length==1)scriptSceneDestination(Path.of(args[0]).resolve("script-scene"),false);
        if(args.length>1&&args[1].equals("script-give-group")){scriptGiveGroup(Path.of(args[0]));return;}
        if(args.length==1)scriptGiveGroup(Path.of(args[0]).resolve("grant-group"));
        if(args.length>1&&args[1].equals("script-give-form-native")){scriptGiveResize(Path.of(args[0]),true);return;}
        if(args.length>1&&args[1].equals("script-give-resize-native")){scriptGiveResize(Path.of(args[0]),false);return;}
        if(args.length>1&&args[1].equals("script-give-name-native")){scriptGiveName(Path.of(args[0]));return;}
        if(args.length>1&&args[1].equals("script-give-native")){scriptGiveAmount(Path.of(args[0]),true);return;}
        if(args.length==1)scriptGiveAmount(Path.of(args[0]).resolve("script-give"),false);
        if(args.length>1&&args[1].equals("script-toggle-native")){scriptFlagToggle(Path.of(args[0]),true);return;}
        if(args.length==1)scriptFlagToggle(Path.of(args[0]).resolve("script-toggle"),false);
        if(args.length>1&&args[1].equals("script-flag-native")){scriptFlagState(Path.of(args[0]),true);return;}
        if(args.length==1)scriptFlagState(Path.of(args[0]).resolve("script-flag"),false);
        if(args.length>1&&args[1].equals("script-arithmetic-mode-native")){scriptArithmeticModes(Path.of(args[0]),true);return;}
        if(args.length==1)scriptArithmeticModes(Path.of(args[0]).resolve("arithmetic-modes"),false);
        if(args.length>1&&args[1].equals("script-conditional-target-native")){scriptConditionalDestinations(Path.of(args[0]),true);return;}
        if(args.length==1)scriptConditionalDestinations(Path.of(args[0]).resolve("conditional-targets"),false);
        if(args.length>1&&args[1].equals("script-destination-native")){scriptDestination(Path.of(args[0]));return;}
        if(args.length>1&&args[1].equals("script-conditional-branch-only")){scriptConditionalDestinations(Path.of(args[0]),false);return;}
        if(args.length==1)scriptDestination(Path.of(args[0]).resolve("direct-jump"));
        if(args.length>1&&args[1].equals("script-comparator-native")){scriptComparisons(Path.of(args[0]),true,true);return;}
        if(args.length==1||args[1].equals("script-comparison-native"))scriptComparisons(Path.of(args[0]),args.length>1,false);
        if(args.length>1&&args[1].equals("script-comparison-native"))return;
        if(args.length==1||args[1].equals("script-native"))scriptOperands(Path.of(args[0]),args.length>1);
        if(args.length>1&&args[1].equals("script-native"))return;
        if(args.length==1||args[1].equals("sample-only"))sampleActions(Path.of(args[0]));
        if(args.length>1&&args[1].equals("sample-only"))return;
        if(args.length>1&&args[1].equals("classic-battle-native")){classicBattleActions(Path.of(args[0]));return;}
        if(args.length>1&&args[1].equals("target-native")){targetActions(Path.of(args[0]),true);return;}
        if(args.length==1)targetActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("flag-native")){flagActions(Path.of(args[0]),true);return;}
        if(args.length==1)flagActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("comparison-native")){comparisonActions(Path.of(args[0]),true);return;}
        if(args.length==1)comparisonActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("script-button-native")){scriptButton(Path.of(args[0]),true);return;}
        if(args.length==1)scriptButton(Path.of(args[0]).resolve("script-button"),false);
        if(args.length>1&&args[1].equals("event-key-native")){eventButtonActions(Path.of(args[0]),true);return;}
        if(args.length==1)eventButtonActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("variable-mode-native")){variableModeActions(Path.of(args[0]),true);return;}
        if(args.length==1)variableModeActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("use-native")){itemEffectActions(Path.of(args[0]),true);return;}
        if(args.length==1)itemEffectActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("item-native")){itemActions(Path.of(args[0]),true);return;}
        if(args.length==1)itemActions(Path.of(args[0]),false);
        if(args.length>1&&args[1].equals("music-only")){musicActions(Path.of(args[0]));return;}
        if(args.length>1&&args[1].equals("whole-menu")){wholeMenu(Path.of(args[0]));return;}
        if(args.length==1){wholeMenu(Path.of(args[0]));musicActions(Path.of(args[0]));}
        if(args.length>1&&(args[1].equals("tones-only")||args[1].equals("tone-pcm"))){
            toneActions(Path.of(args[0]),args[1].equals("tone-pcm"));return;
        }
        if(args.length>1&&args[1].equals("movement-native")){movementActions(Path.of(args[0]),true);return;}
        if(args.length>1&&(args[1].equals("jumps-only")||args[1].equals("jump-native"))){
            sceneJumpActions(Path.of(args[0]),args[1].equals("jump-native"));return;
        }
        if(args.length==1){sceneJumpActions(Path.of(args[0]),false);movementActions(Path.of(args[0]),false);toneActions(Path.of(args[0]),false);}
        choicePrompt(Path.of(args[0]));
        if(args.length>1&&args[1].equals("variables-only")){variableActions(Path.of(args[0]));return;}
        variableActions(Path.of(args[0]));
        Files.delete(Path.of(args[0],"variable-origin.gba"));
        Files.delete(Path.of(args[0],"variable-patched.gba"));
        var project=GameProject.blank("Dialogo propio");
        var room=project.getStartScene();
        room.setMapSize(30,20);
        var red=GameTile.create("Pasto");red.setColor("#FF0000");red.setSolid(false);red.setFriction(0);
        var green=GameTile.create("Camino");green.setColor("#00FF00");green.setSolid(false);green.setFriction(0);
        project.getTiles().add(red);project.getTiles().add(green);
        room.setTileAt(2,4,1);room.setTileAt(3,4,1);
        room.getEvents().add(new GameEvent(null,GameEvent.Trigger.ON_START,GameEvent.Action.SHOW_TEXT,"","","A0"));
        var gate=new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"SELECT","","LUEGO");
        gate.setCondition(GameEvent.Condition.VARIABLE_AT_LEAST,"llave",-7);
        room.getEvents().add(gate);
        room.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SAVE_GAME,"START","",""));
        var first=new GameScene("first","Destino original","#FF0000");
        var secondScene=new GameScene("second","Destino nuevo","#00FF00");
        project.getScenes().add(first);project.getScenes().add(secondScene);
        for(var scene:java.util.List.of(room,first,secondScene))
            scene.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        var portal=GameObject.create(GameObject.Kind.PORTAL,16,16);
        portal.setWidth(48);portal.setHeight(48);portal.setSpritePixels("0".repeat(64));
        room.getObjects().add(portal);
        room.getEvents().add(new GameEvent(null,GameEvent.Trigger.INTERACT,GameEvent.Action.GO_TO_SCENE,portal.getId(),first.getId(),""));
        byte[] rom=new GbaRomExporter().exportProject(project);
        Path work=Path.of(args[0]),base=Files.write(work.resolve("origin.gba"),rom),patch=work.resolve("dialogue.bps");
        Path replay=work.resolve("replay.gba");
        int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.EVENTS_OFFSET;
        var terrain=StudioRomTerrain.open(base.toFile());
        var dialogue=terrain.inspectDialogues();
        require(dialogue.lines().size()==4&&dialogue.lines().get(1).original.equals("LUEGO"),"condition prefix not text");
        var onStart=dialogue.lines().get(0);
        var limit=dialogue.lines().get(2);
        require("≥".equals(limit.conditionOperator)&&limit.original.equals("-7"),"typed signed dialogue condition");
        var limitPatch=work.resolve("limit.bps");
        var limitRom=work.resolve("limit.gba");
        dialogue.plan(limit,"-32768").export(limitPatch.toFile());
        BpsPatch.apply(base.toFile(),limitPatch.toFile(),limitRom.toFile());
        var limitExpected=rom.clone();
        int limitStart=at+GbaRomExporter.EVENT_DATA_SIZE+16;
        limitExpected[limitStart]=0;limitExpected[limitStart+1]=(byte)128;
        require(Arrays.equals(limitExpected,Files.readAllBytes(limitRom)),"only signed threshold bytes changed");
        Files.delete(limitRom); Files.delete(limitPatch);
        System.out.println("STUDIO_AUTHORED_DIALOGUE_SIGNED_CONDITION_ONLY_EXACT_BPS_OK");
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
        var land=terrain.newDraft();var scene=terrain.scenes().get(0);
        land.add(scene,TileRectangle.inside(scene.width,scene.height,2,4,3,4),2);
        draft.add(dialogue.plan(second,"EN CASA"));
        var joint=terrain.preparePatch(land,draft);
        require(joint.cells==2&&joint.lines==2,"mixed snapshot counts");
        var other=StudioRomTerrain.open(base.toFile());
        refuse(()->other.preparePatch(land,null),"foreign terrain, even same exact source bytes");
        refuse(()->other.preparePatch(null,draft),"foreign text, even same exact source bytes");
        refuse(()->terrain.preparePatch(null,null),"require at least one change");
        var routes=terrain.inspectPortals();
        var portalDraft=routes.newDraft();
        require(portalDraft.set(routes.portals().get(0),2),"valid distinct destination");
        refuse(()->other.preparePatch(null,null,portalDraft),"foreign portal draft despite identical bytes");
        var trio=terrain.preparePatch(land,draft,portalDraft);
        require(trio.cells==2&&trio.lines==2&&trio.portals==1&&trio.portalChanges().size()==1,"joint snapshot of all three types");
        land.undo();draft.restore(onStart);portalDraft.undo();
        Path mixed=work.resolve("mixed.bps"), mixedRom=work.resolve("mixed.gba");
        joint.export(mixed.toFile());BpsPatch.apply(base.toFile(),mixed.toFile(),mixedRom.toFile());
        int header=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET;
        int grid=GbaRomExporter.GAME_DATA_OFFSET+java.nio.ByteBuffer.wrap(rom).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .getInt(header+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        var mixedExpected=guarded.clone();
        mixedExpected[grid+4*30+2]=mixedExpected[grid+4*30+3]=2;
        require(Arrays.equals(mixedExpected,Files.readAllBytes(mixedRom)),"mixed BPS exact terrain + text only");
        Path full=work.resolve("three-types.bps"),fullRom=work.resolve("three-types.gba");
        trio.export(full.toFile());BpsPatch.apply(base.toFile(),full.toFile(),fullRom.toFile());
        var fullExpected=mixedExpected.clone();
        fullExpected[header+GbaRomExporter.TRANSITIONS_OFFSET+2]=2;
        require(Arrays.equals(fullExpected,Files.readAllBytes(fullRom)),"exact terrain, text and destination from frozen drafts");
        require(StudioRomTerrain.open(fullRom.toFile()).inspectPortals().portals().get(0).destination==2,
                "read back the new fixed destination");
        refuse(()->trio.export(base.toFile()),"three types cannot replace the base");
        refuse(()->joint.export(base.toFile()),"combined export cannot replace the base");
        require(Arrays.equals(rom,Files.readAllBytes(base)),"mixed base remains exact");
        var stale=rom.clone();stale[at+17]='2';Files.write(base,stale);
        byte[] kept=Files.readAllBytes(patch);
        refuse(()->startup.export(patch.toFile()),"stale base");
        require(Arrays.equals(kept,Files.readAllBytes(patch)),"no overwrite on stale base");
        var keptBatch=Files.readAllBytes(allPatch);
        refuse(()->batch.export(allPatch.toFile()),"stale batch base");
        require(Arrays.equals(keptBatch,Files.readAllBytes(allPatch)),"stale batch preserves existing BPS");
        System.out.println("STUDIO_IMPORTED_AUTHORED_DIALOGUE_BATCH_UNDO_FROZEN_BPS_IDENTITY_OK");
        var keptMixed=Files.readAllBytes(mixed);
        refuse(()->joint.export(mixed.toFile()),"stale mixed base");
        require(Arrays.equals(keptMixed,Files.readAllBytes(mixed)),"stale combined draft preserves BPS");
        System.out.println("STUDIO_IMPORTED_ROM_TERRAIN_AND_DIALOGUE_ONE_EXACT_BPS_OK");
        var keptFull=Files.readAllBytes(full);
        refuse(()->trio.export(full.toFile()),"stale three-type base");
        require(Arrays.equals(keptFull,Files.readAllBytes(full)),"stale base preserves three-type BPS");
        System.out.println("STUDIO_THREE_TYPED_DRAFTS_ONE_EXACT_BPS_OK");
        var hidden=rom.clone();hidden[at+300]=1;Files.write(base,hidden);
        var less=StudioRomTerrain.open(base.toFile()).inspectDialogues();
        require(less.lines().size()==3&&less.lines().get(0).event==1,"unknown suffix refuses only that record");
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
