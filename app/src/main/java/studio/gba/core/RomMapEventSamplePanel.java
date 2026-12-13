package studio.gba.core;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Static inspector for an authored fixture, shown inside the existing editor. */
public final class RomMapEventSamplePanel extends LinearLayout {
    private final RomMapEventInspector model = RomMapEventInspector.sample();
    private final TextView selection, unresolved;
    private final Button showUnresolved;

    public RomMapEventSamplePanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        TextView intro = new TextView(context);
        intro.setText("Solo lectura. Toca una casilla para ver sus eventos.\nNúmero: eventos   ?: terreno sin definir");
        addView(intro);
        for (int y = 0; y < model.height; y++) {
            LinearLayout row = new LinearLayout(context);
            for (int x = 0; x < model.width; x++) {
                int cx = x, cy = y;
                Button tile = new Button(context);
                tile.setText(model.marker(x, y));
                tile.setContentDescription(model.cellLabel(x, y));
                tile.setMinWidth(0);
                tile.setMinimumWidth(0);
                tile.setPadding(0, 0, 0, 0);
                tile.setOnClickListener(v -> inspect(cx, cy));
                row.addView(tile, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            }
            addView(row);
        }
        selection = new TextView(context);
        selection.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        selection.setText("Ninguna casilla seleccionada.");
        addView(selection);
        showUnresolved = new Button(context);
        showUnresolved.setText("Ubicaciones sin confirmar (" + model.unresolvedCount() + ")");
        showUnresolved.setOnClickListener(v -> toggleUnresolved());
        addView(showUnresolved);
        unresolved = new TextView(context);
        unresolved.setVisibility(View.GONE);
        unresolved.setText(bullets(model.unresolved()));
        addView(unresolved);
    }

    private void inspect(int x, int y) {
        List<String> details = model.details(x, y);
        selection.setText(model.cellLabel(x, y) + (details.isEmpty() ? "" : "\n" + bullets(details)));
    }

    private void toggleUnresolved() {
        boolean expand = unresolved.getVisibility() != View.VISIBLE;
        unresolved.setVisibility(expand ? View.VISIBLE : View.GONE);
        showUnresolved.setText(expand ? "Ocultar ubicaciones sin confirmar"
                : "Ubicaciones sin confirmar (" + model.unresolvedCount() + ")");
    }

    private static String bullets(List<String> rows) {
        return rows.isEmpty() ? "" : "• " + String.join("\n• ", rows);
    }
}
