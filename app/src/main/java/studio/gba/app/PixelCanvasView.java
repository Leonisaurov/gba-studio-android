package studio.gba.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import studio.gba.core.GameObject;
import studio.gba.core.GameProject;
import studio.gba.core.GameScene;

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
    private float downX;
    private float downY;
    private GameObject dragged;
    private boolean didMove;

    public PixelCanvasView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setFocusable(true);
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
        canvas.drawColor(color(scene == null ? "#1D2A42" : scene.getBackgroundColor()));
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
        paint.setColor(0x1821C89A);
        canvas.drawRect(0, 146, GameProject.SCREEN_WIDTH, GameProject.SCREEN_HEIGHT, paint);
        paint.setColor(0x403B5471);
        for (int x = 8; x < GameProject.SCREEN_WIDTH; x += 32) canvas.drawRect(x, 148, x + 8, 149, paint);
    }

    private void drawObject(Canvas canvas, GameObject object) {
        float left = object.getX();
        float top = object.getY();
        float right = left + object.getWidth();
        float bottom = top + object.getHeight();
        int body = color(object.getColor());

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6608111D);
        canvas.drawRect(left + 2, bottom - 1, right + 2, bottom + 3, paint);

        if (object.getKind() == GameObject.Kind.PLATFORM) {
            paint.setColor(0xFF614C78);
            canvas.drawRect(left, top, right, bottom, paint);
            paint.setColor(body);
            canvas.drawRect(left, top, right, top + Math.max(2, object.getHeight() / 3f), paint);
            paint.setColor(0x553B234F);
            for (float x = left + 6; x < right; x += 12) canvas.drawRect(x, top + 3, x + 1, bottom, paint);
        } else if (object.getKind() == GameObject.Kind.DECORATION) {
            paint.setColor(body);
            float crown = Math.min(object.getWidth(), object.getHeight() * 0.72f);
            float center = left + object.getWidth() / 2f;
            canvas.drawRect(center - crown / 2f, top, center + crown / 2f, top + crown, paint);
            paint.setColor(0xFF674E47);
            canvas.drawRect(center - 3, top + crown * 0.65f, center + 3, bottom, paint);
            paint.setColor(0x5540F49D);
            canvas.drawRect(center - crown / 2f + 3, top + 4, center - crown / 2f + 7, top + 8, paint);
        } else if (object.getKind() == GameObject.Kind.PORTAL) {
            paint.setColor(0xFF202B42);
            canvas.drawRect(left, top, right, bottom, paint);
            paint.setColor(body);
            canvas.drawRect(left + 3, top + 3, right - 3, bottom - 1, paint);
            paint.setColor(0xCCDAFBFF);
            canvas.drawRect(left + 5, top + 5, left + 7, bottom - 4, paint);
        } else {
            paint.setColor(body);
            canvas.drawRect(left, top, right, bottom, paint);
            paint.setColor(0x44FFFFFF);
            canvas.drawRect(left + 2, top + 2, right - 2, top + Math.max(4, object.getHeight() * 0.34f), paint);
            if (object.getKind() == GameObject.Kind.HERO) {
                paint.setColor(0xFF203049);
                canvas.drawRect(left + 4, top + 5, left + 6, top + 7, paint);
                canvas.drawRect(right - 6, top + 5, right - 4, top + 7, paint);
                paint.setColor(0xFFFFFFFF);
                canvas.drawRect(left + 4, bottom - 3, left + 7, bottom - 1, paint);
                canvas.drawRect(right - 7, bottom - 3, right - 4, bottom - 1, paint);
            } else if (object.getKind() == GameObject.Kind.ENEMY) {
                paint.setColor(0xFF322841);
                canvas.drawRect(left + 3, top + 5, left + 6, top + 8, paint);
                canvas.drawRect(right - 6, top + 5, right - 3, top + 8, paint);
            }
        }

        if (object.getId().equals(selectedId)) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(0xFFFFE68A);
            canvas.drawRect(left - 2, top - 2, right + 2, bottom + 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private void drawGrid(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.7f);
        paint.setColor(0x205F7950);
        for (int x = 0; x <= GameProject.SCREEN_WIDTH; x += 8) canvas.drawLine(x, 0, x, GameProject.SCREEN_HEIGHT, paint);
        for (int y = 0; y <= GameProject.SCREEN_HEIGHT; y += 8) canvas.drawLine(0, y, GameProject.SCREEN_WIDTH, y, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (scene == null || listener == null) return false;
        float pixelX = event.getX() * GameProject.SCREEN_WIDTH / Math.max(1f, getWidth());
        float pixelY = event.getY() * GameProject.SCREEN_HEIGHT / Math.max(1f, getHeight());
        if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
            downX = pixelX;
            downY = pixelY;
            dragged = findTopObject((int) pixelX, (int) pixelY);
            didMove = false;
            return true;
        }
        if (event.getAction() == android.view.MotionEvent.ACTION_MOVE && dragged != null) {
            if (Math.abs(pixelX - downX) + Math.abs(pixelY - downY) > 2) didMove = true;
            if (didMove) listener.onMove(dragged,
                    snap(pixelX - downX + dragged.getX(), GameProject.SCREEN_WIDTH - dragged.getWidth()),
                    snap(pixelY - downY + dragged.getY(), GameProject.SCREEN_HEIGHT - dragged.getHeight()));
            return true;
        }
        if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
            if (dragged == null) listener.onPlace(snap(pixelX, GameProject.SCREEN_WIDTH), snap(pixelY, GameProject.SCREEN_HEIGHT));
            else listener.onSelect(dragged);
            return true;
        }
        return true;
    }

    private GameObject findTopObject(int x, int y) {
        for (int i = scene.getObjects().size() - 1; i >= 0; i--) {
            GameObject object = scene.getObjects().get(i);
            if (object.contains(x, y)) return object;
        }
        return null;
    }

    private static int snap(float value, int max) { return Math.max(0, Math.min(max, Math.round(value / 8f) * 8)); }
    static int color(String value) {
        try { return android.graphics.Color.parseColor(value); }
        catch (RuntimeException ignored) { return android.graphics.Color.MAGENTA; }
    }
}
