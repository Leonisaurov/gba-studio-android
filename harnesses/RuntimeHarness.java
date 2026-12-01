package studio.gba.harness;

import studio.gba.core.GameEvent;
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

        ProjectValidator validator = new ProjectValidator();
        hero.setX(GameProject.SCREEN_WIDTH + 1);
        check(validator.hasErrors(project), "El validador debe detectar objetos fuera de pantalla.");
        System.out.println("RuntimeHarness: OK — eventos, transición, movimiento y validación.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
