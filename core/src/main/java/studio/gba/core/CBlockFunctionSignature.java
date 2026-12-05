package studio.gba.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parsed view of a C function signature for the visual call editor. */
public final class CBlockFunctionSignature {
    public static final class Parameter {
        private final String name;
        private final String type;
        private final boolean variadic;

        private Parameter(String name, String type, boolean variadic) {
            this.name = name;
            this.type = type;
            this.variadic = variadic;
        }

        public String getName() { return name; }
        public String getType() { return type; }
        public boolean isVariadic() { return variadic; }
        public boolean isTextPointer() {
            return type.indexOf('*') >= 0 && type.matches("(?s).*\\bchar\\b.*");
        }
        public String suggestedValue() {
            if (variadic) return "";
            if (isTextPointer()) return "\"\"";
            if (type.indexOf('*') >= 0 || type.endsWith("]")) return "NULL";
            return "0";
        }
        public String label(int index) {
            String shownType = type.isEmpty() ? "C" : type;
            return shownType + " · " + name;
        }
    }

    private static final Pattern FUNCTION = Pattern.compile("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\((.*)\\)\\s*$", Pattern.DOTALL);
    private static final Pattern FUNCTION_POINTER_NAME = Pattern.compile("\\(\\s*\\*\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\)");
    private static final Pattern ARRAY_PARAMETER_NAME = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*((?:\\[[^]]*\\])+)\\s*$");
    private static final Pattern TRAILING_IDENTIFIER = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*$");
    private static final Set<String> TYPE_WORDS = new HashSet<>(Arrays.asList(
            "void", "char", "short", "int", "long", "float", "double", "signed", "unsigned", "_Bool",
            "bool", "const", "volatile", "restrict", "struct", "union", "enum", "register", "static",
            "auto", "extern", "inline", "size_t", "ptrdiff_t", "NULL"));

    private final String name;
    private final List<Parameter> parameters;

    private CBlockFunctionSignature(String name, List<Parameter> parameters) {
        this.name = name;
        this.parameters = Collections.unmodifiableList(parameters);
    }

    public String getName() { return name; }
    public List<Parameter> getParameters() { return parameters; }

    /** Accepts the name-and-parameter form returned by the project's C symbol index. */
    public static CBlockFunctionSignature parse(String signature) {
        Matcher matcher = FUNCTION.matcher(signature == null ? "" : signature);
        if (!matcher.matches()) return null;
        String name = matcher.group(1);
        String parameterText = matcher.group(2).trim();
        List<Parameter> parameters = new ArrayList<>();
        if (!parameterText.isEmpty() && !parameterText.equals("void")) {
            List<String> declarations = splitParameters(parameterText);
            int index = 0;
            for (String declaration : declarations) {
                String item = declaration.trim();
                if (item.isEmpty()) continue;
                if (item.equals("...")) {
                    parameters.add(new Parameter("argumento variable", "…", true));
                } else {
                    parameters.add(parseParameter(item, ++index));
                }
            }
        }
        if (parameters.size() > CBlockProgram.MAX_CALL_ARGUMENTS) {
            throw new IllegalArgumentException("La firma " + name + " supera los " + CBlockProgram.MAX_CALL_ARGUMENTS + " parámetros compatibles con bloques.");
        }
        return new CBlockFunctionSignature(name, parameters);
    }

    /** Splits legacy comma-separated arguments while preserving nested calls and quoted strings. */
    public static List<String> splitArguments(String source) {
        if (source == null || source.trim().isEmpty()) return Collections.emptyList();
        return Collections.unmodifiableList(splitParameters(source));
    }

    private static List<String> splitParameters(String source) {
        List<String> result = new ArrayList<>();
        int start = 0, paren = 0, bracket = 0, brace = 0;
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (quote != 0) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == quote) quote = 0;
                continue;
            }
            if (ch == '"' || ch == '\'') { quote = ch; continue; }
            if (ch == '(') paren++;
            else if (ch == ')') paren--;
            else if (ch == '[') bracket++;
            else if (ch == ']') bracket--;
            else if (ch == '{') brace++;
            else if (ch == '}') brace--;
            else if (ch == ',' && paren == 0 && bracket == 0 && brace == 0) {
                result.add(source.substring(start, i).trim());
                start = i + 1;
            }
            if (paren < 0 || bracket < 0 || brace < 0) throw new IllegalArgumentException("Paréntesis o corchetes desbalanceados en el texto C.");
        }
        if (quote != 0 || escaped || paren != 0 || bracket != 0 || brace != 0) {
            throw new IllegalArgumentException("Comillas o paréntesis desbalanceados en el texto C.");
        }
        result.add(source.substring(start).trim());
        return result;
    }

    private static Parameter parseParameter(String declaration, int index) {
        String name = "argumento_" + index;
        String type = declaration.trim();
        Matcher functionPointer = FUNCTION_POINTER_NAME.matcher(type);
        if (functionPointer.find()) {
            name = functionPointer.group(1);
            type = functionPointer.replaceFirst("(*)").replaceAll("\\s+", " ").trim();
        } else {
            Matcher array = ARRAY_PARAMETER_NAME.matcher(type);
            if (array.find()) {
                name = array.group(1);
                type = type.substring(0, array.start(1)) + array.group(2);
            } else {
                Matcher trailing = TRAILING_IDENTIFIER.matcher(type);
                if (trailing.find()) {
                    String candidate = trailing.group(1);
                    String prefix = type.substring(0, trailing.start(1)).trim();
                    boolean prefixIsQualifierOrTag = prefix.matches("(?i)(?:const|volatile|restrict|struct|union|enum|static|register|auto|extern|inline)(?:\\s+(?:const|volatile|restrict|struct|union|enum|static|register|auto|extern|inline))*");
                    if (!prefix.isEmpty() && !prefixIsQualifierOrTag && !TYPE_WORDS.contains(candidate)) {
                        name = candidate;
                        type = prefix;
                    }
                }
            }
        }
        return new Parameter(name, type.replaceAll("\\s+", " ").trim(), false);
    }
}
