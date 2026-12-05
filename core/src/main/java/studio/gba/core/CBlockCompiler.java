package studio.gba.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Converts the general C block graph into ordinary, freestanding ARM7TDMI C. */
public final class CBlockCompiler {
    private static final String[] BUTTONS = {"A", "B", "SELECT", "START", "RIGHT", "LEFT", "UP", "DOWN", "R", "L"};
    private static final Set<String> C_KEYWORDS = new HashSet<>(Arrays.asList(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else",
            "enum", "extern", "float", "for", "goto", "if", "inline", "int", "long", "register",
            "restrict", "return", "short", "signed", "sizeof", "static", "struct", "switch", "typedef",
            "union", "unsigned", "void", "volatile", "while", "_Bool", "keys", "previous_keys", "game_main"));

    public String compile(GameProject project) {
        if (project == null) throw new IllegalArgumentException("Falta el proyecto para generar C.");
        CBlockProgram program = project.getCBlockProgram();
        if (count(program.getBlocks(), 1) > CBlockProgram.MAX_BLOCKS) {
            throw new IllegalArgumentException("El programa supera los 512 bloques permitidos.");
        }
        Set<String> variables = new HashSet<>();
        collectVariables(program.getBlocks(), variables, 1);
        StringBuilder out = new StringBuilder("#include <gba.h>\n#include <gba_project_assets.h>\n\n");
        for (String filename : project.getCFiles().keySet()) {
            if (filename.toLowerCase(java.util.Locale.ROOT).endsWith(".h")) {
                out.append("#include \"").append(filename).append("\"\n");
            }
        }
        if (project.getCFiles().keySet().stream().anyMatch(name -> name.toLowerCase(java.util.Locale.ROOT).endsWith(".h"))) out.append('\n');
        for (BlockVariable variable : collectVariableInitializers(program.getBlocks())) {
            out.append("static int ").append(variable.name).append(" = ").append(expression(variable.initial)).append(";\n");
        }
        if (!variables.isEmpty()) out.append('\n');
        out.append("void game_main(void) {\n")
                .append("    gba_clear(GBA_RGB(0, 0, 0));\n")
                .append("    uint16_t previous_keys = 0;\n")
                .append("    uint16_t keys = gba_keys();\n");
        for (CBlockProgram.Block block : program.getBlocks()) {
            if (block.getType() == CBlockProgram.Type.ON_START) {
                emitList(out, block.getChildren(), project, variables, 1, 1, new int[]{0});
            }
        }
        out.append("    for (;;) {\n")
                .append("        gba_wait_vblank();\n")
                .append("        previous_keys = keys;\n")
                .append("        keys = gba_keys();\n");
        int[] loopCounter = {0};
        for (CBlockProgram.Block block : program.getBlocks()) {
            if (block.getType() != CBlockProgram.Type.ON_START) {
                emitList(out, Collections.singletonList(block), project, variables, 2, 1, loopCounter);
            }
        }
        out.append("    }\n}\n");
        return out.toString();
    }

    private static final class BlockVariable {
        final String name, initial;
        BlockVariable(String name, String initial) { this.name = name; this.initial = initial; }
    }

    private static List<BlockVariable> collectVariableInitializers(List<CBlockProgram.Block> nodes) {
        List<BlockVariable> result = new ArrayList<>();
        collectVariableInitializers(nodes, result);
        return result;
    }
    private static void collectVariableInitializers(List<CBlockProgram.Block> nodes, List<BlockVariable> result) {
        for (CBlockProgram.Block block : nodes) {
            if (block.getType() == CBlockProgram.Type.VARIABLE) {
                result.add(new BlockVariable(identifier(block.getA(), "nombre de variable"), block.getB().isEmpty() ? "0" : block.getB()));
            }
            collectVariableInitializers(block.getChildren(), result);
        }
    }

    private static void collectVariables(List<CBlockProgram.Block> nodes, Set<String> variables, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        for (CBlockProgram.Block block : nodes) {
            if (block.getType() == CBlockProgram.Type.VARIABLE) {
                String name = identifier(block.getA(), "nombre de variable");
                if (!variables.add(name)) throw new IllegalArgumentException("La variable '" + name + "' está declarada más de una vez.");
                expression(block.getB().isEmpty() ? "0" : block.getB());
            }
            collectVariables(block.getChildren(), variables, depth + 1);
        }
    }

