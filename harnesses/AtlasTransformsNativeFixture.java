package studio.gba.core;

import java.nio.file.Files;
import app.gbafangame.editor.BpsPatch;
import java.nio.file.Path;

public final class AtlasTransformsNativeFixture {
    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]);
        var project = GameProject.blank("Giros y reflejos");
        var scene = project.getStartScene();
        scene.setMapSize(30, 20);
        var tile = GameTile.create("Marca asimétrica");
        tile.setColor("#0000ff");
        tile.setSpritePixels("0C1F" + "0".repeat(60));
        project.getTiles().add(tile);
        final int id = project.getTiles().size();
        scene.setTileAt(8, 8, id);
        scene.getObjects().add(GameObject.create(GameObject.Kind.HERO, 16, 24));
        var base = Files.write(root.resolve("origin.gba"), new GbaRomExporter().exportProject(project));
        var terrain = StudioRomTerrain.open(base.toFile());
        var transforms = new StudioRomTerrain.AtlasTransform[]{
            StudioRomTerrain.AtlasTransform.ROTATE_LEFT,
            StudioRomTerrain.AtlasTransform.HALF_TURN,
            StudioRomTerrain.AtlasTransform.MIRROR_MAIN_DIAGONAL,
            StudioRomTerrain.AtlasTransform.MIRROR_ANTI_DIAGONAL,
            StudioRomTerrain.AtlasTransform.SHIFT_LEFT,
            StudioRomTerrain.AtlasTransform.SHIFT_RIGHT,
            StudioRomTerrain.AtlasTransform.SHIFT_UP,
            StudioRomTerrain.AtlasTransform.SHIFT_DOWN
        };
        for (int i = 0; i < transforms.length; i++) {
            var draft = terrain.newDraft();
            draft.addAtlasArt(id, transforms[i].apply(draft.atlasIndices(id)));
            var patch = root.resolve("atlas-" + i + ".bps");
            terrain.preparePatch(draft, null, null).export(patch.toFile());
            BpsPatch.apply(base.toFile(), patch.toFile(), root.resolve("atlas-" + i + ".gba").toFile());
        }
    }
}
