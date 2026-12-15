package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.function.Consumer;

/** Synthetic structures matching the published FireRed ARM ABI, not retail data. */
public final class FireRedMapReaderHarness {
    private static final int BASE = 0x08000000;
    private static int checks;

    private static void expect(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }

    private static void half(byte[] b, int p, int v) {
        b[p] = (byte) v;
        b[p + 1] = (byte) (v >> 8);
    }

    private static void word(byte[] b, int p, int v) {
        half(b, p, v);
        half(b, p + 2, v >> 16);
    }

    private static void cartridgeHeader(byte[] b, int revision) {
        b[0xb2] = (byte) 0x96;
        b[0xac] = 'B'; b[0xad] = 'P'; b[0xae] = 'R'; b[0xaf] = 'E';
        b[0xbc] = (byte) revision;
        int sum = 0x19;
        for (int i = 0xa0; i <= 0xbc; i++) sum += b[i] & 255;
        b[0xbd] = (byte) -sum;
    }

    private static final class Fixture {
        final byte[] rom = new byte[0x1400];
        final int header, layout, grid, events, object, warp, coord, bg, w, h;

        Fixture(boolean moved, int w, int h) {
            this.w = w; this.h = h;
            this.header = moved ? 0x284 : 0x180;
            this.layout = moved ? 0x320 : 0x200;
            this.grid = moved ? 0x91e : 0x800;
            this.events = moved ? 0x518 : 0x340;
            this.object = moved ? 0x530 : 0x400;
            this.warp = moved ? 0x5a2 : 0x500;
            this.coord = moved ? 0x600 : 0x550;
            this.bg = moved ? 0x640 : 0x5a0;
            cartridgeHeader(rom, 1);
            word(rom, header, BASE + layout); word(rom, header + 4, BASE + events);
            half(rom, header + 16, 0x173); half(rom, header + 18, 0x107);
            rom[header + 20] = 42; rom[header + 21] = 1; rom[header + 22] = 5;
            rom[header + 23] = 9; rom[header + 26] = -3; rom[header + 27] = 6;
            word(rom, layout, w); word(rom, layout + 4, h);
            word(rom, layout + 12, BASE + grid);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
                half(rom, grid + 2 * (w * y + x), (x + 17 * y) | ((x & 3) << 10) | ((y & 15) << 12));
            half(rom, grid, 0x03ff);
            half(rom, grid + 2, 0x07ff);
            rom[events] = 2; rom[events + 1] = 1; rom[events + 2] = 1; rom[events + 3] = 1;
            word(rom, events + 4, BASE + object); word(rom, events + 8, BASE + warp);
            word(rom, events + 12, BASE + coord); word(rom, events + 16, BASE + bg);
            rom[object] = 4; rom[object + 1] = 87;
            half(rom, object + 4, 2); half(rom, object + 6, 1); rom[object + 8] = 3;
            rom[object + 24] = 5; rom[object + 25] = 99; rom[object + 26] = (byte) 255;
            half(rom, object + 28, -2); half(rom, object + 30, 0); rom[object + 32] = 11;
            half(rom, warp, 3); half(rom, warp + 2, 4);
            rom[warp + 4] = 2; rom[warp + 5] = 0; rom[warp + 6] = 8; rom[warp + 7] = 17;
            half(rom, coord, 5); half(rom, coord + 2, 6);
            rom[coord + 4] = 1; half(rom, coord + 6, 0x40d2); half(rom, coord + 8, 0xdd00);
            half(rom, bg, 7); half(rom, bg + 2, 2); rom[bg + 4] = 9; rom[bg + 5] = 7;
            word(rom, bg + 8, 0x87654321); // packed hidden item fields, never interpreted as a script
        }
    }

