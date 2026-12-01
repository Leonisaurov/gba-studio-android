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
import studio.gba.core.PixelGrid;
import studio.gba.core.SpritePalette;

/** Vista pixelada que conserva la proporción de la pantalla GBA. */
public final class PixelCanvasView extends View {
    interface Listener {
        void onPlace(int x, int y);
        void onSelect(GameObject object);
        void onMove(GameObject object, int x, int y);
    }

    private final Paint paint = new Paint();
    private GameScene scene;
    private String selectedId;
    private Listener listener;
    private final float touchSlop;
    private float downViewX;
    private float downViewY;
    private float downPixelX;
    private float downPixelY;
    private float draggedStartX;
    private float draggedStartY;
    private GameObject dragged;
    private boolean dragging;

    public PixelCanvasView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setFocusable(true);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setScene(GameScene scene, String selectedId, Listener listener) {
        this.scene = scene;
        this.selectedId = selectedId;
        this.listener = listener;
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
        float left = object.getX();
        float top = object.getY();
        float right = left + object.getWidth();
        float bottom = top + object.getHeight();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6608111D);
        canvas.drawRect(left + 2, bottom - 1, right + 2, bottom + 3, paint);

        String pixels = object.getSpritePixels();
        for (int sy = 0; sy < 8; sy++) {
            for (int sx = 0; sx < 8; sx++) {
                int index = Character.digit(pixels.charAt(sy * 8 + sx), 16);
                if (index == 0) continue;
                paint.setColor(index == 12 ? color(object.getColor()) : color(SpritePalette.HEX[index]));
                float pixelLeft = left + sx * object.getWidth() / 8f;
                float pixelTop = top + sy * object.getHeight() / 8f;
                float pixelRight = left + (sx + 1) * object.getWidth() / 8f;
                float pixelBottom = top + (sy + 1) * object.getHeight() / 8f;
                canvas.drawRect(pixelLeft, pixelTop, pixelRight, pixelBottom, paint);
            }
        }

        if (object.getId().equals(selectedId)) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(0xFFFFBE4A);
            canvas.drawRect(left - 2, top - 2, right + 2, bottom + 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private void drawGrid(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.7f);
        paint.setColor(0x338C79B8);
        for (int x = 0; x <= GameProject.SCREEN_WIDTH; x += 8) canvas.drawLine(x, 0, x, GameProject.SCREEN_HEIGHT, paint);
        for (int y = 0; y <= GameProject.SCREEN_HEIGHT; y += 8) canvas.drawLine(0, y, GameProject.SCREEN_WIDTH, y, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (scene == null || listener == null) return false;
        float pixelX = event.getX() * GameProject.SCREEN_WIDTH / Math.max(1f, getWidth());
        float pixelY = event.getY() * GameProject.SCREEN_HEIGHT / Math.max(1f, getHeight());
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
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
        if (action == android.view.MotionEvent.ACTION_MOVE && dragged != null) {
            if (!dragging && PixelGrid.movedPastTouchSlop(
                    downViewX, downViewY, event.getX(), event.getY(), touchSlop)) {
                dragging = true;
                requestParentToKeepTouch();
            }
            if (dragging) {
                listener.onMove(dragged,
                        PixelGrid.dragPosition(draggedStartX, pixelX - downPixelX,
                                dragged.getWidth(), GameProject.SCREEN_WIDTH),
                        PixelGrid.dragPosition(draggedStartY, pixelY - downPixelY,
                                dragged.getHeight(), GameProject.SCREEN_HEIGHT));
            }
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_UP) {
            GameObject touched = dragged;
            finishTouch();
            if (touched == null) {
                listener.onPlace(PixelGrid.snapToGrid(pixelX, GameProject.SCREEN_WIDTH),
                        PixelGrid.snapToGrid(pixelY, GameProject.SCREEN_HEIGHT));
            } else {
                listener.onSelect(touched);
            }
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_CANCEL) {
            finishTouch();
            return true;
        }
        return true;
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
