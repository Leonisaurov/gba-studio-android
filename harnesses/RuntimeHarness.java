package studio.gba.harness;

import studio.gba.core.GameEvent;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameScene;
import studio.gba.core.GameRuntime;
import studio.gba.core.ProjectValidator;

public final class RuntimeHarness {
    public static void main(String[] args) {
        GameProject project = GameProject.blank("Bosque");
        GameScene start = project.getStartScene();
        GameObject hero = start.getObjects().get(0);
        GameObject portal = GameObject.create(GameObject.Kind.PORTAL, 80, 80);
        portal.setName("Portal");
        start.getObjects().add(portal);

        GameScene next = new GameScene("scene-2", "Cueva", "#202035");
        next.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.SHOW_TEXT, "", "", "Llegaste a la cueva."));
        project.getScenes().add(next);
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.SET_FLAG, "", "empezo", ""));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.MOVE_OBJECT, "B", "8,0", "", hero.getId()));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.SHOW_TEXT, portal.getId(), "", "Un portal brillante."));
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GO_TO_SCENE, portal.getId(), next.getId(), ""));

        GameRuntime runtime = new GameRuntime(project);
        check(runtime.getFlag("empezo"), "El evento de inicio debe activar la bandera.");
        runtime.moveObject(hero.getId(), -999, 999);
        check(hero.getX() == 0 && hero.getY() == GameProject.SCREEN_HEIGHT - hero.getHeight(), "El movimiento debe mantenerse dentro de la pantalla.");
        runtime.pressButton("B");
        check(hero.getX() == 8, "Un evento B debe poder mover un personaje asociado.");
        runtime.interact(portal.getId());
        check(runtime.getCurrentSceneId().equals(next.getId()), "El portal debe cambiar de escena.");
        check(runtime.getLastMessage().equals("Llegaste a la cueva."), "La escena nueva debe ejecutar su evento inicial.");

        ProjectValidator validator = new ProjectValidator();
        hero.setX(GameProject.SCREEN_WIDTH + 1);
        check(validator.hasErrors(project), "El validador debe detectar objetos fuera de pantalla.");
        System.out.println("RuntimeHarness: OK — eventos, transición, movimiento y validación.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
