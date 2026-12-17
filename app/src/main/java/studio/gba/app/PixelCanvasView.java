package studio.gba.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameScene;
import studio.gba.core.GameTile;
import studio.gba.core.MapViewport;
import studio.gba.core.MapTapGesture;
import studio.gba.core.PixelGrid;
import studio.gba.core.RomMapView;
import studio.gba.core.RomMapOverlayFilter;
import studio.gba.core.SpritePalette;
import studio.gba.core.TileRectangle;

/** Vista pixelada que conserva la proporción de la pantalla GBA. */
public final class PixelCanvasView extends View {
    interface Listener {
        void onPlace(int x, int y);
        void onSelect(GameObject object);
        void onMove(GameObject object, int x, int y);
        boolean isTilePaintMode();
        void onPaintTile(int column, int row);
        void onTileStrokeComplete();
    }

    private final Paint paint = new Paint();
    public interface CellSelection { void selected(RomMapView.Cell cell); }
    private RomMapView romMap;
    private java.util.List<RomMapView.Overlay> visibleRomOverlays = java.util.Collections.emptyList();
    private CellSelection romSelection;
    private final MapTapGesture romTap;
    private RomMapView.Cell focusedRomCell;
    private String idleRomDescription;
    private Bitmap romBackground;
    private final RectF romBackgroundBounds = new RectF();
    private GameScene scene;
    private GameProject project;
    private String selectedId;
    private Listener listener;
    private int cameraX;
    private int cameraY;
    private final float touchSlop;
    private java.util.function.BiConsumer<Integer, Integer> tileTap;
    private TileRectangle tilePreview, romAreaPreview;
    private int tileTapPointer = -1;
    private float downViewX;
    private float downViewY;
    private float downPixelX;
    private float downPixelY;
    private float draggedStartX;
    private float draggedStartY;
    private GameObject dragged;
    private boolean dragging;
    private boolean paintingTiles;
    private int lastTileColumn = -1;
    private int lastTileRow = -1;

