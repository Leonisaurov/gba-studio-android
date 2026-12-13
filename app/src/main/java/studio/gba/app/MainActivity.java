package studio.gba.app;

import app.gbafangame.editor.EditorActivity;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ClipData;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.DragEvent;
import android.widget.PopupMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import studio.gba.core.GameEvent;
import studio.gba.core.BattleTableAdapter;
import studio.gba.core.GameDataTable;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.RomBaseIdentity;
import studio.gba.core.ExampleProjectCatalog;
import studio.gba.core.GameScene;
import studio.gba.core.GameTile;
import studio.gba.core.SceneTileFill;
import studio.gba.core.TileRectangle;
import studio.gba.core.CBlockProgram;
import studio.gba.core.CBlockFunctionSignature;
import studio.gba.core.CBlockCompiler;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectCodec;
import studio.gba.core.ProjectValidator;
import studio.gba.core.SpritePalette;
import studio.gba.core.TurnBattleEngine;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Editor móvil original: escenas, objetos, eventos, vista de prueba y exportación. */
public final class MainActivity extends Activity {
    private static final int REQUEST_EXPORT_PROJECT = 11;
    private static final int REQUEST_EXPORT_ROM = 12;
    private static final int REQUEST_IMPORT_PROJECT = 13;
    private static final String PREF_HAS_USER_PROJECT = "hasUserProject";
    private static final String C_STARTER = "#include <gba.h>\n#include <gba_project_assets.h>\n#include <stdio.h>\n\nvoid game_main(void) {\n    gba_draw_project_scene(GBA_PROJECT_START_SCENE);\n    uint16_t previous = 0;\n    for (;;) {\n        gba_wait_vblank();\n        uint16_t keys = gba_keys();\n        if ((keys & GBA_KEY_A) && !(previous & GBA_KEY_A))\n            printf(\"A pulsado: 0x%X\\n\", keys);\n        previous = keys;\n    }\n}";

    private static final int INK = Color.rgb(14, 12, 28);
    private static final int PANEL = Color.rgb(34, 27, 58);
    private static final int PANEL_LIGHT = Color.rgb(57, 44, 91);
    private static final int ACCENT = Color.rgb(255, 190, 74);
    private static final int MINT = Color.rgb(82, 218, 199);
    private static final int WHITE = Color.rgb(250, 242, 224);
    private static final int MUTED = Color.rgb(180, 169, 209);

