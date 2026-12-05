package studio.gba.harness;

import studio.gba.core.CBlockProgram;
import studio.gba.core.CBlockFunctionSignature;
import studio.gba.core.GameProject;
import studio.gba.core.ProjectCodec;
import studio.gba.core.GbaCProjectAssets;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Arrays;

/** Exercises visual C blocks, project persistence, C generation and optional target fixture export. */
public final class CBlockHarness {
    public static void main(String[] args) throws Exception {
        GameProject empty = GameProject.blank("C vacío");
        empty.setCBlocksEnabled(true);
        check(empty.getCFilesForBuild().get("blocks_generated.c").contains("void game_main(void)")
                        && empty.getCFilesForBuild().get("blocks_generated.c").contains("gba_wait_vblank();"),
                "El programa visual vacío debe seguir generando una ROM C válida con ciclo principal.");
        GameProject maximumUnits = GameProject.blank("Unidades C combinadas");
        for (int i = 0; i < 15; i++) {
            String filename = "module" + i + ".c";
            maximumUnits.addCFile(filename);
            maximumUnits.setCFile(filename, "int module_" + i + "(void) { return " + i + "; }\n");
        }
        maximumUnits.setCBlocksEnabled(true);
        check(maximumUnits.getCFilesForBuild().size() == 16,
                "El modo de bloques debe reservar una unidad para C generado y descartar el main.c vacío.");
        maximumUnits.setCFile("main.c", "int user_module(void) { return 7; }\n");
        boolean rejectsTooManyUnits = false;
        try { maximumUnits.getCFilesForBuild(); }
        catch (IllegalArgumentException expected) { rejectsTooManyUnits = true; }
        check(rejectsTooManyUnits, "Los bloques no deben desbordar el límite nativo de 16 archivos C compilados.");

        GameProject project = GameProject.blank("Bloques generales");
        project.getStartScene().setName("Escenario común");
        project.getStartScene().setBackgroundColor("#182848");
        project.addCFile("steps.h");
        project.setCFile("steps.h", "#include <gba.h>\nint block_helper(void);\n"
                + "void block_configured(int amount, uint16_t color, const char *label, void *context, unsigned flags, char key);\n");
        project.addCFile("steps.c");
        project.setCFile("steps.c", "#include \"steps.h\"\nint block_helper(void) { return 1; }\n"
                + "void block_configured(int amount, uint16_t color, const char *label, void *context, unsigned flags, char key) { (void)amount; (void)color; (void)label; (void)context; (void)flags; (void)key; }\n");

        CBlockFunctionSignature signature = CBlockFunctionSignature.parse(
                "block_configured(int amount, uint16_t color, const char *label, void *context, unsigned flags, char key)");
        check(signature != null && signature.getParameters().size() == 6
                        && signature.getParameters().get(2).getName().equals("label")
                        && signature.getParameters().get(2).isTextPointer()
                        && signature.getParameters().get(3).getName().equals("context")
                        && signature.getParameters().get(4).getName().equals("flags")
                        && signature.getParameters().get(4).getType().equals("unsigned")
                        && signature.getParameters().get(5).getName().equals("key"),
                "Las firmas deben exponer tipos y nombres de parámetros para el formulario visual.");
        CBlockFunctionSignature complexSignature = CBlockFunctionSignature.parse(
                "callback(int (*handler)(int, int), const uint8_t cells[8], ...)");
        check(complexSignature != null && complexSignature.getParameters().size() == 3
                        && complexSignature.getParameters().get(0).getName().equals("handler")
                        && complexSignature.getParameters().get(0).suggestedValue().equals("NULL")
                        && complexSignature.getParameters().get(1).getName().equals("cells")
                        && complexSignature.getParameters().get(2).isVariadic(),
                "Las firmas deben mantener parámetros function-pointer, arrays y argumentos variables.");

        CBlockProgram program = project.getCBlockProgram();
        add(program, CBlockProgram.Type.VARIABLE, "score", "0", "", "", "");
        CBlockProgram.Block reusable = add(program, CBlockProgram.Type.FUNCTION, "increment_score", "int", "", "", "");
        reusable.setFunctionParameters(Arrays.asList(new CBlockProgram.FunctionParameter("amount", "int")));
        reusable.getChildren().add(block(CBlockProgram.Type.ADD, "score", "amount", "", "", ""));
        reusable.getChildren().add(block(CBlockProgram.Type.RETURN, "score", "", "", "", ""));
        CBlockProgram.Block startup = add(program, CBlockProgram.Type.ON_START, "", "", "", "", "");
        startup.getChildren().add(block(CBlockProgram.Type.CLEAR, "GBA_RGB(1, 2, 3)", "", "", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.DRAW_SCENE, project.getStartScene().getId(), "", "", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.RECT, "10", "10", "8", "6", "GBA_RGB(31, 0, 0)"));
        CBlockProgram.Block input = add(program, CBlockProgram.Type.ON_BUTTON_PRESSED, "A", "", "", "", "");
        CBlockProgram.Block resultCall = block(CBlockProgram.Type.CALL_RESULT, "score", "increment_score", "1", "", "");
        resultCall.setCallArguments(Arrays.asList("1"));
        input.getChildren().add(resultCall);
        CBlockProgram.Block condition = new CBlockProgram.Block(CBlockProgram.Type.IF_COMPARE);
        condition.setValues("score", ">=", "1", "", "");
        condition.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"score\", score", "", "", ""));
        input.getChildren().add(condition);
        CBlockProgram.Block configuredCall = new CBlockProgram.Block(CBlockProgram.Type.CALL);
        configuredCall.setValues("block_configured", "", "", "", "");
        configuredCall.setCallArguments(Arrays.asList("score + 1", "GBA_RGB(1, 2, 3)", "\"puntos, total\"", "NULL", "7", "'A'"));
        input.getChildren().add(configuredCall);
        add(program, CBlockProgram.Type.TEXT, "50", "50", "Hola, C", "GBA_RGB(31,31,31)", "1");
        add(program, CBlockProgram.Type.REPEAT, "2", "", "", "", "").getChildren()
                .add(new CBlockProgram.Block(CBlockProgram.Type.CALL));
        program.getBlocks().get(program.getBlocks().size() - 1).getChildren().get(0)
                .setValues("block_helper", "", "", "", "");

        project.setCBlocksEnabled(true);
        String generated = project.getCFilesForBuild().get("blocks_generated.c");
        check(generated.contains("#include \"steps.h\"") && generated.contains("void game_main(void)")
                        && generated.contains("for (int gba_block_i") && generated.contains("!(previous_keys & GBA_KEY_A)")
                        && generated.contains("if (score >= 1)") && generated.contains("gba_debug_value(\"score\", score);")
                        && generated.contains("int increment_score(int amount) {")
                        && generated.contains("score = increment_score(1);")
                        && generated.contains("return score;")
                        && generated.contains("block_configured(score + 1, GBA_RGB(1, 2, 3), \"puntos, total\", NULL, 7, 'A');")
                        && generated.contains("block_helper();")
                        && generated.contains("gba_text(50, 50, \"Hola, C\""),
                "Los bloques deben generar un programa C completo con control, variables, repetición, dibujo y llamadas interproyecto.");

        ProjectCodec codec = new ProjectCodec();
        GameProject restored = codec.decode(codec.encode(project));
        CBlockProgram.Block restoredCall = restored.getCBlockProgram().find(configuredCall.getId());
        CBlockProgram.Block restoredFunction = restored.getCBlockProgram().find(reusable.getId());
        check(restored.isCBlocksEnabled() && restored.getCBlockProgram().getBlocks().size() == 6
                        && restoredCall != null && restoredCall.getCallArguments().equals(configuredCall.getCallArguments())
                        && restoredFunction != null && restoredFunction.getFunctionParameters().size() == 1
                        && restoredFunction.getFunctionParameters().get(0).getName().equals("amount")
                        && restored.getCFilesForBuild().get("blocks_generated.c").equals(generated),
                "El modo visual, los bloques anidados, los recursos y sus expresiones deben conservarse al reabrir el proyecto.");
        check(restored.getCFiles().containsKey("steps.h") && restored.getCFiles().containsKey("steps.c"),
                "Los módulos C se conservan como parte del mismo proyecto interoperable.");

        GameProject legacy = GameProject.blank("Bloques previos");
        CBlockProgram.Block legacyCall = add(legacy.getCBlockProgram(), CBlockProgram.Type.CALL,
                "legacy_action", "',', GBA_RGB(1, 2, 3)", "", "", "");
        legacy.setCBlocksEnabled(true);
        String legacyJson = codec.encode(legacy).replace("\"formatVersion\":19", "\"formatVersion\":18")
                .replace(",\"arguments\":[]", "").replace(",\"functionParameters\":[]", "");
        GameProject restoredLegacy = codec.decode(legacyJson);
        CBlockProgram.Block restoredLegacyCall = restoredLegacy.getCBlockProgram().find(legacyCall.getId());
        check(restoredLegacyCall != null && restoredLegacyCall.getCallArguments().isEmpty()
                        && restoredLegacy.getCFilesForBuild().get("blocks_generated.c")
                        .contains("legacy_action(',', GBA_RGB(1, 2, 3));"),
                "Los proyectos v18 deben conservar las llamadas C con argumentos almacenados como texto.");

        CBlockProgram.Block variable = new CBlockProgram.Block(CBlockProgram.Type.VARIABLE);
        variable.setValues("score; bad", "0", "", "", "");
        project.getCBlockProgram().clear(); project.getCBlockProgram().getBlocks().add(variable);
        boolean rejectsStatements = false;
        try { project.getCFilesForBuild(); }
        catch (IllegalArgumentException expected) { rejectsStatements = true; }
        check(rejectsStatements, "Un campo visual no debe aceptar sentencias o inyección de código arbitraria.");

        if (args.length == 1) {
            Path output = Path.of(args[0]);
            Files.createDirectories(output);
            project.getCBlockProgram().clear();
            add(program, CBlockProgram.Type.VARIABLE, "score", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "selected", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "clicked", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "sound_enabled", "0", "", "", "");
            CBlockProgram.Block increment = add(program, CBlockProgram.Type.FUNCTION, "increment_score", "int", "", "", "");
            increment.setFunctionParameters(Arrays.asList(new CBlockProgram.FunctionParameter("amount", "int")));
            increment.getChildren().add(block(CBlockProgram.Type.ADD, "score", "amount", "", "", ""));
            increment.getChildren().add(block(CBlockProgram.Type.RETURN, "score", "", "", "", ""));
            CBlockProgram.Block start = add(program, CBlockProgram.Type.ON_START, "", "", "", "", "");
            start.getChildren().add(block(CBlockProgram.Type.CLEAR, "GBA_RGB(1, 2, 3)", "", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.DRAW_SCENE, project.getStartScene().getId(), "", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.RECT, "10", "10", "8", "6", "GBA_RGB(31, 0, 0)"));
            CBlockProgram.Block window = block(CBlockProgram.Type.CALL, "gba_ui_window", "128, 4, 100, 80, \"TOOLS\"", "", "", "");
            window.setCallArguments(Arrays.asList("128", "4", "100", "80", "\"TOOLS\"")); start.getChildren().add(window);
            CBlockProgram.Block button = add(program, CBlockProgram.Type.ON_BUTTON_PRESSED, "A", "", "", "", "");
            CBlockProgram.Block result = block(CBlockProgram.Type.CALL_RESULT, "score", "increment_score", "1", "", "");
            result.setCallArguments(Arrays.asList("1")); button.getChildren().add(result);
            button.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"score\", score", "", "", ""));
            add(program, CBlockProgram.Type.CALL, "gba_ui_begin_frame", "", "", "", "");
            CBlockProgram.Block navigate = block(CBlockProgram.Type.CALL_RESULT, "selected", "gba_ui_navigate", "selected, 3", "", "");
            navigate.setCallArguments(Arrays.asList("selected", "3")); program.getBlocks().add(navigate);
            CBlockProgram.Block buttonUi = block(CBlockProgram.Type.CALL_RESULT, "clicked", "gba_ui_button", "132, 24, 72, 16, \"TEST\", 1", "", "");
            buttonUi.setCallArguments(Arrays.asList("132", "24", "72", "16", "\"TEST\"", "1")); program.getBlocks().add(buttonUi);
            CBlockProgram.Block checkboxUi = block(CBlockProgram.Type.CALL_RESULT, "sound_enabled", "gba_ui_checkbox", "132, 48, \"SOUND\", sound_enabled, 1", "", "");
            checkboxUi.setCallArguments(Arrays.asList("132", "48", "\"SOUND\"", "sound_enabled", "1")); program.getBlocks().add(checkboxUi);
            CBlockProgram.Block progressUi = block(CBlockProgram.Type.CALL, "gba_ui_progress_bar", "132, 68, 72, 10, 50, 100", "", "", "");
            progressUi.setCallArguments(Arrays.asList("132", "68", "72", "10", "50", "100")); program.getBlocks().add(progressUi);
            add(program, CBlockProgram.Type.CALL, "gba_debug_value", "\"clicked\", clicked", "", "", "");
            add(program, CBlockProgram.Type.CALL, "gba_debug_value", "\"selection\", selected", "", "", "");
            add(program, CBlockProgram.Type.CALL, "gba_debug_value", "\"sound\", sound_enabled", "", "", "");
            project.setCBlocksEnabled(true);
            Map<String, String> files = project.getCFilesForBuild();
            Files.writeString(output.resolve("blocks_generated.c"), files.get("blocks_generated.c"), StandardCharsets.UTF_8);
            Files.writeString(output.resolve("steps.h"), project.getCFile("steps.h"), StandardCharsets.UTF_8);
            Files.writeString(output.resolve("steps.c"), project.getCFile("steps.c"), StandardCharsets.UTF_8);
            GbaCProjectAssets.Export assets = GbaCProjectAssets.generate(project);
            Files.writeString(output.resolve("gba_project_assets.h"), assets.header, StandardCharsets.UTF_8);
            Files.writeString(output.resolve("gba_project_assets.c"), assets.source, StandardCharsets.UTF_8);
        }
        System.out.println("CBlockHarness: OK — guardado de bloques, C ARM7TDMI, límites e interoperabilidad.");
    }

    private static CBlockProgram.Block add(CBlockProgram program, CBlockProgram.Type type,
                                           String a, String b, String c, String d, String e) {
        CBlockProgram.Block block = block(type, a, b, c, d, e);
        program.getBlocks().add(block);
        return block;
    }
    private static CBlockProgram.Block block(CBlockProgram.Type type, String a, String b, String c, String d, String e) {
        CBlockProgram.Block block = new CBlockProgram.Block(type);
        block.setValues(a, b, c, d, e);
        return block;
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
