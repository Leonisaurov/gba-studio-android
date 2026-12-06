package studio.gba.harness;

import studio.gba.core.GameEvent;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameRuntime;
import studio.gba.core.GameScene;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectValidator;

/** Regression coverage for objects and simulation inside camera-scrolled worlds. */
public final class WorldObjectBoundsHarness {
    public static void main(String[] args) {
        GameProject project = GameProject.blank("Objetos fuera de la primera pantalla");
        GameScene scene = project.getStartScene();
        scene.setMapSize(60, 40);
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 400, 280);
        hero.setName("Explorador");
        scene.getObjects().add(hero);

        ProjectValidator validator = new ProjectValidator();
        check(!validator.hasErrors(project), "Un personaje dentro del mapa grande no debe marcarse fuera del área válida.");
        byte[] rom = new GbaRomExporter().exportProject(project);
        check(new GbaRomExporter().validate(rom).isEmpty(), "El personaje del área desplazable debe exportarse en una ROM válida.");

        GameRuntime runtime = new GameRuntime(project);
        runtime.moveObject(hero.getId(), 40, 20);
        check(hero.getX() == 440 && hero.getY() == 300, "La simulación debe mover objetos dentro de las coordenadas del mundo.");
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT,
                "A", "", "move Explorador 20 40"));
        runtime.pressButton("A");
        check(hero.getX() == 460 && hero.getY() == scene.getMapPixelHeight() - hero.getHeight(),
                "Los scripts deben aplicar límites del mapa, no recortar el movimiento a la primera pantalla.");

        GameObject outOfBounds = GameObject.create(GameObject.Kind.DECORATION, 470, 120);
        outOfBounds.setName("Fuera del mapa");
        scene.getObjects().add(outOfBounds);
        check(validator.hasErrors(project), "Un objeto que sí rebasa el borde del mapa debe seguir detectándose.");
        System.out.println("WorldObjectBoundsHarness: OK — validación, ROM y movimiento en mapas con cámara.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
