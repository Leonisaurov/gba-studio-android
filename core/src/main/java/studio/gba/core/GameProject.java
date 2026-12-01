package studio.gba.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public final class GameProject {
    public static final int SCREEN_WIDTH = 240;
    public static final int SCREEN_HEIGHT = 160;
    public static final int MAX_TILES = 64;
    public static final int MAX_C_SOURCE_CHARS = 131072;

    public enum Template { BLANK, CREATURE_RPG, PLATFORMER, PUZZLE }

    private final String id;
    private String name;
    private String startSceneId;
    private Template template;
    private String cSource = "";
    private boolean cModeEnabled;
    private final List<GameScene> scenes = new ArrayList<>();
    private final List<GameDataTable> dataTables = new ArrayList<>();
    private final List<GameTile> tiles = new ArrayList<>();

    public GameProject(String id, String name, String startSceneId) {
        this(id, name, startSceneId, Template.BLANK);
    }

    public GameProject(String id, String name, String startSceneId, Template template) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.name = name == null || name.trim().isEmpty() ? "Mi juego" : name.trim();
        this.startSceneId = startSceneId == null ? "" : startSceneId;
        this.template = template == null ? Template.BLANK : template;
    }

    public static GameProject blank(String name) { return create(name, Template.BLANK); }

    /** Crea un proyecto vacío o un kit inicial elegido expresamente por quien lo crea. */
    public static GameProject create(String name, Template template) {
        Template chosen = template == null ? Template.BLANK : template;
        String sceneName;
        String background;
        switch (chosen) {
            case CREATURE_RPG: sceneName = "Mundo"; background = "#306B52"; break;
            case PLATFORMER: sceneName = "Nivel 1"; background = "#335D89"; break;
            case PUZZLE: sceneName = "Tablero"; background = "#856A3E"; break;
            default: sceneName = "Escena 1"; background = "#17122A"; break;
        }
        GameScene first = new GameScene(null, sceneName, background);
        GameProject project = new GameProject(null, name, first.getId(), chosen);
        project.getScenes().add(first);

        if (chosen == Template.CREATURE_RPG) {
            GameObject player = GameObject.create(GameObject.Kind.HERO, 32, 112);
            player.setName("Entrenador");
            first.getObjects().add(player);
            project.getScenes().add(new GameScene(null, "Combate", "#4B3167"));
            project.getDataTables().add(table("Criaturas", "Nombre", "Tipo", "PS", "Ataque", "Defensa", "Velocidad", "Movimiento 1", "Movimiento 2"));
            project.getDataTables().add(table("Movimientos", "Nombre", "Tipo", "Potencia", "Efecto"));
            project.getDataTables().add(table("Objetos", "Nombre", "Descripción", "Efecto"));
            project.getDataTables().add(table("Efectividad", "Ataque", "Defensa", "Multiplicador"));
        } else if (chosen == Template.PLATFORMER) {
            GameObject player = GameObject.create(GameObject.Kind.HERO, 24, 112);
            player.setName("Jugador");
            player.setPlatformPhysics(true);
            first.getObjects().add(player);
            first.getObjects().add(GameObject.create(GameObject.Kind.PLATFORM, 0, 144));
            project.getDataTables().add(table("Enemigos", "Nombre", "PS", "Velocidad", "Patrón"));
            project.getDataTables().add(table("Niveles", "Nombre", "Fondo", "Meta"));
        } else if (chosen == Template.PUZZLE) {
            project.getDataTables().add(table("Piezas", "Nombre", "Color", "Regla"));
            project.getDataTables().add(table("Niveles", "Nombre", "Tablero", "Objetivo"));
        }
        return project;
    }

    private static GameDataTable table(String name, String... fields) {
        return new GameDataTable(null, name, Arrays.asList(fields));
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { if (name != null && !name.trim().isEmpty()) this.name = name.trim(); }
    public String getStartSceneId() { return startSceneId; }
    public void setStartSceneId(String startSceneId) { this.startSceneId = startSceneId == null ? "" : startSceneId; }
    public Template getTemplate() { return template; }
    public void setTemplate(Template template) { if (template != null) this.template = template; }
    public String getCSource() { return cSource; }
    public void setCSource(String source) {
        String value = source == null ? "" : source;
        if (value.length() > MAX_C_SOURCE_CHARS) throw new IllegalArgumentException("El código C supera el límite de 128 KiB.");
        cSource = value;
    }
    public boolean isCModeEnabled() { return cModeEnabled; }
    public void setCModeEnabled(boolean enabled) { cModeEnabled = enabled; }
    public List<GameScene> getScenes() { return scenes; }
    public List<GameDataTable> getDataTables() { return dataTables; }
    public List<GameTile> getTiles() { return tiles; }

    public GameScene findScene(String sceneId) {
        for (GameScene scene : scenes) if (scene.getId().equals(sceneId)) return scene;
        return null;
    }

    public GameScene findSceneByNameOrId(String nameOrId) {
        if (nameOrId == null) return null;
        for (GameScene scene : scenes) {
            if (scene.getId().equals(nameOrId) || scene.getName().equalsIgnoreCase(nameOrId.trim())) return scene;
        }
        return null;
    }

    public GameScene getStartScene() {
        GameScene scene = findScene(startSceneId);
        return scene != null ? scene : (scenes.isEmpty() ? null : scenes.get(0));
    }
}
