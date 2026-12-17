package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Creates one authored fixture; checks Android-exported BPS against an independent byte oracle. */
public final class StudioTerrainDiagonalSafHarness {
    public static void main(String[] args)throws Exception{
        Path dir=Path.of(args[0]), base=dir.resolve("origin.gba");
        if(args.length==1){
            var project=GameProject.blank("Diagonal QA");
            var scene=project.getStartScene();
            scene.setMapSize(30,20);
            for(String color:new String[]{"#FF0000","#00FF00"}){
                var tile=GameTile.create(color);
                tile.setColor(color);tile.setSolid(false);tile.setFriction(0);
                project.getTiles().add(tile);
            }
            for(int x=4;x<=6;x++)for(int y=5;y<=7;y++)scene.setTileAt(x,y,2);
            scene.setTileAt(5,7,1);
            Files.write(base,new GbaRomExporter().exportProject(project));
            var terrain=StudioRomTerrain.open(base.toFile());
            var map=terrain.scenes().get(0);
            var draft=terrain.newDraft();
            var area=TileRectangle.inside(30,20,4,5,6,7);
            try{
                draft.preview(map,area,0);
                throw new AssertionError("default empty tile must not change the authored friction");
            }catch(java.io.IOException expected){
                if(!"El reemplazo cambiaría la colisión, fricción o rebote.".equals(expected.getMessage()))
                    throw expected;
            }
            if(draft.count()!=0||draft.previewTransform(map,area,StudioRomTerrain.Transform.MAIN_DIAGONAL)!=2)
                throw new AssertionError("diagonal preview must not mutate the empty draft");
            draft.addTransform(map,area,StudioRomTerrain.Transform.MAIN_DIAGONAL);
            draft.prepare().export(dir.resolve("oracle.bps").toFile());
            verify(base,dir.resolve("oracle.bps"),dir.resolve("oracle-replay.gba"));
        }else{
            verify(base,Path.of(args[1]),dir.resolve("device-replay.gba"));
            if(!Arrays.equals(Files.readAllBytes(Path.of(args[1])),Files.readAllBytes(dir.resolve("oracle.bps"))))
                throw new AssertionError("nonidentical deterministic Studio BPS");
        }
    }

    private static void verify(Path base,Path patch,Path replay)throws Exception{
        byte[] raw=Files.readAllBytes(base);
        int data=GbaRomExporter.GAME_DATA_OFFSET;
        var rom=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int map=data+rom.getInt(data+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        int old=map+7*30+5, moved=map+6*30+6;
        if(raw[old]!=1||raw[moved]!=2)throw new AssertionError("wrong fixture cells");
        byte[] expected=raw.clone();
        expected[old]=2;expected[moved]=1;
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        if(!Arrays.equals(expected,Files.readAllBytes(replay))||!Arrays.equals(raw,Files.readAllBytes(base)))
            throw new AssertionError("BPS differs outside exactly two intended cells, or base changed");
    }
}
