package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.nio.charset.StandardCharsets;

/** Compila el pequeño lenguaje de reglas en instrucciones portables para ambos runtimes. */
public final class GameScriptCompiler {
    /** One 1 KiB event payload can contain at most 128 eight-byte instructions. */
    public static final int MAX_INSTRUCTIONS = 128;
    public static final int MAX_SCRIPT_BYTES = 1024;
    public static final int MAX_STEPS = 4096;

    public enum Op {
        SET(1), ADD(2), SUB(3), MUL(4), DIV(5), FLAG(6), TOGGLE(7), GIVE(8), SCENE(9), JUMP(10), JUMP_IF(11), MOVE(12), SETPOS(13), SPAWN(14), REMOVE(15),
        JUMP_IF_EQ(16), JUMP_IF_NE(17), JUMP_IF_GT(18), JUMP_IF_LT(19), JUMP_IF_GE(20), JUMP_IF_LE(21);
        public final int id;
        Op(int id) { this.id = id; }
    }

    public enum Comparison { EQ, NE, GT, LT, GE, LE }

    public static final class Instruction {
        public final Op op;
        public final String key;
        public final String scene;
        public final int value;
        public final int valueY;
        public final int target;
        public final Comparison comparison;
        private Instruction(Op op, String key, String scene, int value, int valueY, int target, Comparison comparison) {
            this.op = op; this.key = key; this.scene = scene; this.value = value; this.valueY = valueY;
            this.target = target; this.comparison = comparison;
        }
    }

    public static final class Program {
        public final List<Instruction> instructions;
        private Program(List<Instruction> instructions) {
            this.instructions = Collections.unmodifiableList(new ArrayList<>(instructions));
        }
        public int encodedSize() {
            int size = instructions.size() * 8;
            for (Instruction instruction : instructions) {
                if (instruction.op == Op.GIVE) size += instruction.key.getBytes(StandardCharsets.UTF_8).length + 1;
            }
            return size;
        }
    }

    private static final class Pending {
        final int line;
        final Op op;
        final String key;
        final String scene;
        final int value;
        final int valueY;
        final String label;
        final Comparison comparison;
        Pending(int line, Op op, String key, String scene, int value, String label, Comparison comparison) {
            this(line, op, key, scene, value, 0, label, comparison);
        }
        Pending(int line, Op op, String key, String scene, int value, int valueY, String label, Comparison comparison) {
            this.line = line; this.op = op; this.key = key; this.scene = scene;
            this.value = value; this.valueY = valueY; this.label = label; this.comparison = comparison;
        }
    }

    private GameScriptCompiler() { }

