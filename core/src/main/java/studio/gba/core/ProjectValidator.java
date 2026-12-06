package studio.gba.core;

import java.util.ArrayList;
import java.util.List;

public final class ProjectValidator {
    public enum Level { ERROR, WARNING }

    public static final class Issue {
        public final Level level;
        public final String message;
        public Issue(Level level, String message) { this.level = level; this.message = message; }
    }

    public List<Issue> validate(GameProject project) {
        List<Issue> issues = new ArrayList<>();
        if (project == null) {
            issues.add(new Issue(Level.ERROR, "No hay un proyecto para exportar."));
            return issues;
        }
        if (project.getName().trim().isEmpty()) issues.add(new Issue(Level.ERROR, "Escribe un nombre para el juego."));
        if (project.getScenes().isEmpty()) issues.add(new Issue(Level.ERROR, "Agrega al menos una escena."));
        if (project.getScenes().size() > 64) issues.add(new Issue(Level.ERROR, "El proyecto supera el límite de 64 escenas de esta versión."));
        if (project.getDataTables().size() > 64) issues.add(new Issue(Level.ERROR, "El proyecto supera el límite de 64 tablas de datos."));
        if (project.getTiles().size() > GameProject.MAX_TILES) issues.add(new Issue(Level.ERROR, "El proyecto supera el límite de 64 tiles del atlas GBA."));
        if (project.getStartScene() == null) issues.add(new Issue(Level.ERROR, "Selecciona una escena inicial válida."));
        int directionalAnimationCount = 0;

        for (GameTile tile : project.getTiles()) {
            if (tile.getName().trim().isEmpty()) issues.add(new Issue(Level.ERROR, "Hay un tile sin nombre."));
        }

        for (GameScene scene : project.getScenes()) {
            if (scene.getName().trim().isEmpty()) issues.add(new Issue(Level.ERROR, "Hay una escena sin nombre."));
            if (scene.getObjects().size() > 128) issues.add(new Issue(Level.ERROR, scene.getName() + " tiene más de 128 objetos."));
            if (scene.getEvents().size() > GbaRomExporter.MAX_EVENTS) {
                issues.add(new Issue(Level.ERROR, scene.getName() + " supera los 32 bloques de evento de la ROM."));
            }
            for (int tileIndex : scene.getTileMap()) {
                if (tileIndex < 0 || tileIndex > project.getTiles().size()) {
                    issues.add(new Issue(Level.ERROR, "El mapa de «" + scene.getName() + "» usa un tile que no existe."));
                    break;
                }
            }
            for (GameObject object : scene.getObjects()) {
                if (object.getWidth() < 1 || object.getHeight() < 1) {
                    issues.add(new Issue(Level.ERROR, object.getName() + " necesita un ancho y alto mayores que cero."));
                }
                if (object.getWidth() > GameProject.SCREEN_WIDTH || object.getHeight() > GameProject.SCREEN_HEIGHT) {
                    issues.add(new Issue(Level.ERROR, object.getName() + " supera el tamaño visible máximo de 240×160 píxeles."));
                }
                long objectRight = (long) object.getX() + Math.min(object.getWidth(), GameProject.SCREEN_WIDTH);
                long objectBottom = (long) object.getY() + Math.min(object.getHeight(), GameProject.SCREEN_HEIGHT);
                if (object.getX() < 0 || object.getY() < 0
                        || objectRight > scene.getMapPixelWidth() || objectBottom > scene.getMapPixelHeight()) {
                    issues.add(new Issue(Level.ERROR, object.getName() + " queda fuera de los límites del mapa de «" + scene.getName() + "»."));
                }
                if (object.getWalkFrames().size() > GameObject.MAX_WALK_FRAMES) {
                    issues.add(new Issue(Level.ERROR, object.getName() + " supera los dos fotogramas de caminata permitidos."));
                }
                boolean hasDirectionalAnimation = false;
                for (java.util.Map.Entry<GameObject.Direction, java.util.List<String>> entry : object.getDirectionalWalkFrames().entrySet()) {
                    if (entry.getValue().size() > GameObject.MAX_WALK_FRAMES) {
                        issues.add(new Issue(Level.ERROR, object.getName() + " supera los dos fotogramas de " + entry.getKey() + "."));
                    }
                    if (!entry.getValue().isEmpty()) hasDirectionalAnimation = true;
                }
                if (hasDirectionalAnimation) directionalAnimationCount++;
                if (object.isPlatformPhysics() && object.getKind() != GameObject.Kind.HERO) {
                    issues.add(new Issue(Level.ERROR, "Solo el Héroe puede activar la física de plataformas en esta versión."));
                }
                if (object.getKind() == GameObject.Kind.HERO && (object.getSpeed() < 1 || object.getSpeed() > 8)) {
                    issues.add(new Issue(Level.ERROR, "La velocidad de " + object.getName() + " debe estar entre 1 y 8 px por cuadro."));
                }
                if (object.getGravity() < 0 || object.getGravity() > 4) {
                    issues.add(new Issue(Level.ERROR, "La gravedad de " + object.getName() + " debe estar entre 0 y 4."));
                }
                if (object.getJumpStrength() < 1 || object.getJumpStrength() > 12) {
                    issues.add(new Issue(Level.ERROR, "La fuerza de salto de " + object.getName() + " debe estar entre 1 y 12."));
                }
                if (object.getAcceleration() < 1 || object.getAcceleration() > 4) {
                    issues.add(new Issue(Level.ERROR, "La aceleración de " + object.getName() + " debe estar entre 1 y 4."));
                }
            }
            for (GameEvent event : scene.getEvents()) {
                if (event.getAction() == GameEvent.Action.RUN_SCRIPT) {
                    try {
                        GameScriptCompiler.Program script = GameScriptCompiler.compile(event.getText());
                        int scriptCapacity = GameScriptCompiler.MAX_SCRIPT_BYTES
                                - (event.getCondition().comparesVariable() ? 2 : 0);
                        if (script.encodedSize() > scriptCapacity) {
                            issues.add(new Issue(Level.ERROR, "El script de «" + scene.getName() + "» y sus nombres de objeto superan "
                                    + scriptCapacity + " bytes disponibles en el bloque GBA."));
                        }
                        for (GameScriptCompiler.Instruction instruction : script.instructions) {
                            if (instruction.op == GameScriptCompiler.Op.SCENE && project.findSceneByNameOrId(instruction.scene) == null) {
                                issues.add(new Issue(Level.ERROR, "El script de «" + scene.getName() + "» apunta a una escena inexistente: " + instruction.scene));
                                break;
                            }
                            if ((instruction.op == GameScriptCompiler.Op.MOVE || instruction.op == GameScriptCompiler.Op.SETPOS
                                    || instruction.op == GameScriptCompiler.Op.SPAWN || instruction.op == GameScriptCompiler.Op.REMOVE)
                                    && scene.findObjectByNameOrId(instruction.key) == null) {
                                issues.add(new Issue(Level.ERROR, "El script de «" + scene.getName() + "» apunta a un objeto inexistente: " + instruction.key));
                                break;
                            }
                            if (instruction.op == GameScriptCompiler.Op.SPAWN
                                    && scene.findObjectByNameOrId(instruction.key).getKind() == GameObject.Kind.HERO) {
                                issues.add(new Issue(Level.ERROR, "El script de «" + scene.getName() + "» no puede crear copias del Héroe."));
                                break;
                            }
                        }
                    } catch (IllegalArgumentException invalid) {
                        issues.add(new Issue(Level.ERROR, "Script de «" + scene.getName() + "»: " + invalid.getMessage()));
                    }
                }
                if (event.getAction() == GameEvent.Action.GO_TO_SCENE && project.findScene(event.getValue()) == null) {
                    issues.add(new Issue(Level.ERROR, "Un evento intenta ir a una escena que no existe."));
                }
                if (event.getAction() == GameEvent.Action.SHOW_TEXT && event.getText().trim().isEmpty()) {
                    issues.add(new Issue(Level.WARNING, "Hay un diálogo sin texto en " + scene.getName() + "."));
                }
            }
        }
        if (directionalAnimationCount > 256) {
            issues.add(new Issue(Level.ERROR, "La ROM admite ciclos propios por dirección en hasta 256 objetos."));
        }
        for (GameDataTable table : project.getDataTables()) {
            if (table.getName().trim().isEmpty()) issues.add(new Issue(Level.ERROR, "Hay una tabla de datos sin nombre."));
            if (table.getFields().isEmpty()) issues.add(new Issue(Level.WARNING, table.getName() + " no tiene campos."));
            if (table.getRecords().size() > 2000) issues.add(new Issue(Level.ERROR, table.getName() + " supera los 2000 registros."));
            for (GameDataTable.Record record : table.getRecords()) {
                for (String field : table.getFields()) {
                    if (record.get(field).length() > 512) issues.add(new Issue(Level.WARNING, table.getName() + " tiene un valor demasiado largo en " + field + "."));
                }
            }
        }
        if (issues.isEmpty() && project.getScenes().size() == 1) {
            issues.add(new Issue(Level.WARNING, "El juego tiene una escena. Puedes añadir más desde el editor."));
        }
        return issues;
    }

    public boolean hasErrors(GameProject project) {
        for (Issue issue : validate(project)) if (issue.level == Level.ERROR) return true;
        return false;
    }
}