    private static void positive(File f, Fixture x) throws IOException {
        Files.write(f.toPath(), x.rom);
        RomMapView view = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic");
        expect(view.width == x.w && view.height == x.h && view.cellPixelSize == 16, "map geometry");
        expect(view.label.equals("Synthetic") && view.overlays.size() == 5 && view.cells.size() == x.w * x.h,
               "map model lengths");
        for (int y = 0; y < x.h; y++) for (int r = 0; r < x.w; r++) {
            RomMapView.Cell cell = view.cell(r, y);
            int raw = y == 0 && r == 0 ? 0x3ff : y == 0 && r == 1 ? 0x7ff :
                      (r + 17 * y) | ((r & 3) << 10) | ((y & 15) << 12);
            expect(cell.raw == raw && cell.x == r && cell.y == y && cell.metatileId == (raw & 1023) &&
                cell.collision == (raw >> 10 & 3) && cell.elevation == (raw >> 12) &&
                cell.defined == (raw != 0x3ff), "map block fields");
        }
        RomMapView.Metadata m = view.metadata;
        expect(m.musicId == 0x173 && m.layoutId == 0x107 && m.regionId == 42 && m.cave &&
               m.weather == 5 && m.mapType == 9 && m.floor == -3 && m.battleType == 6, "map header values");
        RomMapView.Overlay normal = view.overlays.get(0), clone = view.overlays.get(1);
        expect(normal.kind == RomMapView.OverlayKind.OBJECT && normal.localId == 4 &&
               normal.graphicsId == 87 && normal.x == 2 && normal.y == 1 && normal.elevation == 3 &&
               normal.inMap, "object metadata");
        expect(clone.kind == RomMapView.OverlayKind.OBJECT && clone.x == -2 && !clone.inMap &&
               clone.eventType == 255 && clone.elevation == null, "clone is not a normal object");
        RomMapView.Overlay warp = view.overlays.get(2), coord = view.overlays.get(3), bg = view.overlays.get(4);
        expect(warp.kind == RomMapView.OverlayKind.WARP && warp.x == 3 && warp.y == 4 && warp.elevation == 2 &&
               warp.destinationMapGroup == 17 && warp.destinationMapNumber == 8 && warp.destinationWarpId == 0,
               "warp destination");
        expect(coord.kind == RomMapView.OverlayKind.COORDINATE && coord.trigger == 0x40d2 &&
               coord.index == 0xdd00 && coord.inMap, "coordinate event");
        expect(bg.kind == RomMapView.OverlayKind.BACKGROUND && bg.eventType == 7 && bg.elevation == 9 &&
               bg.destinationMapGroup == null && bg.localId == null && bg.inMap, "background metadata only");
        var events = new RomMapEventInspector(view);
        expect(warp.sourceWarpSlot == 0 && normal.sourceWarpSlot == null && coord.sourceWarpSlot == null
               && bg.sourceWarpSlot == null, "only decoded warps have a source slot");
        byte[] stackedWarps = x.rom.clone();
        stackedWarps[x.events + 1] = 3;
        half(stackedWarps, x.warp, -1); // The original slot is outside; never compact the other slots.
        for (int slot = 1; slot <= 2; slot++) {
            int offset = x.warp + slot * 8;
            half(stackedWarps, offset, 3);
            half(stackedWarps, offset + 2, 4);
            stackedWarps[offset + 4] = 2;
            stackedWarps[offset + 5] = 7;
            stackedWarps[offset + 6] = 8;
            stackedWarps[offset + 7] = 17;
        }
        Files.write(f.toPath(), stackedWarps);
        var stacked = new RomMapEventInspector(FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic"));
        var stackedLabels = stacked.details(3, 4);
        expect(stackedLabels.size() == 2
               && stackedLabels.get(0).contains("Ranura local #1 · Destino registrado 17/8 #7")
               && stackedLabels.get(1).contains("Ranura local #2 · Destino registrado 17/8 #7"),
               "stacked warps with identical destination are distinguished by raw source slot");
        var picker = stacked.placed(RomMapView.OverlayKind.WARP);
        expect(picker.size() == 2 && picker.get(0).label.contains("Ranura local #1")
               && picker.get(1).label.contains("Ranura local #2"), "editor picker uses raw source slots");
        expect(stacked.unresolved().stream().anyMatch(line -> line.contains("Ranura local #0")
               && line.contains("Fuera del mapa")), "unresolved warp retains its source slot");
        expect(events.details(3, 4).get(0).contains("Ranura local #0"), "separate maps do not share source slots");
        expect(events.details(normal.x, normal.y).stream().anyMatch(line ->
               line.contains("ID 4 · Gráfico registrado 87 · Tipo registrado 0")
                   && !line.contains("ID repetido")), "unique object ID and literal tags");
        expect(events.unresolved().stream().anyMatch(line ->
               line.contains("ID 5 · Gráfico registrado 99 · Tipo registrado 255")),
               "unresolved object retains literal tags without decoding its union");
        x.rom[x.object + 24] = 4;
        Files.write(f.toPath(), x.rom);
        var repeated = new RomMapEventInspector(FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic"));
        expect(repeated.placed(RomMapView.OverlayKind.OBJECT).size() == 1
                && repeated.details(normal.x, normal.y).stream().anyMatch(line ->
                    line.contains("ID repetido (2 registros del mapa)")),
                "outside-layout object contributes to repeated ID without becoming selectable");
        expect(repeated.unresolved().stream().anyMatch(line ->
                line.contains("ID repetido (2 registros del mapa)") && line.contains("Fuera del mapa")),
                "repeated ID is explanatory and does not resolve placement");
        expect(repeated.details(warp.x, warp.y).stream().noneMatch(line -> line.contains("ID repetido")),
                "other event kinds are not assigned object ID counts");
        expect(events.details(normal.x, normal.y).stream().noneMatch(line -> line.contains("ID repetido")),
                "independent opened maps never share ID counts");
        x.rom[x.object + 24] = 5;
        Files.write(f.toPath(), x.rom);
        expect(events.details(coord.x, coord.y).stream().anyMatch(line ->
                line.contains("Activador 16594 · Índice registrado 56576")),
                "inspector displays exact coordinate words including unsigned index");
        expect(events.details(bg.x, bg.y).stream().anyMatch(line -> line.contains("Tipo registrado 7")),
                "inspector displays background discriminator without interpreting the union");
        expect(coord.scriptReference == RomMapView.ScriptReference.ABSENT && coord.scriptAddress == 0,
                "zero coordinate script address preserved");
        for (long address : new long[] {BASE - 1L, BASE + x.rom.length - 1L, BASE + x.rom.length, 0xFFFFFFFFL}) {
            word(x.rom, x.coord + 12, (int) address);
            Files.write(f.toPath(), x.rom);
            RomMapView alternate = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic");
            var record = alternate.overlays.get(3);
            boolean inside = address == BASE + x.rom.length - 1L;
            expect(record.scriptAddress == address && record.scriptReference ==
                   (inside ? RomMapView.ScriptReference.IN_ROM : RomMapView.ScriptReference.OUTSIDE_ROM),
                   "only a literal in-ROM script address is in range");
            var inspected = new RomMapEventInspector(alternate);
            expect(inspected.details(record.x, record.y).stream().anyMatch(line -> line.contains(
                   inside ? "(en ROM; no inspeccionada)" : "(fuera de la ROM)")), "script range visible without following it");
            expect(alternate.overlays.get(4).scriptReference == null, "background union stays opaque");
        }
        word(x.rom, x.coord + 12, 0);
        Files.write(f.toPath(), x.rom);
        try {
            view.cells.clear();
            throw new AssertionError("cells mutable");
        } catch (UnsupportedOperationException expected) { checks++; }
        try {
            view.overlays.clear();
            throw new AssertionError("overlays mutable");
        } catch (UnsupportedOperationException expected) { checks++; }
        try {
            view.cell(x.w, 0);
            throw new AssertionError("horizontal coordinate must not alias next row");
        } catch (IndexOutOfBoundsException expected) { checks++; }
        expect(Arrays.equals(x.rom, Files.readAllBytes(f.toPath())), "preview modified ROM");

        byte[] noEvents = x.rom.clone();
        word(noEvents, x.header + 4, 0);
        Files.write(f.toPath(), noEvents);
        expect(FireRedMapReader.readSchema(f, BASE + x.header, "Empty").overlays.isEmpty(),
               "null event table must not suppress map");
        Arrays.fill(noEvents, x.events, x.events + 4, (byte) 0);
        word(noEvents, x.header + 4, BASE + x.events);
        Files.write(f.toPath(), noEvents);
        expect(FireRedMapReader.readSchema(f, BASE + x.header, "Empty").overlays.isEmpty(),
               "zero counts must not traverse event arrays");
    }

    private static void rejected(File f, Fixture x, Consumer<byte[]> change) throws IOException {
        byte[] damaged = x.rom.clone();
        change.accept(damaged);
        Files.write(f.toPath(), damaged);
        try {
            FireRedMapReader.readSchema(f, BASE + x.header, "Bad");
            throw new AssertionError("malformed or aliased layout admitted");
        } catch (IOException expected) { checks++; }
        expect(Arrays.equals(damaged, Files.readAllBytes(f.toPath())), "rejection wrote ROM bytes");
    }

    private static void negatives(File f, Fixture x) throws IOException {
        rejected(f, x, b -> word(b, x.header, 0));
        rejected(f, x, b -> word(b, x.header, 0x02000100));
        rejected(f, x, b -> word(b, x.header, BASE + x.layout + 1));
        rejected(f, x, b -> word(b, x.header, BASE + x.header));
        rejected(f, x, b -> word(b, x.header + 4, BASE + x.events + 2));
        rejected(f, x, b -> word(b, x.layout, -1));
        rejected(f, x, b -> word(b, x.layout, 257));
        rejected(f, x, b -> word(b, x.layout + 4, 0));
        rejected(f, x, b -> word(b, x.layout + 4, 0x40000000));
        rejected(f, x, b -> word(b, x.layout + 12, BASE + 0x1400 - 2));
        rejected(f, x, b -> word(b, x.layout + 12, BASE + x.grid + 1));
        rejected(f, x, b -> word(b, x.layout + 12, BASE + x.layout));
        rejected(f, x, b -> word(b, x.events + 4, BASE + x.grid));
        rejected(f, x, b -> word(b, x.events + 8, 0));
        rejected(f, x, b -> word(b, x.events + 12, BASE + x.bg));
        rejected(f, x, b -> b[x.events] = (byte) 255);
    }

    private static void profileRefusal(File f, Fixture x) throws IOException {
        Files.write(f.toPath(), x.rom);
        expect(FireRedMapReader.inspect(f).map == null, "fixture cannot become a public profile");
        // Make the size/header look like Rev 1 without copying private ROM bytes.
        try (RandomAccessFile sparse = new RandomAccessFile(f, "rw")) {
            sparse.setLength(16 * 1024 * 1024);
        }
        FireRedMapReader.Inspection inspected = FireRedMapReader.inspect(f);
        expect(!inspected.supported && inspected.map == null, "forged Rev 1 header must not bind a map");
    }

    private static void exactRetail(File rom) throws IOException {
        RomMapView map = FireRedMapReader.inspect(rom).map;
        expect(map != null && map.width == 12 && map.height == 9, "FireRed Rev1 Pallet bedroom dimensions");
        expect(map.cells.size() == 108 && map.overlays.size() == 4, "exact layout and event counts");
        java.util.Set<String> markers = new java.util.HashSet<>();
        for (RomMapView.Overlay event : map.overlays) {
            expect(event.inMap, "retail marker inside map");
            markers.add(event.kind + ":" + event.x + "," + event.y);
        }
        expect(markers.equals(java.util.Set.of("WARP:10,2", "BACKGROUND:6,5",
               "BACKGROUND:1,1", "BACKGROUND:11,1")), "retail events match pinned decomp");
    }

    private static void collision(File f,Fixture fixture) throws IOException {
        Files.write(f.toPath(),fixture.rom);
        RomMapView map=FireRedMapReader.readSchema(f,BASE+fixture.header,"Synthetic");
        long layout=BASE+fixture.layout;
        try(RandomAccessFile raf=new RandomAccessFile(f,"r")){
            int raw=map.cell(4,5).raw;
            FireRedMapReader.CollisionEdit e=FireRedMapReader.prepareCollision(raf,map,layout,4,5,raw);
            expect(e.offset==fixture.grid+2L*(5*fixture.w+4) && (e.replacement^e.original)==0x0400,
                    "single collision bit and structural offset");
            for(int[] bad:new int[][]{{4,5,raw^1},{-1,0,0},{0,0,0x03ff},
                {5,0,map.cell(5,0).raw},{2,1,map.cell(2,1).raw},{3,4,map.cell(3,4).raw},
                {5,6,map.cell(5,6).raw},{7,2,map.cell(7,2).raw}}){
                try{FireRedMapReader.prepareCollision(raf,map,layout,bad[0],bad[1],bad[2]);
                    throw new AssertionError("ineligible collision edit accepted");}
                catch(IOException expected){checks++;}
            }
        }
        expect(Arrays.equals(Files.readAllBytes(f.toPath()),fixture.rom),"planning does not write the ROM");
    }

    private static void draft(File file,Fixture fixture) throws IOException {
        for(int y=0;y<fixture.h;y++)for(int x=0;x<fixture.w;x++)
            half(fixture.rom,fixture.grid+2*(y*fixture.w+x),0x3000|x+y);
        Files.write(file.toPath(),fixture.rom);
        RomMapView map=FireRedMapReader.readSchema(file,BASE+fixture.header,"Synthetic");
        BedroomCollisionDraft ui=new BedroomCollisionDraft(new MapCollisionPolicy(map,6,6));
        expect(!ui.canBlock()&&!ui.hasEdits(),"initial dialog cannot export");
        ui.select(map.cell(6,6));ui.block();
        expect(!ui.hasEdits(),"spawn cannot be edited");
        ui.select(map.cell(8,7));
        expect(ui.canBlock(),"first coordinate can be staged");
        ui.block();
        expect(!ui.canBlock()&&ui.pending().equals(java.util.List.of(map.cell(8,7))),"prevent duplicate stage");
        ui.select(map.cell(9,6));ui.block();
        java.util.List<RomMapView.Cell> snapshot=ui.pending();
        expect(snapshot.equals(java.util.List.of(map.cell(8,7),map.cell(9,6))),"one draft keeps both selections");
        ui.undo();
        expect(ui.pending().equals(java.util.List.of(map.cell(8,7)))&&ui.canBlock(),"undo removes only the last block");
        expect(snapshot.size()==2,"export snapshot cannot change with later UI edits");
        ui.block();
        try(RandomAccessFile rom=new RandomAccessFile(file,"r")){
            for(RomMapView.Cell exported:ui.pending()){
                FireRedMapReader.CollisionEdit plan=FireRedMapReader.prepareCollision(
                    rom,map,BASE+fixture.layout,exported.x,exported.y,exported.raw);
                expect((plan.original^plan.replacement)==0x0400,"stage reaches typed edit unchanged");
            }
        }
        try {
            FireRedMapReader.planBedroomCollisions(file,ui.pending());
            throw new AssertionError("production accepted synthetic map");
        } catch(IOException expected) { checks++; }
        expect(Arrays.equals(fixture.rom,Files.readAllBytes(file.toPath())),"draft never writes source");
    }

    private static void coordinateScriptReferences(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        int table = 0xc00;
        int first = BASE + 0x13ff, second = BASE + 0x13f1;
        int[][] rows = {
            {4, 4, 0}, {5, 6, first}, {0, 0, first}, {33, 1, first},
            {2, 2, second}, {5, 6, BASE + 0x1400}, {5, 6, first}
        };
        x.rom[x.events + 2] = (byte) rows.length;
        word(x.rom, x.events + 12, BASE + table);
        for (int i = 0; i < rows.length; i++) {
            int p = table + i * 16;
            half(x.rom, p, rows[i][0]); half(x.rom, p + 2, rows[i][1]); word(x.rom, p + 12, rows[i][2]);
            half(x.rom, p + 6, i == 4 ? 0 : 0xffff);
            half(x.rom, p + 8, 0xff00 + i);
        }
        Files.write(f.toPath(), x.rom);
        var map = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic references");
        var triggers = RomMapTriggerIndex.read(map, null);
        expect(triggers.size() == 2 && triggers.get(0).value() == 0 && triggers.get(1).value() == 65535,
                "raw zero and unsigned trigger words kept in numeric order");
        var sharedTrigger = triggers.get(1);
        expect(sharedTrigger.mapCount() == 6
                && sharedTrigger.rows().stream().map(RomMapTriggerIndex.Row::slot).toList()
                   .equals(java.util.List.of(0, 1, 2, 3, 5, 6))
                && sharedTrigger.rows().get(5).index() == 0xff06,
                "source order and unsigned indices independent of script availability");
        expect(!sharedTrigger.rows().get(2).canHighlight() && !sharedTrigger.rows().get(3).canHighlight(),
                "undefined and outside coordinate cells are not highlighted");
        var triggerCell = TileRectangle.inside(map.width, map.height, 5, 6, 5, 6);
        var scopedTriggers = RomMapTriggerIndex.read(map, triggerCell);
        expect(scopedTriggers.size() == 1 && scopedTriggers.get(0).mapCount() == 6
                && scopedTriggers.get(0).rows().stream().map(RomMapTriggerIndex.Row::slot).toList()
                   .equals(java.util.List.of(1, 5, 6)), "area retains map-wide counts and stacked source slots");
        expect(RomMapTriggerIndex.read(map, TileRectangle.inside(map.width, map.height, 7, 7, 7, 7)).isEmpty(),
                "no placeholder group on empty selection");
        try {
            scopedTriggers.get(0).rows().clear();
            throw new AssertionError("Mutable trigger results");
        } catch (UnsupportedOperationException expected) { checks++; }
        System.out.println("STUDIO_SYNTHETIC_COORDINATE_TRIGGER_WORDS_SCOPED_READONLY_OK");
        var all = RomMapCoordinateScripts.read(map, null);
        expect(all.addresses.size() == 2 && all.absent == 1 && all.outsideRom == 1 && all.unclassified == 0,
                "classifications do not group zero and outside-ROM addresses");
        expect(all.addresses.get(0).value == second && all.addresses.get(1).value == first,
                "literal unsigned address order, with no alignment inference");
        var shared = all.addresses.get(1);
        expect(shared.mapCount == 4 && shared.occurrences.size() == 4
                && shared.occurrences.stream().map(r -> r.slot).toList().equals(java.util.List.of(1, 2, 3, 6)),
                "one address retains original source order including stacked rows");
        expect(shared.occurrences.get(0).canHighlight()
                && shared.occurrences.get(1).location == RomMapEventIndex.Location.UNDEFINED_CELL
                && !shared.occurrences.get(1).canHighlight()
                && shared.occurrences.get(2).location == RomMapEventIndex.Location.OUTSIDE_LAYOUT
                && !shared.occurrences.get(2).canHighlight(), "pointer range never confirms recorded location");
        var cell = TileRectangle.inside(map.width, map.height, 5, 6, 5, 6);
        var scoped = RomMapCoordinateScripts.read(map, cell);
        expect(scoped.addresses.size() == 1 && scoped.absent == 0 && scoped.outsideRom == 1
                && scoped.addresses.get(0).mapCount == 4
                && scoped.addresses.get(0).occurrences.stream().map(r -> r.slot).toList().equals(java.util.List.of(1, 6)),
                "area scopes visible rows without hiding the other map references");
        expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "inspection leaves source bytes unchanged");
        try {
            scoped.addresses.get(0).occurrences.clear();
            throw new AssertionError("Mutable reference results");
        } catch (UnsupportedOperationException expected) { checks++; }
        try {
            RomMapCoordinateScripts.read(map, TileRectangle.inside(32, 32, 11, 0, 12, 0));
            throw new AssertionError("Accepted selection outside the map");
        } catch (IndexOutOfBoundsException expected) { checks++; }
        System.out.println("STUDIO_SYNTHETIC_COORDINATE_SCRIPT_REFERENCES_SCOPED_UNRESOLVED_AND_READONLY_OK");
    }

    private static void objectScriptReferences(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        int script = BASE + x.rom.length - 1, table = 0xc00;
        x.rom[x.events] = 4;
        word(x.rom, x.events + 4, BASE + table);
        System.arraycopy(x.rom, x.object, x.rom, table, 48);
        System.arraycopy(x.rom, x.object, x.rom, table + 48, 48);
        x.rom[table + 74] = 0; // fourth slot ordinary, at out-of-layout coordinates
        word(x.rom, table + 16, script);
        word(x.rom, table + 40, script); // clone union, deliberately resembles a pointer
        word(x.rom, table + 64, BASE + x.rom.length);
        word(x.rom, x.coord + 12, script);
        Files.write(f.toPath(), x.rom);
        var map = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic objects");
        expect(map.overlays.get(1).scriptAddress == null, "clone union remains opaque");
        var report = RomMapCoordinateScripts.read(map, null, true);
        expect(report.addresses.size() == 1 && report.absent == 1 && report.outsideRom == 1
                && report.unclassified == 1, "four object classifications");
        var shared = report.addresses.get(0);
        expect(shared.value == script && shared.mapCount == 2
                && shared.occurrences.get(0).kind == RomMapView.OverlayKind.OBJECT
                && shared.occurrences.get(0).slot == 0 && shared.occurrences.get(0).localId == 4
                && shared.occurrences.get(1).kind == RomMapView.OverlayKind.COORDINATE
                && shared.occurrences.get(1).slot == 0, "shared address retains two kinds and independent slots");
        var cell = TileRectangle.inside(map.width, map.height, 2, 1, 2, 1);
        var scoped = RomMapCoordinateScripts.read(map, cell, true);
        expect(scoped.addresses.size() == 1 && scoped.outsideRom == 1
                && scoped.addresses.get(0).mapCount == 2 && scoped.addresses.get(0).occurrences.size() == 1
                && scoped.addresses.get(0).occurrences.get(0).canHighlight(),
                "area only locates ordinary object without hiding out-of-area references");
        expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "object report is read-only");
        System.out.println("STUDIO_SYNTHETIC_OBJECT_SCRIPT_REFERENCE_CLASSES_AND_CROSS_KIND_OK");
    }

