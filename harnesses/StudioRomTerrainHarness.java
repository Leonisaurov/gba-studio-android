package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class StudioRomTerrainHarness {
    private static final int DATA=GbaRomExporter.GAME_DATA_OFFSET;
    public static void main(String[] args)throws Exception{
        boolean swapOnly=args.length==2&&args[1].equals("swap");
        boolean outlineOnly=args.length==2&&args[1].equals("outline");
        boolean fillOnly=args.length==2&&args[1].equals("fill");
        boolean shiftOnly=args.length==2&&args[1].equals("shift");
        boolean repeatOnly=args.length==2&&args[1].equals("repeat");
        boolean rotateOnly=args.length==2&&args[1].equals("rotate");
        boolean mirrorOnly=args.length==2&&args[1].equals("mirror");
        GameProject project=GameProject.blank("Terreno propio");
        GameScene a=project.getStartScene(), b=new GameScene("second","Destino","#123456");
        a.setMapSize(30,20);b.setMapSize(65,41);project.getScenes().add(b);
        GameTile grass=GameTile.create("Pasto"), road=GameTile.create("Camino"), rock=GameTile.create("Roca");
        grass.setSolid(false);road.setSolid(false);rock.setSolid(true);
        grass.setFriction(0);road.setFriction(0);rock.setFriction(0);
        grass.setColor("#FF0000");road.setColor("#00FF00");rock.setColor("#0000FF");
        rock.setSpritePixels(fillOnly?"C1C0C0CCCCC00000000C0000"+"0".repeat(40):"0C1F"+"0".repeat(60));
        project.getTiles().add(grass);project.getTiles().add(road);project.getTiles().add(rock);
        a.setTileAt(2,4,1);a.setTileAt(3,4,1);a.setTileAt(17,12,3);
        b.setTileAt(31,37,1);b.setTileAt(32,37,swapOnly?2:1);b.setTileAt(31,38,1);b.setTileAt(32,38,3);
        if(mirrorOnly||rotateOnly||repeatOnly){
            b.setTileAt(31,36,1);b.setTileAt(32,36,2);
            b.setTileAt(31,37,2);b.setTileAt(32,37,2);
        }
        if(rotateOnly){
            for(int y=34;y<=36;y++)for(int x=40;x<=42;x++)b.setTileAt(x,y,2);
            b.setTileAt(41,36,1);
        }
        if(shiftOnly){
            for(int y=34;y<=36;y++)for(int x=30;x<=32;x++)b.setTileAt(x,y,2);
            b.setTileAt(30,34,1);
        }
        if(outlineOnly){
            for(int y=35;y<=37;y++)for(int x=28;x<=30;x++)b.setTileAt(x,y,1);
            b.setTileAt(29,36,3); // unchanged solid center
            b.setTileAt(31,35,3); // expanding border would reach solid terrain
            for(int y=29;y<=33;y++)for(int x=20;x<=24;x++)
                b.setTileAt(x,y,x==20||x==24||y==29||y==33?3:1);
        }
        for(int[] xy:new int[][]{{8,8},{9,8},{9,9},{10,10},{11,10},{8,7},{10,9}})
            b.setTileAt(xy[0],xy[1],xy[0]==10&&xy[1]==9?2:1);
        GameObject actor=GameObject.create(GameObject.Kind.HERO,16,24);
        a.getObjects().add(actor);
        b.getObjects().add(GameObject.create(GameObject.Kind.HERO,shiftOnly?288:256,shiftOnly?240:272));
        project.setStartSceneId(b.getId());
        a.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"A","","Sin cambios"));
        byte[] raw=new GbaRomExporter().exportProject(project);
        Path root=Path.of(args[0]);
        Path base=Files.write(root.resolve("origin.gba"),raw), patch=root.resolve("appearance.bps");
        Path replay=root.resolve("replay.gba");
        StudioRomTerrain terrain=StudioRomTerrain.open(base.toFile());
        require(terrain.scenes().size()==2&&terrain.tileCount()==3,"atlas read only");
        var scene=terrain.scenes().get(1);
        require(scene.width==65&&scene.height==41&&scene.tile(32,38)==3,"second scene");
        require(terrain.preview(scene).cell(32,38).collision==1,"solid preview");
        if(fillOnly){
            verifyAtlasFill(root,base,raw,terrain,scene);
            return;
        }
        if(swapOnly){
            verifySwap(root,base,raw,terrain,scene);
            return;
        }
        if(mirrorOnly){
            verifyMirror(root,base,raw,terrain,scene);
            return;
        }
        if(shiftOnly){
            verifyShift(root,base,raw,terrain,scene);
            return;
        }
        if(repeatOnly){
            verifyRepeat(root,base,raw,terrain,scene);
            return;
        }
        if(rotateOnly){
            verifyRotate(root,base,raw,terrain,scene);
            verifyDiagonal(root,base,raw,terrain,scene);
            return;
        }
        if(outlineOnly){
            verifyOutline(root,base,raw,terrain,scene);
            verifyInterior(root,base,raw,terrain,scene);
            verifyChecker(root,base,raw,terrain,scene);
            return;
        }
        Files.write(patch,new byte[]{5,6,7});
        reject(()->terrain.plan(scene,TileRectangle.inside(65,41,31,37,32,38),2),"mixed solid/non-solid");
        reject(()->terrain.plan(scene,TileRectangle.inside(65,41,31,37,32,37),1),"no-op");
        reject(()->terrain.plan(scene,TileRectangle.inside(65,41,31,37,32,37),0),"empty uses ordinary friction");
        reject(()->terrain.plan(scene,TileRectangle.inside(65,41,31,37,32,37),4),"tile outside atlas");
        require(Arrays.equals(Files.readAllBytes(patch),new byte[]{5,6,7}),"no patch on failed preview");
        var top=TileRectangle.inside(65,41,32,37,31,37);
        var edit=terrain.plan(scene,top,2);
        require(edit.changed==2,"both corners and count");
        edit.export(patch.toFile());
        byte[] patchOk=Files.readAllBytes(patch);
        byte[] expected=raw.clone();
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        expected[map+37*65+31]=expected[map+37*65+32]=2;
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        require(Arrays.equals(expected,Files.readAllBytes(replay)),"exact two landscape bytes, all object/script/runtime bytes intact");
        require(Arrays.equals(raw,Files.readAllBytes(base))&&scene.tile(31,37)==1,"source and preview not mutated");
        require(StudioRomTerrain.open(replay.toFile()).scenes().get(1).tile(31,37)==2,"reopen patched authored ROM with same verified runtime");
        reject(()->edit.export(base.toFile()),"dest aliases original");
        require(Arrays.equals(raw,Files.readAllBytes(base)),"same-path rejection");
        byte[] foreign=raw.clone();foreign[0xc0]^=1;
        Files.write(base,foreign);
        reject(()->StudioRomTerrain.open(base.toFile()),"same signature but different runtime");
        reject(()->edit.export(patch.toFile()),"changed source after preview");
        require(Arrays.equals(Files.readAllBytes(patch),patchOk),"stale source cannot clobber existing BPS");
        byte[] bad=raw.clone();bad[map]=127;Files.write(base,bad);
        reject(()->StudioRomTerrain.open(base.toFile()),"unknown tile ID anywhere in parsed map");
        bad=raw.clone();bad[head+GbaRomExporter.MAP_DATA_OFFSET_FIELD]^=1;Files.write(base,bad);
        reject(()->StudioRomTerrain.open(base.toFile()),"aliased map offset");
        Files.write(base,raw); // The optional stock mGBA probe consumes the authored base and exact replay.
        try(var files=Files.list(root)){require(files.count()==3,"only base, BPS and replay; no residues");}
        var draft=terrain.newDraft();
        var first=terrain.scenes().get(0);
        draft.add(first,TileRectangle.inside(30,20,2,4,3,4),2);
        var proposed=draft.rasterSelection(scene,top,2);
        int proposedPixel=37*8*520+31*8;
        require(proposed.render()[proposedPixel]==0xff00ff00,"proposal draws selected replacement");
        require(draft.count()==2&&draft.tile(scene,31,37)==1
                &&draft.raster(scene).render()[proposedPixel]==0xffff0000,
                "proposal does not modify draft");
        reject(()->draft.rasterSelection(scene,TileRectangle.inside(65,41,31,37,32,38),2),"proposal rejects a mixed material");
        draft.add(scene,top,2);
        var erase=draft.rasterSelection(scene,top,1);
        require(erase.render()[proposedPixel]==0xffff0000&&draft.count()==4
                &&proposed.render()[proposedPixel]==0xff00ff00,"proposal replaces only its snapshot");
        System.out.println("STUDIO_TERRAIN_PROPOSAL_DRAWN_WITHOUT_MUTATING_DRAFT_OK");
        require(draft.count()==4&&draft.tile(first,2,4)==2&&draft.tile(scene,31,37)==2,"both scenes in one draft");
        var pixels=draft.raster(scene);
        require(pixels.width()==520&&pixels.height()==328,"native pixel size per tile");
        int[] drawn=pixels.render();int roadPixel=37*8*520+31*8, rockPixel=38*8*520+32*8;
        int[] originalPixels=terrain.newDraft().raster(scene).render();
        for(int y=0;y<8;y++)for(int x=0;x<16;x++){
            int at=roadPixel+y*520+x;
            require(drawn[at]==0xff00ff00&&originalPixels[at]==0xffff0000,"exact 128 preview pixels");
        }
        require(drawn[rockPixel]==drawn[0]&&drawn[rockPixel+1]==0xff0000ff&&
                drawn[rockPixel+2]==0xff211839&&drawn[rockPixel+3]==0xfffff7e7,"blank, custom, even and odd palette nibbles");
        var rockSwatch=terrain.tileSwatch(scene,3);
        var emptySwatch=terrain.tileSwatch(scene,0);
        for(int j=0;j<8;j++)for(int i=0;i<8;i++){
            require(rockSwatch[j*8+i]==drawn[rockPixel+j*520+i],"picker swatch matches scene raster");
            require(emptySwatch[j*8+i]==drawn[0],"empty tile uses scene background");
        }
        require(terrain.tileSwatch(first,0)[0]!=emptySwatch[0],"transparent samples follow the chosen scene");
        rockSwatch[0]=42;
        require(terrain.tileSwatch(scene,3)[0]==drawn[rockPixel],"preview cannot mutate atlas");
        try{terrain.tileSwatch(scene,4);throw new AssertionError("outside atlas");}
        catch(IllegalArgumentException expectedTile){}
        System.out.println("STUDIO_TERRAIN_PICKER_MATCHES_RASTER_AND_PRESERVES_ATLAS_OK");
        var undesired=StudioRomTerrain.open(base.toFile());
        try{draft.raster(undesired.scenes().get(1));throw new AssertionError("foreign preview");}
        catch(IllegalArgumentException expectedForeign){}
        var frozen=draft.prepare();
        draft.add(first,TileRectangle.inside(30,20,2,4,2,4),1);
        require(draft.count()==3&&draft.undo()&&draft.count()==4,"overlap restore and undo preserve previous edit");
        int before=draft.count();
        reject(()->draft.add(scene,TileRectangle.inside(65,41,31,37,32,38),2),"mixed material add refused atomically");
        require(draft.count()==before&&draft.undo()&&draft.count()==2,"failed add creates no history");
        require(draft.undo()&&draft.count()==0&&!draft.undo(),"separate actions have separate undo");
        reject(draft::prepare,"empty after undo");
        require(draft.raster(scene).render()[roadPixel]==0xffff0000&&pixels.render()[roadPixel]==0xff00ff00,
                "undo updates new snapshot; old snapshot remains immutable");
        System.out.println("STUDIO_TERRAIN_RASTER_PALETTE_TRANSPARENCY_AND_FROZEN_DRAFT_OK");
        int firstHead=DATA+GbaRomExporter.SCENES_OFFSET;
        int firstMap=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
             .getInt(firstHead+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        expected[firstMap+4*30+2]=expected[firstMap+4*30+3]=2;
        Path multi=root.resolve("two-scenes.bps"),multiReplay=root.resolve("two-scenes.gba");
        frozen.export(multi.toFile());
        BpsPatch.apply(base.toFile(),multi.toFile(),multiReplay.toFile());
        require(Arrays.equals(expected,Files.readAllBytes(multiReplay)),"frozen patch changes exactly four map bytes in two scenes");
        require(Arrays.equals(raw,Files.readAllBytes(base)),"two-scene base remained intact");
        var mixed=TileRectangle.inside(65,41,31,37,32,38);
        var selective=terrain.newDraft();
        require(selective.preview(scene,mixed,2,1)==3,"replace only the sampled grass, not the rock");
        int[] selectiveRaster=selective.rasterSelection(scene,mixed,2,1).render();
        require(selectiveRaster[roadPixel]==0xff00ff00&&selectiveRaster[rockPixel+1]==0xff0000ff&&
                selective.count()==0,"preview renders only eligible cells and does not edit");
        reject(()->selective.add(scene,mixed,2,3),"selected solid material cannot become walkable");
        reject(()->selective.add(scene,mixed,2,0),"no empty cells in this area");
        require(selective.count()==0&&!selective.canUndo(),"negative selections are atomic");
        selective.add(scene,mixed,2,1);
        require(selective.count()==3&&selective.tile(scene,32,38)==3,"three selected cells become road");
        var selectivePatch=root.resolve("selective.bps");
        var selectiveReplay=root.resolve("selective.gba");
        selective.prepare().export(selectivePatch.toFile());
        BpsPatch.apply(base.toFile(),selectivePatch.toFile(),selectiveReplay.toFile());
        byte[] expectedSelective=raw.clone();
        expectedSelective[map+37*65+31]=expectedSelective[map+37*65+32]=expectedSelective[map+38*65+31]=2;
        require(Arrays.equals(expectedSelective,Files.readAllBytes(selectiveReplay)),"only exact targeted map bytes change");
        require(selective.preview(scene,mixed,1,2)==3,"matching uses current draft, not original");
        require(selective.undo()&&selective.count()==0&&selective.tile(scene,31,38)==1,"selective fill undoes at once");
        System.out.println("STUDIO_SELECTIVE_TERRAIN_FILL_PREVIEW_EXACT_BPS_AND_UNDO_OK");
        var eyedropper=terrain.newDraft();
        var pickedCell=TileRectangle.inside(65,41,31,37,31,37);
        var destination=TileRectangle.inside(65,41,32,37,32,37);
        eyedropper.add(scene,pickedCell,2,null);
        int[] pendingRaster=eyedropper.rasterSelection(scene,pickedCell,1,null).render();
        require(pendingRaster[roadPixel]==0xffff0000 && eyedropper.raster(scene).render()[roadPixel]==0xff00ff00,
                "preview color differs from actual draft at sampled cell");
        int sampledTile=eyedropper.tile(scene,31,37);
        require(sampledTile==2&&eyedropper.count()==1,"sample reads applied draft tile without editing it");
        eyedropper.add(scene,destination,sampledTile,null);
        Path eyedropperPatch=root.resolve("sample-tile.bps"),eyedropperReplay=root.resolve("sample-tile.gba");
        eyedropper.prepare().export(eyedropperPatch.toFile());
        BpsPatch.apply(base.toFile(),eyedropperPatch.toFile(),eyedropperReplay.toFile());
        byte[] expectedSample=raw.clone();
        expectedSample[map+37*65+31]=expectedSample[map+37*65+32]=2;
        require(Arrays.equals(expectedSample,Files.readAllBytes(eyedropperReplay))
                &&Arrays.equals(raw,Files.readAllBytes(base)),"sample/paint modifies only two map bytes in BPS");
        require(eyedropper.undo()&&eyedropper.count()==1&&eyedropper.tile(scene,31,37)==2
                &&eyedropper.tile(scene,32,37)==1,"undo reverts paint but keeps sampled prior edit");
        System.out.println("STUDIO_TERRAIN_SAMPLE_APPLIED_DRAFT_IGNORES_PENDING_PREVIEW_EXACT_BPS_OK");
        var connected=terrain.newDraft();
        var region=TileRectangle.inside(65,41,11,10,8,8);
        require(connected.preview(scene,region,2,1)==5&&connected.previewConnected(scene,region,2,8,8)==3,
                "diagonal-only matches excluded from seed component");
        require(connected.previewConnected(scene,region,2,11,10)==2,"opposite seed finds separate island");
        reject(()->connected.addConnected(scene,region,2,8,7),"outside seed");
        reject(()->connected.addConnected(scene,region,3,8,8),"physical flags immutable");
        reject(()->connected.addConnected(scene,region,1,8,8),"no-op");
        int[] connectedRaster=connected.rasterConnected(scene,region,2,8,8).render();
        require(connectedRaster[8*8*520+8*8]==0xff00ff00
                &&connectedRaster[10*8*520+10*8]==0xffff0000
                &&connectedRaster[7*8*520+8*8]==0xffff0000
                &&connected.count()==0&&!connected.canUndo(),"preview shows bounded fill without changing draft");
        var bridge=TileRectangle.inside(65,41,10,9,10,9);
        connected.add(scene,bridge,1);
        require(connected.previewConnected(scene,region,2,8,8)==6,"fill follows current draft through edited bridge");
        require(connected.undo(),"bridge restored before patch export");
        connected.addConnected(scene,region,2,8,8);
        var connectedPatch=root.resolve("connected.bps");
        var connectedReplay=root.resolve("connected.gba");
        connected.prepare().export(connectedPatch.toFile());
        BpsPatch.apply(base.toFile(),connectedPatch.toFile(),connectedReplay.toFile());
        byte[] connectedExpected=raw.clone();
        connectedExpected[map+8*65+8]=connectedExpected[map+8*65+9]=connectedExpected[map+9*65+9]=2;
        require(Arrays.equals(connectedExpected,Files.readAllBytes(connectedReplay))
                &&Arrays.equals(raw,Files.readAllBytes(base)),"exact three bytes, including unchanged islands");
        require(connected.undo()&&connected.count()==0&&!connected.canUndo(),"single undo for whole connected region");
        System.out.println("STUDIO_CONNECTED_TERRAIN_FILL_EXACT_BPS_DRAFT_AND_BOUNDARIES_OK");
        var background=terrain.newDraft();
        final String proposedBg="#E8B028";
        final int proposedWord=29|22<<5|5<<10;
        int oldColor=background.backgroundArgb(scene);
        var colorPreview=background.rasterBackground(scene,proposedBg);
        require(colorPreview.render()[0]==0xffefb529&&background.backgroundArgb(scene)==oldColor
                &&colorPreview.render()[roadPixel]==0xffff0000&&!background.canUndo(),"changed transparent pixels only in preview");
        reject(()->background.addBackground(scene,"#123"),"invalid RGB must not default to white");
        reject(()->background.addBackground(scene,"#153751"),"same quantized RGB must not create a change");
        background.addBackground(scene,proposedBg);
        require(background.backgroundArgb(first)!=background.backgroundArgb(scene)
                &&background.tileSwatch(scene,0)[0]==colorPreview.render()[0],"matching swatch in current scene only");
        var backgroundOnly=terrain.preparePatch(background,null,null);
        require(backgroundOnly.cells==0&&backgroundOnly.backgrounds==1,"background-only admitted in combined review path");
        background.add(scene,top,2);
        var combinedBg=terrain.preparePatch(background,null,null);
        require(combinedBg.cells==2&&combinedBg.backgrounds==1,"combined tile and background counts");
        require(background.undo()&&background.count()==1&&background.backgroundArgb(scene)==0xffefb529,
                "undo tile retains earlier background");
        require(background.undo()&&background.count()==0&&background.backgroundArgb(scene)==oldColor,
                "undo background restores exact original color even after freezing export");
        var bgPatch=root.resolve("background.bps");
        var bgReplay=root.resolve("background.gba");
        backgroundOnly.export(bgPatch.toFile());
        BpsPatch.apply(base.toFile(),bgPatch.toFile(),bgReplay.toFile());
        byte[] bgExpected=raw.clone();
        bgExpected[head]=(byte)proposedWord;bgExpected[head+1]=(byte)(proposedWord>>>8);
        require(Arrays.equals(bgExpected,Files.readAllBytes(bgReplay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "real BPS modifies only the selected scene's 16-bit background");
        combinedBg.export(bgPatch.toFile());
        Path bgCombinedReplay=root.resolve("background-combined.gba");
        BpsPatch.apply(base.toFile(),bgPatch.toFile(),bgCombinedReplay.toFile());
        bgExpected[map+37*65+31]=bgExpected[map+37*65+32]=2;
        require(Arrays.equals(bgExpected,Files.readAllBytes(bgCombinedReplay)),"same reviewed BPS combines both tables");
        System.out.println("STUDIO_BACKGROUND_ONLY_AND_TERRAIN_COMBINED_EXACT_BPS_UNDO_OK");
        var colors=terrain.newDraft();
        require(!terrain.canRecolorTile(0)&&terrain.canRecolorTile(3),"atlas slot 12 only");
        reject(()->colors.addAtlasColor(0,"#FF00FF"),"empty tile has no atlas record");
        reject(()->colors.addAtlasColor(3,"#0000FA"),"same quantized blue");
        reject(()->colors.addAtlasColor(3,"cyan"),"invalid color");
        var previewAtlas=colors.rasterAtlasColor(scene,3,"#FF00FF");
        require(previewAtlas.render()[rockPixel+1]==0xffff00ff
                &&previewAtlas.render()[rockPixel+2]==drawn[rockPixel+2]
                &&colors.count()==0&&!colors.canUndo(),"preview updates only slot 12, not adjacent palette pixels");
        colors.addAtlasColor(3,"#FF00FF");
        require(colors.raster(first).render()[12*8*240+17*8+1]==0xffff00ff
                &&colors.tileSwatch(scene,3)[1]==0xffff00ff,"one color shared by separate scenes");
        var atlasOnly=terrain.preparePatch(colors,null,null);
        require(atlasOnly.cells==0&&atlasOnly.backgrounds==0&&atlasOnly.atlasColors==1,"review counts atlas explicitly");
        colors.addBackground(scene,proposedBg);
        var atlasAndBackground=terrain.preparePatch(colors,null,null);
        require(atlasAndBackground.backgrounds==1&&atlasAndBackground.atlasColors==1
                &&colors.undo()&&colors.undo()&&colors.count()==0,"two undo steps, frozen copies unaffected");
        var atlasPatch=root.resolve("atlas.bps");var atlasReplay=root.resolve("atlas.gba");
        atlasOnly.export(atlasPatch.toFile());
        BpsPatch.apply(base.toFile(),atlasPatch.toFile(),atlasReplay.toFile());
        byte[] atlasExpected=raw.clone();
        // Magenta and blue differ only in the lower RGB555 byte.
        atlasExpected[DATA+8+2*36]=31;
        require(Arrays.equals(atlasExpected,Files.readAllBytes(atlasReplay))
                &&Arrays.equals(raw,Files.readAllBytes(base)),"exact atlas word; physics, art nibbles, maps and events untouched");
        atlasAndBackground.export(atlasPatch.toFile());
        var mixedAtlas=root.resolve("atlas-combined.gba");
        BpsPatch.apply(base.toFile(),atlasPatch.toFile(),mixedAtlas.toFile());
        atlasExpected[head]=(byte)proposedWord;atlasExpected[head+1]=(byte)(proposedWord>>>8);
        require(Arrays.equals(atlasExpected,Files.readAllBytes(mixedAtlas)),"atlas and scene background compose");
        System.out.println("STUDIO_SHARED_ATLAS_CUSTOM_COLOR_EXACT_BPS_AND_UNDO_OK");
        var artwork=terrain.newDraft();
        int[] ink=artwork.atlasIndices(3);
        require(ink[0]==0&&ink[1]==12&&ink[2]==1&&ink[3]==15,"exact high and low nibbles in author sprite");
        reject(()->artwork.addAtlasArt(0,ink),"no art for empty tile");
        reject(()->artwork.addAtlasArt(3,ink),"no-op art rejected");
        int[] invalid=ink.clone();invalid[0]=5;invalid[63]=16;
        reject(()->artwork.addAtlasArt(3,invalid),"late invalid palette index is atomic");
        require(artwork.count()==0&&!artwork.canUndo(),"all rejected changes leave the transaction untouched");
        ink[0]=5;ink[3]=0;
        artwork.addAtlasArt(3,ink);
        ink[0]=1;
        require(artwork.atlasIndices(3)[0]==5&&artwork.atlasIndices(3)[1]==12
                &&artwork.atlasIndices(3)[2]==1&&artwork.atlasIndices(3)[3]==0,"shared draft doesn't retain input array");
        require(artwork.raster(scene).render()[rockPixel]==artwork.atlasInk(scene,3,5)
                &&artwork.raster(scene).render()[rockPixel+3]==artwork.backgroundArgb(scene)
                &&artwork.raster(first).render()[12*8*240+17*8]==artwork.atlasInk(first,3,5),"same art in two scenes and exact transparent fallback");
        var artOnly=terrain.preparePatch(artwork,null,null);
        require(artOnly.cells==0&&artOnly.atlasArtTiles==1&&artwork.count()==1,"two bytes reported as one drawing");
        artwork.addAtlasColor(3,"#FF00FF");
        var artAndColor=terrain.preparePatch(artwork,null,null);
        require(artAndColor.atlasArtTiles==1&&artAndColor.atlasColors==1
                &&artwork.undo()&&artwork.undo()&&artwork.count()==0,"one undo per drawing and color");
        var artPatch=root.resolve("art.bps");var artReplay=root.resolve("art.gba");
        artOnly.export(artPatch.toFile());
        BpsPatch.apply(base.toFile(),artPatch.toFile(),artReplay.toFile());
        byte[] artExpected=raw.clone();int artOffset=DATA+8+2*36+4;
        artExpected[artOffset]=(byte)0xc5;artExpected[artOffset+1]=1;
        require(Arrays.equals(artExpected,Files.readAllBytes(artReplay))
                &&Arrays.equals(raw,Files.readAllBytes(base)),"exact packed sprite art only, base and neighbor nibbles unchanged");
        artAndColor.export(artPatch.toFile());
        var mixedArt=root.resolve("art-combined.gba");
        BpsPatch.apply(base.toFile(),artPatch.toFile(),mixedArt.toFile());
        artExpected[artOffset-4]=31;
        require(Arrays.equals(artExpected,Files.readAllBytes(mixedArt)),"sprite and custom RGB color compose");
        System.out.println("STUDIO_ATLAS_8X8_ART_EXACT_PACKED_BPS_UNDO_AND_COMPOSITION_OK");
        var rotation=StudioRomTerrain.AtlasTransform.ROTATE_RIGHT;
        var mirrorX=StudioRomTerrain.AtlasTransform.MIRROR_X;
        var mirrorY=StudioRomTerrain.AtlasTransform.MIRROR_Y;
        int[] original=artwork.atlasIndices(3), clockwise=rotation.apply(original);
        require(clockwise[15]==12&&clockwise[23]==1&&clockwise[31]==15&&clockwise[1]==0,
                "clockwise rotation including transparent lanes");
        require(Arrays.equals(original,rotation.apply(rotation.apply(rotation.apply(clockwise))))
                &&Arrays.equals(original,mirrorX.apply(mirrorX.apply(original)))
                &&Arrays.equals(original,mirrorY.apply(mirrorY.apply(original)))
                &&Arrays.equals(rotation.apply(clockwise),mirrorY.apply(mirrorX.apply(original))),
                "four turns and both mirror identities");
        int[] horizontal=mirrorX.apply(original),vertical=mirrorY.apply(original);
        require(horizontal[6]==12&&horizontal[5]==1&&horizontal[4]==15
                &&vertical[57]==12&&vertical[58]==1&&vertical[59]==15,"directions and original preserved");
        artwork.addAtlasArt(3,clockwise);
        var turnPatch=root.resolve("turn.bps");var turnReplay=root.resolve("turn.gba");
        terrain.preparePatch(artwork,null,null).export(turnPatch.toFile());
        BpsPatch.apply(base.toFile(),turnPatch.toFile(),turnReplay.toFile());
        byte[] turnExpected=raw.clone();Arrays.fill(turnExpected,artOffset,artOffset+32,(byte)0);
        turnExpected[artOffset+7]=(byte)0xc0;
        turnExpected[artOffset+11]=0x10;
        turnExpected[artOffset+15]=(byte)0xf0;
        require(Arrays.equals(turnExpected,Files.readAllBytes(turnReplay))
                &&Arrays.equals(raw,Files.readAllBytes(base)),"rotated packed indices match exact BPS replay");
        require(artwork.count()==1&&artwork.undo()&&Arrays.equals(original,artwork.atlasIndices(3))
                &&artwork.count()==0,"transform is a single drawing undo");
        var left=StudioRomTerrain.AtlasTransform.ROTATE_LEFT;
        var half=StudioRomTerrain.AtlasTransform.HALF_TURN;
        var diagonal=StudioRomTerrain.AtlasTransform.MIRROR_MAIN_DIAGONAL;
        var anti=StudioRomTerrain.AtlasTransform.MIRROR_ANTI_DIAGONAL;
        require(Arrays.equals(original,left.apply(clockwise))
                &&Arrays.equals(rotation.apply(clockwise),half.apply(original))
                &&Arrays.equals(original,diagonal.apply(diagonal.apply(original)))
                &&Arrays.equals(original,anti.apply(anti.apply(original))),"inverse and diagonal identities");
        var shiftLeft=StudioRomTerrain.AtlasTransform.SHIFT_LEFT;
        var shiftRight=StudioRomTerrain.AtlasTransform.SHIFT_RIGHT;
        var shiftUp=StudioRomTerrain.AtlasTransform.SHIFT_UP;
        var shiftDown=StudioRomTerrain.AtlasTransform.SHIFT_DOWN;
        int[] corners=new int[64];
        corners[0]=12;corners[7]=1;corners[56]=15;corners[63]=2;
        require(shiftLeft.apply(corners)[7]==12&&shiftRight.apply(corners)[0]==1
                &&shiftUp.apply(corners)[56]==12&&shiftDown.apply(corners)[0]==15,
                "each direction wraps around the tile, not the whole atlas");
        require(Arrays.equals(corners,shiftRight.apply(shiftLeft.apply(corners)))
                &&Arrays.equals(corners,shiftDown.apply(shiftUp.apply(corners))),"shift inverse identities");
        var extraTransforms=java.util.List.of(left,half,diagonal,anti,shiftLeft,shiftRight,shiftUp,shiftDown);
        // The authored tile starts with colors c,1,f in pixels 1,2,3. This
        // independent table gives destinations in row-major pixel coordinates.
        int[][] destinations={{48,40,32},{62,61,60},{8,16,24},{55,47,39},
                {0,1,2},{2,3,4},{57,58,59},{9,10,11}};
        for(int i=0;i<extraTransforms.size();i++){
            var action=extraTransforms.get(i);
            var art=terrain.newDraft();
            for(int source=0;source<64;source++){
                int[] pixel=new int[64];pixel[source]=15;
                int[] output=action.apply(pixel);
                require(Arrays.stream(output).sum()==15&&pixel[source]==15,"index and input preserved");
            }
            art.addAtlasArt(3,action.apply(original));
            var extraPatch=terrain.preparePatch(art,null,null);
            require(extraPatch.atlasArtTiles==1&&extraPatch.cells==0&&extraPatch.atlasColors==0,
                    "transform touches one tile, not terrain or palette");
            var outPatch=root.resolve("atlas-extra-"+i+".bps");
            var outRom=root.resolve("atlas-extra-"+i+".gba");
            extraPatch.export(outPatch.toFile());
            BpsPatch.apply(base.toFile(),outPatch.toFile(),outRom.toFile());
            byte[] extraExpected=raw.clone();Arrays.fill(extraExpected,artOffset,artOffset+32,(byte)0);
            int[] inks={12,1,15};
            for(int j=0;j<inks.length;j++){
                int dst=destinations[i][j];
                extraExpected[artOffset+dst/2]|=(byte)(inks[j]<<((dst&1)*4));
            }
            require(Arrays.equals(extraExpected,Files.readAllBytes(outRom)),"exact packed BPS: "+action);
            require(art.count()==1&&art.undo()&&art.count()==0&&!art.undo()
                    &&Arrays.equals(original,art.atlasIndices(3)),"one undo restores art: "+action);
        }
        require(Arrays.equals(raw,Files.readAllBytes(base)),"atlas transforms never edit base");
        System.out.println("STUDIO_ATLAS_TRANSFORMS_EXACT_INDICES_BPS_AND_UNDO_OK");
        var bounded=terrain.newDraft();
        var unit=TileRectangle.inside(30,20,2,4,2,4);
        for(int k=0;k<24;k++)bounded.add(first,unit,k%2==0?2:1);
        reject(()->bounded.add(first,unit,2),"history bounded");
        require(bounded.undo(),"history can be freed");
        bounded.add(first,unit,1);
        System.out.println("STUDIO_IMPORTED_DRAFT_TWO_SCENES_EXACT_BPS_ATOMIC_UNDO_OK");
        System.out.println("STUDIO_AUTHORED_ROM_IMPORT_RECTANGLE_EXPORT_NO_PROJECT_NEEDED_OK");
    }
    private static void verifyAtlasFill(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                        StudioRomTerrain.Scene scene)throws Exception{
        var draft=terrain.newDraft();
        int[] original=draft.atlasIndices(3);
        var connected=StudioRomTerrain.AtlasFill.CONNECTED;
        var replace=StudioRomTerrain.AtlasFill.SAME_INDEX;
        var single=StudioRomTerrain.AtlasFill.PIXEL;
        int[] expected=original.clone();
        for(int pixel:new int[]{0,2,8,9,10})expected[pixel]=5;
        int[] staged=connected.apply(original,0,5);
        require(Arrays.equals(expected,staged)&&original[0]==12&&staged[19]==12
                &&staged[4]==12&&staged[7]==12,"component skips diagonal, wall and opposite edge");
        int[] fullTest=new int[64];
        require(Arrays.stream(connected.apply(fullTest,63,15)).allMatch(index->index==15),"queue fits whole tile");
        int[] one=single.apply(original,0,5);
        require(one[0]==5&&one[8]==12&&one[7]==12,"single-pixel mode unchanged");
        int[] noop=replace.apply(staged,0,5);
        require(noop!=staged&&Arrays.equals(noop,staged),"same color returns independent unchanged snapshot");
        int[] invalid=staged.clone();invalid[63]=16;
        try{connected.apply(invalid,0,5);throw new AssertionError("invalid source");}
        catch(IllegalArgumentException accepted){}
        try{connected.apply(staged,-1,5);throw new AssertionError("invalid seed");}
        catch(IllegalArgumentException accepted){}
        require(draft.count()==0&&!draft.canUndo(),"staged operations never mutate draft");

        for(int pixel:new int[]{4,6,7,19})expected[pixel]=0;
        int[] erased=replace.apply(staged,7,0);
        require(Arrays.equals(erased,expected),"replace uses current staged palette, including transparent target");
        draft.addAtlasArt(3,erased);
        var frozen=terrain.preparePatch(draft,null,null);
        require(frozen.atlasArtTiles==1&&frozen.cells==0&&frozen.atlasColors==0
                &&terrain.preview(scene).cell(32,38).collision==1,"one drawing with no map or physics edits");
        require(draft.undo()&&draft.count()==0&&!draft.canUndo()&&Arrays.equals(original,draft.atlasIndices(3)),
                "undo restores the complete pre-edit tile");
        Path patch=root.resolve("fill.bps"), replay=root.resolve("fill.gba");
        frozen.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        byte[] exact=raw.clone();
        int offset=DATA+8+2*36+4;
        exact[offset]=0x15;exact[offset+1]=0x05;exact[offset+2]=0;
        exact[offset+3]=0;exact[offset+4]=0x55;exact[offset+5]=0x05;
        exact[offset+9]=0;
        require(Arrays.equals(exact,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "exact replay touches only expected packed nibbles; base is immutable");
        System.out.println("STUDIO_ATLAS_FILL_CONNECTED_REPLACE_EXACT_PACKED_ART_AND_UNDO_OK");

        var exchange=StudioRomTerrain.AtlasFill.SWAP_INDICES;
        int[] swapped=exchange.apply(original,0,1);
        require(swapped[0]==1&&swapped[1]==12&&swapped[19]==1&&swapped[63]==0,
                "swap works in both directions across disconnected pixels");
        require(Arrays.equals(original,exchange.apply(swapped,0,12)),"second exchange restores exact drawing");
        require(Arrays.equals(original,exchange.apply(original,0,12)),"no-op when same index");
        int[] emptied=exchange.apply(original,0,0);
        require(emptied[0]==0&&emptied[63]==12&&emptied[1]==1,"transparent index participates");
        require(draft.count()==0&&!draft.canUndo(),"exchange preview is not a draft edit");
        draft.addAtlasArt(3,swapped);
        var exchangePatch=terrain.preparePatch(draft,null,null);
        require(exchangePatch.atlasArtTiles==1&&exchangePatch.atlasColors==0&&exchangePatch.cells==0,
                "exchange records one atlas drawing");
        require(draft.undo()&&Arrays.equals(original,draft.atlasIndices(3))&&!draft.canUndo(),
                "one undo restores both palette indices");
        var exchangeBps=root.resolve("atlas-index-swap.bps");
        var exchangeReplay=root.resolve("atlas-index-swap.gba");
        exchangePatch.export(exchangeBps.toFile());
        BpsPatch.apply(base.toFile(),exchangeBps.toFile(),exchangeReplay.toFile());
        byte[] exchangeExact=raw.clone();
        int[] changedBytes={0,1,2,3,4,5,9};
        int[] expectedBytes={0xc1,0x01,0x01,0x11,0x11,0x01,0x10};
        for(int i=0;i<changedBytes.length;i++)exchangeExact[offset+changedBytes[i]]=(byte)expectedBytes[i];
        require(Arrays.equals(exchangeExact,Files.readAllBytes(exchangeReplay))
                &&Arrays.equals(raw,Files.readAllBytes(base)),
                "exact palette exchange changes art nibbles only, never base or palette words");
        System.out.println("STUDIO_ATLAS_PALETTE_INDEX_EXCHANGE_EXACT_PACKED_ART_AND_UNDO_OK");
    }

    private interface Step{void run()throws IOException;}
    private static void verifyMirror(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                     StudioRomTerrain.Scene scene)throws Exception{
        var h=StudioRomTerrain.Transform.HORIZONTAL;
        var v=StudioRomTerrain.Transform.VERTICAL;
        var area=TileRectangle.inside(65,41,32,37,31,36);
        var draft=terrain.newDraft();
        reject(()->draft.addTransform(scene,area,null),"missing axis");
        reject(()->draft.addTransform(scene,null,h),"missing rectangle");
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,31,38,32,38),h),"different physics");
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,31,36,31,37),h),"symmetric");
        reject(()->draft.addTransform(terrain.scenes().get(0),area,h),"area outside scene");
        require(draft.count()==0&&!draft.canUndo(),"refusal is atomic");

        require(draft.previewTransform(scene,area,h)==2&&draft.previewTransform(scene,area,v)==2,"mapped pairs");
        var rendered=draft.rasterTransform(scene,area,h);
        int sample=(36*8)*rendered.width()+31*8;
        int[] pixels=rendered.render();
        require(pixels[sample]==0xff00ff00&&pixels[sample+8]==0xffff0000&&draft.count()==0,
                "preview shows exact uncommitted source pair");
        draft.addTransform(scene,area,h);
        require(draft.tile(scene,32,36)==1&&draft.tile(scene,31,36)==2&&draft.tile(scene,31,37)==2,
                "horizontal moves only the top row");
        draft.addTransform(scene,area,v);
        require(draft.count()==2&&draft.tile(scene,32,37)==1&&draft.tile(scene,32,36)==2,
                "vertical uses draft snapshot; no cascading changes");
        var frozen=draft.prepare();
        require(draft.undo()&&draft.tile(scene,32,36)==1&&draft.undo()&&draft.count()==0,
                "one undo for each axis");
        draft.addTransform(scene,area,v);
        draft.addTransform(scene,area,v);
        require(draft.count()==0,"twice returns exact original bytes");

        Path patch=root.resolve("mirror.bps"),replay=root.resolve("mirror.gba");
        frozen.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=raw.clone();
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        expected[map+36*65+31]=2;expected[map+37*65+32]=1;
        require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "only two map bytes changed; original and all object/script/runtime bytes intact");
        System.out.println("STUDIO_TERRAIN_MIRROR_BOTH_AXES_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifyRotate(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                      StudioRomTerrain.Scene scene)throws Exception{
        var cw=StudioRomTerrain.Transform.CLOCKWISE;
        var ccw=StudioRomTerrain.Transform.COUNTERCLOCKWISE;
        var half=StudioRomTerrain.Transform.HALF_TURN;
        var area=TileRectangle.inside(65,41,31,36,32,37);
        var draft=terrain.newDraft();
        var rectangle=TileRectangle.inside(65,41,31,36,33,37);
        reject(()->draft.addTransform(scene,rectangle,cw),"quarter turn requires square");
        reject(()->draft.addTransform(scene,rectangle,ccw),"inverse turn requires square");
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,31,38,32,38),half),
                "physics change rejects whole operation");
        require(!draft.canUndo()&&draft.count()==0,"no partial writes or undo on rejection");
        require(draft.previewTransform(scene,area,cw)==2,"exact two preview cells");
        var shown=draft.rasterTransform(scene,area,cw);
        int anchor=(36*8)*shown.width()+31*8;
        int[] pixels=shown.render();
        require(pixels[anchor]==0xff00ff00&&pixels[anchor+8]==0xffff0000&&draft.count()==0,
                "clockwise red tile moves right in preview");
        draft.addTransform(scene,area,cw);
        var frozen=draft.prepare();
        require(draft.count()==2&&draft.tile(scene,32,36)==1,"clockwise red tile moves right in draft");
        draft.addTransform(scene,area,ccw);
        require(draft.count()==0,"inverse uses snapshot of draft");
        require(draft.undo()&&draft.tile(scene,32,36)==1&&draft.undo()&&draft.count()==0,
                "one undo for each whole rotation");
        draft.addTransform(scene,area,ccw);
        require(draft.tile(scene,31,37)==1&&draft.tile(scene,32,36)==2,"counterclockwise red tile moves down");
        require(draft.undo(),"undo counterclockwise");
        draft.addTransform(scene,area,half);
        require(draft.tile(scene,32,37)==1&&draft.tile(scene,31,36)==2,"half turn moves red tile diagonally");
        require(draft.undo(),"undo half turn");
        draft.addTransform(scene,TileRectangle.inside(65,41,31,36,32,36),half);
        require(draft.tile(scene,32,36)==1&&draft.count()==2&&draft.undo(),"180° accepts non-square rectangle");
        Path patch=root.resolve("rotate.bps"),replay=root.resolve("rotate.gba");
        frozen.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=raw.clone();
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        expected[map+36*65+31]=2;expected[map+36*65+32]=1;
        require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "only two map bytes changed; original and all object/script/runtime bytes intact");
        System.out.println("STUDIO_TERRAIN_ROTATE_THREE_DIRECTIONS_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifyDiagonal(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                       StudioRomTerrain.Scene scene)throws Exception{
        var area=TileRectangle.inside(65,41,40,34,42,36);
        var modes=new StudioRomTerrain.Transform[]{StudioRomTerrain.Transform.MAIN_DIAGONAL,
                StudioRomTerrain.Transform.OTHER_DIAGONAL};
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        var draft=terrain.newDraft();
        for(int i=0;i<modes.length;i++){
            var mode=modes[i];
            int x=i==0?42:40;
            reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,40,34,42,35),mode),
                    "diagonal requires square");
            // Non-square refusal and no preview must not alter draft; check the rendered movement instead.
            var preview=draft.rasterTransform(scene,area,mode);
            require(preview.render()[(35*8)*preview.width()+x*8]==0xffff0000
                    &&draft.count()==0&&!draft.canUndo(),"preview reflects red tile without writes");
            draft.addTransform(scene,area,mode);
            require(draft.count()==2&&draft.tile(scene,x,35)==1,"red tile reflected in draft");
            var frozen=draft.prepare();
            draft.addTransform(scene,area,mode);
            require(draft.count()==0&&draft.undo()&&draft.count()==2&&draft.undo()&&draft.count()==0,
                    "reflection is its own inverse and each application has one undo");
            Path patch=root.resolve("diagonal-"+i+".bps"),replay=root.resolve("diagonal-"+i+".gba");
            frozen.export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
            byte[] expected=raw.clone();
            expected[map+36*65+41]=2;
            expected[map+35*65+x]=1;
            require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                    "only two reflected map bytes changed");
        }
        System.out.println("STUDIO_TERRAIN_DIAGONAL_BOTH_AXES_PREVIEW_UNDO_EXACT_BPS_OK");
    }

    private static void verifyShift(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                     StudioRomTerrain.Scene scene)throws Exception{
        var area=TileRectangle.inside(65,41,32,36,30,34);
        var modes=new StudioRomTerrain.Transform[]{StudioRomTerrain.Transform.SHIFT_RIGHT,
                StudioRomTerrain.Transform.SHIFT_LEFT,StudioRomTerrain.Transform.SHIFT_DOWN,
                StudioRomTerrain.Transform.SHIFT_UP};
        int[][] destinations={{31,34},{32,34},{30,35},{30,36}};
        String[] names={"shift-right","shift-left","shift-down","shift-up"};
        var draft=terrain.newDraft();
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,31,38,32,38),modes[0]),
                "shift over mixed physics");
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,30,34,30,36),modes[0]),
                "single column cannot shift horizontally");
        require(!draft.canUndo()&&draft.count()==0,"rejected shifts do not modify draft");
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        for(int i=0;i<modes.length;i++){
            int x=destinations[i][0],y=destinations[i][1];
            require(draft.previewTransform(scene,area,modes[i])==2,"two changed cells");
            var plan=draft.rasterTransform(scene,area,modes[i]);
            require(plan.render()[y*8*plan.width()+x*8]==0xffff0000&&draft.count()==0,"nonmutating preview");
            draft.addTransform(scene,area,modes[i]);
            require(draft.tile(scene,x,y)==1&&draft.tile(scene,30,34)==2,"expected wrapped position");
            Path patch=root.resolve(names[i]+".bps"),replay=root.resolve(names[i]+".gba");
            draft.prepare().export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
            byte[] expected=raw.clone();
            expected[map+34*65+30]=2;
            expected[map+y*65+x]=1;
            require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                    "only expected map bytes changed, base untouched");
            require(draft.undo()&&!draft.canUndo()&&draft.count()==0,"one undo for wrapped region");
        }
        draft.addTransform(scene,area,modes[0]);
        draft.addTransform(scene,area,modes[1]);
        require(draft.count()==0&&draft.undo()&&draft.tile(scene,31,34)==1,
                "inverse shift samples draft before recalculating changes");
        System.out.println("STUDIO_TERRAIN_WRAPPED_SHIFT_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifyRepeat(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                      StudioRomTerrain.Scene scene)throws Exception{
        var row=StudioRomTerrain.Transform.REPEAT_FIRST_ROW;
        var column=StudioRomTerrain.Transform.REPEAT_FIRST_COLUMN;
        var area=TileRectangle.inside(65,41,32,37,31,36);
        var draft=terrain.newDraft();
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,31,36,32,38),row),
                "solid at end must reject previously selected replacements");
        reject(()->draft.addTransform(scene,TileRectangle.inside(65,41,31,36,32,36),row),
                "single source row is a no-op");
        require(!draft.canUndo()&&draft.count()==0,"no partial changes from rejected repeats");
        require(draft.previewTransform(scene,area,row)==1,"row preview counts one changed cell");
        var shown=draft.rasterTransform(scene,area,row);
        int anchor=37*8*shown.width()+31*8;
        require(shown.render()[anchor]==0xffff0000&&draft.count()==0,"row preview renders source color without changing draft");
        draft.addTransform(scene,area,row);
        require(draft.tile(scene,31,37)==1&&draft.tile(scene,32,37)==2,"repeat rows preserve column positions");
        var rowEdit=draft.prepare();
        draft.addTransform(scene,area,column);
        require(draft.count()==3&&draft.tile(scene,32,37)==1,"column repetition uses pending row edit");
        require(draft.undo()&&draft.count()==1&&draft.undo()&&draft.count()==0&&!draft.canUndo(),
                "one undo for each entire repetition");
        draft.addTransform(scene,area,column);
        require(draft.tile(scene,32,36)==1&&draft.tile(scene,32,37)==2&&draft.count()==1,
                "repeat columns preserve row positions");
        var columnEdit=draft.prepare();
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        for(int i=0;i<2;i++){
            var edit=i==0?rowEdit:columnEdit;
            String label=i==0?"repeat-row":"repeat-column";
            Path patch=root.resolve(label+".bps"),replay=root.resolve(label+".gba");
            edit.export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
            byte[] expected=raw.clone();
            expected[map+(i==0?37*65+31:36*65+32)]=1;
            require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                    "only the expected map byte changed for "+label);
        }
        var edgeModes=new StudioRomTerrain.Transform[]{StudioRomTerrain.Transform.REPEAT_LAST_ROW,
                StudioRomTerrain.Transform.REPEAT_LAST_COLUMN};
        for(var edge:edgeModes){
            var fresh=terrain.newDraft();
            boolean bottom=edge==StudioRomTerrain.Transform.REPEAT_LAST_ROW;
            String label=bottom?"repeat-bottom":"repeat-right";
            reject(()->fresh.addTransform(scene,TileRectangle.inside(65,41,31,36,32,38),edge),
                    "solid cell must reject the entire repeat");
            require(!fresh.canUndo()&&fresh.count()==0,"failed repeat is atomic");
            require(fresh.previewTransform(scene,area,edge)==1,"opposite edge preview counts exactly one edit");
            var raster=fresh.rasterTransform(scene,area,edge);
            require(raster.render()[36*8*raster.width()+31*8]==0xff00ff00&&fresh.count()==0,
                    "opposite edge preview renders green without mutation");
            fresh.addTransform(scene,area,edge);
            require(fresh.tile(scene,31,36)==2&&fresh.count()==1,"opposite edge repeats toward the start");
            var patch=root.resolve(label+".bps");var replay=root.resolve(label+".gba");
            fresh.prepare().export(patch.toFile());
            BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
            byte[] expected=raw.clone();expected[map+36*65+31]=2;
            require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                    "only one intended map byte changed for "+label);
            require(fresh.undo()&&fresh.count()==0&&fresh.tile(scene,31,36)==1&&!fresh.canUndo(),
                    "one undo restores the opposite edge repeat");
            // Source comes from the current draft, not just the base.
            var single=TileRectangle.inside(65,41,32,37,32,37);
            var strip=bottom?TileRectangle.inside(65,41,32,36,32,37):TileRectangle.inside(65,41,31,37,32,37);
            fresh.add(scene,single,1,null);
            require(fresh.previewTransform(scene,strip,edge)==1,"opposite edge uses current draft source");
            fresh.addTransform(scene,strip,edge);
            require(fresh.count()==2&&fresh.tile(scene,32,37)==1&&fresh.tile(scene,bottom?32:31,bottom?36:37)==1,
                    "pending edge changes propagate only along their own axis");
            require(fresh.undo()&&fresh.count()==1&&fresh.undo()&&fresh.count()==0,
                    "draft-source propagation has independent undo");
        }
        System.out.println("STUDIO_TERRAIN_REPEAT_ROW_COLUMN_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifyOutline(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                      StudioRomTerrain.Scene scene)throws Exception{
        var rectangle=TileRectangle.inside(65,41,30,37,28,35);
        var line=TileRectangle.inside(65,41,28,35,28,37);
        var expanded=TileRectangle.inside(65,41,28,35,31,37);
        var draft=terrain.newDraft();
        reject(()->draft.addOutline(scene,expanded,2),"a solid perimeter tile rejects the entire edit");
        require(draft.count()==0&&!draft.canUndo(),"no partial perimeter writes");
        require(draft.previewOutline(scene,line,2)==3,"a one-column outline is a line");
        require(draft.previewOutline(scene,TileRectangle.inside(65,41,28,35,28,35),2)==1,
                "a single-cell outline paints once");
        require(draft.previewOutline(scene,rectangle,2)==8,"3×3 perimeter has eight cells");
        var preview=draft.rasterOutline(scene,rectangle,2);
        int red=0xffff0000,green=0xff00ff00;
        int anchor=35*8*preview.width()+28*8;
        int[] before=draft.raster(scene).render(),shown=preview.render();
        require(before[anchor]==red&&shown[anchor]==green&&draft.count()==0,
                "preview paints rim only, no mutation");
        for(int y=8;y<16;y++)for(int x=8;x<16;x++)
            require(before[anchor+y*preview.width()+x]==shown[anchor+y*preview.width()+x],
                    "the entire center tile is unaltered in preview");
        draft.addOutline(scene,rectangle,2);
        require(draft.count()==8&&draft.tile(scene,29,36)==3,"solid center remains exact");
        reject(()->draft.addOutline(scene,rectangle,2),"repainting the same border is a no-op");
        var frozen=draft.prepare();
        require(draft.undo()&&draft.count()==0&&!draft.canUndo(),"one undo for whole outline");
        require(draft.raster(scene).render()[anchor]==red,"undo restores raster");
        Path patch=root.resolve("outline.bps"),replay=root.resolve("outline.gba");
        frozen.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=raw.clone();
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        for(int y=35;y<=37;y++)for(int x=28;x<=30;x++)
            if(x!=29||y!=36)expected[map+y*65+x]=2;
        require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "exact rim map bytes only; all other bytes, including the source, unchanged");
        System.out.println("STUDIO_TERRAIN_OUTLINE_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifyInterior(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                       StudioRomTerrain.Scene scene)throws Exception{
        var rectangle=TileRectangle.inside(65,41,24,33,20,29);
        var shortRectangle=TileRectangle.inside(65,41,20,29,21,33);
        var expanded=TileRectangle.inside(65,41,19,29,24,33);
        var draft=terrain.newDraft();
        reject(()->draft.addInterior(scene,shortRectangle,2),"a two-column region has no interior");
        reject(()->draft.addInterior(scene,expanded,2),"a wall inside the region rejects the entire edit");
        require(draft.count()==0&&!draft.canUndo(),"rejection leaves history empty");
        require(draft.previewInterior(scene,rectangle,2)==9,"exact inner 3 × 3 of a 5 × 5 region");
        var plan=draft.rasterInterior(scene,rectangle,2);
        int[] shown=plan.render(),before=draft.raster(scene).render();
        for(int y=29;y<=33;y++)for(int x=20;x<=24;x++){
            int pixel=(y*8+1)*plan.width()+x*8+1;
            require(shown[pixel]==(x>20&&x<24&&y>29&&y<33?0xff00ff00:before[pixel]),
                    "interior preview preserves wall border");
        }
        require(draft.count()==0,"preview does not commit");
        draft.addInterior(scene,rectangle,2);
        require(draft.count()==9&&draft.tile(scene,20,30)==3,"whole interior is one step");
        var frozen=draft.prepare();
        require(draft.undo()&&draft.count()==0&&!draft.canUndo(),"one undo for nine cells");
        Path patch=root.resolve("interior.bps"), replay=root.resolve("interior.gba");
        frozen.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        byte[] expected=raw.clone();
        for(int y=30;y<=32;y++)for(int x=21;x<=23;x++)expected[map+y*65+x]=2;
        require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "exact nine map bytes only and original untouched");
        System.out.println("STUDIO_TERRAIN_INTERIOR_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifyChecker(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                      StudioRomTerrain.Scene scene)throws Exception{
        var rectangle=TileRectangle.inside(65,41,23,32,21,30);
        var crossesWall=TileRectangle.inside(65,41,20,30,23,32);
        var draft=terrain.newDraft();
        require(draft.previewChecker(scene,rectangle,2,true)==5,"checker anchors at normalized top-left");
        require(draft.previewChecker(scene,rectangle,2,false)==4,"complement visits the other four cells");
        var plan=draft.rasterChecker(scene,rectangle,2,true);
        int[] shown=plan.render();
        for(int y=30;y<=32;y++)for(int x=21;x<=23;x++)
            require(shown[(y*8+1)*plan.width()+x*8+1]==(((x+y)&1)==1?0xff00ff00:0xffff0000),
                    "checker changes only its parity in preview");
        require(draft.count()==0&&!draft.canUndo(),"checker preview does not commit");
        draft.addChecker(scene,rectangle,2,true);
        reject(()->draft.addChecker(scene,crossesWall,2,false),"blocked wall aborts entire complement");
        require(draft.count()==5,"rejected complement preserves the first step");
        draft.addChecker(scene,rectangle,2,false);
        require(draft.count()==9,"complement paints all remaining cells");
        require(draft.undo()&&draft.count()==5,"single undo restores only complement");
        Path patch=root.resolve("checker.bps"), replay=root.resolve("checker.gba");
        draft.prepare().export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        byte[] expected=raw.clone();
        for(int y=30;y<=32;y++)for(int x=21;x<=23;x++)if(((x+y)&1)==1)expected[map+y*65+x]=2;
        require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "exact five checker bytes only and original untouched");
        require(draft.canRedo(),"can redo complementary stroke after exporting previous state");
        reject(()->draft.addChecker(scene,crossesWall,2,false),"rejected operation must not consume redo");
        require(draft.previewChecker(scene,rectangle,2,false)==4&&draft.canRedo(),"preview does not consume redo");
        var frozen=draft.prepare();
        require(draft.redo()&&draft.count()==9&&!draft.canRedo()&&!draft.redo(),"redo restores complement once");
        Path redoPatch=root.resolve("redo.bps"),redoReplay=root.resolve("redo.gba");
        draft.prepare().export(redoPatch.toFile());
        BpsPatch.apply(base.toFile(),redoPatch.toFile(),redoReplay.toFile());
        for(int y=30;y<=32;y++)for(int x=21;x<=23;x++)expected[map+y*65+x]=2;
        require(Arrays.equals(expected,Files.readAllBytes(redoReplay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "redo exact bytes and source unchanged");
        frozen.export(redoPatch.toFile());
        BpsPatch.apply(base.toFile(),redoPatch.toFile(),root.resolve("redo-frozen.gba").toFile());
        require(Arrays.equals(Files.readAllBytes(replay),Files.readAllBytes(root.resolve("redo-frozen.gba"))),
                "redo does not change an earlier frozen export");
        require(draft.undo()&&draft.undo()&&draft.count()==0&&draft.canRedo(),"two undos to pristine");
        require(draft.redo()&&draft.count()==5&&draft.canRedo(),"redo follows original order");
        require(draft.redo()&&draft.count()==9&&!draft.canRedo(),"second redo restores the full chain");
        require(draft.undo()&&draft.count()==5&&draft.canRedo(),"back to first stroke");
        var single=TileRectangle.inside(65,41,22,30,22,30);
        draft.add(scene,single,2);
        require(draft.count()==6&&!draft.canRedo()&&!draft.redo(),"a new valid edit branches history");
        require(draft.undo()&&draft.count()==5&&draft.canRedo(),"branch appears in its own redo history");
        System.out.println("STUDIO_TERRAIN_REDO_BRANCH_PREVIEW_EXACT_BPS_OK");
        System.out.println("STUDIO_TERRAIN_CHECKER_COMPLEMENT_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void verifySwap(Path root,Path base,byte[] raw,StudioRomTerrain terrain,
                                   StudioRomTerrain.Scene scene)throws Exception{
        var area=TileRectangle.inside(65,41,31,37,32,38);
        var swap=terrain.newDraft();
        reject(()->swap.addSwap(scene,area,1,3),"solid cannot exchange with passable");
        reject(()->swap.addSwap(scene,area,1,1),"equal tiles cannot exchange");
        reject(()->swap.addSwap(scene,TileRectangle.inside(65,41,0,0,0,0),1,2),"no matching tiles");
        require(swap.count()==0&&!swap.canUndo(),"negative transactions do not change draft");
        require(swap.previewSwap(scene,area,1,2)==3,"two directions leave the rock untouched");
        var plan=swap.rasterSwap(scene,area,1,2);
        int start=37*8*520+31*8;
        require(plan.render()[start]==0xff00ff00&&plan.render()[start+8]==0xffff0000&&swap.count()==0,
                "raster preview shows both directions without touching draft");
        swap.addSwap(scene,area,1,2);
        require(swap.count()==3&&swap.tile(scene,31,37)==2&&swap.tile(scene,32,37)==1&&
                swap.tile(scene,31,38)==2&&swap.tile(scene,32,38)==3,"single transaction, no cascading replacement");
        var frozen=swap.prepare();
        swap.addSwap(scene,area,1,2);
        require(swap.count()==0&&swap.tile(scene,32,37)==2,"exchange twice restores original bytes");
        require(swap.undo()&&swap.count()==3&&swap.tile(scene,32,37)==1&&swap.undo()&&swap.count()==0,
                "each exchange is one undo operation");
        Path patch=root.resolve("swap.bps"),replay=root.resolve("swap.gba");
        frozen.export(patch.toFile());
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        byte[] expected=raw.clone();
        int head=DATA+GbaRomExporter.SCENES_OFFSET+GbaRomExporter.SCENE_STRIDE;
        int map=DATA+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(head+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        expected[map+37*65+31]=expected[map+38*65+31]=2;
        expected[map+37*65+32]=1;
        require(Arrays.equals(expected,Files.readAllBytes(replay))&&Arrays.equals(raw,Files.readAllBytes(base)),
                "frozen BPS writes only the three exact map bytes, ROM original unchanged");
        System.out.println("STUDIO_TERRAIN_SWAP_PREVIEW_ATOMIC_UNDO_EXACT_BPS_OK");
    }

    private static void reject(Step s,String cue)throws IOException{
        try{s.run();}catch(IOException expected){return;}
        throw new AssertionError(cue);
    }
    private static void require(boolean b,String cue){if(!b)throw new AssertionError(cue);}
}
