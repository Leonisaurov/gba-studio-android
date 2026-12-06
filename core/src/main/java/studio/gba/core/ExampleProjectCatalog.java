package studio.gba.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Complete, editable sample projects that demonstrate independent editor systems. */
public final class ExampleProjectCatalog {
    public enum Category {
        WORLD("MUNDOS Y MAPAS"), GAMEPLAY("REGLAS Y SISTEMAS"), CODE("C Y DEPURACIÓN"),
        VISUAL("ARTE, AUDIO E INTERFAZ");
        public final String label;
        Category(String label) { this.label = label; }
    }

    public static final class Example {
        public final String id;
        public final String title;
        public final Category category;
        public final String summary;
        public final List<String> components;
        private Example(String id, String title, Category category, String summary, String... components) {
            this.id = id; this.title = title; this.category = category; this.summary = summary;
            this.components = Collections.unmodifiableList(Arrays.asList(components));
        }
    }

    private static final List<Example> EXAMPLES = Collections.unmodifiableList(Arrays.asList(
            example("large-map", "Expedición: mundo grande", Category.WORLD,
                    "Un mapa de desplazamiento con capas de terreno, paredes y zonas de agua para editar.", "Mapas grandes", "Atlas de tiles", "Colisión"),
            example("platform-lab", "Laboratorio de plataformas", Category.WORLD,
                    "Prueba gravedad, salto, superficies resbaladizas y rebote con tiles físicos distintos.", "Física", "Fricción", "Rebote", "Tiles sólidos"),
            example("table-dialogue", "Diálogo conectado a datos", Category.GAMEPLAY,
                    "Un personaje consulta filas de una tabla y abre otra escena mediante un portal.", "Tablas", "Diálogo enlazado", "Escenas", "Portal"),
            example("battle-table", "Arena de combate por tabla", Category.GAMEPLAY,
                    "Un combate por turnos que obtiene atributos, equipos y acciones desde una tabla editable.", "Combate", "Tablas", "IA por acción", "Interacción"),
            example("event-scripting", "Reglas, condiciones y script", Category.GAMEPLAY,
                    "Combina banderas, variables, condiciones, un bucle y entidades que aparecen en la partida.", "Eventos", "Condiciones", "Scripts", "Entidades dinámicas"),
            example("c-stdout", "C: consola stdout", Category.CODE,
                    "Usa printf, puts y valores de depuración para estudiar entradas y estado mientras corre el juego.", "Código C", "printf / puts", "Consola de prueba", "Controles"),
            example("c-debugger", "C: laboratorio del depurador", Category.CODE,
                    "Mueve un objeto, observa variables y registra cuadros para inspeccionarlos con pausa y paso.", "Código C", "Trazas", "Variables observables", "Breakpoint de CPU"),
            example("c-multifile", "C: proyecto de varios archivos", Category.CODE,
                    "Separa el bucle principal, la lógica del jugador y sus declaraciones en tres archivos.", "main.c", "player.c", "player.h", "Compilación conjunta"),
            example("c-blocks", "C: juego con bloques visuales", Category.CODE,
                    "Programa el inicio, una variable, el botón A y la consola con bloques que generan C.", "Bloques C", "Variables", "Eventos de botón", "Consola"),
            example("c-assets", "C: código y recursos del editor", Category.CODE,
                    "Dibuja una escena creada con el editor visual y añade una interfaz propia desde C.", "Código C", "Escenas", "Tiles", "Sprites", "Recursos"),
            example("c-desktop", "C: escritorio con ventanas", Category.CODE,
                    "Abre ventanas dibujadas por callbacks y cambia el foco con los controles de GBA.", "Código C", "Ventanas", "Foco", "Callbacks"),
            example("c-storage", "C: archivos y memoria SRAM", Category.CODE,
                    "Guarda una nota en el volumen SRAM del entorno de pruebas y muestra memoria disponible.", "Código C", "Archivos SRAM", "Heap", "Consola"),
            example("sprite-studio", "Taller de sprites", Category.VISUAL,
                    "Un personaje con fotogramas de caminata y dibujos diferentes según la dirección.", "Editor de sprites", "Animación", "Direcciones"),
            example("audio", "Paisaje sonoro interactivo", Category.VISUAL,
                    "Al entrar suena una melodía; A dispara un tono y B reproduce una muestra de onda.", "Música", "Tonos", "Muestras", "Eventos")
    ));

