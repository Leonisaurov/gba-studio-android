package studio.gba.harness;

import studio.gba.core.CBlockProgram;
import studio.gba.core.GameProject;
import studio.gba.core.ProjectCodec;
import studio.gba.core.GbaCProjectAssets;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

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
        project.setCFile("steps.h", "int block_helper(void);\n");
        project.addCFile("steps.c");
        project.setCFile("steps.c", "#include \"steps.h\"\nint block_helper(void) { return 1; }\n");

        CBlockProgram program = project.getCBlockProgram();
        add(program, CBlockProgram.Type.VARIABLE, "score", "0", "", "", "");
        CBlockProgram.Block startup = add(program, CBlockProgram.Type.ON_START, "", "", "", "", "");
        startup.getChildren().add(block(CBlockProgram.Type.CLEAR, "GBA_RGB(1, 2, 3)", "", "", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.DRAW_SCENE, project.getStartScene().getId(), "", "", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.RECT, "10", "10", "8", "6", "GBA_RGB(31, 0, 0)"));
        CBlockProgram.Block input = add(program, CBlockProgram.Type.ON_BUTTON_PRESSED, "A", "", "", "", "");
        input.getChildren().add(new CBlockProgram.Block(CBlockProgram.Type.ADD));
        input.getChildren().get(0).setValues("score", "1", "", "", "");
        CBlockProgram.Block condition = new CBlockProgram.Block(CBlockProgram.Type.IF_COMPARE);
        condition.setValues("score", ">=", "1", "", "");
        condition.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"score\", score", "", "", ""));
        input.getChildren().add(condition);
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
                        && generated.contains("block_helper();")
                        && generated.contains("gba_text(50, 50, \"Hola, C\""),
                "Los bloques deben generar un programa C completo con control, variables, repetición, dibujo y llamadas interproyecto.");

        ProjectCodec codec = new ProjectCodec();
        GameProject restored = codec.decode(codec.encode(project));
        check(restored.isCBlocksEnabled() && restored.getCBlockProgram().getBlocks().size() == 5
                        && restored.getCFilesForBuild().get("blocks_generated.c").equals(generated),
                "El modo visual, los bloques anidados, los recursos y sus expresiones deben conservarse al reabrir el proyecto.");
        check(restored.getCFiles().containsKey("steps.h") && restored.getCFiles().containsKey("steps.c"),
                "Los módulos C se conservan como parte del mismo proyecto interoperable.");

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
            CBlockProgram.Block start = add(program, CBlockProgram.Type.ON_START, "", "", "", "", "");
            start.getChildren().add(block(CBlockProgram.Type.CLEAR, "GBA_RGB(1, 2, 3)", "", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.DRAW_SCENE, project.getStartScene().getId(), "", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.RECT, "10", "10", "8", "6", "GBA_RGB(31, 0, 0)"));
            CBlockProgram.Block button = add(program, CBlockProgram.Type.ON_BUTTON_PRESSED, "A", "", "", "", "");
            button.getChildren().add(new CBlockProgram.Block(CBlockProgram.Type.ADD));
            button.getChildren().get(0).setValues("score", "1", "", "", "");
            CBlockProgram.Block compare = new CBlockProgram.Block(CBlockProgram.Type.IF_COMPARE);
            compare.setValues("score", ">=", "1", "", "");
            compare.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"score\", score", "", "", ""));
            button.getChildren().add(compare);
            add(program, CBlockProgram.Type.TEXT, "50", "50", "Hola, C", "GBA_RGB(31,31,31)", "1");
            CBlockProgram.Block repeat = add(program, CBlockProgram.Type.REPEAT, "2", "", "", "", "");
            repeat.getChildren().add(new CBlockProgram.Block(CBlockProgram.Type.CALL));
            repeat.getChildren().get(0).setValues("block_helper", "", "", "", "");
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
