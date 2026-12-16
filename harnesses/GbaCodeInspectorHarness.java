package studio.gba.harness;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import studio.gba.core.GbaCodeInspector;
import studio.gba.core.GbaCodeInspector.Kind;
import studio.gba.core.GbaCodeInspector.Mode;
import studio.gba.core.GbaCodeInspector.Row;

public final class GbaCodeInspectorHarness {
    private static final int BASE = GbaCodeInspector.ROM_BASE;
    private static int checks;

    private static void expect(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }

    private static void rejected(Runnable task) {
        try {
            task.run();
        } catch (IllegalArgumentException expected) {
            checks++;
            return;
        }
        throw new AssertionError("accepted invalid start or row budget");
    }

    private static void half(byte[] b, int p, int v) {
        b[p] = (byte) v;
        b[p + 1] = (byte) (v >>> 8);
    }

    private static void word(byte[] b, int p, int v) {
        half(b, p, v);
        half(b, p + 2, v >>> 16);
    }

    private static void direct(Row row, Mode mode, int target, boolean conditional, boolean inRom) {
        expect(row.kind == Kind.DIRECT_BRANCH && row.targetAddress == target && row.targetMode == mode &&
               row.conditional == conditional && row.targetInRom == inRom, "bad branch " + row.mnemonic);
    }

    private static void decoded(Row row, String mnemonic, String operands) {
        expect(row.kind == Kind.INSTRUCTION && row.mnemonic.equals(mnemonic) &&
               row.operands.equals(operands) && row.targetAddress == null && row.targetMode == null,
               "bad instruction: " + row.mnemonic + " " + row.operands);
    }

    private static void unknown(Row row, Kind kind, int raw, int width) {
        expect(row.kind == kind && row.raw == raw && row.width == width &&
               row.targetAddress == null && row.targetMode == null, "unclassified bytes changed or fabricated");
    }

    private static void arm() {
        byte[] b = new byte[53];
        word(b, 0, 0x0b000003);  // BLEQ → 20
        word(b, 4, 0xeafffffd);  // B → 0
        word(b, 8, 0xe12fff1e);  // BX LR, no target claimed
        word(b, 12, 0xe3a00480); // MOV R0, #0x80000000
        word(b, 16, 0xe5923004); // LDR R3, [R2, #4]
        word(b, 20, 0xe92d4003); // STMDB SP!, {R0, R1, LR}
        word(b, 24, 0xef060000); // SWI
        word(b, 28, 0xfa000001); // not v4T BLX
        word(b, 32, 0xe10f0000); // MRS is outside this subset
        word(b, 36, 0xeaffffff); // first byte in file but no full target instruction if near end tests below
        word(b, 40, 0xea7fffff); // maximum positive displacement
        word(b, 44, 0xea800000); // minimum negative displacement
        word(b, 48, 0xeaffffff); // target 52 has only one byte
        b[52] = (byte) 0xce;
        byte[] before = b.clone();
        List<Row> rows = GbaCodeInspector.inspect(b, BASE, Mode.ARM, 20);
        direct(rows.get(0), Mode.ARM, BASE + 20, true, true);
        direct(rows.get(1), Mode.ARM, BASE, false, true);
        decoded(rows.get(2), "BX", "LR");
        decoded(rows.get(3), "MOV", "R0, #0x80000000");
        decoded(rows.get(4), "LDR", "R3, [R2, #0x4]");
        decoded(rows.get(5), "STMDB", "SP!, {R0, R1, LR}");
        decoded(rows.get(6), "SWI", "#0x60000");
        unknown(rows.get(7), Kind.UNKNOWN, 0xfa000001, 4);
        unknown(rows.get(8), Kind.UNKNOWN, 0xe10f0000, 4);
        direct(rows.get(9), Mode.ARM, BASE + 40, false, true);
        direct(rows.get(10), Mode.ARM, BASE + 48 + 0x1fffffc, false, false);
        direct(rows.get(11), Mode.ARM, BASE + 52 - 0x2000000, false, false);
        direct(rows.get(12), Mode.ARM, BASE + 52, false, false);
        unknown(rows.get(13), Kind.TRUNCATED, 0xce, 1);
        expect(rows.size() == 14 && Arrays.equals(b, before), "ARM preview changed ROM");
    }