    private ExampleProjectCatalog() { }

    private static Example example(String id, String title, Category category, String summary, String... components) {
        return new Example(id, title, category, summary, components);
    }

    public static List<Example> all() { return EXAMPLES; }

    public static GameProject create(String id, String projectName) {
        Example example = find(id);
        if (example == null) throw new IllegalArgumentException("No existe el proyecto de ejemplo «" + id + "».");
        String name = projectName == null || projectName.trim().isEmpty() ? example.title : projectName.trim();
        switch (id) {
            case "large-map": return largeMap(name);
            case "platform-lab": return platformLab(name);
            case "sprite-studio": return spriteStudio(name);
            case "table-dialogue": return tableDialogue(name);
            case "battle-table": return battleTable(name);
            case "event-scripting": return eventScripting(name);
            case "c-stdout": return cStdout(name);
            case "c-debugger": return cDebugger(name);
            case "c-multifile": return cMultiFile(name);
            case "c-blocks": return cBlocks(name);
            case "c-assets": return cAssets(name);
            case "c-desktop": return cDesktop(name);
            case "audio": return audio(name);
            case "c-storage": return cStorage(name);
            default: throw new IllegalArgumentException("No existe el proyecto de ejemplo «" + id + "».");
        }
    }

    public static Example find(String id) {
        if (id == null) return null;
        for (Example example : EXAMPLES) if (example.id.equals(id)) return example;
        return null;
    }

    private static GameProject blankWithScene(String name, String sceneName, String color) {
        GameProject project = GameProject.blank(name);
        project.getStartScene().setName(sceneName);
        project.getStartScene().setBackgroundColor(color);
        return project;
    }

    private static void addTile(GameProject project, String name, String color, char pixel,
                                boolean solid, int friction, int bounce) {
        project.getTiles().add(new GameTile(null, name, color, String.valueOf(pixel).repeat(64), solid, friction, bounce));
    }

    private static GameObject object(GameScene scene, GameObject.Kind kind, String name, int x, int y) {
        GameObject object = GameObject.create(kind, x, y);
        object.setName(name);
        scene.getObjects().add(object);
        return object;
    }

    private static void fill(GameScene scene, int x0, int y0, int width, int height, int tile) {
        for (int y = y0; y < y0 + height; y++) for (int x = x0; x < x0 + width; x++) scene.setTileAt(x, y, tile);
    }

    private static GameProject largeMap(String name) {
        GameProject project = blankWithScene(name, "Valle de prueba", "#233C50");
        GameScene scene = project.getStartScene();
        scene.setMapSize(60, 30);
        addTile(project, "Pradera", "#4C9C60", '1', false, 1, 0);
        addTile(project, "Roca", "#777777", '7', true, 2, 0);
        addTile(project, "Agua", "#397BA4", '9', false, 0, 0);
        addTile(project, "Muro", "#6B4B39", 'C', true, 4, 0);
        addTile(project, "Sendero", "#D0A15A", '5', false, 2, 0);
        fill(scene, 0, 0, 60, 30, 1);
        fill(scene, 0, 27, 60, 3, 2);
        fill(scene, 14, 7, 14, 5, 3);
        fill(scene, 31, 4, 2, 23, 4);
        fill(scene, 4, 15, 20, 2, 5);
        fill(scene, 42, 18, 14, 2, 5);
        object(scene, GameObject.Kind.HERO, "Exploradora", 40, 64);
        object(scene, GameObject.Kind.PORTAL, "Salida del valle", 204, 136);
        return project;
    }

    private static GameProject platformLab(String name) {
        GameProject project = blankWithScene(name, "Cámara de física", "#263A59");
        GameScene scene = project.getStartScene();
        scene.setMapSize(30, 20);
        addTile(project, "Suelo normal", "#9B69D0", 'C', true, 1, 0);
        addTile(project, "Hielo", "#62AEDD", '9', true, 0, 0);
        addTile(project, "Resorte", "#F26868", 'E', true, 1, 4);
        addTile(project, "Plataforma nube", "#FAF2E0", 'F', true, 2, 0);
        fill(scene, 0, 18, 30, 2, 1);
        fill(scene, 6, 14, 5, 1, 4);
        fill(scene, 13, 11, 5, 1, 2);
        fill(scene, 21, 15, 5, 1, 3);
        GameObject player = object(scene, GameObject.Kind.HERO, "Probadora", 28, 112);
        player.setPlatformPhysics(true);
        player.setGravity(1);
        player.setJumpStrength(7);
        player.setAcceleration(2);
        return project;
    }

