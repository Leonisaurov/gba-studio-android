package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Static, bounded FireRed directory metadata. Target scripts remain opaque. */
public final class FireRedMapScripts {
    private static final long BASE = 0x08000000L;
    private static final int MAX_CASES = 64;

    public enum Trigger {
        LOAD("Al cargar"), FRAME("Por cuadro"), TRANSITION("Al cambiar de mapa"),
        WARP("Al llegar por un acceso"), RESUME("Al continuar"),
        DIVE_WARP("Acceso submarino (reservado)"), RETURN_TO_FIELD("Al volver al campo");

        public final String label;
        Trigger(String label) { this.label = label; }
    }

    public record MapReference(int group, int map) {}
    public record Condition(long recordAddress, int leftOperand, int rightOperand, long scriptAddress) {}
    public record Row(Trigger trigger, long recordAddress, long targetAddress, List<Condition> conditions) {
        public Row { conditions = List.copyOf(conditions); }
        public boolean isConditionalTable() { return trigger == Trigger.FRAME || trigger == Trigger.WARP; }
    }
    public record ScriptReference(Trigger trigger,long recordAddress,Condition condition) {
        public long pointerAddress() { return recordAddress + (condition == null ? 1 : 4); }
    }
    public record ScriptDestination(long address,List<ScriptReference> references) {
        public ScriptDestination { references = List.copyOf(references); }
    }

    /** Only addresses explicitly referenced in this validated directory, never script bodies. */
    public List<ScriptDestination> destinations(){
        var grouped = new java.util.TreeMap<Long,List<ScriptReference>>();
        for(var row:rows){
            if(!row.isConditionalTable()){
                grouped.computeIfAbsent(row.targetAddress(),key->new ArrayList<>())
                        .add(new ScriptReference(row.trigger(),row.recordAddress(),null));
            }else for(var condition:row.conditions()){
                grouped.computeIfAbsent(condition.scriptAddress(),key->new ArrayList<>())
                        .add(new ScriptReference(row.trigger(),condition.recordAddress(),condition));
            }
        }
        return grouped.entrySet().stream().map(entry->new ScriptDestination(entry.getKey(),entry.getValue())).toList();
    }

    record Span(long start, long end) {
        boolean overlaps(long first, long limit) { return first < end && start < limit; }
    }
    private record Raw(Trigger trigger, long address, long target) {}

    public final long rootAddress;
    public final int directoryBytes;
    public final List<Row> rows;
    public final List<MapReference> sharedBy;

    private FireRedMapScripts(long root, int bytes, List<Row> rows, List<MapReference> peers) {
        rootAddress = root;
        directoryBytes = bytes;
        this.rows = List.copyOf(rows);
        sharedBy = List.copyOf(peers);
    }

    // Source format: pret/pokefirered src/script.c MapHeaderGetScriptTable and
    // MapHeaderCheckScriptTable; include/constants/map_scripts.h.
    static FireRedMapScripts read(RandomAccessFile file, long root, List<Span> known, List<MapReference> peers) throws IOException {
        if (root == 0) return new FireRedMapScripts(0, 0, List.of(), List.of());
        if (file.length() > 0x02000000L) throw malformed("tamaño de ROM");
        var owners = new ArrayList<>(known);
        var raw = new ArrayList<Raw>();
        Set<Trigger> seen = new HashSet<>();
        long cursor = root;
        while (true) {
            int tag = bytes(file, cursor, 1, owners)[0] & 255;
            if (tag == 0) break;
            if (tag > Trigger.values().length || !seen.add(Trigger.values()[tag - 1]))
                throw malformed("etiqueta desconocida o repetida");
            byte[] record = bytes(file, cursor, 5, owners);
            long target = word(record, 1);
            raw.add(new Raw(Trigger.values()[tag - 1], cursor, target));
            cursor += 5;
        }
        int width = (int)(cursor + 1 - root);
        owners.add(new Span(root, cursor + 1));

        var rows = new ArrayList<Row>();
        // An exact shared condition-table root is valid; interior aliases are not.
        var tables = new java.util.HashMap<Long, List<Condition>>();
        for (var row : raw) {
            var conditions = List.<Condition>of();
            if (row.trigger == Trigger.FRAME || row.trigger == Trigger.WARP) {
                conditions = tables.get(row.target);
                if (conditions == null) {
                    conditions = new ArrayList<>();
                    long at = row.target;
                    while (true) {
                        int first = half(bytes(file, at, 2, owners), 0);
                        if (first == 0) break;
                        if (conditions.size() == MAX_CASES) throw malformed("tabla condicional demasiado larga");
                        byte[] record = bytes(file, at, 8, owners);
                        conditions.add(new Condition(at, first, half(record, 2), word(record, 4)));
                        at += 8;
                    }
                    owners.add(new Span(row.target, at + 2));
                    conditions = List.copyOf(conditions);
                    tables.put(row.target, conditions);
                }
            }
            rows.add(new Row(row.trigger, row.address, row.target, conditions));
        }
        // Validate the opaque target pointers without reading any script opcode.
        for (var row : rows) {
            if (!row.isConditionalTable()) check(file, row.targetAddress, 1, owners);
            for (var condition : row.conditions) check(file, condition.scriptAddress, 1, owners);
        }
        return new FireRedMapScripts(root, width, rows, peers);
    }

    private static byte[] bytes(RandomAccessFile file, long address, int width, List<Span> owners)
            throws IOException {
        check(file, address, width, owners);
        byte[] b = new byte[width];
        file.seek(address - BASE);
        file.readFully(b);
        return b;
    }

    private static void check(RandomAccessFile file, long address, int width, List<Span> owners)
            throws IOException {
        if (address < BASE + 192 || address > BASE + file.length() - width)
            throw malformed("puntero fuera de la ROM");
        for (var owner : owners)
            if (owner.overlaps(address, address + width)) throw malformed("bytes de uso compartido o incompatible");
    }

    private static int half(byte[] b, int at) { return (b[at] & 255) | ((b[at + 1] & 255) << 8); }
    private static long word(byte[] b, int at) { return half(b, at) | ((long)half(b, at + 2) << 16); }
    private static IOException malformed(String detail) { return new IOException("Scripts de mapa: " + detail + "."); }
}
