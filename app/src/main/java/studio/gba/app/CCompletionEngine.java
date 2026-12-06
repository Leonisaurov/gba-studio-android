package studio.gba.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Context-aware completions for the freestanding GBA C SDK and project files. */
final class CCompletionEngine {
    static final class Suggestion {
        final String label;
        final String detail;
        final int replaceStart;
        final int replaceEnd;
        final String insertion;
        final int cursorOffset;

        Suggestion(String label, int replaceStart, int replaceEnd, String insertion, int cursorOffset) {
            this(label, "", replaceStart, replaceEnd, insertion, cursorOffset);
        }

        Suggestion(String label, String detail, int replaceStart, int replaceEnd, String insertion, int cursorOffset) {
            this.label = label;
            this.detail = detail == null ? "" : detail;
            this.replaceStart = replaceStart;
            this.replaceEnd = replaceEnd;
            this.insertion = insertion;
            this.cursorOffset = cursorOffset;
        }
    }

    private static final List<String> DIRECTIVES = Arrays.asList(
            "#include", "#define", "#ifndef", "#ifdef", "#if", "#elif", "#else", "#endif", "#undef", "#error", "#pragma");
    private static final List<String> KEYWORDS = Arrays.asList(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else", "enum",
            "extern", "float", "for", "goto", "if", "inline", "int", "long", "register", "restrict", "return",
            "short", "signed", "sizeof", "static", "struct", "switch", "typedef", "union", "unsigned", "void",
            "volatile", "while", "bool", "true", "false", "NULL", "uint8_t", "uint16_t", "uint32_t", "uint64_t",
            "int8_t", "int16_t", "int32_t", "int64_t", "size_t", "ptrdiff_t");
    private static final Map<String, String> COMMON_FUNCTIONS;
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    // ICU's java.util.regex implementation (Android) rejects a bare closing brace.
    // Escape it explicitly instead of relying on the more permissive OpenJDK parser.
    private static final Pattern STRUCT_BODY = Pattern.compile("(?s)\\bstruct\\s*([A-Za-z_][A-Za-z0-9_]*)?\\s*\\{([^{}]*)\\}\\s*([A-Za-z_][A-Za-z0-9_]*)?");
    private static final Pattern VARIABLE_DECLARATION = Pattern.compile("\\b(?:struct\\s+)?([A-Za-z_][A-Za-z0-9_]*)\\s*(?:\\*\\s*)?([A-Za-z_][A-Za-z0-9_]*)\\s*(?=[=;,\\[])" );
    private static final Pattern FUNCTION_DECLARATION = Pattern.compile(
            "(?m)(?:^|[;{}])\\s*(?:[A-Za-z_][A-Za-z0-9_]*\\s+|[*&]\\s*)+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^;{}]*?)\\)\\s*(?=;|\\{)");
    private static final Set<String> CONTROL_WORDS = new LinkedHashSet<>(Arrays.asList(
            "if", "for", "while", "switch", "return", "sizeof", "catch", "do"));