    private static void elevationDiagnostics(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        // Ordinary object 2,1 is unequal; warp 3,4 is equal. Move the unsigned
        // coordinate record to undefined terrain, and move the clone in bounds.
        x.rom[x.warp + 4] = 4;
        half(x.rom, x.coord, 0); half(x.rom, x.coord + 2, 0);
        half(x.rom, x.object + 28, 2); half(x.rom, x.object + 30, 1);
        Files.write(f.toPath(), x.rom);
        var view = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic elevations");
        var report = new RomMapEventInspector(view);
        var objects = report.details(2, 1);
        expect(objects.size() == 2 && objects.get(0).contains("Altura 3 · Terreno 1 (distinto)")
                && objects.get(1).contains("Altura no indicada") && !objects.get(1).contains("Terreno "),
                "stacked object rows preserve raw difference and opaque clone");
        expect(report.details(3, 4).get(0).contains("Altura 4 · Terreno 4 (igual)"),
                "equal terrain/event bytes reported as equality only");
        var unknown = report.details(0, 0).get(0);
        expect(unknown.contains("Altura 1") && unknown.contains("Terreno sin definir")
                && !unknown.contains("(distinto)"), "undefined terrain does not create numeric difference");
        expect(report.describeFootprint(3, 4, 2, 1).contains("1 iguales · 1 distintas · 1 sin dato"),
                "reversed selection counts individual records but excludes external tiles");
        expect(!report.describeFootprint(0, 0, 0, 0).contains("Altura registrada vs. terreno"),
                "unsupported position is reported separately, not as equal or distinct");
        expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "height inspection is read-only");
        System.out.println("STUDIO_SYNTHETIC_EVENT_HEIGHT_VS_TERRAIN_READONLY_OK");
    }

    private static void objectMovementDiagnostics(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        // Normal ranges exactly touch the layout edge. Clone uses the same byte
        // patterns in its distinct union member but must never look like movement.
        x.rom[x.object + 9] = (byte) 0xff;
        x.rom[x.object + 10] = 0x12;
        x.rom[x.object + 11] = (byte) 0xfd;
        half(x.rom, x.object + 28, 2); half(x.rom, x.object + 30, 1);
        x.rom[x.object + 33] = (byte) 0xff;
        x.rom[x.object + 34] = (byte) 0xfe;
        Files.write(f.toPath(), x.rom);
        var map = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic movement");
        var details = new RomMapEventInspector(map).details(2, 1);
        expect(details.size() == 2 && details.get(0).contains("Movimiento registrado 255 · Rango X 2 / Y 1")
                && !details.get(0).contains("fuera del mapa"), "byte and nibbles exact, touching edge is not outside");
        expect(map.overlays.get(1).objectMovement == null && !details.get(1).contains("Movimiento"),
                "clone union bytes not interpreted as normal motion");
        x.rom[x.object + 10] = (byte) 0xf0;
        Files.write(f.toPath(), x.rom);
        var outside = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic boundary");
        var line = new RomMapEventInspector(outside).details(2, 1).get(0);
        expect(line.contains("Rango X 0 / Y 15") && line.contains("fuera del mapa (no es una ruta)"),
                "full unsigned range and zero preserved; raw geometry is not gameplay");
        expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "read-only movement diagnostics");
        System.out.println("STUDIO_SYNTHETIC_OBJECT_MOVEMENT_NIBBLES_AND_BOUNDARY_READONLY_OK");
    }

    private static void hiddenItemDiagnostics(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        word(x.rom, x.bg + 8, 0xffff9876);
        Files.write(f.toPath(), x.rom);
        var map = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic hidden item");
        var row = map.overlays.get(4);
        expect(row.hiddenItem.equals(new RomMapView.HiddenItem(0x9876, 255, 127, true))
                && row.scriptAddress == null, "isolates all unsigned packed fields and high bit");
        expect(new RomMapEventInspector(map).details(7, 2).get(0).contains(
                "Objeto oculto registrado 39030 · Índice de bandera 255 · Cantidad registrada 127 · Marca bajo los pies: sí"),
                "details exposes exact recorded values");
        word(x.rom, x.bg + 8, 0);
        Files.write(f.toPath(), x.rom);
        row = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic zero item").overlays.get(4);
        expect(row.hiddenItem.equals(new RomMapView.HiddenItem(0, 0, 0, false)),
                "zero payload retains discriminator and is not converted into defaults");
        for (int kind : new int[]{0, 4, 6, 8, 255}) {
            x.rom[x.bg + 5] = (byte) kind;
            word(x.rom, x.bg + 8, 0xffff9876);
            Files.write(f.toPath(), x.rom);
            var otherwise = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic other background");
            expect(otherwise.overlays.get(4).hiddenItem == null
                    && !new RomMapEventInspector(otherwise).details(7, 2).get(0).contains("Objeto oculto"),
                    "non-hidden union remains opaque");
            expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "ROM is never changed");
        }
        System.out.println("STUDIO_SYNTHETIC_HIDDEN_ITEM_FIELDS_AND_UNION_READONLY_OK");
    }

    private static void backgroundScriptDiagnostics(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        int table = 0xc00, script = BASE + x.rom.length - 1;
        int[] kinds = {7, 0, 1, 2, 3, 4, 5, 6, 8, 255};
        x.rom[x.events + 3] = (byte) kinds.length;
        word(x.rom, x.events + 16, BASE + table);
        word(x.rom, x.coord + 12, script);
        for (int i = 0; i < kinds.length; i++) {
            int at = table + 12 * i;
            half(x.rom, at, i == 4 ? 0 : 7);
            half(x.rom, at + 2, i == 4 ? 0 : 2);
            x.rom[at + 5] = (byte) kinds[i];
            word(x.rom, at + 8, i == 2 ? 0 : i == 3 ? script + 1 : script);
        }
        Files.write(f.toPath(), x.rom);
        var map = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic directional signs");
        var report = RomMapCoordinateScripts.read(map, null, true);
        expect(map.overlays.get(4).hiddenItem != null && map.overlays.get(4).scriptAddress == null,
                "hidden item with pointer-shaped payload is never classified as script");
        for (int i = 6; i < kinds.length; i++)
            expect(map.overlays.get(4 + i).scriptReference == null, "unknown background union stays opaque");
        expect(report.addresses.size() == 1 && report.absent == 2 && report.outsideRom == 1
                && report.unclassified == 1, "background range classes independent from opaque union arms");
        var shared = report.addresses.get(0);
        expect(shared.value == script && shared.mapCount == 4
                && shared.occurrences.get(0).kind == RomMapView.OverlayKind.COORDINATE
                && shared.occurrences.subList(1, 4).stream().map(r -> r.slot).toList()
                        .equals(java.util.List.of(1, 4, 5))
                && !shared.occurrences.get(2).canHighlight(), "mixed table slots and undefined sign remain distinct");
        var rect = TileRectangle.inside(map.width, map.height, 7, 2, 7, 2);
        var scoped = RomMapCoordinateScripts.read(map, rect, true);
        expect(scoped.addresses.get(0).mapCount == 4 && scoped.addresses.get(0).occurrences.size() == 2,
                "scoped sign count preserves whole-map aliases");
        expect(new RomMapEventInspector(map).details(7, 2).stream().anyMatch(
                line -> line.contains("Orientación registrada: oeste") && line.contains("no inspeccionada")),
                "direction and literal address appear without opening the script");
        expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "source bytes untouched");
        System.out.println("STUDIO_SYNTHETIC_BACKGROUND_DIRECTIONAL_SCRIPT_READONLY_OK");
    }

    private static void objectCloneTargets(File f) throws IOException {
        Fixture x = new Fixture(true, 12, 9);
        int source = x.object + 24;
        int[][] tuples = {{0, 0, 0}, {0xffff, 0x8042, 255}, {6, 17, 4}};
        for (int kind : new int[]{0, 1, 254, 255}) {
            x.rom[source + 2] = (byte) kind;
            for (int[] tuple : tuples) {
                for (int coordX : new int[]{2, -2}) {
                    half(x.rom, source + 4, coordX);
                    x.rom[source + 8] = (byte) tuple[2];
                    x.rom[source + 9] = 23;
                    x.rom[source + 10] = 42;
                    x.rom[source + 11] = 55;
                    half(x.rom, source + 12, tuple[1]);
                    half(x.rom, source + 14, tuple[0]);
                    word(x.rom, source + 16, BASE + x.header);
                    Files.write(f.toPath(), x.rom);
                    var map = FireRedMapReader.readSchema(f, BASE + x.header, "Synthetic clone");
                    var row = map.overlays.get(1);
                    var inspector = new RomMapEventInspector(map);
                    var lines = row.inMap ? inspector.details(coordX, 0) : inspector.unresolved();
                    if (kind == 255) {
                        expect(new RomMapView.ObjectCloneTarget(tuple[0], tuple[1], tuple[2]).equals(row.objectCloneTarget),
                                "clone target fields retain unsigned values and field order");
                        expect(row.elevation == null && row.objectMovement == null && row.scriptReference == null
                                && row.destinationMapGroup == null, "clone fields are not mixed with other union members");
                        expect(lines.stream().anyMatch(line -> line.contains("Clon: destino registrado "
                                + tuple[0] + "/" + tuple[1] + " · ID objetivo " + tuple[2] + " (no comprobado)")),
                                "clone tuple is visible even for an out-of-map record, but never confirmed");
                    } else {
                        expect(row.objectCloneTarget == null && lines.stream().noneMatch(line -> line.contains("Clon:")),
                                "identical bytes in other kinds are never decoded as a clone");
                    }
                    expect(java.util.Arrays.equals(Files.readAllBytes(f.toPath()), x.rom), "no ROM writes");
                }
            }
        }
        System.out.println("STUDIO_SYNTHETIC_OBJECT_CLONE_TARGET_UNSIGNED_AND_READONLY_OK");
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1) exactRetail(new File(args[0]));
        else if (args.length != 0) throw new IllegalArgumentException("Optional exact local Rev1 ROM only");
        File file = File.createTempFile("firered-map-fixture", ".gba");
        try {
            coordinateScriptReferences(file);
            objectScriptReferences(file);
            elevationDiagnostics(file);
            objectMovementDiagnostics(file);
            hiddenItemDiagnostics(file);
            backgroundScriptDiagnostics(file);
            objectCloneTargets(file);
            Fixture shapeA = new Fixture(false, 12, 9);
            Fixture shapeB = new Fixture(true, 16, 16);
            positive(file, shapeA);
            positive(file, shapeB);
            negatives(file, shapeA);
            negatives(file, shapeB);
            profileRefusal(file, shapeB);
            collision(file,shapeA);
            collision(file,shapeB);
            draft(file,shapeA);
        } finally {
            Files.deleteIfExists(file.toPath());
        }
        System.out.println("PASS FireRed map schema: " + checks + " geometry, overlay and refusal checks");
    }
}
