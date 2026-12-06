package studio.gba.harness;

import studio.gba.core.GameEvent;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameScene;
import studio.gba.core.GameScriptCompiler;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectValidator;

/** Checks that script coordinates remain world-space values in exported bytecode. */
public final class ScriptWorldCoordinatesHarness {
    public static void main(String[] args) {
        String source = "setpos Caja 1200 700\nspawn Caja 1000 600";
        GameScriptCompiler.Program program = GameScriptCompiler.compile(source);
        check(program.instructions.get(0).value == 1200 && program.instructions.get(0).valueY == 700,
                "setpos must accept pixel coordinates beyond the display viewport.");
        check(program.instructions.get(1).value == 1000 && program.instructions.get(1).valueY == 600,
                "spawn must accept pixel coordinates beyond the display viewport.");

        GameProject project = GameProject.blank("Script world coordinates");
        GameScene scene = project.getStartScene();
        scene.setMapSize(240, 160);
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO, 0, 0));
        GameObject crate = GameObject.create(GameObject.Kind.DECORATION, 0, 0);
        crate.setName("Caja");
        scene.getObjects().add(crate);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                GameEvent.Action.RUN_SCRIPT, "A", "", source));

        GbaRomExporter exporter = new GbaRomExporter();
        byte[] rom = exporter.exportProject(project);
        check(new ProjectValidator().hasErrors(project) == false, "The world-coordinate project must pass validation.");
        check(exporter.validate(rom).isEmpty(), "The world-coordinate project must produce a valid ROM.");
        int sceneOffset = GbaRomExporter.GAME_DATA_OFFSET + GbaRomExporter.SCENES_OFFSET;
        int scriptOffset = sceneOffset + GbaRomExporter.EVENTS_OFFSET + 16;
        check((rom[scriptOffset] & 0xFF) == GameScriptCompiler.Op.SETPOS.id
                        && read32(rom, scriptOffset + 2) == ((1200 << 16) | 700),
                "SETPOS must encode both world coordinates without truncating them to eight bits.");
        check((rom[scriptOffset + 8] & 0xFF) == GameScriptCompiler.Op.SPAWN.id
                        && read32(rom, scriptOffset + 10) == ((1000 << 16) | 600),
                "SPAWN must encode both world coordinates without truncating them to eight bits.");
        rejects("setpos Caja 1920 0");
        rejects("spawn Caja 0 1280");
        System.out.println("ScriptWorldCoordinatesHarness: OK — world bounds and full-width ROM coordinates.");
    }

    private static void rejects(String source) {
        try {
            GameScriptCompiler.compile(source);
            throw new AssertionError("Out-of-world script coordinates must be rejected.");
        } catch (IllegalArgumentException expected) { }
    }

    private static int read32(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