    private static void thumb() {
        byte[] b = new byte[39];
        half(b, 0, 0xd002);  // BEQ → 8
        half(b, 2, 0xe7fd); // B → 0
        half(b, 4, 0xf000); half(b, 6, 0xf804); // BL → 16
        half(b, 8, 0xf7ff); half(b, 10, 0xfffb); // BL → 2
        half(b, 12, 0x4770);
        half(b, 14, 0xf000); half(b, 16, 0x2001); // malformed prefix must not swallow MOVS
        half(b, 18, 0xf800); // orphan suffix
        half(b, 20, 0xdf06);
        half(b, 22, 0xde00);
        half(b, 24, 0x4780); // BLX is outside ARMv4T
        half(b, 26, 0xb501);
        half(b, 28, 0xbd01);
        half(b, 30, 0x4902);
        half(b, 32, 0x5681);
        half(b, 34, 0x0808);
        half(b, 36, 0xf002);
        b[38] = (byte) 0xe1;
        List<Row> rows = GbaCodeInspector.inspect(b, BASE, Mode.THUMB, 40);
        direct(rows.get(0), Mode.THUMB, BASE + 8, true, true);
        direct(rows.get(1), Mode.THUMB, BASE, false, true);
        direct(rows.get(2), Mode.THUMB, BASE + 16, false, true);
        expect(rows.get(2).raw == 0xf804f000 && rows.get(2).width == 4, "BL width/raw");
        direct(rows.get(3), Mode.THUMB, BASE + 2, false, true);
        decoded(rows.get(4), "BX", "LR");
        unknown(rows.get(5), Kind.UNKNOWN, 0xf000, 2);
        decoded(rows.get(6), "MOVS", "R0, #0x1");
        unknown(rows.get(7), Kind.UNKNOWN, 0xf800, 2);
        decoded(rows.get(8), "SWI", "#0x6");
        unknown(rows.get(9), Kind.UNKNOWN, 0xde00, 2);
        unknown(rows.get(10), Kind.UNKNOWN, 0x4780, 2);
        decoded(rows.get(11), "PUSH", "{R0, LR}");
        decoded(rows.get(12), "POP", "{R0, PC}");
        decoded(rows.get(13), "LDR", "R1, [PC, #0x8]");
        decoded(rows.get(14), "LDRSB", "R1, [R0, R2]");
        decoded(rows.get(15), "LSRS", "R0, R1, #32");
        unknown(rows.get(16), Kind.TRUNCATED, 0xe1f002, 3);
        expect(rows.size() == 17 && rows.get(3).address == BASE + 8, "Thumb row PC/length");
        for (int cc = 0; cc < 14; cc++) for (int d = -128; d < 128; d++) {
            half(b, 20, 0xd000 | cc << 8 | (d & 255));
            int relative = 24 + d * 2;
            direct(GbaCodeInspector.inspect(b, BASE + 20, Mode.THUMB, 1).get(0),
                   Mode.THUMB, BASE + relative, true, relative >= 0 && relative <= b.length - 2);
        }
        for (int d = -1024; d < 1024; d++) {
            half(b, 20, 0xe000 | (d & 2047));
            int relative = 24 + d * 2;
            direct(GbaCodeInspector.inspect(b, BASE + 20, Mode.THUMB, 1).get(0),
                   Mode.THUMB, BASE + relative, false, relative >= 0 && relative <= b.length - 2);
        }
    }

