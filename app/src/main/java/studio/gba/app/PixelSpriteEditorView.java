package studio.gba.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import studio.gba.core.SpritePalette;

/** Lienzo táctil 8×8 para sprites de 4 bits con transparencia. */
final class PixelSpriteEditorView extends View {
    private final Paint paint = new Paint();
    private final char[] pixels = new char[64];
    private int selectedColor = 12;
    private float cellSize;
    private float offsetX;
    private float offsetY;

    PixelSpriteEditorView(Context context, String initialPixels) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setFocusable(true);
        String value = initialPixels == null ? "" : initialPixels;
        for (int i = 0; i < pixels.length; i++) pixels[i] = i < value.length() ? value.charAt(i) : '0';
    }

    void setSelectedColor(int colorIndex) { selectedColor = Math.max(0, Math.min(15, colorIndex)); }

    String getSpritePixels() { return new String(pixels); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float side = Math.min(getWidth(), getHeight());
        cellSize = side / 8f;
        offsetX = (getWidth() - side) / 2f;
        offsetY = (getHeight() - side) / 2f;
        paint.setStyle(Paint.Style.FILL);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                float left = offsetX + x * cellSize;
                float top = offsetY + y * cellSize;
                paint.setColor(((x + y) & 1) == 0 ? 0xFF332A4D : 0xFF473B63);
                canvas.drawRect(left, top, left + cellSize, top + cellSize, paint);
                int index = Character.digit(pixels[y * 8 + x], 16);
                if (index > 0) {
                    paint.setColor(PixelCanvasView.color(SpritePalette.HEX[index]));
                    canvas.drawRect(left, top, left + cellSize, top + cellSize, paint);
                }
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, cellSize / 32f));
        paint.setColor(0x885F527C);
        for (int i = 0; i <= 8; i++) {
            float x = offsetX + i * cellSize;
            float y = offsetY + i * cellSize;
            canvas.drawLine(x, offsetY, x, offsetY + side, paint);
            canvas.drawLine(offsetX, y, offsetX + side, y, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN || event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            int x = (int) ((event.getX() - offsetX) / Math.max(1f, cellSize));
            int y = (int) ((event.getY() - offsetY) / Math.max(1f, cellSize));
            if (x >= 0 && x < 8 && y >= 0 && y < 8) {
                pixels[y * 8 + x] = Character.forDigit(selectedColor, 16);
                invalidate();
            }
            return true;
        }
        return event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL;
    }
}
