package studio.gba.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameScene;
import studio.gba.core.GameTile;
import studio.gba.core.PixelGrid;
import studio.gba.core.SpritePalette;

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
    private GameScene scene;
    private GameProject project;
    private String selectedId;
    private Listener listener;
    private int cameraX;
    private int cameraY;
    private final float touchSlop;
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
    }

    void setScene(GameScene scene, GameProject project, String selectedId, Listener listener,
                  int cameraX, int cameraY) {
        this.scene = scene;
        this.project = project;
        this.selectedId = selectedId;
        this.listener = listener;
        this.cameraX = Math.max(0, cameraX);
        this.cameraY = Math.max(0, cameraY);
        invalidate();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width == 0) width = 240;
        int desiredHeight = Math.round(width * (GameProject.SCREEN_HEIGHT / (float) GameProject.SCREEN_WIDTH));
        int height = resolveSize(desiredHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scaleX = getWidth() / (float) GameProject.SCREEN_WIDTH;
        float scaleY = getHeight() / (float) GameProject.SCREEN_HEIGHT;
        canvas.save();
        canvas.scale(scaleX, scaleY);
        canvas.drawColor(color(scene == null ? "#17122A" : scene.getBackgroundColor()));
        drawBackdrop(canvas);
        if (scene != null) {
            drawTileMap(canvas);
            for (GameObject object : scene.getObjects()) drawObject(canvas, object);
        }
        drawGrid(canvas);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x15000000);
        for (int y = 1; y < GameProject.SCREEN_HEIGHT; y += 3) canvas.drawRect(0, y, GameProject.SCREEN_WIDTH, y + 1, paint);
        canvas.restore();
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

    private void drawTileMap(Canvas canvas) {
        if (project == null || scene == null) return;
        int[] cells = scene.getTileMap();
        int firstColumn = Math.max(0, cameraX / GameScene.TILE_SIZE);
        int firstRow = Math.max(0, cameraY / GameScene.TILE_SIZE);
        int lastColumn = Math.min(scene.getMapWidth(), (cameraX + GameProject.SCREEN_WIDTH + GameScene.TILE_SIZE - 1) / GameScene.TILE_SIZE);
        int lastRow = Math.min(scene.getMapHeight(), (cameraY + GameProject.SCREEN_HEIGHT + GameScene.TILE_SIZE - 1) / GameScene.TILE_SIZE);
        for (int row = firstRow; row < lastRow; row++) {
            for (int column = firstColumn; column < lastColumn; column++) {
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

    private void drawGrid(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.7f);
        paint.setColor(0x338C79B8);
        int startX = -(cameraX % GameScene.TILE_SIZE);
        int startY = -(cameraY % GameScene.TILE_SIZE);
        for (int x = startX; x <= GameProject.SCREEN_WIDTH; x += GameScene.TILE_SIZE) canvas.drawLine(x, 0, x, GameProject.SCREEN_HEIGHT, paint);
        for (int y = startY; y <= GameProject.SCREEN_HEIGHT; y += GameScene.TILE_SIZE) canvas.drawLine(0, y, GameProject.SCREEN_WIDTH, y, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (scene == null || listener == null) return false;
        float viewPixelX = event.getX() * GameProject.SCREEN_WIDTH / Math.max(1f, getWidth());
        float viewPixelY = event.getY() * GameProject.SCREEN_HEIGHT / Math.max(1f, getHeight());
        float pixelX = cameraX + viewPixelX;
        float pixelY = cameraY + viewPixelY;
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            if (listener.isTilePaintMode()) {
                paintingTiles = true;
                lastTileColumn = -1;
                lastTileRow = -1;
                requestParentToKeepTouch();
                paintTileLine(pixelX, pixelY);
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
            paintTileLine(pixelX, pixelY);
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

    private void paintTileLine(float pixelX, float pixelY) {
        int targetColumn = (int) pixelX / GameScene.TILE_SIZE;
        int targetRow = (int) pixelY / GameScene.TILE_SIZE;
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
