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
        project.setCFile("steps.h", "#include <gba.h>\n#include <stdlib.h>\nint block_helper(void);\nint block_heap_test(void);\nint block_fs_test(void);\nint block_task_test(void);\nint block_window_test(void);\n"
                + "void block_configured(int amount, uint16_t color, const char *label, void *context, unsigned flags, char key);\n");
        project.addCFile("steps.c");
        project.setCFile("steps.c", "#include \"steps.h\"\n#include <string.h>\nint block_helper(void) { return 1; }\n"
                + "int block_heap_test(void) { size_t initial = gba_heap_free(); unsigned char *a = (unsigned char*)malloc(128); unsigned char *b = (unsigned char*)malloc(128); unsigned char *c = (unsigned char*)malloc(128); unsigned char *grown; unsigned char *zero; unsigned char *aligned; unsigned i; if (!a || !b || !c || gba_heap_free() >= initial) return 0; for (i = 0; i < 128; ++i) a[i] = (unsigned char)(i ^ 0x5a); free(b); free(c); if (gba_heap_largest_free() < 256) { free(a); return 0; } grown = (unsigned char*)realloc(a, 256); if (!grown) { free(a); return 0; } for (i = 0; i < 128; ++i) if (grown[i] != (unsigned char)(i ^ 0x5a)) { free(grown); return 0; } zero = (unsigned char*)calloc(32, 2); if (!zero) { free(grown); return 0; } for (i = 0; i < 64; ++i) if (zero[i]) { free(grown); free(zero); return 0; } free(grown); free(zero); if (gba_heap_free() != initial || gba_heap_largest_free() != initial) return 0; aligned = (unsigned char*)malloc(1); if (!aligned || ((uintptr_t)aligned & 7u)) { if (aligned) free(aligned); return 0; } free(aligned); if (gba_heap_free() != initial) return 0; a = (unsigned char*)malloc(48); if (!a || realloc(a, 0) != 0) return 0; a = (unsigned char*)malloc(64); b = (unsigned char*)malloc(64); if (!a || !b) { if (a) free(a); if (b) free(b); return 0; } for (i = 0; i < 64; ++i) a[i] = (unsigned char)(0xa5u ^ i); grown = (unsigned char*)realloc(a, 128); if (!grown) { free(a); free(b); return 0; } if (grown == a) { free(grown); free(b); return 0; } for (i = 0; i < 64; ++i) if (grown[i] != (unsigned char)(0xa5u ^ i)) { free(grown); free(b); return 0; } free(grown); free(b); return gba_heap_free() == initial; }\n"
                + "int block_fs_test(void) {\n"
                + "    const char value[] = \"theme=retro\"; char data[32], root[32], system[32]; size_t size = 0, needed = 0; int state;\n"
                + "    if (!gba_fs_mount(0)) return 0; state = gba_fs_exists(\"/system/settings.txt\") ? 2 : 1;\n"
                + "    if (state == 1) {\n"
                + "        if (!gba_fs_write(\"/system/settings.txt\", value, sizeof(value) - 1u)) return 0;\n"
                + "        if (!gba_fs_write(\"/systems/decoy\", 0, 0) || !gba_fs_list(\"/system\", system, sizeof(system), &needed) || strcmp(system, \"settings.txt\") != 0 || !gba_fs_delete(\"/systems/decoy\")) return 0;\n"
                + "        if (!gba_fs_write(\"/tmp/empty\", 0, 0) || !gba_fs_exists(\"/tmp/empty\") || gba_fs_size(\"/tmp/empty\") != 0 || !gba_fs_read(\"/tmp/empty\", 0, 0, &size) || size != 0 || !gba_fs_delete(\"/tmp/empty\") || gba_fs_exists(\"/tmp/empty\")) return 0;\n"
                + "        if (gba_fs_write(\"/../escape\", value, sizeof(value) - 1u)) return 0;\n"
                + "    }\n"
                + "    if (!gba_fs_read(\"/system/settings.txt\", data, sizeof(data), &size) || size != sizeof(value) - 1u || memcmp(data, value, size)) return 0;\n"
                + "    if (gba_fs_read(\"/system/settings.txt\", data, 1, &needed) || needed != sizeof(value) - 1u) return 0;\n"
                + "    if (gba_fs_list(\"/\", root, 1, &needed) || needed != 7u) return 0;\n"
                + "    if (!gba_fs_list(\"/\", root, sizeof(root), &needed) || strcmp(root, \"system/\") != 0) return 0;\n"
                + "    if (!gba_fs_list(\"/system/\", system, sizeof(system), &needed) || strcmp(system, \"settings.txt\") != 0) return 0;\n"
                + "    if (gba_fs_file_count() != 1u) return 0; gba_fs_unmount();\n"
                + "    if (gba_fs_exists(\"/system/settings.txt\") || !gba_fs_mount(0)) return 0; return state;\n"
                + "}\n"
                + "static unsigned task_primary_ticks, task_child_ticks, task_parent_ticks; static int task_child_id;\n"
                + "static bool task_primary(void* context) { (void)context; ++task_primary_ticks; return task_primary_ticks < 3u; }\n"
                + "static bool task_child(void* context) { (void)context; ++task_child_ticks; return false; }\n"
                + "static bool task_parent(void* context) { (void)context; if (!task_parent_ticks++) task_child_id = gba_task_spawn(task_child, 0); return false; }\n"
                + "int block_task_test(void) { int id; task_primary_ticks = task_child_ticks = task_parent_ticks = 0; task_child_id = -1; id = gba_task_spawn(task_primary, 0); if (id < 0 || gba_task_state(id) != GBA_TASK_RUNNING) return 0; gba_tasks_update(); if (task_primary_ticks != 1u || !gba_task_pause((unsigned)id)) return 0; gba_tasks_update(); if (task_primary_ticks != 1u || gba_task_state(id) != GBA_TASK_PAUSED || !gba_task_resume((unsigned)id)) return 0; gba_tasks_update(); if (task_primary_ticks != 2u) return 0; gba_tasks_update(); if (task_primary_ticks != 3u || gba_task_state(id) != GBA_TASK_FINISHED || !gba_task_destroy((unsigned)id)) return 0; id = gba_task_spawn(task_parent, 0); if (id < 0) return 0; gba_tasks_update(); if (task_child_id < 0 || task_child_ticks || gba_task_state((unsigned)task_child_id) != GBA_TASK_RUNNING) return 0; gba_tasks_update(); if (task_child_ticks != 1u || gba_task_state((unsigned)task_child_id) != GBA_TASK_FINISHED) return 0; if (!gba_task_destroy((unsigned)id) || !gba_task_destroy((unsigned)task_child_id)) return 0; return gba_task_state((unsigned)id) == -1; }\n"
                + "struct WindowProbe { uint16_t color; int draws, focused, order; }; static int window_probe_sequence;\n"
                + "static void window_probe_draw(int id, int x, int y, int width, int height, bool focused, void* context) { struct WindowProbe* probe = (struct WindowProbe*)context; (void)id; ++probe->draws; probe->focused = focused ? 1 : 0; probe->order = ++window_probe_sequence; gba_rect(x, y, width, height, probe->color); }\n"
                + "int block_window_test(void) { struct WindowProbe a = {31u,0,0,0}, b = {992u,0,0,0}, c = {31744u,0,0,0}, d = {123u,0,0,0}; volatile uint16_t* vram = (volatile uint16_t*)0x06000000u; int ia=-1, ib=-1, ic=-1, id=-1, replacement=-1, x,y,w,h, ok=0; window_probe_sequence=0; if (gba_window_count()) return 0; ia=gba_window_open(\"FILES\",10,10,100,80,window_probe_draw,&a); ib=gba_window_open(\"EDITOR\",40,20,100,80,window_probe_draw,&b); ic=gba_window_open(\"STATUS\",0,0,80,50,window_probe_draw,&c); id=gba_window_open(\"FOURTH\",120,40,50,40,window_probe_draw,&d); if (ia<0 || ib<0 || ic<0 || id<0 || gba_window_count()!=4u || gba_window_visible_count()!=4u || gba_window_open(\"OVERFLOW\",0,0,50,40,window_probe_draw,&d)!=-1) goto done; if (!gba_window_close(id)) goto done; id=-1; if (gba_window_count()!=3u || gba_window_focused()!=ic || !gba_window_cycle_focus(-1) || gba_window_focused()!=ib) goto done; if (!gba_window_focus(ic) || gba_window_focused()!=ic) goto done; window_probe_sequence=0; a.draws=b.draws=c.draws=0; gba_window_render(GBA_RGB(1,2,3)); if (a.draws!=1 || b.draws!=1 || c.draws!=1 || a.order>=b.order || b.order>=c.order || a.focused || b.focused || !c.focused || vram[40u*GBA_WIDTH+50u]!=c.color) goto done; if (!gba_window_cycle_focus(-1) || gba_window_focused()!=ib) goto done; gba_window_render(GBA_RGB(1,2,3)); if (!b.focused || vram[40u*GBA_WIDTH+50u]!=b.color) goto done; if (!gba_window_set_minimized(ib,true) || gba_window_is_minimized(ib)!=1 || gba_window_visible_count()!=2u || gba_window_focused()!=ic) goto done; gba_window_render(GBA_RGB(1,2,3)); if (vram[70u*GBA_WIDTH+100u]!=a.color) goto done; if (!gba_window_set_minimized(ib,false) || gba_window_focused()!=ib || !gba_window_move(ib,10,10) || !gba_window_resize(ib,150,100) || !gba_window_get_bounds(ib,&x,&y,&w,&h) || x!=50 || y!=30 || w!=150 || h!=100) goto done; gba_window_render(GBA_RGB(1,2,3)); if (vram[70u*GBA_WIDTH+100u]!=b.color) goto done; if (!gba_window_move(ib,10000,10000) || !gba_window_get_bounds(ib,&x,&y,&w,&h) || x!=90 || y!=60 || !gba_window_resize(ib,300,200) || !gba_window_get_bounds(ib,&x,&y,&w,&h) || x!=0 || y!=0 || w!=GBA_WIDTH || h!=GBA_HEIGHT || gba_window_resize(ib,20,20)) goto done; if (!gba_window_close(ib) || gba_window_close(ib) || gba_window_focus(ib) || gba_window_is_minimized(ib)!=-1) goto done; replacement=gba_window_open(\"NEW\",20,20,80,40,0,0); if (replacement<=0 || replacement==ib || gba_window_focus(ib) || !gba_window_close(replacement)) goto done; replacement=-1; if (!gba_window_close(ia) || !gba_window_close(ic) || gba_window_count()!=0u || gba_window_visible_count()!=0u || gba_window_focused()!=-1 || gba_window_cycle_focus(1)) goto done; ia=ib=ic=-1; ok=1; done: if (id>0) gba_window_close(id); if (replacement>0) gba_window_close(replacement); if (ib>0) gba_window_close(ib); if (ia>0) gba_window_close(ia); if (ic>0) gba_window_close(ic); return ok; }\n"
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
        startup.getChildren().add(block(CBlockProgram.Type.ARRAY, "values", "4", "", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.ARRAY_SET, "values", "2", "5", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.ARRAY_GET, "score", "values", "2", "", ""));
        CBlockProgram.Block vector = block(CBlockProgram.Type.STRUCT, "Vector", "", "", "", "");
        vector.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int", "x", "", "", ""));
        vector.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int16_t", "y", "", "", ""));
        startup.getChildren().add(vector);
        startup.getChildren().add(block(CBlockProgram.Type.STRUCT_VARIABLE, "position", "Vector", "", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.STRUCT_SET, "position", "x", "12", "", ""));
        startup.getChildren().add(block(CBlockProgram.Type.STRUCT_GET, "score", "position", "x", "", ""));
        CBlockProgram.Block forLoop = block(CBlockProgram.Type.FOR, "index", "0", "3", "1", "");
        forLoop.getChildren().add(block(CBlockProgram.Type.ADD, "score", "index", "", "", ""));
        startup.getChildren().add(forLoop);

        project.setCBlocksEnabled(true);
        String generated = project.getCFilesForBuild().get("blocks_generated.c");
        check(generated.contains("#include \"steps.h\"") && generated.contains("#include <stdlib.h>") && generated.contains("gba_tasks_update();") && generated.contains("void game_main(void)")
                        && generated.contains("for (int gba_block_i") && generated.contains("!(previous_keys & GBA_KEY_A)")
                        && generated.contains("if (score >= 1)") && generated.contains("gba_debug_value(\"score\", score);")
                        && generated.contains("int increment_score(int amount) {")
                        && generated.contains("score = increment_score(1);")
                        && generated.contains("return score;")
                        && generated.contains("block_configured(score + 1, GBA_RGB(1, 2, 3), \"puntos, total\", NULL, 7, 'A');")
                        && generated.contains("block_helper();")
                        && generated.contains("static int values[4];")
                        && generated.contains("values[gba_array_index_")
                        && generated.contains("struct Vector {")
                        && generated.contains("int16_t y;")
                        && generated.contains("static struct Vector position;")
                        && generated.contains("position.x = 12;")
                        && generated.contains("score = (int)position.x;")
                        && generated.contains("for (int index = 0, gba_for_step_")
                        && generated.contains("index < gba_for_limit_")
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

        GameProject records = GameProject.blank("Colección de registros");
        CBlockProgram.Block entityType = block(CBlockProgram.Type.STRUCT, "Entity", "", "", "", "");
        entityType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int16_t", "x", "", "", ""));
        entityType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "uint8_t", "kind", "", "", ""));
        records.getCBlockProgram().getBlocks().add(entityType);
        records.getCBlockProgram().getBlocks().add(block(CBlockProgram.Type.STRUCT_ARRAY, "entities", "Entity", "8", "", ""));
        records.getCBlockProgram().getBlocks().add(block(CBlockProgram.Type.VARIABLE, "entity_x", "0", "", "", ""));
        CBlockProgram.Block recordStart = block(CBlockProgram.Type.ON_START, "", "", "", "", "");
        recordStart.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_SET, "entities", "3", "x", "24", ""));
        recordStart.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_SET, "entities", "3", "kind", "2", ""));
        recordStart.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_GET, "entity_x", "entities", "3", "x", ""));
        recordStart.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_GET, "entity_x", "entities", "99", "x", ""));
        records.getCBlockProgram().getBlocks().add(recordStart);
        records.setCBlocksEnabled(true);
        String recordC = records.getCFilesForBuild().get("blocks_generated.c");
        check(recordC.contains("static struct Entity entities[8];")
                        && recordC.contains("entities[gba_struct_index_")
                        && recordC.contains("< 8) entities[gba_struct_index_")
                        && recordC.contains("entity_x = 0; if (gba_struct_index_")
                        && recordC.contains("< 8) entity_x = (int)entities[gba_struct_index_")
                        && codec.decode(codec.encode(records)).getCFilesForBuild().get("blocks_generated.c").equals(recordC),
                "Las colecciones de structs generan C con límites seguros y sobreviven a guardar y abrir el formato v22.");
        GameProject oversizedRecords = GameProject.blank("Registros fuera de memoria");
        CBlockProgram.Block wideType = block(CBlockProgram.Type.STRUCT, "WideRecord", "", "", "", "");
        for (int i = 0; i < 8; i++) wideType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int", "field_" + i, "", "", ""));
        oversizedRecords.getCBlockProgram().getBlocks().add(wideType);
        oversizedRecords.getCBlockProgram().getBlocks().add(block(CBlockProgram.Type.STRUCT_ARRAY, "wide_records", "WideRecord", "1025", "", ""));
        oversizedRecords.setCBlocksEnabled(true);
        boolean rejectsExcessiveRecordMemory = false;
        try { oversizedRecords.getCFilesForBuild(); }
        catch (IllegalArgumentException expected) { rejectsExcessiveRecordMemory = true; }
        check(rejectsExcessiveRecordMemory, "Los arrays de registros deben respetar el presupuesto de 32 KiB antes de generar C.");

        GameProject arrayVersion21 = GameProject.blank("Array v21");
        arrayVersion21.getCBlockProgram().getBlocks().add(block(CBlockProgram.Type.ARRAY, "inventory", "8", "", "", ""));
        CBlockProgram.Block oldStruct = block(CBlockProgram.Type.STRUCT, "Position", "", "", "", "");
        oldStruct.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int", "x", "", "", ""));
        arrayVersion21.getCBlockProgram().getBlocks().add(oldStruct);
        arrayVersion21.setCBlocksEnabled(true);
        GameProject restoredV21Types = codec.decode(codec.encode(arrayVersion21).replace("\"formatVersion\":22", "\"formatVersion\":21"));
        String restoredV21C = restoredV21Types.getCFilesForBuild().get("blocks_generated.c");
        check(restoredV21C.contains("static int inventory[8];") && restoredV21C.contains("struct Position {"),
                "Los proyectos v21 con arrays enteros y estructuras deben seguir abriendo al añadir colecciones en v22.");
        GameProject duplicateFields = GameProject.blank("Campo repetido");
        CBlockProgram.Block duplicateType = block(CBlockProgram.Type.STRUCT, "Item", "", "", "", "");
        duplicateType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int", "value", "", "", ""));
        duplicateType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "uint8_t", "value", "", "", ""));
        duplicateFields.getCBlockProgram().getBlocks().add(duplicateType);
        duplicateFields.setCBlocksEnabled(true);
        boolean rejectsDuplicateFields = false;
        try { duplicateFields.getCFilesForBuild(); }
        catch (IllegalArgumentException expected) { rejectsDuplicateFields = true; }
        check(rejectsDuplicateFields, "Una estructura visual debe rechazar campos repetidos antes de generar C.");

        GameProject legacy = GameProject.blank("Bloques previos");
        CBlockProgram.Block legacyCall = add(legacy.getCBlockProgram(), CBlockProgram.Type.CALL,
                "legacy_action", "',', GBA_RGB(1, 2, 3)", "", "", "");
        legacy.setCBlocksEnabled(true);
        GameProject restoredV19 = codec.decode(codec.encode(legacy).replace("\"formatVersion\":22", "\"formatVersion\":19"));
        check(restoredV19.isCBlocksEnabled()
                        && restoredV19.getCFilesForBuild().get("blocks_generated.c").contains("legacy_action(',', GBA_RGB(1, 2, 3));"),
                "Los proyectos v19 deben seguir abriendo al añadir nuevos tipos de bloques visuales.");
        String legacyJson = codec.encode(legacy).replace("\"formatVersion\":22", "\"formatVersion\":18")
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
            add(program, CBlockProgram.Type.VARIABLE, "heap_ok", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "fs_state", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "task_ok", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "window_ok", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_initial", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_value", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_length", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_sum", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_down", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_invalid", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "array_ok", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "struct_health", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "struct_lives", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "entity_health", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "entity_lives", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "entity_invalid", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "entity_negative", "0", "", "", "");
            add(program, CBlockProgram.Type.VARIABLE, "struct_ok", "0", "", "", "");
            add(program, CBlockProgram.Type.ARRAY, "samples", "4", "", "", "");
            CBlockProgram.Block stateType = add(program, CBlockProgram.Type.STRUCT, "PlayerState", "", "", "", "");
            stateType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "int16_t", "health", "", "", ""));
            stateType.getChildren().add(block(CBlockProgram.Type.STRUCT_FIELD, "uint8_t", "lives", "", "", ""));
            add(program, CBlockProgram.Type.STRUCT_ARRAY, "actors", "PlayerState", "4", "", "");
            CBlockProgram.Block increment = add(program, CBlockProgram.Type.FUNCTION, "increment_score", "int", "", "", "");
            increment.setFunctionParameters(Arrays.asList(new CBlockProgram.FunctionParameter("amount", "int")));
            increment.getChildren().add(block(CBlockProgram.Type.ADD, "score", "amount", "", "", ""));
            increment.getChildren().add(block(CBlockProgram.Type.RETURN, "score", "", "", "", ""));
            CBlockProgram.Block start = add(program, CBlockProgram.Type.ON_START, "", "", "", "", "");
            CBlockProgram.Block windowTest = block(CBlockProgram.Type.CALL_RESULT, "window_ok", "block_window_test", "", "", "");
            windowTest.setCallArguments(java.util.Collections.emptyList()); start.getChildren().add(windowTest);
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_VARIABLE, "player_state", "PlayerState", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_SET, "player_state", "health", "80", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_SET, "player_state", "lives", "3", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_GET, "struct_health", "player_state", "health", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_GET, "struct_lives", "player_state", "lives", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_SET, "actors", "2", "health", "66", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_SET, "actors", "2", "lives", "2", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_SET, "actors", "99", "health", "1", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_SET, "actors", "-1", "lives", "1", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_GET, "entity_health", "actors", "2", "health", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_GET, "entity_lives", "actors", "2", "lives", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_GET, "entity_invalid", "actors", "99", "health", ""));
            start.getChildren().add(block(CBlockProgram.Type.STRUCT_ARRAY_GET, "entity_negative", "actors", "-1", "health", ""));
            CBlockProgram.Block healthCondition = block(CBlockProgram.Type.IF_COMPARE, "struct_health", "==", "80", "", "");
            CBlockProgram.Block livesCondition = block(CBlockProgram.Type.IF_COMPARE, "struct_lives", "==", "3", "", "");
            CBlockProgram.Block entityHealthCondition = block(CBlockProgram.Type.IF_COMPARE, "entity_health", "==", "66", "", "");
            CBlockProgram.Block entityLivesCondition = block(CBlockProgram.Type.IF_COMPARE, "entity_lives", "==", "2", "", "");
            CBlockProgram.Block entityBoundsCondition = block(CBlockProgram.Type.IF_COMPARE, "entity_invalid", "==", "0", "", "");
            CBlockProgram.Block negativeBoundsCondition = block(CBlockProgram.Type.IF_COMPARE, "entity_negative", "==", "0", "", "");
            negativeBoundsCondition.getChildren().add(block(CBlockProgram.Type.SET, "struct_ok", "1", "", "", ""));
            entityBoundsCondition.getChildren().add(negativeBoundsCondition);
            entityLivesCondition.getChildren().add(entityBoundsCondition);
            entityHealthCondition.getChildren().add(entityLivesCondition);
            livesCondition.getChildren().add(entityHealthCondition);
            healthCondition.getChildren().add(livesCondition); start.getChildren().add(healthCondition);
            start.getChildren().add(block(CBlockProgram.Type.ARRAY_SET, "samples", "1", "42", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.ARRAY_GET, "array_initial", "samples", "1", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.ARRAY_LENGTH, "array_length", "samples", "", "", ""));
            CBlockProgram.Block ascending = block(CBlockProgram.Type.FOR, "index", "0", "4", "1", "");
            ascending.getChildren().add(block(CBlockProgram.Type.ARRAY_SET, "samples", "index", "index * 2", "", ""));
            ascending.getChildren().add(block(CBlockProgram.Type.ARRAY_GET, "array_value", "samples", "index", "", ""));
            ascending.getChildren().add(block(CBlockProgram.Type.ADD, "array_sum", "array_value", "", "", ""));
            start.getChildren().add(ascending);
            start.getChildren().add(block(CBlockProgram.Type.ARRAY_GET, "array_invalid", "samples", "99", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.ARRAY_SET, "samples", "99", "123", "", ""));
            CBlockProgram.Block descending = block(CBlockProgram.Type.FOR, "reverse_index", "3", "-1", "-1", "");
            descending.getChildren().add(block(CBlockProgram.Type.ADD, "array_down", "reverse_index", "", "", ""));
            start.getChildren().add(descending);
            start.getChildren().add(block(CBlockProgram.Type.ARRAY_GET, "array_value", "samples", "3", "", ""));
            CBlockProgram.Block arrayConditions = block(CBlockProgram.Type.IF_COMPARE, "array_initial", "==", "42", "", "");
            CBlockProgram.Block arrayLengthCondition = block(CBlockProgram.Type.IF_COMPARE, "array_length", "==", "4", "", "");
            CBlockProgram.Block arraySumCondition = block(CBlockProgram.Type.IF_COMPARE, "array_sum", "==", "12", "", "");
            CBlockProgram.Block arrayDownCondition = block(CBlockProgram.Type.IF_COMPARE, "array_down", "==", "6", "", "");
            CBlockProgram.Block arrayBoundsCondition = block(CBlockProgram.Type.IF_COMPARE, "array_invalid", "==", "0", "", "");
            CBlockProgram.Block arrayValueCondition = block(CBlockProgram.Type.IF_COMPARE, "array_value", "==", "6", "", "");
            arrayValueCondition.getChildren().add(block(CBlockProgram.Type.SET, "array_ok", "1", "", "", ""));
            arrayBoundsCondition.getChildren().add(arrayValueCondition);
            arrayDownCondition.getChildren().add(arrayBoundsCondition);
            arraySumCondition.getChildren().add(arrayDownCondition);
            arrayLengthCondition.getChildren().add(arraySumCondition);
            arrayConditions.getChildren().add(arrayLengthCondition);
            start.getChildren().add(arrayConditions);
            start.getChildren().add(block(CBlockProgram.Type.CLEAR, "GBA_RGB(1, 2, 3)", "", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.DRAW_SCENE, project.getStartScene().getId(), "", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.RECT, "10", "10", "8", "6", "GBA_RGB(31, 0, 0)"));
            CBlockProgram.Block window = block(CBlockProgram.Type.CALL, "gba_ui_window", "128, 4, 100, 80, \"TOOLS\"", "", "", "");
            window.setCallArguments(Arrays.asList("128", "4", "100", "80", "\"TOOLS\"")); start.getChildren().add(window);
            CBlockProgram.Block heapTest = block(CBlockProgram.Type.CALL_RESULT, "heap_ok", "block_heap_test", "", "", "");
            heapTest.setCallArguments(java.util.Collections.emptyList()); start.getChildren().add(heapTest);
            CBlockProgram.Block fileTest = block(CBlockProgram.Type.CALL_RESULT, "fs_state", "block_fs_test", "", "", "");
            fileTest.setCallArguments(java.util.Collections.emptyList()); start.getChildren().add(fileTest);
            CBlockProgram.Block taskTest = block(CBlockProgram.Type.CALL_RESULT, "task_ok", "block_task_test", "", "", "");
            taskTest.setCallArguments(java.util.Collections.emptyList()); start.getChildren().add(taskTest);
            start.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"heap\", heap_ok", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"fs\", fs_state", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"tasks\", task_ok", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"windows\", window_ok", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"arrays\", array_ok", "", "", ""));
            start.getChildren().add(block(CBlockProgram.Type.CALL, "gba_debug_value", "\"structs\", struct_ok", "", "", ""));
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
