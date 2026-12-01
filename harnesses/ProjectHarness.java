package studio.gba.harness;

import studio.gba.core.GameProject;
import studio.gba.core.GameScene;
import studio.gba.core.ProjectCodec;

public final class ProjectHarness {
    public static void main(String[] args) {
        GameProject original = GameProject.sample();
        original.setName("Luma: \"El bosque\" ñ");
        ProjectCodec codec = new ProjectCodec();
        String json = codec.encode(original);
        GameProject restored = codec.decode(json);

        check(restored.getName().equals(original.getName()), "El nombre con Unicode y comillas debe conservarse.");
        check(restored.getScenes().size() == 1, "Debe conservarse la lista de escenas.");
        GameScene scene = restored.getStartScene();
        check(scene != null && scene.getObjects().size() == 4, "Debe conservarse el contenido de la escena.");
        check(scene != null && scene.getEvents().size() == 1, "Debe conservarse el evento del portal.");
        check(scene != null && "El bosque guarda un camino secreto.".equals(scene.getEvents().get(0).getText()), "El diálogo debe conservarse.");
        System.out.println("ProjectHarness: OK — guardar y abrir un proyecto JSON.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
