package studio.gba.core;

import app.gbafangame.editor.BpsPatch;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

public final class TerrainImpactBpsHarness {
    private static final byte[] SENTINEL = {12, 34, 56};
    private static final int SAMPLE_GRID = 0xd8, WIDTH = 9;
    private static final int LEFT = SAMPLE_GRID + 2 * (3 * WIDTH + 3) + 1;
    private static final int RIGHT = LEFT + 2;

    public static void main(String[] args)throws Exception {
        Path dir=Path.of(args[0]);
        Path base=dir.resolve("sample.bin"), patch=dir.resolve("sample.bps");
        Path replay=dir.resolve("replayed.bin"), wrong=dir.resolve("wrong.bin");
        Path broken=dir.resolve("broken.bps"), second=dir.resolve("second.bps");
        var sample=new TerrainImpactSample();
        byte[] source=sample.authoredBaseBytes();
        Files.write(base,source);
        Files.write(patch,SENTINEL);
        refuses(()->sample.prepareAuthoredBps().writeTo(patch),"empty draft");
        unchanged(patch,SENTINEL);
        check(sample.simulateCrossingPair().lostCount==9,"both crossings disconnect the map");
        refuses(()->sample.prepareAuthoredBps().writeTo(patch),"rejected draft");
        unchanged(patch,SENTINEL);

        check(sample.simulateLowerStrip().kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED,
            "connected batch staged");
        String draft=sample.render();
        var result=sample.prepareAuthoredBps().writeTo(patch);
        byte[] raw=Files.readAllBytes(patch);
        check(!result.noOp&&result.patchBytes==raw.length&&raw.length<80,"one bounded BPS export");
        check(Arrays.equals(Arrays.copyOf(raw,4),new byte[]{'B','P','S','1'}),"BPS1 magic");
        BpsPatch.apply(base.toFile(),patch.toFile(),replay.toFile());
        byte[] target=Files.readAllBytes(replay);
        check(source.length==target.length,"map payload length unchanged");
        for(int i=0;i<source.length;i++){
            int expect=i==LEFT||i==RIGHT?source[i]|4:source[i];
            check(target[i]==expect,"target byte "+i);
        }
        check(source[LEFT]==48&&source[RIGHT]==48,"passable preimages, elevation three");
        check(sample.render().equals(draft),"export never mutates the pending draft");
        var confirmed=sample.prepareAuthoredBps();
        unchanged(base,source);
        long baseCrc=crc(source,source.length), targetCrc=crc(target,target.length);
        check(footer(raw,12)==baseCrc&&footer(raw,8)==targetCrc&&footer(raw,4)==crc(raw,raw.length-4),
            "CRC binding of source, target and BPS contents");

        byte[] sameHeaderWrong=source.clone();
        sameHeaderWrong[sameHeaderWrong.length-2]^=1;
        Files.write(wrong,sameHeaderWrong);
        refuses(()->BpsPatch.apply(wrong.toFile(),patch.toFile(),replay.toFile()),"same header different map");
        unchanged(replay,target);
        unchanged(wrong,sameHeaderWrong);

        // Invalid patch CRC; then a changed target CRC with a valid outer patch CRC.
        byte[] corrupt=raw.clone();
        corrupt[corrupt.length-8]^=1;
        Files.write(broken,corrupt);
        refuses(()->BpsPatch.apply(base.toFile(),broken.toFile(),replay.toFile()),"bad patch CRC");
        unchanged(replay,target);
        long newCrc=crc(corrupt,corrupt.length-4);
        for(int i=0;i<4;i++)corrupt[corrupt.length-4+i]=(byte)(newCrc>>>(8*i));
        Files.write(broken,corrupt);
        refuses(()->BpsPatch.apply(base.toFile(),broken.toFile(),replay.toFile()),"bad target CRC after staging");
        unchanged(replay,target);
        Files.write(broken,Arrays.copyOf(raw,raw.length-7));
        refuses(()->BpsPatch.apply(base.toFile(),broken.toFile(),replay.toFile()),"truncated BPS");
        unchanged(replay,target);
        refuses(()->BpsPatch.apply(base.toFile(),patch.toFile(),base.toFile()),"replay aliases input");
        unchanged(base,source);

        sample.toggle(3,3);
        check(sample.restore(),"first tile restored out of order");
        sample.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        byte[] partial=source.clone();
        partial[RIGHT]|=4;
        unchanged(replay,partial);
        unchanged(base,source);
        sample.undo();
        sample.prepareAuthoredBps().writeTo(second);
        unchanged(second,raw);
        sample.undo();
        check(!sample.hasSimulation(),"one undo clears both exported cells");
        refuses(()->sample.prepareAuthoredBps().writeTo(patch),"undone draft");
        unchanged(patch,raw);
        confirmed.writeTo(second);
        unchanged(second,raw); // Writing the already confirmed action is detached from later editor changes.
        byte[] archive=confirmed.bundle(); // The complete picker payload uses the same frozen draft.
        check(archive.length<1024,"bounded sample archive");
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(archive))){
            check(zip.getNextEntry().getName().equals("terreno-base.bin"),"original base packaged first");
            byte[] zipBase=zip.readAllBytes();
            check(Arrays.equals(zipBase,source),"archive contains base, not modified target");
            check(zip.getNextEntry().getName().equals("terreno.bps"),"BPS packaged separately");
            byte[] zipPatch=zip.readAllBytes();
            check(Arrays.equals(zipPatch,raw),"same offline BPS bytes");
            check(zip.getNextEntry().getName().equals("LEEME.txt"),"instructions included");
            check(new String(zip.readAllBytes(),StandardCharsets.UTF_8).contains("no contiene una ROM"),
                "not advertised as a retail cartridge");
            check(zip.getNextEntry()==null,"no extra files in shareable sample");
            Files.write(base,zipBase);
            Files.write(second,zipPatch);
            BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
            unchanged(replay,target);
        }
        var paint=new TerrainImpactSample();
        paint.toggle(3,3);paint.toggle(4,3);
        check(paint.paint(),"paint two authored low-bit metatiles");
        paint.choose(TerrainImpactSample.Target.LOWER_CROSSING);
        paint.simulateBlock();
        byte[] combined=source.clone();
        combined[LEFT-1]=0x2d;
        combined[RIGHT-1]=0x2d;
        combined[RIGHT]|=4;
        paint.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        unchanged(replay,combined);
        unchanged(base,source);
        paint.undo();
        combined[RIGHT]=source[RIGHT];
        paint.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        unchanged(replay,combined);
        paint.undo();
        refuses(()->paint.prepareAuthoredBps().writeTo(second),"undone art and collision");
        unchanged(base,source);
        System.out.println("STUDIO_AUTHORED_METATILE_AND_COLLISION_SHARE_BPS_EXACT_BYTES_OK");
        var palette=new TerrainImpactSample();
        palette.toggle(3,3);palette.toggle(4,3);
        check(palette.paint(),"paint mixed batch from base");
        palette.chooseGround(TerrainImpactSample.Ground.GRASS);
        palette.toggle(3,3);
        check(palette.paint()&&palette.render().contains("♧")&&palette.render().contains("▧"),"repaint one tile");
        palette.toggle(3,3);
        check(!palette.paint(),"same style is no-op");
        palette.clear();
        palette.chooseGround(TerrainImpactSample.Ground.SAND);
        palette.toggle(3,3);palette.toggle(2,1);
        check(!palette.paint(),"protected mixed selection refused atomically");
        palette.clear();
        palette.chooseGround(TerrainImpactSample.Ground.ORIGINAL);
        palette.toggle(4,3);palette.toggle(5,3);
        check(palette.paint(),"restore only appearance while accepting unchanged eligible cells");
        var grass=source.clone();grass[LEFT-1]=0x16;
        palette.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        unchanged(replay,grass);
        palette.undo();
        grass[RIGHT-1]=0x2d;
        palette.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        unchanged(replay,grass);
        palette.undo();
        palette.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        unchanged(replay,combined);
        palette.undo();
        check(!palette.hasSimulation()&&!palette.canUndo(),"no-op attempts did not add undo actions");
        unchanged(base,source);
        System.out.println("STUDIO_AUTHORED_PALETTE_REPAINT_UNDO_AND_ORIGINAL_BPS_OK");
        var rectangle=new TerrainImpactSample();
        rectangle.toggle(6,3);
        check(!rectangle.markRectangle(-1,3,4,3)&&rectangle.markedCount()==1,
            "invalid corner never changes current selection");
        check(rectangle.markRectangle(4,3,3,3)&&rectangle.markedCount()==2,
            "reverse corners replace prior marks and include both ends");
        rectangle.chooseGround(TerrainImpactSample.Ground.SAND);
        check(rectangle.paint(),"rectangle paints all eligible cells");
        byte[] sand=source.clone();sand[LEFT-1]=sand[RIGHT-1]=0x32;
        rectangle.prepareAuthoredBps().writeTo(second);
        BpsPatch.apply(base.toFile(),second.toFile(),replay.toFile());
        unchanged(replay,sand);
        check(rectangle.markRectangle(2,1,4,3)&&rectangle.markedCount()==9&&!rectangle.paint(),
            "rectangle never bypasses mixed protected terrain");
        rectangle.undo();
        check(!rectangle.hasSimulation(),"one undo restores the entire rectangular edit");
        unchanged(base,source);
        System.out.println("STUDIO_AUTHORED_TWO_CORNER_RECTANGLE_BPS_ATOMIC_OK");
        try(var entries=Files.list(dir)){
            check(entries.map(p->p.getFileName().toString()).sorted().toList()
                .equals(List.of("broken.bps","replayed.bin","sample.bin","sample.bps","second.bps","wrong.bin")),
                "nothing partially written or left staged");
        }
        try(var entries=Files.list(Path.of(System.getProperty("java.io.tmpdir")))){
            check(entries.noneMatch(p->p.getFileName().toString().startsWith("studio-authored-terrain-")||p.getFileName().toString().startsWith("studio-terrain-bundle-")),
                "all private generated source/target fixtures cleaned up");
        }
        System.out.println("STUDIO_AUTHORED_TERRAIN_BATCH_BPS_REPLAY_AND_REFUSALS_OK");
        System.out.println("STUDIO_AUTHORED_TERRAIN_SAF_BUNDLE_PAYLOAD_REPLAYS_HOST_OK");
    }

    interface Step { void run()throws IOException; }
    private static void refuses(Step step,String label)throws IOException {
        try{step.run();}catch(IOException expected){return;}
        throw new AssertionError(label+" accepted");
    }
    private static void unchanged(Path p,byte[] bytes)throws IOException {
        check(Arrays.equals(Files.readAllBytes(p),bytes),"changed "+p.getFileName());
    }
    private static long crc(byte[] b,int count) {
        CRC32 crc=new CRC32();crc.update(b,0,count);return crc.getValue();
    }
    private static long footer(byte[] b,int fromLast) {
        long n=0;
        for(int i=0;i<4;i++)n|=(long)(b[b.length-fromLast+i]&255)<<(i*8);
        return n;
    }
    private static void check(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
