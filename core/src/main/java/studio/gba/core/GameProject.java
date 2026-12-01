package studio.gba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class GameProject {
    public static final int SCREEN_WIDTH = 240;
    public static final int SCREEN_HEIGHT = 160;

    private final String id;
    private String name;
    private String startSceneId;
    private final List<GameScene> scenes = new ArrayList<>();

    public GameProject(String id, String name, String startSceneId) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.name = name == null || name.trim().isEmpty() ? "Mi juego" : name.trim();
        this.startSceneId = startSceneId == null ? "" : startSceneId;
    }

    public static GameProject blank(String name) {
        GameScene first = new GameScene("scene-1", "Escena 1", "#1D2A42");
        first.getObjects().add(GameObject.create(GameObject.Kind.HERO, 32, 112));
        GameProject project = new GameProject(null, name, first.getId());
        project.getScenes().add(first);
        return project;
    }

    public static GameProject sample() {
        GameScene scene = new GameScene("scene-forest", "Claro del bosque", "#263B4A");
        scene.getObjects().add(new GameObject("hero", "Luma", GameObject.Kind.HERO, 48, 108, 16, 16, "#78D9A5", 2));
        scene.getObjects().add(new GameObject("tree", "Árbol", GameObject.Kind.DECORATION, 24, 48, 32, 48, "#527D68", 0));
        scene.getObjects().add(new GameObject("bridge", "Puente", GameObject.Kind.PLATFORM, 88, 124, 64, 8, "#BD8A5E", 0));
        scene.getObjects().add(new GameObject("gate", "Portal antiguo", GameObject.Kind.PORTAL, 188, 92, 16, 24, "#65C5D2", 0));
        scene.getEvents().add(new GameEvent("event-gate", GameEvent.Trigger.INTERACT, GameEvent.Action.SHOW_TEXT,
                "gate", "", "El bosque guarda un camino secreto."));
        GameProject project = new GameProject("demo-project", "Aventura de Luma", scene.getId());
        project.getScenes().add(scene);
        return project;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { if (name != null && !name.trim().isEmpty()) this.name = name.trim(); }
    public String getStartSceneId() { return startSceneId; }
    public void setStartSceneId(String startSceneId) { this.startSceneId = startSceneId == null ? "" : startSceneId; }
    public List<GameScene> getScenes() { return scenes; }

    public GameScene findScene(String sceneId) {
        for (GameScene scene : scenes) if (scene.getId().equals(sceneId)) return scene;
        return null;
    }

    public GameScene getStartScene() {
        GameScene scene = findScene(startSceneId);
        return scene != null ? scene : (scenes.isEmpty() ? null : scenes.get(0));
    }
}
