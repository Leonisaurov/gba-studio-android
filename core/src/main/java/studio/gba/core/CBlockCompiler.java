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
    private static final Set<String> FUNCTION_TYPES = new HashSet<>(Arrays.asList(
            "void", "int", "unsigned", "unsigned int", "long", "unsigned long", "uint8_t", "uint16_t", "uint32_t",
            "int8_t", "int16_t", "int32_t", "bool", "char", "size_t", "const char*", "char*", "void*", "int*", "uint16_t*"));

    public String compile(GameProject project) {
        if (project == null) throw new IllegalArgumentException("Falta el proyecto para generar C.");
        CBlockProgram program = project.getCBlockProgram();
        if (count(program.getBlocks(), 1) > CBlockProgram.MAX_BLOCKS) {
            throw new IllegalArgumentException("El programa supera los 512 bloques permitidos.");
        }
        java.util.LinkedHashMap<String, FunctionDefinition> functions = collectFunctions(program.getBlocks());
        java.util.LinkedHashMap<String, Integer> arrays = collectArrays(program.getBlocks(), 1);
        java.util.LinkedHashMap<String, StructDefinition> structures = collectStructures(program.getBlocks(), 1);
        java.util.LinkedHashMap<String, StructVariable> structureVariables = collectStructureVariables(program.getBlocks(), structures, 1);
        Set<String> variables = new HashSet<>();
        collectVariables(program.getBlocks(), variables, 1);
        for (String array : arrays.keySet()) {
            if (variables.contains(array) || functions.containsKey(array)) {
                throw new IllegalArgumentException("El nombre '" + array + "' ya se usa como variable o función.");
            }
        }
        for (String instance : structureVariables.keySet()) {
            if (variables.contains(instance) || arrays.containsKey(instance) || functions.containsKey(instance)) {
                throw new IllegalArgumentException("El nombre '" + instance + "' ya se usa como variable, array o función.");
            }
        }
        StringBuilder out = new StringBuilder("#include <gba.h>\n#include <gba_project_assets.h>\n#include <stdlib.h>\n\n");
        for (String filename : project.getCFiles().keySet()) {
            if (filename.toLowerCase(java.util.Locale.ROOT).endsWith(".h")) {
                out.append("#include \"").append(filename).append("\"\n");
            }
        }
        if (project.getCFiles().keySet().stream().anyMatch(name -> name.toLowerCase(java.util.Locale.ROOT).endsWith(".h"))) out.append('\n');
        for (StructDefinition structure : structures.values()) {
            out.append("struct ").append(structure.name).append(" {\n");
            for (java.util.Map.Entry<String, String> field : structure.fields.entrySet()) {
                out.append("    ").append(field.getValue()).append(' ').append(field.getKey()).append(";\n");
            }
            out.append("};\n");
        }
        if (!structures.isEmpty()) out.append('\n');
        for (java.util.Map.Entry<String, StructVariable> instance : structureVariables.entrySet()) {
            out.append("static struct ").append(instance.getValue().type).append(' ').append(instance.getKey());
            if (instance.getValue().isArray) out.append('[').append(instance.getValue().length).append(']');
            out.append(";\n");
        }
        if (!structureVariables.isEmpty()) out.append('\n');
        for (java.util.Map.Entry<String, Integer> array : arrays.entrySet()) {
            out.append("static int ").append(array.getKey()).append('[').append(array.getValue()).append("];\n");
        }
        if (!arrays.isEmpty()) out.append('\n');
        for (BlockVariable variable : collectVariableInitializers(program.getBlocks())) {
            out.append("static int ").append(variable.name).append(" = ").append(expression(variable.initial)).append(";\n");
        }
        out.append("static uint16_t previous_keys;\nstatic uint16_t keys;\n\n");
        for (FunctionDefinition function : functions.values()) {
            out.append(function.declaration()).append(";\n");
        }
        if (!functions.isEmpty()) out.append('\n');
        for (FunctionDefinition function : functions.values()) {
            Set<String> functionVariables = new HashSet<>(variables);
            functionVariables.addAll(function.parameterNames);
            out.append(function.declaration()).append(" {\n");
            emitList(out, function.block.getChildren(), project, functionVariables, functions, arrays, structures, structureVariables,
                    function.returnType, 1, 1, new int[]{0});
            if (!function.returnType.equals("void")) out.append("    return 0;\n");
            out.append("}\n\n");
        }
        out.append("void game_main(void) {\n")
                .append("    gba_clear(GBA_RGB(0, 0, 0));\n")
                .append("    keys = gba_keys();\n");
        for (CBlockProgram.Block block : program.getBlocks()) {
            if (block.getType() == CBlockProgram.Type.ON_START) {
                emitList(out, block.getChildren(), project, variables, functions, arrays, structures, structureVariables,
                        null, 1, 1, new int[]{0});
            }
        }
        out.append("    for (;;) {\n")
                .append("        gba_wait_vblank();\n")
                .append("        previous_keys = keys;\n")
                .append("        keys = gba_keys();\n")
                .append("        gba_tasks_update();\n");
        int[] loopCounter = {0};
        for (CBlockProgram.Block block : program.getBlocks()) {
            if (block.getType() != CBlockProgram.Type.ON_START && block.getType() != CBlockProgram.Type.FUNCTION) {
                emitList(out, Collections.singletonList(block), project, variables, functions, arrays, structures,
                        structureVariables, null, 2, 1, loopCounter);
            }
        }
        out.append("    }\n}\n");
        return out.toString();
    }

    private static final class BlockVariable {
        final String name, initial;
        BlockVariable(String name, String initial) { this.name = name; this.initial = initial; }
    }

    private static final class StructDefinition {
        final String name;
        final java.util.LinkedHashMap<String, String> fields = new java.util.LinkedHashMap<>();
        StructDefinition(String name) { this.name = name; }
    }

    private static final class StructVariable {
        final String type;
        final int length;
        final boolean isArray;
        StructVariable(String type, int length, boolean isArray) {
            this.type = type; this.length = length; this.isArray = isArray;
        }
    }

    private static java.util.LinkedHashMap<String, StructDefinition> collectStructures(List<CBlockProgram.Block> nodes, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        java.util.LinkedHashMap<String, StructDefinition> result = new java.util.LinkedHashMap<>();
        collectStructures(nodes, result, depth);
        if (result.size() > 64) throw new IllegalArgumentException("El programa supera las 64 estructuras visuales.");
        return result;
    }

    private static void collectStructures(List<CBlockProgram.Block> nodes,
                                          java.util.Map<String, StructDefinition> result, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        for (CBlockProgram.Block block : nodes) {
            if (block.getType() == CBlockProgram.Type.STRUCT) {
                String name = identifier(block.getA(), "nombre de estructura");
                StructDefinition structure = new StructDefinition(name);
                if (result.putIfAbsent(name, structure) != null) {
                    throw new IllegalArgumentException("La estructura '" + name + "' está definida más de una vez.");
                }
                for (CBlockProgram.Block field : block.getChildren()) {
                    if (field.getType() != CBlockProgram.Type.STRUCT_FIELD || !field.getChildren().isEmpty()) {
                        throw new IllegalArgumentException("Dentro de '" + name + "' solo se admiten bloques Campo de estructura.");
                    }
                    String type = field.getA().trim().isEmpty() ? "int" : field.getA().trim();
                    if (!Arrays.asList("int", "unsigned", "unsigned int", "int8_t", "uint8_t", "int16_t", "uint16_t", "bool", "char").contains(type)) {
                        throw new IllegalArgumentException("Tipo de campo no admitido en '" + name + "': " + type + ".");
                    }
                    String fieldName = identifier(field.getB(), "nombre de campo");
                    if (structure.fields.putIfAbsent(fieldName, type) != null) {
                        throw new IllegalArgumentException("El campo '" + fieldName + "' se repite en '" + name + "'.");
                    }
                    if (structure.fields.size() > 32) throw new IllegalArgumentException("La estructura '" + name + "' supera los 32 campos.");
                }
                if (structure.fields.isEmpty()) throw new IllegalArgumentException("La estructura '" + name + "' necesita al menos un campo.");
            } else if (block.getType() == CBlockProgram.Type.STRUCT_FIELD) {
                throw new IllegalArgumentException("El campo '" + block.getB() + "' debe estar dentro de una estructura.");
            } else {
                collectStructures(block.getChildren(), result, depth + 1);
            }
        }
    }

    private static java.util.LinkedHashMap<String, StructVariable> collectStructureVariables(List<CBlockProgram.Block> nodes,
                                                                                              java.util.Map<String, StructDefinition> structures,
                                                                                              int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        java.util.LinkedHashMap<String, StructVariable> result = new java.util.LinkedHashMap<>();
        collectStructureVariables(nodes, structures, result, depth);
        if (result.size() > 128) throw new IllegalArgumentException("El programa supera las 128 instancias de estructura.");
        int estimatedBytes = 0;
        for (StructVariable variable : result.values()) {
            long bytes = (long) structures.get(variable.type).fields.size() * 4 * (variable.isArray ? variable.length : 1);
            if (bytes > 32768 || estimatedBytes + bytes > 32768) {
                throw new IllegalArgumentException("Las instancias de estructura superan los 32 KiB de datos reservados.");
            }
            estimatedBytes += (int) bytes;
        }
        if (estimatedBytes > 32768) throw new IllegalArgumentException("Las instancias de estructura superan los 32 KiB de datos reservados.");
        return result;
    }

    private static void collectStructureVariables(List<CBlockProgram.Block> nodes,
                                                  java.util.Map<String, StructDefinition> structures,
                                                  java.util.Map<String, StructVariable> result, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        for (CBlockProgram.Block block : nodes) {
            if (block.getType() == CBlockProgram.Type.STRUCT_VARIABLE || block.getType() == CBlockProgram.Type.STRUCT_ARRAY) {
                String name = identifier(block.getA(), "nombre de instancia");
                String type = identifier(block.getB(), "tipo de instancia");
                if (!structures.containsKey(type)) throw new IllegalArgumentException("Define primero la estructura '" + type + "'.");
                boolean isArray = block.getType() == CBlockProgram.Type.STRUCT_ARRAY;
                int length = 1;
                if (isArray) {
                    try { length = Integer.parseInt(block.getC().trim()); }
                    catch (NumberFormatException invalid) { throw new IllegalArgumentException("El tamaño del array de estructuras '" + name + "' debe ser un entero entre 1 y 8192."); }
                    if (length < 1 || length > 8192) throw new IllegalArgumentException("El tamaño del array de estructuras '" + name + "' debe estar entre 1 y 8192.");
                }
                if (result.putIfAbsent(name, new StructVariable(type, length, isArray)) != null) {
                    throw new IllegalArgumentException("La instancia '" + name + "' está declarada más de una vez.");
                }
            }
            collectStructureVariables(block.getChildren(), structures, result, depth + 1);
        }
    }

    private static java.util.LinkedHashMap<String, Integer> collectArrays(List<CBlockProgram.Block> nodes, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        java.util.LinkedHashMap<String, Integer> result = new java.util.LinkedHashMap<>();
        collectArrays(nodes, result, depth);
        if (result.values().stream().mapToInt(Integer::intValue).sum() > 8192) {
            throw new IllegalArgumentException("Los arrays visuales superan los 8192 enteros reservados para este programa.");
        }
        return result;
    }

    private static void collectArrays(List<CBlockProgram.Block> nodes, java.util.Map<String, Integer> result, int depth) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        for (CBlockProgram.Block block : nodes) {
            if (block.getType() == CBlockProgram.Type.ARRAY) {
                String name = identifier(block.getA(), "nombre del array");
                String rawLength = block.getB().trim();
                int length;
                try { length = Integer.parseInt(rawLength); }
                catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("La longitud del array '" + name + "' debe ser un entero entre 1 y 4096.");
                }
                if (length < 1 || length > 4096) {
                    throw new IllegalArgumentException("La longitud del array '" + name + "' debe estar entre 1 y 4096.");
                }
                if (result.putIfAbsent(name, length) != null) {
                    throw new IllegalArgumentException("El array '" + name + "' está declarado más de una vez.");
                }
            }
            collectArrays(block.getChildren(), result, depth + 1);
        }
    }

    private static final class FunctionDefinition {
        final CBlockProgram.Block block;
        final String name;
        final String returnType;
        final List<CBlockProgram.FunctionParameter> parameters;
        final Set<String> parameterNames = new HashSet<>();

        FunctionDefinition(CBlockProgram.Block block) {
            this.block = block;
            this.name = identifier(block.getA(), "nombre de función reutilizable");
            this.returnType = functionType(block.getB(), true);
            this.parameters = block.getFunctionParameters();
            if (parameters.size() > CBlockProgram.MAX_FUNCTION_PARAMETERS) {
                throw new IllegalArgumentException("La función " + name + " supera los " + CBlockProgram.MAX_FUNCTION_PARAMETERS + " parámetros.");
            }
            for (CBlockProgram.FunctionParameter parameter : parameters) {
                String parameterName = identifier(parameter.getName(), "parámetro de función");
                String parameterType = functionType(parameter.getType(), false);
                if (!parameterNames.add(parameterName)) {
                    throw new IllegalArgumentException("El parámetro '" + parameterName + "' se repite en " + name + ".");
                }
                if (parameterType.equals("void")) throw new IllegalArgumentException("Un parámetro de función no puede tener tipo void.");
            }
        }

        String declaration() {
            StringBuilder result = new StringBuilder(returnType).append(' ').append(name).append('(');
            if (parameters.isEmpty()) result.append("void");
            for (int i = 0; i < parameters.size(); i++) {
                if (i > 0) result.append(", ");
                CBlockProgram.FunctionParameter parameter = parameters.get(i);
                result.append(functionType(parameter.getType(), false)).append(' ')
                        .append(identifier(parameter.getName(), "parámetro de función"));
            }
            return result.append(')').toString();
        }
    }

    private static java.util.LinkedHashMap<String, FunctionDefinition> collectFunctions(List<CBlockProgram.Block> nodes) {
        java.util.LinkedHashMap<String, FunctionDefinition> result = new java.util.LinkedHashMap<>();
        for (CBlockProgram.Block block : nodes) {
            if (block.getType() == CBlockProgram.Type.FUNCTION) {
                FunctionDefinition function = new FunctionDefinition(block);
                if (result.put(function.name, function) != null) {
                    throw new IllegalArgumentException("La función reutilizable '" + function.name + "' está definida más de una vez.");
                }
            }
        }
        return result;
    }

    private static String functionType(String value, boolean allowVoid) {
        String type = value == null || value.trim().isEmpty() ? (allowVoid ? "void" : "int")
                : value.trim().replaceAll("\\s*\\*\\s*", "*");
        if (!FUNCTION_TYPES.contains(type) || (!allowVoid && type.equals("void"))) {
            throw new IllegalArgumentException("Tipo C no admitido en función reutilizable: " + type + ".");
        }
        return type;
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
                                 Set<String> variables, java.util.Map<String, FunctionDefinition> functions,
                                 java.util.Map<String, Integer> arrays,
                                 java.util.Map<String, StructDefinition> structures,
                                 java.util.Map<String, StructVariable> structureVariables, String returnType,
                                 int indent, int depth, int[] loopCounter) {
        if (depth > CBlockProgram.MAX_DEPTH) throw new IllegalArgumentException("Los bloques anidados superan 24 niveles.");
        for (CBlockProgram.Block block : blocks) {
            String pad = "    ".repeat(indent);
            String a = block.getA(), b = block.getB(), c = block.getC(), d = block.getD(), e = block.getE();
            switch (block.getType()) {
                case VARIABLE: case ARRAY: case STRUCT: case STRUCT_FIELD: case STRUCT_VARIABLE: case STRUCT_ARRAY: break;
                case ON_START: throw new IllegalArgumentException("El bloque Al iniciar debe estar en el nivel principal.");
                case FUNCTION: throw new IllegalArgumentException("Las funciones reutilizables deben estar en el nivel principal.");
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
                case ARRAY_SET: {
                    String array = identifier(a, "array de destino");
                    Integer length = arrays.get(array);
                    if (length == null) throw new IllegalArgumentException("Declara primero el array '" + array + "'.");
                    String index = nextTemporary("gba_array_index_", loopCounter, variables, arrays, functions, structureVariables);
                    out.append(pad).append("{ int ").append(index).append(" = ").append(expression(or(b, "0"))).append("; if (")
                            .append(index).append(" >= 0 && ").append(index).append(" < ").append(length).append(") ")
                            .append(array).append('[').append(index).append("] = ").append(expression(or(c, "0"))).append("; }\n");
                    break;
                }
                case ARRAY_GET: {
                    String destination = identifier(a, "variable de destino");
                    String array = identifier(b, "array de origen");
                    Integer length = arrays.get(array);
                    if (!variables.contains(destination)) throw new IllegalArgumentException("Declara primero la variable '" + destination + "'.");
                    if (length == null) throw new IllegalArgumentException("Declara primero el array '" + array + "'.");
                    String index = nextTemporary("gba_array_index_", loopCounter, variables, arrays, functions, structureVariables);
                    out.append(pad).append("{ int ").append(index).append(" = ").append(expression(or(c, "0"))).append("; ")
                            .append(destination).append(" = 0; if (").append(index).append(" >= 0 && ").append(index)
                            .append(" < ").append(length).append(") ").append(destination).append(" = ")
                            .append(array).append('[').append(index).append("]; }\n");
                    break;
                }
                case ARRAY_LENGTH: {
                    String destination = identifier(a, "variable de destino");
                    String array = identifier(b, "array de origen");
                    Integer length = arrays.get(array);
                    if (!variables.contains(destination)) throw new IllegalArgumentException("Declara primero la variable '" + destination + "'.");
                    if (length == null) throw new IllegalArgumentException("Declara primero el array '" + array + "'.");
                    out.append(pad).append(destination).append(" = ").append(length).append(";\n");
                    break;
                }
                case STRUCT_SET: {
                    String instance = identifier(a, "instancia de estructura");
                    String field = identifier(b, "campo de estructura");
                    StructVariable variable = structureVariables.get(instance);
                    StructDefinition structure = variable == null ? null : structures.get(variable.type);
                    if (structure == null || variable.isArray) throw new IllegalArgumentException("Declara primero la instancia escalar '" + instance + "'.");
                    if (!structure.fields.containsKey(field)) throw new IllegalArgumentException("La estructura '" + variable.type + "' no tiene el campo '" + field + "'.");
                    out.append(pad).append(instance).append('.').append(field).append(" = ")
                            .append(expression(or(c, "0"))).append(";\n");
                    break;
                }
                case STRUCT_GET: {
                    String destination = identifier(a, "variable de destino");
                    String instance = identifier(b, "instancia de estructura");
                    String field = identifier(c, "campo de estructura");
                    StructVariable variable = structureVariables.get(instance);
                    StructDefinition structure = variable == null ? null : structures.get(variable.type);
                    if (!variables.contains(destination)) throw new IllegalArgumentException("Declara primero la variable '" + destination + "'.");
                    if (structure == null || variable.isArray) throw new IllegalArgumentException("Declara primero la instancia escalar '" + instance + "'.");
                    if (!structure.fields.containsKey(field)) throw new IllegalArgumentException("La estructura '" + variable.type + "' no tiene el campo '" + field + "'.");
                    out.append(pad).append(destination).append(" = (int)").append(instance).append('.').append(field).append(";\n");
                    break;
                }
                case STRUCT_ARRAY_SET: {
                    String instance = identifier(a, "array de estructuras");
                    String indexExpression = or(b, "0");
                    String field = identifier(c, "campo de estructura");
                    StructVariable variable = structureVariables.get(instance);
                    StructDefinition structure = variable == null ? null : structures.get(variable.type);
                    if (structure == null || !variable.isArray) throw new IllegalArgumentException("Declara primero el array de estructuras '" + instance + "'.");
                    if (!structure.fields.containsKey(field)) throw new IllegalArgumentException("La estructura '" + variable.type + "' no tiene el campo '" + field + "'.");
                    String index = nextTemporary("gba_struct_index_", loopCounter, variables, arrays, functions, structureVariables);
                    out.append(pad).append("{ int ").append(index).append(" = ").append(expression(indexExpression)).append("; if (")
                            .append(index).append(" >= 0 && ").append(index).append(" < ").append(variable.length).append(") ")
                            .append(instance).append('[').append(index).append("].").append(field).append(" = ").append(expression(or(d, "0"))).append("; }\n");
                    break;
                }
                case STRUCT_ARRAY_GET: {
                    String destination = identifier(a, "variable de destino");
                    String instance = identifier(b, "array de estructuras");
                    String field = identifier(d, "campo de estructura");
                    StructVariable variable = structureVariables.get(instance);
                    StructDefinition structure = variable == null ? null : structures.get(variable.type);
                    if (!variables.contains(destination)) throw new IllegalArgumentException("Declara primero la variable '" + destination + "'.");
                    if (structure == null || !variable.isArray) throw new IllegalArgumentException("Declara primero el array de estructuras '" + instance + "'.");
                    if (!structure.fields.containsKey(field)) throw new IllegalArgumentException("La estructura '" + variable.type + "' no tiene el campo '" + field + "'.");
                    String index = nextTemporary("gba_struct_index_", loopCounter, variables, arrays, functions, structureVariables);
                    out.append(pad).append("{ int ").append(index).append(" = ").append(expression(or(c, "0"))).append("; ")
                            .append(destination).append(" = 0; if (").append(index).append(" >= 0 && ").append(index).append(" < ")
                            .append(variable.length).append(") ").append(destination).append(" = (int)").append(instance).append('[')
                            .append(index).append("].").append(field).append("; }\n");
                    break;
                }
                case IF_BUTTON: {
                    if (!isButton(a)) throw new IllegalArgumentException("El botón debe ser A, B, SELECT, START, dirección, R o L.");
                    out.append(pad).append("if (keys & GBA_KEY_").append(a).append(") {\n");
                    emitList(out, block.getChildren(), project, variables, functions, arrays, structures,
                            structureVariables, returnType, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case ON_BUTTON_PRESSED: {
                    if (!isButton(a)) throw new IllegalArgumentException("El botón debe ser A, B, SELECT, START, dirección, R o L.");
                    out.append(pad).append("if ((keys & GBA_KEY_").append(a).append(") && !(previous_keys & GBA_KEY_").append(a).append(")) {\n");
                    emitList(out, block.getChildren(), project, variables, functions, arrays, structures,
                            structureVariables, returnType, indent + 1, depth + 1, loopCounter);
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
                    emitList(out, block.getChildren(), project, variables, functions, arrays, structures,
                            structureVariables, returnType, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case REPEAT: {
                    String loop = nextTemporary("gba_block_i_", loopCounter, variables, arrays, functions, structureVariables);
                    out.append(pad).append("for (int ").append(loop).append(" = 0; ").append(loop).append(" < ")
                            .append(expression(or(a, "1"))).append("; ++").append(loop).append(") {\n");
                    Set<String> loopVariables = new HashSet<>(variables);
                    loopVariables.add(loop);
                    emitList(out, block.getChildren(), project, loopVariables, functions, arrays, structures,
                            structureVariables, returnType, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case FOR: {
                    String index = identifier(a, "variable de índice");
                    if (variables.contains(index) || arrays.containsKey(index) || functions.containsKey(index)) {
                        throw new IllegalArgumentException("El índice '" + index + "' debe tener un nombre nuevo en este ámbito.");
                    }
                    Set<String> loopVariables = new HashSet<>(variables);
                    loopVariables.add(index);
                    String step = nextTemporary("gba_for_step_", loopCounter, loopVariables, arrays, functions, structureVariables);
                    loopVariables.add(step);
                    String limit = nextTemporary("gba_for_limit_", loopCounter, loopVariables, arrays, functions, structureVariables);
                    loopVariables.add(limit);
                    out.append(pad).append("for (int ").append(index).append(" = ").append(expression(or(b, "0")))
                            .append(", ").append(step).append(" = ").append(expression(or(d, "1")))
                            .append(", ").append(limit).append(" = ").append(expression(or(c, "0"))).append("; ")
                            .append(step).append(" != 0 && (").append(step).append(" > 0 ? ").append(index).append(" < ")
                            .append(limit).append(" : ").append(index).append(" > ")
                            .append(limit).append("); ").append(index).append(" += ").append(step).append(") {\n");
                    emitList(out, block.getChildren(), project, loopVariables, functions, arrays, structures,
                            structureVariables, returnType, indent + 1, depth + 1, loopCounter);
                    out.append(pad).append("}\n");
                    break;
                }
                case CALL: {
                    String functionName = identifier(a, "función C");
                    List<String> arguments = block.getCallArguments().isEmpty()
                            ? java.util.Arrays.asList(splitArguments(b)) : block.getCallArguments();
                    emitFunctionCall(out, pad, functionName, arguments, functions, false);
                    break;
                }
                case CALL_RESULT: {
                    String destination = identifier(a, "variable de resultado");
                    if (!variables.contains(destination)) throw new IllegalArgumentException("Declara primero la variable '" + destination + "'.");
                    String functionName = identifier(b, "función C");
                    List<String> arguments = block.getCallArguments().isEmpty()
                            ? java.util.Arrays.asList(splitArguments(c)) : block.getCallArguments();
                    FunctionDefinition definition = functions.get(functionName);
                    if (definition != null && definition.returnType.equals("void")) {
                        throw new IllegalArgumentException("La función '" + functionName + "' no devuelve un valor.");
                    }
                    out.append(pad).append(destination).append(" = ");
                    emitFunctionCall(out, "", functionName, arguments, functions, true);
                    out.append(";\n");
                    break;
                }
                case RETURN:
                    if (returnType == null) throw new IllegalArgumentException("El bloque Devolver valor solo puede estar dentro de una función reutilizable.");
                    if (returnType.equals("void")) {
                        if (!a.trim().isEmpty()) throw new IllegalArgumentException("Una función void no puede devolver un valor.");
                        out.append(pad).append("return;\n");
                    } else {
                        out.append(pad).append("return ").append(expression(or(a, "0"))).append(";\n");
                    }
                    break;
                case LOG: out.append(pad).append("gba_debug_log(").append(cString(a)).append(");\n"); break;
                default: throw new IllegalArgumentException("Tipo de bloque no reconocido.");
            }
        }
    }

    private static String nextTemporary(String prefix, int[] counter, Set<String> variables,
                                        java.util.Map<String, Integer> arrays,
                                        java.util.Map<String, FunctionDefinition> functions,
                                        java.util.Map<String, StructVariable> structureVariables) {
        String candidate;
        do { candidate = prefix + counter[0]++; }
        while (variables.contains(candidate) || arrays.containsKey(candidate) || functions.containsKey(candidate)
                || structureVariables.containsKey(candidate));
        return candidate;
    }

    private static void emitFunctionCall(StringBuilder out, String pad, String functionName,
                                         List<String> arguments, java.util.Map<String, FunctionDefinition> functions,
                                         boolean expressionContext) {
        if (arguments.size() > CBlockProgram.MAX_CALL_ARGUMENTS) {
            throw new IllegalArgumentException("Una llamada visual admite hasta " + CBlockProgram.MAX_CALL_ARGUMENTS + " argumentos.");
        }
        FunctionDefinition definition = functions.get(functionName);
        if (definition != null && arguments.size() != definition.parameters.size()) {
            throw new IllegalArgumentException("La función '" + functionName + "' espera " + definition.parameters.size()
                    + " argumentos y recibió " + arguments.size() + ".");
        }
        out.append(pad).append(functionName).append('(');
        for (int i = 0; i < arguments.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(expression(arguments.get(i)));
        }
        out.append(')');
        if (!expressionContext) out.append(";\n");
    }

    private static String[] splitArguments(String value) {
        List<String> result = new ArrayList<>(CBlockFunctionSignature.splitArguments(value));
        if (result.size() > CBlockProgram.MAX_CALL_ARGUMENTS) {
            throw new IllegalArgumentException("Una llamada visual admite hasta " + CBlockProgram.MAX_CALL_ARGUMENTS + " argumentos.");
        }
        for (String item : result) expression(item);
        return result.toArray(new String[0]);
    }

    private static String expression(String value) {
        String source = value == null || value.trim().isEmpty() ? "0" : value.trim();
        if (source.length() > 160) {
            throw new IllegalArgumentException("Usa una expresión C breve: números, variables, operadores o funciones.");
        }
        int nesting = 0;
        char quote = 0;
        boolean escaped = false;
        int characterCount = 0;
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (quote != 0) {
                if (ch == '\n' || ch == '\r') throw new IllegalArgumentException("Una cadena de C no puede cruzar líneas.");
                if (escaped) {
                    String escapes = quote == '\'' ? "\\\"'nrt0" : "\\\"nrt0";
                    if (escapes.indexOf(ch) < 0) throw new IllegalArgumentException("La cadena contiene una secuencia de escape no admitida.");
                    escaped = false;
                    if (quote == '\'') characterCount++;
                } else if (ch == '\\') escaped = true;
                else if (ch == quote) {
                    if (quote == '\'' && characterCount != 1) throw new IllegalArgumentException("Una constante char debe contener un carácter.");
                    quote = 0;
                } else if (quote == '\'') characterCount++;
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
                characterCount = 0;
            }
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
        if (nesting != 0 || quote != 0 || escaped) throw new IllegalArgumentException("Comillas o paréntesis desbalanceados en la expresión.");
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
