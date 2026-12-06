package studio.gba.app;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fast, dependency-free live diagnostics for the freestanding GBA C toolchain. */
final class CCodeAnalyzer {
    private static final int MAX_DIAGNOSTICS = 250;
    enum Severity { ERROR, WARNING, INFO }

    static final class Diagnostic {
        final String file;
        final String code;
        final String message;
        final Severity severity;
        final int line;
        final int column;
        final int start;
        final int end;

        Diagnostic(String file, String code, String message, Severity severity,
                   int line, int column, int start, int end) {
            this.file = file;
            this.code = code;
            this.message = message;
            this.severity = severity;
            this.line = line;
            this.column = column;
            this.start = start;
            this.end = end;
        }

        String label() { return severity.name() + "  " + code + "  " + file + ":" + line + ":" + column + "  " + message; }
    }

    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s*[<\"]([^>\"]+)[>\"]");
    private static final Pattern DIRECTIVE = Pattern.compile("^\\s*#\\s*(if|ifdef|ifndef|elif|else|endif)\\b");
    private static final Pattern FLOAT_TYPE = Pattern.compile("\\b(?:float|double)\\b");
    private static final Pattern FLOAT_LITERAL = Pattern.compile("\\b(?:\\d+\\.\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?[fFlL]?\\b|\\b\\d+[eE][+-]?\\d+[fFlL]?\\b");
    private static final Pattern HOST_CALL = Pattern.compile("\\b(fprintf|fscanf|scanf|fopen|freopen|fclose|fflush|fputs|fputc|fgets|fgetc|fread|fwrite|fseek|ftell|rewind|feof|ferror|perror|tmpfile|remove|rename)\\s*\\(");
    private static final Pattern FORMAT_CALL = Pattern.compile("\\b(?:printf|vprintf|snprintf|vsnprintf)\\s*\\(");
    private static final Pattern FUNCTION_DEFINITION = Pattern.compile(
            "(?:^|[;{}])\\s*(?:[A-Za-z_][A-Za-z0-9_]*\\s+|[*&]\\s*)+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^;{}]*?)\\)\\s*\\{");

    private static final class Conditional {
        final int offset;
        boolean hasElse;
        Conditional(int offset) { this.offset = offset; }
    }

    private CCodeAnalyzer() { }

    static List<Diagnostic> analyze(Map<String, String> files, String sdkHeaders) {
        Map<String, String> sourceFiles = files == null ? new LinkedHashMap<>() : files;
        Set<String> knownHeaders = new HashSet<>();
        if (sdkHeaders != null) for (String item : sdkHeaders.split(",")) knownHeaders.add(item.trim());
        for (String name : sourceFiles.keySet()) if (name.toLowerCase(Locale.ROOT).endsWith(".h")) knownHeaders.add(name);
        List<Diagnostic> result = new ArrayList<>();
        Map<String, String> definitions = new HashMap<>();
        boolean hasGameMain = false;
        int cFiles = 0;
        for (Map.Entry<String, String> entry : sourceFiles.entrySet()) {
            String file = entry.getKey();
            if (file == null) continue;
            boolean cSource = file.toLowerCase(Locale.ROOT).endsWith(".c");
            boolean header = file.toLowerCase(Locale.ROOT).endsWith(".h");
            if (!cSource && !header) continue;
            if (cSource) cFiles++;
            String source = entry.getValue() == null ? "" : entry.getValue();
            String code = maskCommentsAndStrings(source, file, result);
            analyzeStructure(file, source, code, knownHeaders, result);
            if (!cSource) continue;
            Matcher main = FUNCTION_DEFINITION.matcher(code);
            while (main.find()) {
                String name = main.group(1);
                if ("game_main".equals(name)) hasGameMain = true;
                String previous = definitions.putIfAbsent(name, file);
                if (previous != null && !previous.equals(file)) {
                    add(result, file, "C209", "La función '" + name + "' también está definida en " + previous + ".",
                            Severity.ERROR, source, main.start(1), main.end(1));
                }
            }
        }
        if (cFiles > 0 && !hasGameMain) {
            String file = sourceFiles.keySet().stream().filter(name -> name != null && name.endsWith(".c")).findFirst().orElse("main.c");
            add(result, file, "C301", "No se encuentra una definición de game_main(void), punto de entrada del SDK GBA.",
                    Severity.WARNING, sourceFiles.get(file), 0, 0);
        }
        return result;
    }

