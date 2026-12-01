package studio.gba.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Small touch editor for the GBA's 32 four-bit wave samples. */
final class WaveSampleEditorView extends View {
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private final int[] samples = new int[32];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    WaveSampleEditorView(Context context, String waveform) {
        super(context);
        setMinimumHeight(dp(112));
        setContentDescription("Editor de onda de 32 pasos, valores entre 0 y 15");
        setFocusable(true);
        String value = waveform == null ? "" : waveform.trim();
        for (int i = 0; i < samples.length; i++) {
            int parsed = i < value.length() ? Character.digit(value.charAt(i), 16) : -1;
            samples[i] = parsed < 0 ? 8 : parsed;
        }
    }

    String getWaveform() {
        StringBuilder value = new StringBuilder(samples.length);
        for (int sample : samples) value.append(HEX[Math.max(0, Math.min(15, sample))]);
        return value.toString();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(12);
        float right = Math.max(left + 1, getWidth() - dp(12));
        float top = dp(10);
        float bottom = Math.max(top + 1, getHeight() - dp(10));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF110D22);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(0xFF392C5B);
        for (int level = 0; level <= 15; level += 5) {
            float y = sampleY(level, top, bottom);
            canvas.drawLine(left, y, right, y, paint);
        }
        for (int i = 0; i < samples.length; i += 4) {
            float x = sampleX(i, left, right);
            canvas.drawLine(x, top, x, bottom, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(0xFF52DAC7);
        for (int i = 0; i < samples.length - 1; i++) {
            canvas.drawLine(sampleX(i, left, right), sampleY(samples[i], top, bottom),
                    sampleX(i + 1, left, right), sampleY(samples[i + 1], top, bottom), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFBE4A);
        float radius = dp(2.5f);
        for (int i = 0; i < samples.length; i++) {
            canvas.drawCircle(sampleX(i, left, right), sampleY(samples[i], top, bottom), radius, paint);
        }
        paint.setColor(0xFFFAF2E0);
        paint.setTextSize(dp(8));
        canvas.drawText("15", dp(1), top + dp(3), paint);
        canvas.drawText("0", dp(4), bottom, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE
                || event.getAction() == MotionEvent.ACTION_UP) {
            float left = dp(12);
            float right = Math.max(left + 1, getWidth() - dp(12));
            float top = dp(10);
            float bottom = Math.max(top + 1, getHeight() - dp(10));
            int index = Math.round((event.getX() - left) * (samples.length - 1) / (right - left));
            index = Math.max(0, Math.min(samples.length - 1, index));
            int level = Math.round((bottom - event.getY()) * 15 / (bottom - top));
            samples[index] = Math.max(0, Math.min(15, level));
            invalidate();
            return true;
        }
        return true;
    }

    private float sampleX(int index, float left, float right) {
        return left + index * (right - left) / (samples.length - 1f);
    }

    private float sampleY(int sample, float top, float bottom) {
        return bottom - sample * (bottom - top) / 15f;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
