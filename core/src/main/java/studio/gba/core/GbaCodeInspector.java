package studio.gba.core;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Bounded, read-only ARMv4T instruction preview. Recognition is not reachability. */
public final class GbaCodeInspector {
    public static final int ROM_BASE = 0x08000000;
    public static final int ROM_WINDOW_BYTES = 0x02000000;
    public static final int MAX_ROWS = 256;

    public enum Mode { ARM, THUMB }
    public enum Kind { INSTRUCTION, DIRECT_BRANCH, UNKNOWN, TRUNCATED }

    public record CodeLocation(int address, Mode mode) {
        public CodeLocation {
            checkStart(address, mode, 1, ROM_WINDOW_BYTES);
        }
    }

    /** Back stack for a single open ROM inspection session. Call only after a successful read. */
    public static final class Navigation {
        private static final int BACK_LIMIT = 16;
        private final java.util.ArrayDeque<CodeLocation> back = new java.util.ArrayDeque<>();
        private CodeLocation current;

        public CodeLocation current() { return current; }
        public CodeLocation previous() { return back.peekLast(); }

        public void visit(CodeLocation location) {
            if (location == null) throw new IllegalArgumentException("Location required");
            if (location.equals(current)) return;
            if (current != null) {
                if (back.size() == BACK_LIMIT) back.removeFirst();
                back.addLast(current);
            }
            current = location;
        }

        /** Never mutate the stack for a stale navigation completion. */
        public boolean returnTo(CodeLocation location) {
            if (location == null || !location.equals(previous())) return false;
            current = back.removeLast();
            return true;
        }
    }

    public static final class Row {
        public final int address, raw, width;
        public final Kind kind;
        public final String mnemonic, operands;
        public final Integer targetAddress;
        public final Mode targetMode;
        public final boolean targetInRom, conditional;

        private Row(int address, int raw, int width, Kind kind, String mnemonic, String operands,
                    Integer targetAddress, Mode targetMode, boolean targetInRom, boolean conditional) {
            this.address = address;
            this.raw = raw;
            this.width = width;
            this.kind = kind;
            this.mnemonic = mnemonic;
            this.operands = operands;
            this.targetAddress = targetAddress;
            this.targetMode = targetMode;
            this.targetInRom = targetInRom;
            this.conditional = conditional;
        }
    }

    private static final String[] COND = {
        "EQ", "NE", "CS", "CC", "MI", "PL", "VS", "VC",
        "HI", "LS", "GE", "LT", "GT", "LE", "", ""
    };
    private static final String[] ARM_ALU = {
        "AND", "EOR", "SUB", "RSB", "ADD", "ADC", "SBC", "RSC",
        "TST", "TEQ", "CMP", "CMN", "ORR", "MOV", "BIC", "MVN"
    };
    private static final String[] THUMB_ALU = {
        "ANDS", "EORS", "LSLS", "LSRS", "ASRS", "ADCS", "SBCS", "RORS",
        "TST", "NEGS", "CMP", "CMN", "ORRS", "MULS", "BICS", "MVNS"
    };
    private static final String[] SHIFTS = {"LSL", "LSR", "ASR", "ROR"};
    private static final String[] THUMB_MEM = {"STR", "STRH", "STRB", "LDRSB", "LDR", "LDRH", "LDRB", "LDRSH"};

    private GbaCodeInspector() {}

    /**
     * Preview up to maxRows from an aligned CPU PC in the canonical Game Pak window.
     * Thumb mode is supplied independently; do not set bit zero in the PC. Unknown
     * bytes are never guessed or executed. The returned list has no references to rom.
     */
    public static List<Row> inspect(byte[] rom, int pc, Mode mode, int maxRows) {
        if (rom == null) throw new IllegalArgumentException("ROM is required");
        int length = Math.min(rom.length, ROM_WINDOW_BYTES);
        int start = checkStart(pc, mode, maxRows, length);
        return decodeWindow(rom, start, pc, mode, maxRows, length, length - start);
    }

