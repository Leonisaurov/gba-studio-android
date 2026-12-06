package studio.gba.app;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;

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
        List<CCompletionEngine.Suggestion> missingSpaceHeader = suggest("#include", 8,
                Collections.emptySet(), Collections.emptyMap(), Arrays.asList("gba.h", "stdint.h"));
        check(find(missingSpaceHeader, "gba.h") != null
                        && find(missingSpaceHeader, "gba.h").insertion.equals(" <gba.h>"),
                "Completa #include aunque el usuario todavía no haya escrito el espacio.");
        check(suggest("#includefoo", 11, Collections.emptySet(), Collections.emptyMap(),
                        Arrays.asList("gba.h", "stdint.h")).isEmpty(),
                "No confunde otros nombres de directiva con #include.");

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
        List<CCompletionEngine.Suggestion> exactApi = suggest("gba_rect", 8, sdkFunctions.keySet(), sdkFunctions,
                Collections.emptyList());
        CCompletionEngine.Suggestion exactRect = find(exactApi, "gba_rect(int x, int y, int width, int height, uint16_t color)");
        check(exactRect != null && exactRect.insertion.equals("gba_rect()")
                        && exactRect.cursorOffset == "gba_rect(".length(),
                "Completa la llamada incluso cuando el nombre de la función ya está escrito entero.");

        Map<String, String> projectFunctions = CCompletionEngine.extractFunctionSignatures(
                "// noDebeSugerir(int x)\nint calcular_puntos(int nivel, int bonus) { return nivel + bonus; }");
        check(projectFunctions.containsKey("calcular_puntos")
                        && projectFunctions.get("calcular_puntos").equals("calcular_puntos(int nivel, int bonus)"),
                "Obtiene firmas de funciones definidas por el proyecto.");
        Map<String, String> multilineFunction = CCompletionEngine.extractFunctionSignatures(
                "uint32_t\ncalcular_mapa(\n    const uint8_t * tiles,\n    unsigned width\n);\n");
        check("calcular_mapa(const uint8_t * tiles, unsigned width)".equals(multilineFunction.get("calcular_mapa")),
                "Indexa declaraciones multilinea con parámetros y punteros.");
        check(!CCompletionEngine.extractIdentifiers("// comentarioSecreto\nconst int velocidad = 2;").contains("comentarioSecreto"),
                "Ignora palabras de comentarios al indexar el proyecto.");

        String typedSource = "typedef struct Actor { int x; unsigned hp; uint16_t energy[4]; } Actor;\nActor hero;\nActor *target;";
        Map<String, Map<String, String>> structures = CCompletionEngine.extractStructureMembers(typedSource);
        Map<String, String> variableTypes = CCompletionEngine.extractVariableTypes(typedSource);
        check(structures.containsKey("Actor") && structures.get("Actor").containsKey("hp")
                        && "unsigned".equals(structures.get("Actor").get("hp")),
                "Indexa campos y tipos de estructuras typedef para autocompletado contextual.");
        check("Actor".equals(variableTypes.get("hero")) && "Actor".equals(variableTypes.get("target")),
                "Indexa variables y punteros de estructuras del proyecto.");
        List<CCompletionEngine.Suggestion> members = CCompletionEngine.suggest("hero.h", 6,
                Collections.emptySet(), Collections.emptyMap(), Collections.emptyList(), structures, variableTypes);
        check(find(members, "hp") != null && find(members, "x") == null,
                "Filtra autocompletado de miembros por prefijo después del operador punto.");
        List<CCompletionEngine.Suggestion> pointerMembers = CCompletionEngine.suggest("target->ene", 11,
                Collections.emptySet(), Collections.emptyMap(), Collections.emptyList(), structures, variableTypes);
        check(find(pointerMembers, "energy") != null,
                "Autocompleta miembros por flecha en punteros a estructuras.");

        if (args.length == 1) {
            Path sdkInclude = Path.of(args[0]);
            java.util.LinkedHashSet<String> bundledHeaders = new LinkedHashSet<>();
            java.util.LinkedHashSet<String> bundledSymbols = new LinkedHashSet<>();
            Map<String, String> bundledFunctions = new LinkedHashMap<>();
            try (java.util.stream.Stream<Path> files = Files.list(sdkInclude)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".h")).toList()) {
                    bundledHeaders.add(file.getFileName().toString());
                    String contents = Files.readString(file);
                    bundledSymbols.addAll(CCompletionEngine.extractIdentifiers(contents));
                    bundledFunctions.putAll(CCompletionEngine.extractFunctionSignatures(contents));
                }
            } catch (java.io.IOException error) {
                throw new AssertionError("No se pudieron leer las cabeceras reales del SDK", error);
            }
            check(bundledHeaders.contains("gba.h") && bundledHeaders.contains("stdint.h")
                            && bundledHeaders.contains("stdio.h") && bundledHeaders.contains("stdarg.h"),
                    "El índice reconoce stdio limitado a depuración y stdarg del SDK.");
            check(bundledFunctions.containsKey("printf") && bundledFunctions.containsKey("snprintf")
                            && bundledFunctions.containsKey("puts") && bundledFunctions.containsKey("putchar"),
                    "El autocompletado incluye la salida stdout y el formateo de diagnóstico.");
            check(bundledFunctions.containsKey("gba_camera_follow")
                            && bundledFunctions.get("gba_camera_follow").contains("unsigned world_height"),
                    "El índice extrae firmas multilinea del SDK GBA real.");
            check(bundledFunctions.containsKey("gba_heap_free")
                            && bundledFunctions.containsKey("gba_heap_largest_free")
                            && bundledFunctions.containsKey("gba_fs_mount")
                            && bundledFunctions.containsKey("gba_fs_write")
                            && bundledFunctions.containsKey("gba_fs_list")
                            && bundledFunctions.containsKey("gba_task_spawn")
                            && bundledFunctions.containsKey("gba_tasks_update")
                            && bundledFunctions.containsKey("gba_window_open")
                            && bundledFunctions.containsKey("gba_window_render")
                            && bundledFunctions.containsKey("gba_window_cycle_focus")
                            && bundledFunctions.containsKey("gba_window_set_minimized")
                            && bundledFunctions.containsKey("gba_window_get_bounds"),
                    "El catálogo real del SDK incluye memoria, archivos SRAM, tareas y composición de ventanas.");
            String cameraPrefix = "gba_camera";
            List<CCompletionEngine.Suggestion> camera = suggest(cameraPrefix, cameraPrefix.length(), bundledSymbols,
                    bundledFunctions, bundledHeaders);
            check(find(camera, bundledFunctions.get("gba_camera_follow")) != null,
                    "El autocompletado expone la función de cámara del SDK con su firma.");
        }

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
