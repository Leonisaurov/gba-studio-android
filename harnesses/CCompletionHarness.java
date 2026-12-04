package studio.gba.app;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class CCompletionHarness {
    public static void main(String[] args) {
        List<CCompletionEngine.Suggestion> directives = suggest("#inc", 4,
                Collections.emptySet(), Collections.emptyMap(), Arrays.asList("gba.h", "stdint.h"));
        CCompletionEngine.Suggestion include = find(directives, "#include");
        check(include != null && include.insertion.equals("#include "), "Completa directivas de preprocesador.");

        String includeLine = include.insertion;
        List<CCompletionEngine.Suggestion> headers = suggest(includeLine, includeLine.length(),
                Collections.emptySet(), Collections.emptyMap(), Arrays.asList("gba.h", "gba_project_assets.h", "stdint.h"));
        CCompletionEngine.Suggestion gbaHeader = find(headers, "gba.h");
        check(gbaHeader != null && gbaHeader.insertion.equals("<gba.h>"), "Completa bibliotecas disponibles tras #include.");

        String typedHeader = "#include <gba";
        List<CCompletionEngine.Suggestion> partialHeader = suggest(typedHeader, typedHeader.length(),
                Collections.emptySet(), Collections.emptyMap(), Arrays.asList("gba.h", "gba_project_assets.h", "stdint.h"));
        CCompletionEngine.Suggestion projectAssets = find(partialHeader, "gba_project_assets.h");
        check(projectAssets != null && projectAssets.insertion.equals("gba_project_assets.h"), "Completa una cabecera abierta sin duplicar delimitadores.");

        String quotedInclude = "#include \"gba";
        check(find(suggest(quotedInclude, quotedInclude.length(), Collections.emptySet(), Collections.emptyMap(),
                        Arrays.asList("gba.h", "gba_project_assets.h")), "gba.h") != null,
                "Completa rutas de cabecera entre comillas.");
        check(suggest("#define ", 8, Collections.emptySet(), Collections.emptyMap(), Arrays.asList("gba.h")).isEmpty(),
                "No vuelve a sugerir la directiva tras completarla.");

        Map<String, String> sdkFunctions = new LinkedHashMap<>();
        sdkFunctions.put("gba_rect", "gba_rect(int x, int y, int width, int height, uint16_t color)");
        List<CCompletionEngine.Suggestion> api = suggest("gba_re", 6, new LinkedHashSet<>(sdkFunctions.keySet()),
                sdkFunctions, Collections.emptyList());
        CCompletionEngine.Suggestion rect = find(api, "gba_rect(int x, int y, int width, int height, uint16_t color)");
        check(rect != null && rect.insertion.equals("gba_rect()") && rect.cursorOffset == "gba_rect(".length(),
                "Muestra la firma del SDK e inserta la llamada con el cursor en los argumentos.");
        List<CCompletionEngine.Suggestion> existingCall = suggest("gba_re()", 6, sdkFunctions.keySet(), sdkFunctions,
                Collections.emptyList());
        CCompletionEngine.Suggestion existingRect = find(existingCall, "gba_rect(int x, int y, int width, int height, uint16_t color)");
        check(existingRect != null && existingRect.insertion.equals("gba_rect") && existingRect.cursorOffset == "gba_rect(".length(),
                "No duplica los paréntesis cuando ya existen.");

        Map<String, String> projectFunctions = CCompletionEngine.extractFunctionSignatures(
                "// noDebeSugerir(int x)\nint calcular_puntos(int nivel, int bonus) { return nivel + bonus; }");
        check(projectFunctions.containsKey("calcular_puntos")
                        && projectFunctions.get("calcular_puntos").equals("calcular_puntos(int nivel, int bonus)"),
                "Obtiene firmas de funciones definidas por el proyecto.");
        check(!CCompletionEngine.extractIdentifiers("// comentarioSecreto\nconst int velocidad = 2;").contains("comentarioSecreto"),
                "Ignora palabras de comentarios al indexar el proyecto.");

        check(suggest("// gba_re", 9, sdkFunctions.keySet(), sdkFunctions, Collections.emptyList()).isEmpty(),
                "No ofrece símbolos dentro de comentarios.");
        String stringLiteral = "const char *s = \"gba_re\";";
        check(suggest(stringLiteral, stringLiteral.indexOf("gba_re") + 6, sdkFunctions.keySet(), sdkFunctions, Collections.emptyList()).isEmpty(),
                "No ofrece símbolos dentro de cadenas.");
        System.out.println("CCompletionHarness: OK — directivas, cabeceras, SDK, firmas y contexto C.");
    }

    private static List<CCompletionEngine.Suggestion> suggest(String source, int cursor,
                                                               java.util.Collection<String> symbols,
                                                               Map<String, String> functions,
                                                               java.util.Collection<String> headers) {
        return CCompletionEngine.suggest(source, cursor, symbols, functions, headers);
    }

    private static CCompletionEngine.Suggestion find(List<CCompletionEngine.Suggestion> suggestions, String label) {
        for (CCompletionEngine.Suggestion suggestion : suggestions) if (suggestion.label.equals(label)) return suggestion;
        return null;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