    private static void analyzeStructure(String file, String source, String code, Set<String> headers,
                                         List<Diagnostic> out) {
        String[] lines = source.split("\\n", -1);
        int offset = 0;
        Deque<Conditional> conditionals = new ArrayDeque<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            Matcher include = INCLUDE.matcher(line);
            if (include.find()) {
                String header = include.group(1);
                if (!headers.contains(header)) {
                    String message = header.endsWith(".h")
                            ? "La cabecera '" + header + "' no está en el SDK ni en los archivos .h del proyecto."
                            : "El SDK GBA no incluye la cabecera de escritorio '" + header + "'.";
                    add(out, file, "C101", message, Severity.ERROR, source,
                            offset + include.start(1), offset + include.end(1));
                }
            }
            Matcher directive = DIRECTIVE.matcher(line);
            if (directive.find()) {
                String kind = directive.group(1);
                if (kind.equals("if") || kind.equals("ifdef") || kind.equals("ifndef")) {
                    conditionals.push(new Conditional(offset + directive.start(1)));
                } else if (kind.equals("else") || kind.equals("elif")) {
                    if (conditionals.isEmpty()) add(out, file, "C102", "Directiva #" + kind + " sin un #if correspondiente.", Severity.ERROR, source, offset + directive.start(1), offset + directive.end(1));
                    else if (conditionals.peek().hasElse) add(out, file, "C103", "No se permite #else ni #elif después del #else de este bloque.", Severity.ERROR, source, offset + directive.start(1), offset + directive.end(1));
                    else if (kind.equals("else")) conditionals.peek().hasElse = true;
                } else if (conditionals.isEmpty()) {
                    add(out, file, "C104", "Directiva #endif sin un #if correspondiente.", Severity.ERROR, source, offset + directive.start(1), offset + directive.end(1));
                } else conditionals.pop();
            }
            int last = line.length() - 1;
            while (last >= 0 && (line.charAt(last) == ' ' || line.charAt(last) == '\t' || line.charAt(last) == '\r')) last--;
            if (last + 1 < line.length() && !line.trim().isEmpty()) {
                add(out, file, "C401", "Hay espacios al final de la línea.", Severity.INFO, source, offset + last + 1, offset + line.length());
            }
            offset += line.length() + 1;
        }
        while (!conditionals.isEmpty()) {
            int start = conditionals.removeLast().offset;
            add(out, file, "C105", "Falta #endif para este bloque condicional.", Severity.ERROR, source, start, start + 1);
        }

        Matcher floatType = FLOAT_TYPE.matcher(code);
        while (floatType.find()) add(out, file, "C201", "El GBA no tiene FPU; usa enteros o aritmética de punto fijo.", Severity.WARNING, source, floatType.start(), floatType.end());
        Matcher floatLiteral = FLOAT_LITERAL.matcher(code);
        while (floatLiteral.find()) add(out, file, "C202", "Literal decimal flotante: usa una escala entera (por ejemplo, valor * 256).", Severity.WARNING, source, floatLiteral.start(), floatLiteral.end());
        Matcher host = HOST_CALL.matcher(code);
        while (host.find()) add(out, file, "C203", "'" + host.group(1) + "' requiere flujos o archivos; el stdio del SDK solo escribe en la consola de depuración.", Severity.WARNING, source, host.start(1), host.end(1));
        analyzeFloatFormatStrings(file, source, code, out);

