package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import app.gbafangame.editor.CompiledBpsExport;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class SceneTileFillHarness {
    public static void main(String[] args) throws Exception {
        GameProject project = GameProject.blank("Zona propia");
        GameScene scene = project.getStartScene();
        scene.setMapSize(60, 40);
        project.getTiles().add(GameTile.create("Camino"));
        project.getTiles().add(GameTile.create("Borde"));
        scene.setTileAt(32, 20, 2);
        scene.setTileAt(33, 21, 1);
        scene.setTileAt(30, 20, 2);
        int[] before = scene.getTileMap().clone();
        var exporter = new GbaRomExporter();
        byte[] baseline = exporter.exportProject(project);
        var area = TileRectangle.inside(60, 40, 33, 21, 31, 19);
        var change = SceneTileFill.apply(project, scene, area, 1);
        check(change != null && area.columns() == 3 && area.rows() == 3, "inclusive reversed corners");
        check(SceneTileFill.apply(project, scene, area, 1) == null, "same fill adds no undo");
        var codec = new ProjectCodec();
        var reopened = codec.decode(codec.encode(project));
        byte[] target = exporter.exportProject(reopened);
        int sceneAt = GbaRomExporter.GAME_DATA_OFFSET + 8 + GbaRomExporter.MAX_TILES * 36;
        int mapAt = GbaRomExporter.GAME_DATA_OFFSET + ByteBuffer.wrap(target).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(sceneAt + GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        byte[] expected = baseline.clone();
        for (int y = 19; y <= 21; y++) for (int x = 31; x <= 33; x++) expected[mapAt + y * 60 + x] = 1;
        check(Arrays.equals(target, expected), "only intended terrain bytes change in the exported GBA");
        Path dir = Path.of(args[0]);
        Path original = dir.resolve("own-base.gba"), edited = dir.resolve("own-edit.gba");
        Path patch = dir.resolve("own-edit.bps"), replay = dir.resolve("own-replay.gba");
        Files.write(original, baseline);
        Files.write(edited, target);
        CompiledBpsExport.export(original.toFile(), CompiledBpsExport.inspectReference(original.toFile()),
                edited.toFile(), patch.toFile());
        BpsPatch.apply(original.toFile(), patch.toFile(), replay.toFile());
        check(Arrays.equals(Files.readAllBytes(replay), expected), "BPS replays the authored ROM edit exactly");
        check(Arrays.equals(Files.readAllBytes(original), baseline), "original authored ROM untouched");
        check(change.undo() && !change.undo() && Arrays.equals(before, scene.getTileMap()), "one exact undo");
        check(SceneTileFill.apply(project, scene, area, 3) == null, "missing tile refused");
        check(TileRectangle.inside(60, 40, -1, 0, 1, 1) == null, "out-of-range refused");
        check(SceneTileFill.apply(project, scene, TileRectangle.inside(62, 40, 59, 0, 60, 0), 0) == null,
                "larger map selection refused");
        check(SceneTileFill.apply(GameProject.blank("Otro"), scene, area, 0) == null, "foreign scene refused");
        var erase = SceneTileFill.apply(project, scene, area, 0);
        check(erase != null && scene.getTileAt(32,20)==0 && scene.getTileAt(30,20)==2 && erase.undo(), "erase is reversible");
        var stale = SceneTileFill.apply(project, scene, area, 1);
        scene.setTileAt(32, 20, 2);
        var changed = scene.getTileMap().clone();
        check(!stale.undo() && Arrays.equals(changed, scene.getTileMap()), "later cell edit not overwritten");
        var resized = SceneTileFill.apply(project, scene, area, 1);
        scene.setMapSize(61, 40);
        check(!resized.undo(), "resized scene is not overwritten");
        System.out.println("STUDIO_PROJECT_RECTANGLE_SAVE_ROM_BPS_AND_UNDO_OK");
    }
    private static void check(boolean yes, String label) { if (!yes) throw new AssertionError(label); }
}