    public static Program compile(String source) {
        String[] lines = (source == null ? "" : source).split("\\r?\\n", -1);
        List<Pending> pending = new ArrayList<>();
        Map<String, Integer> labels = new HashMap<>();
        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            List<String> words = tokenize(lines[lineIndex], lineIndex + 1);
            if (words.isEmpty()) continue;
            String command = words.get(0).toLowerCase(Locale.ROOT);
            if (command.equals("label")) {
                requireCount(words, 2, lineIndex + 1);
                String name = words.get(1);
                if (!isIdentifier(name)) fail(lineIndex + 1, "la etiqueta debe ser una palabra sin espacios.");
                if (labels.putIfAbsent(name, pending.size()) != null) fail(lineIndex + 1, "etiqueta repetida: " + name);
                continue;
            }
            if (pending.size() >= MAX_INSTRUCTIONS) fail(lineIndex + 1, "máximo " + MAX_INSTRUCTIONS + " instrucciones por bloque.");
            switch (command) {
                case "set": case "add": case "sub": case "mul": case "div": {
                    requireCount(words, 3, lineIndex + 1);
                    String key = variable(words.get(1), lineIndex + 1);
                    int value = number(words.get(2), lineIndex + 1);
                    Op op = command.equals("set") ? Op.SET : command.equals("add") ? Op.ADD
                            : command.equals("sub") ? Op.SUB : command.equals("mul") ? Op.MUL : Op.DIV;
                    pending.add(new Pending(lineIndex + 1, op, key, "", value, "", null));
                    break;
                }
                case "flag": {
                    requireCount(words, 3, lineIndex + 1);
                    String value = words.get(2).toLowerCase(Locale.ROOT);
                    if (!value.equals("on") && !value.equals("off")) fail(lineIndex + 1, "usa flag <nombre> on|off.");
                    pending.add(new Pending(lineIndex + 1, Op.FLAG, variable(words.get(1), lineIndex + 1), "",
                            value.equals("on") ? 1 : 0, "", null));
                    break;
                }
                case "toggle": {
                    requireCount(words, 2, lineIndex + 1);
                    pending.add(new Pending(lineIndex + 1, Op.TOGGLE, variable(words.get(1), lineIndex + 1), "", 0, "", null));
                    break;
                }
                case "give": {
                    requireCount(words, 3, lineIndex + 1);
                    int amount = number(words.get(2), lineIndex + 1);
                    if (amount < 1) fail(lineIndex + 1, "la cantidad de give debe ser positiva.");
                    pending.add(new Pending(lineIndex + 1, Op.GIVE, name(words.get(1), lineIndex + 1), "", amount, "", null));
                    break;
                }
                case "scene": {
                    requireCount(words, 2, lineIndex + 1);
                    pending.add(new Pending(lineIndex + 1, Op.SCENE, "", name(words.get(1), lineIndex + 1), 0, "", null));
                    break;
                }
                case "move": {
                    requireCount(words, 4, lineIndex + 1);
                    int dx = number(words.get(2), lineIndex + 1);
                    int dy = number(words.get(3), lineIndex + 1);
                    if (dx < -128 || dx > 127 || dy < -128 || dy > 127) fail(lineIndex + 1, "move limita cada desplazamiento a -128..127 px.");
                    pending.add(new Pending(lineIndex + 1, Op.MOVE, name(words.get(1), lineIndex + 1), "", dx, dy, "", null));
                    break;
                }
                case "setpos": {
                    requireCount(words, 4, lineIndex + 1);
                    int x = number(words.get(2), lineIndex + 1);
                    int y = number(words.get(3), lineIndex + 1);
                    if (x < 0 || x >= GameScene.MAX_TILE_MAP_WIDTH * GameScene.TILE_SIZE
                            || y < 0 || y >= GameScene.MAX_TILE_MAP_HEIGHT * GameScene.TILE_SIZE) {
                        fail(lineIndex + 1, "setpos admite coordenadas del mundo (x 0–1919, y 0–1279).");
                    }
                    pending.add(new Pending(lineIndex + 1, Op.SETPOS, name(words.get(1), lineIndex + 1), "", x, y, "", null));
                    break;
                }
                case "spawn": {
                    requireCount(words, 4, lineIndex + 1);
                    int x = number(words.get(2), lineIndex + 1);
                    int y = number(words.get(3), lineIndex + 1);
                    if (x < 0 || x >= GameScene.MAX_TILE_MAP_WIDTH * GameScene.TILE_SIZE
                            || y < 0 || y >= GameScene.MAX_TILE_MAP_HEIGHT * GameScene.TILE_SIZE) {
                        fail(lineIndex + 1, "spawn admite coordenadas del mundo (x 0–1919, y 0–1279).");
                    }
                    pending.add(new Pending(lineIndex + 1, Op.SPAWN, name(words.get(1), lineIndex + 1), "", x, y, "", null));
                    break;
                }
                case "remove": {
                    requireCount(words, 2, lineIndex + 1);
                    pending.add(new Pending(lineIndex + 1, Op.REMOVE, name(words.get(1), lineIndex + 1), "", 0, "", null));
                    break;
                }
                case "jump": {
                    requireCount(words, 2, lineIndex + 1);
                    pending.add(new Pending(lineIndex + 1, Op.JUMP, "", "", 0, label(words.get(1), lineIndex + 1), null));
                    break;
                }
                case "if": {
                    requireCount(words, 6, lineIndex + 1);
                    if (!words.get(4).equalsIgnoreCase("jump")) fail(lineIndex + 1, "formato: if <variable> <op> <número> jump <etiqueta>.");
                    Comparison comparison = comparison(words.get(2), lineIndex + 1);
                    pending.add(new Pending(lineIndex + 1, Op.JUMP_IF, variable(words.get(1), lineIndex + 1), "",
                            number(words.get(3), lineIndex + 1), label(words.get(5), lineIndex + 1), comparison));
                    break;
                }
                default: fail(lineIndex + 1, "instrucción desconocida: " + words.get(0) + ".");
            }
        }
        if (pending.isEmpty()) throw new IllegalArgumentException("Escribe al menos una instrucción.");
        List<Instruction> result = new ArrayList<>();
        for (Pending item : pending) {
            int target = -1;
            if (item.label != null && !item.label.isEmpty()) {
                Integer resolved = labels.get(item.label);
                if (resolved == null) fail(item.line, "no existe la etiqueta «" + item.label + "».");
                if (resolved >= pending.size()) fail(item.line, "la etiqueta debe apuntar a una instrucción.");
                target = resolved;
            }
            Op op = item.op == Op.JUMP_IF && target >= 32 ? longJumpOp(item.comparison) : item.op;
            result.add(new Instruction(op, item.key, item.scene, item.value, item.valueY, target, item.comparison));
        }
        return new Program(result);
    }

    private static Op longJumpOp(Comparison comparison) {
        switch (comparison) {
            case EQ: return Op.JUMP_IF_EQ;
            case NE: return Op.JUMP_IF_NE;
            case GT: return Op.JUMP_IF_GT;
            case LT: return Op.JUMP_IF_LT;
            case GE: return Op.JUMP_IF_GE;
            case LE: return Op.JUMP_IF_LE;
            default: throw new IllegalArgumentException("Comparación de salto desconocida.");
        }
    }

    private static List<String> tokenize(String line, int lineNumber) {
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean quoted = false, tokenStarted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (!quoted && ch == '#') break;
            if (ch == '"') { quoted = !quoted; tokenStarted = true; continue; }
            if (quoted && ch == '\\' && i + 1 < line.length()) {
                char escaped = line.charAt(i + 1);
                if (escaped == '"' || escaped == '\\') { word.append(escaped); i++; tokenStarted = true; continue; }
            }
            if (!quoted && Character.isWhitespace(ch)) {
                if (tokenStarted) { words.add(word.toString()); word.setLength(0); tokenStarted = false; }
            } else { word.append(ch); tokenStarted = true; }
        }
        if (quoted) fail(lineNumber, "falta cerrar comillas.");
        if (tokenStarted) words.add(word.toString());
        return words;
    }

    private static String variable(String value, int line) {
        if (!isIdentifier(value)) fail(line, "usa una variable sin espacios (letras, números y _).");
        return value;
    }
    private static String label(String value, int line) {
        if (!isIdentifier(value)) fail(line, "usa un nombre de etiqueta sin espacios.");
        return value;
    }
    private static String name(String value, int line) {
        if (value.trim().isEmpty()) fail(line, "el nombre no puede estar vacío.");
        return value;
    }
    private static boolean isIdentifier(String value) {
        return value.matches("[A-Za-z_][A-Za-z0-9_]*");
    }
    private static int number(String value, int line) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < Short.MIN_VALUE || parsed > Short.MAX_VALUE) fail(line, "los números deben estar entre -32768 y 32767.");
            return parsed;
        } catch (NumberFormatException invalid) { fail(line, "número inválido: " + value + "."); return 0; }
    }
    private static Comparison comparison(String value, int line) {
        switch (value) {
            case "==": return Comparison.EQ;
            case "!=": return Comparison.NE;
            case ">": return Comparison.GT;
            case "<": return Comparison.LT;
            case ">=": return Comparison.GE;
            case "<=": return Comparison.LE;
            default: fail(line, "comparador inválido; usa ==, !=, >, <, >= o <=."); return Comparison.EQ;
        }
    }
    private static void requireCount(List<String> words, int count, int line) {
        if (words.size() != count) fail(line, "número de argumentos incorrecto.");
    }
    private static void fail(int line, String message) { throw new IllegalArgumentException("Línea " + line + ": " + message); }
}