    static {
        Map<String, String> functions = new LinkedHashMap<>();
        functions.put("gba_wait_vblank", "gba_wait_vblank(void)");
        functions.put("gba_keys", "gba_keys(void)");
        functions.put("gba_clear", "gba_clear(uint16_t color)");
        functions.put("gba_pixel", "gba_pixel(int x, int y, uint16_t color)");
        functions.put("gba_rect", "gba_rect(int x, int y, int width, int height, uint16_t color)");
        functions.put("gba_line", "gba_line(int x0, int y0, int x1, int y1, uint16_t color)");
        functions.put("gba_text", "gba_text(int x, int y, const char *text, uint16_t color, unsigned scale)");
        functions.put("gba_blit", "gba_blit(int x, int y, int width, int height, const uint16_t *pixels)");
        functions.put("gba_delay", "gba_delay(unsigned frames)");
        functions.put("gba_debug_log", "gba_debug_log(const char *text)");
        functions.put("gba_debug_value", "gba_debug_value(const char *label, int32_t value)");
        functions.put("printf", "printf(const char *format, ...)");
        functions.put("vprintf", "vprintf(const char *format, va_list arguments)");
        functions.put("snprintf", "snprintf(char *destination, size_t capacity, const char *format, ...)");
        functions.put("puts", "puts(const char *text)");
        functions.put("putchar", "putchar(int character)");
        functions.put("gba_save_exists", "gba_save_exists(unsigned slot)");
        functions.put("gba_save_read", "gba_save_read(unsigned slot, void *destination, size_t capacity, size_t *outLength)");
        functions.put("gba_save_write", "gba_save_write(unsigned slot, const void *source, size_t length)");
        functions.put("gba_save_erase", "gba_save_erase(unsigned slot)");
        functions.put("gba_draw_project_scene", "gba_draw_project_scene(unsigned sceneIndex)");
        functions.put("gba_draw_project_tile", "gba_draw_project_tile(unsigned tileIndex, int x, int y)");
        functions.put("gba_draw_project_sprite", "gba_draw_project_sprite(unsigned objectIndex, int x, int y)");
        functions.put("gba_draw_project_sprite_sized", "gba_draw_project_sprite_sized(unsigned objectIndex, int x, int y, int width, int height)");
        functions.put("GBA_RGB", "GBA_RGB(unsigned red, unsigned green, unsigned blue)");
        functions.put("memcpy", "memcpy(void *destination, const void *source, size_t length)");
        functions.put("memset", "memset(void *destination, int value, size_t length)");
        functions.put("memcmp", "memcmp(const void *left, const void *right, size_t length)");
        functions.put("memmove", "memmove(void *destination, const void *source, size_t length)");
        functions.put("strlen", "strlen(const char *text)");
        functions.put("strcmp", "strcmp(const char *left, const char *right)");
        functions.put("strncmp", "strncmp(const char *left, const char *right, size_t length)");
        functions.put("strcpy", "strcpy(char *destination, const char *source)");
        functions.put("strncpy", "strncpy(char *destination, const char *source, size_t length)");
        functions.put("malloc", "malloc(size_t size)");
        functions.put("calloc", "calloc(size_t count, size_t size)");
        functions.put("realloc", "realloc(void *memory, size_t size)");
        functions.put("free", "free(void *memory)");
        functions.put("rand", "rand(void)");
        functions.put("srand", "srand(unsigned seed)");
        COMMON_FUNCTIONS = Collections.unmodifiableMap(functions);
    }

    private CCompletionEngine() { }

    static List<Suggestion> suggest(CharSequence source, int requestedCursor, Collection<String> symbols,
                                     Map<String, String> functionSignatures, Collection<String> headers) {
        return suggest(source, requestedCursor, symbols, functionSignatures, headers,
                Collections.emptyMap(), Collections.emptyMap());
    }

