package studio.gba.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GameProject {
    public static final int SCREEN_WIDTH = 240;
    public static final int SCREEN_HEIGHT = 160;
    public static final int MAX_TILES = 64;
    public static final int MAX_C_SOURCE_CHARS = 131072;
    public static final int MAX_C_PROJECT_CHARS = 262144;
    public static final int MAX_C_FILES = 16;

    public enum Template { BLANK, CREATURE_RPG, PLATFORMER, PUZZLE }

    private final String id;
    private String name;
    private String startSceneId;
    private Template template;
    private RomBaseIdentity patchBaseIdentity;
    private final LinkedHashMap<String, String> cSourceFiles = new LinkedHashMap<>();
    private boolean cModeEnabled;
    private boolean cBlocksEnabled;
    private final CBlockProgram cBlockProgram = new CBlockProgram();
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
        cSourceFiles.put("main.c", "");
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

    public RomBaseIdentity getPatchBaseIdentity() { return patchBaseIdentity; }
    public void setPatchBaseIdentity(RomBaseIdentity identity) { patchBaseIdentity = identity; }
    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { if (name != null && !name.trim().isEmpty()) this.name = name.trim(); }
    public String getStartSceneId() { return startSceneId; }
    public void setStartSceneId(String startSceneId) { this.startSceneId = startSceneId == null ? "" : startSceneId; }
    public Template getTemplate() { return template; }
    public void setTemplate(Template template) { if (template != null) this.template = template; }
    public String getCSource() { return cSourceFiles.get("main.c"); }
    public void setCSource(String source) {
        setCFile("main.c", source);
    }
    public Map<String, String> getCFiles() { return Collections.unmodifiableMap(new LinkedHashMap<>(cSourceFiles)); }
    public String getCFile(String filename) { return cSourceFiles.get(filename); }
    public void addCFile(String filename) {
        validateCFileName(filename);
        if (containsCFileIgnoreCase(filename)) throw new IllegalArgumentException("Ya existe un archivo C con ese nombre.");
        if (cSourceFiles.size() >= MAX_C_FILES) throw new IllegalArgumentException("El proyecto admite hasta 16 archivos C y cabeceras.");
        cSourceFiles.put(filename, "");
    }
    public void setCFile(String filename, String source) {
        validateCFileName(filename);
        if (!cSourceFiles.containsKey(filename) && containsCFileIgnoreCase(filename)) {
            throw new IllegalArgumentException("Ya existe un archivo C con ese nombre.");
        }
        if (!cSourceFiles.containsKey(filename) && cSourceFiles.size() >= MAX_C_FILES) {
            throw new IllegalArgumentException("El proyecto admite hasta 16 archivos C y cabeceras.");
        }
        String value = source == null ? "" : source;
        if (value.length() > MAX_C_SOURCE_CHARS) throw new IllegalArgumentException("Cada archivo C admite hasta 128 KiB.");
        int total = value.length();
        for (Map.Entry<String, String> entry : cSourceFiles.entrySet()) {
            if (!entry.getKey().equals(filename)) total += entry.getValue().length();
        }
        if (total > MAX_C_PROJECT_CHARS) throw new IllegalArgumentException("El proyecto C supera el límite conjunto de 256 KiB.");
        cSourceFiles.put(filename, value);
    }
    public void setCFiles(Map<String, String> files) {
        LinkedHashMap<String, String> incoming = new LinkedHashMap<>();
        incoming.put("main.c", getCSource());
        if (files != null) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                validateCFileName(entry.getKey());
                String existingName = null;
                for (String current : incoming.keySet()) if (current.equalsIgnoreCase(entry.getKey())) existingName = current;
                if (existingName != null && !existingName.equals(entry.getKey())) {
                    throw new IllegalArgumentException("Los nombres de archivos C no pueden repetirse con distinta capitalización.");
                }
                if (incoming.size() >= MAX_C_FILES && !incoming.containsKey(entry.getKey())) {
                    throw new IllegalArgumentException("El proyecto admite hasta 16 archivos C y cabeceras.");
                }
                incoming.put(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
            }
        }
        cSourceFiles.clear();
        for (Map.Entry<String, String> entry : incoming.entrySet()) setCFile(entry.getKey(), entry.getValue());
    }
    public void removeCFile(String filename) {
        if ("main.c".equals(filename)) throw new IllegalArgumentException("main.c es el archivo principal y no se puede borrar.");
        cSourceFiles.remove(filename);
    }
    private boolean containsCFileIgnoreCase(String filename) {
        for (String current : cSourceFiles.keySet()) if (current.equalsIgnoreCase(filename)) return true;
        return false;
    }
    private static void validateCFileName(String filename) {
        if (filename == null || filename.length() > 48 || !filename.matches("[A-Za-z0-9_][A-Za-z0-9_.-]*\\.(c|h)")) {
            throw new IllegalArgumentException("Usa nombres simples terminados en .c o .h, sin carpetas.");
        }
        if (filename.equalsIgnoreCase("gba_project_assets.c") || filename.equalsIgnoreCase("gba_project_assets.h")) {
            throw new IllegalArgumentException("gba_project_assets.c y gba_project_assets.h se generan al compilar; elige otro nombre.");
        }
        if (filename.equalsIgnoreCase("blocks_generated.c")) {
            throw new IllegalArgumentException("blocks_generated.c se genera desde el editor visual; elige otro nombre.");
        }
    }
    public boolean isCModeEnabled() { return cModeEnabled; }
    public void setCModeEnabled(boolean enabled) { cModeEnabled = enabled; }
    public boolean isCBlocksEnabled() { return cBlocksEnabled; }
    public void setCBlocksEnabled(boolean enabled) { cBlocksEnabled = enabled; }
    public CBlockProgram getCBlockProgram() { return cBlockProgram; }
    /** Returns user C modules plus the generated block entry point when visual C mode is active. */
    public Map<String, String> getCFilesForBuild() {
        LinkedHashMap<String, String> result = new LinkedHashMap<>(cSourceFiles);
        if (cBlocksEnabled) {
            result.entrySet().removeIf(entry -> entry.getKey().toLowerCase(java.util.Locale.ROOT).endsWith(".c")
                    && entry.getValue().trim().isEmpty());
            long compiledCFiles = result.keySet().stream()
                    .filter(name -> name.toLowerCase(java.util.Locale.ROOT).endsWith(".c")).count();
            if (compiledCFiles >= MAX_C_FILES) {
                throw new IllegalArgumentException("Los bloques C ocupan una unidad de compilación; conserva como máximo 15 archivos .c con código junto a ellos.");
            }
            result.put("blocks_generated.c", new CBlockCompiler().compile(this));
        }
        int total = 0;
        for (Map.Entry<String, String> entry : result.entrySet()) {
            if (entry.getValue().length() > MAX_C_SOURCE_CHARS) {
                throw new IllegalArgumentException("El archivo " + entry.getKey() + " supera el límite de 128 KiB.");
            }
            total += entry.getValue().length();
        }
        if (total > MAX_C_PROJECT_CHARS) {
            throw new IllegalArgumentException("El C del proyecto, incluido el módulo generado desde bloques, supera 256 KiB.");
        }
        return Collections.unmodifiableMap(result);
    }
    public List<GameScene> getScenes() { return scenes; }
    public List<GameDataTable> getDataTables() { return dataTables; }
    public List<GameTile> getTiles() { return tiles; }

    public GameScene findScene(String sceneId) {
        for (GameScene scene : scenes) if (scene.getId().equals(sceneId)) return scene;
        return null;
    }

    public GameDataTable findDataTableById(String tableId) {
        if (tableId == null) return null;
        for (GameDataTable table : dataTables) if (table.getId().equals(tableId)) return table;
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
