package studio.gba.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.KeyEvent;
import android.view.View;

/** 240 × 160 pixel output driven by frames from the bundled mGBA core. */
final class GbaEmulatorView extends View {
    interface Listener {
        void onEmulatorError();
        void onDebugOutput(String output);
    }

    private final NativeGbaEmulator emulator;
    private final Listener listener;
    private final Bitmap bitmap = Bitmap.createBitmap(NativeGbaEmulator.WIDTH, NativeGbaEmulator.HEIGHT, Bitmap.Config.ARGB_8888);
    private final int[] pixels = new int[NativeGbaEmulator.WIDTH * NativeGbaEmulator.HEIGHT];
    private final short[] audio = new short[2048];
    private final Paint paint = new Paint();
    private final Paint border = new Paint();
    private final Rect destination = new Rect();
    private final Handler uiHandler = new Handler();
    private HandlerThread emulationThread;
    private Handler emulationHandler;
    private AudioTrack audioTrack;
    private volatile boolean running;
    private volatile boolean paused;
    private volatile int pressedKeys;
    private int audioSamples;

    GbaEmulatorView(Context context, NativeGbaEmulator emulator, Listener listener) {
        super(context);
        this.emulator = emulator;
        this.listener = listener;
        paint.setFilterBitmap(false);
        border.setColor(Color.rgb(255, 190, 74));
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2f);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(Color.BLACK);
    }

    void setButton(int key, boolean down) {
        pressedKeys = down ? (pressedKeys | key) : (pressedKeys & ~key);
    }

    void setPaused(boolean value) { paused = value; }
    boolean isPaused() { return paused; }

    void stepFrame() {
        if (!running || !paused || emulationHandler == null) return;
        emulationHandler.post(() -> runEmulationFrame(false));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        startAudio();
        emulationThread = new HandlerThread("gba-mgba-core");
        emulationThread.start();
        emulationHandler = new Handler(emulationThread.getLooper());
        running = true;
        scheduleFrame(0);
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        if (emulationHandler != null) {
            emulationHandler.removeCallbacksAndMessages(null);
            emulationHandler.post(() -> {
                emulator.close();
                emulationThread.quitSafely();
            });
        } else {
            emulator.close();
        }
        if (audioTrack != null) {
            try { audioTrack.pause(); audioTrack.flush(); audioTrack.release(); }
            catch (IllegalStateException ignored) { }
            audioTrack = null;
        }
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width == 0) width = NativeGbaEmulator.WIDTH;
        int height = Math.round(width * (NativeGbaEmulator.HEIGHT / (float) NativeGbaEmulator.WIDTH));
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        destination.set(1, 1, Math.max(1, getWidth() - 1), Math.max(1, getHeight() - 1));
        canvas.drawBitmap(bitmap, null, destination, paint);
        canvas.drawRect(destination, border);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        int key = hardwareKey(keyCode);
        if (key != 0) { setButton(key, true); return true; }
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        int key = hardwareKey(keyCode);
        if (key != 0) { setButton(key, false); return true; }
        return super.onKeyUp(keyCode, event);
    }

    private void startAudio() {
        int sampleRate = Math.max(8000, emulator.getAudioRate());
        int minimum = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) return;
        try {
            audioTrack = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minimum, sampleRate / 5 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            audioTrack.play();
        } catch (IllegalStateException | IllegalArgumentException audioUnavailable) {
            audioTrack = null;
        }
    }

    private void scheduleFrame(long delayMillis) {
        if (emulationHandler == null || !running) return;
        emulationHandler.postDelayed(() -> {
            if (!running) return;
            if (paused) scheduleFrame(20);
            else runEmulationFrame(true);
        }, delayMillis);
    }

    private void runEmulationFrame(boolean continueRunning) {
        if (!running) return;
        emulator.setKeys(pressedKeys);
        if (!emulator.step(pixels)) {
            running = false;
            uiHandler.post(listener::onEmulatorError);
            return;
        }
        audioSamples = emulator.pullAudio(audio);
        String debugOutput = emulator.pullDebugLog();
        int samples = audioSamples;
        uiHandler.post(() -> {
            if (!running) return;
            bitmap.setPixels(pixels, 0, NativeGbaEmulator.WIDTH, 0, 0,
                    NativeGbaEmulator.WIDTH, NativeGbaEmulator.HEIGHT);
            if (audioTrack != null && samples > 0) {
                audioTrack.write(audio, 0, samples, AudioTrack.WRITE_NON_BLOCKING);
            }
            if (debugOutput != null && !debugOutput.isEmpty()) listener.onDebugOutput(debugOutput);
            invalidate();
            if (continueRunning && running && !paused) scheduleFrame(0);
        });
    }

    private static int hardwareKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return NativeGbaEmulator.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return NativeGbaEmulator.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return NativeGbaEmulator.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return NativeGbaEmulator.RIGHT;
            case KeyEvent.KEYCODE_X: return NativeGbaEmulator.A;
            case KeyEvent.KEYCODE_Z: return NativeGbaEmulator.B;
            case KeyEvent.KEYCODE_ENTER: return NativeGbaEmulator.START;
            case KeyEvent.KEYCODE_BACK: return NativeGbaEmulator.SELECT;
            default: return 0;
        }
    }
}