    /** Read only the bounded preview window, not the whole file. */
    public static List<Row> inspect(File rom, int pc, Mode mode, int maxRows) throws IOException {
        if (rom == null) throw new IllegalArgumentException("ROM is required");
        try (RandomAccessFile file = new RandomAccessFile(rom, "r")) {
            int length = (int) Math.min(file.length(), ROM_WINDOW_BYTES);
            int start = checkStart(pc, mode, maxRows, length);
            byte[] window = new byte[Math.min(maxRows * 4, length - start)];
            file.seek(start);
            file.readFully(window);
            return decodeWindow(window, 0, pc, mode, maxRows, length, window.length);
        }
    }

    /** One linear row and, where supported, its statically addressed literal word. */
    public static final class PreviewRow {
        public final Row instruction;
        public final Integer literalAddress, literalWord;

        private PreviewRow(Row instruction, Integer literalAddress, Integer literalWord) {
            this.instruction = instruction;
            this.literalAddress = literalAddress;
            this.literalWord = literalWord;
        }
    }

    /** Read only the preview window and aligned, in-file literal words. Nothing is executed. */
    public static List<PreviewRow> previewWithLiterals(File rom, int pc, Mode mode, int maxRows)
            throws IOException {
        if (rom == null) throw new IllegalArgumentException("ROM is required");
        try (RandomAccessFile file = new RandomAccessFile(rom, "r")) {
            int length = (int) Math.min(file.length(), ROM_WINDOW_BYTES);
            int start = checkStart(pc, mode, maxRows, length);
            byte[] window = new byte[Math.min(maxRows * 4, length - start)];
            file.seek(start);
            file.readFully(window);
            List<PreviewRow> out = new ArrayList<>();
            for (Row row : decodeWindow(window, 0, pc, mode, maxRows, length, window.length)) {
                Integer address = literalAddress(row, mode);
                Integer word = null;
                if (address != null && (address & 3) == 0 &&
                        address >= ROM_BASE && address <= ROM_BASE + length - 4) {
                    file.seek(address - ROM_BASE);
                    word = Integer.reverseBytes(file.readInt());
                }
                out.add(new PreviewRow(row, address, word));
            }
            return Collections.unmodifiableList(out);
        }
    }

    /**
     * Direct destinations from the displayed rows, in listing order. Do not offer
     * indirect/out-of-ROM targets, or the middle of a multi-halfword row in view.
     * This is navigation through a linear reading, not a claim of reachable code.
     */
    public static List<Row> directNavigationTargets(List<PreviewRow> preview) {
        if (preview == null || preview.size() > MAX_ROWS) throw new IllegalArgumentException("Invalid preview");
        List<Row> targets = new ArrayList<>();
        for (PreviewRow entry : preview) {
            Row branch = entry.instruction;
            if (branch.kind != Kind.DIRECT_BRANCH || !branch.targetInRom) continue;
            boolean splitsRow = false;
            for (PreviewRow neighbor : preview) {
                Row row = neighbor.instruction;
                if (branch.targetAddress > row.address && branch.targetAddress < row.address + row.width) {
                    splitsRow = true;
                    break;
                }
            }
            if (!splitsRow) targets.add(branch);
        }
        return Collections.unmodifiableList(targets);
    }

    private static Integer literalAddress(Row row, Mode mode) {
        if (row.kind != Kind.INSTRUCTION) return null;
        int w = row.raw;
        if (mode == Mode.THUMB && row.width == 2 && (w & 0xf800) == 0x4800) {
            return ((row.address + 4) & ~3) + ((w & 255) << 2);
        }
        // ARM: immediate unsigned word, pre-indexed without writeback, Rn=PC, Rd!=PC.
        if (mode == Mode.ARM && (w & 0x0f7f0000) == 0x051f0000 &&
                (w & 0xf000) != 0xf000) {
            int offset = w & 0xfff;
            return row.address + 8 + ((w & 0x00800000) != 0 ? offset : -offset);
        }
        return null;
    }