    static List<Suggestion> suggest(CharSequence source, int requestedCursor, Collection<String> symbols,
                                     Map<String, String> functionSignatures, Collection<String> headers,
                                     Map<String, Map<String, String>> structureMembers,
                                     Map<String, String> variableTypes) {
        String text = source == null ? "" : source.toString();
        int cursor = Math.max(0, Math.min(requestedCursor, text.length()));
        int lineStart = text.lastIndexOf('\n', Math.max(0, cursor - 1)) + 1;
        String beforeCursor = text.substring(lineStart, cursor);
        int firstNonSpace = lineStart;
        while (firstNonSpace < cursor && Character.isWhitespace(text.charAt(firstNonSpace))) firstNonSpace++;
        if (firstNonSpace < cursor && text.charAt(firstNonSpace) == '#') {
            List<Suggestion> preprocessor = preprocessorSuggestions(text, cursor, lineStart, firstNonSpace, headers);
            if (preprocessor != null) return preprocessor;
        }
        if (insideCommentOrString(text, cursor)) return Collections.emptyList();

        int start = cursor;
        while (start > lineStart && isIdentifierPart(text.charAt(start - 1))) start--;
        int end = cursor;
        while (end < text.length() && isIdentifierPart(text.charAt(end))) end++;
        String prefix = text.substring(start, cursor);
        String memberType = memberTypeBefore(text, start, structureMembers, variableTypes);
        if (memberType != null) {
            Map<String, String> fields = structureMembers == null ? null : structureMembers.get(memberType);
            if (fields == null) return Collections.emptyList();
            List<String> names = new ArrayList<>(fields.keySet());
            names.removeIf(name -> !name.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT)));
            names.sort(Comparator.comparing((String item) -> !item.startsWith(prefix))
                    .thenComparing(String::compareToIgnoreCase));
            List<Suggestion> members = new ArrayList<>();
            for (String name : names) {
                members.add(new Suggestion(name, fields.get(name), start, end, name, name.length()));
                if (members.size() == 20) break;
            }
            return members;
        }
        if (prefix.isEmpty()) return Collections.emptyList();

        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        candidates.addAll(KEYWORDS);
        candidates.addAll(COMMON_FUNCTIONS.keySet());
        if (symbols != null) candidates.addAll(symbols);
        Map<String, String> signatures = new LinkedHashMap<>(COMMON_FUNCTIONS);
        if (functionSignatures != null) signatures.putAll(functionSignatures);
        List<String> matching = new ArrayList<>();
        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        for (String candidate : candidates) {
            if (candidate == null || !candidate.toLowerCase(Locale.ROOT).startsWith(lowerPrefix)) continue;
            boolean exactFunctionName = candidate.length() == prefix.length() && signatures.containsKey(candidate);
            if (candidate.length() > prefix.length() || exactFunctionName) matching.add(candidate);
        }
        matching.sort(Comparator.comparing((String item) -> !item.startsWith(prefix))
                .thenComparingInt(String::length).thenComparing(String::compareToIgnoreCase));

        List<Suggestion> result = new ArrayList<>();
        for (String candidate : matching) {
            String signature = signatures.get(candidate);
            boolean function = signature != null;
            String label = function ? signature : candidate;
            String insertion = candidate;
            int caret = candidate.length();
            if (function) {
                int next = end;
                while (next < text.length() && Character.isWhitespace(text.charAt(next))) next++;
                boolean callAlreadyOpen = next < text.length() && text.charAt(next) == '(';
                if (callAlreadyOpen) {
                    insertion = candidate;
                    caret = candidate.length() + (next - end) + 1;
                } else {
                    String parameters = parameterList(signature);
                    insertion = candidate + "(" + (parameters.equals("void") ? ")" : ")");
                    boolean noArguments = parameters.trim().isEmpty() || parameters.trim().equals("void");
                    caret = noArguments ? insertion.length() : candidate.length() + 1;
                }
            }
            result.add(new Suggestion(label, start, end, insertion, caret));
            if (result.size() == 10) break;
        }
        return result;
    }

    private static List<Suggestion> preprocessorSuggestions(String text, int cursor, int lineStart,
                                                             int hashStart, Collection<String> headers) {
        int directiveEnd = hashStart;
        while (directiveEnd < cursor && !Character.isWhitespace(text.charAt(directiveEnd))) directiveEnd++;
        String directivePrefix = text.substring(hashStart, Math.min(cursor, directiveEnd));
        boolean includeContext = directivePrefix.equals("#include");
        if (!includeContext) {
            if (DIRECTIVES.contains(directivePrefix)) return Collections.emptyList();
            List<String> directives = new ArrayList<>();
            for (String directive : DIRECTIVES) if (directive.startsWith(directivePrefix)) directives.add(directive);
            List<Suggestion> result = new ArrayList<>();
            for (String directive : directives) {
                String insertion = directive + (directive.equals("#else") || directive.equals("#endif") ? "" : " ");
                result.add(new Suggestion(insertion.trim(), hashStart, directiveEnd, insertion, insertion.length()));
            }
            return result;
        }

        int afterDirective = Math.min(text.length(), hashStart + "#include".length());
        while (afterDirective < cursor && Character.isWhitespace(text.charAt(afterDirective))) afterDirective++;
        char delimiter = afterDirective < text.length() ? text.charAt(afterDirective) : 0;
        boolean delimited = delimiter == '<' || delimiter == '"';
        int pathStart = delimited ? afterDirective + 1 : afterDirective;
        if (cursor < pathStart) return Collections.emptyList();
        int pathEnd = pathStart;
        while (pathEnd < text.length() && isHeaderPart(text.charAt(pathEnd))) pathEnd++;
        if (delimited && pathEnd < text.length() && text.charAt(pathEnd) == (delimiter == '<' ? '>' : '"')) {
            pathEnd = pathStart;
            while (pathEnd < cursor && isHeaderPart(text.charAt(pathEnd))) pathEnd++;
        }
        String prefix = text.substring(Math.min(pathStart, cursor), Math.min(pathEnd, cursor));
        if (cursor < pathStart || (delimited && cursor > pathEnd && !prefix.isEmpty())) return Collections.emptyList();
        List<String> names = new ArrayList<>();
        if (headers != null) {
            String normalizedPrefix = prefix.toLowerCase(Locale.ROOT);
            for (String header : headers) {
                if (header != null && header.toLowerCase(Locale.ROOT).startsWith(normalizedPrefix)) names.add(header);
            }
        }
        names.sort(Comparator.comparing((String item) -> !item.startsWith(prefix)).thenComparing(String::compareToIgnoreCase));
        List<Suggestion> result = new ArrayList<>();
        int replaceStart = delimited ? pathStart : afterDirective;
        int replaceEnd = delimited ? pathEnd : cursor;
        boolean addMissingIncludeSpace = !delimited && afterDirective == hashStart + "#include".length();
        if (!delimited && replaceEnd < text.length() && isHeaderPart(text.charAt(replaceEnd))) {
            while (replaceEnd < text.length() && isHeaderPart(text.charAt(replaceEnd))) replaceEnd++;
        }
        for (String name : names) {
            String insertion = delimited ? name : (addMissingIncludeSpace ? " " : "") + "<" + name + ">";
            result.add(new Suggestion(name, replaceStart, replaceEnd, insertion, insertion.length()));
            if (result.size() == 24) break;
        }
        return result;
    }

    static LinkedHashSet<String> extractIdentifiers(String source) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (source == null || source.isEmpty()) return result;
        String code = stripCommentsAndStrings(source);
        Matcher matcher = IDENTIFIER.matcher(code);
        while (matcher.find()) {
            String identifier = matcher.group();
            if (!KEYWORDS.contains(identifier) && !CONTROL_WORDS.contains(identifier)) result.add(identifier);
        }
        return result;
    }

    static Map<String, String> extractFunctionSignatures(String source) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source == null) return result;
        Matcher matcher = FUNCTION_DECLARATION.matcher(stripCommentsAndStrings(source));
        while (matcher.find()) {
            String name = matcher.group(1);
            if (CONTROL_WORDS.contains(name) || KEYWORDS.contains(name)) continue;
            String parameters = matcher.group(2).trim().replaceAll("\\s+", " ");
            result.put(name, name + "(" + parameters + ")");
        }
        return result;
    }

    static Map<String, Map<String, String>> extractStructureMembers(String source) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        if (source == null || source.isEmpty()) return result;
        String code = stripCommentsAndStrings(source);
        Matcher bodies = STRUCT_BODY.matcher(code);
        while (bodies.find()) {
            String tag = bodies.group(1);
            String alias = bodies.group(3);
            LinkedHashMap<String, String> fields = new LinkedHashMap<>();
            for (String declaration : bodies.group(2).split(";")) {
                String clean = declaration.trim();
                if (clean.isEmpty() || clean.contains("(") && clean.contains(")")) continue;
                Matcher ids = IDENTIFIER.matcher(clean.replaceAll("\\[[^]]*]", " "));
                String field = null;
                while (ids.find()) field = ids.group();
                if (field == null || KEYWORDS.contains(field)) continue;
                String type = clean.substring(0, Math.max(0, clean.lastIndexOf(field))).trim();
                if (type.isEmpty()) continue;
                fields.put(field, type.replaceAll("\\s+", " "));
            }
            if (!fields.isEmpty()) {
                if (tag != null && !tag.isEmpty()) result.put(tag, fields);
                if (alias != null && !alias.isEmpty()) result.put(alias, fields);
            }
        }
        return result;
    }

    static Map<String, String> extractVariableTypes(String source) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source == null || source.isEmpty()) return result;
        Matcher declarations = VARIABLE_DECLARATION.matcher(stripCommentsAndStrings(source));
        while (declarations.find()) {
            String type = declarations.group(1);
            if (KEYWORDS.contains(type) || CONTROL_WORDS.contains(type)) continue;
            result.put(declarations.group(2), type);
        }
        return result;
    }

    private static String memberTypeBefore(String text, int identifierStart,
                                           Map<String, Map<String, String>> structureMembers,
                                           Map<String, String> variableTypes) {
        int operatorEnd = identifierStart;
        while (operatorEnd > 0 && Character.isWhitespace(text.charAt(operatorEnd - 1))) operatorEnd--;
        int variableEnd = operatorEnd;
        if (variableEnd == 0) return null;
        int variableStart;
        if (text.charAt(variableEnd - 1) == '.') variableEnd--;
        else if (variableEnd >= 2 && text.charAt(variableEnd - 1) == '>' && text.charAt(variableEnd - 2) == '-') variableEnd -= 2;
        else return null;
        while (variableEnd > 0 && Character.isWhitespace(text.charAt(variableEnd - 1))) variableEnd--;
        variableStart = variableEnd;
        while (variableStart > 0 && isIdentifierPart(text.charAt(variableStart - 1))) variableStart--;
        if (variableStart == variableEnd) return null;
        String variable = text.substring(variableStart, variableEnd);
        String type = variableTypes == null ? null : variableTypes.get(variable);
        if (type == null && structureMembers != null && structureMembers.containsKey(variable)) type = variable;
        if (type != null && type.startsWith("struct ")) type = type.substring("struct ".length()).trim();
        return structureMembers != null && structureMembers.containsKey(type) ? type : null;
    }

    private static String parameterList(String signature) {
        int open = signature.indexOf('(');
        int close = signature.lastIndexOf(')');
        return open >= 0 && close > open ? signature.substring(open + 1, close) : "";
    }

    private static boolean insideCommentOrString(String text, int end) {
        boolean lineComment = false;
        boolean blockComment = false;
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < end; i++) {
            char c = text.charAt(i);
            char next = i + 1 < end ? text.charAt(i + 1) : 0;
            if (lineComment) { if (c == '\n') lineComment = false; continue; }
            if (blockComment) { if (c == '*' && next == '/') { blockComment = false; i++; } continue; }
            if (quote != 0) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '/' && next == '/') { lineComment = true; i++; }
            else if (c == '/' && next == '*') { blockComment = true; i++; }
            else if (c == '"' || c == '\'') quote = c;
        }
        return lineComment || blockComment || quote != 0;
    }

    private static String stripCommentsAndStrings(String source) {
        StringBuilder output = new StringBuilder(source.length());
        boolean lineComment = false;
        boolean blockComment = false;
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (lineComment) {
                if (c == '\n') { lineComment = false; output.append('\n'); } else output.append(' ');
            } else if (blockComment) {
                if (c == '*' && next == '/') { blockComment = false; output.append("  "); i++; }
                else output.append(c == '\n' ? '\n' : ' ');
            } else if (quote != 0) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == quote) quote = 0;
                output.append(c == '\n' ? '\n' : ' ');
            } else if (c == '/' && next == '/') { lineComment = true; output.append("  "); i++; }
            else if (c == '/' && next == '*') { blockComment = true; output.append("  "); i++; }
            else if (c == '"' || c == '\'') { quote = c; output.append(' '); }
            else output.append(c);
        }
        return output.toString();
    }

    private static boolean isHeaderPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-' || c == '/';
    }

    private static boolean isIdentifierPart(char c) { return c == '_' || Character.isLetterOrDigit(c); }
}