    private static GameProject spriteStudio(String name) {
        GameProject project = blankWithScene(name, "Galería de animación", "#253549");
        GameScene scene = project.getStartScene();
        GameObject hero = object(scene, GameObject.Kind.HERO, "Mensajero", 112, 70);
        hero.setSpritePixels("000110000011CC1001CFFC1001CFFC10001CC100003113000311131011111111");
        hero.addWalkFrame("00011000001CC10001CFFC1001CFFC10001CC100003113000331131001111110");
        hero.setDirectionalSprite(GameObject.Direction.LEFT,
                "00088000008AA80008AFFA8008AFFA80008AA800006661000666616006666660");
        hero.setDirectionalSprite(GameObject.Direction.RIGHT,
                "00022000002BB20002BFFB2002BFFB20002BB200004441000444414004444440");
        hero.addDirectionalWalkFrame(GameObject.Direction.LEFT,
                "00088000008AA80008AFFA8008AFFA80008AA800006661000666616006666660");
        scene.getObjects().add(object(scene, GameObject.Kind.ITEM, "Muestra de color", 48, 94));
        return project;
    }

    private static GameProject tableDialogue(String name) {
        GameProject project = blankWithScene(name, "Muelle", "#315C68");
        GameScene scene = project.getStartScene();
        GameObject hero = object(scene, GameObject.Kind.HERO, "Viajera", 28, 96);
        GameObject guide = object(scene, GameObject.Kind.DECORATION, "Guía", 82, 88);
        GameObject portal = object(scene, GameObject.Kind.PORTAL, "Barco", 204, 78);
        GameDataTable table = new GameDataTable(null, "Diálogos", Arrays.asList("Personaje", "Texto", "Tema"));
        GameDataTable.Record row = table.addRecord();
        row.put("Personaje", "Guía"); row.put("Texto", "El mapa también puede ser tuyo."); row.put("Tema", "Viaje");
        project.getDataTables().add(table);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.SHOW_TEXT_FROM_TABLE,
                guide.getId(), table.getId() + "|" + row.getId() + "|Texto", ""));
        GameScene destination = new GameScene(null, "Isla", "#347456");
        object(destination, GameObject.Kind.HERO, "Viajera", 24, 104);
        GameObject returnPortal = object(destination, GameObject.Kind.PORTAL, "Volver al muelle", 202, 80);
        destination.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GO_TO_SCENE,
                returnPortal.getId(), scene.getId(), ""));
        project.getScenes().add(destination);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GO_TO_SCENE,
                portal.getId(), destination.getId(), ""));
        return project;
    }

    private static GameProject battleTable(String name) {
        GameProject project = blankWithScene(name, "Patio de batalla", "#543C64");
        GameScene scene = project.getStartScene();
        GameObject hero = object(scene, GameObject.Kind.HERO, "Astra", 48, 78);
        object(scene, GameObject.Kind.ENEMY, "Guardián", 158, 78);
        GameDataTable table = new GameDataTable(null, "Combatientes", Arrays.asList(
                "Nombre", "Equipo", "PS", "Potencia", "Defensa", "Agilidad", "Acción"));
        addFighter(table, "ASTRA", "Luz", "54", "17", "11", "8", "ATTACK");
        addFighter(table, "MEDICA", "Luz", "45", "8", "9", "7", "HEAL");
        addFighter(table, "DRON1", "Sombra", "48", "13", "10", "6", "ATTACK");
        addFighter(table, "DRON2", "Sombra", "42", "9", "8", "5", "WAIT");
        project.getDataTables().add(table);
        String profile = BattleTableAdapter.encodeRomProfileValue(table, "Nombre", "Equipo", "PS", "Potencia", "Defensa", "Agilidad", "Acción");
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.START_BATTLE,
                hero.getId(), profile, "", table.getId()));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));
        return project;
    }

    private static void addFighter(GameDataTable table, String name, String team, String hp, String power,
                                   String defense, String speed, String action) {
        GameDataTable.Record record = table.addRecord();
        record.put("Nombre", name); record.put("Equipo", team); record.put("PS", hp); record.put("Potencia", power);
        record.put("Defensa", defense); record.put("Agilidad", speed); record.put("Acción", action);
    }

    private static GameProject eventScripting(String name) {
        GameProject project = blankWithScene(name, "Campamento", "#325247");
        GameScene scene = project.getStartScene();
        GameObject hero = object(scene, GameObject.Kind.HERO, "Aventurero", 28, 92);
        object(scene, GameObject.Kind.DECORATION, "Cofre", 120, 90);
        GameObject coin = object(scene, GameObject.Kind.ITEM, "Moneda", 100, 70);
        GameEvent init = new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.SET_VARIABLE, "", "3", "", "energia");
        scene.getEvents().add(init);
        GameEvent script = new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.RUN_SCRIPT, "A", "",
                "add energia -1\nif energia > 0 jump queda\nflag sin_energia on\nlabel queda\nspawn Moneda 100 70\nmove Aventurero 4 0");
        scene.getEvents().add(script);
        GameEvent collect = new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GIVE_ITEM,
                coin.getId(), "1", "", "Moneda");
        scene.getEvents().add(collect);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SAVE_GAME, "START", "", ""));
        return project;
    }

    private static GameProject cStdout(String name) {
        GameProject project = blankWithScene(name, "Consola GBA", "#17243A");
        project.setCModeEnabled(true);
        project.setCSource("#include <gba.h>\n#include <gba_project_assets.h>\n#include <stdio.h>\n\n"
                + "static int presses;\n\nvoid game_main(void) {\n"
                + "    puts(\"STDOUT listo: pulsa A o B\");\n"
                + "    uint16_t previous = 0;\n    for (;;) {\n        gba_wait_vblank();\n"
                + "        uint16_t keys = gba_keys();\n        gba_clear(GBA_RGB(3, 5, 12));\n"
                + "        gba_text(12, 20, \"MIRA LA CONSOLA\", GBA_RGB(31, 25, 12), 1);\n"
                + "        gba_text(12, 42, \"A: printf   B: puts\", GBA_RGB(20, 27, 31), 1);\n"
                + "        if ((keys & GBA_KEY_A) && !(previous & GBA_KEY_A)) { ++presses; printf(\"A #%d | keys=0x%X\\n\", presses, keys); gba_debug_value(\"pulsaciones\", presses); }\n"
                + "        if ((keys & GBA_KEY_B) && !(previous & GBA_KEY_B)) puts(\"B: una linea nueva de stdout\");\n"
                + "        previous = keys;\n    }\n}\n");
        return project;
    }

    private static GameProject cDebugger(String name) {
        GameProject project = blankWithScene(name, "Depurador", "#222C47");
        project.setCModeEnabled(true);
        project.setCSource("#include <gba.h>\n#include <stdio.h>\n\n"
                + "/* Practica: pausa mGBA, usa Cuadro/Seguir y observa estas variables.\n"
                + " * Pon un breakpoint de CPU desde el panel del depurador para detenerte. */\n"
                + "static int x = 112;\nstatic int score;\nstatic unsigned int frame;\n\n"
                + "void game_main(void) {\n    uint16_t previous = 0;\n    for (;;) {\n"
                + "        gba_wait_vblank(); ++frame;\n        uint16_t keys = gba_keys();\n"
                + "        if ((keys & GBA_KEY_LEFT) && x > 8) --x;\n        if ((keys & GBA_KEY_RIGHT) && x < 224) ++x;\n"
                + "        if ((keys & GBA_KEY_A) && !(previous & GBA_KEY_A)) ++score;\n"
                + "        gba_clear(GBA_RGB(2, 4, 10));\n        gba_rect(x, 76, 12, 12, GBA_RGB(31, 22, 6));\n"
                + "        gba_text(8, 12, \"DEPURADOR: FLECHAS + A\", GBA_RGB(31, 31, 24), 1);\n"
                + "        gba_debug_value(\"x jugador\", x);\n        gba_debug_value(\"score\", score);\n"
                + "        if ((frame % 60u) == 0u) { printf(\"frame=%u x=%d score=%d\\n\", frame, x, score); gba_debug_value(\"frame\", (int)frame); }\n"
                + "        previous = keys;\n    }\n}\n");
        return project;
    }

    private static GameProject cMultiFile(String name) {
        GameProject project = blankWithScene(name, "Módulos C", "#192B35");
        project.setCModeEnabled(true);
        java.util.LinkedHashMap<String, String> files = new java.util.LinkedHashMap<>();
        files.put("main.c", "#include <gba.h>\n#include \"player.h\"\n\nvoid game_main(void) {\n    player_init();\n    for (;;) { gba_wait_vblank(); player_update(gba_keys()); player_draw(); }\n}\n");
        files.put("player.h", "#ifndef SAMPLE_PLAYER_H\n#define SAMPLE_PLAYER_H\n#include <stdint.h>\nvoid player_init(void);\nvoid player_update(uint16_t keys);\nvoid player_draw(void);\n#endif\n");
        files.put("player.c", "#include <gba.h>\n#include \"player.h\"\nstatic int x;\nvoid player_init(void) { x = 112; }\nvoid player_update(uint16_t keys) { if ((keys & GBA_KEY_LEFT) && x > 0) --x; if ((keys & GBA_KEY_RIGHT) && x < 232) ++x; }\nvoid player_draw(void) { gba_clear(GBA_RGB(2, 7, 10)); gba_rect(x, 72, 8, 16, GBA_RGB(8, 28, 20)); gba_text(8, 8, \"main.c + player.c + player.h\", GBA_RGB(31, 31, 31), 1); }\n");
        project.setCFiles(files);
        return project;
    }

    private static GameProject cBlocks(String name) {
        GameProject project = blankWithScene(name, "Bloques", "#1D3041");
        project.setCModeEnabled(true);
        project.setCBlocksEnabled(true);
        CBlockProgram program = project.getCBlockProgram();
        CBlockProgram.Block score = new CBlockProgram.Block(CBlockProgram.Type.VARIABLE);
        score.setValues("puntos", "0", "", "", "");
        program.getBlocks().add(score);
        CBlockProgram.Block start = new CBlockProgram.Block(CBlockProgram.Type.ON_START);
        start.getChildren().add(block(CBlockProgram.Type.CLEAR, "GBA_RGB(2, 8, 14)", "", "", "", ""));
        start.getChildren().add(block(CBlockProgram.Type.TEXT, "12", "24", "BLOQUES C", "GBA_RGB(31, 31, 20)", "1"));
        start.getChildren().add(block(CBlockProgram.Type.LOG, "Juego iniciado: prueba A", "", "", "", ""));
        program.getBlocks().add(start);
        CBlockProgram.Block button = new CBlockProgram.Block(CBlockProgram.Type.ON_BUTTON_PRESSED);
        button.setValues("A", "", "", "", "");
        button.getChildren().add(block(CBlockProgram.Type.ADD, "puntos", "1", "", "", ""));
        CBlockProgram.Block logValue = block(CBlockProgram.Type.CALL, "gba_debug_value", "", "", "", "");
        logValue.setCallArguments(Arrays.asList("\"puntos\"", "puntos"));
        button.getChildren().add(logValue);
        program.getBlocks().add(button);
        return project;
    }

    private static CBlockProgram.Block block(CBlockProgram.Type type, String a, String b, String c, String d, String e) {
        CBlockProgram.Block block = new CBlockProgram.Block(type);
        block.setValues(a, b, c, d, e);
        return block;
    }

    private static GameProject cAssets(String name) {
        GameProject project = blankWithScene(name, "Plaza hecha en el editor", "#315B54");
        GameScene start = project.getStartScene();
        addTile(project, "Césped", "#4C9C60", 'C', false, 1, 0);
        addTile(project, "Camino", "#D0A15A", '7', true, 1, 0);
        fill(start, 0, 16, 30, 4, 1);
        fill(start, 10, 0, 4, 20, 2);
        object(start, GameObject.Kind.HERO, "Explorador", 28, 104);
        object(start, GameObject.Kind.DECORATION, "Árbol", 72, 74);
        project.getScenes().add(new GameScene(null, "Cueva", "#242941"));
        project.setCModeEnabled(true);
        project.setCSource("#include <gba.h>\n#include <gba_project_assets.h>\n\n"
                + "void game_main(void) {\n    for (;;) {\n        gba_wait_vblank();\n"
                + "        gba_draw_project_scene(GBA_PROJECT_START_SCENE);\n"
                + "        gba_ui_label(4, 4, \"C DIBUJA RECURSOS DEL EDITOR\", GBA_RGB(31, 31, 20), 1);\n"
                + "        gba_ui_begin_frame();\n"
                + "        if (gba_ui_pressed_keys() & GBA_KEY_A) gba_debug_log(\"Escena, atlas y sprites compilados\");\n"
                + "    }\n}\n");
        return project;
    }

    private static GameProject cDesktop(String name) {
        GameProject project = blankWithScene(name, "Escritorio", "#111A2C");
        project.setCModeEnabled(true);
        project.setCSource("#include <gba.h>\n\n"
                + "static void draw_notes(int id, int x, int y, int w, int h, bool focused, void* context) {\n"
                + "    (void)id; (void)w; (void)h; (void)context;\n"
                + "    gba_ui_label(x + 5, y + 10, focused ? \"FOCO ACTIVO\" : \"VENTANA\", GBA_RGB(31, 31, 24), 1);\n"
                + "    gba_ui_label(x + 5, y + 24, \"L/R: cambiar foco\", GBA_RGB(20, 26, 31), 1);\n}\n"
                + "void game_main(void) {\n"
                + "    gba_window_open(\"Bloc\", 24, 34, 112, 70, draw_notes, 0);\n"
                + "    gba_window_open(\"Estado\", 90, 74, 112, 66, draw_notes, 0);\n"
                + "    uint16_t previous = 0;\n    for (;;) {\n        gba_wait_vblank();\n"
                + "        uint16_t keys = gba_keys();\n        if ((keys & GBA_KEY_L) && !(previous & GBA_KEY_L)) gba_window_cycle_focus(-1);\n"
                + "        if ((keys & GBA_KEY_R) && !(previous & GBA_KEY_R)) gba_window_cycle_focus(1);\n"
                + "        if ((keys & GBA_KEY_A) && !(previous & GBA_KEY_A)) gba_window_move(gba_window_focused(), 8, 0);\n"
                + "        gba_window_render(GBA_RGB(2, 5, 12));\n        previous = keys;\n    }\n}\n");
        return project;
    }

    private static GameProject audio(String name) {
        GameProject project = blankWithScene(name, "Escucha", "#29334E");
        GameScene scene = project.getStartScene();
        GameObject hero = object(scene, GameObject.Kind.HERO, "Músico", 104, 72);
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START, GameEvent.Action.PLAY_MUSIC,
                "", "240|C4:1,E4:1,G4:1,R:1,G4:1,E4:1", "", "1,0"));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.PLAY_TONE,
                "A", "880,12", ""));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.PLAY_SAMPLE,
                "B", "440,10,0123456789ABCDEFEDCBA98765432100", ""));
        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SAVE_GAME,
                "START", "", ""));
        hero.setName("Músico");
        return project;
    }

    private static GameProject cStorage(String name) {
        GameProject project = blankWithScene(name, "Laboratorio SRAM", "#202C42");
        project.setCModeEnabled(true);
        project.setCSource("#include <gba.h>\n#include <stdio.h>\n#include <stdlib.h>\n\n"
                + "static int visits;\nvoid game_main(void) {\n"
                + "    /* El volumen SRAM usa el slot 0; no se formatea en este ejemplo. */\n"
                + "    if (gba_fs_mount(0)) {\n        const char message[] = \"GBA SRAM: visita de prueba\\n\";\n"
                + "        if (!gba_fs_exists(\"/visitas.txt\")) gba_fs_write(\"/visitas.txt\", message, sizeof(message) - 1);\n"
                + "        char buffer[64]; size_t length = 0;\n"
                + "        if (gba_fs_read(\"/visitas.txt\", buffer, sizeof(buffer) - 1, &length)) { buffer[length] = 0; printf(\"%s\", buffer); }\n"
                + "        gba_fs_unmount();\n    } else puts(\"No se pudo montar SRAM\");\n"
                + "    void* probe = malloc(128);\n    if (probe) { ++visits; gba_debug_value(\"bloque de 128 bytes\", 128); free(probe); }\n"
                + "    for (;;) { gba_wait_vblank(); gba_clear(GBA_RGB(2, 5, 10)); gba_text(8, 18, \"ABRE CONSOLA Y PRUEBA\", GBA_RGB(31, 31, 24), 1); gba_debug_value(\"heap libre\", (int)gba_heap_free()); }\n}\n");
        return project;
    }
}
