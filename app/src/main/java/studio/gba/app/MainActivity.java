package studio.gba.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import studio.gba.core.GameEvent;
import studio.gba.core.GameDataTable;
import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameRuntime;
import studio.gba.core.GameScene;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectCodec;
import studio.gba.core.ProjectValidator;
import studio.gba.core.TurnBattleEngine;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Editor móvil original: escenas, objetos, eventos, vista de prueba y exportación. */
public final class MainActivity extends Activity {
    private static final int REQUEST_EXPORT_PROJECT = 11;
    private static final int REQUEST_EXPORT_ROM = 12;
    private static final int REQUEST_IMPORT_PROJECT = 13;
    private static final String PREF_HAS_USER_PROJECT = "hasUserProject";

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
    private GameObject.Kind pendingPlacementKind;
    private int section;
    private LinearLayout root;
    private PixelCanvasView sceneCanvas;
    private GameRuntime previewRuntime;
    private boolean previewMode;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(INK);
        getWindow().getDecorView().setSystemUiVisibility(0);
        project = null;
        currentSceneId = "";
        showDashboard();
        UpdateChecker.check(this, BuildConfig.VERSION_NAME);
    }

    @Override public void onBackPressed() {
        if (previewMode) {
            previewMode = false;
            showEditor(section);
        } else if (root != null && root.getTag() != null && "editor".equals(root.getTag())) {
            showDashboard();
        } else if (root != null && root.getTag() != null && "templates".equals(root.getTag())) {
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
        TextView templates = actionButton("Ver plantillas de género", false);
        templates.setOnClickListener(v -> showTemplateGallery());
        content.addView(templates, spaced(0, 0, 0, 8));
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
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = column();
        body.setPadding(0, 0, 0, dp(18));
        if (section == 0) buildSceneSection(body);
        else if (section == 1) buildObjectsSection(body);
        else if (section == 2) buildDataSection(body);
        else if (section == 3) buildLogicSection(body);
        else buildExportSection(body);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        persistProject();
    }

    private View sectionTabs() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = row();
        String[] labels = {"Escenas", "Objetos", "Datos", "Eventos", "ROM"};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView tab = pixelText(labels[i], 7, i == section ? INK : MUTED);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(12), dp(11), dp(12), dp(11));
            tab.setBackground(drawable(i == section ? ACCENT : Color.TRANSPARENT, 1));
            tab.setOnClickListener(v -> showEditor(index));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(42));
            params.rightMargin = dp(6);
            tabs.addView(tab, params);
        }
        scroll.addView(tabs);
        return scroll;
    }

    private void buildSceneSection(LinearLayout body) {
        GameScene scene = currentScene();
        if (scene == null) return;

        LinearLayout scenesCard = card();
        LinearLayout sceneHead = row();
        sceneHead.addView(text("Escenas", 16, WHITE, true), new LinearLayout.LayoutParams(0, dp(34), 1));
        TextView startScene = actionButton(scene.getId().equals(project.getStartSceneId()) ? "★ Inicio" : "Hacer inicio", false);
        startScene.setTextSize(10);
        startScene.setOnClickListener(v -> { project.setStartSceneId(scene.getId()); persistProject(); showEditor(0); });
        sceneHead.addView(startScene, new LinearLayout.LayoutParams(-2, dp(36)));
        TextView deleteScene = actionButton("−", false);
        deleteScene.setTextColor(0xFFFFA0A0);
        deleteScene.setOnClickListener(v -> confirmDeleteScene(scene));
        LinearLayout.LayoutParams deleteSceneParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        deleteSceneParams.leftMargin = dp(6);
        sceneHead.addView(deleteScene, deleteSceneParams);
        TextView addScene = actionButton("＋", false);
        LinearLayout.LayoutParams addSceneParams = new LinearLayout.LayoutParams(dp(40), dp(36));
        addSceneParams.leftMargin = dp(6);
        addScene.setOnClickListener(v -> addScene());
        sceneHead.addView(addScene, addSceneParams);
        scenesCard.addView(sceneHead);
        HorizontalScrollView pickerScroll = new HorizontalScrollView(this);
        pickerScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout picker = row();
        for (GameScene item : project.getScenes()) {
            TextView chip = text(item.getName(), 12, item.getId().equals(currentSceneId) ? WHITE : MUTED, item.getId().equals(currentSceneId));
            chip.setPadding(dp(12), dp(9), dp(12), dp(9));
            chip.setBackground(drawable(item.getId().equals(currentSceneId) ? ACCENT : 0xFF292047, 1));
            chip.setOnClickListener(v -> { currentSceneId = item.getId(); selectedObjectId = null; refreshEditor(); });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(36));
            params.rightMargin = dp(8);
            picker.addView(chip, params);
        }
        pickerScroll.addView(picker);
        scenesCard.addView(pickerScroll, spaced(0, 4, 0, 12));
        EditText sceneName = editText(scene.getName(), "Nombre de escena");
        sceneName.setSingleLine(true);
        sceneName.addTextChangedListener(watcher(value -> { scene.setName(value); persistProject(); }));
        scenesCard.addView(sceneName, spaced(0, 0, 0, 12));
        sceneCanvas = new PixelCanvasView(this);
        sceneCanvas.setBackground(drawable(0xFF110D22, 1));
        sceneCanvas.setScene(scene, selectedObjectId, new PixelCanvasView.Listener() {
            @Override public void onPlace(int x, int y) {
                if (pendingPlacementKind == null) {
                    Toast.makeText(MainActivity.this, "Elige primero un elemento para colocarlo.", Toast.LENGTH_SHORT).show();
                    return;
                }
                GameObject created = GameObject.create(pendingPlacementKind, x, y);
                scene.getObjects().add(created);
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
                object.setX(Math.min(GameProject.SCREEN_WIDTH - object.getWidth(), x));
                object.setY(Math.min(GameProject.SCREEN_HEIGHT - object.getHeight(), y));
                if (sceneCanvas != null) sceneCanvas.invalidate();
            }
        });
        scenesCard.addView(sceneCanvas, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = text(pendingPlacementKind == null ? "Toca un objeto para seleccionarlo · arrástralo para moverlo" : "Toca el lienzo para colocar: " + kindLabel(pendingPlacementKind), 11, MUTED, false);
        scenesCard.addView(hint, spaced(0, 9, 0, 0));
        body.addView(scenesCard, spaced(0, 0, 0, 12));

        LinearLayout quick = card();
        quick.addView(text("Añade a tu mundo", 14, WHITE, true), spaced(0, 0, 0, 10));
        quick.addView(objectButtonRow(GameObject.Kind.HERO, GameObject.Kind.ENEMY));
        quick.addView(objectButtonRow(GameObject.Kind.ITEM, GameObject.Kind.PLATFORM), spaced(0, 8, 0, 0));
        quick.addView(objectButtonRow(GameObject.Kind.DECORATION, GameObject.Kind.PORTAL), spaced(0, 8, 0, 0));
        body.addView(quick, spaced(0, 0, 0, 12));

        LinearLayout palette = card();
        palette.addView(text("Color del fondo", 14, WHITE, true), spaced(0, 0, 0, 10));
        LinearLayout swatches = row();
        String[] colors = {"#17122A", "#306B52", "#335D89", "#4B3167", "#856A3E", "#A34E6F"};
        for (String color : colors) {
            View swatch = new View(this);
            swatch.setBackground(drawable(PixelCanvasView.color(color), 1));
            swatch.setOnClickListener(v -> { scene.setBackgroundColor(color); sceneCanvas.invalidate(); persistProject(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(34), dp(34));
            p.rightMargin = dp(9);
            swatches.addView(swatch, p);
        }
        palette.addView(swatches);
        body.addView(palette, spaced(0, 0, 0, 12));

        GameObject selected = selectedObject();
        if (selected != null) {
            LinearLayout props = card();
            LinearLayout propertyRow = row();
            LinearLayout propertyInfo = column();
            EditText objectName = editText(selected.getName(), "Nombre del elemento");
            objectName.setSingleLine(true);
            objectName.addTextChangedListener(watcher(value -> { selected.setName(value); persistProject(); }));
            propertyInfo.addView(objectName);
            propertyInfo.addView(text(kindLabel(selected.getKind()) + "  ·  x:" + selected.getX() + "  y:" + selected.getY(), 11, MUTED, false), spaced(0, 4, 0, 0));
            propertyRow.addView(propertyInfo, new LinearLayout.LayoutParams(0, -2, 1));
            TextView remove = actionButton("Eliminar", false);
            remove.setTextColor(0xFFFFA0A0);
            remove.setOnClickListener(v -> removeSelected());
            propertyRow.addView(remove, wrap());
            props.addView(propertyRow);
            props.addView(text("Color del elemento", 12, MUTED, true), spaced(0, 10, 0, 7));
            LinearLayout objectColors = row();
            String[] swatchColors = {"#52DAC7", "#F26868", "#FFBE4A", "#9B69D0", "#62AEDD", "#4C9C60", "#FAF2E0"};
            for (String color : swatchColors) {
                View swatch = new View(this);
                swatch.setBackground(drawable(PixelCanvasView.color(color), 1));
                swatch.setOnClickListener(v -> { selected.setColor(color); sceneCanvas.invalidate(); persistProject(); });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(30), dp(30));
                p.rightMargin = dp(8);
                objectColors.addView(swatch, p);
            }
            props.addView(objectColors);
            body.addView(props, spaced(0, 0, 0, 12));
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

        if (project.getTemplate() == GameProject.Template.CREATURE_RPG) {
            LinearLayout battleCard = card();
            battleCard.setBackground(drawable(0xFF211A39, 2));
            battleCard.addView(text("COMBATE POR TURNOS", 13, ACCENT, true));
            battleCard.addView(text("Agrega dos criaturas y al menos un movimiento para probar velocidad, daño y ventajas de tipo.", 11, MUTED, false), spaced(0, 4, 0, 9));
            TextView battle = actionButton("⚔  Probar batalla", true);
            battle.setOnClickListener(v -> simulateCreatureBattle());
            battleCard.addView(battle);
            body.addView(battleCard, spaced(0, 0, 0, 12));
        }

        TextView createTable = actionButton("＋  Crear tabla personalizada", false);
        createTable.setOnClickListener(v -> createDataTable());
        body.addView(createTable, spaced(0, 0, 0, 12));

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
                    persistProject(); showEditor(2);
                }).show();
    }

    private void renameDataTable(GameDataTable table) {
        EditText name = editText(table.getName(), "Nombre de tabla");
        name.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Renombrar tabla").setView(name)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    table.setName(name.getText().toString());
                    persistProject(); showEditor(2);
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
                    persistProject(); showEditor(2);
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
                    persistProject(); showEditor(2);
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
                    persistProject(); showEditor(2);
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

    private void simulateCreatureBattle() {
        GameDataTable creatures = findTable("Criaturas");
        if (creatures == null || creatures.getRecords().size() < 2) {
            Toast.makeText(this, "Añade al menos dos criaturas.", Toast.LENGTH_SHORT).show();
            return;
        }
        GameDataTable.Record firstRecord = creatures.getRecords().get(0);
        GameDataTable.Record secondRecord = creatures.getRecords().get(1);
        GameDataTable moves = findTable("Movimientos");
        TurnBattleEngine.Move firstMove = moveFor(creatures, firstRecord, moves, "Movimiento 1");
        TurnBattleEngine.Move secondMove = moveFor(creatures, secondRecord, moves, "Movimiento 1");
        TurnBattleEngine engine = new TurnBattleEngine();
        GameDataTable chart = findTable("Efectividad");
        if (chart != null) {
            for (GameDataTable.Record record : chart.getRecords()) {
                try { engine.setEffectiveness(record.get("Ataque"), record.get("Defensa"), Double.parseDouble(record.get("Multiplicador"))); }
                catch (RuntimeException ignored) { /* Una fila incompleta queda fuera de la tabla de tipos. */ }
            }
        }
        TurnBattleEngine.Combatant first = combatant(creatures, firstRecord);
        TurnBattleEngine.Combatant second = combatant(creatures, secondRecord);
        showBattleTurn(engine, first, firstMove, second, secondMove, "Elige «Jugar turno» para comenzar.");
    }

    private TurnBattleEngine.Combatant combatant(GameDataTable table, GameDataTable.Record record) {
        String name = record.get("Nombre");
        if (name.isEmpty() && !table.getFields().isEmpty()) name = record.get(table.getFields().get(0));
        return new TurnBattleEngine.Combatant(name, record.get("Tipo"), number(record.get("PS"), 30),
                number(record.get("Ataque"), 10), number(record.get("Defensa"), 8), number(record.get("Velocidad"), 5));
    }

    private TurnBattleEngine.Move moveFor(GameDataTable creatures, GameDataTable.Record creature, GameDataTable moves, String moveField) {
        String moveName = creature.get(moveField);
        if (moves != null) for (GameDataTable.Record record : moves.getRecords()) {
            if (record.get("Nombre").equalsIgnoreCase(moveName) || moveName.isEmpty()) {
                return new TurnBattleEngine.Move(record.get("Nombre"), record.get("Tipo"), number(record.get("Potencia"), 10));
            }
        }
        return new TurnBattleEngine.Move("Golpe", "", 10);
    }

    private int number(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private void showBattleTurn(TurnBattleEngine engine, TurnBattleEngine.Combatant first, TurnBattleEngine.Move firstMove,
                                TurnBattleEngine.Combatant second, TurnBattleEngine.Move secondMove, String log) {
        boolean finished = first.isFainted() || second.isFainted();
        String status = first.getName() + "  PS " + first.getHp() + "/" + first.getMaxHp() + "\n"
                + second.getName() + "  PS " + second.getHp() + "/" + second.getMaxHp() + "\n\n" + log;
        if (finished) status += "\n\nGanador: " + (first.isFainted() && second.isFainted() ? "Empate" : first.isFainted() ? second.getName() : first.getName());
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("COMBATE DE PRUEBA")
                .setMessage(status).setNegativeButton("Cerrar", null)
                .setPositiveButton(finished ? "Listo" : "Jugar turno", null).create();
        dialog.setOnShowListener(visible -> {
            if (finished) return;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                TurnBattleEngine.TurnResult result = engine.playTurn(first, firstMove, second, secondMove);
                dialog.dismiss();
                showBattleTurn(engine, first, firstMove, second, secondMove, result.log);
            });
        });
        dialog.show();
    }

    private GameDataTable findTable(String name) {
        for (GameDataTable table : project.getDataTables()) if (table.getName().equalsIgnoreCase(name)) return table;
        return null;
    }

    private void buildLogicSection(LinearLayout body) {
        LinearLayout intro = card();
        intro.addView(pill("BLOQUES SIN CÓDIGO", PANEL_LIGHT, ACCENT), wrap());
        intro.addView(text("Dale vida a tu juego", 20, WHITE, true), spaced(0, 12, 0, 4));
        intro.addView(text("Los eventos unen una condición con una acción. Empieza con mensajes, botones, banderas y cambios de escena.", 13, MUTED, false));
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
                String sub = event.getText().isEmpty() ? event.getValue() : event.getText();
                details.addView(text(sub, 11, MUTED, false), spaced(0, 4, 0, 0));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
                p.leftMargin = dp(9);
                block.addView(details, p);
                TextView delete = text("×", 20, MUTED, true);
                delete.setGravity(Gravity.CENTER);
                delete.setOnClickListener(v -> { scene.getEvents().remove(event); persistProject(); showEditor(3); });
                block.addView(delete, new LinearLayout.LayoutParams(dp(26), dp(32)));
                events.addView(block, spaced(0, 5, 0, 0));
            }
        }
        body.addView(events, spaced(0, 0, 0, 12));
        LinearLayout tip = card();
        tip.setBackground(drawable(0xFF292047, 1));
        tip.addView(text("Prueba rápida", 14, MINT, true));
        tip.addView(text("Abre “Probar” para mover al héroe y activar los eventos desde la pantalla del juego.", 12, MUTED, false), spaced(0, 5, 0, 0));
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
        romCard.addView(pill("EXPORTADOR EXPERIMENTAL", 0xFF4D3821, 0xFFFFD28C), wrap());
        romCard.addView(text("ROM de escena", 18, WHITE, true), spaced(0, 12, 0, 4));
        romCard.addView(text("Esta versión dibuja la escena inicial como una imagen GBA de prueba. Aún no exporta controles, música ni los eventos del juego.", 13, MUTED, false), spaced(0, 0, 0, 12));
        TextView romExport = actionButton("Generar ROM de prueba  ·  .gba", false);
        romExport.setOnClickListener(v -> {
            if (validator.hasErrors(project)) {
                showValidationIssues();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("ROM experimental")
                    .setMessage("Genera una escena fija para revisar el encabezado y el dibujo. Los arneses Java validan su estructura; esta versión no se ha arrancado en un emulador ni en una consola GBA.")
                    .setNegativeButton("Volver", null)
                    .setPositiveButton("Continuar", (dialog, which) -> requestExport(REQUEST_EXPORT_ROM))
                    .show();
        });
        romCard.addView(romExport);
        body.addView(romCard, spaced(0, 0, 0, 12));

        LinearLayout report = card();
        report.addView(text("Revisión del proyecto", 15, WHITE, true), spaced(0, 0, 0, 8));
        List<ProjectValidator.Issue> issues = validator.validate(project);
        if (issues.isEmpty()) {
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
                "Al pulsar A → sumar a variable"
        };
        new AlertDialog.Builder(this).setTitle("Elige un bloque").setItems(choices, (dialog, which) -> {
            if (which == 0) promptEventText(scene, GameEvent.Trigger.ON_START, GameEvent.Action.SHOW_TEXT, "", "");
            else if (which == 1) promptEventText(scene, GameEvent.Trigger.INTERACT, GameEvent.Action.SHOW_TEXT, eventTarget(), "");
            else if (which == 2) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.SET_FLAG, "A", "llave", ""));
                persistProject(); showEditor(3);
            } else if (which == 3) chooseDestination(scene);
            else if (which == 4) {
                GameObject hero = findHero(scene);
                if (hero == null) Toast.makeText(this, "Añade un personaje primero.", Toast.LENGTH_SHORT).show();
                else {
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, GameEvent.Action.MOVE_OBJECT, "B", "8,0", "", hero.getId()));
                    persistProject(); showEditor(3);
                }
            } else if (which == 5) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.START_BATTLE, eventTarget(), "", ""));
                persistProject(); showEditor(3);
            } else if (which == 6) {
                promptEventObject(scene, GameEvent.Trigger.INTERACT, GameEvent.Action.ADD_CREATURE, eventTarget(), "Nombre de la criatura", "Criatura nueva", "");
            } else if (which == 7) {
                promptEventObject(scene, GameEvent.Trigger.BUTTON, GameEvent.Action.GIVE_ITEM, "A", "Nombre del objeto", "Poción", "1");
            } else if (which == 8) {
                promptEventVariable(scene, GameEvent.Action.SET_VARIABLE);
            } else {
                promptEventVariable(scene, GameEvent.Action.ADD_VARIABLE);
            }
        }).show();
    }

    private void promptEventVariable(GameScene scene, GameEvent.Action action) {
        LinearLayout form = column();
        EditText name = editText("puntos", "Nombre de variable");
        name.setSingleLine(true);
        EditText value = editText(action == GameEvent.Action.SET_VARIABLE ? "1" : "1", "Valor numérico");
        value.setSingleLine(true);
        form.addView(name, spaced(0, 4, 0, 8));
        form.addView(value);
        new AlertDialog.Builder(this).setTitle(action == GameEvent.Action.SET_VARIABLE ? "Definir variable" : "Sumar variable")
                .setView(form).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar bloque", (dialog, which) -> {
                    String variable = name.getText().toString().trim();
                    String amount = value.getText().toString().trim();
                    if (variable.isEmpty()) variable = "puntos";
                    if (amount.isEmpty()) amount = "1";
                    scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.BUTTON, action, "A", amount, "", variable));
                    persistProject(); showEditor(3);
                }).show();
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
                    persistProject(); showEditor(3);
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
                    persistProject(); showEditor(3);
                }).show();
    }

    private void chooseDestination(GameScene scene) {
        for (GameScene destination : project.getScenes()) {
            if (!destination.getId().equals(scene.getId())) {
                scene.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT, GameEvent.Action.GO_TO_SCENE, eventTarget(), destination.getId(), ""));
                persistProject(); showEditor(3);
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
        previewRuntime = new GameRuntime(project);
        previewMode = true;
        renderPreview();
    }

    private void renderPreview() {
        root = baseRoot();
        root.setPadding(dp(18), dp(10), dp(18), dp(18));
        GameScene scene = project.findScene(previewRuntime.getCurrentSceneId());
        if (scene == null) scene = currentScene();

        LinearLayout top = row();
        TextView back = actionButton("‹  Editor", false);
        back.setOnClickListener(v -> { previewMode = false; showEditor(section); });
        top.addView(back, new LinearLayout.LayoutParams(-2, dp(42)));
        top.addView(text("  PRUEBA", 12, MUTED, true), new LinearLayout.LayoutParams(0, dp(42), 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(46)));

        TextView sceneTitle = text(scene == null ? "Escena" : scene.getName(), 20, WHITE, true);
        root.addView(sceneTitle, spaced(2, 12, 0, 12));
        PixelCanvasView game = new PixelCanvasView(this);
        GameScene shownScene = scene;
        game.setScene(scene, null, new PixelCanvasView.Listener() {
            @Override public void onPlace(int x, int y) { }
            @Override public void onSelect(GameObject object) {
                previewRuntime.interact(object.getId());
                if (!previewRuntime.getLastMessage().isEmpty()) Toast.makeText(MainActivity.this, previewRuntime.getLastMessage(), Toast.LENGTH_LONG).show();
                if (previewRuntime.consumeBattleRequest()) simulateCreatureBattle();
                if (!previewRuntime.getCurrentSceneId().equals(shownScene.getId())) renderPreview();
            }
            @Override public void onMove(GameObject object, int x, int y) { }
        });
        root.addView(game, new LinearLayout.LayoutParams(-1, -2));

        TextView instructions = text("Toca un objeto para interactuar. Usa la cruceta y los botones para probar los eventos.", 12, MUTED, false);
        root.addView(instructions, spaced(0, 11, 0, 8));
        LinearLayout controls = column();
        controls.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout topKeys = row();
        topKeys.setGravity(Gravity.CENTER);
        topKeys.addView(control("▲", () -> moveHero(0, -1)), keyParams());
        controls.addView(topKeys);
        LinearLayout bottom = row();
        bottom.setGravity(Gravity.CENTER);
        bottom.addView(control("◀", () -> moveHero(-1, 0)), keyParams());
        bottom.addView(control("▼", () -> moveHero(0, 1)), keyParams());
        bottom.addView(control("▶", () -> moveHero(1, 0)), keyParams());
        View spacer = new View(this);
        bottom.addView(spacer, new LinearLayout.LayoutParams(dp(18), 1));
        bottom.addView(control("B", () -> { previewRuntime.pressButton("B"); showRuntimeMessage(); }), keyParams());
        bottom.addView(control("A", () -> { previewRuntime.pressButton("A"); showRuntimeMessage(); }), keyParams());
        controls.addView(bottom);
        root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    private void moveHero(int dx, int dy) {
        GameScene scene = project.findScene(previewRuntime.getCurrentSceneId());
        GameObject hero = findHero(scene);
        if (hero == null) return;
        int speed = Math.max(1, hero.getSpeed());
        previewRuntime.moveObject(hero.getId(), dx * speed, dy * speed);
        renderPreview();
    }

    private void showRuntimeMessage() {
        String message = previewRuntime.getLastMessage();
        if (!message.isEmpty()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        if (previewRuntime.consumeBattleRequest()) simulateCreatureBattle();
        renderPreview();
    }

    private TextView control(String label, Runnable action) {
        TextView button = actionButton(label, false);
        button.setTextSize(17);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private LinearLayout.LayoutParams keyParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(46));
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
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

    private void removeSelected() {
        GameScene scene = currentScene();
        GameObject object = selectedObject();
        if (scene == null || object == null) return;
        scene.getObjects().remove(object);
        scene.getEvents().removeIf(event -> object.getId().equals(event.getTargetId()));
        selectedObjectId = null;
        persistProject();
        showEditor(0);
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
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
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
            else {
                GameScene scene = project.getStartScene();
                bytes = new GbaRomExporter().exportScene(project, scene);
            }
            OutputStream output = getContentResolver().openOutputStream(uri);
            if (output == null) throw new IllegalStateException("No se pudo abrir el archivo de destino.");
            output.write(bytes);
            output.close();
            Toast.makeText(this, requestCode == REQUEST_EXPORT_PROJECT ? "Proyecto guardado." : "ROM experimental guardada.", Toast.LENGTH_LONG).show();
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
            case SET_FLAG: action = "activar bandera"; break;
            case TOGGLE_FLAG: action = "alternar bandera"; break;
            case GO_TO_SCENE: action = "cambiar de escena"; break;
            case MOVE_OBJECT: action = "mover personaje"; break;
            case START_BATTLE: action = "iniciar combate"; break;
            case GIVE_ITEM: action = "dar objeto"; break;
            case ADD_CREATURE: action = "añadir al equipo"; break;
            case SET_VARIABLE: action = "definir variable"; break;
            case ADD_VARIABLE: action = "sumar a variable"; break;
            default: action = "acción"; break;
        }
        return trigger + "  →  " + action;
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

    private TextWatcher watcher(java.util.function.Consumer<String> onText) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { onText.accept(s.toString()); }
            @Override public void afterTextChanged(Editable editable) { }
        };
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