    public PixelCanvasView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setFocusable(true);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        romTap = new MapTapGesture(touchSlop);
    }

    void setScene(GameScene scene, GameProject project, String selectedId, Listener listener,
                  int cameraX, int cameraY) {
        setTileSelection(null, null);
        romTap.cancel();
        this.romMap = null;
        visibleRomOverlays = java.util.Collections.emptyList();
        this.romSelection = null;
        focusedRomCell = null;
        idleRomDescription = null;
        romAreaPreview = null;
        this.romBackground = null;
        this.romCollisionPreview = java.util.Collections.emptyList();
        this.scene = scene;
        this.project = project;
        this.selectedId = selectedId;
        this.listener = listener;
        this.cameraX = Math.max(0, cameraX);
        this.cameraY = Math.max(0, cameraY);
        invalidate();
    }

    private java.util.List<RomMapView.Cell> romCollisionPreview=java.util.Collections.emptyList();

    public void setRomCollisionPreview(java.util.List<RomMapView.Cell> cells) {
        romCollisionPreview=romMap==null?java.util.Collections.emptyList():new java.util.ArrayList<>(cells);
        invalidate();
    }

    public void setRomAreaPreview(TileRectangle area) {
        romAreaPreview = romMap == null ? null : area;
        invalidate();
    }

    /** Read-only preview; never routes ROM touches to the editable scene. */
    public void setRomMap(RomMapView map, Bitmap background, CellSelection selection) {
        setTileSelection(null, null);
        romTap.cancel();
        scene = null;
        project = null;
        listener = null;
        cameraX = cameraY = 0;
        romMap = java.util.Objects.requireNonNull(map);
        visibleRomOverlays = RomMapOverlayFilter.ALL.visible(map);
        romCollisionPreview = java.util.Collections.emptyList();
        romSelection = selection;
        focusedRomCell = null;
        romAreaPreview = null;
        romBackground = background;
        idleRomDescription = (background == null ? "Mapa de estructura: " : "Vista previa del fondo: ") + map.label;
        setContentDescription(idleRomDescription);
        invalidate();
    }

    public void replaceRomBackground(Bitmap background){
        if(romMap==null)return;
        romBackground=background;
        invalidate();
    }

    /** Changes only the drawn ROM markers; keep rectangle, focus and lists intact. */
    public int setRomOverlayFilter(RomMapOverlayFilter filter) {
        visibleRomOverlays = romMap == null ? java.util.Collections.emptyList() : filter.visible(romMap);
        invalidate();
        return visibleRomOverlays.size();
    }

    /** Selects an in-bounds read-only cell without changing the fitted map position. */
    public boolean focusRomCell(int x, int y) {
        if (romSelection == null || !outlineRomCell(x, y)) return false;
        romSelection.selected(focusedRomCell);
        return true;
    }

    /** Leave the base map description intact when clearing a report highlight. */
    public void clearRomCellOutline() {
        if (romMap == null || focusedRomCell == null) return;
        focusedRomCell = null;
        setContentDescription(idleRomDescription);
        invalidate();
    }

    /** A visual map focus that deliberately does not emit a user selection callback. */
    public boolean outlineRomCell(int x, int y) {
        if (romMap == null || x < 0 || y < 0 || x >= romMap.width || y >= romMap.height) return false;
        focusedRomCell = romMap.cell(x, y);
        setContentDescription("Mapa: " + romMap.label + " · Casilla seleccionada " + x + ", " + y);
        invalidate();
        return true;
    }

    void setTileSelection(java.util.function.BiConsumer<Integer, Integer> tap, TileRectangle preview) {
        tileTap = tap;
        tilePreview = preview;
        tileTapPointer = -1;
        invalidate();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width == 0) width = 240;
        int desiredHeight = Math.round(width * (GameProject.SCREEN_HEIGHT / (float) GameProject.SCREEN_WIDTH));
        int height = resolveSize(desiredHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    private MapViewport viewport() {
        if (romMap != null) {
            float fit = Math.min(1f, Math.min(
                    GameProject.SCREEN_WIDTH / (float) (romMap.width * romMap.cellPixelSize),
                    GameProject.SCREEN_HEIGHT / (float) (romMap.height * romMap.cellPixelSize)));
            return MapViewport.forRomMap(romMap, getWidth(), getHeight(), 0, 0, fit);
        }
        return MapViewport.of(getWidth(), getHeight(), cameraX, cameraY, GameScene.TILE_SIZE, 1f);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        MapViewport viewport = viewport();
        canvas.save();
        canvas.scale(viewport.viewScaleX(), viewport.viewScaleY());
        if (romMap != null) {
            drawRomStructure(canvas, viewport);
            canvas.restore();
            return;
        }
        canvas.drawColor(color(scene == null ? "#17122A" : scene.getBackgroundColor()));
        drawBackdrop(canvas);
        if (scene != null) {
            drawTileMap(canvas, viewport);
            for (GameObject object : scene.getObjects()) drawObject(canvas, object);
        }
        drawGrid(canvas, viewport);
        if (tilePreview != null) {
            float x = tilePreview.left * GameScene.TILE_SIZE - cameraX;
            float y = tilePreview.top * GameScene.TILE_SIZE - cameraY;
            float right = x + tilePreview.columns() * GameScene.TILE_SIZE;
            float bottom = y + tilePreview.rows() * GameScene.TILE_SIZE;
            paint.setColor(0x6655DDEE);
            canvas.drawRect(x, y, right, bottom, paint);
            paint.setColor(0xFF55DDEE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            canvas.drawRect(x, y, right, bottom, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x15000000);
        for (int y = 1; y < GameProject.SCREEN_HEIGHT; y += 3) canvas.drawRect(0, y, GameProject.SCREEN_WIDTH, y + 1, paint);
        canvas.restore();
    }

    private void drawRomStructure(Canvas canvas, MapViewport viewport) {
        canvas.drawColor(0xFF17122A);
        MapViewport.Cells cells = viewport.visibleCells(romMap.width, romMap.height);
        float edge = viewport.gridStep();
        paint.setStyle(Paint.Style.FILL);
        if (romBackground != null) {
            romBackgroundBounds.set(0, 0, romMap.width * edge, romMap.height * edge);
            paint.setColor(0xFFFFFFFF);
            paint.setFilterBitmap(false);
            canvas.drawBitmap(romBackground, null, romBackgroundBounds, paint);
        }
        if (romBackground == null) for (int y=cells.firstRow; y<cells.endRow; y++) for (int x=cells.firstColumn; x<cells.endColumn; x++) {
            RomMapView.Cell cell = romMap.cell(x,y);
            int tone = 42 + Math.min(8, cell.elevation) * 6;
            paint.setColor(!cell.defined ? 0xFF292332 :
                cell.collision == 0 ? android.graphics.Color.rgb(tone, tone+16, tone+30) : 0xFF715553);
            float l = viewport.logicalX(x * viewport.cellPixels), t = viewport.logicalY(y * viewport.cellPixels);
            canvas.drawRect(l, t, l+edge, t+edge, paint);
        }
        for (RomMapView.Cell previewCell : romCollisionPreview) {
            if(previewCell.x<cells.firstColumn||previewCell.x>=cells.endColumn||
                previewCell.y<cells.firstRow||previewCell.y>=cells.endRow)continue;
            float l=viewport.logicalX(previewCell.x * viewport.cellPixels);
            float t=viewport.logicalY(previewCell.y * viewport.cellPixels);
            paint.setColor(0xB2FF704A);
            canvas.drawRect(l,t,l+edge,t+edge,paint);
        }
        if (romAreaPreview != null) {
            float left=viewport.logicalX(romAreaPreview.left*viewport.cellPixels);
            float top=viewport.logicalY(romAreaPreview.top*viewport.cellPixels);
            paint.setColor(0x9955DDEE);
            canvas.drawRect(left,top,left+romAreaPreview.columns()*edge,top+romAreaPreview.rows()*edge,paint);
        }
        for (RomMapView.Overlay mark : visibleRomOverlays) {
            float x = viewport.logicalX((mark.x + .5f) * viewport.cellPixels);
            float y = viewport.logicalY((mark.y + .5f) * viewport.cellPixels);
            paint.setColor(mark.kind == RomMapView.OverlayKind.WARP ? 0xFFFFBE4A :
                mark.kind == RomMapView.OverlayKind.BACKGROUND ? 0xFF52DAC7 : 0xFFC8AFEF);
            if (mark.kind == RomMapView.OverlayKind.WARP) canvas.drawRect(x-edge/5, y-edge/5, x+edge/5, y+edge/5, paint);
            else canvas.drawCircle(x,y,edge/5,paint);
        }
        canvas.save();
        canvas.clipRect(0,0,romMap.width*edge,romMap.height*edge);
        drawGrid(canvas,viewport);
        canvas.restore();
        if (focusedRomCell != null) {
            float left = viewport.logicalX(focusedRomCell.x * viewport.cellPixels);
            float top = viewport.logicalY(focusedRomCell.y * viewport.cellPixels);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.min(edge / 2f, 2f));
            paint.setColor(0xFFFFFFFF);
            float inset = paint.getStrokeWidth() / 2f;
            canvas.drawRect(left + inset, top + inset, left + edge - inset, top + edge - inset, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(1f);
        }
    }

    private void drawBackdrop(Canvas canvas) {
        // Textura de suelo discreta para dar profundidad sin usar arte externo.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x2852DAC7);
        canvas.drawRect(0, 146, GameProject.SCREEN_WIDTH, GameProject.SCREEN_HEIGHT, paint);
        paint.setColor(0x557A62A7);
        for (int x = 8; x < GameProject.SCREEN_WIDTH; x += 32) canvas.drawRect(x, 148, x + 8, 149, paint);
    }

    private void drawObject(Canvas canvas, GameObject object) {
        float left = object.getX() - cameraX;
        float top = object.getY() - cameraY;
        float right = left + object.getWidth();
        float bottom = top + object.getHeight();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6608111D);
        canvas.drawRect(left + 2, bottom - 1, right + 2, bottom + 3, paint);

        drawSprite(canvas, object.getSpritePixels(), object.getX() - cameraX, object.getY() - cameraY,
                object.getWidth(), object.getHeight(), object.getColor());

        if (object.getId().equals(selectedId)) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(0xFFFFBE4A);
            canvas.drawRect(left - 2, top - 2, right + 2, bottom + 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private void drawTileMap(Canvas canvas, MapViewport viewport) {
        if (project == null || scene == null) return;
        int[] cells = scene.getTileMap();
        MapViewport.Cells visible = viewport.visibleCells(scene.getMapWidth(), scene.getMapHeight());
        for (int row = visible.firstRow; row < visible.endRow; row++) {
            for (int column = visible.firstColumn; column < visible.endColumn; column++) {
                int tileIndex = cells[row * scene.getMapWidth() + column];
                if (tileIndex <= 0 || tileIndex > project.getTiles().size()) continue;
                GameTile tile = project.getTiles().get(tileIndex - 1);
                drawSprite(canvas, tile.getSpritePixels(), column * GameScene.TILE_SIZE - cameraX,
                        row * GameScene.TILE_SIZE - cameraY, GameScene.TILE_SIZE, GameScene.TILE_SIZE, tile.getColor());
            }
        }
    }

    private void drawSprite(Canvas canvas, String pixels, int x, int y, int width, int height, String primaryColor) {
        for (int sy = 0; sy < 8; sy++) {
            for (int sx = 0; sx < 8; sx++) {
                int index = Character.digit(pixels.charAt(sy * 8 + sx), 16);
                if (index == 0) continue;
                paint.setColor(index == 12 ? color(primaryColor) : color(SpritePalette.HEX[index]));
                float pixelLeft = x + sx * width / 8f;
                float pixelTop = y + sy * height / 8f;
                float pixelRight = x + (sx + 1) * width / 8f;
                float pixelBottom = y + (sy + 1) * height / 8f;
                canvas.drawRect(pixelLeft, pixelTop, pixelRight, pixelBottom, paint);
            }
        }
    }

    private void drawGrid(Canvas canvas, MapViewport viewport) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.7f);
        paint.setColor(0x338C79B8);
        float step = viewport.gridStep();
        for (float x = viewport.gridStartX(); x <= GameProject.SCREEN_WIDTH; x += step)
            canvas.drawLine(x, 0, x, GameProject.SCREEN_HEIGHT, paint);
        for (float y = viewport.gridStartY(); y <= GameProject.SCREEN_HEIGHT; y += step)
            canvas.drawLine(0, y, GameProject.SCREEN_WIDTH, y, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (romMap != null) {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN && event.getPointerCount() == 1) {
                romTap.begin(event.getPointerId(0), event.getX(), event.getY());
            } else if (action == android.view.MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1
                    || action == android.view.MotionEvent.ACTION_POINTER_DOWN
                    || action == android.view.MotionEvent.ACTION_POINTER_UP) {
                romTap.cancel();
            } else if (action == android.view.MotionEvent.ACTION_MOVE || action == android.view.MotionEvent.ACTION_UP) {
                int id = event.getPointerId(0);
                for (int h = 0; h < event.getHistorySize(); h++)
                    romTap.sample(id, event.getHistoricalX(0, h), event.getHistoricalY(0, h));
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    romTap.sample(id, event.getX(), event.getY());
                } else if (romTap.end(id, event.getX(), event.getY()) && romSelection != null) {
                    MapViewport view = viewport();
                    int x = view.columnAtWorld(view.worldX(event.getX()));
                    int y = view.rowAtWorld(view.worldY(event.getY()));
                    if (x >= 0 && y >= 0 && x < romMap.width && y < romMap.height) {
                        var expectedMap = romMap;
                        var selection = romSelection;
                        performClick();
                        if (romMap != expectedMap || romSelection != selection) return true;
                        if (focusedRomCell != null) focusRomCell(x, y);
                        else selection.selected(expectedMap.cell(x, y));
                    }
                }
            }
            return true;
        }
        if (scene == null || listener == null) return false;
        MapViewport viewport = viewport();
        float pixelX = viewport.worldX(event.getX());
        float pixelY = viewport.worldY(event.getY());
        int action = event.getActionMasked();
        if (tileTap != null) {
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                downViewX = event.getX();
                downViewY = event.getY();
                tileTapPointer = event.getPointerId(0);
                requestParentToKeepTouch();
            } else if (action == android.view.MotionEvent.ACTION_CANCEL
                    || action == android.view.MotionEvent.ACTION_POINTER_DOWN
                    || action == android.view.MotionEvent.ACTION_MOVE
                        && PixelGrid.movedPastTouchSlop(downViewX, downViewY, event.getX(), event.getY(), touchSlop)) {
                tileTapPointer = -1;
                if (action == android.view.MotionEvent.ACTION_CANCEL) finishTouch();
            } else if (action == android.view.MotionEvent.ACTION_UP) {
                boolean tap = tileTapPointer == event.getPointerId(0)
                        && !PixelGrid.movedPastTouchSlop(downViewX, downViewY, event.getX(), event.getY(), touchSlop);
                tileTapPointer = -1;
                finishTouch();
                int column = viewport.columnAtWorld(pixelX), row = viewport.rowAtWorld(pixelY);
                if (tap && column >= 0 && row >= 0 && column < scene.getMapWidth() && row < scene.getMapHeight()) {
                    performClick();
                    tileTap.accept(column, row);
                }
            }
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            if (listener.isTilePaintMode()) {
                paintingTiles = true;
                lastTileColumn = -1;
                lastTileRow = -1;
                requestParentToKeepTouch();
                paintTileLine(viewport, pixelX, pixelY);
                return true;
            }
            downViewX = event.getX();
            downViewY = event.getY();
            downPixelX = pixelX;
            downPixelY = pixelY;
            dragged = findTopObject((int) pixelX, (int) pixelY);
            dragging = false;
            if (dragged != null) {
                draggedStartX = dragged.getX();
                draggedStartY = dragged.getY();
                requestParentToKeepTouch();
            }
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_MOVE && paintingTiles) {
            paintTileLine(viewport, pixelX, pixelY);
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_MOVE && dragged != null) {
            if (!dragging && PixelGrid.movedPastTouchSlop(
                    downViewX, downViewY, event.getX(), event.getY(), touchSlop)) {
                dragging = true;
                requestParentToKeepTouch();
            }
            if (dragging) {
                listener.onMove(dragged,
                        PixelGrid.dragPosition(draggedStartX, pixelX - downPixelX,
                                dragged.getWidth(), scene.getMapPixelWidth()),
                        PixelGrid.dragPosition(draggedStartY, pixelY - downPixelY,
                                dragged.getHeight(), scene.getMapPixelHeight()));
            }
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_UP) {
            if (paintingTiles) {
                finishTouch();
                listener.onTileStrokeComplete();
                return true;
            }
            GameObject touched = dragged;
            finishTouch();
            if (touched == null) {
                listener.onPlace(PixelGrid.snapToGrid(pixelX, scene.getMapPixelWidth()),
                        PixelGrid.snapToGrid(pixelY, scene.getMapPixelHeight()));
            } else {
                listener.onSelect(touched);
            }
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_CANCEL) {
            boolean finishedTileStroke = paintingTiles;
            finishTouch();
            if (finishedTileStroke) listener.onTileStrokeComplete();
            return true;
        }
        return true;
    }

    private void paintTileLine(MapViewport viewport, float pixelX, float pixelY) {
        int targetColumn = viewport.columnAtWorld(pixelX);
        int targetRow = viewport.rowAtWorld(pixelY);
        if (targetColumn < 0 || targetColumn >= scene.getMapWidth()
                || targetRow < 0 || targetRow >= scene.getMapHeight()) return;
        if (lastTileColumn < 0) {
            listener.onPaintTile(targetColumn, targetRow);
        } else {
            int x0 = lastTileColumn;
            int y0 = lastTileRow;
            int dx = Math.abs(targetColumn - x0);
            int sx = x0 < targetColumn ? 1 : -1;
            int dy = -Math.abs(targetRow - y0);
            int sy = y0 < targetRow ? 1 : -1;
            int error = dx + dy;
            while (true) {
                listener.onPaintTile(x0, y0);
                if (x0 == targetColumn && y0 == targetRow) break;
                int twiceError = 2 * error;
                if (twiceError >= dy) { error += dy; x0 += sx; }
                if (twiceError <= dx) { error += dx; y0 += sy; }
            }
        }
        lastTileColumn = targetColumn;
        lastTileRow = targetRow;
    }

    private void requestParentToKeepTouch() {
        ViewParent parent = getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
    }

    private void finishTouch() {
        ViewParent parent = getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        dragged = null;
        dragging = false;
        paintingTiles = false;
        lastTileColumn = -1;
        lastTileRow = -1;
    }

    private GameObject findTopObject(int x, int y) {
        for (int i = scene.getObjects().size() - 1; i >= 0; i--) {
            GameObject object = scene.getObjects().get(i);
            if (object.contains(x, y)) return object;
        }
        return null;
    }

    static int color(String value) {
        try { return android.graphics.Color.parseColor(value); }
        catch (RuntimeException ignored) { return android.graphics.Color.MAGENTA; }
    }
}
