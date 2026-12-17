package studio.gba.core;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.util.List;
import studio.gba.app.PixelCanvasView;

/** Offscreen Android canvas proof on authored cells; no cartridge, SAF, or project files. */
public final class RomMapCanvasLab {
    private RomMapCanvasLab() {}

    public static void run(Instrumentation lab) {
        lab.runOnMainSync(() -> {
            var context = lab.getTargetContext();
            var view = new PixelCanvasView(context);
            var map = new RomMapView("Cuatro casillas", 2, 2,
                    new RomMapView.Metadata(1, 0, 0, 0, 0, 0, 0, false),
                    List.of(new RomMapView.Cell(0, 0, 1), new RomMapView.Cell(1, 0, 2),
                            new RomMapView.Cell(0, 1, 3), new RomMapView.Cell(1, 1, 4)), List.of());
            int[] selected = {0};
            PixelCanvasView.CellSelection selection = cell -> {
                check(cell == map.cell(0, 0), "exact cell");
                selected[0]++;
            };
            view.setRomMap(map, null, selection);
            view.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, 480, 320);
            var before = pixels(view);
            var idle = view.getContentDescription().toString();
            view.setRomAreaPreview(TileRectangle.inside(2, 2, 0, 0, 1, 1));
            check(view.outlineRomCell(0, 0), "outline accepted");
            var marked = pixels(view);
            check(!before.sameAs(marked), "outline is visible");
            check(!idle.contentEquals(view.getContentDescription()), "focus described");
            check(selected[0] == 0, "report is not a user tap");
            view.setRomAreaPreview(null);
            view.clearRomCellOutline();
            var cleared = pixels(view);
            check(before.sameAs(cleared) && idle.contentEquals(view.getContentDescription()), "clearing restores the view");
            long start = SystemClock.uptimeMillis();
            send(view, start, MotionEvent.ACTION_DOWN, 16, 16);
            send(view, start, MotionEvent.ACTION_MOVE, 120, 16);
            send(view, start, MotionEvent.ACTION_MOVE, 16, 16);
            send(view, start, MotionEvent.ACTION_UP, 16, 16);
            send(view, start, MotionEvent.ACTION_DOWN, 16, 16);
            var batched = MotionEvent.obtain(start, start+1, MotionEvent.ACTION_MOVE, 120, 16, 0);
            batched.addBatch(start+2, 16, 16, 1, 1, 0);
            view.onTouchEvent(batched);
            batched.recycle();
            send(view, start, MotionEvent.ACTION_UP, 16, 16);
            send(view, start, MotionEvent.ACTION_DOWN, 16, 16);
            send(view, start, MotionEvent.ACTION_CANCEL, 16, 16);
            send(view, start, MotionEvent.ACTION_UP, 16, 16);
            send(view, start, MotionEvent.ACTION_DOWN, 16, 16);
            view.setRomMap(map, null, selection);
            send(view, start, MotionEvent.ACTION_UP, 16, 16);
            check(selected[0] == 0, "invalid gestures do not select");
            send(view, start, MotionEvent.ACTION_DOWN, 16, 16);
            send(view, start, MotionEvent.ACTION_UP, 16, 16);
            check(selected[0] == 1 && map.cell(0, 0).raw == 1, "one tap; unchanged data");
            before.recycle();
            marked.recycle();
            cleared.recycle();
        });
    }

    private static Bitmap pixels(PixelCanvasView view) {
        Bitmap target = Bitmap.createBitmap(480, 320, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(target));
        return target;
    }

    private static void send(PixelCanvasView view, long start, int action, float x, float y) {
        var event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0);
        view.onTouchEvent(event);
        event.recycle();
    }

    private static void check(boolean value, String stage) {
        if (!value) throw new AssertionError(stage);
    }
}