    private static int count(List<CBlockProgram.Block> nodes, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        int total = nodes.size();
        for (CBlockProgram.Block block : nodes) {
            for (String field : new String[]{block.getA(), block.getB(), block.getC(), block.getD(), block.getE()}) {
                if (field.length() > 256) throw new IllegalArgumentException("Un bloque supera los 256 caracteres por campo.");
            }
            if (!block.getType().container && !block.getChildren().isEmpty()) {
                throw new IllegalArgumentException("El bloque '" + block.getType().label + "' no admite hijos.");
            }
            total += count(block.getChildren(), depth + 1);
        }
        return total;
    }

    private static void emitList(StringBuilder out, List<CBlockProgram.Block> blocks, GameProject project,
                                 Set<String> variables, int indent, int depth, int[] loopCounter) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        for (CBlockProgram.Block block : blocks) {
            String pad = "    ".repeat(indent);
            String a = block.getA(), b = block.getB(), c = block.getC(), d = block.getD(), e = block.getE();
            switch (block.getType()) {
                case VARIABLE: break;
                case ON_START: throw new IllegalArgumentException("El bloque Al iniciar debe estar en el nivel principal.");
                case CLEAR: out.append(pad).append("gba_clear(").append(expression(a.isEmpty() ? "GBA_RGB(0, 0, 0)" : a)).append(");\n"); break;
                case DRAW_SCENE: {
                    int index = sceneIndex(project, a);
                    out.append(pad).append("gba_draw_project_scene(").append(index).append("u);\n");
                    break;
                }
                case PIXEL:
                    out.append(pad).append("gba_pixel(").append(expression(or(a, "0"))).append(", ")
                            .append(expression(or(b, "0"))).append(", ").append(expression(or(c, "GBA_RGB(31,31,31)"))).append(");\n"); break;
                case RECT:
                    out.append(pad).append("gba_rect(").append(expression(or(a, "0"))).append(", ")
                            .append(expression(or(b, "0"))).append(", ").append(expression(or(c, "16"))).append(", ")
                            .append(expression(or(d, "16"))).append(", ").append(expression(or(e, "GBA_RGB(31,31,31)"))).append(");\n"); break;
                case LINE:
                    out.append(pad).append("gba_line(").append(expression(or(a, "0"))).append(", ")
                            .append(expression(or(b, "0"))).append(", ").append(expression(or(c, "20"))).append(", ")
                            .append(expression(or(d, "20"))).append(", ").append(expression(or(e, "GBA_RGB(31,31,31)"))).append(");\n"); break;
                case TEXT:
                    out.append(pad).append("gba_text(").append(expression(or(a, "8"))).append(", ")
                            .append(expression(or(b, "8"))).append(", ").append(cString(c)).append(", ")
                            .append(expression(or(d, "GBA_RGB(31,31,31)"))).append(", ").append(expression(or(e, "1"))).append("u);\n"); break;
                case SET:
                case ADD: {
                    String variable = identifier(a, "variable de destino");
                    if (!variables.contains(variable)) throw new IllegalArgumentException("Declara primero la variable '" + variable + "'.");
                    out.append(pad).append(variable).append(block.getType() == CBlockProgram.Type.SET ? " = " : " += ")
                            .append(expression(or(b, "0"))).append(";\n");
                    break;
                }
                case IF_BUTTON: {
                    if (!isButton(a)) throw new IllegalArgumentException("El botón debe ser A, B, SELECT, START, dirección, R o L.");
                    out.append(pad).append("if (keys & GBA_KEY_").append(a).append(") {\n");
                    emitList(out, block.getChildren(), project, variables, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case ON_BUTTON_PRESSED: {
                    if (!isButton(a)) throw new IllegalArgumentException("El botón debe ser A, B, SELECT, START, dirección, R o L.");
                    out.append(pad).append("if ((keys & GBA_KEY_").append(a).append(") && !(previous_keys & GBA_KEY_").append(a).append(")) {\n");
                    emitList(out, block.getChildren(), project, variables, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case IF_COMPARE: {
                    String operator = b.isEmpty() ? "==" : b;
                    if (!(operator.equals("==") || operator.equals("!=") || operator.equals("<") || operator.equals("<=") || operator.equals(">") || operator.equals(">="))) {
                        throw new IllegalArgumentException("Operador de comparación no válido.");
                    }
                    out.append(pad).append("if (").append(expression(or(a, "0"))).append(' ').append(operator).append(' ')
                            .append(expression(or(c, "0"))).append(") {\n");
                    emitList(out, block.getChildren(), project, variables, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case REPEAT: {
                    String loop = "gba_block_i" + loopCounter[0]++;
                    out.append(pad).append("for (int ").append(loop).append(" = 0; ").append(loop).append(" < ")
                            .append(expression(or(a, "1"))).append("; ++").append(loop).append(") {\n");
                    emitList(out, block.getChildren(), project, variables, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case CALL:
                    out.append(pad).append(identifier(a, "función C")).append('(');
                    if (!b.trim().isEmpty()) {
                        String[] args = splitArguments(b);
                        for (int i = 0; i < args.length; i++) {
                            if (i > 0) out.append(", ");
                            out.append(expression(args[i]));
                        }
                    }
                    out.append(");\n"); break;
                case LOG: out.append(pad).append("gba_debug_log(").append(cString(a)).append(");\n"); break;
                default: throw new IllegalArgumentException("Tipo de bloque no reconocido.");
            }
        }
    }

    private static String[] splitArguments(String value) {
        List<String> result = new ArrayList<>();
        int start = 0, nesting = 0;
        boolean inString = false, escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
            } else if (ch == '"') inString = true;
            else if (ch == '(') nesting++;
            else if (ch == ')') nesting--;
            else if (ch == ',' && nesting == 0) { result.add(value.substring(start, i).trim()); start = i + 1; }
            if (nesting < 0) throw new IllegalArgumentException("Paréntesis desbalanceados en los argumentos de la función.");
        }
        if (nesting != 0 || inString || escaped) throw new IllegalArgumentException("Comillas o paréntesis desbalanceados en los argumentos de la función.");
        result.add(value.substring(start).trim());
        if (result.size() > 4) throw new IllegalArgumentException("El bloque de función admite hasta cuatro argumentos.");
        for (String item : result) expression(item);
        return result.toArray(new String[0]);
    }

    private static String expression(String value) {
        String source = value == null || value.trim().isEmpty() ? "0" : value.trim();
        if (source.length() > 160) {
            throw new IllegalArgumentException("Usa una expresión C breve: números, variables, operadores o funciones.");
        }
        int nesting = 0;
        boolean inString = false, escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (inString) {
                if (ch == '\n' || ch == '\r') throw new IllegalArgumentException("Una cadena de C no puede cruzar líneas.");
                if (escaped) {
                    if ("\\\"nrt0".indexOf(ch) < 0) throw new IllegalArgumentException("La cadena contiene una secuencia de escape no admitida.");
                    escaped = false;
                } else if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
            } else if (ch == '"') inString = true;
            else {
                if (!(Character.isLetterOrDigit(ch) || ch == '_' || Character.isWhitespace(ch)
                        || "()+-*/%&|^~!<>=?,.".indexOf(ch) >= 0)) {
                    throw new IllegalArgumentException("Usa una expresión C breve: números, variables, operadores o funciones.");
                }
                if (ch == '/' && i + 1 < source.length()
                        && (source.charAt(i + 1) == '/' || source.charAt(i + 1) == '*')) {
                    throw new IllegalArgumentException("No se permiten comentarios C dentro de una expresión visual.");
                }
                if (ch == '(') nesting++;
                if (ch == ')' && --nesting < 0) throw new IllegalArgumentException("Paréntesis desbalanceados en la expresión.");
            }
        }
        if (nesting != 0 || inString || escaped) throw new IllegalArgumentException("Comillas o paréntesis desbalanceados en la expresión.");
        return source;
    }

    private static String identifier(String value, String label) {
        String result = value == null ? "" : value.trim();
        if (!result.matches("[A-Za-z_][A-Za-z0-9_]{0,31}")) throw new IllegalArgumentException("El " + label + " debe ser un identificador C simple.");
        if (C_KEYWORDS.contains(result) || result.startsWith("gba_block_i")) {
            throw new IllegalArgumentException("El " + label + " usa un nombre reservado por C o por el generador.");
        }
        return result;
    }
    private static String cString(String value) {
        String source = value == null ? "" : value;
        if (source.length() > 120) throw new IllegalArgumentException("El texto del bloque admite hasta 120 caracteres.");
        return "\"" + source.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }
    private static String or(String value, String fallback) { return value == null || value.trim().isEmpty() ? fallback : value; }
    private static boolean isButton(String value) { for (String button : BUTTONS) if (button.equals(value)) return true; return false; }
    private static int sceneIndex(GameProject project, String sceneId) {
        if (sceneId == null || sceneId.isEmpty()) {
            if (project.getStartScene() == null) throw new IllegalArgumentException("Añade una escena antes de usar el bloque Dibujar escena.");
            sceneId = project.getStartScene().getId();
        }
        for (int i = 0; i < project.getScenes().size(); i++) if (project.getScenes().get(i).getId().equals(sceneId)) return i;
        throw new IllegalArgumentException("El bloque Dibujar escena apunta a una escena eliminada.");
    }
}
