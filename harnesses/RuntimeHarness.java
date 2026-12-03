package studio.gba.harness;

import studio.gba.core.GameEvent;
import studio.gba.core.GameDataTable;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameScene;
import studio.gba.core.GameRuntime;
import studio.gba.core.ProjectValidator;

public final class RuntimeHarness {
    public static void main(String[] args) {
        GameProject project = GameProject.blank("Prueba de eventos");
        GameScene start = project.getStartScene();
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 32, 112);
        start.getObjects().add(hero);
        GameObject portal = GameObject.create(GameObject.Kind.PORTAL, 80, 80);
        portal.setName("Portal");
        start.getObjects().add(portal);

        GameScene next = new GameScene("scene-2", "Cueva", "#202035");
        next.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.SHOW_TEXT, "", "", "Llegaste a la cueva."));
        project.getScenes().add(next);
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.SET_FLAG, "", "empezo", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.PLAY_MUSIC,
                "", "120|C4:1,D4:2,R:1", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.MOVE_OBJECT, "B", "8,0", "", hero.getId()));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.START_BATTLE, "B", "", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SET_VARIABLE, "A", "4", "", "puntos"));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.ADD_VARIABLE, "A", "3", "", "puntos"));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.GIVE_ITEM, "A", "2", "", "Hierba"));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.ADD_CREATURE, "A", "", "", "Zorro"));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SAVE_GAME, "A", "", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.PLAY_TONE, "A", "440,6", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.PLAY_SAMPLE,
                "B", "440,8,0123456789ABCDEFEDCBA98765432100", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.SHOW_TEXT, portal.getId(), "", "Un portal brillante."));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GO_TO_SCENE, portal.getId(), next.getId(), ""));

        GameRuntime runtime = new GameRuntime(project);
        check(runtime.getFlag("empezo"), "El evento de inicio debe activar la bandera.");
        check(runtime.getLastMusicPattern().equals("120|C4:1,D4:2,R:1"), "La secuencia musical debe conservarse al iniciar la escena.");
        runtime.moveObject(hero.getId(), -999, 999);
        check(hero.getX() == 0 && hero.getY() == GameProject.SCREEN_HEIGHT - hero.getHeight(), "El movimiento debe mantenerse dentro de la pantalla.");
        runtime.pressButton("B");
        check(hero.getX() == 8, "Un evento B debe poder mover un personaje asociado.");
        check(runtime.getLastSampleFrequencyHz() == 440 && runtime.getLastSampleDurationFrames() == 8
                        && runtime.getLastSampleWaveform().length() == 32,
                "El evento de muestra debe conservar frecuencia, duración y forma de onda.");
        check(runtime.consumeBattleRequest() && !runtime.consumeBattleRequest(), "Un evento debe solicitar combate una sola vez.");
        runtime.pressButton("A");
        check("7".equals(runtime.getVariable("puntos")), "Los eventos deben definir y sumar variables numéricas.");
        check(runtime.getItemCount("Hierba") == 2, "Un evento debe añadir objetos al inventario.");
        check(runtime.getParty().contains("Zorro"), "Un evento debe añadir criaturas al equipo.");
        runtime.interact(portal.getId());
        check(runtime.getCurrentSceneId().equals(next.getId()), "El portal debe cambiar de escena.");
        check(runtime.getLastMessage().equals("Llegaste a la cueva."), "La escena nueva debe ejecutar su evento inicial.");
        check(runtime.restoreSavedGame() && runtime.getCurrentSceneId().equals(start.getId())
                        && "7".equals(runtime.getVariable("puntos")) && runtime.getItemCount("Hierba") == 2
                        && runtime.getParty().contains("Zorro") && hero.getX() == 8,
                "Guardar y restaurar debe recuperar escena, variables, inventario, equipo y posición.");
        check(runtime.getLastToneFrequencyHz() == 440 && runtime.getLastToneDurationFrames() == 6,
                "El simulador de eventos debe conservar el tono y su duración.");

        GameProject advanced = GameProject.blank("Prueba de sistemas");
        GameScene advancedScene = advanced.getStartScene();
        GameDataTable table = new GameDataTable(null, "Movimientos", java.util.Arrays.asList("Nombre", "Potencia"));
        GameDataTable.Record record = table.addRecord();
        record.put("Nombre", "Chispa"); record.put("Potencia", "22");
        advanced.getDataTables().add(table);
        GameDataTable dialogTable = new GameDataTable(null, "Diálogos", java.util.Arrays.asList("Clave", "Texto"));
        GameDataTable.Record greeting = dialogTable.addRecord();
        greeting.put("Clave", "Inicio"); greeting.put("Texto", "Un mundo nuevo");
        advanced.getDataTables().add(dialogTable);
        advancedScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_FLAG, "", "acceso", ""));
        GameEvent skipped = new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "1", "", "omitido");
        skipped.setCondition(GameEvent.Condition.FLAG_FALSE, "acceso");
        advancedScene.getEvents().add(skipped);
        advancedScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));
        advancedScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.GIVE_ITEM, "A", "2", "", "Poción"));
        GameEvent hasItem = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "A", "1", "", "tiene_pocion");
        hasItem.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Poción");
        advancedScene.getEvents().add(hasItem);
        advancedScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE_FROM_TABLE, "A", table.getId() + "|" + record.getId() + "|Potencia", "", "poder"));
        advancedScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.OPEN_INVENTORY, "SELECT", "", ""));
        advancedScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SHOW_TEXT_FROM_TABLE, "B",
                dialogTable.getId() + "|" + greeting.getId() + "|Texto", ""));
        GameRuntime advancedRuntime = new GameRuntime(advanced);
        check(advancedRuntime.isAutoSaveEnabled() && advancedRuntime.getFlag("acceso")
                        && advancedRuntime.getVariable("omitido").isEmpty(),
                "Las condiciones de bandera deben saltar los bloques que no cumplen su regla.");
        advancedRuntime.pressButton("A");
        check(advancedRuntime.getItemCount("Poción") == 2
                        && "1".equals(advancedRuntime.getVariable("tiene_pocion"))
                        && "22".equals(advancedRuntime.getVariable("poder")),
                "Inventario, condición por objeto y lectura numérica de tabla deben ejecutarse en el simulador.");
        check(advancedRuntime.restoreSavedGame() && advancedRuntime.getItemCount("Poción") == 2
                        && "22".equals(advancedRuntime.getVariable("poder")),
                "El guardado automático debe recuperar el inventario y las variables.");
        advancedRuntime.pressButton("SELECT");
        check(advancedRuntime.getLastMessage().contains("Poción x2"),
                "Abrir inventario debe presentar el contenido acumulado.");
        advancedRuntime.pressButton("B");
        check("Un mundo nuevo".equals(advancedRuntime.getLastMessage()),
                "Los campos de texto enlazados a tablas deben abrirse como diálogos reutilizables.");

        GameProject logic = GameProject.blank("Comparaciones");
        GameScene logicScene = logic.getStartScene();
        logicScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "10", "", "puntos"));
        GameEvent.Condition[] passing = {
                GameEvent.Condition.VARIABLE_EQUALS, GameEvent.Condition.VARIABLE_NOT_EQUALS,
                GameEvent.Condition.VARIABLE_GREATER, GameEvent.Condition.VARIABLE_LESS,
                GameEvent.Condition.VARIABLE_AT_LEAST, GameEvent.Condition.VARIABLE_AT_MOST
        };
        int[] values = {10, 9, 9, 11, 10, 10};
        String[] results = {"igual", "distinto", "mayor", "menor", "minimo", "maximo"};
        for (int i = 0; i < passing.length; i++) {
            GameEvent event = new GameEvent(null, GameEvent.Trigger.ON_START,
                    GameEvent.Action.SET_VARIABLE, "", "1", "", results[i]);
            event.setCondition(passing[i], "puntos", values[i]);
            logicScene.getEvents().add(event);
        }
        GameEvent rejected = new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "1", "", "rechazado");
        rejected.setCondition(GameEvent.Condition.VARIABLE_GREATER, "puntos", 10);
        logicScene.getEvents().add(rejected);
        GameRuntime logicRuntime = new GameRuntime(logic);
        for (String result : results) check("1".equals(logicRuntime.getVariable(result)),
                "La comparación numérica " + result + " debe habilitar su bloque.");
        check(logicRuntime.getVariable("rechazado").isEmpty(),
                "Una comparación numérica falsa debe saltar su bloque.");

        GameProject menuProject = GameProject.blank("Menú de decisión");
        GameScene menuScene = menuProject.getStartScene();
        menuScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SHOW_CHOICES, "B", "Elegir pantalla", "Código\nArchivos", "pantalla"));
        menuScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "B", "99", "", "bloque_siguiente"));
        GameEvent afterChoice = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.SET_VARIABLE, "B", "1", "", "abrir_archivos");
        afterChoice.setCondition(GameEvent.Condition.VARIABLE_EQUALS, "pantalla", 2);
        menuScene.getEvents().add(afterChoice);
        GameRuntime menuRuntime = new GameRuntime(menuProject);
        menuRuntime.pressButton("B");
        check("Elegir pantalla".equals(menuRuntime.getLastMessage())
                        && menuRuntime.getPendingChoices().equals(java.util.Arrays.asList("Código", "Archivos"))
                        && menuRuntime.getVariable("bloque_siguiente").isEmpty(),
                "El menú debe pausar los bloques siguientes y mostrar sus opciones.");
        check(menuRuntime.chooseOption(1) && "2".equals(menuRuntime.getVariable("pantalla")),
                "La elección debe guardarse como número de opción en la variable configurada.");
        check("99".equals(menuRuntime.getVariable("bloque_siguiente"))
                        && "1".equals(menuRuntime.getVariable("abrir_archivos")),
                "Al elegir, el runtime debe continuar el mismo flujo y ramificar según la opción.");
        menuRuntime.pressButton("B");
        check(menuRuntime.cancelChoices() && "0".equals(menuRuntime.getVariable("pantalla")),
                "Cancelar un menú debe guardar cero y limpiar las opciones pendientes.");

        GameProject itemProject = GameProject.blank("Objetos utilizables");
        GameScene itemScene = itemProject.getStartScene();
        GameDataTable itemCatalog = new GameDataTable(null, "Objetos",
                java.util.Arrays.asList("Nombre", "Efecto", "Variable", "Ranura"));
        GameDataTable.Record catalogPotion = itemCatalog.addRecord();
        catalogPotion.put("Nombre", "Poción"); catalogPotion.put("Efecto", "20"); catalogPotion.put("Variable", "salud");
        itemProject.getDataTables().add(itemCatalog);
        itemScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));
        itemScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SET_VARIABLE, "", "10", "", "salud"));
        itemScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.GIVE_ITEM, "", "2", "", "Poción"));
        GameEvent usePotion = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.USE_ITEM, "A", "", "", "Poción");
        usePotion.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Poción");
        itemScene.getEvents().add(usePotion);
        GameRuntime itemRuntime = new GameRuntime(itemProject);
        itemRuntime.pressButton("A");
        itemRuntime.pressButton("A");
        itemRuntime.pressButton("A");
        check(itemRuntime.getItemCount("Poción") == 0 && "50".equals(itemRuntime.getVariable("salud")),
                "Usar objeto consume unidades disponibles y aplica su cambio a una variable sin consumir cuando se agota.");
        check(itemRuntime.restoreSavedGame() && itemRuntime.getItemCount("Poción") == 0
                        && "50".equals(itemRuntime.getVariable("salud")),
                "El consumo del objeto y su efecto sobreviven al autosave.");

        GameProject equipmentProject = GameProject.blank("Ranuras de equipo");
        GameScene equipmentScene = equipmentProject.getStartScene();
        GameDataTable equipmentCatalog = new GameDataTable(null, "Objetos",
                java.util.Arrays.asList("Nombre", "Efecto", "Variable", "Ranura"));
        GameDataTable.Record catalogSword = equipmentCatalog.addRecord();
        catalogSword.put("Nombre", "Espada"); catalogSword.put("Ranura", "Mano");
        GameDataTable.Record catalogShield = equipmentCatalog.addRecord();
        catalogShield.put("Nombre", "Escudo"); catalogShield.put("Ranura", "Mano");
        equipmentProject.getDataTables().add(equipmentCatalog);
        equipmentScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));
        equipmentScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.GIVE_ITEM, "", "2", "", "Espada"));
        equipmentScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.GIVE_ITEM, "", "1", "", "Escudo"));
        GameEvent equipSword = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.EQUIP_ITEM, "A", "", "", "Espada");
        equipSword.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Espada");
        equipmentScene.getEvents().add(equipSword);
        GameEvent equipShield = new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.EQUIP_ITEM, "B", "", "", "Escudo");
        equipShield.setCondition(GameEvent.Condition.ITEM_AVAILABLE, "Escudo");
        equipmentScene.getEvents().add(equipShield);
        equipmentScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.OPEN_EQUIPMENT, "SELECT", "", ""));
        GameRuntime equipmentRuntime = new GameRuntime(equipmentProject);
        equipmentRuntime.pressButton("A");
        check("Espada".equals(equipmentRuntime.getEquipment().get("Mano"))
                        && equipmentRuntime.getItemCount("Espada") == 1,
                "Equipar mueve una unidad del inventario a la ranura nombrada.");
        equipmentRuntime.pressButton("B");
        check("Escudo".equals(equipmentRuntime.getEquipment().get("Mano"))
                        && equipmentRuntime.getItemCount("Escudo") == 0
                        && equipmentRuntime.getItemCount("Espada") == 2,
                "Cambiar lo equipado devuelve el objeto anterior al inventario.");
        equipmentRuntime.pressButton("SELECT");
        check(equipmentRuntime.getLastMessage().contains("Mano: Escudo")
                        && equipmentRuntime.restoreSavedGame()
                        && "Escudo".equals(equipmentRuntime.getEquipment().get("Mano")),
                "El panel de equipo muestra las ranuras y el autosave restaura su contenido.");

        GameProject scriptProject = GameProject.blank("Lógica programable");
        GameScene scriptScene = scriptProject.getStartScene();
        GameObject crate = GameObject.create(GameObject.Kind.DECORATION, 60, 80);
        crate.setName("Crate");
        scriptScene.getObjects().add(crate);
        GameObject lootTemplate = GameObject.create(GameObject.Kind.ITEM, 180, 110);
        lootTemplate.setName("Loot");
        scriptScene.getObjects().add(lootTemplate);
        scriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.SET_VARIABLE,
                lootTemplate.getId(), "1", "", "interacted_with_loot"));
        GameScene secondScene = new GameScene("script-next", "Second", "#202035");
        secondScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                GameEvent.Action.SHOW_TEXT, "", "", "Script scene reached"));
        scriptProject.getScenes().add(secondScene);
        scriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT, "A", "",
                "set score 0\nlabel retry\nadd score 2\nif score < 6 jump retry\nmul score 2\ndiv score 3"));
        scriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT, "A", "",
                "if score == 4 jump award\nset score 99\nlabel award\ngive \"Potion +\" 2\nflag ready on\ntoggle scripted\ndiv score 0\nspawn Loot 100 70\nspawn Loot 120 70\nremove Loot"));
        GameEvent afterScript = new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SET_VARIABLE,
                "A", "1", "", "script_chain");
        afterScript.setCondition(GameEvent.Condition.VARIABLE_EQUALS, "score", 4);
        scriptScene.getEvents().add(afterScript);
        scriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT,
                "B", "", "move \"Crate\" 8 -4"));
        scriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT,
                "B", "", "setpos Crate 17 21"));
        scriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT,
                "B", "", "scene \"Second\""));
        GameRuntime scriptRuntime = new GameRuntime(scriptProject);
        scriptRuntime.pressButton("A");
        GameObject spawnedLoot = null;
        for (GameObject object : scriptRuntime.getSceneObjects()) {
            if (object != lootTemplate && object.getName().equals("Loot")) spawnedLoot = object;
        }
        if (spawnedLoot != null) scriptRuntime.interact(spawnedLoot.getId());
        check("4".equals(scriptRuntime.getVariable("score"))
                        && "1".equals(scriptRuntime.getVariable("script_chain"))
                        && scriptRuntime.getFlag("ready") && scriptRuntime.getFlag("scripted")
                        && scriptRuntime.getItemCount("Potion +") == 2
                        && scriptRuntime.getSceneObjects().stream().filter(object -> object.getName().equals("Loot")).count() == 2
                        && scriptRuntime.getSceneObjects().stream().anyMatch(object -> object != lootTemplate
                                && object.getName().equals("Loot") && object.getX() == 100 && object.getY() == 70)
                        && "1".equals(scriptRuntime.getVariable("interacted_with_loot")),
                "Los scripts deben ramificar, cambiar datos, crear y quitar entidades e interactuar con una copia.");
        scriptRuntime.pressButton("B");
        check(scriptRuntime.getCurrentSceneId().equals(secondScene.getId())
                        && "Script scene reached".equals(scriptRuntime.getLastMessage())
                        && crate.getX() == 17 && crate.getY() == 21 && scriptRuntime.getSceneObjects().isEmpty(),
                "Un script debe mover objetos, recolocarlos y cambiar de escena.");
        try {
            studio.gba.core.GameScriptCompiler.compile("jump nowhere");
            throw new AssertionError("El compilador debe rechazar saltos a etiquetas ausentes.");
        } catch (IllegalArgumentException expected) { /* El editor también presenta el error al crear el bloque. */ }

        GameProject longScriptProject = GameProject.blank("Bloque extenso");
        GameScene longScriptScene = longScriptProject.getStartScene();
        StringBuilder longScriptSource = new StringBuilder("set long_count 0\nif long_count == 0 jump long_loop\n");
        for (int i = 0; i < 35; i++) longScriptSource.append("add filler 0\n");
        longScriptSource.append("label long_loop\nadd long_count 1\nif long_count < 80 jump long_loop\nset long_done 1\n");
        for (int i = 0; i < 40; i++) longScriptSource.append("set cap").append(String.format("%02d", i)).append(' ').append(i).append('\n');
        studio.gba.core.GameScriptCompiler.Program longScript = studio.gba.core.GameScriptCompiler.compile(longScriptSource.toString());
        check(longScript.instructions.size() == 80 && longScript.encodedSize() > 256
                        && longScript.instructions.get(1).op == studio.gba.core.GameScriptCompiler.Op.JUMP_IF_EQ
                        && longScript.instructions.get(1).target == 37
                        && longScript.instructions.get(38).op == studio.gba.core.GameScriptCompiler.Op.JUMP_IF_LT
                        && longScript.instructions.get(38).target == 37,
                "El bytecode debe permitir bloques extensos y saltos condicionales a etiquetas más allá del índice 31.");
        longScriptScene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.RUN_SCRIPT, "A", "", longScriptSource.toString()));
        GameRuntime longScriptRuntime = new GameRuntime(longScriptProject);
        longScriptRuntime.pressButton("A");
        check("80".equals(longScriptRuntime.getVariable("long_count"))
                        && "1".equals(longScriptRuntime.getVariable("long_done"))
                        && "39".equals(longScriptRuntime.getVariable("cap39")),
                "El runtime debe completar más de 64 pasos y conservar más de 32 valores escritos por un script.");
        StringBuilder fullScriptSource = new StringBuilder();
        for (int i = 0; i < studio.gba.core.GameScriptCompiler.MAX_INSTRUCTIONS; i++) fullScriptSource.append("add x 0\n");
        check(studio.gba.core.GameScriptCompiler.compile(fullScriptSource.toString()).instructions.size() == 128,
                "El compilador debe aceptar los 128 comandos que caben en el bloque binario.");
        fullScriptSource.append("add x 0\n");
        try {
            studio.gba.core.GameScriptCompiler.compile(fullScriptSource.toString());
            throw new AssertionError("El compilador debe rechazar instrucciones que no caben en los 1024 bytes.");
        } catch (IllegalArgumentException expected) { /* El límite físico sigue siendo visible y explícito. */ }

        ProjectValidator validator = new ProjectValidator();
        hero.setX(GameProject.SCREEN_WIDTH + 1);
        check(validator.hasErrors(project), "El validador debe detectar objetos fuera de pantalla.");
        System.out.println("RuntimeHarness: OK — scripts, menús, comparaciones, tablas, guardado, transición y validación.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
