package studio.gba.app;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CCodeAnalyzerHarness {
    public static void main(String[] args) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("main.c", "#include <stdio.h>\n#include <windows.h>\n"
                + "typedef struct { int x; } Point;\n"
                + "void game_main(void) {\n"
                + "  float speed = 1.5f;  \n"
                + "  printf(\"ignored }\");\n"
                + "  printf(\"%f\", 1);\n"
                + "  // printf(\"%f\");\n"
                + "  const char *help = \"%f\";\n"
                + "  fopen(\"save.bin\", \"r\");\n"
                + "  if (speed) {\n"
                + "}\n");
        List<CCodeAnalyzer.Diagnostic> diagnostics = CCodeAnalyzer.analyze(files,
                "gba.h,stdbool.h,stdarg.h,stddef.h,stdio.h,stdint.h,stdlib.h,string.h");
        check(has(diagnostics, "C101", CCodeAnalyzer.Severity.ERROR), "Rechaza cabeceras ajenas al SDK freestanding.");
        check(has(diagnostics, "C201", CCodeAnalyzer.Severity.WARNING), "Advierte tipos de coma flotante no soportados.");
        check(has(diagnostics, "C202", CCodeAnalyzer.Severity.WARNING), "Advierte literales decimales de coma flotante.");
        check(has(diagnostics, "C203", CCodeAnalyzer.Severity.WARNING), "Detecta funciones stdio de archivos fuera de stdout.");
        check(diagnostics.stream().filter(diagnostic -> diagnostic.code.equals("C204")).count() == 1,
                "Advierte formatos flotantes de printf, sin leerlos desde comentarios.");
        check(diagnostics.stream().noneMatch(diagnostic -> diagnostic.code.equals("C203")
                        && diagnostic.message.contains("'printf'")),
                "Permite printf porque escribe en la consola de depuración del SDK.");
        check(has(diagnostics, "C401", CCodeAnalyzer.Severity.INFO), "Linter marca espacios al final de línea.");
        check(has(diagnostics, "C107", CCodeAnalyzer.Severity.ERROR), "Detecta delimitadores sin cerrar.");
        check(!has(diagnostics, "C106", CCodeAnalyzer.Severity.ERROR), "Ignora delimitadores dentro de cadenas y comentarios.");
        check(!has(diagnostics, "C301", CCodeAnalyzer.Severity.WARNING), "Reconoce el punto de entrada game_main().");

        Map<String, String> modules = new LinkedHashMap<>();
        modules.put("main.c", "#include \"actor.h\"\nvoid game_main(void) {}\n");
        modules.put("actor.c", "int actor_x(void) { return 1; }\n");
        modules.put("actor.h", "#include <windows.h>\nint actor_x(void);\n");
        check(has(CCodeAnalyzer.analyze(modules, "gba.h"), "C101", CCodeAnalyzer.Severity.ERROR),
                "Analiza las cabeceras del proyecto además de las unidades C.");

        Map<String, String> duplicateFunctions = new LinkedHashMap<>();
        duplicateFunctions.put("main.c", "void game_main(void) {}\nint score(void) { return 1; }\n");
        duplicateFunctions.put("score.c", "int score(void) { return 2; }\n");
        check(has(CCodeAnalyzer.analyze(duplicateFunctions, "gba.h"), "C209", CCodeAnalyzer.Severity.ERROR),
                "Detecta una definición de función duplicada entre módulos.");

        Map<String, String> balanced = new LinkedHashMap<>();
        balanced.put("main.c", "void game_main(void) { const char *text = \"{ )\"; /* } */ }\n");
        List<CCodeAnalyzer.Diagnostic> clean = CCodeAnalyzer.analyze(balanced, "gba.h");
        check(!has(clean, "C106", CCodeAnalyzer.Severity.ERROR) && !has(clean, "C107", CCodeAnalyzer.Severity.ERROR),
                "No interpreta comentarios ni cadenas como sintaxis activa.");

        Map<String, String> missingEnd = new LinkedHashMap<>();
        missingEnd.put("main.c", "#if 1\nvoid game_main(void) {}\n");
        check(has(CCodeAnalyzer.analyze(missingEnd, "gba.h"), "C105", CCodeAnalyzer.Severity.ERROR),
                "Detecta bloques de preprocesador sin #endif.");
        System.out.println("CCodeAnalyzerHarness: OK — sintaxis, SDK GBA, portabilidad y estilo.");
    }

    private static boolean has(List<CCodeAnalyzer.Diagnostic> diagnostics, String code, CCodeAnalyzer.Severity severity) {
        for (CCodeAnalyzer.Diagnostic diagnostic : diagnostics) {
            if (diagnostic.code.equals(code) && diagnostic.severity == severity) return true;
        }
        return false;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
