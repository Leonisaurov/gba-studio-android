package studio.gba.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Persistent, genre-neutral visual representation of a freestanding C game loop. */
public final class CBlockProgram {
    public static final int MAX_BLOCKS = 512;
    public static final int MAX_DEPTH = 24;
    public static final int MAX_CALL_ARGUMENTS = 16;
    public static final int MAX_FUNCTION_PARAMETERS = 12;

    public enum Type {
        ON_START("Al iniciar el juego", true),
        FUNCTION("Función reutilizable", true),
        VARIABLE("Variable entera", false),
        ARRAY("Crear array entero", false),
        ARRAY_SET("Escribir elemento del array", false),
        ARRAY_GET("Leer elemento del array", false),
        ARRAY_LENGTH("Obtener longitud del array", false),
        STRUCT("Definir estructura", true),
        STRUCT_FIELD("Campo de estructura", false),
        STRUCT_VARIABLE("Crear instancia de estructura", false),
        STRUCT_ARRAY("Crear array de estructuras", false),
        STRUCT_SET("Asignar campo", false),
        STRUCT_GET("Leer campo", false),
        STRUCT_ARRAY_SET("Asignar campo por índice", false),
        STRUCT_ARRAY_GET("Leer campo por índice", false),
        CLEAR("Limpiar pantalla", false),
        DRAW_SCENE("Dibujar escena del proyecto", false),
        PIXEL("Dibujar píxel", false),
        RECT("Dibujar rectángulo", false),
        LINE("Dibujar línea", false),
        TEXT("Mostrar texto", false),
        SET("Asignar variable", false),
        ADD("Sumar a variable", false),
        IF_BUTTON("Si se pulsa botón", true),
        ON_BUTTON_PRESSED("Al pulsar botón", true),
        IF_COMPARE("Si se cumple comparación", true),
        REPEAT("Repetir N veces", true),
        FOR("Bucle for con índice", true),
        CALL("Llamar función C/SDK", false),
        CALL_RESULT("Guardar resultado de función", false),
        RETURN("Devolver valor", false),
        LOG("Enviar mensaje a consola", false);

        public final String label;
        public final boolean container;
        Type(String label, boolean container) { this.label = label; this.container = container; }
    }

    public static final class Block {
        private final String id;
        private Type type;
        private String a;
        private String b;
        private String c;
        private String d;
        private String e;
        private final List<String> callArguments = new ArrayList<>();
        private final List<FunctionParameter> functionParameters = new ArrayList<>();
        private final List<Block> children = new ArrayList<>();

        public Block(Type type) { this(UUID.randomUUID().toString(), type, "", "", "", "", ""); }
        public Block(String id, Type type, String a, String b, String c, String d, String e) {
            this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
            this.type = type == null ? Type.LOG : type;
            this.a = value(a); this.b = value(b); this.c = value(c); this.d = value(d); this.e = value(e);
        }
        private static String value(String value) { return value == null ? "" : value; }
        public String getId() { return id; }
        public Type getType() { return type; }
        public void setType(Type type) { if (type != null) this.type = type; }
        public String getA() { return a; }
        public String getB() { return b; }
        public String getC() { return c; }
        public String getD() { return d; }
        public String getE() { return e; }
        public List<String> getCallArguments() { return Collections.unmodifiableList(callArguments); }
        public void setCallArguments(List<String> arguments) {
            List<String> copy = arguments == null ? Collections.emptyList() : new ArrayList<>(arguments);
            if (copy.size() > MAX_CALL_ARGUMENTS) {
                throw new IllegalArgumentException("Una llamada visual admite hasta " + MAX_CALL_ARGUMENTS + " argumentos.");
            }
            callArguments.clear();
            for (String argument : copy) callArguments.add(value(argument));
        }
        public List<FunctionParameter> getFunctionParameters() { return Collections.unmodifiableList(functionParameters); }
        public void setFunctionParameters(List<FunctionParameter> parameters) {
            List<FunctionParameter> copy = parameters == null ? Collections.emptyList() : new ArrayList<>(parameters);
            if (copy.size() > MAX_FUNCTION_PARAMETERS) {
                throw new IllegalArgumentException("Una función visual admite hasta " + MAX_FUNCTION_PARAMETERS + " parámetros.");
            }
            functionParameters.clear();
            functionParameters.addAll(copy);
        }
        public void setValues(String a, String b, String c, String d, String e) {
            this.a = value(a); this.b = value(b); this.c = value(c); this.d = value(d); this.e = value(e);
        }
        public List<Block> getChildren() { return children; }
    }

    public static final class FunctionParameter {
        private final String name;
        private final String type;

        public FunctionParameter(String name, String type) {
            this.name = name == null ? "" : name;
            this.type = type == null ? "int" : type;
        }

        public String getName() { return name; }
        public String getType() { return type; }
    }

    private final List<Block> blocks = new ArrayList<>();
    public List<Block> getBlocks() { return blocks; }
    public void clear() { blocks.clear(); }

    /** Find a node by stable id, including its direct child list. */
    public Block find(String id) { return findIn(blocks, id); }
    private static Block findIn(List<Block> nodes, String id) {
        if (id == null) return null;
        for (Block node : nodes) {
            if (id.equals(node.id)) return node;
            Block nested = findIn(node.children, id);
            if (nested != null) return nested;
        }
        return null;
    }
    public boolean remove(String id) { return removeFrom(blocks, id); }
    private static boolean removeFrom(List<Block> nodes, String id) {
        for (int i = 0; i < nodes.size(); i++) {
            Block node = nodes.get(i);
            if (node.id.equals(id)) { nodes.remove(i); return true; }
            if (removeFrom(node.children, id)) return true;
        }
        return false;
    }

    public static List<Type> palette() {
        List<Type> result = new ArrayList<>();
        Collections.addAll(result, Type.values());
        return Collections.unmodifiableList(result);
    }
}