    /** Exports a selected linear window as exact GNU assembler data, not recovered source. */
    public static void exportAssembly(File rom, int pc, Mode mode, int maxRows, OutputStream target)
            throws IOException {
        if (rom == null || target == null) throw new IllegalArgumentException("ROM y destino requeridos");
        byte[] window;
        long size;
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        int start;
        try (RandomAccessFile file = new RandomAccessFile(rom, "r")) {
            size = file.length();
            if (size > ROM_WINDOW_BYTES) throw new IOException("La ROM supera 32 MiB");
            start = checkStart(pc,mode,maxRows,(int)size);
            window = new byte[Math.min(maxRows * 4, (int)size - start)];
            byte[] buffer = new byte[8192];
            for (int offset = 0; offset < size; ) {
                int n = Math.min(buffer.length,(int)size-offset);
                file.readFully(buffer,0,n);
                digest.update(buffer,0,n);
                int from = Math.max(offset,start), to = Math.min(offset+n,start+window.length);
                if (to > from) System.arraycopy(buffer,from-offset,window,from-start,to-from);
                offset += n;
            }
            if (file.read() != -1) throw new IOException("Cambió el tamaño de la ROM");
        }
        StringBuilder out = new StringBuilder();
        out.append("/* GBA Studio: datos del cartucho, no codigo fuente recuperado.\n")
            .append(" * Lectura lineal: no demuestra que estas instrucciones se ejecuten.\n")
            .append(" * SHA-256 ROM: ");
        for (byte b : digest.digest()) out.append(String.format(Locale.ROOT,"%02x",b&255));
        out.append(String.format(Locale.ROOT,
            "\n * ROM bytes: %d; inicio CPU: 0x%08X; offset ROM: 0x%08X; modo: %s\n */\n"
            + ".section .rodata.studio_rom, \"a\"\n"
            + ".set studio_origin, 0x%08X\n"
            + "studio_rom_begin:\n",size,pc,start,mode,pc));
        for (Row line : decodeWindow(window,0,pc,mode,maxRows,(int)size,window.length)) {
            out.append(String.format(Locale.ROOT,"  /* %08X  %s",line.address,line.kind));
            if (!line.mnemonic.isEmpty()) out.append("  ").append(line.mnemonic).append(" ").append(line.operands);
            if (line.targetAddress != null) {
                out.append(String.format(Locale.ROOT,"  -> %08X",line.targetAddress));
                if (!line.targetInRom) out.append(" (fuera de ROM)");
            }
            out.append(" */\n  .byte ");
            for (int i=0;i<line.width;i++) {
                if (i!=0) out.append(", ");
                out.append(String.format(Locale.ROOT,"0x%02X",line.raw >>> (8*i) & 255));
            }
            out.append('\n');
        }
        out.append("studio_rom_end:\n");
        target.write(out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static int checkStart(int pc, Mode mode, int maxRows, int length) {
        if (mode == null) throw new IllegalArgumentException("Instruction mode is required");
        if (maxRows < 1 || maxRows > MAX_ROWS) throw new IllegalArgumentException("Row count must be 1..256");
        final int unit = mode == Mode.ARM ? 4 : 2;
        if (pc < ROM_BASE || pc >= ROM_BASE + length || (pc & (unit - 1)) != 0) {
            throw new IllegalArgumentException("PC must be aligned and inside the cartridge");
        }
        return pc - ROM_BASE;
    }

    private static List<Row> decodeWindow(byte[] rom, int start, int pc, Mode mode, int maxRows, int length, int window) {
        final int unit = mode == Mode.ARM ? 4 : 2;
        List<Row> out = new ArrayList<>(Math.min(maxRows, 32));
        for (int at = start; at < start + window && out.size() < maxRows; ) {
            int left = start + window - at, address = pc + at - start;
            if (left < unit) {
                out.add(unclassified(address, read(rom, at, left), left, Kind.TRUNCATED));
                break;
            }
            final int raw = read(rom, at, unit);
            Row row;
            if (mode == Mode.ARM) {
                row = arm(address, raw, length);
            } else if ((raw & 0xf800) == 0xf000) {
                if (left < 4) {
                    row = unclassified(address, read(rom, at, left), left, Kind.TRUNCATED);
                } else {
                    int low = read(rom, at + 2, 2);
                    if ((low & 0xf800) == 0xf800) {
                        int displacement = ((raw & 0x7ff) << 21 >> 9) + ((low & 0x7ff) << 1);
                        row = branch(address, raw | (low << 16), 4, "BL", address + 4 + displacement,
                                     Mode.THUMB, length, false);
                    } else {
                        // A malformed prefix owns only its own halfword.
                        row = unclassified(address, raw, 2, Kind.UNKNOWN);
                    }
                }
            } else {
                row = thumb(address, raw, length);
            }
            out.add(row);
            at += row.width;
        }
        return Collections.unmodifiableList(out);
    }

    private static int read(byte[] rom, int at, int width) {
        int raw = 0;
        for (int i = 0; i < width; i++) raw |= (rom[at + i] & 255) << (8 * i);
        return raw;
    }

    private static Row unclassified(int at, int raw, int width, Kind kind) {
        return new Row(at, raw, width, kind, "", "", null, null, false, false);
    }

    private static Row normal(int at, int raw, int width, String m, String operands, boolean conditional) {
        return new Row(at, raw, width, Kind.INSTRUCTION, m, operands, null, null, false, conditional);
    }

    private static Row branch(int at, int raw, int width, String m, int target,
                              Mode mode, int length, boolean conditional) {
        final int alignment = mode == Mode.ARM ? 4 : 2;
        final boolean resident = target >= ROM_BASE && target <= ROM_BASE + length - alignment
            && (target & (alignment - 1)) == 0;
        return new Row(at, raw, width, Kind.DIRECT_BRANCH, m, String.format(Locale.ROOT, "0x%08X", target),
                       target, mode, resident, conditional);
    }

    private static String r(int index) {
        return index == 13 ? "SP" : index == 14 ? "LR" : index == 15 ? "PC" : "R" + index;
    }

    private static String imm(int value) {
        return "#0x" + Integer.toHexString(value).toUpperCase(Locale.ROOT);
    }

    private static String regs(int mask) {
        StringBuilder out = new StringBuilder("{");
        for (int i = 0; i < 16; i++) if ((mask & (1 << i)) != 0) {
            if (out.length() != 1) out.append(", ");
            out.append(r(i));
        }
        return out.append('}').toString();
    }

    private static String shift(int bits, boolean registerAllowed) {
        int rm = bits & 15, type = bits >>> 5 & 3;
        if ((bits & 16) != 0) {
            if (!registerAllowed || (bits & 128) != 0) return null;
            return r(rm) + ", " + SHIFTS[type] + " " + r(bits >>> 8 & 15);
        }
        int amount = bits >>> 7 & 31;
        if (amount == 0) {
            if (type == 0) return r(rm);
            if (type == 3) return r(rm) + ", RRX";
            amount = 32;
        }
        return r(rm) + ", " + SHIFTS[type] + " #" + amount;
    }

    private static Row arm(int at, int w, int length) {
        int cc = w >>> 28;
        if (cc == 15) return unclassified(at, w, 4, Kind.UNKNOWN);
        boolean cond = cc != 14;
        String suffix = COND[cc];
        int rn = w >>> 16 & 15, rd = w >>> 12 & 15, rm = w & 15;
        if ((w & 0x0e000000) == 0x0a000000) {
            return branch(at, w, 4, ((w & 0x01000000) != 0 ? "BL" : "B") + suffix,
                          at + 8 + (w << 8 >> 6), Mode.ARM, length, cond);
        }
        if ((w & 0x0ffffff0) == 0x012fff10) {
            return normal(at, w, 4, "BX" + suffix, r(rm), cond);
        }
        if ((w & 0x0f000000) == 0x0f000000) {
            return normal(at, w, 4, "SWI" + suffix, imm(w & 0xffffff), cond);
        }
        if ((w & 0x0e000000) == 0x08000000) {
            int mask = w & 0xffff;
            if (mask == 0) return unclassified(at, w, 4, Kind.UNKNOWN);
            boolean pre = (w & 0x01000000) != 0, up = (w & 0x00800000) != 0;
            return normal(at, w, 4, ((w & 0x00100000) != 0 ? "LDM" : "STM") +
                          (up ? (pre ? "IB" : "IA") : (pre ? "DB" : "DA")) + suffix,
                          r(rn) + ((w & 0x00200000) != 0 ? "!, " : ", ") + regs(mask) +
                          ((w & 0x00400000) != 0 ? "^" : ""), cond);
        }
        if ((w & 0x0c000000) == 0x04000000) {
            boolean pre = (w & 0x01000000) != 0, up = (w & 0x00800000) != 0;
            boolean writeBack = (w & 0x00200000) != 0;
            String delta = (w & 0x02000000) != 0 ? shift(w & 0xfff, false) : imm(w & 0xfff);
            if (delta == null) return unclassified(at, w, 4, Kind.UNKNOWN);
            if (!up && !delta.equals("#0x0")) delta = delta.startsWith("#") ? "#-" + delta.substring(1) : "-" + delta;
            boolean zero = delta.equals("#0x0");
            String src = r(rn);
            String mem = pre ? "[" + src + (zero ? "" : ", " + delta) + "]" + (writeBack ? "!" : "")
                             : "[" + src + "], " + delta;
            return normal(at, w, 4, ((w & 0x00100000) != 0 ? "LDR" : "STR") + suffix +
                          ((w & 0x00400000) != 0 ? "B" : "") + (!pre && writeBack ? "T" : ""),
                          r(rd) + ", " + mem, cond);
        }
        if ((w & 0x0fc000f0) == 0x00000090) {
            boolean accrue = (w & 0x00200000) != 0;
            String operands = r(rn) + ", " + r(rm) + ", " + r(w >>> 8 & 15) + (accrue ? ", " + r(rd) : "");
            return normal(at, w, 4, (accrue ? "MLA" : "MUL") + suffix +
                          ((w & 0x00100000) != 0 ? "S" : ""), operands, cond);
        }
        if ((w & 0x0c000000) == 0 && ((w & 0x02000000) != 0 || (w & 0x90) != 0x90)) {
            int op = w >>> 21 & 15;
            boolean set = (w & 0x00100000) != 0, compare = op >= 8 && op <= 11;
            // These encodings overlap MRS/MSR and miscellaneous instructions
            // when S is clear; this viewer does not classify those by guess.
            if (compare && (!set || rd != 0)) return unclassified(at, w, 4, Kind.UNKNOWN);
            String operand2 = (w & 0x02000000) != 0
                ? imm(Integer.rotateRight(w & 255, (w >>> 8 & 15) * 2)) : shift(w & 0xfff, true);
            if (operand2 != null) {
                String operands = compare ? r(rn) + ", " + operand2 :
                    r(rd) + ", " + (op == 13 || op == 15 ? "" : r(rn) + ", ") + operand2;
                return normal(at, w, 4, ARM_ALU[op] + suffix + (set && !compare ? "S" : ""), operands, cond);
            }
        }
        return unclassified(at, w, 4, Kind.UNKNOWN);
    }

    private static Row thumb(int at, int w, int length) {
        int rd = w & 7, rs = w >>> 3 & 7, rb = w >>> 6 & 7;
        if ((w & 0xf000) == 0xd000) {
            int cc = w >>> 8 & 15;
            if (cc < 14) return branch(at, w, 2, "B" + COND[cc], at + 4 + ((byte) w << 1),
                                        Mode.THUMB, length, true);
            if (cc == 15) return normal(at, w, 2, "SWI", imm(w & 255), false);
            return unclassified(at, w, 2, Kind.UNKNOWN);
        }
        if ((w & 0xf800) == 0xe000) {
            return branch(at, w, 2, "B", at + 4 + (w << 21 >> 20), Mode.THUMB, length, false);
        }
        if ((w & 0xf800) == 0x1800) {
            return normal(at, w, 2, (w & 0x0200) != 0 ? "SUBS" : "ADDS",
                          r(rd) + ", " + r(rs) + ", " + ((w & 0x0400) != 0 ? imm(rb) : r(rb)), false);
        }
        if ((w & 0xe000) == 0) {
            int type = w >>> 11 & 3, n = w >>> 6 & 31;
            if (type < 3) return normal(at, w, 2, SHIFTS[type] + "S",
                                        r(rd) + ", " + r(rs) + ", #" + (n == 0 && type != 0 ? 32 : n), false);
        }
        if ((w & 0xe000) == 0x2000) {
            String m = new String[]{"MOVS", "CMP", "ADDS", "SUBS"}[w >>> 11 & 3];
            return normal(at, w, 2, m, r(w >>> 8 & 7) + ", " + imm(w & 255), false);
        }
        if ((w & 0xfc00) == 0x4000) {
            return normal(at, w, 2, THUMB_ALU[w >>> 6 & 15], r(rd) + ", " + r(rs), false);
        }
        if ((w & 0xff87) == 0x4700) {
            return normal(at, w, 2, "BX", r(w >>> 3 & 15), false);
        }
        if ((w & 0xfc00) == 0x4400 && (w >>> 8 & 3) != 3) {
            return normal(at, w, 2, new String[]{"ADD", "CMP", "MOV"}[w >>> 8 & 3],
                          r(rd | (w >>> 4 & 8)) + ", " + r(w >>> 3 & 15), false);
        }
        if ((w & 0xf800) == 0x4800 || (w & 0xf000) == 0x9000) {
            boolean pc = (w & 0xf800) == 0x4800;
            return normal(at, w, 2, pc || (w & 0x0800) != 0 ? "LDR" : "STR",
                          r(w >>> 8 & 7) + ", [" + (pc ? "PC" : "SP") + ", " + imm((w & 255) << 2) + "]", false);
        }
        if ((w & 0xf000) == 0x5000) {
            return normal(at, w, 2, THUMB_MEM[w >>> 9 & 7], r(rd) + ", [" + r(rs) + ", " + r(rb) + "]", false);
        }
        if ((w & 0xe000) == 0x6000 || (w & 0xf000) == 0x8000) {
            boolean half = (w & 0xf000) == 0x8000, bytes = !half && (w & 0x1000) != 0;
            return normal(at, w, 2, ((w & 0x0800) != 0 ? "LDR" : "STR") + (half ? "H" : bytes ? "B" : ""),
                          r(rd) + ", [" + r(rs) + ", " + imm((w >>> 6 & 31) << (half ? 1 : bytes ? 0 : 2)) + "]", false);
        }
        if ((w & 0xf000) == 0xa000) {
            return normal(at, w, 2, "ADD", r(w >>> 8 & 7) + ", " + ((w & 0x0800) != 0 ? "SP" : "PC") +
                          ", " + imm((w & 255) << 2), false);
        }
        if ((w & 0xff00) == 0xb000) {
            return normal(at, w, 2, (w & 0x80) != 0 ? "SUB" : "ADD", "SP, " + imm((w & 127) << 2), false);
        }
        if ((w & 0xf600) == 0xb400) {
            boolean load = (w & 0x0800) != 0;
            int mask = (w & 255) | ((w & 0x100) != 0 ? 1 << (load ? 15 : 14) : 0);
            if (mask != 0) return normal(at, w, 2, load ? "POP" : "PUSH", regs(mask), false);
        }
        if ((w & 0xf000) == 0xc000 && (w & 255) != 0) {
            return normal(at, w, 2, (w & 0x0800) != 0 ? "LDMIA" : "STMIA",
                          r(w >>> 8 & 7) + "!, " + regs(w & 255), false);
        }
        return unclassified(at, w, 2, Kind.UNKNOWN);
    }
}
