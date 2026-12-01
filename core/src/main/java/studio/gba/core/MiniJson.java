package studio.gba.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON pequeño para que el núcleo y sus arneses Java no dependan de Android. */
final class MiniJson {
    private MiniJson() { }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    private static void write(Object value, StringBuilder out) {
        if (value == null) { out.append("null"); return; }
        if (value instanceof String) { quote((String) value, out); return; }
        if (value instanceof Number || value instanceof Boolean) { out.append(value); return; }
        if (value instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> entry : ((Map<String, Object>) value).entrySet()) {
                if (!first) out.append(',');
                quote(entry.getKey(), out);
                out.append(':');
                write(entry.getValue(), out);
                first = false;
            }
            out.append('}');
            return;
        }
        if (value instanceof List) {
            out.append('[');
            boolean first = true;
            for (Object child : (List<?>) value) {
                if (!first) out.append(',');
                write(child, out);
                first = false;
            }
            out.append(']');
            return;
        }
        throw new IllegalArgumentException("Tipo JSON no compatible: " + value.getClass().getName());
    }

    private static void quote(String value, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        out.append('"');
    }

    static Object parse(String source) {
        Parser parser = new Parser(source == null ? "" : source);
        Object value = parser.value();
        parser.space();
        if (!parser.end()) throw parser.error("Hay contenido después del JSON");
        return value;
    }

    private static final class Parser {
        private final String source;
        private int index;
        Parser(String source) { this.source = source; }
        boolean end() { return index >= source.length(); }
        void space() { while (!end() && Character.isWhitespace(source.charAt(index))) index++; }
        IllegalArgumentException error(String message) { return new IllegalArgumentException(message + " (posición " + index + ")"); }

        Object value() {
            space();
            if (end()) throw error("JSON vacío");
            char c = source.charAt(index);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (c == 't') { literal("true"); return true; }
            if (c == 'f') { literal("false"); return false; }
            if (c == 'n') { literal("null"); return null; }
            return number();
        }

        Map<String, Object> object() {
            Map<String, Object> result = new LinkedHashMap<>();
            index++;
            space();
            if (take('}')) return result;
            while (true) {
                space();
                if (end() || source.charAt(index) != '"') throw error("Se esperaba una clave");
                String key = string();
                space();
                if (!take(':')) throw error("Se esperaba ':'");
                result.put(key, value());
                space();
                if (take('}')) return result;
                if (!take(',')) throw error("Se esperaba ',' o '}'");
            }
        }

        List<Object> array() {
            List<Object> result = new ArrayList<>();
            index++;
            space();
            if (take(']')) return result;
            while (true) {
                result.add(value());
                space();
                if (take(']')) return result;
                if (!take(',')) throw error("Se esperaba ',' o ']'");
            }
        }

        String string() {
            index++;
            StringBuilder result = new StringBuilder();
            while (!end()) {
                char c = source.charAt(index++);
                if (c == '"') return result.toString();
                if (c != '\\') { result.append(c); continue; }
                if (end()) throw error("Escape incompleto");
                char escaped = source.charAt(index++);
                switch (escaped) {
                    case '"': case '\\': case '/': result.append(escaped); break;
                    case 'b': result.append('\b'); break;
                    case 'f': result.append('\f'); break;
                    case 'n': result.append('\n'); break;
                    case 'r': result.append('\r'); break;
                    case 't': result.append('\t'); break;
                    case 'u':
                        if (index + 4 > source.length()) throw error("Escape Unicode incompleto");
                        try { result.append((char) Integer.parseInt(source.substring(index, index + 4), 16)); }
                        catch (NumberFormatException badHex) { throw error("Escape Unicode inválido"); }
                        index += 4;
                        break;
                    default: throw error("Escape inválido");
                }
            }
            throw error("Cadena sin cerrar");
        }

        Number number() {
            int start = index;
            if (take('-')) { /* signo */ }
            while (!end() && Character.isDigit(source.charAt(index))) index++;
            boolean decimal = false;
            if (!end() && source.charAt(index) == '.') {
                decimal = true;
                index++;
                while (!end() && Character.isDigit(source.charAt(index))) index++;
            }
            if (!end() && (source.charAt(index) == 'e' || source.charAt(index) == 'E')) {
                decimal = true;
                index++;
                if (!end() && (source.charAt(index) == '+' || source.charAt(index) == '-')) index++;
                while (!end() && Character.isDigit(source.charAt(index))) index++;
            }
            if (start == index) throw error("Se esperaba un valor");
            String token = source.substring(start, index);
            try { return decimal ? Double.parseDouble(token) : Long.parseLong(token); }
            catch (NumberFormatException badNumber) { throw error("Número inválido"); }
        }

        void literal(String expected) {
            if (!source.startsWith(expected, index)) throw error("Valor JSON inválido");
            index += expected.length();
        }

        boolean take(char expected) {
            if (!end() && source.charAt(index) == expected) { index++; return true; }
            return false;
        }
    }
}