    private static void limitsAndFiles() throws Exception {
        byte[] b = new byte[1028];
        word(b, 0, 0xea0000fe); // B to 1024; outside requested preview window but inside ROM
        rejected(() -> GbaCodeInspector.inspect(b, BASE + 1, Mode.THUMB, 1));
        rejected(() -> GbaCodeInspector.inspect(b, BASE + 2, Mode.ARM, 1));
        rejected(() -> GbaCodeInspector.inspect(b, BASE - 4, Mode.ARM, 1));
        rejected(() -> GbaCodeInspector.inspect(b, BASE + b.length, Mode.THUMB, 1));
        rejected(() -> GbaCodeInspector.inspect(b, BASE, null, 1));
        rejected(() -> GbaCodeInspector.inspect(b, BASE, Mode.ARM, 0));
        rejected(() -> GbaCodeInspector.inspect(b, BASE, Mode.ARM, 257));
        List<Row> bounded = GbaCodeInspector.inspect(b, BASE, Mode.ARM, 256);
        expect(bounded.size() == 256, "preview row limit");
        try {
            bounded.clear();
            throw new AssertionError("mutable result");
        } catch (UnsupportedOperationException expected) {
            checks++;
        }
        File file = File.createTempFile("gba-instruction-view", ".gba");
        try {
            Files.write(file.toPath(), b);
            Row row = GbaCodeInspector.inspect(file, BASE, Mode.ARM, 1).get(0);
            direct(row, Mode.ARM, BASE + 1024, false, true);
            expect(row.raw == bounded.get(0).raw, "byte array/window differ");
            try (RandomAccessFile sparse = new RandomAccessFile(file, "rw")) {
                sparse.setLength(GbaCodeInspector.ROM_WINDOW_BYTES);
                sparse.seek(GbaCodeInspector.ROM_WINDOW_BYTES - 2L);
                sparse.write(new byte[]{0x70, 0x47});
            }
            int last = BASE + GbaCodeInspector.ROM_WINDOW_BYTES - 2;
            List<Row> end = GbaCodeInspector.inspect(file, last, Mode.THUMB, 256);
            expect(end.size() == 1 && end.get(0).address == last, "bounded file view near end");
            decoded(end.get(0), "BX", "LR");
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private static void literal(GbaCodeInspector.PreviewRow row, Integer address, Integer value) {
        expect(java.util.Objects.equals(row.literalAddress, address) &&
               java.util.Objects.equals(row.literalWord, value), "unexpected literal at " +
               Integer.toHexString(row.instruction.address));
    }

    private static void literalPreview() throws Exception {
        byte[] b = new byte[75];
        word(b, 0, 0xe59f0038); // ARM PC+8 + 56 = 64, outside the preview.
        word(b, 4, 0x151f100c); // LDRNE R1, [PC, #-12] -> 0
        word(b, 8, 0xe59f2034); // -> 68
        word(b, 12, 0xe59f3034); // -> 72, only three bytes available
        word(b, 16, 0xe59f4029); // -> 65, not an aligned literal
        word(b, 20, 0xe51f5020); // -> outside the cart
        word(b, 24, 0xe5bf6020); // preindexed writeback
        word(b, 28, 0xe49f7010); // postindexed
        word(b, 32, 0xe5df8018); // byte load
        word(b, 36, 0xe79f9003); // register offset
        word(b, 40, 0xe58fa010); // store
        word(b, 44, 0xe59ff00c); // PC destination not inferred
        half(b, 48, 0x4803); // Thumb PC+4 = 52; +12 -> 64
        half(b, 50, 0x4903); // Thumb PC+4 aligns back to 52; +12 -> 64
        half(b, 52, 0x4a04); // -> 72, truncated data
        half(b, 54, 0x9803); // SP-relative (not PC)
        half(b, 56, 0x4770); // BX LR, no inferred data or target
        word(b, 64, 0x891234fe);
        word(b, 68, 0); // zero is a read, not missing data
        File file=File.createTempFile("gba-literal-preview", ".gba");
        try {
            Files.write(file.toPath(), b);
            var arm = GbaCodeInspector.previewWithLiterals(file, BASE, Mode.ARM, 12);
            literal(arm.get(0), BASE+64, 0x891234fe);
            literal(arm.get(1), BASE, 0xe59f0038);
            literal(arm.get(2), BASE+68, 0);
            literal(arm.get(3), BASE+72, null);
            literal(arm.get(4), BASE+65, null);
            literal(arm.get(5), BASE-4, null);
            for (int i=6;i<arm.size();i++) literal(arm.get(i), null, null);
            var thumb = GbaCodeInspector.previewWithLiterals(file, BASE+48, Mode.THUMB, 5);
            literal(thumb.get(0), BASE+64, 0x891234fe);
            literal(thumb.get(1), BASE+64, 0x891234fe);
            literal(thumb.get(2), BASE+72, null);
            literal(thumb.get(3), null, null);
            literal(thumb.get(4), null, null);
            expect(arm.size()==12 && thumb.size()==5 && Arrays.equals(b,Files.readAllBytes(file.toPath())),
                   "read-only annotated window changed geometry or bytes");
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private static void navigation() throws Exception {
        byte[] b = new byte[40];
        half(b, 0, 0xd001); // target 6: second halfword of displayed BL
        half(b, 2, 0xe7fd); // target 0
        half(b, 4, 0xf000);
        half(b, 6, 0xf804); // target 16
        half(b, 8, 0xe3ff); // target beyond end
        half(b, 10, 0x4770); // indirect BX
        half(b, 16, 0x2001);
        word(b, 20, 0xea000002); // target 36 (outside preview, inside ROM)
        word(b, 24, 0xe12fff1e); // indirect
        word(b, 28, 0xea000001); // target 40, beyond last full instruction
        word(b, 36, 0xe3a00018);
        File file=File.createTempFile("gba-code-navigation", ".gba");
        try {
            Files.write(file.toPath(), b);
            var thumb=GbaCodeInspector.directNavigationTargets(
                GbaCodeInspector.previewWithLiterals(file, BASE, Mode.THUMB, 6));
            expect(thumb.size()==2 && thumb.get(0).address==BASE+2 && thumb.get(1).address==BASE+4,
                "omit BL interior, indirect, and out-of-ROM destinations");
            direct(thumb.get(0),Mode.THUMB,BASE,false,true);
            direct(thumb.get(1),Mode.THUMB,BASE+16,false,true);
            var picked=thumb.get(1);
            decoded(GbaCodeInspector.previewWithLiterals(file,picked.targetAddress,picked.targetMode,1)
                .get(0).instruction,"MOVS","R0, #0x1");
            var arm=GbaCodeInspector.directNavigationTargets(
                GbaCodeInspector.previewWithLiterals(file, BASE+20, Mode.ARM, 3));
            expect(arm.size()==1,"ARM navigation bounded to aligned resident direct targets");
            var chosen=arm.get(0);
            direct(chosen,Mode.ARM,BASE+36,false,true);
            decoded(GbaCodeInspector.previewWithLiterals(file,chosen.targetAddress,chosen.targetMode,1)
                .get(0).instruction,"MOV","R0, #0x18");
            expect(Arrays.equals(b,Files.readAllBytes(file.toPath())),"navigation changed source bytes");
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private static void navigationHistory() {
        var history=new GbaCodeInspector.Navigation();
        var arm=new GbaCodeInspector.CodeLocation(BASE,Mode.ARM);
        var thumb=new GbaCodeInspector.CodeLocation(BASE,Mode.THUMB);
        expect(history.current()==null && !history.returnTo(arm),"empty history");
        history.visit(arm);
        history.visit(arm);
        expect(history.previous()==null,"duplicate load should not add an entry");
        history.visit(thumb);
        expect(history.previous().equals(arm),"same address in different mode retains history");
        expect(!history.returnTo(thumb) && history.current().equals(thumb),"stale return cannot mutate history");
        expect(history.returnTo(arm) && history.previous()==null,"return restores mode without adding an entry");
        for(int i=1;i<=20;i++) history.visit(new GbaCodeInspector.CodeLocation(BASE+4*i,Mode.ARM));
        for(int i=19;i>=4;i--){
            var expected=new GbaCodeInspector.CodeLocation(BASE+4*i,Mode.ARM);
            expect(history.previous().equals(expected) && history.returnTo(expected),"bounded back order at "+i);
        }
        expect(history.previous()==null,"back-stack cap of sixteen");
        rejected(()->new GbaCodeInspector.CodeLocation(BASE+2,Mode.ARM));
    }

    public static void main(String[] args) throws Exception {
        arm();
        thumb();
        limitsAndFiles();
        literalPreview();
        navigation();
        navigationHistory();
        System.out.println("PASS GBA ARM/Thumb preview: " + checks + " syntax, branch, ownership, and window checks");
    }
}
