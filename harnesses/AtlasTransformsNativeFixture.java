package studio.gba.core;

import java.nio.file.Files;
import java.util.Arrays;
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
        var donor = GameTile.create("Patrón rojo no visible en la escena");
        donor.setColor("#ff0000");
        donor.setSolid(!tile.isSolid());
        donor.setSpritePixels("0".repeat(56)+"C"+"0".repeat(6)+"F");
        project.getTiles().add(donor);
        byte[] original = new GbaRomExporter().exportProject(project);
        var base = Files.write(root.resolve("origin.gba"), original);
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
        var draft = terrain.newDraft();
        for (int[] pair : new int[][]{{id,id},{0,id},{id+1,0},{id+2,id}}) {
            try {
                draft.atlasCopyPreview(pair[0],pair[1]);
                throw new AssertionError("accepted invalid atlas copy");
            } catch (java.io.IOException expected) { /* guarded */ }
        }
        var preview=draft.atlasCopyPreview(id+1,id);
        if(preview[56]!=12||preview[63]!=15||draft.count()!=0||draft.canUndo())
            throw new AssertionError("copy preview must be detached");
        preview[56]=1;
        if(draft.atlasIndices(id+1)[56]!=12||draft.atlasIndices(id)[1]!=12)
            throw new AssertionError("preview aliases source/destination");
        draft.addAtlasArt(id,draft.atlasCopyPreview(id+1,id));
        var proposal=terrain.preparePatch(draft,null,null);
        if(proposal.atlasArtTiles!=1||proposal.atlasColors!=0||proposal.cells!=0)
            throw new AssertionError("copy changed more than destination artwork");
        var patch=root.resolve("atlas-copy.bps");
        var replay=root.resolve("atlas-copy.gba");
        proposal.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        int pixels=GbaRomExporter.GAME_DATA_OFFSET+8+(id-1)*36+4;
        byte[] expected=original.clone();
        Arrays.fill(expected,pixels,pixels+32,(byte)0);
        expected[pixels+28]=12;expected[pixels+31]=(byte)0xf0;
        if(!Arrays.equals(expected,Files.readAllBytes(replay))||!Arrays.equals(original,Files.readAllBytes(base))
                ||!draft.undo()||draft.count()!=0||draft.canUndo())
            throw new AssertionError("copy exact byte boundary / single undo");
        var updated=draft.atlasIndices(id+1);
        updated[0]=7;
        draft.addAtlasArt(id+1,updated);
        if(draft.atlasCopyPreview(id+1,id)[0]!=7||draft.atlasIndices(id)[0]!=0)
            throw new AssertionError("copy preview must use pending artwork, not original atlas");
        System.out.println("STUDIO_ATLAS_COPY_EXACT_DESTINATION_BPS_AND_UNDO_OK");
        verifyNudges(root, project, id, pixels);
    }

    private static void verifyNudges(Path root, GameProject project, int id, int pixels) throws Exception {
        var tile = project.getTiles().get(id-1);
        char[] ink="0".repeat(64).toCharArray();
        ink[1]='C'; // Unique blue anchor at (1, 0).
        for (int edge : new int[]{8,15,58,41}) ink[edge]='F';
        tile.setSpritePixels(new String(ink));
        byte[] original=new GbaRomExporter().exportProject(project);
        var base=Files.write(root.resolve("nudge-origin.gba"),original);
        var terrain=StudioRomTerrain.open(base.toFile());
        var modes=new StudioRomTerrain.AtlasTransform[]{
            StudioRomTerrain.AtlasTransform.NUDGE_LEFT, StudioRomTerrain.AtlasTransform.NUDGE_RIGHT,
            StudioRomTerrain.AtlasTransform.NUDGE_UP, StudioRomTerrain.AtlasTransform.NUDGE_DOWN
        };
        // Independent pixel destinations. -1 marks the clipped stroke.
        int[][] moved={{0,-1,14,57,40},{2,9,-1,59,42},{-1,0,7,50,33},{9,16,23,-1,49}};
        for(int i=0;i<modes.length;i++){
            var draft=terrain.newDraft();
            int[] source=draft.atlasIndices(id);
            int[] preview=modes[i].apply(source);
            int[] expectedIndices=new int[64];
            for(int k=0;k<moved[i].length;k++)
                if(moved[i][k]>=0)expectedIndices[moved[i][k]]=k==0?12:15;
            if(!Arrays.equals(preview,expectedIndices)||!Arrays.equals(source,draft.atlasIndices(id))
                    ||draft.count()!=0||draft.canUndo())
                throw new AssertionError("nudge should crop, preview and preserve source");
            draft.addAtlasArt(id,preview);
            var proposal=terrain.preparePatch(draft,null,null);
            if(proposal.atlasArtTiles!=1||proposal.atlasColors!=0||proposal.cells!=0)
                throw new AssertionError("nudge changed more than destination artwork");
            var patch=root.resolve("atlas-nudge-"+i+".bps");
            var replay=root.resolve("atlas-nudge-"+i+".gba");
            proposal.export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
            byte[] expected=original.clone();
            for(int b=0;b<32;b++)expected[pixels+b]=(byte)(expectedIndices[b*2]|(expectedIndices[b*2+1]<<4));
            if(!Arrays.equals(expected,Files.readAllBytes(replay))
                    ||!Arrays.equals(original,Files.readAllBytes(base))||!draft.undo()
                    ||!Arrays.equals(source,draft.atlasIndices(id))||draft.count()!=0||draft.canUndo())
                throw new AssertionError("nudge exact byte boundary / single undo");
        }
        System.out.println("STUDIO_ATLAS_FOUR_CROPPED_NUDGES_EXACT_BPS_AND_UNDO_OK");
    }
}
