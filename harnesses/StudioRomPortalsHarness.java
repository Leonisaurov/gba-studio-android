package studio.gba.core;

import app.gbafangame.editor.BpsPatch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class StudioRomPortalsHarness {
    public static void main(String[] args)throws Exception{
        var project=GameProject.blank("Portal propio");
        var a=project.getStartScene();
        a.setBackgroundColor("#101010");
        var b=new GameScene("red","Rojo","#FF0000");
        var c=new GameScene("green","Verde","#00FF00");
        var d=new GameScene("empty","Vacía","#0000FF");
        project.getScenes().add(b);project.getScenes().add(c);project.getScenes().add(d);
        var blockedX=new GameScene("east-blocked","Solapa Este","#000000");
        var blockedY=new GameScene("south-blocked","Solapa Sur","#000000");
        project.getScenes().add(blockedX);project.getScenes().add(blockedY);
        blockedX.getObjects().add(GameObject.create(GameObject.Kind.HERO,33,32));
        blockedY.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,33));
        a.getObjects().clear();
        for(GameScene sc:java.util.List.of(a,b,c))
            sc.getObjects().add(GameObject.create(GameObject.Kind.HERO,32,32));
        var door=GameObject.create(GameObject.Kind.PORTAL,16,16);
        door.setWidth(48);door.setHeight(48);door.setSpritePixels("0".repeat(64));
        a.getObjects().add(door);
        a.getEvents().add(new GameEvent(null,GameEvent.Trigger.INTERACT,GameEvent.Action.GO_TO_SCENE,door.getId(),b.getId(),""));
        var eastDoor=GameObject.create(GameObject.Kind.PORTAL,96,16);
        eastDoor.setWidth(48);eastDoor.setHeight(48);eastDoor.setSpritePixels("0".repeat(64));
        a.getObjects().add(eastDoor);
        a.getEvents().add(new GameEvent(null,GameEvent.Trigger.INTERACT,GameEvent.Action.GO_TO_SCENE,eastDoor.getId(),c.getId(),""));
        var redTile=GameTile.create("Rojo");redTile.setColor("#FF0000");redTile.setFriction(0);
        var greenTile=GameTile.create("Verde");greenTile.setColor("#00FF00");greenTile.setFriction(0);
        project.getTiles().add(redTile);project.getTiles().add(greenTile);
        a.setTileAt(9,10,1);
        a.setTileAt(19,12,1);
        b.setTileAt(6,4,1); // perfectly aligned hero only touches the left edge
        c.setTileAt(4,6,2); // perfectly aligned hero only touches the top edge
        blockedX.setTileAt(6,4,1); // one pixel of intersection with lower/right extent
        blockedY.setTileAt(4,6,2);
        a.getEvents().add(new GameEvent(null,GameEvent.Trigger.BUTTON,GameEvent.Action.SHOW_TEXT,"SELECT","","A0"));
        byte[] rom=new GbaRomExporter().exportProject(project);
        Path root=Path.of(args[0]),base=Files.write(root.resolve("origin.gba"),rom), patch=root.resolve("portal.bps");
        var terrain=StudioRomTerrain.open(base.toFile());
        var source=terrain.inspectPortals();
        require(source.portals().size()==2,"exact number of fixed portals");
        var portal=source.portals().get(0);
        require(portal.scene==0&&portal.object==1&&portal.x==16&&portal.y==16&&portal.destination==1,"record is typed");
        require(source.alternatives(portal).equals(java.util.List.of(2)),"only new known hero scene");
        refuse(()->source.plan(portal,0),"never self-link");
        refuse(()->source.plan(portal,1),"original is no-op");
        refuse(()->source.plan(portal,3),"missing hero");
        refuse(()->source.plan(portal,4),"one pixel east into solid tile");
        refuse(()->source.plan(portal,5),"one pixel south into solid tile");
        refuse(()->source.plan(portal,6),"out of range");
        System.out.println("STUDIO_PORTAL_DESTINATION_EXCLUDES_SOLID_START_BUT_ACCEPTS_EDGE_CONTACT_OK");
        var other=StudioRomTerrain.open(base.toFile()).inspectPortals();
        refuse(()->other.plan(portal,2),"foreign record with same bytes");
        var east=source.portals().get(1);
        require(east.object==2&&east.x==96&&east.destination==2,"second independently typed portal");
        var near=terrain.scenes().get(0);
        require(source.within(near,null).equals(java.util.List.of(portal,east)),"current scene retains transition order");
        require(source.within(terrain.scenes().get(1),null).isEmpty(),"other scene cannot borrow portals");
        for(int i:new int[]{2,3,7,12,17}){
            var cell=TileRectangle.inside(near.width,near.height,i,2,i,2);
            require(source.within(near,cell).equals(java.util.List.of(i<=7?portal:east)),"footprint not just anchor "+i);
        }
        for(int i:new int[]{1,8,11,18}){
            var gap=TileRectangle.inside(near.width,near.height,i,2,i,2);
            require(source.within(near,gap).isEmpty(),"touching boundary is not overlap "+i);
        }
        try{source.within(StudioRomTerrain.open(base.toFile()).scenes().get(0),null);throw new AssertionError("foreign scene");}
        catch(IllegalArgumentException expected){}
        System.out.println("STUDIO_PORTAL_FOOTPRINT_SELECTION_PRESERVES_SCENE_AND_EDGE_OK");
        var draft=source.newDraft();
        refuse(()->draft.freeze(),"empty draft");
        var red=terrain.scenes().get(1);
        var green=terrain.scenes().get(2);
        require(draft.incoming(red).equals(java.util.List.of(portal))
                &&draft.incoming(green).equals(java.util.List.of(east))
                &&draft.incoming(terrain.scenes().get(3)).isEmpty(),"exact original incoming portal index");
        try{draft.incoming(StudioRomTerrain.open(base.toFile()).scenes().get(1));throw new AssertionError("foreign destination");}
        catch(IllegalArgumentException expected){}
        refuse(()->other.newDraft().set(portal,portal.destination),"foreign no-op");
        require(draft.set(portal,2)&&draft.incoming(red).isEmpty()
                &&draft.incoming(green).equals(java.util.List.of(portal,east)),"pending move and deterministic origin order");
        require(draft.set(east,1)&&draft.count()==2&&draft.incoming(red).equals(java.util.List.of(east))
                &&draft.incoming(green).equals(java.util.List.of(portal)),"stage two rows");
        try{draft.incoming(red).clear();throw new AssertionError("mutable incoming view");}
        catch(UnsupportedOperationException expected){}
        require(!draft.set(east,1),"duplicate click is a no-op");
        var edit=draft.freeze();
        require(edit.count()==2&&edit.changes().size()==2,"frozen preview");
        require(draft.set(east,2)&&draft.count()==1,"restore original removes pending edit");
        require(draft.undo()&&draft.destination(east)==1&&draft.undo()&&draft.count()==1,"undo follows actual changes");
        require(draft.undo()&&!draft.canUndo()&&draft.count()==0,"undo empties the draft");
        require(draft.incoming(red).equals(java.util.List.of(portal))
                &&draft.incoming(green).equals(java.util.List.of(east)),"undo restores the incoming index");
        System.out.println("STUDIO_AUTHORED_PORTAL_ORIGINS_FOLLOW_DRAFT_AND_UNDO_OK");
        edit.export(patch.toFile());
        Path target=root.resolve("replay.gba");
        BpsPatch.apply(base.toFile(),patch.toFile(),target.toFile());
        int header=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET;
        int record=header+GbaRomExporter.TRANSITIONS_OFFSET;
        byte[] want=rom.clone();want[record+2]=2;want[record+6]=1;
        require(Arrays.equals(want,Files.readAllBytes(target)),"only destination changed, original intact");
        require(Arrays.equals(rom,Files.readAllBytes(base)),"immutable base");
        var updated=StudioRomTerrain.open(target.toFile()).inspectPortals().portals();
        require(updated.get(0).destination==2&&updated.get(1).destination==1,"reopen both patched routes");
        var moved=source.newDraft();
        refuse(()->other.newDraft().move(portal,20,12),"foreign portal");
        refuse(()->moved.move(portal,near.width-1,near.height-1),"anchor in bounds but footprint overflows");
        refuse(()->moved.move(portal,18,12),"solid under footprint but not anchor");
        refuse(()->moved.move(portal,4,4),"overlap hero");
        refuse(()->moved.move(portal,12,2),"overlap other portal");
        require(moved.count()==0,"invalid moves do not mutate");
        refuse(()->moved.preview(portal,3,20,12,false),"bad destination cannot stage valid move");
        refuse(()->moved.preview(portal,2,18,12,false),"bad move cannot stage valid destination");
        refuse(()->moved.preview(portal,2,20,null,false),"partial positions not allowed");
        refuse(()->moved.preview(portal,1,null,null,false),"no-op cannot stage");
        var stale=moved.preview(portal,2,20,12,false);
        require(moved.count()==0&&moved.x(portal)==16&&moved.destination(portal)==1,"preview is pure");
        refuse(()->source.newDraft().confirm(stale),"foreign proposal");
        moved.set(east,1);
        moved.undo();
        refuse(()->moved.confirm(stale),"ABA proposal must fail even after undo");
        var combined=moved.preview(portal,2,20,12,false);
        moved.confirm(combined);
        refuse(()->moved.confirm(combined),"one confirmation per proposal");
        require(moved.count()==1&&moved.x(portal)==160&&moved.y(portal)==96
                &&moved.destination(portal)==2,"combined preview becomes one draft entry");
        refuse(()->moved.move(east,23,14),"overlap pending position");
        refuse(()->moved.preview(east,1,23,14,false),"atomic overlap on pending position");
        var frozen=moved.freeze();
        require(moved.undo()&&!moved.canUndo()&&moved.x(portal)==16&&moved.y(portal)==16
                &&moved.destination(portal)==1,"one undo removes both position and route");
        moved.confirm(moved.preview(portal,2,20,12,false));
        moved.confirm(moved.preview(portal,2,null,null,true));
        require(moved.x(portal)==portal.x&&moved.destination(portal)==2
                &&moved.undo()&&moved.x(portal)==160,"position reset and undo preserve route change");
        var movedPatch=root.resolve("moved.bps");
        var movedRom=root.resolve("moved.gba");
        frozen.export(movedPatch.toFile());
        BpsPatch.apply(base.toFile(),movedPatch.toFile(),movedRom.toFile());
        int object=header+GbaRomExporter.SCENE_HEADER_SIZE+GbaRomExporter.OBJECT_SIZE;
        byte[] exactMove=rom.clone();
        exactMove[object]=(byte)160;exactMove[object+2]=96;exactMove[record+2]=2;
        require(Arrays.equals(exactMove,Files.readAllBytes(movedRom))&&Arrays.equals(rom,Files.readAllBytes(base)),
                "portal movement and destination change only expected bytes");
        var actual=StudioRomTerrain.open(movedRom.toFile()).inspectPortals().portals().get(0);
        require(actual.object==portal.object&&actual.x==160&&actual.y==96&&actual.destination==2,"reopen preserves portal identity");
        int grid=GbaRomExporter.GAME_DATA_OFFSET+java.nio.ByteBuffer.wrap(rom).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .getInt(header+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        byte[] crossed=rom.clone();crossed[grid+12*near.width+20]=1;
        byte[] originalCrossed=crossed.clone();
        refuse(()->frozen.apply(crossed),"combined terrain must not overlap relocated portal");
        require(Arrays.equals(crossed,originalCrossed),"failed final validation writes nothing");
        int greenHeader=header+2*GbaRomExporter.SCENE_STRIDE;
        int greenGrid=GbaRomExporter.GAME_DATA_OFFSET+java.nio.ByteBuffer.wrap(rom)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(greenHeader+GbaRomExporter.MAP_DATA_OFFSET_FIELD);
        byte[] blockedSpawn=rom.clone();blockedSpawn[greenGrid+4*green.width+4]=1;
        byte[] blockedSpawnBefore=blockedSpawn.clone();
        refuse(()->frozen.apply(blockedSpawn),"final bytes must not block changed destination hero");
        require(Arrays.equals(blockedSpawnBefore,blockedSpawn),"blocked destination writes no portal fields");
        System.out.println("STUDIO_AUTHORED_ATOMIC_PORTAL_REVIEW_BPS_AND_DESTINATION_SPAWN_GUARDS_OK");
        var sizes=source.newDraft();
        refuse(()->sizes.preview(portal,1,null,null,false,16,null),"partial dimensions");
        refuse(()->sizes.preview(portal,1,null,null,false,0,16),"zero dimensions");
        refuse(()->sizes.preview(portal,1,null,null,false,241,16),"oversized dimensions");
        refuse(()->sizes.preview(portal,1,null,null,false,17,17),"resize cannot overlap hero");
        refuse(()->sizes.preview(portal,1,20,12,false,96,100),"resize with on-map anchor cannot overflow terrain");
        require(sizes.preview(portal,1,18,12,false,8,8).x==144,"resize may touch an adjacent solid edge");
        refuse(()->sizes.preview(portal,1,18,12,false,16,8),"expanded size overlaps solid beyond anchor");
        var compact=sizes.preview(portal,1,null,null,false,16,16);
        require(sizes.width(portal)==48&&sizes.height(portal)==48,"size preview leaves original geometry");
        sizes.confirm(compact);
        require(sizes.width(portal)==16&&sizes.height(portal)==16&&sizes.count()==1,"size confirms as one edit");
        var sizeBatch=sizes.freeze();
        require(sizeBatch.changes().get(0).contains("16 × 16")&&sizes.undo()&&sizes.count()==0
                &&sizes.width(portal)==48&&sizes.height(portal)==48,"size review and one-step undo");
        var sizePatch=root.resolve("resized.bps");var sizeRom=root.resolve("resized.gba");
        sizeBatch.export(sizePatch.toFile());
        BpsPatch.apply(base.toFile(),sizePatch.toFile(),sizeRom.toFile());
        byte[] exactSize=rom.clone();exactSize[object+4]=16;exactSize[object+6]=16;
        require(Arrays.equals(exactSize,Files.readAllBytes(sizeRom))&&Arrays.equals(rom,Files.readAllBytes(base)),
                "resizing only changes width/height; exact base remains intact");
        byte[] mismatched=rom.clone();mismatched[object+4]=17;
        byte[] untouched=mismatched.clone();
        refuse(()->sizeBatch.apply(mismatched),"base portal geometry changed");
        require(Arrays.equals(untouched,mismatched),"changed base is rejected without partial effects");
        sizes.confirm(sizes.preview(portal,2,20,12,false,24,16));
        require(sizes.width(portal)==24&&sizes.x(portal)==160&&sizes.destination(portal)==2&&sizes.undo()
                &&sizes.width(portal)==48&&sizes.x(portal)==16&&sizes.destination(portal)==1,
                "all three portal fields undo together");
        System.out.println("STUDIO_AUTHORED_PORTAL_DIMENSIONS_AND_COMBINED_UNDO_EXACT_BPS_OK");
        var tiles=terrain.newDraft();var area=terrain.scenes().get(0);
        tiles.add(area,TileRectangle.inside(area.width,area.height,9,10,9,10),2);
        var texts=terrain.inspectDialogues();var captions=texts.draft();
        captions.add(texts.plan(texts.lines().get(0),"A1"));
        draft.set(portal,2);draft.set(east,1);
        Path full=root.resolve("three-types.bps"), fullRom=root.resolve("three-types.gba");
        terrain.preparePatch(tiles,captions,draft).export(full.toFile());
        BpsPatch.apply(base.toFile(),full.toFile(),fullRom.toFile());
        var readback=StudioRomTerrain.open(fullRom.toFile());
        require(readback.scenes().get(0).tile(9,10)==2&&readback.inspectDialogues().lines().get(0).original.equals("A1")
            &&readback.inspectPortals().portals().get(0).destination==2&&readback.inspectPortals().portals().get(1).destination==1,
            "all three types present in the interactive portal witness");
        var fixed=Files.readAllBytes(patch);
        refuse(()->edit.export(base.toFile()),"cannot overwrite base");
        byte[] ambiguous=rom.clone();ambiguous[record]=(byte)255;ambiguous[record+1]=(byte)255;
        Files.write(base,ambiguous);
        require(StudioRomTerrain.open(base.toFile()).inspectPortals().portals().isEmpty(),"wildcard not editable");
        refuse(()->edit.export(patch.toFile()),"mutated source");
        require(Arrays.equals(fixed,Files.readAllBytes(patch)),"old patch untouched");
        byte[] duplicate=rom.clone();
        System.arraycopy(duplicate,record,duplicate,record+4,4);
        Files.write(base,duplicate);
        require(StudioRomTerrain.open(base.toFile()).inspectPortals().portals().isEmpty(),"duplicate blocked");
        Files.write(base,rom);
        System.out.println("STUDIO_AUTHORED_TWO_FIXED_PORTAL_DESTINATIONS_EXACT_ONE_BPS_OK");
    }
    private interface Step { void run()throws IOException; }
    private static void refuse(Step step,String label)throws IOException{
        try{step.run();}catch(IOException denied){return;}
        throw new AssertionError(label);
    }
    private static void require(boolean yes,String label){if(!yes)throw new AssertionError(label);}
}
