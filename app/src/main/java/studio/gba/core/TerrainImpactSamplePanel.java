package studio.gba.core;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.function.Consumer;

/** Authored terrain lab. Export is optional and never takes a cartridge. */
public final class TerrainImpactSamplePanel extends LinearLayout {
    private final TerrainImpactSample sample=new TerrainImpactSample();
    private final TextView map, feedback;
    private final Button simulate, undo, export;
    public interface Bundle {byte[] build()throws IOException;}

    public TerrainImpactSamplePanel(Context context,Consumer<Bundle> onExport){
        super(context);
        setOrientation(VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        setPadding(pad,pad,pad,pad);
        var intro=new TextView(context);
        intro.setText("Prueba cambios de terreno. Puedes exportar la base de muestra y su BPS, sin abrir una ROM.");
        addView(intro);

        map=new TextView(context);
        map.setTypeface(Typeface.MONOSPACE);
        map.setTextSize(18);
        addView(map);
        var legend=new TextView(context);
        legend.setText("E Entrada   S Salida   + Acceso protegido\n◆ Selección   × Bloqueo simulado   ! Casilla aislada");
        addView(legend);

        feedback=new TextView(context);
        addView(feedback);
        var row=new LinearLayout(context);
        var top=button("Cruce superior",()->{sample.choose(TerrainImpactSample.Target.UPPER_CROSSING);refresh();});
        var bottom=button("Cruce inferior",()->{sample.choose(TerrainImpactSample.Target.LOWER_CROSSING);refresh();});
        row.addView(top,new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        row.addView(bottom,new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        addView(row);
        var exits=new LinearLayout(context);
        exits.addView(button("Salida",()->{sample.choose(TerrainImpactSample.Target.EXIT);refresh();}),
                new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        exits.addView(button("Acceso a salida",()->{sample.choose(TerrainImpactSample.Target.EXIT_APPROACH);refresh();}),
                new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        addView(exits);
        simulate=button("Simular bloqueo",()->{sample.simulateBlock();refresh();});
        addView(simulate);
        var examples=new LinearLayout(context);
        examples.addView(button("Bloquear franja",()->{
            var result=sample.simulateLowerStrip();
            refresh(batchResult(result));
        }),new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        examples.addView(button("Bloquear ambos cruces",()->{
            var result=sample.simulateCrossingPair();
            refresh(batchResult(result));
        }),new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        addView(examples);
        undo=button("Deshacer simulación",()->{sample.undo();refresh();});
        addView(undo);
        addView(button("Quitar selección",()->{sample.clear();refresh();}));
        export=button("Exportar muestra (.zip)",()->{
            try{
                var snapshot=sample.prepareAuthoredBps();
                onExport.accept(snapshot::bundle);
            }catch(IOException problem){
                refresh("No hay cambios de muestra para exportar.");
            }
        });
        addView(export);
        refresh();
    }

    private Button button(String label,Runnable action){
        var button=new Button(getContext());
        button.setText(label);
        button.setOnClickListener(v->action.run());
        return button;
    }

    static String batchResult(BedroomCollisionDraft.Feedback result){
        return result.kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED
                ? "Dos casillas bloqueadas. Puedes deshacerlas juntas."
                : "No se cambió ninguna casilla. "+result.message;
    }

    private void refresh(){
        refresh(sample.describe());
    }

    private void refresh(String details){
        map.setText(sample.render());
        map.setContentDescription("Mapa de muestra. "+details);
        feedback.setText(details);
        simulate.setEnabled(sample.canSimulate());
        undo.setEnabled(sample.hasSimulation());
        export.setEnabled(sample.hasSimulation());
    }
}