    private final ProjectCodec codec = new ProjectCodec();
    private final ProjectValidator validator = new ProjectValidator();
    private GameProject project;
    private Typeface pixelTypeface;
    private String currentSceneId;
    private String selectedObjectId;
    private String selectedCFile = "main.c";
    private int mapViewportX;
    private int mapViewportY;
    private GameObject.Kind pendingPlacementKind;
    private int section;
    private LinearLayout root;
    private PixelCanvasView sceneCanvas;
    private NativeGbaEmulator previewEmulator;
    private GbaEmulatorView previewGameView;
    private CodeEditorView codeEditorView;
    private TextView codeDiagnosticView;
    private LinearLayout codeDiagnosticsList;
    private final Handler cAnalysisHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingCAnalysis;
    private LinearLayout cBlockWorkspace;
    private TextView cBlockTargetHint;
    private String cBlockDropTargetId;
    private boolean previewMode;
    private boolean compilingRom;
    private final ProjectBpsFlow patchFlow = new ProjectBpsFlow(this);
    private int selectedTileIndex;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(INK);
        getWindow().getDecorView().setSystemUiVisibility(0);
        project = null;
        currentSceneId = "";
        android.content.res.AssetManager studioAssets = getApplicationContext().getAssets();
        GbaRomExporter.setBundledEngineSource(() -> studioAssets.open("studio-engine/gba-engine.bin"));
        showDashboard();
        if (!getPackageName().endsWith(".romqa")) UpdateChecker.check(this, BuildConfig.VERSION_NAME);
    }

    @Override protected void onDestroy() {
        if (pendingCAnalysis != null) cAnalysisHandler.removeCallbacks(pendingCAnalysis);
        pendingCAnalysis = null;
        patchFlow.close();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (previewMode) {
            previewMode = false;
            showEditor(section);
        } else if (root != null && root.getTag() != null && "editor".equals(root.getTag())) {
            showDashboard();
        } else if (root != null && root.getTag() != null && "templates".equals(root.getTag())) {
            showDashboard();
        } else if (root != null && root.getTag() != null && "examples".equals(root.getTag())) {
            showDashboard();
        } else {
            super.onBackPressed();
        }
    }

    private void resumeLastProject() {
        String saved = getPreferences(MODE_PRIVATE).getString("project", null);
        if (saved == null || !getPreferences(MODE_PRIVATE).getBoolean(PREF_HAS_USER_PROJECT, false)) {
            Toast.makeText(this, "Todavía no hay un proyecto guardado.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            project = codec.decode(saved);
            if ("demo-project".equals(project.getId())) throw new IllegalArgumentException("El proyecto anterior ya no está disponible.");
            currentSceneId = project.getStartScene() == null ? "" : project.getStartScene().getId();
            selectedObjectId = null;
            showEditor(0);
        } catch (RuntimeException invalidProject) {
            project = null;
            getPreferences(MODE_PRIVATE).edit().remove("project").putBoolean(PREF_HAS_USER_PROJECT, false).apply();
            Toast.makeText(this, "No se pudo recuperar ese proyecto. Abre un archivo o crea uno nuevo.", Toast.LENGTH_LONG).show();
        }
    }

    private void persistProject() {
        if (project == null) return;
        getPreferences(MODE_PRIVATE).edit().putString("project", codec.encode(project)).putBoolean(PREF_HAS_USER_PROJECT, true).apply();
    }

    private void showDashboard() {
        project = null;
        currentSceneId = "";
        selectedObjectId = null;
        previewMode = false;
        root = baseRoot();
        root.setTag("dashboard");
        root.setPadding(dp(18), dp(12), dp(18), dp(18));
        root.addView(brandHeader(), new LinearLayout.LayoutParams(-1, dp(54)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        LinearLayout content = column();
        content.setPadding(0, dp(12), 0, dp(20));

        content.addView(pixelText("INSERTA UNA IDEA", 12, ACCENT), spaced(0, 6, 0, 12));
        content.addView(pixelText("TU TALLER\nDE JUEGOS", 18, WHITE), spaced(0, 0, 0, 18));

        LinearLayout emptyCard = card();
        emptyCard.setBackground(drawable(PANEL, 1));
        TextView emptyBadge = pixelText("NINGÚN PROYECTO ABIERTO", 7, MINT);
        emptyBadge.setPadding(dp(8), dp(9), dp(8), dp(9));
        emptyBadge.setBackground(drawable(PANEL_LIGHT, 1));
        emptyCard.addView(emptyBadge, wrap());
        emptyCard.addView(text("El espacio está vacío. Crea un juego desde cero o elige una plantilla cuando tú quieras.", 13, MUTED, false), spaced(0, 14, 0, 0));
        content.addView(emptyCard, spaced(0, 0, 0, 14));

        TextView create = actionButton("＋  Crear juego vacío", true);
        create.setOnClickListener(v -> createProject());
        content.addView(create, spaced(0, 0, 0, 8));
        TextView openRom = actionButton("Abrir ROM (.gba)", false);
        openRom.setOnClickListener(v -> startActivity(new Intent(this, EditorActivity.class)));
        content.addView(openRom, spaced(0, 0, 0, 12));
        TextView dialogueSample = actionButton("Laboratorio · Diálogos de muestra", false);
        dialogueSample.setOnClickListener(v -> startActivity(new Intent(this, EditorActivity.class)
                .putExtra(EditorActivity.EXTRA_DIALOGUE_SAMPLE,true)));
        content.addView(dialogueSample, spaced(0, 0, 0, 12));
        TextView templates = actionButton("Ver plantillas de género", false);
        templates.setOnClickListener(v -> showTemplateGallery());
        content.addView(templates, spaced(0, 0, 0, 8));
        TextView examples = actionButton("Explorar proyectos de ejemplo", true);
        examples.setOnClickListener(v -> showExamplesGallery());
        content.addView(examples, spaced(0, 0, 0, 8));
        TextView importProject = actionButton("Abrir archivo de proyecto", false);
        importProject.setOnClickListener(v -> startImport());
        content.addView(importProject, spaced(0, 0, 0, 18));

        LinearLayout specs = row();
        specs.addView(statCard("240 × 160", "pantalla GBA"), new LinearLayout.LayoutParams(0, dp(86), 1));
        TextView gap = text("", 1, WHITE, false);
        specs.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
        specs.addView(statCard("A·B", "controles"), new LinearLayout.LayoutParams(0, dp(86), 1));
        content.addView(specs, spaced(0, 0, 0, 14));

        if (getPreferences(MODE_PRIVATE).getBoolean(PREF_HAS_USER_PROJECT, false)) {
            TextView resume = actionButton("Continuar último proyecto", false);
            resume.setOnClickListener(v -> resumeLastProject());
            content.addView(resume, spaced(0, 0, 0, 10));
        }

        LinearLayout note = card();
        note.setBackground(drawable(PANEL_LIGHT, 1));
        note.addView(pixelText("PROYECTO VACÍO", 7, ACCENT));
        note.addView(text("Empieza con una escena sin personajes, objetos ni datos. Puedes abrir la galería de plantillas cuando quieras.", 12, MUTED, false), spaced(0, 8, 0, 0));
        content.addView(note);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void showTemplateGallery() {
        project = null;
        root = baseRoot();
        root.setTag("templates");
        root.setPadding(dp(16), dp(10), dp(16), dp(16));

        LinearLayout top = row();
        TextView back = actionButton("‹", false);
        back.setTextSize(24);
        back.setOnClickListener(v -> showDashboard());
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout.LayoutParams galleryTitle = new LinearLayout.LayoutParams(-2, dp(44));
        galleryTitle.leftMargin = dp(12);
        top.addView(pixelText("GALERÍA", 8, WHITE), galleryTitle);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(48)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = column();
        body.setPadding(0, dp(10), 0, dp(16));
        body.addView(pixelText("ELIGE UN GÉNERO", 11, ACCENT), spaced(0, 0, 0, 12));
        body.addView(text("Las plantillas son puntos de partida opcionales. Cada elemento y tabla se puede editar o borrar.", 12, MUTED, false), spaced(0, 0, 0, 14));
        addTemplateCard(body, "RPG DE CRIATURAS", "Mundo, combate, equipo, tipos, movimientos y tablas editables.", GameProject.Template.CREATURE_RPG);
        addTemplateCard(body, "PLATAFORMAS", "Un jugador, suelo inicial y tablas para niveles y enemigos.", GameProject.Template.PLATFORMER);
        addTemplateCard(body, "PUZZLE", "Tablero vacío con tablas para piezas, niveles y reglas.", GameProject.Template.PUZZLE);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void addTemplateCard(LinearLayout body, String title, String description, GameProject.Template template) {
        LinearLayout option = card();
        option.addView(pixelText(title, 8, ACCENT));
        option.addView(text(description, 12, MUTED, false), spaced(0, 10, 0, 10));
        TextView choose = actionButton("Usar plantilla", true);
        choose.setOnClickListener(v -> promptProjectName(template));
        option.addView(choose);
        body.addView(option, spaced(0, 0, 0, 10));
    }

    private void showExamplesGallery() {
        project = null;
        root = baseRoot();
        root.setTag("examples");
        root.setPadding(dp(16), dp(10), dp(16), dp(16));

        LinearLayout top = row();
        TextView back = actionButton("‹", false);
        back.setTextSize(24);
        back.setOnClickListener(v -> showDashboard());
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, dp(44));
        titleParams.leftMargin = dp(12);
        top.addView(pixelText("MUESTRAS", 8, WHITE), titleParams);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(48)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        LinearLayout body = column();
        body.setPadding(0, dp(10), 0, dp(18));
        body.addView(pixelText("PROYECTOS COMPLETOS", 11, ACCENT), spaced(0, 0, 0, 8));
        body.addView(text("Cada muestra se abre como una copia que puedes modificar, probar o exportar. El espacio de inicio sigue vacío; estas muestras no se cargan solas.", 12, MUTED, false), spaced(0, 0, 0, 14));
        ExampleProjectCatalog.Category lastCategory = null;
        for (ExampleProjectCatalog.Example example : ExampleProjectCatalog.all()) {
            if (example.category != lastCategory) {
                lastCategory = example.category;
                body.addView(pixelText(example.category.label, 8, MINT), spaced(0, 8, 0, 8));
            }
            addExampleCard(body, example);
        }
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void addExampleCard(LinearLayout body, ExampleProjectCatalog.Example example) {
        LinearLayout option = card();
        option.addView(pixelText(example.title.toUpperCase(java.util.Locale.ROOT), 7, ACCENT));
        option.addView(text(example.summary, 12, MUTED, false), spaced(0, 8, 0, 7));
        option.addView(text("INCLUYE  ·  " + TextUtils.join("  ·  ", example.components), 10, MINT, false), spaced(0, 0, 0, 10));
        TextView open = actionButton("Crear copia y abrir", true);
        open.setOnClickListener(v -> promptExampleName(example));
        option.addView(open);
        body.addView(option, spaced(0, 0, 0, 9));
    }

    private void promptExampleName(ExampleProjectCatalog.Example example) {
        EditText name = editText(example.title, "Nombre del proyecto");
        name.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Crear copia de la muestra")
                .setMessage("La copia incluye los archivos, escenas y recursos editables de esta demostración.")
                .setView(name).setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear y abrir", (dialog, which) -> {
                    try {
                        project = ExampleProjectCatalog.create(example.id, name.getText().toString());
                        currentSceneId = project.getStartScene() == null ? "" : project.getStartScene().getId();
                        selectedObjectId = null;
                        persistProject();
                        showEditor(0);
                    } catch (RuntimeException invalid) {
                        Toast.makeText(this, "No se pudo crear la muestra: " + invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void showEditor(int requestedSection) {
        previewMode = false;
        section = requestedSection;
        if (currentScene() == null && project.getStartScene() != null) currentSceneId = project.getStartScene().getId();
        root = baseRoot();
        root.setTag("editor");
        root.setPadding(dp(16), dp(8), dp(16), dp(14));

        LinearLayout top = row();
        TextView back = actionButton("‹", false);
        back.setTextSize(25);
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(46)));
        back.setOnClickListener(v -> showDashboard());
        LinearLayout titleBox = column();
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        titleBox.addView(text(project.getName(), 15, WHITE, true));
        titleBox.addView(text("EDITOR DE JUEGO", 9, MUTED, true));
        titleBox.setOnClickListener(v -> renameProject());
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, dp(46), 1);
        titleParams.leftMargin = dp(10);
        top.addView(titleBox, titleParams);
        TextView play = actionButton("▶  Probar", true);
        play.setTextSize(12);
        play.setOnClickListener(v -> showPreview());
        top.addView(play, new LinearLayout.LayoutParams(-2, dp(40)));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(50)));

        root.addView(sectionTabs(), spaced(0, 6, 0, 10));
        LinearLayout body = column();
        if (section == 0) buildSceneSection(body);
        else if (section == 1) buildObjectsSection(body);
        else if (section == 2) buildTileMapSection(body);
        else if (section == 3) buildDataSection(body);
        else if (section == 4) buildLogicSection(body);
        else if (section == 5) buildCodeSection(body);
        else buildExportSection(body);
        if (section == 0 || section == 2) {
            root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
            body.post(() -> enableSceneScrollOnlyIfNeeded(body));
        } else {
            body.setPadding(0, 0, 0, dp(18));
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setNestedScrollingEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        setContentView(root);
        persistProject();
    }

    private void enableSceneScrollOnlyIfNeeded(LinearLayout body) {
        if ((section != 0 && section != 2) || body.getParent() != root || body.getChildCount() == 0 || body.getHeight() == 0) return;
        int availableHeight = body.getHeight();
        int availableWidth = body.getWidth();
        body.measure(View.MeasureSpec.makeMeasureSpec(availableWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int requiredHeight = body.getMeasuredHeight();
        if (requiredHeight <= availableHeight) {
            body.requestLayout();
            root.requestLayout();
            return;
        }

        root.removeView(body);
        ScrollView compactScreenFallback = new ScrollView(this);
        compactScreenFallback.setFillViewport(true);
        compactScreenFallback.setNestedScrollingEnabled(false);
        compactScreenFallback.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        compactScreenFallback.addView(body);
        root.addView(compactScreenFallback, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private View sectionTabs() {
        LinearLayout tabs = column();
        String[] labels = {"Escenas", "Objetos", "Tiles", "Datos", "Eventos", "Código", "ROM"};
        for (int rowIndex = 0; rowIndex < 2; rowIndex++) {
            LinearLayout tabRow = row();
            int start = rowIndex == 0 ? 0 : 4;
            int end = rowIndex == 0 ? 4 : labels.length;
            for (int i = start; i < end; i++) {
                final int index = i;
                TextView tab = pixelText(labels[i], 6, i == section ? INK : MUTED);
                tab.setGravity(Gravity.CENTER);
                tab.setSingleLine(true);
                tab.setEllipsize(TextUtils.TruncateAt.END);
                tab.setPadding(dp(2), dp(8), dp(2), dp(8));
                tab.setBackground(drawable(i == section ? ACCENT : Color.TRANSPARENT, 1));
                tab.setOnClickListener(v -> showEditor(index));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(36), 1);
                if (i > start) params.leftMargin = dp(4);
                tabRow.addView(tab, params);
            }
            tabs.addView(tabRow);
        }
        return tabs;
    }

    private void buildCodeSection(LinearLayout body) {
        if (project.getCFile(selectedCFile) == null) selectedCFile = "main.c";
        LinearLayout intro = card();
        intro.addView(pill("C FREESTANDING · ARM7TDMI", 0xFF163D39, 0xFF8AE7D0), wrap());
        intro.addView(text("Código del juego", 18, WHITE, true), spaced(0, 11, 0, 4));
        intro.addView(text("Escribe C para controlar el juego completo. El SDK incluye dibujo 2D, botones, espera de cuadro, aleatoriedad y funciones básicas de memoria y cadenas.", 12, MUTED, false));
        body.addView(intro, spaced(0, 0, 0, 10));

        CheckBox enabled = new CheckBox(this);
        enabled.setText("Usar C fuente o bloques C al probar y exportar la ROM");
        enabled.setTextColor(WHITE);
        enabled.setTextSize(12);
        enabled.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        enabled.setChecked(project.isCModeEnabled());
        enabled.setOnCheckedChangeListener((button, checked) -> {
            project.setCModeEnabled(checked);
            persistProject();
        });
        body.addView(enabled, spaced(0, 0, 0, 8));

        LinearLayout codeModes = row();
        TextView blocksMode = actionButton("▦  Bloques C", project.isCBlocksEnabled());
        blocksMode.setOnClickListener(v -> {
            project.setCBlocksEnabled(true);
            project.setCModeEnabled(true);
            persistProject();
            showEditor(5);
        });
        codeModes.addView(blocksMode, new LinearLayout.LayoutParams(0, dp(40), 1));
        TextView sourceMode = actionButton("{ }  C fuente", !project.isCBlocksEnabled());
        sourceMode.setOnClickListener(v -> {
            project.setCBlocksEnabled(false);
            persistProject();
            showEditor(5);
        });
        LinearLayout.LayoutParams sourceModeParams = new LinearLayout.LayoutParams(0, dp(40), 1);
        sourceModeParams.leftMargin = dp(6);
        codeModes.addView(sourceMode, sourceModeParams);
        body.addView(codeModes, spaced(0, 0, 0, 8));
        if (project.isCBlocksEnabled()) {
            buildCBlockSection(body, enabled);
            return;
        }

        LinearLayout files = row();
        TextView chooseFile = actionButton("Archivo: " + selectedCFile + "  ▾", false);
        chooseFile.setSingleLine(true);
        chooseFile.setEllipsize(TextUtils.TruncateAt.END);
        chooseFile.setOnClickListener(v -> chooseCFile());
        files.addView(chooseFile, new LinearLayout.LayoutParams(0, dp(40), 1));
        TextView addFile = actionButton("＋", true);
        addFile.setOnClickListener(v -> promptAddCFile());
        LinearLayout.LayoutParams addFileParams = new LinearLayout.LayoutParams(dp(50), dp(40));
        addFileParams.leftMargin = dp(6);
        files.addView(addFile, addFileParams);
        TextView deleteFile = actionButton("−", false);
        deleteFile.setOnClickListener(v -> removeSelectedCFile());
        LinearLayout.LayoutParams deleteFileParams = new LinearLayout.LayoutParams(dp(50), dp(40));
        deleteFileParams.leftMargin = dp(6);
        files.addView(deleteFile, deleteFileParams);
        body.addView(files, spaced(0, 0, 0, 7));

        CodeEditorView editor = new CodeEditorView(this);
        editor.setHint(selectedCFile.endsWith(".h")
                ? "/* Declaraciones compartidas entre archivos .c */\n#ifndef MI_MODULO_H\n#define MI_MODULO_H\nint calcular_puntaje(int nivel);\n#endif"
                : "#include <gba.h>\n\nvoid game_main(void) {\n    gba_clear(GBA_RGB(3, 5, 12));\n    for (;;) {\n        gba_wait_vblank();\n        if (gba_keys() & GBA_KEY_A) gba_rect(100, 70, 24, 24, GBA_RGB(31, 20, 8));\n    }\n}");
        editor.setPadding(dp(12), dp(12), dp(12), dp(12));
        editor.setBackground(drawable(0xFF120E20, 1));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setHorizontallyScrolling(true);
        int otherSourceChars = 0;
        for (Map.Entry<String, String> entry : project.getCFiles().entrySet()) {
            if (!entry.getKey().equals(selectedCFile)) otherSourceChars += entry.getValue().length();
        }
        int maxFileChars = Math.max(0, Math.min(GameProject.MAX_C_SOURCE_CHARS,
                GameProject.MAX_C_PROJECT_CHARS - otherSourceChars));
        editor.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxFileChars)});
        editor.setText(project.getCFile(selectedCFile));
        final String editedFile = selectedCFile;
        codeEditorView = editor;
        LinearLayout editorRow = row();
        editorRow.setGravity(Gravity.TOP);
        TextView lineNumbers = text("1", 10, 0xFF817899, false);
        lineNumbers.setTypeface(Typeface.MONOSPACE);
        lineNumbers.setGravity(Gravity.TOP | Gravity.RIGHT);
        lineNumbers.setPadding(dp(7), dp(14), dp(8), dp(12));
        lineNumbers.setBackgroundColor(0xFF1B152D);
        editor.attachLineNumbers(lineNumbers);
        editorRow.addView(lineNumbers, new LinearLayout.LayoutParams(dp(38), -1));
        editorRow.addView(editor, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout completions = row();
        completions.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView completionScroll = new HorizontalScrollView(this);
        completionScroll.setHorizontalScrollBarEnabled(false);
        completionScroll.setFillViewport(false);
        completionScroll.addView(completions, new HorizontalScrollView.LayoutParams(-2, dp(38)));
        editor.setSuggestionsListener(matches -> {
            completions.removeAllViews();
            if (matches.isEmpty()) {
                completions.addView(text("Sugerencias para #include, SDK y símbolos del proyecto · Tab completa la primera", 10, MUTED, false),
                        new LinearLayout.LayoutParams(-2, dp(38)));
                return;
            }
            for (CCompletionEngine.Suggestion match : matches) {
                TextView suggestion = actionButton(match.label, false);
                if (!match.detail.isEmpty()) suggestion.setText(match.label + " · " + match.detail);
                suggestion.setContentDescription(match.detail.isEmpty() ? match.label : match.label + ", tipo " + match.detail);
                suggestion.setTextSize(10);
                suggestion.setOnClickListener(v -> editor.completeSuggestion(match));
                LinearLayout.LayoutParams suggestionParams = new LinearLayout.LayoutParams(-2, dp(34));
                suggestionParams.rightMargin = dp(5);
                completions.addView(suggestion, suggestionParams);
            }
        });
        addCEditorCompletions(editor, project);
        body.addView(completionScroll, spaced(0, 0, 0, 5));
        body.addView(editorRow, new LinearLayout.LayoutParams(-1, dp(310)));
        TextView editorHint = text("Completa #inc y elige una cabecera; al escribir gba_ aparecen firmas del SDK y del proyecto. Toca una sugerencia o pulsa Tab.", 10, MUTED, false);
        body.addView(editorHint, spaced(0, 5, 0, 5));
        codeDiagnosticView = text("", 11, 0xFFFFB6A8, false);
        codeDiagnosticView.setPadding(dp(10), dp(8), dp(10), dp(8));
        codeDiagnosticView.setBackground(drawable(0xFF351F35, 1));
        codeDiagnosticView.setVisibility(View.GONE);
        body.addView(codeDiagnosticView, spaced(0, 0, 0, 6));
        codeDiagnosticsList = column();
        ScrollView lintScroll = new ScrollView(this);
        lintScroll.setFillViewport(false);
        lintScroll.setVerticalScrollBarEnabled(true);
        lintScroll.addView(codeDiagnosticsList, new ScrollView.LayoutParams(-1, -2));
        lintScroll.setVisibility(View.GONE);
        body.addView(lintScroll, new LinearLayout.LayoutParams(-1, dp(112)));
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable value) {
                try {
                    project.setCFile(editedFile, value.toString());
                    refreshProjectCompletions(editor, project);
                    persistProject();
                    if (codeDiagnosticView != null) codeDiagnosticView.setVisibility(View.GONE);
                    scheduleCAnalysis();
                } catch (IllegalArgumentException invalid) {
                    Toast.makeText(MainActivity.this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
        });
        LinearLayout editorTools = row();
        editorTools.setGravity(Gravity.CENTER_VERTICAL);
        TextView indent = actionButton("⇥", false);
        indent.setOnClickListener(v -> editor.insertAtCursor("    "));
        editorTools.addView(indent, new LinearLayout.LayoutParams(dp(46), dp(38)));
        TextView block = actionButton("{ }", false);
        block.setOnClickListener(v -> editor.insertAtCursor("if (gba_keys() & GBA_KEY_A) {\n    \n}\n"));
        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(dp(60), dp(38));
        blockParams.leftMargin = dp(5);
        editorTools.addView(block, blockParams);
        TextView debugSnippet = actionButton("stdout", false);
        debugSnippet.setOnClickListener(v -> editor.insertAtCursor("printf(\"estado=%d hex=0x%X\\n\", 42, 42);\n"));
        LinearLayout.LayoutParams debugParams = new LinearLayout.LayoutParams(dp(58), dp(38));
        debugParams.leftMargin = dp(5);
        editorTools.addView(debugSnippet, debugParams);
        TextView starter = actionButton("＋ Base C", false);
        starter.setOnClickListener(v -> {
            editor.setText(C_STARTER);
            enabled.setChecked(true);
        });
        LinearLayout.LayoutParams starterParams = new LinearLayout.LayoutParams(0, dp(38), 1);
        starterParams.leftMargin = dp(5);
        editorTools.addView(starter, starterParams);
        TextView compileC = actionButton("⚙ Compilar C", true);
        compileC.setOnClickListener(v -> compileCProject(compileC));
        LinearLayout.LayoutParams compileParams = new LinearLayout.LayoutParams(-2, dp(38));
        compileParams.leftMargin = dp(5);
        editorTools.addView(compileC, compileParams);
        body.addView(editorTools, spaced(0, 0, 0, 7));
        TextView help = actionButton("Ayuda del SDK GBA", false);
        help.setOnClickListener(v -> showGbaSdkHelp());
        body.addView(help, spaced(0, 7, 0, 0));

        LinearLayout note = card();
        note.addView(text("Modelo", 13, ACCENT, true));
        note.addView(text("Los archivos .c se compilan juntos y comparten cabeceras. El SDK genera gba_project_assets.h con tiles, sprites y escenas: gba_draw_project_scene() dibuja el mapa y los objetos colocados; tu código decide interacciones, reglas y cambios de escena. En Probar, printf()/puts() salen por stdout y gba_debug_log()/gba_debug_value() aparecen como trazas con el cuadro GBA. Este stdio es solo para estudiar la ejecución: no tiene archivos ni entrada de teclado. C freestanding ARM7TDMI no tiene sistema operativo ni FPU; usa enteros o punto fijo. Incluye heap liberable, archivos SRAM y ocho tareas cooperativas por cuadro. Límites: 16 archivos, 128 KiB por archivo, 256 KiB total, 192 KiB de globales, 63 KiB de heap y 1 KiB reservado para trazas.", 11, MUTED, false), spaced(0, 5, 0, 0));
        body.addView(note, spaced(0, 10, 0, 10));
        scheduleCAnalysis();
    }

    private static final class CBlockDrag {
        final CBlockProgram.Type type;
        final String blockId;
        CBlockDrag(CBlockProgram.Type type, String blockId) { this.type = type; this.blockId = blockId; }
    }

    private static final class CBlockParameterEditor {
        final EditText name;
        final Spinner type;
        CBlockParameterEditor(EditText name, Spinner type) { this.name = name; this.type = type; }
    }

    private void buildCBlockSection(LinearLayout body, CheckBox enabled) {
        LinearLayout intro = card();
        intro.addView(text("Programa C con bloques", 16, WHITE, true));
        intro.addView(text("Arrastra bloques a la pila; toca para añadir sin arrastrar. Los bloques generan C ARM7TDMI y comparten funciones, cabeceras, escenas, tiles y datos del proyecto. El ciclo espera un cuadro y lee los controles automáticamente.", 11, MUTED, false), spaced(0, 6, 0, 0));
        body.addView(intro, spaced(0, 0, 0, 9));

        GridLayout palette = new GridLayout(this);
        palette.setColumnCount(4);
        palette.setUseDefaultMargins(false);
        for (CBlockProgram.Type type : CBlockProgram.palette()) {
            TextView chip = actionButton("＋ " + type.label, false);
            chip.setTextSize(7);
            chip.setMinHeight(dp(42));
            chip.setPadding(dp(5), dp(6), dp(5), dp(6));
            chip.setOnClickListener(v -> addCBlock(type));
            chip.setOnLongClickListener(v -> startCBlockDrag(chip, type, null));
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = dp(42);
            params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            params.setMargins(dp(2), dp(2), dp(2), dp(2));
            palette.addView(chip, params);
        }
        LinearLayout paletteCard = card();
        paletteCard.addView(text("Bloques disponibles · toca o mantén pulsado para arrastrar", 10, ACCENT, true), spaced(0, 0, 0, 5));
        paletteCard.addView(palette);
        body.addView(paletteCard, spaced(0, 0, 0, 8));

        LinearLayout workspaceCard = card();
        LinearLayout workspaceTitle = row();
        workspaceTitle.setGravity(Gravity.CENTER_VERTICAL);
        workspaceTitle.addView(text("Programa", 14, WHITE, true), new LinearLayout.LayoutParams(0, dp(34), 1));
        TextView viewC = actionButton("Ver C", false);
        viewC.setOnClickListener(v -> showGeneratedC());
        workspaceTitle.addView(viewC, new LinearLayout.LayoutParams(dp(68), dp(34)));
        TextView clear = actionButton("Vaciar", false);
        clear.setOnClickListener(v -> {
            if (project.getCBlockProgram().getBlocks().isEmpty()) return;
            new AlertDialog.Builder(this).setTitle("Vaciar programa visual")
                    .setMessage("Se eliminarán los bloques guardados. Los archivos C del proyecto se conservan.")
                    .setNegativeButton("Cancelar", null).setPositiveButton("Vaciar", (dialog, which) -> {
                        project.getCBlockProgram().clear(); persistProject(); renderCBlockWorkspace();
                    }).show();
        });
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(dp(70), dp(34));
        clearParams.leftMargin = dp(5);
        workspaceTitle.addView(clear, clearParams);
        workspaceCard.addView(workspaceTitle);
        workspaceCard.addView(text("Mantén pulsado un bloque para moverlo. También puedes tocar un hueco anidado para seleccionarlo y luego tocar cualquier bloque de la paleta.", 10, MUTED, false), spaced(0, 0, 0, 5));
        cBlockTargetHint = text("Destino: programa principal", 9, ACCENT, true);
        workspaceCard.addView(cBlockTargetHint, spaced(0, 0, 0, 6));
        cBlockWorkspace = column();
        cBlockWorkspace.setPadding(dp(4), dp(4), dp(4), dp(4));
        cBlockWorkspace.setBackground(drawable(0xFF171327, 1));
        cBlockWorkspace.setOnDragListener((view, event) -> handleCBlockDrop(event, null, null));
        workspaceCard.addView(cBlockWorkspace, new LinearLayout.LayoutParams(-1, -2));
        body.addView(workspaceCard, spaced(0, 0, 0, 8));
        renderCBlockWorkspace();

        codeDiagnosticView = text("", 11, 0xFFFFB6A8, false);
        codeDiagnosticView.setPadding(dp(10), dp(8), dp(10), dp(8));
        codeDiagnosticView.setBackground(drawable(0xFF351F35, 1));
        codeDiagnosticView.setVisibility(View.GONE);
        body.addView(codeDiagnosticView, spaced(0, 0, 0, 6));
        LinearLayout actions = row();
        TextView compile = actionButton("⚙ Compilar bloques", true);
        compile.setOnClickListener(v -> {
            project.setCModeEnabled(true);
            enabled.setChecked(true);
            compileCProject(compile);
        });
        actions.addView(compile, new LinearLayout.LayoutParams(0, dp(42), 1));
        TextView sdk = actionButton("SDK", false);
        sdk.setOnClickListener(v -> showGbaSdkHelp());
        LinearLayout.LayoutParams sdkParams = new LinearLayout.LayoutParams(dp(66), dp(42));
        sdkParams.leftMargin = dp(6);
        actions.addView(sdk, sdkParams);
        body.addView(actions, spaced(0, 0, 0, 8));
        body.addView(text("Interoperabilidad: elige funciones del SDK y del proyecto desde el catálogo o crea las tuyas en archivos .c/.h; las cabeceras se incluyen automáticamente. También puedes llamar malloc/free, consultar el heap y usar archivos SRAM desde los bloques. La pila visual define game_main y tus módulos C siguen compilándose junto a ella. El módulo generado ocupa una de las 16 unidades .c disponibles.", 10, MUTED, false), spaced(0, 0, 0, 10));
    }

    private boolean startCBlockDrag(View view, CBlockProgram.Type type, String blockId) {
        CBlockDrag payload = new CBlockDrag(type, blockId);
        ClipData data = ClipData.newPlainText("gba-c-block", blockId == null ? type.name() : blockId);
        return view.startDragAndDrop(data, new View.DragShadowBuilder(view), payload, View.DRAG_FLAG_GLOBAL);
    }

    private void addCBlock(CBlockProgram.Type type) {
        CBlockProgram program = project.getCBlockProgram();
        if (countCBlocks(program.getBlocks()) >= CBlockProgram.MAX_BLOCKS) {
            Toast.makeText(this, "El programa admite hasta 512 bloques.", Toast.LENGTH_SHORT).show();
            return;
        }
        if ((type == CBlockProgram.Type.ON_START || type == CBlockProgram.Type.FUNCTION) && cBlockDropTargetId != null) {
            Toast.makeText(this, "«Al iniciar» y «Función reutilizable» deben ir en el programa principal.", Toast.LENGTH_SHORT).show();
            return;
        }
        CBlockProgram.Block block = new CBlockProgram.Block(type);
        initializeCBlock(block);
        CBlockProgram.Block owner = cBlockDropTargetId == null ? null : program.find(cBlockDropTargetId);
        List<CBlockProgram.Block> destination = owner != null && owner.getType().container
                ? owner.getChildren() : program.getBlocks();
        destination.add(block);
        persistProject();
        renderCBlockWorkspace();
    }

    private void initializeCBlock(CBlockProgram.Block block) {
        String scene = project.getStartScene() == null ? "" : project.getStartScene().getId();
        switch (block.getType()) {
            case ON_START: block.setValues("", "", "", "", ""); break;
            case FUNCTION: {
                int index = 1;
                for (CBlockProgram.Block existing : project.getCBlockProgram().getBlocks()) {
                    if (existing.getType() == CBlockProgram.Type.FUNCTION) index++;
                }
                block.setValues("custom_function_" + index, "void", "", "", "");
                break;
            }
            case VARIABLE: block.setValues("score", "0", "", "", ""); break;
            case CLEAR: block.setValues("GBA_RGB(0, 0, 0)", "", "", "", ""); break;
            case DRAW_SCENE: block.setValues(scene, "", "", "", ""); break;
            case PIXEL: block.setValues("120", "80", "GBA_RGB(31, 31, 31)", "", ""); break;
            case RECT: block.setValues("100", "70", "32", "20", "GBA_RGB(31, 20, 8)"); break;
            case LINE: block.setValues("0", "0", "239", "159", "GBA_RGB(31, 31, 31)"); break;
            case TEXT: block.setValues("8", "8", "Hola GBA", "GBA_RGB(31, 31, 31)", "1"); break;
            case SET: block.setValues("score", "0", "", "", ""); break;
            case ADD: block.setValues("score", "1", "", "", ""); break;
            case IF_BUTTON: block.setValues("A", "", "", "", ""); break;
            case ON_BUTTON_PRESSED: block.setValues("A", "", "", "", ""); break;
            case IF_COMPARE: block.setValues("0", "==", "0", "", ""); break;
            case REPEAT: block.setValues("4", "", "", "", ""); break;
            case ARRAY: block.setValues("items", "16", "", "", ""); break;
            case ARRAY_SET: block.setValues("items", "index", "value", "", ""); break;
            case ARRAY_GET: block.setValues("value", "items", "index", "", ""); break;
            case ARRAY_LENGTH: block.setValues("length", "items", "", "", ""); break;
            case FOR: block.setValues("index", "0", "10", "1", ""); break;
            case STRUCT: block.setValues("GameState", "", "", "", ""); break;
            case STRUCT_FIELD: block.setValues("int", "value", "", "", ""); break;
            case STRUCT_VARIABLE: block.setValues("state", "GameState", "", "", ""); break;
            case STRUCT_ARRAY: block.setValues("entities", "GameState", "32", "", ""); break;
            case STRUCT_SET: block.setValues("state", "health", "100", "", ""); break;
            case STRUCT_GET: block.setValues("health", "state", "health", "", ""); break;
            case STRUCT_ARRAY_SET: block.setValues("entities", "index", "health", "100", ""); break;
            case STRUCT_ARRAY_GET: block.setValues("health", "entities", "index", "health", ""); break;
            case CALL: block.setValues("gba_wait_vblank", "", "", "", ""); break;
            case CALL_RESULT: block.setValues("score", "gba_keys", "", "", ""); break;
            case RETURN: block.setValues("0", "", "", "", ""); break;
            case LOG: block.setValues("Estado del juego", "", "", "", ""); break;
        }
    }

    private int countCBlocks(List<CBlockProgram.Block> blocks) {
        int count = blocks.size();
        for (CBlockProgram.Block block : blocks) count += countCBlocks(block.getChildren());
        return count;
    }

    private void renderCBlockWorkspace() {
        if (cBlockWorkspace == null) return;
        CBlockProgram.Block target = cBlockDropTargetId == null ? null : project.getCBlockProgram().find(cBlockDropTargetId);
        if (target == null || !target.getType().container) cBlockDropTargetId = null;
        if (cBlockTargetHint != null) {
            CBlockProgram.Block currentTarget = cBlockDropTargetId == null ? null : project.getCBlockProgram().find(cBlockDropTargetId);
            cBlockTargetHint.setText(currentTarget == null ? "Destino: programa principal" : "Destino: dentro de " + currentTarget.getType().label);
        }
        cBlockWorkspace.removeAllViews();
        List<CBlockProgram.Block> blocks = project.getCBlockProgram().getBlocks();
        if (blocks.isEmpty()) {
            TextView empty = text("Programa vacío · añade cualquier bloque. Se compila como un juego C válido con un ciclo de cuadros listo.", 11, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(10), dp(20), dp(10), dp(20));
            cBlockWorkspace.addView(empty, new LinearLayout.LayoutParams(-1, dp(72)));
        } else {
            for (int i = 0; i < blocks.size(); i++) cBlockWorkspace.addView(buildCBlockView(blocks.get(i), blocks, null, i));
        }
        TextView append = text("＋ Suelta aquí para añadir al final", 10, MUTED, false);
        append.setGravity(Gravity.CENTER);
        append.setPadding(dp(6), dp(9), dp(6), dp(9));
        append.setOnClickListener(v -> { cBlockDropTargetId = null; renderCBlockWorkspace(); });
        cBlockWorkspace.addView(append, new LinearLayout.LayoutParams(-1, dp(38)));
    }

    private View buildCBlockView(CBlockProgram.Block block, List<CBlockProgram.Block> siblings, String ownerId, int index) {
        LinearLayout card = column();
        card.setPadding(dp(5), dp(4), dp(5), dp(4));
        card.setBackground(drawable(block.getType().container ? 0xFF2B2442 : 0xFF242039, 1));
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView handle = actionButton("⠿", false);
        handle.setTextSize(12);
        handle.setContentDescription("Mantener para mover " + block.getType().label);
        handle.setOnLongClickListener(v -> startCBlockDrag(handle, block.getType(), block.getId()));
        header.addView(handle, new LinearLayout.LayoutParams(dp(34), dp(36)));
        LinearLayout labelBox = column();
        labelBox.setGravity(Gravity.CENTER_VERTICAL);
        labelBox.addView(text(block.getType().label, 9, block.getType().container ? ACCENT : MINT, true));
        labelBox.addView(text(cBlockSummary(block), 9, MUTED, false));
        header.addView(labelBox, new LinearLayout.LayoutParams(0, dp(38), 1));
        TextView up = actionButton("↑", false);
        up.setContentDescription("Mover bloque hacia arriba");
        up.setEnabled(index > 0);
        up.setAlpha(index > 0 ? 1f : 0.45f);
        up.setOnClickListener(v -> moveCBlockInList(siblings, index, -1));
        header.addView(up, new LinearLayout.LayoutParams(dp(30), dp(34)));
        TextView down = actionButton("↓", false);
        down.setContentDescription("Mover bloque hacia abajo");
        down.setEnabled(index + 1 < siblings.size());
        down.setAlpha(index + 1 < siblings.size() ? 1f : 0.45f);
        down.setOnClickListener(v -> moveCBlockInList(siblings, index, 1));
        header.addView(down, new LinearLayout.LayoutParams(dp(30), dp(34)));
        TextView nest = actionButton("↳", cBlockDropTargetId != null);
        nest.setContentDescription("Mover dentro del destino seleccionado");
        CBlockProgram.Block target = cBlockDropTargetId == null ? null : project.getCBlockProgram().find(cBlockDropTargetId);
        boolean canNest = target != null && target.getType().container && !containsCBlock(block, target.getId());
        nest.setEnabled(canNest);
        nest.setAlpha(canNest ? 1f : 0.4f);
        nest.setOnClickListener(v -> moveCBlockIntoSelectedTarget(block));
        header.addView(nest, new LinearLayout.LayoutParams(dp(30), dp(34)));
        TextView edit = actionButton("✎", false);
        edit.setContentDescription("Editar bloque");
        edit.setOnClickListener(v -> editCBlock(block));
        header.addView(edit, new LinearLayout.LayoutParams(dp(38), dp(36)));
        TextView remove = actionButton("×", false);
        remove.setOnClickListener(v -> {
            project.getCBlockProgram().remove(block.getId()); persistProject(); renderCBlockWorkspace();
        });
        header.addView(remove, new LinearLayout.LayoutParams(dp(34), dp(36)));
        header.setOnClickListener(v -> editCBlock(block));
        header.setOnDragListener((view, event) -> handleCBlockDrop(event, ownerId, block.getId()));
        card.addView(header);
        if (block.getType().container) {
            LinearLayout nested = column();
            nested.setPadding(dp(8), dp(5), dp(4), dp(5));
            nested.setMinimumHeight(dp(46));
            nested.setBackground(drawable(0xFF191629, 1));
            nested.setOnDragListener((view, event) -> handleCBlockDrop(event, block.getId(), null));
            nested.setOnClickListener(v -> { cBlockDropTargetId = block.getId(); renderCBlockWorkspace(); });
            if (block.getChildren().isEmpty()) {
                TextView placeholder = text(block.getType() == CBlockProgram.Type.FUNCTION
                        ? "Suelta aquí los bloques del cuerpo de la función"
                        : block.getType() == CBlockProgram.Type.STRUCT
                        ? "Suelta bloques Campo de estructura aquí" : "Suelta bloques dentro de este contenedor", 9, MUTED, false);
                placeholder.setGravity(Gravity.CENTER);
                nested.addView(placeholder, new LinearLayout.LayoutParams(-1, dp(38)));
            } else {
                for (int i = 0; i < block.getChildren().size(); i++) {
                    nested.addView(buildCBlockView(block.getChildren().get(i), block.getChildren(), block.getId(), i));
                }
            }
            card.addView(nested, spaced(0, 3, 0, 0));
        }
        card.setOnDragListener((view, event) -> handleCBlockDrop(event, ownerId, block.getId()));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(4);
        return card;
    }

    private void moveCBlockInList(List<CBlockProgram.Block> siblings, int index, int offset) {
        int target = index + offset;
        if (index < 0 || index >= siblings.size() || target < 0 || target >= siblings.size()) return;
        java.util.Collections.swap(siblings, index, target);
        persistProject(); renderCBlockWorkspace();
    }

    private void moveCBlockIntoSelectedTarget(CBlockProgram.Block moving) {
        CBlockProgram program = project.getCBlockProgram();
        String targetId = cBlockDropTargetId;
        CBlockProgram.Block target = targetId == null ? null : program.find(targetId);
        if (target == null || !target.getType().container || containsCBlock(moving, targetId)) {
            Toast.makeText(this, "Elige un bloque contenedor que no esté dentro del bloque que vas a mover.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (moving.getType() == CBlockProgram.Type.ON_START || moving.getType() == CBlockProgram.Type.FUNCTION) {
            Toast.makeText(this, "«Al iniciar» y «Función reutilizable» deben quedarse en el programa principal.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (moving.getId().equals(targetId)) return;
        program.remove(moving.getId());
        target = program.find(targetId);
        if (target == null) return;
        target.getChildren().add(moving);
        cBlockDropTargetId = null;
        persistProject(); renderCBlockWorkspace();
    }

    private String cBlockSummary(CBlockProgram.Block block) {
        String a = block.getA(), b = block.getB(), c = block.getC(), d = block.getD(), e = block.getE();
        switch (block.getType()) {
            case VARIABLE: return a + " = " + b;
            case ARRAY: return a + "[" + b + "]";
            case ARRAY_SET: return a + "[" + b + "] ← " + c;
            case ARRAY_GET: return a + " ← " + b + "[" + c + "]";
            case ARRAY_LENGTH: return a + " ← longitud(" + b + ")";
            case STRUCT: return "struct " + a;
            case STRUCT_FIELD: return a + " " + b;
            case STRUCT_VARIABLE: return b + " " + a;
            case STRUCT_ARRAY: return b + " " + a + "[" + c + "]";
            case STRUCT_SET: return a + "." + b + " ← " + c;
            case STRUCT_GET: return a + " ← " + b + "." + c;
            case STRUCT_ARRAY_SET: return a + "[" + b + "]." + c + " ← " + d;
            case STRUCT_ARRAY_GET: return a + " ← " + b + "[" + c + "]." + d;
            case CLEAR: case DRAW_SCENE: case LOG: return block.getType() == CBlockProgram.Type.DRAW_SCENE
                    ? sceneName(a) : block.getType() == CBlockProgram.Type.LOG ? '"' + a + '"' : a;
            case PIXEL: return "(" + a + ", " + b + ") · " + c;
            case RECT: return a + ", " + b + " · " + c + "×" + d;
            case LINE: return "(" + a + "," + b + ") → (" + c + "," + d + ")";
            case TEXT: return '"' + c + '"' + " · " + a + ", " + b;
            case SET: return a + " ← " + b;
            case ADD: return a + " + " + b;
            case ON_START: return "al comienzo, una sola vez";
            case FUNCTION: {
                StringBuilder signature = new StringBuilder(b).append(' ').append(a).append('(');
                for (int i = 0; i < block.getFunctionParameters().size(); i++) {
                    if (i > 0) signature.append(", ");
                    CBlockProgram.FunctionParameter parameter = block.getFunctionParameters().get(i);
                    signature.append(parameter.getType()).append(' ').append(parameter.getName());
                }
                return signature.append(')').toString();
            }
            case IF_BUTTON: return "botón " + a + " está pulsado";
            case ON_BUTTON_PRESSED: return "cuando cambia de suelto a pulsado: " + a;
            case IF_COMPARE: return a + " " + b + " " + c;
            case REPEAT: return b.isEmpty() ? a + " veces" : a + " · " + b;
            case FOR: return a + " = " + b + " → " + c + " · paso " + d;
            case CALL: {
                String callArgs = block.getCallArguments().isEmpty() ? b : String.join(", ", block.getCallArguments());
                return a + "(" + callArgs + ")";
            }
            case CALL_RESULT: {
                String callArgs = block.getCallArguments().isEmpty() ? c : String.join(", ", block.getCallArguments());
                return a + " ← " + b + "(" + callArgs + ")";
            }
            case RETURN: return "return " + a;
            default: return a + " " + d + " " + e;
        }
    }

    private String sceneName(String sceneId) {
        GameScene scene = project.findScene(sceneId);
        return scene == null ? "Escena eliminada" : scene.getName();
    }

    private boolean handleCBlockDrop(DragEvent event, String ownerId, String beforeId) {
        switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: return event.getLocalState() instanceof CBlockDrag;
            case DragEvent.ACTION_DRAG_ENTERED: return true;
            case DragEvent.ACTION_DRAG_EXITED: return true;
            case DragEvent.ACTION_DRAG_ENDED: return true;
            case DragEvent.ACTION_DROP:
                if (!(event.getLocalState() instanceof CBlockDrag)) return false;
                CBlockDrag payload = (CBlockDrag) event.getLocalState();
                CBlockProgram program = project.getCBlockProgram();
                if (payload.blockId != null && payload.blockId.equals(beforeId)) return true;
                CBlockProgram.Block moving = payload.blockId == null ? null : program.find(payload.blockId);
                if (payload.blockId != null && moving == null) return false;
                CBlockProgram.Block owner = ownerId == null ? null : program.find(ownerId);
                if (ownerId != null && (owner == null || !owner.getType().container)) return false;
                if ((payload.type == CBlockProgram.Type.ON_START || payload.type == CBlockProgram.Type.FUNCTION
                        || (moving != null && (moving.getType() == CBlockProgram.Type.ON_START || moving.getType() == CBlockProgram.Type.FUNCTION))) && owner != null) {
                    Toast.makeText(this, "«Al iniciar» y «Función reutilizable» deben ir en el programa principal.", Toast.LENGTH_SHORT).show();
                    return false;
                }
                if (moving != null && owner != null && containsCBlock(moving, ownerId)) return false;
                if (moving == null && countCBlocks(program.getBlocks()) >= CBlockProgram.MAX_BLOCKS) {
                    Toast.makeText(this, "El programa admite hasta 512 bloques.", Toast.LENGTH_SHORT).show();
                    return false;
                }
                List<CBlockProgram.Block> target = owner == null ? program.getBlocks() : owner.getChildren();
                if (moving == null) { moving = new CBlockProgram.Block(payload.type); initializeCBlock(moving); }
                else program.remove(moving.getId());
                int insert = target.size();
                if (beforeId != null) {
                    for (int i = 0; i < target.size(); i++) if (target.get(i).getId().equals(beforeId)) { insert = i; break; }
                }
                target.add(Math.max(0, Math.min(insert, target.size())), moving);
                cBlockDropTargetId = null;
                persistProject(); renderCBlockWorkspace();
                return true;
            default: return true;
        }
    }

    private boolean containsCBlock(CBlockProgram.Block parent, String descendantId) {
        if (parent.getId().equals(descendantId)) return true;
        for (CBlockProgram.Block child : parent.getChildren()) if (containsCBlock(child, descendantId)) return true;
        return false;
    }

    private void editCBlock(CBlockProgram.Block block) {
        if (block.getType() == CBlockProgram.Type.FUNCTION) {
            editCBlockFunction(block);
            return;
        }
        if (block.getType() == CBlockProgram.Type.CALL || block.getType() == CBlockProgram.Type.CALL_RESULT) {
            editCBlockCall(block, block.getType() == CBlockProgram.Type.CALL_RESULT);
            return;
        }
        LinearLayout form = column();
        form.setPadding(dp(12), dp(5), dp(12), dp(3));
        EditText[] fields = new EditText[5];
        Spinner[] spinners = new Spinner[5];
        String[] labels = blockFieldLabels(block.getType());
        String[] current = {block.getA(), block.getB(), block.getC(), block.getD(), block.getE()};
        int[] slots = blockFieldSlots(block.getType());
        for (int i = 0; i < labels.length; i++) {
            int slot = slots[i];
            if (block.getType() == CBlockProgram.Type.DRAW_SCENE && slot == 0) {
                if (project.getScenes().isEmpty()) {
                    form.addView(text("Añade una escena en la pestaña Escenas para poder dibujarla.", 11, MUTED, false));
                } else {
                    String[] names = new String[project.getScenes().size()];
                    int selected = 0;
                    for (int j = 0; j < names.length; j++) {
                        GameScene scene = project.getScenes().get(j); names[j] = scene.getName();
                        if (scene.getId().equals(current[0])) selected = j;
                    }
                    Spinner spinner = new Spinner(this);
                    spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
                    spinner.setSelection(selected);
                    spinners[slot] = spinner;
                    form.addView(text(labels[i], 10, MUTED, true)); form.addView(spinner, spaced(0, 2, 0, 7));
                }
            } else if ((block.getType() == CBlockProgram.Type.IF_BUTTON || block.getType() == CBlockProgram.Type.ON_BUTTON_PRESSED) && slot == 0) {
                Spinner spinner = new Spinner(this);
                String[] options = {"A", "B", "SELECT", "START", "RIGHT", "LEFT", "UP", "DOWN", "R", "L"};
                spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
                spinner.setSelection(Math.max(0, java.util.Arrays.asList(options).indexOf(current[0])));
                spinners[slot] = spinner;
                form.addView(text(labels[i], 10, MUTED, true)); form.addView(spinner, spaced(0, 2, 0, 7));
            } else if (block.getType() == CBlockProgram.Type.IF_COMPARE && slot == 1) {
                Spinner spinner = new Spinner(this);
                String[] options = {"==", "!=", "<", "<=", ">", ">="};
                spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
                spinner.setSelection(Math.max(0, java.util.Arrays.asList(options).indexOf(current[1])));
                spinners[slot] = spinner;
                form.addView(text(labels[i], 10, MUTED, true)); form.addView(spinner, spaced(0, 2, 0, 7));
            } else {
                EditText input = editText(current[slot], labels[i]);
                input.setSingleLine(true);
                fields[slot] = input;
                form.addView(text(labels[i], 10, MUTED, true), spaced(0, 0, 0, 2));
                form.addView(input, spaced(0, 0, 0, 6));
            }
        }
        new AlertDialog.Builder(this).setTitle(block.getType().label)
                .setMessage("Los campos aceptan valores o expresiones C breves, por ejemplo 120, score + 1 o GBA_RGB(31, 8, 4).")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String[] values = current.clone();
                    for (int i = 0; i < values.length; i++) {
                        if (fields[i] != null) values[i] = fields[i].getText().toString().trim();
                        if (spinners[i] != null) {
                            Object selected = spinners[i].getSelectedItem();
                            if (block.getType() == CBlockProgram.Type.DRAW_SCENE) {
                                int index = spinners[i].getSelectedItemPosition();
                                values[i] = index >= 0 && index < project.getScenes().size() ? project.getScenes().get(index).getId() : "";
                            } else values[i] = selected == null ? "" : selected.toString();
                        }
                    }
                    block.setValues(values[0], values[1], values[2], values[3], values[4]);
                    persistProject(); renderCBlockWorkspace();
                }).show();
    }

    private void editCBlockFunction(CBlockProgram.Block block) {
        LinearLayout form = column();
        form.setPadding(dp(12), dp(5), dp(12), dp(3));
        EditText name = editText(block.getA(), "calculate_score");
        name.setSingleLine(true);
        form.addView(text("Nombre C", 10, MUTED, true), spaced(0, 0, 0, 2));
        form.addView(name, spaced(0, 0, 0, 7));

        String[] returnTypes = {"void", "int", "unsigned", "unsigned int", "uint8_t", "uint16_t", "uint32_t",
                "int8_t", "int16_t", "int32_t", "long", "unsigned long", "bool", "char", "size_t",
                "const char*", "char*", "void*", "int*", "uint16_t*"};
        Spinner returnType = new Spinner(this);
        returnType.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, returnTypes));
        returnType.setSelection(Math.max(0, java.util.Arrays.asList(returnTypes).indexOf(block.getB())));
        form.addView(text("Tipo que devuelve", 10, MUTED, true), spaced(0, 0, 0, 2));
        form.addView(returnType, spaced(0, 0, 0, 7));
        form.addView(text("Los parámetros pasan datos a esta función. Usa el bloque «Devolver valor» dentro del cuerpo para regresar un resultado.", 10, MUTED, false), spaced(0, 0, 0, 6));

        LinearLayout parameterPanel = column();
        parameterPanel.setPadding(dp(8), dp(7), dp(8), dp(4));
        parameterPanel.setBackground(drawable(0xFF191629, 1));
        form.addView(parameterPanel, spaced(0, 0, 0, 6));
        String[] parameterTypes = {"int", "unsigned", "unsigned int", "uint8_t", "uint16_t", "uint32_t",
                "int8_t", "int16_t", "int32_t", "long", "unsigned long", "bool", "char", "size_t",
                "const char*", "char*", "void*", "int*", "uint16_t*"};
        List<CBlockParameterEditor> parameters = new ArrayList<>();
        for (CBlockProgram.FunctionParameter parameter : block.getFunctionParameters()) {
            EditText input = editText(parameter.getName(), "parameter_" + (parameters.size() + 1));
            input.setSingleLine(true);
            Spinner type = new Spinner(this);
            type.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, parameterTypes));
            type.setSelection(Math.max(0, java.util.Arrays.asList(parameterTypes).indexOf(parameter.getType())));
            parameters.add(new CBlockParameterEditor(input, type));
        }
        Runnable[] renderParameters = new Runnable[1];
        renderParameters[0] = () -> {
            parameterPanel.removeAllViews();
            parameterPanel.addView(text(parameters.isEmpty() ? "Sin parámetros" : "Parámetros · " + parameters.size() + "/" + CBlockProgram.MAX_FUNCTION_PARAMETERS,
                    10, ACCENT, true), spaced(0, 0, 0, 4));
            for (int i = 0; i < parameters.size(); i++) {
                final int index = i;
                CBlockParameterEditor parameter = parameters.get(i);
                LinearLayout row = row();
                if (parameter.type.getParent() instanceof ViewGroup) ((ViewGroup) parameter.type.getParent()).removeView(parameter.type);
                if (parameter.name.getParent() instanceof ViewGroup) ((ViewGroup) parameter.name.getParent()).removeView(parameter.name);
                row.addView(parameter.type, new LinearLayout.LayoutParams(dp(114), dp(42)));
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, dp(42), 1);
                nameParams.leftMargin = dp(4);
                row.addView(parameter.name, nameParams);
                TextView remove = actionButton("×", false);
                remove.setOnClickListener(v -> { parameters.remove(index); renderParameters[0].run(); });
                LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(dp(38), dp(42));
                removeParams.leftMargin = dp(4);
                row.addView(remove, removeParams);
                parameterPanel.addView(row, spaced(0, 0, 0, 4));
            }
        };
        renderParameters[0].run();
        TextView addParameter = actionButton("＋ Añadir parámetro", false);
        addParameter.setOnClickListener(v -> {
            if (parameters.size() >= CBlockProgram.MAX_FUNCTION_PARAMETERS) {
                Toast.makeText(this, "Una función visual admite hasta 12 parámetros.", Toast.LENGTH_SHORT).show();
                return;
            }
            EditText input = editText("parameter_" + (parameters.size() + 1), "Nombre del parámetro");
            input.setSingleLine(true);
            Spinner type = new Spinner(this);
            type.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, parameterTypes));
            parameters.add(new CBlockParameterEditor(input, type));
            renderParameters[0].run();
        });
        form.addView(addParameter, spaced(0, 0, 0, 2));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Función reutilizable")
                .setMessage("La función queda disponible en el catálogo de llamadas y se compila junto con tu programa.")
                .setView(scroll).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String functionName = name.getText().toString().trim();
            if (!functionName.matches("[A-Za-z_][A-Za-z0-9_]{0,31}")) {
                Toast.makeText(this, "Usa un identificador C válido para la función.", Toast.LENGTH_LONG).show();
                return;
            }
            List<CBlockProgram.FunctionParameter> saved = new ArrayList<>();
            java.util.HashSet<String> parameterNames = new java.util.HashSet<>();
            for (CBlockParameterEditor parameter : parameters) {
                String parameterName = parameter.name.getText().toString().trim();
                if (!parameterName.matches("[A-Za-z_][A-Za-z0-9_]{0,31}") || !parameterNames.add(parameterName)) {
                    Toast.makeText(this, "Cada parámetro necesita un nombre C válido y único.", Toast.LENGTH_LONG).show();
                    return;
                }
                saved.add(new CBlockProgram.FunctionParameter(parameterName, String.valueOf(parameter.type.getSelectedItem())));
            }
            block.setValues(functionName, String.valueOf(returnType.getSelectedItem()), "", "", "");
            block.setFunctionParameters(saved);
            persistProject(); renderCBlockWorkspace(); dialog.dismiss();
        }));
        dialog.show();
    }

    private void editCBlockCall(CBlockProgram.Block block, boolean result) {
        LinearLayout form = column();
        form.setPadding(dp(12), dp(5), dp(12), dp(3));
        EditText destination = result ? editText(block.getA(), "Variable de destino") : null;
        if (result) {
            destination.setSingleLine(true);
            form.addView(text("Guardar el resultado en una variable declarada", 10, MUTED, true), spaced(0, 0, 0, 2));
            form.addView(destination, spaced(0, 0, 0, 6));
        }
        String initialFunction = result ? block.getB() : block.getA();
        String initialTextArguments = result ? block.getC() : block.getB();
        EditText function = editText(initialFunction, "Nombre de la función C");
        function.setSingleLine(true);
        form.addView(text("Función C", 10, MUTED, true), spaced(0, 0, 0, 2));
        form.addView(function, spaced(0, 0, 0, 6));

        List<String> rawSignatures = availableCBlockFunctions();
        java.util.LinkedHashMap<String, CBlockFunctionSignature> byName = new java.util.LinkedHashMap<>();
        List<String> options = new ArrayList<>();
        options.add("Elegir función del SDK o del proyecto…");
        for (String raw : rawSignatures) {
            try {
                CBlockFunctionSignature parsed = CBlockFunctionSignature.parse(raw);
                if (parsed == null || parsed.getParameters().size() > CBlockProgram.MAX_CALL_ARGUMENTS) continue;
                byName.put(parsed.getName(), parsed);
                options.add(raw);
            } catch (IllegalArgumentException ignored) { }
        }
        Spinner picker = new Spinner(this);
        picker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
        int selected = 0;
        for (int i = 1; i < options.size(); i++) {
            CBlockFunctionSignature candidate = CBlockFunctionSignature.parse(options.get(i));
            if (candidate != null && candidate.getName().equals(initialFunction)) { selected = i; break; }
        }
        picker.setSelection(selected);
        form.addView(text("Catálogo · selecciona una firma y verás cada parámetro", 10, MUTED, true), spaced(0, 0, 0, 2));
        form.addView(picker, spaced(0, 0, 0, 7));

        LinearLayout argumentsPanel = column();
        argumentsPanel.setPadding(dp(8), dp(7), dp(8), dp(3));
        argumentsPanel.setBackground(drawable(0xFF191629, 1));
        form.addView(argumentsPanel, spaced(0, 2, 0, 0));

        List<String> initialArguments;
        try {
            initialArguments = block.getCallArguments().isEmpty()
                    ? CBlockFunctionSignature.splitArguments(initialTextArguments)
                    : new ArrayList<>(block.getCallArguments());
        } catch (IllegalArgumentException malformedLegacyArguments) {
            initialArguments = new ArrayList<>();
        }
        final List<String> savedArguments = new ArrayList<>(initialArguments);
        final Map<String, List<String>> argumentsByFunction = new LinkedHashMap<>();
        if (!initialFunction.isEmpty()) argumentsByFunction.put(initialFunction, new ArrayList<>(initialArguments));
        final List<EditText> argumentInputs = new ArrayList<>();
        final List<Boolean> optionalInputs = new ArrayList<>();
        final CBlockFunctionSignature[] displayedSignature = {findCBlockSignature(byName, initialFunction)};
        final String[] displayedFunction = {initialFunction};
        final boolean[] rendering = {false};
        final int[] fixedArgumentCount = {0};

        Runnable[] renderArguments = new Runnable[1];
        renderArguments[0] = () -> {
            if (rendering[0]) return;
            rendering[0] = true;
            argumentInputs.clear(); optionalInputs.clear(); argumentsPanel.removeAllViews();
            CBlockFunctionSignature signature = displayedSignature[0];
            if (signature == null) {
                fixedArgumentCount[0] = 0;
                argumentsPanel.addView(text("Argumentos C (separados por coma)", 10, MUTED, true));
                EditText raw = editText(String.join(", ", savedArguments), "Ej.: x, GBA_RGB(31, 8, 4), \"texto\"");
                raw.setSingleLine(true);
                argumentsPanel.addView(raw, spaced(0, 3, 0, 6));
                argumentInputs.add(raw); optionalInputs.add(false);
                argumentsPanel.setTag("manual");
                rendering[0] = false;
                return;
            }

            List<CBlockFunctionSignature.Parameter> parameters = signature.getParameters();
            fixedArgumentCount[0] = 0;
            boolean variadic = false;
            for (CBlockFunctionSignature.Parameter parameter : parameters) {
                if (parameter.isVariadic()) { variadic = true; continue; }
                int index = fixedArgumentCount[0]++;
                String initial = index < savedArguments.size() ? savedArguments.get(index) : parameter.suggestedValue();
                addCBlockArgumentField(argumentsPanel, argumentInputs, optionalInputs, parameter.label(index + 1), initial, false);
            }
            if (fixedArgumentCount[0] == 0 && !variadic) {
                argumentsPanel.addView(text("Esta función no requiere parámetros.", 10, MUTED, false), spaced(0, 0, 0, 5));
            }
            if (variadic) {
                int optionalCount = Math.max(1, savedArguments.size() - fixedArgumentCount[0]);
                optionalCount = Math.min(optionalCount, CBlockProgram.MAX_CALL_ARGUMENTS - fixedArgumentCount[0]);
                for (int index = 0; index < optionalCount; index++) {
                    String initial = fixedArgumentCount[0] + index < savedArguments.size()
                            ? savedArguments.get(fixedArgumentCount[0] + index) : "";
                    addCBlockArgumentField(argumentsPanel, argumentInputs, optionalInputs,
                            "Argumento variable opcional " + (index + 1), initial, true);
                }
                TextView addArgument = actionButton("＋ argumento opcional", false);
                addArgument.setOnClickListener(v -> {
                    if (argumentInputs.size() >= CBlockProgram.MAX_CALL_ARGUMENTS) {
                        Toast.makeText(this, "Una llamada admite hasta 16 argumentos.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    addCBlockArgumentField(argumentsPanel, argumentInputs, optionalInputs,
                            "Argumento variable opcional " + (argumentInputs.size() - fixedArgumentCount[0] + 1), "", true);
                });
                argumentsPanel.addView(addArgument, spaced(0, 0, 0, 6));
            }
            argumentsPanel.setTag("typed");
            rendering[0] = false;
        };
        renderArguments[0].run();
        picker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position <= 0 || position >= options.size()) return;
                String raw = options.get(position);
                CBlockFunctionSignature selectedSignature = CBlockFunctionSignature.parse(raw);
                if (selectedSignature == null) return;
                if (displayedFunction[0].equals(selectedSignature.getName())) {
                    savedArguments.clear();
                    for (int i = 0; i < argumentInputs.size(); i++) savedArguments.add(argumentInputs.get(i).getText().toString().trim());
                } else {
                    if (!displayedFunction[0].isEmpty()) {
                        List<String> currentValues = new ArrayList<>();
                        for (int i = 0; i < argumentInputs.size(); i++) currentValues.add(argumentInputs.get(i).getText().toString().trim());
                        argumentsByFunction.put(displayedFunction[0], currentValues);
                    }
                    savedArguments.clear();
                    List<String> remembered = argumentsByFunction.get(selectedSignature.getName());
                    if (remembered != null) savedArguments.addAll(remembered);
                }
                displayedFunction[0] = selectedSignature.getName();
                displayedSignature[0] = selectedSignature;
                function.setText(selectedSignature.getName());
                renderArguments[0].run();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        new AlertDialog.Builder(this).setTitle("Llamar función C")
                .setMessage("Elige una función del SDK o de tus archivos C. Cada entrada muestra el tipo y nombre de su parámetro; acepta valores, variables y expresiones C.")
                .setView(scroll).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String functionName = function.getText().toString().trim();
                    if (functionName.isEmpty()) {
                        Toast.makeText(this, "Indica una función C.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    List<String> values = new ArrayList<>();
                    if ("manual".equals(argumentsPanel.getTag())) {
                        try {
                            values.addAll(CBlockFunctionSignature.splitArguments(argumentInputs.get(0).getText().toString()));
                        } catch (IllegalArgumentException invalid) {
                            Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                            return;
                        }
                    } else {
                        for (int i = 0; i < argumentInputs.size(); i++) {
                            String value = argumentInputs.get(i).getText().toString().trim();
                            if (!optionalInputs.get(i) || !value.isEmpty()) values.add(value);
                        }
                    }
                    if (values.size() > CBlockProgram.MAX_CALL_ARGUMENTS) {
                        Toast.makeText(this, "Una llamada admite hasta 16 argumentos.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    StringBuilder legacy = new StringBuilder();
                    for (int i = 0; i < values.size(); i++) {
                        if (i > 0) legacy.append(", ");
                        legacy.append(values.get(i));
                    }
                    if (result) block.setValues(destination.getText().toString().trim(), functionName, legacy.toString(), "", "");
                    else block.setValues(functionName, legacy.toString(), "", "", "");
                    block.setCallArguments(values);
                    persistProject(); renderCBlockWorkspace();
                }).show();
    }

    private void addCBlockArgumentField(LinearLayout panel, List<EditText> inputs,
                                        List<Boolean> optional, String label, String value, boolean isOptional) {
        panel.addView(text(label, 10, MUTED, true), spaced(0, 2, 0, 1));
        EditText input = editText(value, "Expresión C breve");
        input.setSingleLine(true);
        panel.addView(input, spaced(0, 0, 0, 4));
        inputs.add(input); optional.add(isOptional);
    }

    private CBlockFunctionSignature findCBlockSignature(Map<String, CBlockFunctionSignature> signatures, String name) {
        return signatures.get(name);
    }

    private String[] blockFieldLabels(CBlockProgram.Type type) {
        switch (type) {
            case VARIABLE: return new String[]{"Nombre C", "Valor inicial"};
            case ARRAY: return new String[]{"Nombre C", "Elementos (1–4096)"};
            case ARRAY_SET: return new String[]{"Array declarado", "Índice", "Valor entero"};
            case ARRAY_GET: return new String[]{"Variable de destino", "Array declarado", "Índice"};
            case ARRAY_LENGTH: return new String[]{"Variable de destino", "Array declarado"};
            case STRUCT: return new String[]{"Nombre del tipo C"};
            case STRUCT_FIELD: return new String[]{"Tipo entero", "Nombre del campo"};
            case STRUCT_VARIABLE: return new String[]{"Nombre de instancia", "Tipo definido"};
            case STRUCT_ARRAY: return new String[]{"Nombre del array", "Tipo definido", "Cantidad de registros"};
            case STRUCT_SET: return new String[]{"Instancia", "Campo", "Valor entero"};
            case STRUCT_GET: return new String[]{"Variable de destino", "Instancia", "Campo"};
            case STRUCT_ARRAY_SET: return new String[]{"Array", "Índice", "Campo", "Valor entero"};
            case STRUCT_ARRAY_GET: return new String[]{"Variable de destino", "Array", "Índice", "Campo"};
            case CLEAR: return new String[]{"Color (GBA_RGB 0–31)"};
            case DRAW_SCENE: return new String[]{"Escena del proyecto"};
            case PIXEL: return new String[]{"X", "Y", "Color"};
            case RECT: return new String[]{"X", "Y", "Ancho", "Alto", "Color"};
            case LINE: return new String[]{"X inicial", "Y inicial", "X final", "Y final", "Color"};
            case TEXT: return new String[]{"X", "Y", "Texto", "Color", "Escala"};
            case SET: return new String[]{"Variable declarada", "Nuevo valor"};
            case ADD: return new String[]{"Variable declarada", "Cantidad"};
            case IF_BUTTON: return new String[]{"Botón sostenido"};
            case ON_BUTTON_PRESSED: return new String[]{"Botón · evento de pulsación única"};
            case IF_COMPARE: return new String[]{"Izquierda", "Comparación", "Derecha"};
            case REPEAT: return new String[]{"Veces"};
            case FOR: return new String[]{"Variable de índice nueva", "Inicio", "Límite exclusivo", "Paso (+/-)"};
            case RETURN: return new String[]{"Valor o expresión C · vacío para void"};
            case LOG: return new String[]{"Mensaje"};
            default: return new String[0];
        }
    }

    private int[] blockFieldSlots(CBlockProgram.Type type) {
        switch (type) {
            case VARIABLE: case ARRAY: return new int[]{0, 1};
            case STRUCT: return new int[]{0};
            case STRUCT_FIELD: case STRUCT_VARIABLE: return new int[]{0, 1};
            case STRUCT_ARRAY: return new int[]{0, 1, 2};
            case STRUCT_SET: case STRUCT_GET: return new int[]{0, 1, 2};
            case STRUCT_ARRAY_SET: case STRUCT_ARRAY_GET: return new int[]{0, 1, 2, 3};
            case ON_START: return new int[0];
            case CLEAR: case DRAW_SCENE: case REPEAT: case LOG: case RETURN: return new int[]{0};
            case ARRAY_SET: case ARRAY_GET: return new int[]{0, 1, 2};
            case ARRAY_LENGTH: return new int[]{0, 1};
            case FOR: return new int[]{0, 1, 2, 3};
            case PIXEL: case SET: case ADD: return new int[]{0, 1, 2};
            case RECT: case LINE: case TEXT: return new int[]{0, 1, 2, 3, 4};
            case IF_BUTTON: return new int[]{0};
            case IF_COMPARE: return new int[]{0, 1, 2};
            default: return new int[0];
        }
    }

    private List<String> availableCBlockFunctions() {
        java.util.LinkedHashMap<String, String> functions = new java.util.LinkedHashMap<>();
        for (String source : project.getCFiles().values()) {
            functions.putAll(CCompletionEngine.extractFunctionSignatures(source));
        }
        for (String header : new String[]{"gba.h", "stdlib.h", "string.h"}) {
            try (InputStream input = getAssets().open("gba-sdk/include/" + header)) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[2048]; int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                functions.putAll(CCompletionEngine.extractFunctionSignatures(new String(output.toByteArray(), StandardCharsets.UTF_8)));
            } catch (Exception ignored) { }
        }
        try {
            functions.putAll(CCompletionEngine.extractFunctionSignatures(studio.gba.core.GbaCProjectAssets.generate(project).header));
        } catch (RuntimeException ignored) { }
        for (CBlockProgram.Block block : project.getCBlockProgram().getBlocks()) {
            if (block.getType() != CBlockProgram.Type.FUNCTION || block.getA().trim().isEmpty()) continue;
            StringBuilder signature = new StringBuilder(block.getA()).append('(');
            if (block.getFunctionParameters().isEmpty()) signature.append("void");
            for (int i = 0; i < block.getFunctionParameters().size(); i++) {
                if (i > 0) signature.append(", ");
                CBlockProgram.FunctionParameter parameter = block.getFunctionParameters().get(i);
                signature.append(parameter.getType()).append(' ').append(parameter.getName());
            }
            functions.put(block.getA(), signature.append(')').toString());
        }
        return new ArrayList<>(functions.values());
    }

    private void showGeneratedC() {
        showGeneratedC(0);
    }

    private void showGeneratedC(int focusLine) {
        String source;
        try { source = new CBlockCompiler().compile(project); }
        catch (RuntimeException invalid) {
            Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        EditText code = editText(source, "C generado");
        code.setTextSize(10);
        code.setTypeface(Typeface.MONOSPACE);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setKeyListener(null);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(code, new ScrollView.LayoutParams(-1, dp(440)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("C generado · blocks_generated.c")
                .setMessage("Este C se compila junto a tus archivos del proyecto al probar o exportar.")
                .setView(scroll).setPositiveButton("Cerrar", null).create();
        dialog.setOnShowListener(ignored -> {
            if (focusLine > 0) {
                code.setSelection(offsetForLine(source, focusLine));
                scroll.post(() -> scroll.scrollTo(0, dp(Math.max(0, focusLine - 4) * 16)));
            }
        });
        dialog.show();
    }

    private void addCEditorCompletions(CodeEditorView editor, GameProject sourceProject) {
        java.util.LinkedHashSet<String> symbols = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> projectSymbols = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> projectAssetSymbols = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> headers = new java.util.LinkedHashSet<>(java.util.Arrays.asList(
                "gba.h", "gba_project_assets.h", "stdbool.h", "stddef.h", "stdarg.h", "stdio.h", "stdint.h", "stdlib.h", "string.h"));
        java.util.LinkedHashMap<String, String> functions = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> projectFunctions = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> projectAssetFunctions = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Map<String, String>> sdkStructures = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Map<String, String>> projectStructures = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> sdkVariables = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> projectVariables = new java.util.LinkedHashMap<>();
        for (String source : sourceProject.getCFiles().values()) {
            projectSymbols.addAll(CCompletionEngine.extractIdentifiers(source));
            projectFunctions.putAll(CCompletionEngine.extractFunctionSignatures(source));
            projectStructures.putAll(CCompletionEngine.extractStructureMembers(source));
            projectVariables.putAll(CCompletionEngine.extractVariableTypes(source));
        }
        for (String filename : sourceProject.getCFiles().keySet()) {
            if (filename.toLowerCase(java.util.Locale.ROOT).endsWith(".h")) headers.add(filename);
        }
        for (String sdkHeader : new String[]{"gba.h", "stdbool.h", "stddef.h", "stdarg.h", "stdio.h", "stdint.h", "stdlib.h", "string.h"}) {
            try (InputStream input = getAssets().open("gba-sdk/include/" + sdkHeader)) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[2048];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                String contents = new String(output.toByteArray(), StandardCharsets.UTF_8);
                symbols.addAll(CCompletionEngine.extractIdentifiers(contents));
                functions.putAll(CCompletionEngine.extractFunctionSignatures(contents));
                sdkStructures.putAll(CCompletionEngine.extractStructureMembers(contents));
                sdkVariables.putAll(CCompletionEngine.extractVariableTypes(contents));
            } catch (Exception ignored) {
                // A missing optional header does not disable suggestions from the bundled SDK catalog.
            }
        }
        try {
            String generated = studio.gba.core.GbaCProjectAssets.generate(sourceProject).header;
            projectAssetSymbols.addAll(CCompletionEngine.extractIdentifiers(generated));
            projectAssetFunctions.putAll(CCompletionEngine.extractFunctionSignatures(generated));
            sdkStructures.putAll(CCompletionEngine.extractStructureMembers(generated));
            sdkVariables.putAll(CCompletionEngine.extractVariableTypes(generated));
        } catch (RuntimeException ignored) {
            // Keep the built-in SDK completions even for projects with oversized artwork.
        }
        editor.addCompletionSymbols(symbols);
        editor.addFunctionSignatures(functions);
        editor.addIncludeHeaders(headers);
        editor.setProjectCompletionIndex(projectSymbols, projectFunctions);
        editor.setProjectAssetIndex(projectAssetSymbols, projectAssetFunctions);
        editor.setSdkTypeIndex(sdkStructures, sdkVariables);
        editor.setProjectTypeIndex(projectStructures, projectVariables);
    }

    private void refreshProjectCompletions(CodeEditorView editor, GameProject sourceProject) {
        java.util.LinkedHashSet<String> symbols = new java.util.LinkedHashSet<>();
        java.util.LinkedHashMap<String, String> functions = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Map<String, String>> structures = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> variableTypes = new java.util.LinkedHashMap<>();
        for (String source : sourceProject.getCFiles().values()) {
            symbols.addAll(CCompletionEngine.extractIdentifiers(source));
            functions.putAll(CCompletionEngine.extractFunctionSignatures(source));
            structures.putAll(CCompletionEngine.extractStructureMembers(source));
            variableTypes.putAll(CCompletionEngine.extractVariableTypes(source));
        }
        editor.setProjectCompletionIndex(symbols, functions);
        editor.setProjectTypeIndex(structures, variableTypes);
    }

    private void scheduleCAnalysis() {
        if (pendingCAnalysis != null) cAnalysisHandler.removeCallbacks(pendingCAnalysis);
        pendingCAnalysis = this::analyzeCProject;
        cAnalysisHandler.postDelayed(pendingCAnalysis, 360);
    }

    private void analyzeCProject() {
        if (codeDiagnosticsList == null || project == null || project.isCBlocksEnabled()) return;
        List<CCodeAnalyzer.Diagnostic> diagnostics = CCodeAnalyzer.analyze(project.getCFiles(),
                "gba.h,stdbool.h,stdarg.h,stddef.h,stdio.h,stdint.h,stdlib.h,string.h");
        codeDiagnosticsList.removeAllViews();
        TextView heading = text("ANÁLISIS C · " + diagnostics.size() + " aviso(s)", 9, MINT, true);
        codeDiagnosticsList.addView(heading, spaced(0, 0, 0, 3));
        CodeEditorView activeEditor = codeEditorView;
        if (activeEditor != null) {
            List<CCodeAnalyzer.Diagnostic> activeFile = new ArrayList<>();
            for (CCodeAnalyzer.Diagnostic diagnostic : diagnostics) if (diagnostic.file.equals(selectedCFile)) activeFile.add(diagnostic);
            activeEditor.setDiagnostics(activeFile);
        }
        if (diagnostics.isEmpty()) {
            codeDiagnosticsList.addView(text("✓ Sin problemas de sintaxis o compatibilidad detectados.", 10, MINT, false), spaced(0, 0, 0, 2));
        } else {
            int count = Math.min(12, diagnostics.size());
            for (int i = 0; i < count; i++) {
                CCodeAnalyzer.Diagnostic item = diagnostics.get(i);
                int color = item.severity == CCodeAnalyzer.Severity.ERROR ? 0xFFFF9184
                        : item.severity == CCodeAnalyzer.Severity.WARNING ? 0xFFFFCB73 : MUTED;
                TextView row = text(item.severity + "  " + item.code + "  " + item.file + ":" + item.line + ":" + item.column + "  " + item.message, 10, color, false);
                row.setPadding(dp(4), dp(4), dp(4), dp(4));
                row.setOnClickListener(v -> {
                    selectedCFile = item.file;
                    showEditor(5);
                    if (codeEditorView != null) codeEditorView.post(() -> {
                        String source = codeEditorView.getText().toString();
                        int lineStart = offsetForLine(source, item.line);
                        codeEditorView.requestFocus();
                        codeEditorView.setSelection(Math.min(source.length(), lineStart + Math.max(0, item.column - 1)));
                    });
                });
                codeDiagnosticsList.addView(row, spaced(0, 0, 0, 2));
            }
            if (diagnostics.size() > count) codeDiagnosticsList.addView(text("… y " + (diagnostics.size() - count) + " más. Compila para obtener el diagnóstico completo de TinyCC.", 9, MUTED, false));
        }
        View parent = (View) codeDiagnosticsList.getParent();
        parent.setVisibility(View.VISIBLE);
    }

    private void compileCProject(TextView button) {
        if (compilingRom) return;
        final GameProject sourceProject = project;
        final String sourceSnapshot;
        final GameProject snapshot;
        try {
            sourceSnapshot = codec.encode(sourceProject);
            snapshot = codec.decode(sourceSnapshot);
        }
        catch (RuntimeException error) { showCodeDiagnostic(error); return; }
        compilingRom = true;
        button.setEnabled(false);
        if (codeDiagnosticView != null) {
            codeDiagnosticView.setText("Compilando el proyecto C para ARM7TDMI…");
            codeDiagnosticView.setVisibility(View.VISIBLE);
            codeDiagnosticView.setOnClickListener(null);
        }
        new Thread(() -> {
            Throwable failure = null;
            byte[] rom = null;
            try { rom = GbaCCompiler.compile(this, snapshot); }
            catch (Throwable error) { failure = error; }
            final Throwable compileFailure = failure;
            final int romLength = rom == null ? 0 : rom.length;
            runOnUiThread(() -> {
                compilingRom = false;
                button.setEnabled(true);
                if (!isCurrentProject(sourceProject) || !isCodeEditorVisible()) return;
                if (!isCurrentProjectSnapshot(sourceProject, sourceSnapshot)) {
                    if (codeDiagnosticView != null) {
                        codeDiagnosticView.setText("El proyecto cambió durante la compilación. Vuelve a compilar la versión actual.");
                        codeDiagnosticView.setTextColor(0xFFFFD28C);
                        codeDiagnosticView.setVisibility(View.VISIBLE);
                        codeDiagnosticView.setOnClickListener(null);
                    }
                    return;
                }
                if (compileFailure != null) showCodeDiagnostic(compileFailure);
                else {
                    if (isCodeEditorVisible() && codeDiagnosticView != null) {
                        codeDiagnosticView.setText("✓ Compilación correcta · ROM de " + (romLength / (1024 * 1024)) + " MiB. Pulsa Probar para ejecutarla en mGBA.");
                        codeDiagnosticView.setTextColor(MINT);
                        codeDiagnosticView.setVisibility(View.VISIBLE);
                        codeDiagnosticView.setOnClickListener(null);
                    }
                    if (isCurrentProject(sourceProject)) Toast.makeText(this, "Compilación C correcta.", Toast.LENGTH_SHORT).show();
                }
            });
        }, "gba-c-compile-check").start();
    }

    private void showCodeDiagnostic(Throwable error) {
        String message = error == null || error.getMessage() == null ? "Error de compilación C." : error.getMessage();
        TextView diagnostic = codeDiagnosticView;
        if (!isCodeEditorVisible() || diagnostic == null) {
            if (isFinishing() || isDestroyed()) return;
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            return;
        }
        diagnostic.setText("✕ " + message);
        diagnostic.setTextColor(0xFFFFB6A8);
        diagnostic.setVisibility(View.VISIBLE);
        diagnostic.setOnClickListener(null);
        Matcher generatedMatcher = Pattern.compile("blocks_generated\\.c:(?:\\s*line\\s*)?(\\d+)").matcher(message);
        if (project.isCBlocksEnabled() && generatedMatcher.find()) {
            final int generatedLine;
            try { generatedLine = Math.max(1, Integer.parseInt(generatedMatcher.group(1))); }
            catch (NumberFormatException invalid) { return; }
            diagnostic.setText(message + "\nToca para revisar el C generado, línea " + generatedLine + ".");
            diagnostic.setOnClickListener(v -> showGeneratedC(generatedLine));
            return;
        }
        for (String filename : project.getCFiles().keySet()) {
            Matcher matcher = Pattern.compile(Pattern.quote(filename) + ":(?:\\s*line\\s*)?(\\d+)").matcher(message);
            if (!matcher.find()) continue;
            final int line;
            try { line = Math.max(1, Integer.parseInt(matcher.group(1))); }
            catch (NumberFormatException invalid) { continue; }
            final String targetFile = filename;
            diagnostic.setOnClickListener(v -> {
                selectedCFile = targetFile;
                showEditor(5);
                if (codeEditorView != null) codeEditorView.post(() -> {
                    int offset = offsetForLine(codeEditorView.getText().toString(), line);
                    codeEditorView.requestFocus();
                    codeEditorView.setSelection(offset);
                });
            });
            diagnostic.setText(message + "\nToca para abrir " + filename + ", línea " + line + ".");
            break;
        }
    }

    private void promptGbaBreakpoint(GbaEmulatorView game, TextView button) {
        EditText address = editText("08000100", "Dirección hexadecimal, por ejemplo 08000100");
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new AlertDialog.Builder(this).setTitle("Breakpoint de CPU GBA").setMessage("Dirección ARM/Thumb (sin 0x también se acepta).")
                .setView(address).setNegativeButton("Cancelar", null)
                .setPositiveButton("Añadir / quitar", (dialog, which) -> {
                    try {
                        int value = parseGbaAddress(address.getText().toString());
                        if (!game.toggleBreakpoint(value)) {
                            Toast.makeText(this, "El depurador admite hasta 32 breakpoints.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        button.setText(game.hasBreakpoint(value) ? "− BP " + String.format(java.util.Locale.ROOT, "%08X", value) : "＋ Breakpoint");
                        Toast.makeText(this, "Breakpoint " + (game.hasBreakpoint(value) ? "activado" : "quitado")
                                + " · 0x" + String.format(java.util.Locale.ROOT, "%08X", value), Toast.LENGTH_SHORT).show();
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void promptGbaMemoryRead(GbaEmulatorView game) {
        LinearLayout form = column();
        EditText address = editText("02000000", "Dirección hexadecimal, por ejemplo 02000000");
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        Spinner width = new Spinner(this);
        width.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Byte · 8 bits", "Halfword · 16 bits", "Word · 32 bits"}));
        form.addView(address, spaced(0, 5, 0, 4));
        form.addView(width, spaced(0, 0, 0, 3));
        new AlertDialog.Builder(this).setTitle("Leer memoria mGBA").setMessage("Lectura de bus en la dirección elegida.")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Leer", (dialog, which) -> {
                    try {
                        int location = parseGbaAddress(address.getText().toString());
                        int bytes = width.getSelectedItemPosition() == 0 ? 1 : width.getSelectedItemPosition() == 1 ? 2 : 4;
                        game.readMemory(location, bytes, value -> Toast.makeText(this,
                                String.format(java.util.Locale.ROOT, "[0x%08X] = 0x%0" + (bytes * 2) + "X", location, value),
                                Toast.LENGTH_LONG).show());
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private static int parseGbaAddress(String text) {
        String value = text == null ? "" : text.trim().replace("_", "");
        if (value.startsWith("0x") || value.startsWith("0X")) value = value.substring(2);
        try {
            long parsed = Long.parseLong(value, 16);
            if (value.isEmpty() || parsed > 0x0FFFFFFFL) throw new NumberFormatException();
            return (int) parsed;
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Escribe una dirección hexadecimal entre 00000000 y 0FFFFFFF.");
        }
    }

    private static int offsetForLine(String source, int targetLine) {
        int line = 1;
        for (int i = 0; i < source.length(); i++) {
            if (line == targetLine) return i;
            if (source.charAt(i) == '\n') line++;
        }
        return source.length();
    }

    private void showGbaSdkHelp() {
        String help = "Entrada: void game_main(void).\n\n"
                + "Pantalla 240 × 160, color RGB de 0 a 31:\n"
                + "gba_clear(color) · gba_pixel(x,y,color) · gba_rect(x,y,w,h,color)\n"
                + "gba_line(x0,y0,x1,y1,color) · gba_blit(x,y,w,h,pixels)\n"
                + "gba_text(x,y,text,color,scale) · GBA_RGB(r,g,b)\n\n"
                + "Controles: gba_keys() y las constantes GBA_KEY_A/B, SELECT, START, RIGHT, LEFT, UP, DOWN, R y L.\n"
                + "Usa gba_wait_vblank() una vez por cuadro o gba_delay(frames).\n\n"
                + "Consola de depuración: printf()/puts()/putchar() escriben stdout en Probar; snprintf() formatea a un buffer. Admite %s, %c, %d/%i, %u, %o, %x/%X, %b/%B, %p, %% y anchura/precisión; no hay formato flotante, entrada ni archivos stdio. gba_debug_log()/gba_debug_value() agregan trazas al mismo panel.\n\n"
                + "Incluye malloc/calloc/realloc/free con heap de bloques coalescentes de 63 KiB y métricas gba_heap_free()/gba_heap_largest_free(), funciones básicas de string.h, rand/srand y trazas gba_debug_log()/gba_debug_value(). gba_fs_mount() abre una unidad de archivos SRAM con hasta 32 rutas y 4080 bytes de datos/metadatos; reserva un slot SRAM solo para ese volumen y no lo compartas con gba_save_* mientras esté montado. gba_fs_format() borra el slot elegido. Las escrituras y borrados se guardan con checksum y copia alterna. Ocho tareas cooperativas por cuadro permiten pausar y reanudar callbacks; Bloques C llama gba_tasks_update() automáticamente. Son callbacks, no hilos. El compositor administra cuatro ventanas con foco, apilado, minimizar/restaurar, movimiento, tamaño y callbacks dibujados en orden. Bloques C declara arrays enteros y arrays fijos de estructuras numéricas; los accesos por índice comprueban límites y comparten un presupuesto de 32 KiB. También ofrece bucles for con paso positivo o negativo. Añade archivos .c/.h con + e incluye cabeceras con comillas, por ejemplo #include \"juego.h\". gba_project_assets.h ofrece gba_draw_project_scene(indice), tiles, escenas, sprites y ciclos; gba_draw_project_tile()/gba_draw_project_sprite() también dibujan recursos sueltos. Usa Pausar, Cuadro y Seguir en mGBA para inspeccionar el avance. Algún archivo .c define game_main(). Solo enteros o punto fijo: sin FPU ni sistema operativo de escritorio.";
        new AlertDialog.Builder(this).setTitle("Ayuda del SDK GBA")
                .setMessage(help).setPositiveButton("Cerrar", null).show();
    }

    private void chooseCFile() {
        Map<String, String> files = project.getCFiles();
        String[] names = files.keySet().toArray(new String[0]);
        int selected = 0;
        for (int i = 0; i < names.length; i++) if (names[i].equals(selectedCFile)) selected = i;
        new AlertDialog.Builder(this).setTitle("Archivos del proyecto")
                .setSingleChoiceItems(names, selected, (dialog, which) -> {
                    selectedCFile = names[which];
                    dialog.dismiss();
                    showEditor(5);
                }).setNegativeButton("Cerrar", null).show();
    }

    private void promptAddCFile() {
        EditText name = editText("game.c", "Nombre · game.c o game.h");
        name.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Añadir archivo C")
                .setMessage("Incluye cabeceras propias desde un archivo .c con #include \"archivo.h\".")
                .setView(name).setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear", (dialog, which) -> {
                    try {
                        String filename = name.getText().toString().trim();
                        project.addCFile(filename);
                        selectedCFile = filename;
                        persistProject();
                        showEditor(5);
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void removeSelectedCFile() {
        if ("main.c".equals(selectedCFile)) {
            Toast.makeText(this, "main.c es el punto de entrada y no se puede borrar.", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Eliminar " + selectedCFile + "?")
                .setMessage("También se quitará del siguiente enlace C.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Eliminar", (dialog, which) -> {
                    project.removeCFile(selectedCFile);
                    selectedCFile = "main.c";
                    persistProject();
                    showEditor(5);
                }).show();
    }

    private void buildSceneSection(LinearLayout body) {
        GameScene scene = currentScene();
        if (scene == null) return;

        LinearLayout sceneControls = row();
        TextView chooseScene = actionButton(scenePickerLabel(scene), false);
        chooseScene.setTextSize(7);
        chooseScene.setSingleLine(true);
        chooseScene.setEllipsize(TextUtils.TruncateAt.END);
        chooseScene.setContentDescription("Cambiar escena: " + scene.getName());
        chooseScene.setOnClickListener(v -> showScenePicker());
        sceneControls.addView(chooseScene, new LinearLayout.LayoutParams(0, dp(40), 1));

        TextView rename = sceneIconButton("✎", "Renombrar escena", this::renameScene);
        TextView start = sceneIconButton("★", scene.getId().equals(project.getStartSceneId()) ? "Escena inicial" : "Hacer escena inicial", () -> {
            project.setStartSceneId(scene.getId());
            persistProject();
            refreshEditor();
        });
        start.setBackground(drawable(scene.getId().equals(project.getStartSceneId()) ? ACCENT : PANEL_LIGHT, 1));
        start.setTextColor(scene.getId().equals(project.getStartSceneId()) ? INK : WHITE);
        TextView add = sceneIconButton("＋", "Añadir escena", this::addScene);
        TextView delete = sceneIconButton("−", "Eliminar escena", () -> confirmDeleteScene(scene));
        delete.setTextColor(0xFFFFA0A0);
        for (TextView control : new TextView[]{rename, start, add, delete}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(36), dp(40));
            params.leftMargin = dp(4);
            sceneControls.addView(control, params);
        }
        body.addView(sceneControls, new LinearLayout.LayoutParams(-1, dp(40)));
        addMapViewportControls(body, scene);

        sceneCanvas = new PixelCanvasView(this);
        sceneCanvas.setBackground(drawable(0xFF110D22, 1));
        sceneCanvas.setContentDescription("Lienzo de " + scene.getName() + ". Arrastra un elemento para moverlo.");
        sceneCanvas.setScene(scene, project, selectedObjectId, new PixelCanvasView.Listener() {
            @Override public void onPlace(int x, int y) {
                if (pendingPlacementKind == null) {
                    Toast.makeText(MainActivity.this, "Elige un tipo de elemento abajo y luego toca el lienzo.", Toast.LENGTH_SHORT).show();
                    return;
                }
                GameObject created = GameObject.create(pendingPlacementKind, x, y);
                scene.getObjects().add(created);
                created.setX(Math.min(Math.max(0, scene.getMapPixelWidth() - created.getWidth()), x));
                created.setY(Math.min(Math.max(0, scene.getMapPixelHeight() - created.getHeight()), y));
                selectedObjectId = created.getId();
                pendingPlacementKind = null;
                persistProject();
                refreshEditor();
            }
            @Override public void onSelect(GameObject object) {
                selectedObjectId = object.getId();
                pendingPlacementKind = null;
                refreshEditor();
            }
            @Override public void onMove(GameObject object, int x, int y) {
                object.setX(Math.min(Math.max(0, scene.getMapPixelWidth() - object.getWidth()), x));
                object.setY(Math.min(Math.max(0, scene.getMapPixelHeight() - object.getHeight()), y));
                if (sceneCanvas != null) sceneCanvas.invalidate();
            }
            @Override public boolean isTilePaintMode() { return false; }
            @Override public void onPaintTile(int column, int row) { }
            @Override public void onTileStrokeComplete() { }
        }, clampMapViewportX(scene), clampMapViewportY(scene));
        body.addView(sceneCanvas, spaced(0, 6, 0, 0));

        GameObject selected = selectedObject();
        String hintText = pendingPlacementKind != null
                ? "Toca el lienzo para colocar: " + quickKindLabel(pendingPlacementKind)
                : selected == null
                    ? "Toca una pieza para elegirla; mantén y arrastra para moverla."
                    : "Seleccionado: " + selected.getName() + " · " + selected.getX() + ", " + selected.getY();
        TextView hint = text(hintText, 10, MUTED, false);
        hint.setSingleLine(true);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(hint, spaced(0, 5, 0, 6));

        body.addView(pixelText("AÑADIR ELEMENTO", 6, ACCENT), spaced(0, 1, 0, 3));
        GameObject.Kind[] kinds = {
                GameObject.Kind.HERO, GameObject.Kind.ENEMY, GameObject.Kind.ITEM,
                GameObject.Kind.PLATFORM, GameObject.Kind.DECORATION, GameObject.Kind.PORTAL
        };
        for (int line = 0; line < 2; line++) {
            LinearLayout quick = row();
            for (int column = 0; column < 3; column++) {
                GameObject.Kind kind = kinds[line * 3 + column];
                TextView button = actionButton("＋ " + quickKindLabel(kind), false);
                button.setTextSize(7);
                button.setPadding(dp(3), dp(7), dp(3), dp(7));
                button.setSingleLine(true);
                button.setEllipsize(TextUtils.TruncateAt.END);
                button.setContentDescription("Añadir " + kindLabel(kind));
                button.setOnClickListener(v -> preparePlacement(kind));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(38), 1);
                if (column > 0) params.leftMargin = dp(5);
                quick.addView(button, params);
            }
            body.addView(quick, spaced(0, 3, 0, 0));
        }

        LinearLayout palette = row();
        palette.addView(pixelText("FONDO", 6, MUTED), new LinearLayout.LayoutParams(-2, dp(32)));
        String[] colors = {"#17122A", "#306B52", "#335D89", "#4B3167", "#856A3E", "#A34E6F"};
        for (String color : colors) {
            boolean isSelected = color.equalsIgnoreCase(scene.getBackgroundColor());
            View swatch = colorSwatch("Fondo " + color, color, isSelected,
                    () -> { scene.setBackgroundColor(color); persistProject(); refreshEditor(); });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(27), dp(27));
            params.leftMargin = dp(6);
            palette.addView(swatch, params);
        }
        body.addView(palette, spaced(0, 8, 0, 5));

        TextView editObject = actionButton(selected == null ? "Selecciona una pieza para editar" : "Editar: " + selected.getName(), selected != null);
        editObject.setTextSize(7);
        editObject.setSingleLine(true);
        editObject.setEllipsize(TextUtils.TruncateAt.END);
        editObject.setEnabled(selected != null);
        if (selected == null) editObject.setAlpha(0.55f);
        editObject.setOnClickListener(v -> editSelectedObject());
        body.addView(editObject, new LinearLayout.LayoutParams(-1, dp(40)));
    }

    private void buildTileMapSection(LinearLayout body) {
        GameScene scene = currentScene();
        if (scene == null) return;

        LinearLayout sceneRow = row();
        TextView chooseScene = actionButton(scenePickerLabel(scene), false);
        chooseScene.setTextSize(7);
        chooseScene.setSingleLine(true);
        chooseScene.setEllipsize(TextUtils.TruncateAt.END);
        chooseScene.setOnClickListener(v -> showScenePicker());
        sceneRow.addView(chooseScene, new LinearLayout.LayoutParams(0, dp(40), 1));
        TextView addTile = actionButton("＋ Tile", project.getTiles().size() < GameProject.MAX_TILES);
        addTile.setOnClickListener(v -> openTileEditor(null));
        LinearLayout.LayoutParams addTileParams = new LinearLayout.LayoutParams(-2, dp(40));
        addTileParams.leftMargin = dp(7);
        sceneRow.addView(addTile, addTileParams);
        body.addView(sceneRow, new LinearLayout.LayoutParams(-1, dp(40)));
        addMapViewportControls(body, scene);

        int tileCount = project.getTiles().size();
        if (tileCount > 0) selectedTileIndex = Math.max(0, Math.min(selectedTileIndex, tileCount));
        else selectedTileIndex = 0;
        LinearLayout tileTools = row();
        TextView picker = actionButton(tilePickerLabel(), false);
        picker.setTextSize(10);
        picker.setSingleLine(true);
        picker.setEllipsize(TextUtils.TruncateAt.END);
        picker.setOnClickListener(v -> showTilePicker());
        tileTools.addView(picker, new LinearLayout.LayoutParams(0, dp(40), 1));
        TextView edit = actionButton("✎", selectedTileIndex > 0);
        edit.setEnabled(selectedTileIndex > 0);
        edit.setOnClickListener(v -> {
            if (selectedTileIndex > 0 && selectedTileIndex <= project.getTiles().size()) {
                openTileEditor(project.getTiles().get(selectedTileIndex - 1));
            }
        });
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        editParams.leftMargin = dp(5);
        tileTools.addView(edit, editParams);
        TextView erase = actionButton("⌫", selectedTileIndex == 0);
        erase.setContentDescription("Seleccionar borrador de tiles");
        erase.setOnClickListener(v -> { selectedTileIndex = 0; refreshEditor(); });
        LinearLayout.LayoutParams eraseParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        eraseParams.leftMargin = dp(5);
        tileTools.addView(erase, eraseParams);
        body.addView(tileTools, spaced(0, 5, 0, 0));

        PixelCanvasView mapCanvas = new PixelCanvasView(this);
        final SceneTileFill[] lastFill = {null};
        LinearLayout fillTools = row();
        TextView chooseArea = actionButton("Zona", false);
        TextView applyArea = actionButton("Aplicar", true);
        TextView undoArea = actionButton("Deshacer", false);
        chooseArea.setContentDescription("Elegir una zona rectangular del mapa");
        applyArea.setContentDescription("Pintar la zona con el tile seleccionado");
        undoArea.setContentDescription("Deshacer el último relleno de zona");
        for (TextView button : new TextView[]{chooseArea, applyArea, undoArea}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (button != chooseArea) params.leftMargin = dp(5);
            fillTools.addView(button, params);
        }
        applyArea.setEnabled(false);
        undoArea.setEnabled(false);
        body.addView(fillTools, spaced(0, 5, 0, 0));
        mapCanvas.setBackground(drawable(0xFF110D22, 1));
        mapCanvas.setContentDescription("Mapa de tiles de " + scene.getName() + ". Toca o arrastra para pintar.");
        mapCanvas.setScene(scene, project, selectedObjectId, new PixelCanvasView.Listener() {
            @Override public void onPlace(int x, int y) { }
            @Override public void onSelect(GameObject object) { }
            @Override public void onMove(GameObject object, int x, int y) { }
            @Override public boolean isTilePaintMode() { return true; }
            @Override public void onPaintTile(int column, int row) {
                if (scene.getTileAt(column, row) != selectedTileIndex
                        && scene.setTileAt(column, row, selectedTileIndex)) {
                    lastFill[0] = null;
                    undoArea.setEnabled(false);
                }
                mapCanvas.invalidate();
            }
            @Override public void onTileStrokeComplete() { persistProject(); }
        }, clampMapViewportX(scene), clampMapViewportY(scene));
        sceneCanvas = mapCanvas;
        body.addView(mapCanvas, spaced(0, 7, 0, 0));

        TextView instructions = text("Mapa " + scene.getMapWidth() + "×" + scene.getMapHeight()
                + " tiles · arrastra para pintar · la cámara de juego sigue al héroe", 10, MUTED, false);

        body.addView(instructions, spaced(0, 5, 0, 0));
        final String paintHelp = instructions.getText().toString();
        final TileRectangle[] area = {null};
        final int[] corner = {-1, -1};
        final boolean[] picking = {false};
        Runnable resetArea = () -> {
            picking[0] = false;
            corner[0] = corner[1] = -1;
            area[0] = null;
            mapCanvas.setTileSelection(null, null);
            chooseArea.setText("Zona");
            chooseArea.setContentDescription("Elegir una zona rectangular del mapa");
            applyArea.setEnabled(false);
            picker.setEnabled(true);
            erase.setEnabled(true);
            instructions.setText(paintHelp);
        };
        java.util.function.BiConsumer<Integer, Integer> tap = new java.util.function.BiConsumer<Integer, Integer>() {
            @Override public void accept(Integer column, Integer row) {
                if (area[0] != null) return;
                if (corner[0] < 0) {
                    corner[0] = column;
                    corner[1] = row;
                    mapCanvas.setTileSelection(this, TileRectangle.inside(
                            scene.getMapWidth(), scene.getMapHeight(), column, row, column, row));
                    instructions.setText("Toca la segunda esquina.");
                } else {
                    area[0] = TileRectangle.inside(scene.getMapWidth(), scene.getMapHeight(),
                            corner[0], corner[1], column, row);
                    if (area[0] == null) return;
                    mapCanvas.setTileSelection(this, area[0]);
                    applyArea.setEnabled(true);
                    instructions.setText("Zona: " + area[0].columns() + " × " + area[0].rows() + " tiles.");
                }
            }
        };
        chooseArea.setOnClickListener(v -> {
            if (picking[0]) { resetArea.run(); return; }
            picking[0] = true;
            chooseArea.setText("Cancelar");
            chooseArea.setContentDescription("Cancelar la selección de zona");
            picker.setEnabled(false);
            erase.setEnabled(false);
            instructions.setText("Toca la primera esquina.");
            mapCanvas.setTileSelection(tap, null);
        });
        applyArea.setOnClickListener(v -> {
            SceneTileFill change = SceneTileFill.apply(project, scene, area[0], selectedTileIndex);
            resetArea.run();
            if (change == null) { instructions.setText("La zona no tiene cambios."); return; }
            lastFill[0] = change;
            undoArea.setEnabled(true);
            persistProject();
        });
        undoArea.setOnClickListener(v -> {
            if (picking[0]) resetArea.run();
            SceneTileFill change = lastFill[0];
            lastFill[0] = null;
            undoArea.setEnabled(false);
            if (change != null && change.undo()) {
                mapCanvas.invalidate();
                persistProject();
            }
        });
    }

    private void addMapViewportControls(LinearLayout body, GameScene scene) {
        int viewX = clampMapViewportX(scene);
        int viewY = clampMapViewportY(scene);
        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        TextView left = actionButton("←", viewX > 0);
        left.setEnabled(viewX > 0);
        left.setContentDescription("Desplazar vista a la izquierda");
        left.setOnClickListener(v -> moveMapViewport(scene, -GameProject.SCREEN_WIDTH / 2, 0));
        controls.addView(left, new LinearLayout.LayoutParams(dp(34), dp(36)));
        TextView up = actionButton("↑", viewY > 0);
        up.setEnabled(viewY > 0);
        up.setContentDescription("Desplazar vista hacia arriba");
        up.setOnClickListener(v -> moveMapViewport(scene, 0, -GameProject.SCREEN_HEIGHT / 2));
        LinearLayout.LayoutParams upParams = new LinearLayout.LayoutParams(dp(34), dp(36));
        upParams.leftMargin = dp(3);
        controls.addView(up, upParams);
        TextView down = actionButton("↓", viewY < Math.max(0, scene.getMapPixelHeight() - GameProject.SCREEN_HEIGHT));
        down.setEnabled(viewY < Math.max(0, scene.getMapPixelHeight() - GameProject.SCREEN_HEIGHT));
        down.setContentDescription("Desplazar vista hacia abajo");
        down.setOnClickListener(v -> moveMapViewport(scene, 0, GameProject.SCREEN_HEIGHT / 2));
        LinearLayout.LayoutParams downParams = new LinearLayout.LayoutParams(dp(34), dp(36));
        downParams.leftMargin = dp(3);
        controls.addView(down, downParams);
        TextView right = actionButton("→", viewX < Math.max(0, scene.getMapPixelWidth() - GameProject.SCREEN_WIDTH));
        right.setEnabled(viewX < Math.max(0, scene.getMapPixelWidth() - GameProject.SCREEN_WIDTH));
        right.setContentDescription("Desplazar vista a la derecha");
        right.setOnClickListener(v -> moveMapViewport(scene, GameProject.SCREEN_WIDTH / 2, 0));
        LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(dp(34), dp(36));
        rightParams.leftMargin = dp(3);
        controls.addView(right, rightParams);

        TextView position = text("Mapa " + scene.getMapWidth() + "×" + scene.getMapHeight()
                + " · vista " + (viewX / GameScene.TILE_SIZE) + "," + (viewY / GameScene.TILE_SIZE), 9, MUTED, false);
        position.setSingleLine(true);
        position.setEllipsize(TextUtils.TruncateAt.END);
        controls.addView(position, new LinearLayout.LayoutParams(0, dp(36), 1));

        TextView size = actionButton("Tamaño", false);
        size.setOnClickListener(v -> showMapSizePicker(scene));
        LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(dp(68), dp(36));
        sizeParams.leftMargin = dp(4);
        controls.addView(size, sizeParams);
        body.addView(controls, spaced(0, 5, 0, 1));
    }

    private int clampMapViewportX(GameScene scene) {
        int maximum = Math.max(0, scene.getMapPixelWidth() - GameProject.SCREEN_WIDTH);
        mapViewportX = Math.max(0, Math.min(maximum, mapViewportX));
        mapViewportX -= mapViewportX % GameScene.TILE_SIZE;
        return mapViewportX;
    }

    private int clampMapViewportY(GameScene scene) {
        int maximum = Math.max(0, scene.getMapPixelHeight() - GameProject.SCREEN_HEIGHT);
        mapViewportY = Math.max(0, Math.min(maximum, mapViewportY));
        mapViewportY -= mapViewportY % GameScene.TILE_SIZE;
        return mapViewportY;
    }

    private void moveMapViewport(GameScene scene, int deltaX, int deltaY) {
        mapViewportX += deltaX;
        mapViewportY += deltaY;
        clampMapViewportX(scene);
        clampMapViewportY(scene);
        refreshEditor();
    }

    private void showMapSizePicker(GameScene scene) {
        String[] sizes = {"30 × 20 · una pantalla", "60 × 40 · mundo grande",
                "120 × 80 · mundo amplio", "240 × 160 · mundo máximo", "Personalizado…"};
        new AlertDialog.Builder(this).setTitle("Tamaño del mapa")
                .setMessage("La cámara sigue al héroe durante el juego. Al reducir un mapa se conserva su esquina superior izquierda.")
                .setItems(sizes, (dialog, which) -> {
                    if (which == 4) { showCustomMapSizePicker(scene); return; }
                    int width = which == 0 ? 30 : which == 1 ? 60 : which == 2 ? 120 : 240;
                    int height = which == 0 ? 20 : which == 1 ? 40 : which == 2 ? 80 : 160;
                    applyMapSize(scene, width, height);
                }).setNegativeButton("Cerrar", null).show();
    }

    private void showCustomMapSizePicker(GameScene scene) {
        LinearLayout form = column();
        form.addView(text("Elige el tamaño en tiles (1–240 de ancho, 1–160 de alto).", 11, MUTED, false));
        EditText width = new EditText(this);
        width.setSingleLine(true);
        width.setInputType(InputType.TYPE_CLASS_NUMBER);
        width.setHint("Ancho · máximo " + GameScene.MAX_TILE_MAP_WIDTH);
        width.setText(Integer.toString(scene.getMapWidth()));
        form.addView(width, spaced(0, 6, 0, 0));
        EditText height = new EditText(this);
        height.setSingleLine(true);
        height.setInputType(InputType.TYPE_CLASS_NUMBER);
        height.setHint("Alto · máximo " + GameScene.MAX_TILE_MAP_HEIGHT);
        height.setText(Integer.toString(scene.getMapHeight()));
        form.addView(height, spaced(0, 4, 0, 0));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Tamaño personalizado")
                .setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Aplicar", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                    try {
                        int mapWidth = Integer.parseInt(width.getText().toString().trim());
                        int mapHeight = Integer.parseInt(height.getText().toString().trim());
                        if (mapWidth < 1 || mapWidth > GameScene.MAX_TILE_MAP_WIDTH
                                || mapHeight < 1 || mapHeight > GameScene.MAX_TILE_MAP_HEIGHT) {
                            Toast.makeText(this, "Usa un ancho de 1–240 y un alto de 1–160 tiles.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        applyMapSize(scene, mapWidth, mapHeight);
                        dialog.dismiss();
                    } catch (NumberFormatException invalid) {
                        Toast.makeText(this, "Escribe el ancho y el alto del mapa.", Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void applyMapSize(GameScene scene, int width, int height) {
        scene.setMapSize(width, height);
        for (GameObject object : scene.getObjects()) {
            object.setX(Math.min(Math.max(0, scene.getMapPixelWidth() - object.getWidth()), object.getX()));
            object.setY(Math.min(Math.max(0, scene.getMapPixelHeight() - object.getHeight()), object.getY()));
        }
        clampMapViewportX(scene);
        clampMapViewportY(scene);
        persistProject();
        refreshEditor();
    }

    private String tilePickerLabel() {
        if (selectedTileIndex <= 0 || selectedTileIndex > project.getTiles().size()) return "Selecciona tile para pintar  ▼";
        GameTile tile = project.getTiles().get(selectedTileIndex - 1);
        return "Pintar: " + tile.getName() + (tile.isSolid() ? " · sólido" : " · atravesable")
                + " · fricción " + tile.getFriction() + " · rebote " + tile.getBounce() + "  ▼";
    }

    private void showTilePicker() {
        String[] labels = new String[project.getTiles().size() + 1];
        labels[0] = "Borrador · borrar tile";
        for (int i = 0; i < project.getTiles().size(); i++) {
            GameTile tile = project.getTiles().get(i);
            labels[i + 1] = (i + 1) + ". " + tile.getName() + (tile.isSolid() ? " · sólido" : " · atravesable")
                    + " · fricción " + tile.getFriction() + " · rebote " + tile.getBounce();
        }
        new AlertDialog.Builder(this).setTitle("Tile para pintar").setItems(labels, (dialog, which) -> {
            selectedTileIndex = which;
            refreshEditor();
        }).setNegativeButton("Cerrar", null).show();
    }

    private void openTileEditor(GameTile tile) {
        if (tile == null && project.getTiles().size() >= GameProject.MAX_TILES) {
            Toast.makeText(this, "El atlas admite hasta 64 tiles.", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean creating = tile == null;
        GameTile target = creating ? GameTile.create("Tile " + (project.getTiles().size() + 1)) : tile;
        LinearLayout form = column();
        EditText name = editText(target.getName(), "Nombre del tile");
        name.setSingleLine(true);
        form.addView(name, spaced(0, 3, 0, 7));
        form.addView(text("Dibuja el tile de 8×8 píxeles. El color 0 es transparente.", 11, MUTED, false), spaced(0, 0, 0, 5));
        PixelSpriteEditorView sprite = new PixelSpriteEditorView(this, target.getSpritePixels());
        form.addView(sprite, new LinearLayout.LayoutParams(-1, dp(176)));

        form.addView(text("COLOR PRINCIPAL", 9, ACCENT, true), spaced(0, 5, 0, 5));
        LinearLayout colors = row();
        String[] swatchColors = {"#52DAC7", "#F26868", "#FFBE4A", "#9B69D0", "#62AEDD", "#4C9C60", "#FAF2E0"};
        String[] chosenColor = {target.getColor()};
        List<View> colorOptions = new ArrayList<>();
        for (String color : swatchColors) {
            View swatch = colorSwatch("Color " + color, color, color.equalsIgnoreCase(chosenColor[0]), () -> {
                chosenColor[0] = color;
                for (int i = 0; i < colorOptions.size(); i++) {
                    updateColorSwatch(colorOptions.get(i), swatchColors[i], swatchColors[i].equalsIgnoreCase(color));
                }
            });
            colorOptions.add(swatch);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(30), dp(30));
            params.rightMargin = dp(7);
            colors.addView(swatch, params);
        }
        form.addView(colors);
        CheckBox solid = new CheckBox(this);
        solid.setText("Bloquea el movimiento del héroe");
        solid.setTextColor(WHITE);
        solid.setTextSize(12);
        solid.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        solid.setChecked(target.isSolid());
        form.addView(solid, spaced(0, 3, 0, 0));
        LinearLayout surface = row();
        TextView frictionLabel = text("Fricción al soltar  ·  0 hielo / 4 pegajoso", 10, MUTED, false);
        surface.addView(frictionLabel, new LinearLayout.LayoutParams(0, dp(42), 1));
        EditText friction = numericEditText(String.valueOf(target.getFriction()), "0–4");
        surface.addView(friction, new LinearLayout.LayoutParams(dp(72), dp(42)));
        form.addView(surface, spaced(0, 2, 0, 0));

        LinearLayout bounceRow = row();
        TextView bounceLabel = text("Rebote al caer en tile sólido  ·  0 ninguno / 4 fuerte", 10, MUTED, false);
        bounceRow.addView(bounceLabel, new LinearLayout.LayoutParams(0, dp(42), 1));
        EditText bounce = numericEditText(String.valueOf(target.getBounce()), "0–4");
        bounceRow.addView(bounce, new LinearLayout.LayoutParams(dp(72), dp(42)));
        form.addView(bounceRow, spaced(0, 2, 0, 0));

        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(creating ? "Crear tile" : "Editar tile")
                .setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (ignored, which) -> {
                    String value = name.getText().toString().trim();
                    if (value.isEmpty()) value = "Tile";
                    target.setName(value);
                    target.setColor(chosenColor[0]);
                    target.setSpritePixels(sprite.getSpritePixels());
                    target.setSolid(solid.isChecked());
                    target.setFriction(Math.max(0, Math.min(4, number(friction.getText().toString(), target.getFriction()))));
                    target.setBounce(Math.max(0, Math.min(4, number(bounce.getText().toString(), target.getBounce()))));
                    if (creating) project.getTiles().add(target);
                    selectedTileIndex = project.getTiles().indexOf(target) + 1;
                    persistProject();
                    refreshEditor();
                });
        if (!creating) dialog.setNeutralButton("Eliminar", (ignored, which) -> confirmDeleteTile(target));
        dialog.show();
    }

    private void confirmDeleteTile(GameTile tile) {
        int tileIndex = project.getTiles().indexOf(tile) + 1;
        if (tileIndex <= 0) return;
        new AlertDialog.Builder(this).setTitle("Eliminar «" + tile.getName() + "»")
                .setMessage("Las celdas que lo usan se borrarán del mapa.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Eliminar", (dialog, which) -> {
                    for (GameScene scene : project.getScenes()) {
                        int[] cells = scene.getTileMap();
                        for (int cell = 0; cell < cells.length; cell++) {
                            if (cells[cell] == tileIndex) cells[cell] = 0;
                            else if (cells[cell] > tileIndex) cells[cell]--;
                        }
                    }
                    project.getTiles().remove(tileIndex - 1);
                    selectedTileIndex = 0;
                    persistProject();
                    refreshEditor();
                }).show();
    }

    private String scenePickerLabel(GameScene scene) {
        int index = project.getScenes().indexOf(scene) + 1;
        return "ESCENA " + index + "/" + project.getScenes().size() + " · " + scene.getName() + "  ▼";
    }

    private TextView sceneIconButton(String icon, String description, Runnable action) {
        TextView button = actionButton(icon, false);
        button.setTextSize(17);
        button.setPadding(dp(2), dp(4), dp(2), dp(4));
        button.setContentDescription(description);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void showScenePicker() {
        List<GameScene> scenes = project.getScenes();
        String[] labels = new String[scenes.size()];
        for (int i = 0; i < scenes.size(); i++) {
            GameScene scene = scenes.get(i);
            String startMark = scene.getId().equals(project.getStartSceneId()) ? "★ " : "";
            labels[i] = startMark + (i + 1) + ". " + scene.getName();
        }
        new AlertDialog.Builder(this).setTitle("Cambiar escena")
                .setItems(labels, (dialog, which) -> {
                    currentSceneId = scenes.get(which).getId();
                    selectedObjectId = null;
                    pendingPlacementKind = null;
                    refreshEditor();
                }).setNegativeButton("Cerrar", null).show();
    }

    private void renameScene() {
        GameScene scene = currentScene();
        if (scene == null) return;
        EditText name = editText(scene.getName(), "Nombre de escena");
        name.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Renombrar escena").setView(name)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String value = name.getText().toString().trim();
                    scene.setName(value.isEmpty() ? "Escena" : value);
                    persistProject();
                    refreshEditor();
                }).show();
    }

    private void editSelectedObject() {
        GameObject selected = selectedObject();
        if (selected == null) return;
        LinearLayout form = column();
        EditText name = editText(selected.getName(), "Nombre del elemento");
        name.setSingleLine(true);
        form.addView(name, spaced(0, 4, 0, 8));
        form.addView(text(kindLabel(selected.getKind()) + " · x: " + selected.getX() + " · y: " + selected.getY(), 12, MUTED, false), spaced(0, 0, 0, 10));
        TextView editSprite = actionButton("▦  Dibujar sprite 8×8", true);
        editSprite.setOnClickListener(v -> showSpriteEditor(selected));
        form.addView(editSprite, spaced(0, 0, 0, 12));
        if (selected.getKind() == GameObject.Kind.HERO) {
            TextView directions = actionButton("↕  Sprites por dirección · "
                    + selected.getDirectionalSprites().size() + "/3", false);
            directions.setOnClickListener(v -> showDirectionalSprites(selected));
            form.addView(directions, spaced(0, 0, 0, 12));
            TextView animationButton = actionButton("🎞  Fotogramas de caminata · " + selected.getWalkFrames().size() + "/2", false);
            animationButton.setOnClickListener(v -> showWalkFrames(selected));
            form.addView(animationButton, spaced(0, 0, 0, 12));
            TextView directionalAnimation = actionButton("🎞  Ciclos de caminata por dirección", false);
            directionalAnimation.setOnClickListener(v -> showDirectionalWalkFrames(selected));
            form.addView(directionalAnimation, spaced(0, 0, 0, 12));

            CheckBox platformMode = new CheckBox(this);
            platformMode.setText("Modo plataformas · gravedad y salto con A");
            platformMode.setTextColor(WHITE);
            platformMode.setTextSize(12);
            platformMode.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
            platformMode.setChecked(selected.isPlatformPhysics());
            platformMode.setTag("hero-platform-mode");
            form.addView(platformMode, spaced(0, 0, 0, 6));

            EditText speed = numericEditText(String.valueOf(selected.getSpeed()), "Velocidad cenital / máxima · 1–8 px/cuadro");
            speed.setTag("hero-speed-field");
            form.addView(speed, spaced(0, 0, 0, 6));

            LinearLayout physics = column();
            EditText gravity = numericEditText(String.valueOf(selected.getGravity()), "Gravedad · 0–4 px/cuadro");
            EditText jump = numericEditText(String.valueOf(selected.getJumpStrength()), "Fuerza de salto · 1–12 px/cuadro");
            EditText acceleration = numericEditText(String.valueOf(selected.getAcceleration()), "Aceleración y frenado · 1–4");
            physics.addView(gravity, spaced(0, 0, 0, 5));
            physics.addView(jump, spaced(0, 0, 0, 5));
            physics.addView(acceleration);
            physics.setTag("hero-physics-fields");
            physics.setVisibility(platformMode.isChecked() ? View.VISIBLE : View.GONE);
            platformMode.setOnCheckedChangeListener((button, checked) -> physics.setVisibility(checked ? View.VISIBLE : View.GONE));
            form.addView(physics, spaced(0, 0, 0, 12));
        }
        form.addView(text("COLOR PRINCIPAL", 9, ACCENT, true), spaced(0, 0, 0, 7));
        LinearLayout colors = row();
        String[] swatchColors = {"#52DAC7", "#F26868", "#FFBE4A", "#9B69D0", "#62AEDD", "#4C9C60", "#FAF2E0"};
        List<View> colorOptions = new ArrayList<>();
        for (String color : swatchColors) {
            boolean isSelected = color.equalsIgnoreCase(selected.getColor());
            View swatch = colorSwatch("Color " + color, color, isSelected, () -> {
                selected.setColor(color);
                persistProject();
                if (sceneCanvas != null) sceneCanvas.invalidate();
                for (int i = 0; i < colorOptions.size(); i++) {
                    updateColorSwatch(colorOptions.get(i), swatchColors[i], swatchColors[i].equalsIgnoreCase(color));
                }
            });
            colorOptions.add(swatch);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(30), dp(30));
            params.rightMargin = dp(7);
            colors.addView(swatch, params);
        }
        form.addView(colors);
        new AlertDialog.Builder(this).setTitle("Editar elemento")
                .setView(form)
                .setNegativeButton("Cerrar", null)
                .setNeutralButton("Eliminar", (dialog, which) -> confirmDeleteObject(selected))
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String value = name.getText().toString().trim();
                    selected.setName(value.isEmpty() ? "Objeto" : value);
                    if (selected.getKind() == GameObject.Kind.HERO) {
                        View physicsContainer = form.findViewWithTag("hero-physics-fields");
                        if (physicsContainer instanceof LinearLayout) {
                            // Values are also retained when the mode is turned off.
                            LinearLayout fields = (LinearLayout) physicsContainer;
                            View speedField = form.findViewWithTag("hero-speed-field");
                            if (speedField instanceof EditText) {
                                selected.setSpeed(Math.max(1, Math.min(8, number(((EditText) speedField).getText().toString(), selected.getSpeed()))));
                            }
                            selected.setGravity(Math.max(0, Math.min(4, number(((EditText) fields.getChildAt(0)).getText().toString(), selected.getGravity()))));
                            selected.setJumpStrength(Math.max(1, Math.min(12, number(((EditText) fields.getChildAt(1)).getText().toString(), selected.getJumpStrength()))));
                            selected.setAcceleration(Math.max(1, Math.min(4, number(((EditText) fields.getChildAt(2)).getText().toString(), selected.getAcceleration()))));
                        }
                        View mode = form.findViewWithTag("hero-platform-mode");
                        if (mode instanceof CheckBox) selected.setPlatformPhysics(((CheckBox) mode).isChecked());
                    }
                    persistProject();
                    refreshEditor();
                }).show();
    }

    private void showWalkFrames(GameObject object) {
        List<String> options = new ArrayList<>();
        List<Integer> frameIndices = new ArrayList<>();
        if (object.getWalkFrames().size() < GameObject.MAX_WALK_FRAMES) {
            options.add("＋  Crear fotograma de caminata");
            frameIndices.add(-1);
        }
        for (int i = 0; i < object.getWalkFrames().size(); i++) {
            options.add("✎  Editar fotograma " + (i + 1));
            frameIndices.add(i);
        }
        if (!object.getWalkFrames().isEmpty()) {
            options.add("−  Eliminar último fotograma");
            frameIndices.add(-2);
        }
        new AlertDialog.Builder(this).setTitle("Animación de caminata")
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    int index = frameIndices.get(which);
                    if (index == -1) {
                        object.addWalkFrame(object.getSpritePixels());
                        int created = object.getWalkFrames().size() - 1;
                        showWalkFrameEditor(object, created, true);
                    } else if (index == -2) {
                        object.removeLastWalkFrame();
                        persistProject();
                        Toast.makeText(this, "Fotograma eliminado.", Toast.LENGTH_SHORT).show();
                    } else showWalkFrameEditor(object, index, false);
                }).setNegativeButton("Cerrar", null).show();
    }

    private void showWalkFrameEditor(GameObject object, int index, boolean newlyCreated) {
        showWalkFrameEditor(object, null, index, newlyCreated);
    }

    private void showWalkFrameEditor(GameObject object, GameObject.Direction direction, int index, boolean newlyCreated) {
        LinearLayout content = column();
        content.setPadding(dp(12), dp(8), dp(12), dp(4));
        List<String> frames = direction == null ? object.getWalkFrames() : object.getDirectionalWalkFrames(direction);
        String directionLabel = direction == null ? "compartido" : direction.name().toLowerCase(java.util.Locale.ROOT);
        content.addView(text("Pinta el siguiente paso del ciclo " + directionLabel + ". El color transparente borra.", 12, MUTED, false), spaced(0, 0, 0, 8));
        PixelSpriteEditorView editor = new PixelSpriteEditorView(this, frames.get(index));
        content.addView(editor, new LinearLayout.LayoutParams(-1, dp(224)));
        GridLayout palette = new GridLayout(this);
        palette.setColumnCount(8);
        palette.setUseDefaultMargins(false);
        for (int i = 0; i < SpritePalette.HEX.length; i++) {
            final int colorIndex = i;
            View swatch = new View(this);
            GradientDrawable background = new GradientDrawable();
            background.setColor(PixelCanvasView.color(SpritePalette.HEX[i]));
            background.setCornerRadius(dp(2));
            background.setStroke(dp(i == 12 ? 2 : 1), i == 12 ? ACCENT : 0xFF7865A8);
            swatch.setBackground(background);
            swatch.setContentDescription(i == 0 ? "Transparente" : "Color " + i);
            swatch.setOnClickListener(v -> {
                editor.setSelectedColor(colorIndex);
                for (int p = 0; p < palette.getChildCount(); p++) {
                    View item = palette.getChildAt(p);
                    GradientDrawable outline = new GradientDrawable();
                    outline.setColor(PixelCanvasView.color(SpritePalette.HEX[p]));
                    outline.setCornerRadius(dp(2));
                    outline.setStroke(dp(p == colorIndex ? 2 : 1), p == colorIndex ? ACCENT : 0xFF7865A8);
                    item.setBackground(outline);
                }
            });
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = dp(32);
            params.height = dp(32);
            params.setMargins(dp(2), dp(2), dp(2), dp(2));
            palette.addView(swatch, params);
        }
        content.addView(palette, spaced(0, 7, 0, 0));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Fotograma " + directionLabel + " " + (index + 1))
                .setMessage("El motor alterna estos dibujos mientras el héroe avanza.")
                .setView(content)
                .setNegativeButton(newlyCreated ? "Descartar" : "Cancelar", null)
                .setPositiveButton("Guardar fotograma", (ignored, which) -> {
                    if (direction == null) object.setWalkFrame(index, editor.getSpritePixels());
                    else object.setDirectionalWalkFrame(direction, index, editor.getSpritePixels());
                    persistProject();
                    if (sceneCanvas != null) sceneCanvas.invalidate();
                }).create();
        if (newlyCreated) {
            dialog.setOnCancelListener(ignored -> {
                if (direction == null) object.removeLastWalkFrame();
                else object.removeLastDirectionalWalkFrame(direction);
                persistProject();
            });
            dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> {
                if (direction == null) object.removeLastWalkFrame();
                else object.removeLastDirectionalWalkFrame(direction);
                persistProject();
                dialog.dismiss();
            }));
        }
        dialog.show();
    }

    private void showDirectionalWalkFrames(GameObject object) {
        GameObject.Direction[] directions = {GameObject.Direction.UP, GameObject.Direction.LEFT, GameObject.Direction.RIGHT};
        String[] labels = new String[directions.length];
        for (int i = 0; i < directions.length; i++) {
            labels[i] = directions[i].name() + " · " + object.getDirectionalWalkFrames(directions[i]).size() + "/2 fotogramas";
        }
        new AlertDialog.Builder(this).setTitle("Elige la dirección")
                .setItems(labels, (dialog, index) -> showDirectionalWalkFramesForDirection(object, directions[index]))
                .show();
    }

    private void showDirectionalWalkFramesForDirection(GameObject object, GameObject.Direction direction) {
        List<String> frames = object.getDirectionalWalkFrames(direction);
        List<String> options = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        if (frames.size() < GameObject.MAX_WALK_FRAMES) {
            options.add("＋  Crear fotograma");
            indices.add(-1);
        }
        for (int i = 0; i < frames.size(); i++) {
            options.add("✎  Editar fotograma " + (i + 1));
            indices.add(i);
        }
        if (!frames.isEmpty()) {
            options.add("−  Eliminar último fotograma");
            indices.add(-2);
        }
        new AlertDialog.Builder(this).setTitle("Ciclo " + direction.name().toLowerCase(java.util.Locale.ROOT))
                .setItems(options.toArray(new String[0]), (dialog, selected) -> {
                    int index = indices.get(selected);
                    if (index == -1) {
                        String base = object.getDirectionalSprite(direction);
                        object.addDirectionalWalkFrame(direction, base.isEmpty() ? object.getSpritePixels() : base);
                        showWalkFrameEditor(object, direction, frames.size() - 1, true);
                    } else if (index == -2) {
                        object.removeLastDirectionalWalkFrame(direction);
                        persistProject();
                        Toast.makeText(this, "Fotograma eliminado.", Toast.LENGTH_SHORT).show();
                    } else showWalkFrameEditor(object, direction, index, false);
                }).setNegativeButton("Cerrar", null).show();
    }

    private void showSpriteEditor(GameObject object) {
        showSpriteEditor(object, null);
    }

    private void showDirectionalSprites(GameObject object) {
        GameObject.Direction[] directions = {GameObject.Direction.UP, GameObject.Direction.LEFT, GameObject.Direction.RIGHT};
        String[] labels = new String[4];
        labels[0] = "Frente / abajo · sprite principal";
        String[] names = {"Arriba", "Izquierda", "Derecha"};
        for (int i = 0; i < directions.length; i++) {
            labels[i + 1] = names[i] + (object.getDirectionalSprite(directions[i]).isEmpty() ? " · usar sprite principal" : " · personalizado");
        }
        new AlertDialog.Builder(this).setTitle("Sprites por dirección")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) showSpriteEditor(object);
                    else showSpriteEditor(object, directions[which - 1]);
                }).show();
    }

    private void showSpriteEditor(GameObject object, GameObject.Direction direction) {
        LinearLayout content = column();
        content.setPadding(dp(12), dp(8), dp(12), dp(4));
        String title = direction == null ? "Sprite frontal · 8×8" : "Sprite " + direction.name().toLowerCase(java.util.Locale.ROOT) + " · 8×8";
        content.addView(text("Pinta píxeles y arrastra para dibujar. El color transparente borra.", 12, MUTED, false), spaced(0, 0, 0, 8));
        String current = direction == null ? object.getSpritePixels() : object.getDirectionalSprite(direction);
        PixelSpriteEditorView editor = new PixelSpriteEditorView(this, current.isEmpty() ? object.getSpritePixels() : current);
        content.addView(editor, new LinearLayout.LayoutParams(-1, dp(224)));
        GridLayout palette = new GridLayout(this);
        palette.setColumnCount(8);
        palette.setUseDefaultMargins(false);
        for (int i = 0; i < SpritePalette.HEX.length; i++) {
            final int colorIndex = i;
            View swatch = new View(this);
            GradientDrawable background = new GradientDrawable();
            background.setColor(PixelCanvasView.color(SpritePalette.HEX[i]));
            background.setCornerRadius(dp(2));
            background.setStroke(dp(i == 12 ? 2 : 1), i == 12 ? ACCENT : 0xFF7865A8);
            swatch.setBackground(background);
            swatch.setContentDescription(i == 0 ? "Transparente" : "Color " + i);
            swatch.setFocusable(true);
            swatch.setOnClickListener(v -> {
                editor.setSelectedColor(colorIndex);
                for (int p = 0; p < palette.getChildCount(); p++) {
                    View item = palette.getChildAt(p);
                    GradientDrawable outline = new GradientDrawable();
                    outline.setColor(PixelCanvasView.color(SpritePalette.HEX[p]));
                    outline.setCornerRadius(dp(2));
                    outline.setStroke(dp(p == colorIndex ? 2 : 1), p == colorIndex ? ACCENT : 0xFF7865A8);
                    item.setBackground(outline);
                }
            });
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = dp(32);
            params.height = dp(32);
            params.setMargins(dp(2), dp(2), dp(2), dp(2));
            palette.addView(swatch, params);
        }
        content.addView(palette, spaced(0, 7, 0, 0));
        new AlertDialog.Builder(this).setTitle(title)
                .setView(content)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar sprite", (dialog, which) -> {
                    if (direction == null) object.setSpritePixels(editor.getSpritePixels());
                    else object.setDirectionalSprite(direction, editor.getSpritePixels());
                    persistProject();
                    if (sceneCanvas != null) sceneCanvas.invalidate();
                    refreshEditor();
                }).show();
    }

    private View colorSwatch(String description, String color, boolean selected, Runnable action) {
        View swatch = new View(this);
        updateColorSwatch(swatch, color, selected);
        swatch.setContentDescription(description);
        swatch.setFocusable(true);
        swatch.setOnClickListener(v -> action.run());
        return swatch;
    }

    private void updateColorSwatch(View swatch, String color, boolean selected) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(PixelCanvasView.color(color));
        background.setCornerRadius(0);
        background.setStroke(dp(selected ? 3 : 1), selected ? ACCENT : 0xFF7865A8);
        swatch.setBackground(background);
    }

    private String quickKindLabel(GameObject.Kind kind) {
        switch (kind) {
            case HERO: return "HÉROE";
            case ENEMY: return "ENEMIGO";
            case ITEM: return "OBJETO";
            case PLATFORM: return "PLATAFORMA";
            case PORTAL: return "PORTAL";
            default: return "DECORACIÓN";
        }
    }

    private View objectButtonRow(GameObject.Kind first, GameObject.Kind second) {
        LinearLayout row = row();
        TextView left = actionButton("＋ " + kindLabel(first), false);
        left.setTextSize(11);
        left.setOnClickListener(v -> preparePlacement(first));
        row.addView(left, new LinearLayout.LayoutParams(0, dp(42), 1));
        TextView right = actionButton("＋ " + kindLabel(second), false);
        right.setTextSize(11);
        right.setOnClickListener(v -> preparePlacement(second));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(42), 1);
        params.leftMargin = dp(8);
        row.addView(right, params);
        return row;
    }

    private void buildObjectsSection(LinearLayout body) {
        GameScene scene = currentScene();
        if (scene == null) return;
        LinearLayout intro = card();
        intro.addView(text("Personajes y objetos", 19, WHITE, true));
        intro.addView(text("Elige un tipo para colocarlo en la escena actual.", 13, MUTED, false), spaced(0, 5, 0, 13));
        intro.addView(objectButtonRow(GameObject.Kind.HERO, GameObject.Kind.ENEMY));
        intro.addView(objectButtonRow(GameObject.Kind.ITEM, GameObject.Kind.PORTAL), spaced(0, 8, 0, 0));
        intro.addView(objectButtonRow(GameObject.Kind.PLATFORM, GameObject.Kind.DECORATION), spaced(0, 8, 0, 0));
        body.addView(intro, spaced(0, 0, 0, 12));

        LinearLayout list = card();
        list.addView(text(scene.getName() + " · " + scene.getObjects().size() + " objetos", 15, WHITE, true), spaced(0, 0, 0, 8));
        if (scene.getObjects().isEmpty()) list.addView(text("Todavía no hay objetos. Añade uno arriba.", 13, MUTED, false));
        for (GameObject object : scene.getObjects()) {
            LinearLayout item = row();
            item.setPadding(dp(10), dp(10), dp(10), dp(10));
            item.setBackground(drawable(object.getId().equals(selectedObjectId) ? 0xFF49366F : 0xFF292047, 1));
            View swatch = new View(this);
            swatch.setBackground(drawable(PixelCanvasView.color(object.getColor()), 1));
            item.addView(swatch, new LinearLayout.LayoutParams(dp(28), dp(28)));
            LinearLayout nameColumn = column();
            nameColumn.addView(text(object.getName(), 13, WHITE, true));
            nameColumn.addView(text(kindLabel(object.getKind()) + " · " + object.getX() + ", " + object.getY(), 10, MUTED, false), spaced(0, 2, 0, 0));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            p.leftMargin = dp(10);
            item.addView(nameColumn, p);
            item.addView(text("›", 20, MUTED, true), new LinearLayout.LayoutParams(dp(22), -1));
            item.setOnClickListener(v -> { selectedObjectId = object.getId(); showEditor(0); });
            list.addView(item, spaced(0, 4, 0, 0));
        }
        body.addView(list);
    }

    private void buildDataSection(LinearLayout body) {
        LinearLayout intro = card();
        intro.addView(pill("BASE DE DATOS DEL JUEGO", 0xFF49366F, MINT), wrap());
        intro.addView(text("Define tus propias piezas", 19, WHITE, true), spaced(0, 10, 0, 4));
        intro.addView(text("Crea tablas para criaturas, ataques, cartas, niveles, diálogos, inventario o cualquier sistema que necesite tu juego.", 12, MUTED, false));
        body.addView(intro, spaced(0, 0, 0, 12));

        LinearLayout battleCard = card();
        battleCard.setBackground(drawable(0xFF211A39, 2));
        battleCard.addView(text("SIMULADOR DE COMBATE", 13, ACCENT, true));
        battleCard.addView(text("Prueba reglas por turnos o vincula cualquier tabla a un evento para llevar a la ROM equipos de hasta ocho unidades, acciones y vitalidad persistente.", 11, MUTED, false), spaced(0, 4, 0, 9));
        TextView battle = actionButton("⚔  Probar sistema por turnos", true);
        battle.setOnClickListener(v -> promptGenericBattle());
        battleCard.addView(battle);
        TextView tableBattle = actionButton("Usar registros de una tabla", false);
        tableBattle.setOnClickListener(v -> promptTableBattle());
        battleCard.addView(tableBattle, spaced(0, 7, 0, 0));
        body.addView(battleCard, spaced(0, 0, 0, 12));

        TextView createTable = actionButton("＋  Crear tabla personalizada", false);
        createTable.setOnClickListener(v -> createDataTable());
        body.addView(createTable, spaced(0, 0, 0, 12));

        TextView itemCatalog = actionButton("▤  Crear / completar catálogo de objetos", false);
        itemCatalog.setOnClickListener(v -> createItemCatalog());
        body.addView(itemCatalog, spaced(0, 0, 0, 12));

        if (project.getDataTables().isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Sin tablas todavía", 15, WHITE, true));
            empty.addView(text("Crea campos con los nombres que use tu juego. No hay un catálogo fijo.", 12, MUTED, false), spaced(0, 5, 0, 0));
            body.addView(empty);
            return;
        }

        for (GameDataTable table : project.getDataTables()) {
            LinearLayout tableCard = card();
            LinearLayout heading = row();
            LinearLayout headingInfo = column();
            headingInfo.addView(text(table.getName(), 15, WHITE, true));
            headingInfo.addView(text(table.getRecords().size() + " registros · " + table.getFields().size() + " campos", 10, MUTED, false), spaced(0, 3, 0, 0));
            heading.addView(headingInfo, new LinearLayout.LayoutParams(0, -2, 1));
            TextView rename = actionButton("✎", false);
            rename.setOnClickListener(v -> renameDataTable(table));
            heading.addView(rename, new LinearLayout.LayoutParams(dp(38), dp(34)));
            TextView remove = actionButton("−", false);
            remove.setTextColor(0xFFFFA68E);
            remove.setOnClickListener(v -> confirmDeleteTable(table));
            LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(dp(38), dp(34));
            removeParams.leftMargin = dp(5);
            heading.addView(remove, removeParams);
            tableCard.addView(heading);

            TextView fieldList = text(String.join("  ·  ", table.getFields()), 10, MUTED, false);
            fieldList.setPadding(dp(8), dp(8), dp(8), dp(8));
            fieldList.setBackground(drawable(0xFF171228, 1));
            tableCard.addView(fieldList, spaced(0, 10, 0, 9));

            LinearLayout buttons = row();
            TextView addRecord = actionButton("＋ Registro", true);
            addRecord.setTextSize(10);
            addRecord.setOnClickListener(v -> addDataRecord(table));
            buttons.addView(addRecord, new LinearLayout.LayoutParams(0, dp(38), 1));
            TextView addField = actionButton("＋ Campo", false);
            addField.setTextSize(10);
            addField.setOnClickListener(v -> addDataField(table));
            LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(0, dp(38), 1);
            fieldParams.leftMargin = dp(7);
            buttons.addView(addField, fieldParams);
            tableCard.addView(buttons);

            for (GameDataTable.Record record : table.getRecords()) {
                LinearLayout recordCard = row();
                recordCard.setPadding(dp(9), dp(8), dp(9), dp(8));
                recordCard.setBackground(drawable(0xFF292047, 1));
                String firstField = table.getFields().isEmpty() ? "Registro" : table.getFields().get(0);
                String title = record.get(firstField).isEmpty() ? "Registro sin nombre" : record.get(firstField);
                LinearLayout recordInfo = column();
                recordInfo.addView(text(title, 12, WHITE, true));
                recordInfo.addView(text(recordSummary(table, record), 10, MUTED, false), spaced(0, 3, 0, 0));
                recordCard.addView(recordInfo, new LinearLayout.LayoutParams(0, -2, 1));
                recordCard.addView(text("›", 19, ACCENT, true), new LinearLayout.LayoutParams(dp(18), -1));
                recordCard.setOnClickListener(v -> editDataRecord(table, record, false));
                tableCard.addView(recordCard, spaced(0, 7, 0, 0));
            }
            body.addView(tableCard, spaced(0, 0, 0, 12));
        }
    }

    private void createDataTable() {
        LinearLayout form = column();
        EditText name = editText("", "Nombre de tabla (ej. Misiones)");
        name.setSingleLine(true);
        EditText fields = editText("Nombre, Tipo, Valor", "Campos separados por comas");
        fields.setSingleLine(true);
        form.addView(name, spaced(0, 5, 0, 8));
        form.addView(fields, spaced(0, 0, 0, 0));
        new AlertDialog.Builder(this).setTitle("Nueva tabla").setMessage("Elige los campos que tendrá cada registro.").setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear tabla", (dialog, which) -> {
                    String tableName = name.getText().toString().trim();
                    List<String> columnNames = new ArrayList<>();
                    for (String field : fields.getText().toString().split(",")) if (!field.trim().isEmpty()) columnNames.add(field.trim());
                    if (tableName.isEmpty() || columnNames.isEmpty()) {
                        Toast.makeText(this, "Escribe un nombre y al menos un campo.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    project.getDataTables().add(new GameDataTable(null, tableName, columnNames));
                    persistProject(); showEditor(3);
                }).show();
    }

    private void createItemCatalog() {
        GameDataTable catalog = null;
        for (GameDataTable table : project.getDataTables()) {
            if (table.getName().equalsIgnoreCase("Objetos") || table.getName().equalsIgnoreCase("Items")
                    || table.getName().equalsIgnoreCase("Ítems")) {
                catalog = table;
                break;
            }
        }
        if (catalog == null) {
            catalog = new GameDataTable(null, "Objetos", java.util.Arrays.asList(
                    "Nombre", "Descripción", "Efecto", "Variable", "Ranura", "Ataque", "Defensa", "Velocidad"));
            project.getDataTables().add(catalog);
        } else {
            for (String field : new String[]{"Nombre", "Descripción", "Efecto", "Variable", "Ranura", "Ataque", "Defensa", "Velocidad"}) {
                catalog.addField(field);
            }
        }
        persistProject();
        showEditor(3);
    }

    private void renameDataTable(GameDataTable table) {
        EditText name = editText(table.getName(), "Nombre de tabla");
        name.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Renombrar tabla").setView(name)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    table.setName(name.getText().toString());
                    persistProject(); showEditor(3);
                }).show();
    }

    private void addDataField(GameDataTable table) {
        EditText field = editText("", "Nombre del campo");
        field.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Añadir campo").setView(field)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Añadir", (dialog, which) -> {
                    if (!table.addField(field.getText().toString())) {
                        Toast.makeText(this, "Ese campo ya existe o está vacío.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    persistProject(); showEditor(3);
                }).show();
    }

    private void addDataRecord(GameDataTable table) {
        GameDataTable.Record record = table.addRecord();
        editDataRecord(table, record, true);
    }

    private void editDataRecord(GameDataTable table, GameDataTable.Record record, boolean newRecord) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = column();
        form.setPadding(dp(4), dp(4), dp(4), dp(10));
        Map<String, EditText> inputs = new LinkedHashMap<>();
        for (String field : table.getFields()) {
            form.addView(text(field, 11, MUTED, true), spaced(0, 7, 0, 3));
            EditText input = editText(record.get(field), field);
            input.setSingleLine(true);
            form.addView(input, spaced(0, 0, 0, 4));
            inputs.put(field, input);
        }
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(newRecord ? "Nuevo registro" : table.getName())
                .setView(scroll)
                .setNegativeButton("Cancelar", (d, which) -> { if (newRecord) table.getRecords().remove(record); })
                .setPositiveButton("Guardar", (d, which) -> {
                    for (Map.Entry<String, EditText> entry : inputs.entrySet()) record.put(entry.getKey(), entry.getValue().getText().toString().trim());
                    persistProject(); showEditor(3);
                }).create();
        dialog.setOnCancelListener(d -> { if (newRecord) table.getRecords().remove(record); });
        dialog.show();
    }

    private void confirmDeleteTable(GameDataTable table) {
        new AlertDialog.Builder(this).setTitle("Eliminar " + table.getName() + "?")
                .setMessage("También se borrarán sus registros.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Eliminar", (dialog, which) -> {
                    project.getDataTables().remove(table);
                    persistProject(); showEditor(3);
                }).show();
    }

    private String recordSummary(GameDataTable table, GameDataTable.Record record) {
        StringBuilder summary = new StringBuilder();
        for (int i = 1; i < table.getFields().size(); i++) {
            String field = table.getFields().get(i);
            String value = record.get(field);
            if (value.isEmpty()) continue;
            if (summary.length() > 0) summary.append("  ·  ");
            summary.append(field).append(": ").append(value);
            if (summary.length() > 90) { summary.append("…"); break; }
        }
        return summary.length() == 0 ? "Toca para editar sus datos" : summary.toString();
    }

    private void promptGenericBattle() {
        LinearLayout form = column();
        EditText firstTeam = numericEditText("1", "Combatientes del equipo A · 1–4");
        EditText secondTeam = numericEditText("1", "Combatientes del equipo B · 1–4");
        form.addView(text("Tamaño de equipos", 14, WHITE, true), spaced(0, 0, 0, 7));
        form.addView(firstTeam, spaced(0, 0, 0, 8));
        form.addView(secondTeam);
        new AlertDialog.Builder(this).setTitle("Nuevo combate de prueba")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Configurar", (dialog, which) -> configureGenericBattle(
                        Math.max(1, Math.min(4, number(firstTeam.getText().toString(), 1))),
                        Math.max(1, Math.min(4, number(secondTeam.getText().toString(), 1)))))
                .show();
    }

    private void promptTableBattle() {
        List<GameDataTable> candidates = new ArrayList<>();
        for (GameDataTable table : project.getDataTables()) if (table.getRecords().size() >= 2) candidates.add(table);
        if (candidates.isEmpty()) {
            Toast.makeText(this, "Agrega al menos dos filas a una tabla para usarla como participantes.", Toast.LENGTH_LONG).show();
            return;
        }
        Spinner tables = new Spinner(this);
        List<String> labels = new ArrayList<>();
        for (GameDataTable table : candidates) labels.add(table.getName() + " · " + table.getRecords().size() + " filas");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        tables.setAdapter(adapter);
        LinearLayout form = column();
        form.addView(text("Elige cualquier tabla con dos o más registros.", 12, MUTED, false), spaced(0, 0, 0, 8));
        form.addView(tables);
        new AlertDialog.Builder(this).setTitle("Datos de combate")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Asignar campos", (dialog, which) -> configureTableBattle(candidates.get(tables.getSelectedItemPosition())))
                .show();
    }

    private void configureTableBattle(GameDataTable table) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = column();
        form.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(form);
        form.addView(text(table.getName() + " · " + table.getRecords().size() + " registros", 14, WHITE, true), spaced(0, 0, 0, 3));
        form.addView(text("Asigna tus columnas. Si no eliges Equipo, las filas se dividen en dos grupos por orden.", 11, MUTED, false), spaced(0, 0, 0, 7));
        List<String> fields = new ArrayList<>();
        fields.add("(Sin campo)");
        fields.addAll(table.getFields());
        int defaultNameField = findFieldIndex(table, "nombre", "name", "actor", "personaje");
        if (defaultNameField == 0 && table.getFields().size() > 0) defaultNameField = 1;
        Spinner nameField = addTableFieldPicker(form, "Nombre visible", fields, defaultNameField);
        Spinner teamField = addTableFieldPicker(form, "Equipo / facción", fields, findFieldIndex(table, "equipo", "team", "faccion", "facción", "bando", "side"));
        Spinner hpField = addTableFieldPicker(form, "Vitalidad", fields, findFieldIndex(table, "vitalidad", "vida", "salud", "hp", "ps", "health"));
        Spinner attackField = addTableFieldPicker(form, "Potencia", fields, findFieldIndex(table, "potencia", "ataque", "fuerza", "attack", "power"));
        Spinner defenseField = addTableFieldPicker(form, "Defensa", fields, findFieldIndex(table, "defensa", "armadura", "defense", "armor"));
        Spinner speedField = addTableFieldPicker(form, "Velocidad", fields, findFieldIndex(table, "velocidad", "agilidad", "speed", "agility"));
        Spinner actionField = addTableFieldPicker(form, "Acción por defecto", fields, findFieldIndex(table, "acción", "accion", "action", "ai"));
        new AlertDialog.Builder(this).setTitle("Asignar campos · " + table.getName())
                .setView(scroll).setNegativeButton("Volver", (dialog, which) -> promptTableBattle())
                .setPositiveButton("Probar combate", (dialog, which) -> {
                    String name = selectedTableField(nameField, fields);
                    String team = selectedTableField(teamField, fields);
                    String hp = selectedTableField(hpField, fields);
                    String attack = selectedTableField(attackField, fields);
                    String defense = selectedTableField(defenseField, fields);
                    String speed = selectedTableField(speedField, fields);
                    try {
                        List<TurnBattleEngine.Combatant> combatants = BattleTableAdapter.createCombatants(
                                table, name, team, hp, attack, defense, speed,
                                selectedTableField(actionField, fields));
                        TurnBattleEngine.BattleSession session = new TurnBattleEngine().createBattle(combatants);
                        showGenericBattleRound(session, "Datos tomados de «" + table.getName() + "». Elige las acciones de cada integrante.");
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private Spinner addTableFieldPicker(LinearLayout form, String title, List<String> fields, int preferredIndex) {
        form.addView(text(title, 11, MUTED, true), spaced(0, 5, 0, 1));
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, fields);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        if (preferredIndex > 0 && preferredIndex < fields.size()) spinner.setSelection(preferredIndex);
        form.addView(spinner, spaced(0, 0, 0, 2));
        return spinner;
    }

    private int findFieldIndex(GameDataTable table, String... suggestions) {
        for (int fieldIndex = 0; fieldIndex < table.getFields().size(); fieldIndex++) {
            String field = table.getFields().get(fieldIndex).trim().toLowerCase(java.util.Locale.ROOT);
            for (String suggestion : suggestions) if (field.equals(suggestion.toLowerCase(java.util.Locale.ROOT))) return fieldIndex + 1;
        }
        return 0;
    }

    private String selectedTableField(Spinner spinner, List<String> options) {
        int position = spinner.getSelectedItemPosition();
        return position <= 0 || position >= options.size() ? "" : options.get(position);
    }

    private void configureGenericBattle(int firstCount, int secondCount) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = column();
        form.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(form);
        List<EditText[]> actors = new ArrayList<>();
        List<String> teams = new ArrayList<>();
        addBattleTeamFields(form, "Equipo A", firstCount, actors, teams, 1);
        addBattleTeamFields(form, "Equipo B", secondCount, actors, teams, 2);
        new AlertDialog.Builder(this).setTitle("Atributos de combatientes")
                .setView(scroll).setNegativeButton("Volver", (dialog, which) -> promptGenericBattle())
                .setPositiveButton("Crear combate", (dialog, which) -> {
                    List<TurnBattleEngine.Combatant> combatants = new ArrayList<>();
                    for (int i = 0; i < actors.size(); i++) {
                        EditText[] fields = actors.get(i);
                        String name = fields[0].getText().toString().trim();
                        if (name.isEmpty()) name = "Combatiente " + (i + 1);
                        int hp = Math.max(1, Math.min(999, number(fields[1].getText().toString(), 30)));
                        int attack = Math.max(1, Math.min(999, number(fields[2].getText().toString(), 10)));
                        int defense = Math.max(1, Math.min(999, number(fields[3].getText().toString(), 8)));
                        int speed = Math.max(0, Math.min(999, number(fields[4].getText().toString(), 5)));
                        combatants.add(new TurnBattleEngine.Combatant(name, "", teams.get(i), hp, attack, defense, speed));
                    }
                    TurnBattleEngine.BattleSession session = new TurnBattleEngine().createBattle(combatants);
                    showGenericBattleRound(session, "Elige una acción para cada integrante.");
                }).show();
    }

    private void addBattleTeamFields(LinearLayout form, String team, int count,
                                     List<EditText[]> actors, List<String> teams, int teamIndex) {
        form.addView(text(team.toUpperCase(), 13, MINT, true), spaced(0, 8, 0, 5));
        for (int i = 0; i < count; i++) {
            LinearLayout card = card();
            card.addView(text("Integrante " + (i + 1), 12, WHITE, true), spaced(0, 0, 0, 5));
            EditText name = editText(team + " " + (i + 1), "Nombre");
            name.setSingleLine(true);
            card.addView(name, spaced(0, 0, 0, 6));
            EditText hp = numericEditText("30", "Vitalidad · 1–999");
            EditText attack = numericEditText("10", "Potencia · 1–999");
            EditText defense = numericEditText("8", "Defensa · 1–999");
            EditText speed = numericEditText(teamIndex == 1 ? "6" : "5", "Velocidad · 0–999");
            LinearLayout firstStats = row();
            LinearLayout.LayoutParams hpWidth = new LinearLayout.LayoutParams(0, -2, 1);
            hpWidth.rightMargin = dp(3);
            LinearLayout.LayoutParams attackWidth = new LinearLayout.LayoutParams(0, -2, 1);
            attackWidth.leftMargin = dp(3);
            firstStats.addView(hp, hpWidth);
            firstStats.addView(attack, attackWidth);
            LinearLayout secondStats = row();
            LinearLayout.LayoutParams defenseWidth = new LinearLayout.LayoutParams(0, -2, 1);
            defenseWidth.rightMargin = dp(3);
            LinearLayout.LayoutParams speedWidth = new LinearLayout.LayoutParams(0, -2, 1);
            speedWidth.leftMargin = dp(3);
            secondStats.addView(defense, defenseWidth);
            secondStats.addView(speed, speedWidth);
            card.addView(firstStats, spaced(0, 0, 0, 6));
            card.addView(secondStats);
            form.addView(card, spaced(0, 0, 0, 6));
            actors.add(new EditText[]{name, hp, attack, defense, speed});
            teams.add(team);
        }
    }

    private void showGenericBattleRound(TurnBattleEngine.BattleSession session, String lastLog) {
        StringBuilder status = new StringBuilder();
        String activeTeam = "";
        for (TurnBattleEngine.Combatant combatant : session.getCombatants()) {
            if (!activeTeam.equalsIgnoreCase(combatant.getTeam())) {
                if (status.length() > 0) status.append('\n');
                activeTeam = combatant.getTeam();
                status.append(activeTeam).append('\n');
            }
            status.append(combatant.isFainted() ? "✕ " : "• ").append(combatant.getName())
                    .append("  ").append(combatant.getHp()).append('/').append(combatant.getMaxHp()).append(" vitalidad\n");
        }
        status.append('\n').append(lastLog);
        if (session.isFinished()) status.append("\n\nVictoria: ").append(session.getWinnerTeam());
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("COMBATE · RONDA " + (session.getRound() + 1))
                .setMessage(status.toString()).setNegativeButton("Cerrar", null)
                .setPositiveButton(session.isFinished() ? "Listo" : "Elegir acciones", null).create();
        dialog.setOnShowListener(visible -> {
            if (session.isFinished()) return;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                dialog.dismiss();
                promptGenericBattleActions(session);
            });
        });
        dialog.show();
    }

    private void promptGenericBattleActions(TurnBattleEngine.BattleSession session) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = column();
        form.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(form);
        List<TurnBattleEngine.Combatant> actors = new ArrayList<>();
        List<Spinner> choices = new ArrayList<>();
        String[] actionNames = {"Atacar · objetivo enemigo", "Curar · aliado más herido", "Defender · reducir siguiente golpe", "Esperar"};
        for (TurnBattleEngine.Combatant actor : session.getCombatants()) {
            if (actor.isFainted()) continue;
            form.addView(text(actor.getTeam() + " · " + actor.getName(), 13, WHITE, true), spaced(0, 6, 0, 3));
            Spinner action = new Spinner(this);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, actionNames);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            action.setAdapter(adapter);
            action.setSelection(actor.getDefaultAction().ordinal());
            form.addView(action, spaced(0, 0, 0, 3));
            actors.add(actor);
            choices.add(action);
        }
        new AlertDialog.Builder(this).setTitle("Acciones · ronda " + (session.getRound() + 1))
                .setView(scroll).setNegativeButton("Cancelar", null)
                .setPositiveButton("Resolver ronda", (dialog, which) -> {
                    Map<TurnBattleEngine.Combatant, TurnBattleEngine.Action> selected = new LinkedHashMap<>();
                    for (int i = 0; i < actors.size(); i++) {
                        TurnBattleEngine.Combatant actor = actors.get(i);
                        int choice = choices.get(i).getSelectedItemPosition();
                        if (choice == 1) selected.put(actor, TurnBattleEngine.Action.heal("Curar", actor.getAttack()));
                        else if (choice == 2) selected.put(actor, TurnBattleEngine.Action.defend("Defender"));
                        else if (choice == 3) selected.put(actor, TurnBattleEngine.Action.waitAction());
                        else selected.put(actor, TurnBattleEngine.Action.attack("Ataque", actor.getType(), actor.getAttack()));
                    }
                    TurnBattleEngine.RoundResult result = session.playRound(selected);
                    showGenericBattleRound(session, result.log);
                }).show();
    }

    private int number(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private void buildLogicSection(LinearLayout body) {
        LinearLayout intro = card();
        intro.addView(pill("BLOQUES SIN CÓDIGO", PANEL_LIGHT, ACCENT), wrap());
        intro.addView(text("Dale vida a tu juego", 20, WHITE, true), spaced(0, 12, 0, 4));
        intro.addView(text(project.isCModeEnabled()
                ? "El modo C controla la ROM completa. Estos eventos visuales se conservan en el proyecto y se usan cuando desactivas el modo C."
                : "Los eventos unen una condición con una acción. Empieza con mensajes, botones, banderas y cambios de escena.", 13, MUTED, false));
        body.addView(intro, spaced(0, 0, 0, 12));

        TextView add = actionButton("＋  Crear evento", true);
        add.setOnClickListener(v -> createEvent());
        body.addView(add, spaced(0, 0, 0, 12));
        GameScene scene = currentScene();
        LinearLayout events = card();
        events.addView(text((scene == null ? "Escena" : scene.getName()) + " · eventos", 15, WHITE, true), spaced(0, 0, 0, 8));
        if (scene == null || scene.getEvents().isEmpty()) {
            events.addView(text("Aún no hay bloques. Crea un evento para abrir el primer diálogo.", 13, MUTED, false));
        } else {
            for (GameEvent event : scene.getEvents()) {
                LinearLayout block = row();
                block.setPadding(dp(10), dp(11), dp(10), dp(11));
                block.setBackground(drawable(0xFF292047, 1));
                View dot = new View(this);
                dot.setBackground(drawable(event.getAction() == GameEvent.Action.SHOW_TEXT ? 0xFFF0C76A : ACCENT, 1));
                block.addView(dot, new LinearLayout.LayoutParams(dp(9), dp(9)));
                LinearLayout details = column();
                details.addView(text(eventSummary(event), 12, WHITE, true));
                String sub = eventDetail(event);
                details.addView(text(sub, 11, MUTED, false), spaced(0, 4, 0, 0));
                if (event.getAction() == GameEvent.Action.RUN_SCRIPT) {
                    details.setOnClickListener(v -> promptEventScript(scene, event));
                    details.setContentDescription("Editar script");
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
                p.leftMargin = dp(9);
                block.addView(details, p);
                TextView condition = text(event.getCondition() == GameEvent.Condition.NONE ? "◇" : "◆", 15,
                        event.getCondition() == GameEvent.Condition.NONE ? MUTED : MINT, true);
                condition.setGravity(Gravity.CENTER);
                condition.setContentDescription("Editar condición del evento");
                condition.setOnClickListener(v -> editEventCondition(scene, event));
                block.addView(condition, new LinearLayout.LayoutParams(dp(30), dp(32)));
                TextView delete = text("×", 20, MUTED, true);
                delete.setGravity(Gravity.CENTER);
                delete.setOnClickListener(v -> { scene.getEvents().remove(event); persistProject(); showEditor(4); });
                block.addView(delete, new LinearLayout.LayoutParams(dp(26), dp(32)));
                events.addView(block, spaced(0, 5, 0, 0));
            }
        }
        body.addView(events, spaced(0, 0, 0, 12));
        LinearLayout tip = card();
        tip.setBackground(drawable(0xFF292047, 1));
        tip.addView(text("Prueba rápida", 14, MINT, true));
        tip.addView(text(project.isCModeEnabled()
                ? "“Probar” compila game_main() y ejecuta esos mismos bytes de ROM con el núcleo mGBA."
                : "“Probar” arranca la ROM que genera el exportador dentro del núcleo mGBA. Los eventos que todavía no compila la ROM se señalan en Exportar.", 12, MUTED, false), spaced(0, 5, 0, 0));
        body.addView(tip);
    }

    private void buildExportSection(LinearLayout body) {
        LinearLayout intro = card();
        intro.addView(text("Lleva tu proyecto contigo", 19, WHITE, true));
        intro.addView(text("Guarda un archivo editable para compartirlo o continúa trabajando en otro dispositivo.", 13, MUTED, false), spaced(0, 6, 0, 12));
        TextView projectExport = actionButton("Guardar proyecto  ·  .gba-project", true);
        projectExport.setOnClickListener(v -> requestExport(REQUEST_EXPORT_PROJECT));
        intro.addView(projectExport);
        body.addView(intro, spaced(0, 0, 0, 12));

        LinearLayout romCard = card();
        romCard.addView(pill("ROM GBA EJECUTABLE", 0xFF163D39, 0xFF8AE7D0), wrap());
        romCard.addView(text("Exportar juego", 18, WHITE, true), spaced(0, 12, 0, 4));
        String romDescription = project.isCModeEnabled()
                ? "Compila el programa C seleccionado como una ROM ARM para GBA. “Probar” ejecuta esos mismos bytes en el núcleo mGBA integrado."
                : "Empaqueta todas las escenas en una ROM GBA. El héroe responde a la cruceta y los portales pueden cambiar de escena al tocar A. “Probar” ejecuta esta misma ROM con mGBA.";
        romCard.addView(text(romDescription, 13, MUTED, false), spaced(0, 0, 0, 12));
        TextView romExport = actionButton("Exportar ROM  ·  .gba", false);
        romExport.setOnClickListener(v -> {
            if (!project.isCModeEnabled() && validator.hasErrors(project)) {
                showValidationIssues();
                return;
            }
            List<String> warnings = project.isCModeEnabled() ? new ArrayList<>() : new GbaRomExporter().getExportWarnings(project);
            if (warnings.isEmpty()) requestExport(REQUEST_EXPORT_ROM);
            else new AlertDialog.Builder(this).setTitle("Funciones aún no compiladas")
                    .setMessage(android.text.TextUtils.join("\n\n", warnings))
                    .setNegativeButton("Volver", null)
                    .setPositiveButton("Exportar ROM", (dialog, which) -> requestExport(REQUEST_EXPORT_ROM)).show();
        });
        romCard.addView(romExport);
        TextView patchExport = actionButton("Exportar BPS con una ROM base", false);
        patchExport.setOnClickListener(v -> startCompiledPatch());
        romCard.addView(patchExport, spaced(0, 8, 0, 0));
        final GameProject boundProject = project;
        RomBaseIdentity pinned = boundProject.getPatchBaseIdentity();
        if (pinned != null) {
            romCard.addView(text("ROM base guardada · SHA-256 " + pinned.sha256.substring(0,12), 12, MUTED, false),
                    spaced(0, 8, 0, 0));
            TextView forgetBase = actionButton("Desvincular ROM base", false);
            forgetBase.setOnClickListener(v -> {
                if (compilingRom) return;
                new AlertDialog.Builder(this).setTitle("Desvincular ROM base")
                    .setMessage("No borra la ROM ni cambia los parches ya guardados. Podrás elegir otra base al exportar.")
                    .setNegativeButton("Cancelar", null).setPositiveButton("Desvincular", (d,w) -> {
                        if (compilingRom || project != boundProject || project.getPatchBaseIdentity() != pinned) return;
                        project.setPatchBaseIdentity(null);
                        persistProject();
                        showEditor(section);
                    }).show();
            });
            romCard.addView(forgetBase, spaced(0, 6, 0, 0));
        }
        romCard.addView(text(project.isCModeEnabled()
                ? "El código C define por completo esta ROM de 4 MiB. El editor integra TinyCC para ARM7TDMI y el SDK documentado en gba-sdk/README.md; Bloques C incluye arrays enteros y de estructuras con límites seguros, más bucles for ascendentes o descendentes. El C generado se verifica en mGBA antes de publicarlo."
                : "La ROM compila sprites, tiles, colisiones, física de plataformas, menús de elección, eventos condicionales, comparaciones numéricas, tablas enlazadas, guardado SRAM, inventario, equipo, combates de hasta ocho unidades, dos pistas musicales y muestras de onda. Cada pista admite 21 notas (20 si la condicionas con un número) y puede repetirse.", 11, MUTED, false), spaced(0, 9, 0, 0));
        body.addView(romCard, spaced(0, 0, 0, 12));

        LinearLayout report = card();
        report.addView(text("Revisión del proyecto", 15, WHITE, true), spaced(0, 0, 0, 8));
        List<ProjectValidator.Issue> issues = validator.validate(project);
        if (project.isCModeEnabled()) {
            report.addView(text("El modo C compila game_main() de forma independiente; los avisos del mapa y eventos visuales no afectan a esta ROM.", 13, MINT, true));
        } else if (issues.isEmpty()) {
            report.addView(text("✓  Sin errores · listo para guardar", 13, MINT, true));
        } else {
            for (ProjectValidator.Issue issue : issues) {
                int c = issue.level == ProjectValidator.Level.ERROR ? 0xFFFF9D9D : 0xFFFFD28C;
                report.addView(text((issue.level == ProjectValidator.Level.ERROR ? "!  " : "·  ") + issue.message, 12, c, false), spaced(0, 4, 0, 0));
            }
        }
        body.addView(report);
    }

    private void createEvent() {
        GameScene scene = currentScene();
        if (scene == null) return;
        String[] choices = {
                "Al iniciar → mostrar diálogo",
                "Al tocar → mostrar diálogo",
                "Al pulsar A → activar bandera",
                "Al tocar → cambiar de escena",
                "Al pulsar B → mover al héroe",
                "Al tocar → iniciar combate",
                "Al tocar → añadir criatura al equipo",
                "Al pulsar A → dar un objeto",
                "Al pulsar A → definir variable",
                "Al pulsar A → sumar a variable",
            "Al pulsar A → mostrar diálogo",
            "Al pulsar A → reproducir tono",
                "Al iniciar → música pista 1",
                "Al iniciar → música pista 2",
            "Al pulsar B → reproducir muestra",
                "Al pulsar START → guardar partida",
                "Al iniciar → activar guardado automático",
                "Al pulsar SELECT → abrir inventario",
                "Al pulsar START → abrir equipo",
                "Al pulsar A → leer un dato de tabla",
                "Al pulsar A → elegir una opción",
                "Al pulsar A → ejecutar script",
                "Al pulsar A → usar objeto",
                "Al pulsar A → equipar objeto",
                "Abrir ranuras de equipo",
                "Al pulsar A → mostrar texto de tabla"
        };
        String[] categories = {"Diálogos y escenas", "Movimiento", "Variables y guardado",
                "Inventario y equipo", "Combate", "Audio", "Tablas de datos", "Lógica y scripts"};
        int[][] mappings = {
                {0, 1, 3, 10, 20}, {4}, {2, 8, 9, 15, 16}, {6, 7, 17, 18, 22, 23, 24}, {5}, {11, 12, 13, 14}, {19, 25}, {21}
        };
        new AlertDialog.Builder(this).setTitle("Elige una categoría")
                .setItems(categories, (dialog, category) -> {
                    int[] mapping = mappings[category];
                    String[] actions = new String[mapping.length];
                    for (int i = 0; i < mapping.length; i++) actions[i] = choices[mapping[i]];
                    new AlertDialog.Builder(this).setTitle(categories[category]).setItems(actions,
                            (ignored, selected) -> createEventChoice(scene, mapping[selected])).setNegativeButton("Volver", null).show();
                }).show();
    }

    private void createEventChoice(GameScene scene, int which) {
        {
            if (which == 0) promptEventText(scene, GameEvent.Trigger.ON_START, GameEvent.Action.SHOW_TEXT, "", "");
            else if (which == 1) promptEventText(scene, GameEvent.Trigger.INTERACT, GameEvent.Action.SHOW_TEXT, eventTarget(), "");
            else if (which == 2) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SET_FLAG, "A", "llave", ""));
                persistProject(); showEditor(4);
            } else if (which == 3) chooseDestination(scene);
            else if (which == 4) {
                GameObject hero = findHero(scene);
                if (hero == null) Toast.makeText(this, "Añade un personaje primero.", Toast.LENGTH_SHORT).show();
                else {
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.MOVE_OBJECT, "B", "8,0", "", hero.getId()));
                    persistProject(); showEditor(4);
                }
            } else if (which == 5) {
                promptEventBattle(scene);
            } else if (which == 6) {
                promptEventObject(scene, GameEvent.Trigger.INTERACT, GameEvent.Action.ADD_CREATURE, eventTarget(), "Nombre de la criatura", "Criatura nueva", "");
            } else if (which == 7) {
                promptEventObject(scene, GameEvent.Trigger.BUTTON, GameEvent.Action.GIVE_ITEM, "A", "Nombre del objeto", "Poción", "1");
            } else if (which == 8) {
                promptEventVariable(scene, GameEvent.Action.SET_VARIABLE);
            } else if (which == 9) {
                promptEventVariable(scene, GameEvent.Action.ADD_VARIABLE);
            } else if (which == 10) {
                promptEventText(scene, GameEvent.Trigger.BUTTON, GameEvent.Action.SHOW_TEXT, "A", "");
            } else if (which == 11) {
                promptEventTone(scene);
            } else if (which == 12 || which == 13) {
                promptEventMusic(scene, which == 12 ? 1 : 2);
            } else if (which == 14) {
                promptEventSample(scene);
            } else if (which == 15) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                        GameEvent.Action.SAVE_GAME, "START", "", ""));
                persistProject(); showEditor(4);
            } else if (which == 16) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                        GameEvent.Action.ENABLE_AUTOSAVE, "", "", ""));
                persistProject(); showEditor(4);
            } else if (which == 17) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                        GameEvent.Action.OPEN_INVENTORY, "SELECT", "", ""));
                persistProject(); showEditor(4);
            } else if (which == 18) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                        GameEvent.Action.OPEN_PARTY, "START", "", ""));
                persistProject(); showEditor(4);
            } else if (which == 20) {
                promptEventChoices(scene);
            } else if (which == 21) {
                promptEventScript(scene, null);
            } else if (which == 22) {
                promptEventUseItem(scene);
            } else if (which == 23) {
                promptEventEquipItem(scene);
            } else if (which == 24) {
                promptEventOpenEquipment(scene);
            } else if (which == 25) {
                chooseTableText(scene);
            } else {
                chooseTableValue(scene);
            }
        }
    }

    private void promptEventScript(GameScene scene, GameEvent existing) {
        String starter = "set score 0\nlabel loop\nadd score 1\nif score < 5 jump loop\nflag ready on";
        LinearLayout form = column();
        EditText source = editText(existing == null ? starter : existing.getText(), "Código · usa una instrucción por línea");
        source.setSingleLine(false);
        source.setMinLines(8);
        source.setMaxLines(12);
        source.setGravity(Gravity.TOP | Gravity.START);
        source.setTypeface(Typeface.MONOSPACE);
        source.setTextSize(13);
        source.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        form.addView(text("Reglas propias para cualquier género. Hasta 128 instrucciones por bloque y 4096 pasos por ejecución. setpos y spawn usan coordenadas del mundo completo (hasta 1920×1280 px). Las etiquetas permiten saltar a todo el bloque.",
                12, MUTED, false), spaced(0, 0, 0, 8));
        form.addView(source, spaced(0, 0, 0, 8));
        form.addView(text("set/add/sub/mul/div variable número · flag nombre on|off · toggle nombre · give objeto cantidad · move objeto dx dy · setpos objeto x y · spawn plantilla x y · remove plantilla · scene \"Nombre escena\" · if variable <op> número jump etiqueta · jump etiqueta · label etiqueta · # comentario",
                11, MINT, false));
        new AlertDialog.Builder(this).setTitle(existing == null ? "Script de juego" : "Editar script")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton(existing == null ? "Crear bloque" : "Guardar", (dialog, which) -> {
                    String script = source.getText().toString();
                    try {
                        studio.gba.core.GameScriptCompiler.Program program = studio.gba.core.GameScriptCompiler.compile(script);
                        int capacity = studio.gba.core.GameScriptCompiler.MAX_SCRIPT_BYTES
                                - (existing != null && existing.getCondition().comparesVariable() ? 2 : 0);
                        if (program.encodedSize() > capacity) throw new IllegalArgumentException("El script y los nombres de objeto no caben en los 1024 bytes del bloque GBA.");
                        if (existing == null) scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                                GameEvent.Action.RUN_SCRIPT, "A", "", script));
                        else existing.setText(script);
                        persistProject(); showEditor(4);
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void promptEventChoices(GameScene scene) {
        LinearLayout form = column();
        EditText prompt = editText("¿Qué harás?", "Pregunta · hasta 52 caracteres");
        prompt.setSingleLine(true);
        EditText options = editText("Explorar\nEntrar al edificio\nVolver", "Una opción por línea · 2 o 3");
        options.setSingleLine(false);
        options.setMinLines(3);
        options.setMaxLines(3);
        options.setGravity(Gravity.TOP | Gravity.START);
        options.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText result = editText("opcion", "Variable para guardar la elección");
        result.setSingleLine(true);
        form.addView(prompt, spaced(0, 4, 0, 8));
        form.addView(options, spaced(0, 0, 0, 8));
        form.addView(result);
        new AlertDialog.Builder(this).setTitle("Menú de opciones · A")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear menú", (dialog, which) -> {
                    String question = prompt.getText().toString().trim();
                    String variable = result.getText().toString().trim();
                    List<String> labels = new ArrayList<>();
                    for (String line : options.getText().toString().split("\\r?\\n")) {
                        if (!line.trim().isEmpty()) labels.add(line.trim());
                    }
                    if (question.isEmpty()) question = "Elige una opción";
                    if (variable.isEmpty()) variable = "opcion";
                    if (labels.size() < 2 || labels.size() > 3 || question.length() > 52) {
                        Toast.makeText(this, "Usa una pregunta breve y de 2 a 3 opciones.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    for (String label : labels) if (label.length() > 51) {
                        Toast.makeText(this, "Cada opción debe caber en la pantalla GBA (51 caracteres).", Toast.LENGTH_LONG).show();
                        return;
                    }
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                            GameEvent.Action.SHOW_CHOICES, "A", question, String.join("\n", labels), variable));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventBattle(GameScene scene) {
        new AlertDialog.Builder(this).setTitle("Crear encuentro")
                .setItems(new String[]{"Combate rápido · 1 contra 1", "Usar una tabla de datos · hasta 8 unidades"},
                        (dialog, selected) -> {
                            if (selected == 0) promptQuickEventBattle(scene);
                            else promptEventBattleTable(scene);
                        }).setNegativeButton("Cancelar", null).show();
    }

    private void promptQuickEventBattle(GameScene scene) {
        LinearLayout form = column();
        EditText enemy = editText("Rival", "Nombre del rival"); enemy.setSingleLine(true);
        EditText hp = numericEditText("12", "Vitalidad rival · 1–99");
        EditText playerAttack = numericEditText("4", "Daño de A · 1–30");
        EditText enemyAttack = numericEditText("2", "Daño de respuesta · 1–99");
        form.addView(enemy, spaced(0, 4, 0, 8));
        form.addView(hp, spaced(0, 0, 0, 8));
        form.addView(playerAttack, spaced(0, 0, 0, 8));
        form.addView(enemyAttack);
        new AlertDialog.Builder(this).setTitle("Combate por turnos")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear combate", (dialog, which) -> {
                    String name = enemy.getText().toString().trim();
                    if (name.isEmpty()) name = "Rival";
                    int enemyHp = Math.max(1, Math.min(99, number(hp.getText().toString(), 12)));
                    int attack = Math.max(1, Math.min(30, number(playerAttack.getText().toString(), 4)));
                    int counter = Math.max(1, Math.min(99, number(enemyAttack.getText().toString(), 2)));
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT,
                            GameEvent.Action.START_BATTLE, eventTarget(), enemyHp + "," + attack + "," + counter, "", name));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventBattleTable(GameScene scene) {
        List<GameDataTable> candidates = new ArrayList<>();
        for (GameDataTable table : project.getDataTables()) if (table.getRecords().size() >= 2) candidates.add(table);
        if (candidates.isEmpty()) {
            Toast.makeText(this, "Crea una tabla con al menos dos participantes.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = candidates.get(i).getName() + " · " + candidates.get(i).getRecords().size() + " registros";
        new AlertDialog.Builder(this).setTitle("Elegir tabla de participantes")
                .setItems(labels, (dialog, selected) -> configureEventBattleTable(scene, candidates.get(selected)))
                .setNegativeButton("Cancelar", null).show();
    }

    private void configureEventBattleTable(GameScene scene, GameDataTable table) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = column();
        form.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(form);
        form.addView(text("El evento guarda el enlace a esta tabla y sus campos. La ROM admite 2 equipos y 2–8 unidades; la primera facción que aparezca en la tabla será la del jugador. Atributos: hasta 99.", 11, MUTED, false), spaced(0, 0, 0, 6));
        List<String> fields = new ArrayList<>();
        fields.add("(Sin campo)");
        fields.addAll(table.getFields());
        int defaultName = findFieldIndex(table, "nombre", "name", "actor", "personaje");
        if (defaultName == 0 && !table.getFields().isEmpty()) defaultName = 1;
        Spinner nameField = addTableFieldPicker(form, "Nombre", fields, defaultName);
        Spinner teamField = addTableFieldPicker(form, "Equipo / facción", fields, findFieldIndex(table, "equipo", "team", "faccion", "facción", "bando", "side"));
        Spinner hpField = addTableFieldPicker(form, "Vitalidad", fields, findFieldIndex(table, "vitalidad", "vida", "salud", "hp", "ps", "health"));
        Spinner attackField = addTableFieldPicker(form, "Potencia", fields, findFieldIndex(table, "potencia", "ataque", "fuerza", "attack", "power"));
        Spinner defenseField = addTableFieldPicker(form, "Defensa", fields, findFieldIndex(table, "defensa", "armadura", "defense", "armor"));
        Spinner speedField = addTableFieldPicker(form, "Velocidad", fields, findFieldIndex(table, "velocidad", "agilidad", "speed", "agility"));
        Spinner actionField = addTableFieldPicker(form, "Acción automática (IA rival)", fields, findFieldIndex(table, "acción", "accion", "action", "ai"));
        new AlertDialog.Builder(this).setTitle("Configurar encuentro · " + table.getName())
                .setView(scroll).setNegativeButton("Volver", (dialog, which) -> promptEventBattleTable(scene))
                .setPositiveButton("Vincular encuentro", (dialog, which) -> {
                    String profileValue = BattleTableAdapter.encodeRomProfileValue(table,
                            selectedTableField(nameField, fields), selectedTableField(teamField, fields),
                            selectedTableField(hpField, fields), selectedTableField(attackField, fields),
                            selectedTableField(defenseField, fields), selectedTableField(speedField, fields),
                            selectedTableField(actionField, fields));
                    try {
                        BattleTableAdapter.createRomProfile(table, profileValue);
                        scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT,
                                GameEvent.Action.START_BATTLE, eventTarget(), profileValue, "", table.getId()));
                        persistProject(); showEditor(4);
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(this, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void chooseTableValue(GameScene scene) {
        if (project.getDataTables().isEmpty()) {
            Toast.makeText(this, "Crea primero una tabla en la sección Datos.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[project.getDataTables().size()];
        for (int i = 0; i < names.length; i++) names[i] = project.getDataTables().get(i).getName();
        new AlertDialog.Builder(this).setTitle("Elige la tabla")
                .setItems(names, (dialog, selectedTable) -> chooseTableRecord(scene, project.getDataTables().get(selectedTable)))
                .show();
    }

    private void chooseTableRecord(GameScene scene, GameDataTable table) {
        if (table.getRecords().isEmpty() || table.getFields().isEmpty()) {
            Toast.makeText(this, "Añade registros y campos a esa tabla antes de leerla.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[table.getRecords().size()];
        String labelField = table.getFields().get(0);
        for (int i = 0; i < names.length; i++) {
            String label = table.getRecords().get(i).get(labelField).trim();
            names[i] = label.isEmpty() ? "Registro " + (i + 1) : label;
        }
        new AlertDialog.Builder(this).setTitle("Elige el registro")
                .setItems(names, (dialog, selectedRecord) -> chooseTableField(scene, table, table.getRecords().get(selectedRecord)))
                .show();
    }

    private void chooseTableField(GameScene scene, GameDataTable table, GameDataTable.Record record) {
        String[] fields = table.getFields().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Elige el campo numérico")
                .setItems(fields, (dialog, selectedField) -> {
                    String rawValue = record.get(fields[selectedField]).trim();
                    try {
                        int numericValue = Integer.parseInt(rawValue);
                        if (numericValue < Short.MIN_VALUE || numericValue > Short.MAX_VALUE) throw new NumberFormatException();
                    } catch (NumberFormatException invalid) {
                        Toast.makeText(this, "Este campo debe contener un número entre -32768 y 32767 para incluirlo en la ROM.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    EditText variable = editText("dato", "Variable de destino");
                    variable.setSingleLine(true);
                    new AlertDialog.Builder(this).setTitle("Guardar en variable")
                            .setView(variable).setNegativeButton("Cancelar", null)
                            .setPositiveButton("Crear bloque", (ignored, which) -> {
                                String key = variable.getText().toString().trim();
                                if (key.isEmpty()) key = "dato";
                                String reference = table.getId() + "|" + record.getId() + "|" + fields[selectedField];
                                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                                        GameEvent.Action.SET_VARIABLE_FROM_TABLE, "A", reference, "", key));
                                persistProject(); showEditor(4);
                            }).show();
                }).show();
    }

    private void chooseTableText(GameScene scene) {
        if (project.getDataTables().isEmpty()) {
            Toast.makeText(this, "Crea primero una tabla en la sección Datos.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[project.getDataTables().size()];
        for (int i = 0; i < names.length; i++) names[i] = project.getDataTables().get(i).getName();
        new AlertDialog.Builder(this).setTitle("Elige la tabla de texto")
                .setItems(names, (dialog, index) -> chooseTextTableRecord(scene, project.getDataTables().get(index)))
                .show();
    }

    private void chooseTextTableRecord(GameScene scene, GameDataTable table) {
        if (table.getRecords().isEmpty() || table.getFields().isEmpty()) {
            Toast.makeText(this, "Añade registros y campos antes de crear el diálogo.", Toast.LENGTH_LONG).show();
            return;
        }
        String nameField = table.getFields().get(0);
        String[] names = new String[table.getRecords().size()];
        for (int i = 0; i < names.length; i++) {
            String label = table.getRecords().get(i).get(nameField).trim();
            names[i] = label.isEmpty() ? "Registro " + (i + 1) : label;
        }
        new AlertDialog.Builder(this).setTitle("Elige el registro")
                .setItems(names, (dialog, index) -> chooseTextTableField(scene, table, table.getRecords().get(index)))
                .show();
    }

    private void chooseTextTableField(GameScene scene, GameDataTable table, GameDataTable.Record record) {
        String[] fields = table.getFields().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Elige el campo de texto")
                .setItems(fields, (dialog, index) -> {
                    String value = record.get(fields[index]).trim();
                    if (value.isEmpty()) {
                        Toast.makeText(this, "Ese campo está vacío.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (value.length() > 63) {
                        Toast.makeText(this, "El diálogo en ROM admite hasta 63 caracteres.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    String reference = table.getId() + "|" + record.getId() + "|" + fields[index];
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                            GameEvent.Action.SHOW_TEXT_FROM_TABLE, "A", reference, ""));
                    persistProject();
                    showEditor(4);
                }).show();
    }

    private void editEventCondition(GameScene scene, GameEvent event) {
        String[] choices = {"Sin condición", "Bandera", "Variable", "Inventario", "Comparar con número"};
        new AlertDialog.Builder(this).setTitle("Condición del bloque")
                .setItems(choices, (dialog, selected) -> {
                    if (selected == 0) {
                        event.setCondition(GameEvent.Condition.NONE, "");
                        persistProject(); showEditor(4);
                    } else if (selected == 1) {
                        chooseCondition(event, new GameEvent.Condition[]{GameEvent.Condition.FLAG_TRUE, GameEvent.Condition.FLAG_FALSE},
                                new String[]{"Bandera activada", "Bandera desactivada"}, "Nombre de bandera");
                    } else if (selected == 2) {
                        chooseCondition(event, new GameEvent.Condition[]{GameEvent.Condition.VARIABLE_NONZERO, GameEvent.Condition.VARIABLE_ZERO},
                                new String[]{"Variable distinta de cero", "Variable igual a cero"}, "Nombre de variable");
                    } else if (selected == 3) {
                        promptConditionKey(event, GameEvent.Condition.ITEM_AVAILABLE, "Hay objetos disponibles", "Nombre del objeto");
                    } else {
                        chooseCondition(event,
                                new GameEvent.Condition[]{GameEvent.Condition.VARIABLE_EQUALS, GameEvent.Condition.VARIABLE_NOT_EQUALS,
                                        GameEvent.Condition.VARIABLE_GREATER, GameEvent.Condition.VARIABLE_LESS,
                                        GameEvent.Condition.VARIABLE_AT_LEAST, GameEvent.Condition.VARIABLE_AT_MOST},
                                new String[]{"Es igual a", "Es distinto de", "Es mayor que", "Es menor que", "Es al menos", "Es como máximo"},
                                "Nombre de variable", true);
                    }
                }).show();
    }

    private void chooseCondition(GameEvent event, GameEvent.Condition[] conditions, String[] labels, String hint) {
        chooseCondition(event, conditions, labels, hint, false);
    }

    private void chooseCondition(GameEvent event, GameEvent.Condition[] conditions, String[] labels, String hint,
                                 boolean numericComparison) {
        new AlertDialog.Builder(this).setTitle(numericComparison ? "Comparar variable" : "Elegir condición")
                .setItems(labels, (dialog, selected) -> {
                    GameEvent.Condition condition = conditions[selected];
                    if (numericComparison) promptVariableComparison(event, condition, labels[selected]);
                    else promptConditionKey(event, condition, labels[selected], hint);
                }).setNegativeButton("Volver", null).show();
    }

    private void promptConditionKey(GameEvent event, GameEvent.Condition condition, String title, String hint) {
        EditText key = editText(event.getConditionKey().isEmpty() ? "llave" : event.getConditionKey(), hint);
        key.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(title).setView(key).setNegativeButton("Cancelar", null)
                .setPositiveButton("Aplicar", (ignored, which) -> {
                    String name = key.getText().toString().trim();
                    if (name.isEmpty()) name = "llave";
                    event.setCondition(condition, name);
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptVariableComparison(GameEvent event, GameEvent.Condition condition, String operator) {
        LinearLayout form = column();
        EditText variable = editText(event.getConditionKey().isEmpty() ? "puntos" : event.getConditionKey(), "Variable numérica");
        variable.setSingleLine(true);
        EditText expected = editText(String.valueOf(event.getConditionValue()), "Valor · −32768 a 32767");
        expected.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        expected.setSingleLine(true);
        form.addView(variable, spaced(0, 4, 0, 8));
        form.addView(expected);
        new AlertDialog.Builder(this).setTitle(operator).setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Aplicar", (dialog, which) -> {
                    String name = variable.getText().toString().trim();
                    if (name.isEmpty()) name = "puntos";
                    int value = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, number(expected.getText().toString(), 0)));
                    event.setCondition(condition, name, value);
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventVariable(GameScene scene, GameEvent.Action action) {
        LinearLayout form = column();
        EditText name = editText("puntos", "Nombre de variable");
        name.setSingleLine(true);
        EditText value = editText("1", "Valor numérico · −32768 a 32767");
        value.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        value.setSingleLine(true);
        form.addView(name, spaced(0, 4, 0, 8));
        form.addView(value);
        new AlertDialog.Builder(this).setTitle(action == GameEvent.Action.SET_VARIABLE ? "Definir variable" : "Sumar variable")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    String variable = name.getText().toString().trim();
                    if (variable.isEmpty()) variable = "puntos";
                    int numericValue = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE,
                            number(value.getText().toString(), 1)));
                    String amount = String.valueOf(numericValue);
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, action, "A", amount, "", variable));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventUseItem(GameScene scene) {
        LinearLayout form = column();
        EditText item = editText("Poción", "Nombre del objeto en inventario");
        item.setSingleLine(true);
        EditText variable = editText("", "Variable a cambiar · opcional");
        variable.setSingleLine(true);
        EditText amount = editText("", "Cantidad manual · vacío usa Efecto del catálogo");
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        amount.setSingleLine(true);
        form.addView(item, spaced(0, 4, 0, 8));
        form.addView(variable, spaced(0, 0, 0, 8));
        form.addView(amount, spaced(0, 0, 0, 8));
        form.addView(text("Si el nombre coincide con el catálogo, se usan sus campos Efecto y Variable. Los valores escritos aquí los reemplazan.",
                11, MUTED, false));
        new AlertDialog.Builder(this).setTitle("Usar objeto · A")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    String itemName = item.getText().toString().trim();
                    if (itemName.isEmpty()) itemName = "Poción";
                    String target = variable.getText().toString().trim();
                    String change = amount.getText().toString().trim();
                    GameEvent use = new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.USE_ITEM,
                            "A", change, target, itemName);
                    use.setCondition(GameEvent.Condition.ITEM_AVAILABLE, itemName);
                    scene.getEvents().add(use);
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventEquipItem(GameScene scene) {
        LinearLayout form = column();
        EditText item = editText("Espada", "Objeto disponible en el inventario");
        item.setSingleLine(true);
        EditText slot = editText("", "Ranura · se toma del catálogo si está vacío");
        slot.setSingleLine(true);
        form.addView(item, spaced(0, 4, 0, 8));
        form.addView(slot);
        form.addView(text("Consume una unidad. Una ranura vacía usa el campo Ranura del catálogo; si no existe, usa Arma.",
                11, MUTED, false), spaced(0, 8, 0, 0));
        new AlertDialog.Builder(this).setTitle("Equipar objeto · A")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    String itemName = item.getText().toString().trim();
                    String slotName = slot.getText().toString().trim();
                    if (itemName.isEmpty()) itemName = "Espada";
                    if (slotName.isEmpty()) slotName = "";
                    GameEvent equip = new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.EQUIP_ITEM,
                            "A", "", slotName, itemName);
                    equip.setCondition(GameEvent.Condition.ITEM_AVAILABLE, itemName);
                    scene.getEvents().add(equip);
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventOpenEquipment(GameScene scene) {
        String[] buttons = {"A", "B", "SELECT", "START"};
        new AlertDialog.Builder(this).setTitle("Botón para ver el equipo")
                .setItems(buttons, (dialog, selected) -> {
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                            GameEvent.Action.OPEN_EQUIPMENT, buttons[selected], "", ""));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventTone(GameScene scene) {
        LinearLayout form = column();
        EditText frequency = numericEditText("440", "Frecuencia · 65–2000 Hz");
        EditText duration = numericEditText("8", "Duración · 1–15 cuadros");
        form.addView(frequency, spaced(0, 4, 0, 8));
        form.addView(duration);
        form.addView(text("Usa el canal de tono del GBA; cada cuadro dura cerca de 1/60 s.", 11, MUTED, false), spaced(0, 8, 0, 0));
        new AlertDialog.Builder(this).setTitle("Efecto de tono")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    int hz = Math.max(65, Math.min(2000, number(frequency.getText().toString(), 440)));
                    int frames = Math.max(1, Math.min(15, number(duration.getText().toString(), 8)));
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                            GameEvent.Action.PLAY_TONE, "A", hz + "," + frames, ""));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventMusic(GameScene scene, int track) {
        GameEvent existing = null;
        for (GameEvent event : scene.getEvents()) {
            if (event.getAction() == GameEvent.Action.PLAY_MUSIC
                    && event.getObjectId().startsWith(track + ",")) { existing = event; break; }
        }
        String initialTempo = "120";
        String initialNotes = "C4:1,D4:1,E4:1,G4:2";
        boolean initialLoop = false;
        if (existing != null) {
            String[] current = existing.getValue().split("\\|", 2);
            if (current.length == 2) { initialTempo = current[0]; initialNotes = current[1]; }
            initialLoop = existing.getObjectId().endsWith(",1");
        }
        final GameEvent existingEvent = existing;
        LinearLayout form = column();
        EditText tempo = numericEditText(initialTempo, "Tempo · 60–240 BPM");
        EditText notes = editText(initialNotes, "Notas y duración en pulsos");
        notes.setSingleLine(false);
        notes.setMinLines(2);
        notes.setMaxLines(3);
        notes.setGravity(Gravity.TOP | Gravity.START);
        CheckBox loop = new CheckBox(this);
        loop.setText("Repetir al terminar"); loop.setTextColor(WHITE); loop.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        loop.setChecked(initialLoop);
        form.addView(tempo, spaced(0, 4, 0, 8));
        form.addView(notes);
        form.addView(text("Escribe hasta 21 notas separadas por coma, por ejemplo C4:1,D4:1,R:1,G4:2. Usa R para silencio; cada número indica pulsos.", 11, MUTED, false), spaced(0, 8, 0, 0));
        form.addView(loop, spaced(0, 6, 0, 0));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Secuencia musical")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar música", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int bpm = Math.max(60, Math.min(240, number(tempo.getText().toString(), 120)));
            String pattern = notes.getText().toString().trim().replaceAll("\\s+", "");
            String encoded = bpm + "|" + pattern;
            if (!GbaRomExporter.supportsMusicSequence(encoded)) {
                Toast.makeText(this, "Revisa las notas: tempo 60–240, notas C3–B6, 1–4 pulsos y hasta 21 pasos.", Toast.LENGTH_LONG).show();
                return;
            }
            if (existingEvent != null) {
                existingEvent.setValue(encoded);
                existingEvent.setObjectId(track + "," + (loop.isChecked() ? "1" : "0"));
            }
            else scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.ON_START,
                    GameEvent.Action.PLAY_MUSIC, "", encoded, "", track + "," + (loop.isChecked() ? "1" : "0")));
            persistProject(); showEditor(4); dialog.dismiss();
        }));
        dialog.show();
    }

    private void promptEventSample(GameScene scene) {
        GameEvent existing = null;
        for (GameEvent event : scene.getEvents()) {
            if (event.getAction() == GameEvent.Action.PLAY_SAMPLE && "B".equalsIgnoreCase(event.getTargetId())) {
                existing = event;
                break;
            }
        }
        String initialFrequency = "440";
        String initialDuration = "8";
        LinearLayout form = column();
        String defaultWave = "0123456789ABCDEFEDCBA98765432100";
        if (existing != null) {
            String[] current = existing.getValue().split(",", 3);
            if (current.length == 3) {
                initialFrequency = current[0];
                initialDuration = current[1];
                defaultWave = current[2];
            }
        }
        final GameEvent existingEvent = existing;
        EditText frequency = numericEditText(initialFrequency, "Frecuencia · 65–2000 Hz");
        EditText duration = numericEditText(initialDuration, "Duración · 1–15 cuadros");
        WaveSampleEditorView waveform = new WaveSampleEditorView(this, defaultWave);
        TextView help = text("Arrastra los 32 puntos: alto es volumen 15, abajo es 0.", 11, MUTED, false);
        help.setSingleLine(true);
        help.setEllipsize(TextUtils.TruncateAt.END);
        form.addView(frequency, spaced(0, 4, 0, 8));
        form.addView(duration, spaced(0, 0, 0, 8));
        form.addView(waveform, new LinearLayout.LayoutParams(-1, dp(132)));
        form.addView(help, spaced(0, 6, 0, 0));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Muestra · canal de onda GBA")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar muestra", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int hz = Math.max(65, Math.min(2000, number(frequency.getText().toString(), 440)));
            int frames = Math.max(1, Math.min(15, number(duration.getText().toString(), 8)));
            String encoded = hz + "," + frames + "," + waveform.getWaveform();
            if (!GbaRomExporter.supportsSample(encoded)) {
                Toast.makeText(this, "La muestra debe tener 32 pasos con valores de 0 a 15.", Toast.LENGTH_LONG).show();
                return;
            }
            if (existingEvent != null) existingEvent.setValue(encoded);
            else scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON,
                    GameEvent.Action.PLAY_SAMPLE, "B", encoded, ""));
            persistProject(); showEditor(4); dialog.dismiss();
        }));
        dialog.show();
    }

    private void promptEventObject(GameScene scene, GameEvent.Trigger trigger, GameEvent.Action action,
                                   String triggerTarget, String prompt, String defaultName, String value) {
        EditText input = editText(defaultName, prompt);
        input.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(prompt).setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    String object = input.getText().toString().trim();
                    if (object.isEmpty()) object = defaultName;
                    scene.getEvents().add(new GameEvent(null, trigger, action, triggerTarget, value, "", object));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void promptEventText(GameScene scene, GameEvent.Trigger trigger, GameEvent.Action action, String target, String value) {
        EditText input = editText("Hola, viajero.", "Escribe un diálogo corto");
        new AlertDialog.Builder(this).setTitle("Texto del evento").setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    String body = input.getText().toString().trim();
                    if (body.isEmpty()) body = "Hola, viajero.";
                    scene.getEvents().add(new GameEvent(null, trigger, action, target, value, body));
                    persistProject(); showEditor(4);
                }).show();
    }

    private void chooseDestination(GameScene scene) {
        for (GameScene destination : project.getScenes()) {
            if (!destination.getId().equals(scene.getId())) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GO_TO_SCENE, eventTarget(), destination.getId(), ""));
                persistProject(); showEditor(4);
                return;
            }
        }
        Toast.makeText(this, "Añade otra escena antes de crear un portal.", Toast.LENGTH_SHORT).show();
    }

    private String eventTarget() {
        GameObject selected = selectedObject();
        if (selected != null) return selected.getId();
        GameScene scene = currentScene();
        if (scene != null && !scene.getObjects().isEmpty()) return scene.getObjects().get(0).getId();
        return "";
    }

    private void showPreview() {
        if (compilingRom) return;
        final GameProject sourceProject = project;
        final String sourceSnapshot;
        final GameProject snapshot;
        try {
            sourceSnapshot = codec.encode(sourceProject);
            snapshot = codec.decode(sourceSnapshot);
        }
        catch (RuntimeException error) {
            Toast.makeText(this, "No se pudo preparar el proyecto: " + error.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        compilingRom = true;
        Toast.makeText(this, snapshot.isCModeEnabled() ? "Compilando código C para GBA…" : "Preparando ROM GBA…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            byte[] rom;
            try { rom = compileProjectRom(snapshot); }
            catch (Throwable error) {
                runOnUiThread(() -> {
                    compilingRom = false;
                    if (!isCurrentProject(sourceProject) || !isEditorOpen()) return;
                    if (!isCurrentProjectSnapshot(sourceProject, sourceSnapshot)) {
                        Toast.makeText(this, "El proyecto cambió durante la compilación. Pulsa Probar otra vez.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    previewMode = false;
                    if (snapshot.isCModeEnabled()) showCodeDiagnostic(error);
                    else Toast.makeText(this, "No se pudo compilar la ROM: " + error.getMessage(), Toast.LENGTH_LONG).show();
                });
                return;
            }
            runOnUiThread(() -> {
                compilingRom = false;
                if (!isCurrentProject(sourceProject) || !isEditorOpen()) return;
                if (!isCurrentProjectSnapshot(sourceProject, sourceSnapshot)) {
                    Toast.makeText(this, "El proyecto cambió durante la compilación. Pulsa Probar otra vez.", Toast.LENGTH_LONG).show();
                    return;
                }
                NativeGbaEmulator emulator = null;
                try {
                    emulator = new NativeGbaEmulator();
                    if (!emulator.open(rom)) throw new IllegalStateException("mGBA no pudo abrir la ROM compilada.");
                    if (!isCurrentProject(sourceProject) || !isEditorOpen()
                            || !isCurrentProjectSnapshot(sourceProject, sourceSnapshot)) {
                        emulator.close();
                        return;
                    }
                    if (previewEmulator != null) previewEmulator.close();
                    previewEmulator = emulator;
                    previewMode = true;
                    renderPreview();
                } catch (Throwable error) {
                    if (emulator != null) emulator.close();
                    previewMode = false;
                    Toast.makeText(this, "No se pudo iniciar la ROM: " + error.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }, "gba-rom-compiler").start();
    }

    private byte[] compileProjectRom(GameProject target) throws Exception {
        if (target.isCModeEnabled()) return GbaCCompiler.compile(this, target);
        if (validator.hasErrors(target)) throw new IllegalArgumentException("Corrige los errores del proyecto antes de exportar.");
        return new GbaRomExporter().exportProject(target);
    }

    private void renderPreview() {
        root = baseRoot();
        root.setTag("preview");
        root.setPadding(dp(14), dp(8), dp(14), dp(10));

        LinearLayout top = row();
        TextView back = actionButton("‹  Editor", false);
        back.setOnClickListener(v -> { previewMode = false; showEditor(section); });
        top.addView(back, new LinearLayout.LayoutParams(-2, dp(42)));
        LinearLayout status = column();
        status.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        status.addView(text("PRUEBA DE ROM", 9, MINT, true));
        status.addView(text("mGBA · 240 × 160", 10, MUTED, true));
        top.addView(status, new LinearLayout.LayoutParams(0, dp(42), 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(46)));

        final boolean cMode = project.isCModeEnabled();
        DebugConsoleBuffer consoleBuffer = new DebugConsoleBuffer();
        DebugConsoleBuffer.Filter[] consoleFilter = {DebugConsoleBuffer.Filter.ALL};
        boolean[] consoleFrozen = {false};
        boolean[] consoleAutoScroll = {true};
        EditText[] consoleSearch = new EditText[1];
        TextView debugConsole = text("Consola vacía · usa printf() o gba_debug_log().", 9, MUTED, false);
        debugConsole.setTypeface(Typeface.MONOSPACE);
        debugConsole.setPadding(dp(8), dp(5), dp(8), dp(5));
        debugConsole.setBackground(drawable(0xFF120E20, 1));
        debugConsole.setTextIsSelectable(true);
        ScrollView consoleScroll = new ScrollView(this);
        consoleScroll.setFillViewport(false);
        consoleScroll.setVerticalScrollBarEnabled(true);
        consoleScroll.addView(debugConsole, new ScrollView.LayoutParams(-1, -2));
        Runnable renderConsole = () -> {
            if (consoleFrozen[0]) return;
            String query = consoleSearch[0] == null ? "" : consoleSearch[0].getText().toString();
            debugConsole.setText(consoleBuffer.render(consoleFilter[0], query));
            if (consoleAutoScroll[0]) consoleScroll.post(() -> consoleScroll.fullScroll(View.FOCUS_DOWN));
        };
        TextView registersView = text("PC 00000000  ·  CPSR 00000000\nr0 00000000  r1 00000000  r2 00000000  r3 00000000\nr4 00000000  r5 00000000  r6 00000000  r7 00000000\nSP 00000000  ·  LR 00000000", 8, 0xFFBFB3D8, false);
        registersView.setTypeface(Typeface.MONOSPACE);
        registersView.setPadding(dp(8), dp(5), dp(8), dp(5));
        registersView.setBackground(drawable(0xFF120E20, 1));
        TextView instructionView = text("ASM · pausa para mostrar la instrucción actual", 8, 0xFF98C7FF, false);
        instructionView.setTypeface(Typeface.MONOSPACE);
        instructionView.setPadding(dp(8), dp(5), dp(8), dp(5));
        instructionView.setBackground(drawable(0xFF120E20, 1));
        GbaEmulatorView game = new GbaEmulatorView(this, previewEmulator, new GbaEmulatorView.Listener() {
            @Override public void onEmulatorError() {
                previewMode = false;
                Toast.makeText(MainActivity.this, "El núcleo mGBA dejó de ejecutar la ROM.", Toast.LENGTH_LONG).show();
                showEditor(section);
            }

            @Override public void onDebugOutput(String output, int frameNumber) {
                consoleBuffer.add(output, frameNumber);
                renderConsole.run();
            }

            @Override public void onDebugState(int[] state, boolean breakpointHit, String disassembly) {
                if (state == null || state.length < 17) return;
                String values = String.format(java.util.Locale.ROOT,
                        "PC %08X  ·  CPSR %08X%s\nr0 %08X  r1 %08X  r2 %08X  r3 %08X\nr4 %08X  r5 %08X  r6 %08X  r7 %08X\nSP %08X  ·  LR %08X",
                        state[0], state[16], (state[16] & (1 << 5)) != 0 ? " · THUMB" : " · ARM",
                        state[1], state[2], state[3], state[4], state[5], state[6], state[7], state[8], state[14], state[15]);
                if (!TextUtils.equals(registersView.getText(), values)) registersView.setText(values);
                String asm = disassembly == null || disassembly.isEmpty()
                        ? "ASM · pausa para mostrar la instrucción actual" : "ASM · " + disassembly;
                if (!TextUtils.equals(instructionView.getText(), asm)) instructionView.setText(asm);
                if (breakpointHit) {
                    String stop = String.format(java.util.Locale.ROOT, "⏸ Breakpoint alcanzado · PC 0x%08X", state[0]);
                    consoleBuffer.add(stop, state.length > 18 ? state[18] : 0);
                    renderConsole.run();
                }
            }
        });
        previewGameView = game;
        root.addView(game, new LinearLayout.LayoutParams(-1, -2));
        TextView instructions = text(project.isCModeEnabled()
                ? "mGBA ejecuta la ROM compilada desde game_main(). Usa los controles táctiles para enviar botones GBA."
                : "La pantalla ejecuta la ROM exportada con mGBA. Mantén los botones; entra en un portal y pulsa A. Consulta Exportar para ver qué acciones aún no compila esta ROM.", 11, MUTED, false);
        root.addView(instructions, spaced(1, 7, 0, 6));

        if (cMode) {
            LinearLayout debugger = column();
            debugger.setPadding(dp(8), dp(5), dp(8), dp(6));
            debugger.setBackground(drawable(PANEL, 1));
            LinearLayout debugTools = row();
            debugTools.setGravity(Gravity.CENTER_VERTICAL);
            debugTools.addView(text("Depuración mGBA", 9, MINT, true), new LinearLayout.LayoutParams(0, dp(32), 1));
            TextView pause = actionButton("⏸ Pausar", false);
            pause.setTextSize(9);
            pause.setOnClickListener(v -> game.setPaused(true));
            debugTools.addView(pause, new LinearLayout.LayoutParams(-2, dp(32)));
            TextView step = actionButton("▸ Cuadro", false);
            step.setTextSize(9);
            step.setOnClickListener(v -> { game.setPaused(true); game.stepFrame(); });
            LinearLayout.LayoutParams stepParams = new LinearLayout.LayoutParams(-2, dp(32));
            stepParams.leftMargin = dp(5);
            debugTools.addView(step, stepParams);
            TextView instruction = actionButton("▸ Instr", false);
            instruction.setTextSize(9);
            instruction.setOnClickListener(v -> { game.setPaused(true); game.stepInstruction(); });
            LinearLayout.LayoutParams instructionParams = new LinearLayout.LayoutParams(-2, dp(32));
            instructionParams.leftMargin = dp(5);
            debugTools.addView(instruction, instructionParams);
            TextView resume = actionButton("▶ Seguir", true);
            resume.setTextSize(9);
            resume.setOnClickListener(v -> game.setPaused(false));
            LinearLayout.LayoutParams resumeParams = new LinearLayout.LayoutParams(-2, dp(32));
            resumeParams.leftMargin = dp(5);
            debugTools.addView(resume, resumeParams);
            debugger.addView(debugTools);
            LinearLayout memoryTools = row();
            memoryTools.setGravity(Gravity.CENTER_VERTICAL);
            TextView breakpoint = actionButton("＋ Breakpoint", false);
            breakpoint.setTextSize(9);
            breakpoint.setOnClickListener(v -> promptGbaBreakpoint(game, breakpoint));
            memoryTools.addView(breakpoint, new LinearLayout.LayoutParams(0, dp(32), 1));
            TextView inspect = actionButton("⌕ Memoria", false);
            inspect.setTextSize(9);
            inspect.setOnClickListener(v -> promptGbaMemoryRead(game));
            LinearLayout.LayoutParams inspectParams = new LinearLayout.LayoutParams(0, dp(32), 1);
            inspectParams.leftMargin = dp(5);
            memoryTools.addView(inspect, inspectParams);
            debugger.addView(memoryTools, spaced(0, 4, 0, 0));
            debugger.addView(registersView, spaced(0, 4, 0, 0));
            debugger.addView(instructionView, spaced(0, 3, 0, 0));

            LinearLayout consoleHeader = row();
            consoleHeader.setGravity(Gravity.CENTER_VERTICAL);
            consoleHeader.addView(text("CONSOLA · stdout / trazas", 9, MINT, true), new LinearLayout.LayoutParams(0, dp(32), 1));
            TextView filterConsole = actionButton("Todo ▾", false);
            filterConsole.setTextSize(8);
            filterConsole.setOnClickListener(v -> {
                PopupMenu menu = new PopupMenu(this, filterConsole);
                menu.getMenu().add(0, 0, 0, "Todo");
                menu.getMenu().add(0, 1, 1, "Solo stdout");
                menu.getMenu().add(0, 2, 2, "Solo trazas");
                menu.setOnMenuItemClickListener(item -> {
                    consoleFilter[0] = item.getItemId() == 1 ? DebugConsoleBuffer.Filter.STDOUT
                            : item.getItemId() == 2 ? DebugConsoleBuffer.Filter.TRACE : DebugConsoleBuffer.Filter.ALL;
                    filterConsole.setText(item.getItemId() == 1 ? "stdout" : item.getItemId() == 2 ? "Trazas" : "Todo ▾");
                    renderConsole.run();
                    return true;
                });
                menu.show();
            });
            consoleHeader.addView(filterConsole, new LinearLayout.LayoutParams(dp(62), dp(30)));
            TextView freezeConsole = actionButton("Congelar", false);
            freezeConsole.setTextSize(8);
            freezeConsole.setOnClickListener(v -> {
                consoleFrozen[0] = !consoleFrozen[0];
                freezeConsole.setText(consoleFrozen[0] ? "Seguir" : "Congelar");
                if (!consoleFrozen[0]) renderConsole.run();
            });
            LinearLayout.LayoutParams freezeParams = new LinearLayout.LayoutParams(dp(68), dp(30));
            freezeParams.leftMargin = dp(4);
            consoleHeader.addView(freezeConsole, freezeParams);
            TextView clearConsole = actionButton("Borrar", false);
            clearConsole.setTextSize(8);
            LinearLayout.LayoutParams clearConsoleParams = new LinearLayout.LayoutParams(dp(58), dp(30));
            clearConsoleParams.leftMargin = dp(4);
            clearConsole.setOnClickListener(v -> {
                consoleBuffer.clear();
                consoleFrozen[0] = false;
                freezeConsole.setText("Congelar");
                renderConsole.run();
            });
            consoleHeader.addView(clearConsole, clearConsoleParams);
            debugger.addView(consoleHeader, spaced(0, 7, 0, 3));

            LinearLayout consoleSearchRow = row();
            consoleSearchRow.setGravity(Gravity.CENTER_VERTICAL);
            EditText searchConsole = editText("", "Buscar en la salida");
            searchConsole.setSingleLine(true);
            searchConsole.setTextSize(10);
            searchConsole.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            searchConsole.setPadding(dp(8), 0, dp(8), 0);
            consoleSearch[0] = searchConsole;
            searchConsole.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderConsole.run(); }
                @Override public void afterTextChanged(Editable value) { }
            });
            consoleSearchRow.addView(searchConsole, new LinearLayout.LayoutParams(0, dp(32), 1));
            TextView autoScroll = actionButton("↓ Auto", true);
            autoScroll.setTextSize(8);
            autoScroll.setOnClickListener(v -> {
                consoleAutoScroll[0] = !consoleAutoScroll[0];
                autoScroll.setText(consoleAutoScroll[0] ? "↓ Auto" : "Auto off");
                if (consoleAutoScroll[0]) consoleScroll.post(() -> consoleScroll.fullScroll(View.FOCUS_DOWN));
            });
            LinearLayout.LayoutParams autoParams = new LinearLayout.LayoutParams(dp(58), dp(30));
            autoParams.leftMargin = dp(4);
            consoleSearchRow.addView(autoScroll, autoParams);
            TextView copyConsole = actionButton("Copiar", false);
            copyConsole.setTextSize(8);
            copyConsole.setOnClickListener(v -> {
                String contents = debugConsole.getText().toString();
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("GBA debug console", contents));
                Toast.makeText(this, "Vista actual de la consola copiada.", Toast.LENGTH_SHORT).show();
            });
            LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(dp(58), dp(30));
            copyParams.leftMargin = dp(4);
            consoleSearchRow.addView(copyConsole, copyParams);
            debugger.addView(consoleSearchRow, spaced(0, 0, 0, 3));
            debugger.addView(consoleScroll, new LinearLayout.LayoutParams(-1, dp(110)));
            root.addView(debugger, spaced(0, 1, 0, 6));
        }

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
        LinearLayout dpad = column();
        dpad.setGravity(Gravity.CENTER);
        LinearLayout up = row();
        up.setGravity(Gravity.CENTER);
        up.addView(emptyKey(), keyParams());
        up.addView(gbaControl("▲", NativeGbaEmulator.UP, game), keyParams());
        up.addView(emptyKey(), keyParams());
        dpad.addView(up);
        LinearLayout horizontal = row();
        horizontal.setGravity(Gravity.CENTER);
        horizontal.addView(gbaControl("◀", NativeGbaEmulator.LEFT, game), keyParams());
        horizontal.addView(emptyKey(), keyParams());
        horizontal.addView(gbaControl("▶", NativeGbaEmulator.RIGHT, game), keyParams());
        dpad.addView(horizontal);
        LinearLayout down = row();
        down.setGravity(Gravity.CENTER);
        down.addView(emptyKey(), keyParams());
        down.addView(gbaControl("▼", NativeGbaEmulator.DOWN, game), keyParams());
        down.addView(emptyKey(), keyParams());
        dpad.addView(down);
        controls.addView(dpad, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout actionPad = column();
        LinearLayout face = row();
        face.setGravity(Gravity.CENTER);
        face.addView(gbaControl("B", NativeGbaEmulator.B, game), keyParams());
        face.addView(gbaControl("A", NativeGbaEmulator.A, game), keyParams());
        actionPad.addView(face);
        LinearLayout meta = row();
        meta.setGravity(Gravity.CENTER);
        meta.addView(gbaControl("SELECT", NativeGbaEmulator.SELECT, game), smallKeyParams());
        meta.addView(gbaControl("START", NativeGbaEmulator.START, game), smallKeyParams());
        actionPad.addView(meta);
        controls.addView(actionPad, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    private View gbaControl(String label, int key, GbaEmulatorView game) {
        TextView button = actionButton(label, false);
        button.setTextSize(label.length() > 2 ? 8 : 15);
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                game.setButton(key, true);
                view.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                game.setButton(key, false);
                view.getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            }
            return true;
        });
        return button;
    }

    private View emptyKey() { return new View(this); }

    private LinearLayout.LayoutParams keyParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(42), dp(40));
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        return params;
    }

    private LinearLayout.LayoutParams smallKeyParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(62), dp(32));
        params.setMargins(dp(2), dp(3), dp(2), dp(0));
        return params;
    }

    private void preparePlacement(GameObject.Kind kind) {
        pendingPlacementKind = kind;
        if (section != 0) showEditor(0);
        else refreshEditor();
    }

    private void addScene() {
        int number = project.getScenes().size() + 1;
        GameScene scene = new GameScene(null, "Escena " + number, "#17122A");
        project.getScenes().add(scene);
        currentSceneId = scene.getId();
        selectedObjectId = null;
        persistProject();
        showEditor(0);
    }

    private void confirmDeleteScene(GameScene scene) {
        if (project.getScenes().size() <= 1) {
            Toast.makeText(this, "El proyecto necesita al menos una escena.", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Eliminar escena")
                .setMessage("Se eliminarán también sus objetos y eventos.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Eliminar", (dialog, which) -> {
                    project.getScenes().remove(scene);
                    if (scene.getId().equals(project.getStartSceneId())) project.setStartSceneId(project.getScenes().get(0).getId());
                    if (scene.getId().equals(currentSceneId)) currentSceneId = project.getScenes().get(0).getId();
                    selectedObjectId = null;
                    persistProject();
                    showEditor(0);
                }).show();
    }

    private void confirmDeleteObject(GameObject object) {
        GameScene scene = currentScene();
        if (scene == null || object == null) return;
        new AlertDialog.Builder(this).setTitle("Eliminar elemento")
                .setMessage("¿Quieres quitar «" + object.getName() + "» de esta escena?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Eliminar", (dialog, which) -> {
                    scene.getObjects().remove(object);
                    scene.getEvents().removeIf(event -> object.getId().equals(event.getTargetId()));
                    selectedObjectId = null;
                    persistProject();
                    showEditor(0);
                }).show();
    }

    private void createProject() {
        project = GameProject.blank("Mi juego");
        currentSceneId = project.getStartScene().getId();
        selectedObjectId = null;
        persistProject();
        showEditor(0);
    }

    private void promptProjectName(GameProject.Template template) {
        EditText name = editText("", "Nombre de tu juego");
        name.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Nombre del proyecto de plantilla")
                .setMessage("Pantalla GBA: 240 × 160 píxeles.")
                .setView(name).setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear juego", (dialog, which) -> {
                    String value = name.getText().toString().trim();
                    project = GameProject.create(value.isEmpty() ? "Mi juego" : value, template);
                    currentSceneId = project.getStartScene().getId();
                    selectedObjectId = null;
                    persistProject();
                    showEditor(0);
                }).show();
    }

    private void renameProject() {
        EditText name = editText(project.getName(), "Nombre del juego");
        new AlertDialog.Builder(this).setTitle("Cambiar nombre").setView(name)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    project.setName(name.getText().toString());
                    persistProject(); showEditor(section);
                }).show();
    }

    private void startImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "application/octet-stream"});
        startActivityForResult(intent, REQUEST_IMPORT_PROJECT);
    }

    private void startCompiledPatch() {
        if (compilingRom || project == null) return;
        if (!project.isCModeEnabled() && validator.hasErrors(project)) {
            showValidationIssues();
            return;
        }
        final GameProject current = project;
        final String source;
        final GameProject snapshot;
        try {
            source = codec.encode(current);
            snapshot = codec.decode(source);
        } catch (RuntimeException error) {
            Toast.makeText(this, "No se pudo preparar el proyecto.", Toast.LENGTH_SHORT).show();
            return;
        }
        Runnable start = () -> {
            if (compilingRom || !isCurrentProjectSnapshot(current, source)) return;
            compilingRom = true;
            patchFlow.request(safeFileName(snapshot.getName()), () -> compileProjectRom(snapshot),
                () -> isCurrentProjectSnapshot(current, source) && isEditorOpen(),
                () -> {
                    compilingRom = false;
                    if (project == current && isEditorOpen() && snapshot.getPatchBaseIdentity() == null &&
                            current.getPatchBaseIdentity() != null) showEditor(section);
                }, snapshot.getPatchBaseIdentity(), identity -> {
                    current.setPatchBaseIdentity(identity);
                    persistProject();
                });
        };
        List<String> warnings = snapshot.isCModeEnabled()
            ? new ArrayList<>() : new GbaRomExporter().getExportWarnings(snapshot);
        if (warnings.isEmpty()) start.run();
        else new AlertDialog.Builder(this).setTitle("Funciones aún no compiladas")
            .setMessage(TextUtils.join("\n\n", warnings)).setNegativeButton("Volver", null)
            .setPositiveButton("Elegir ROM base", (dialog, which) -> start.run()).show();
    }

    private void requestExport(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (requestCode == REQUEST_EXPORT_PROJECT) {
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, safeFileName(project.getName()) + ".gba-project");
        } else {
            intent.setType("application/octet-stream");
            intent.putExtra(Intent.EXTRA_TITLE, safeFileName(project.getName()) + ".gba");
        }
        startActivityForResult(intent, requestCode);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (patchFlow.handle(requestCode, resultCode, data)) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQUEST_EXPORT_ROM) {
            final GameProject snapshot;
            try { snapshot = codec.decode(codec.encode(project)); }
            catch (RuntimeException error) {
                Toast.makeText(this, "No se pudo preparar el proyecto: " + error.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            if (compilingRom) {
                Toast.makeText(this, "Ya se está compilando una ROM.", Toast.LENGTH_SHORT).show();
                return;
            }
            compilingRom = true;
            Toast.makeText(this, snapshot.isCModeEnabled() ? "Compilando ROM desde C…" : "Exportando ROM GBA…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String message;
                try {
                    byte[] bytes = compileProjectRom(snapshot);
                    OutputStream output = getContentResolver().openOutputStream(uri);
                    if (output == null) throw new IllegalStateException("No se pudo abrir el archivo de destino.");
                    try (OutputStream stream = output) { stream.write(bytes); }
                    message = "ROM GBA guardada.";
                } catch (Throwable error) {
                    message = "No se pudo exportar: " + error.getMessage();
                }
                final String toast = message;
                runOnUiThread(() -> {
                    compilingRom = false;
                    Toast.makeText(this, toast, Toast.LENGTH_LONG).show();
                });
            }, "gba-rom-export").start();
            return;
        }
        try {
            if (requestCode == REQUEST_IMPORT_PROJECT) {
                byte[] bytes = readAll(uri);
                project = codec.decode(new String(bytes, StandardCharsets.UTF_8));
                currentSceneId = project.getStartScene() == null ? "" : project.getStartScene().getId();
                selectedObjectId = null;
                persistProject();
                showEditor(0);
                Toast.makeText(this, "Proyecto abierto.", Toast.LENGTH_SHORT).show();
                return;
            }
            byte[] bytes;
            if (requestCode == REQUEST_EXPORT_PROJECT) bytes = codec.encode(project).getBytes(StandardCharsets.UTF_8);
            else return;
            OutputStream output = getContentResolver().openOutputStream(uri);
            if (output == null) throw new IllegalStateException("No se pudo abrir el archivo de destino.");
            output.write(bytes);
            output.close();
            Toast.makeText(this, "Proyecto guardado.", Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            Toast.makeText(this, "No se pudo completar: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private byte[] readAll(Uri uri) throws Exception {
        InputStream input = getContentResolver().openInputStream(uri);
        if (input == null) throw new IllegalStateException("No se pudo abrir el archivo.");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
        input.close();
        return output.toByteArray();
    }

    private void showValidationIssues() {
        StringBuilder message = new StringBuilder();
        for (ProjectValidator.Issue issue : validator.validate(project)) {
            if (issue.level == ProjectValidator.Level.ERROR) message.append("• ").append(issue.message).append('\n');
        }
        new AlertDialog.Builder(this).setTitle("Revisa tu proyecto").setMessage(message.toString()).setPositiveButton("Entendido", null).show();
    }

    private void refreshEditor() { showEditor(section); }

    private boolean isCurrentProject(GameProject expected) {
        return expected != null && project == expected;
    }

    private boolean isCurrentProjectSnapshot(GameProject expected, String encodedSnapshot) {
        if (!isCurrentProject(expected) || encodedSnapshot == null) return false;
        try { return encodedSnapshot.equals(codec.encode(expected)); }
        catch (RuntimeException invalidState) { return false; }
    }

    private boolean isEditorOpen() {
        return !isFinishing() && !isDestroyed() && root != null && "editor".equals(root.getTag());
    }

    private boolean isCodeEditorVisible() {
        return isEditorOpen() && section == 5;
    }

    private GameScene currentScene() { return project == null ? null : project.findScene(currentSceneId); }

    private GameObject selectedObject() {
        GameScene scene = currentScene();
        return scene == null || selectedObjectId == null ? null : scene.findObject(selectedObjectId);
    }

    private GameObject findHero(GameScene scene) {
        if (scene == null) return null;
        for (GameObject object : scene.getObjects()) if (object.getKind() == GameObject.Kind.HERO) return object;
        return null;
    }

    private String eventSummary(GameEvent event) {
        String trigger;
        switch (event.getTrigger()) {
            case ON_START: trigger = "Al iniciar"; break;
            case BUTTON: trigger = "Al pulsar " + event.getTargetId(); break;
            default: trigger = "Al tocar"; break;
        }
        String action;
        switch (event.getAction()) {
            case SHOW_TEXT: action = "mostrar diálogo"; break;
            case SHOW_TEXT_FROM_TABLE: action = "mostrar texto de tabla"; break;
            case SHOW_CHOICES: action = "mostrar opciones"; break;
            case RUN_SCRIPT: action = "ejecutar script"; break;
            case SET_FLAG: action = "activar bandera"; break;
            case TOGGLE_FLAG: action = "alternar bandera"; break;
            case GO_TO_SCENE: action = "cambiar de escena"; break;
            case MOVE_OBJECT: action = "mover personaje"; break;
            case START_BATTLE: action = "iniciar combate"; break;
            case GIVE_ITEM: action = "dar objeto"; break;
            case ADD_CREATURE: action = "añadir al equipo"; break;
            case SET_VARIABLE: action = "definir variable"; break;
            case ADD_VARIABLE: action = "sumar a variable"; break;
            case SAVE_GAME: action = "guardar partida en SRAM"; break;
            case PLAY_TONE: action = "reproducir tono"; break;
            case PLAY_MUSIC: action = "reproducir música"; break;
            case PLAY_SAMPLE: action = "reproducir muestra"; break;
            case ENABLE_AUTOSAVE: action = "activar guardado automático"; break;
            case OPEN_INVENTORY: action = "abrir inventario"; break;
            case OPEN_PARTY: action = "abrir equipo"; break;
            case SET_VARIABLE_FROM_TABLE: action = "leer dato de tabla"; break;
            case USE_ITEM: action = "usar objeto"; break;
            case EQUIP_ITEM: action = "equipar objeto"; break;
            case OPEN_EQUIPMENT: action = "ver equipo equipado"; break;
            default: action = "acción"; break;
        }
        String summary = trigger + "  →  " + action;
        if (event.getCondition() != GameEvent.Condition.NONE) {
            summary += "  ·  " + conditionLabel(event.getCondition()) + " " + event.getConditionKey();
            if (event.getCondition().comparesVariable()) summary += " " + event.getConditionValue();
        }
        return summary;
    }

    private String conditionLabel(GameEvent.Condition condition) {
        switch (condition) {
            case FLAG_TRUE: return "bandera activa:";
            case FLAG_FALSE: return "bandera inactiva:";
            case VARIABLE_NONZERO: return "variable distinta de cero:";
            case VARIABLE_ZERO: return "variable igual a cero:";
            case ITEM_AVAILABLE: return "objeto disponible:";
            case VARIABLE_EQUALS: return "variable igual a";
            case VARIABLE_NOT_EQUALS: return "variable distinta de";
            case VARIABLE_GREATER: return "variable mayor que";
            case VARIABLE_LESS: return "variable menor que";
            case VARIABLE_AT_LEAST: return "variable al menos";
            case VARIABLE_AT_MOST: return "variable como máximo";
            default: return "siempre";
        }
    }

    private String eventDetail(GameEvent event) {
        if (event.getAction() == GameEvent.Action.SHOW_CHOICES) {
            int count = 0;
            for (String option : event.getText().split("\\n")) if (!option.trim().isEmpty()) count++;
            return "Variable «" + event.getObjectId() + "» · " + count + " opciones";
        }
        if (event.getAction() == GameEvent.Action.RUN_SCRIPT) {
            try { return studio.gba.core.GameScriptCompiler.compile(event.getText()).instructions.size() + " instrucciones · tocar para editar"; }
            catch (IllegalArgumentException invalid) { return "Script inválido · tocar para editar"; }
        }
        if (event.getAction() == GameEvent.Action.PLAY_MUSIC) {
            String[] music = event.getValue().split("\\|", 2);
            int notes = music.length == 2 && !music[1].isEmpty() ? music[1].split(",").length : 0;
            String[] track = event.getObjectId().split(",", 2);
            String detail = "Pista " + (track.length == 0 || track[0].isEmpty() ? "1" : track[0]);
            if (track.length > 1 && track[1].equals("1")) detail += " · repetición";
            return detail + " · " + music[0] + " BPM · " + notes + " notas";
        }
        if (event.getAction() == GameEvent.Action.PLAY_SAMPLE) {
            String[] sample = event.getValue().split(",", 3);
            if (sample.length >= 2) return sample[0] + " Hz · " + sample[1] + " cuadros · onda de 32 pasos";
            return "Muestra de onda GBA";
        }
        if (event.getAction() == GameEvent.Action.PLAY_TONE) {
            String[] tone = event.getValue().split(",", 2);
            if (tone.length == 2) return tone[0] + " Hz · " + tone[1] + " cuadros";
        }
        if (event.getAction() == GameEvent.Action.START_BATTLE) {
            if (BattleTableAdapter.isRomProfileValue(event.getValue())) {
                GameDataTable table = project.findDataTableById(event.getObjectId());
                return table == null ? "Tabla de combate no encontrada" : table.getName() + " · " + table.getRecords().size() + " unidades vinculadas";
            }
            return event.getObjectId() + " · vitalidad/daño: " + event.getValue();
        }
        if (event.getAction() == GameEvent.Action.GIVE_ITEM) return event.getObjectId() + " ×" + (event.getValue().isEmpty() ? "1" : event.getValue());
        if (event.getAction() == GameEvent.Action.USE_ITEM) return event.getObjectId() + " → "
                + (event.getText().isEmpty() ? "consumir" : event.getText() + " " + event.getValue());
        if (event.getAction() == GameEvent.Action.EQUIP_ITEM) return event.getText() + " ← " + event.getObjectId();
        if (event.getAction() == GameEvent.Action.ADD_CREATURE) return event.getObjectId();
        if (event.getAction() == GameEvent.Action.SET_VARIABLE_FROM_TABLE) return event.getObjectId() + " ← " + event.getValue();
        if (event.getAction() == GameEvent.Action.SHOW_TEXT_FROM_TABLE) return "Texto enlazado desde Datos · compilado en la ROM";
        if (event.getAction() == GameEvent.Action.ENABLE_AUTOSAVE) return "Guarda tras eventos y movimiento";
        if (event.getAction() == GameEvent.Action.OPEN_INVENTORY) return "Muestra los objetos reunidos";
        if (event.getAction() == GameEvent.Action.OPEN_EQUIPMENT) return "Muestra las ranuras y objetos equipados";
        if (event.getAction() == GameEvent.Action.OPEN_PARTY) return "Muestra las criaturas reunidas";
        return event.getText().isEmpty() ? event.getValue() : event.getText();
    }

    private String kindLabel(GameObject.Kind kind) {
        switch (kind) {
            case HERO: return "Personaje";
            case ENEMY: return "Enemigo";
            case ITEM: return "Objeto";
            case PLATFORM: return "Plataforma";
            case PORTAL: return "Portal";
            default: return "Decoración";
        }
    }

    private String safeFileName(String value) { return value.replaceAll("[^A-Za-z0-9_-]", "_").replaceAll("_+", "_"); }

    private LinearLayout baseRoot() {
        LinearLayout layout = column();
        layout.setBackgroundColor(INK);
        return layout;
    }

    private View brandHeader() {
        LinearLayout brand = row();
        TextView logo = pixelText("G", 15, INK);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(drawable(ACCENT, 1));
        brand.addView(logo, new LinearLayout.LayoutParams(dp(46), dp(42)));
        LinearLayout names = column();
        names.setGravity(Gravity.CENTER_VERTICAL);
        names.addView(pixelText("GBA STUDIO", 9, WHITE));
        names.addView(pixelText("PIXEL GAME MAKER", 6, MINT), spaced(0, 2, 0, 0));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(46), 1);
        p.leftMargin = dp(10);
        brand.addView(names, p);
        TextView menu = pixelText("8-BIT", 6, MINT);
        menu.setGravity(Gravity.CENTER);
        menu.setPadding(dp(6), dp(7), dp(6), dp(7));
        menu.setBackground(drawable(PANEL_LIGHT, 1));
        brand.addView(menu, new LinearLayout.LayoutParams(-2, dp(36)));
        return brand;
    }

    private LinearLayout statCard(String value, String label) {
        LinearLayout card = card();
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(7), dp(9), dp(7), dp(9));
        card.addView(text(value, 15, WHITE, true));
        card.addView(text(label, 10, MUTED, false), spaced(0, 4, 0, 0));
        return card;
    }

    private LinearLayout card() {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(drawable(PANEL, 2));
        return card;
    }

    private TextView pill(String label, int background, int foreground) {
        TextView view = text(label, 9, foreground, true);
        view.setPadding(dp(9), dp(6), dp(9), dp(6));
        view.setBackground(drawable(background, 2));
        return view;
    }

    private TextView actionButton(String label, boolean filled) {
        String display = label.toUpperCase(java.util.Locale.ROOT);
        TextView button = text(display, 8, filled ? INK : WHITE, true);
        if (display.matches("(?s).*\\p{L}.*")) button.setTypeface(pixelTypeface());
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), dp(10), dp(12), dp(10));
        button.setLetterSpacing(0.01f);
        button.setBackground(drawable(filled ? ACCENT : PANEL_LIGHT, 1));
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private EditText editText(String value, String hint) {
        EditText input = new EditText(this);
        input.setText(value);
        input.setHint(hint);
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setTextSize(14);
        input.setPadding(dp(12), dp(7), dp(12), dp(7));
        input.setSingleLine(false);
        input.setTypeface(Typeface.MONOSPACE);
        input.setBackground(drawable(0xFF120E25, 1));
        input.setSelectAllOnFocus(false);
        return input;
    }

    private EditText numericEditText(String value, String hint) {
        EditText input = editText(value, hint);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        return input;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold && size <= 9) view.setTypeface(pixelTypeface());
        else view.setTypeface(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL);
        return view;
    }

    private TextView pixelText(String value, int size, int color) {
        TextView view = text(value, size, color, false);
        view.setTypeface(pixelTypeface());
        view.setLetterSpacing(0f);
        return view;
    }

    private Typeface pixelTypeface() {
        if (pixelTypeface == null) {
            try { pixelTypeface = Typeface.createFromAsset(getAssets(), "fonts/PressStart2P-Regular.ttf"); }
            catch (RuntimeException missingFont) { pixelTypeface = Typeface.MONOSPACE; }
        }
        return pixelTypeface;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private GradientDrawable drawable(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(0);
        background.setStroke(dp(2), color == ACCENT ? 0xFFFFDA84 : 0xFF7865A8);
        return background;
    }

    private LinearLayout.LayoutParams spaced(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private LinearLayout.LayoutParams wrap() { return new LinearLayout.LayoutParams(-2, -2); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