        Deque<Integer> delimiters = new ArrayDeque<>();
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '(' || c == '[' || c == '{') delimiters.push(i);
            else if (c == ')' || c == ']' || c == '}') {
                if (delimiters.isEmpty() || !matches(code.charAt(delimiters.peek()), c)) {
                    add(out, file, "C106", "Cierre '" + c + "' sin apertura compatible.", Severity.ERROR, source, i, i + 1);
                } else delimiters.pop();
            }
        }
        while (!delimiters.isEmpty()) {
            int start = delimiters.removeLast();
            add(out, file, "C107", "Falta cerrar '" + code.charAt(start) + "'.", Severity.ERROR, source, start, start + 1);
        }
    }

    private static void analyzeFloatFormatStrings(String file, String source, String code, List<Diagnostic> out) {
        Matcher calls = FORMAT_CALL.matcher(code);
        while (calls.find()) {
            int start = skipTrivia(source, calls.end());
            if (start >= source.length() || source.charAt(start) != '"') continue;
            int end = start + 1;
            while (end < source.length()) {
                char value = source.charAt(end);
                if (value == '\\' && end + 1 < source.length()) { end += 2; continue; }
                if (value == '"') break;
                end++;
            }
            addFloatFormatDiagnostics(file, source, out, start + 1, end);
        }
    }

    private static int skipTrivia(String source, int offset) {
        int i = offset;
        while (i < source.length()) {
            if (Character.isWhitespace(source.charAt(i))) { i++; continue; }
            if (source.charAt(i) == '/' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                i += 2;
                while (i < source.length() && source.charAt(i) != '\n') i++;
                continue;
            }
            if (source.charAt(i) == '/' && i + 1 < source.length() && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < source.length() && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) i++;
                i = Math.min(source.length(), i + 2);
                continue;
            }
            break;
        }
        return i;
    }

    private static void addFloatFormatDiagnostics(String file, String source, List<Diagnostic> out,
                                                   int start, int end) {
        for (int i = start; i < end;) {
            if (source.charAt(i) != '%') { i++; continue; }
            int percent = i++;
            if (i < end && source.charAt(i) == '%') { i++; continue; }
            while (i < end && "-+ #0".indexOf(source.charAt(i)) >= 0) i++;
            while (i < end && Character.isDigit(source.charAt(i))) i++;
            if (i < end && source.charAt(i) == '*') i++;
            if (i < end && source.charAt(i) == '.') {
                i++;
                if (i < end && source.charAt(i) == '*') i++;
                else while (i < end && Character.isDigit(source.charAt(i))) i++;
            }
            if (i < end && "hlztL".indexOf(source.charAt(i)) >= 0) {
                char length = source.charAt(i++);
                if (i < end && source.charAt(i) == length && (length == 'h' || length == 'l')) i++;
            }
            if (i < end && "fFeEgGaA".indexOf(source.charAt(i)) >= 0) {
                add(out, file, "C204", "El stdout de depuración no formatea coma flotante; convierte el valor a punto fijo o imprime sus componentes enteros.", Severity.WARNING, source, percent, i + 1);
            }
            if (i < end) i++;
        }
    }

    private static String maskCommentsAndStrings(String source, String file, List<Diagnostic> out) {
        StringBuilder code = new StringBuilder(source.length());
        boolean lineComment = false, blockComment = false, escaped = false;
        char quote = 0;
        int quoteStart = -1, commentStart = -1;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i), next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (lineComment) {
                if (c == '\n') { lineComment = false; code.append('\n'); } else code.append(' ');
            } else if (blockComment) {
                if (c == '*' && next == '/') { blockComment = false; code.append("  "); i++; }
                else code.append(c == '\n' ? '\n' : ' ');
            } else if (quote != 0) {
                if (c == '\n' && !escaped) {
                    add(out, file, "C108", "Cadena sin cerrar antes del fin de línea.", Severity.ERROR, source, quoteStart, i);
                    quote = 0; code.append('\n'); continue;
                }
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == quote) quote = 0;
                code.append(c == '\n' ? '\n' : ' ');
            } else if (c == '/' && next == '/') { lineComment = true; code.append("  "); i++; }
            else if (c == '/' && next == '*') { blockComment = true; commentStart = i; code.append("  "); i++; }
            else if (c == '"' || c == '\'') { quote = c; quoteStart = i; code.append(' '); }
            else code.append(c);
        }
        if (blockComment) add(out, file, "C109", "Comentario /* sin cerrar.", Severity.ERROR, source, commentStart, source.length());
        if (quote != 0) add(out, file, "C108", "Cadena o carácter sin cerrar.", Severity.ERROR, source, quoteStart, source.length());
        return code.toString();
    }

    private static boolean matches(char open, char close) {
        return (open == '(' && close == ')') || (open == '[' && close == ']') || (open == '{' && close == '}');
    }

    private static void add(List<Diagnostic> out, String file, String code, String message, Severity severity,
                            String source, int start, int end) {
        if (out.size() >= MAX_DIAGNOSTICS) return;
        int safeStart = Math.max(0, Math.min(start, source == null ? 0 : source.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, source == null ? 0 : source.length()));
        int line = 1, column = 1;
        for (int i = 0; source != null && i < safeStart; i++) {
            if (source.charAt(i) == '\n') { line++; column = 1; } else column++;
        }
        for (Diagnostic existing : out) {
            if (existing.file.equals(file) && existing.code.equals(code) && existing.start == safeStart) return;
        }
        out.add(new Diagnostic(file, code, message, severity, line, column, safeStart, safeEnd));
    }
}
