package studio.gba.core;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.function.Consumer;

/** Authored terrain lab. Export is optional and never takes a cartridge. */
public final class TerrainImpactSamplePanel extends LinearLayout {
    private final TerrainImpactSample sample=new TerrainImpactSample();
    private final TextView feedback;
    private final Button[][] map;
    private final Button simulate, restore, paint, undo, export, rectangle;
    private boolean pickingRectangle;
    private int cornerX=-1,cornerY=-1;
    public interface Bundle {byte[] build()throws IOException;}

    public TerrainImpactSamplePanel(Context context,Consumer<Bundle> onExport){
        super(context);
        setOrientation(VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        setPadding(pad,pad,pad,pad);
        var intro=new TextView(context);
        intro.setText("Toca casillas para marcarlas y simula el bloqueo en conjunto. La muestra no abre una ROM.");
        addView(intro);

        map=new Button[sample.height()][sample.width()];
        for(int y=0;y<map.length;y++){
            var tiles=new LinearLayout(context);
            for(int x=0;x<map[y].length;x++){
                final int column=x, row=y;
                var tile=button("·",()->selectCell(column,row));
                tile.setTypeface(Typeface.MONOSPACE);
                tile.setTextSize(16);
                tile.setMinWidth(0);
                tile.setMinimumWidth(0);
                tile.setPadding(0,0,0,0);
                tile.setMinHeight(Math.round(44*getResources().getDisplayMetrics().density));
                tiles.addView(tile,new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
                map[y][x]=tile;
            }
            addView(tiles);
        }
        var legend=new TextView(context);
        legend.setText("E Entrada   S Salida   + Acceso protegido\n◆ Selección   ◈ Bloqueada seleccionada   × Bloqueo   ▧ Piedra   ♧ Pasto   ░ Arena   ! Aislada");
        addView(legend);

        feedback=new TextView(context);
        addView(feedback);
        rectangle=button("Seleccionar rectángulo",()->{
            if(pickingRectangle)cancelRectangle();
            else pickingRectangle=true;
            refresh();
        });
        addView(rectangle);
        var row=new LinearLayout(context);
        var top=button("Cruce superior",()->{cancelRectangle();sample.choose(TerrainImpactSample.Target.UPPER_CROSSING);refresh();});
        var bottom=button("Cruce inferior",()->{cancelRectangle();sample.choose(TerrainImpactSample.Target.LOWER_CROSSING);refresh();});
        row.addView(top,new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        row.addView(bottom,new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        addView(row);
        var exits=new LinearLayout(context);
        exits.addView(button("Salida",()->{cancelRectangle();sample.choose(TerrainImpactSample.Target.EXIT);refresh();}),
                new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        exits.addView(button("Acceso a salida",()->{cancelRectangle();sample.choose(TerrainImpactSample.Target.EXIT_APPROACH);refresh();}),
                new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        addView(exits);
        simulate=button("Simular bloqueo",()->{sample.simulateBlock();refresh();});
        addView(simulate);
        restore=button("Restaurar selección",()->{
            if(sample.restore())refresh("Se restauró el paso. Puedes deshacer este cambio.");
        });
        addView(restore);
        var groundLabel=new TextView(context);
        groundLabel.setText("Aspecto del suelo");
        addView(groundLabel);
        var palette=new Spinner(context);
        palette.setId(android.view.View.generateViewId());
        groundLabel.setLabelFor(palette.getId());
        var materials=TerrainImpactSample.Ground.values();
        var materialNames=new java.util.ArrayList<String>(materials.length);
        for(var material:materials)materialNames.add(material.label);
        var choices=new ArrayAdapter<String>(context,android.R.layout.simple_spinner_item,materialNames);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        palette.setAdapter(choices);
        addView(palette);
        paint=button("Aplicar aspecto",()->{
            if(sample.paint())refresh("Cambió el aspecto. Las rutas siguen iguales.");
        });
        addView(paint);
        var examples=new LinearLayout(context);
        examples.addView(button("Bloquear franja",()->{
            cancelRectangle();
            if(sample.markedCount()>0)sample.clear();
            var result=sample.simulateLowerStrip();
            refresh(batchResult(result));
        }),new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        examples.addView(button("Bloquear ambos cruces",()->{
            cancelRectangle();
            if(sample.markedCount()>0)sample.clear();
            var result=sample.simulateCrossingPair();
            refresh(batchResult(result));
        }),new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
        addView(examples);
        undo=button("Deshacer simulación",()->{sample.undo();refresh();});
        addView(undo);
        addView(button("Quitar selección",()->{cancelRectangle();sample.clear();refresh();}));
        export=button("Exportar muestra (.zip)",()->{
            try{
                var snapshot=sample.prepareAuthoredBps();
                onExport.accept(snapshot::bundle);
            }catch(IOException problem){
                refresh("No hay cambios de muestra para exportar.");
            }
        });
        addView(export);
        palette.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> parent,android.view.View view,int i,long id){
                if(i>=0&&i<materials.length){sample.chooseGround(materials[i]);refresh();}
            }
            @Override public void onNothingSelected(AdapterView<?> parent){}
        });
        refresh();
    }

    private void cancelRectangle(){
        pickingRectangle=false;cornerX=cornerY=-1;
    }
    private void selectCell(int x,int y){
        if(!pickingRectangle){sample.toggle(x,y);refresh();return;}
        if(cornerX<0){cornerX=x;cornerY=y;refresh();return;}
        sample.markRectangle(cornerX,cornerY,x,y);
        cancelRectangle();
        refresh();
    }

    private Button button(String label,Runnable action){
        var button=new Button(getContext());
        button.setText(label);
        button.setOnClickListener(v->action.run());
        return button;
    }

    private static String cellLabel(String glyph){
        switch(glyph){
            case "◆":return "seleccionada";
            case "×":return "bloqueo simulado";
            case "◈":return "bloqueo simulado seleccionado para restaurar";
            case "!":return "quedaría aislada";
            case "▧":return "piedra";
            case "♧":return "pasto";
            case "░":return "arena";
            case "■":return "pared";
            case "S":return "salida";
            case "+":return "acceso protegido";
            case "E":return "entrada";
            default:return "suelo";
        }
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
        String[] rows=sample.render().split("\n");
        for(int y=0;y<map.length;y++){
            for(int x=0;x<map[y].length;x++){
                String glyph=rows[y].substring(2*x,2*x+1);
                Button tile=map[y][x];
                boolean corner=pickingRectangle&&x==cornerX&&y==cornerY;
                tile.setText(corner?"◩":glyph);
                tile.setSelected(corner||glyph.equals("◆")||glyph.equals("◈"));
                tile.setContentDescription("Casilla "+(x+1)+", "+(y+1)+": "+(corner?"primera esquina":cellLabel(glyph)));
            }
        }
        int count=sample.markedCount();
        rectangle.setText(pickingRectangle?"Cancelar rectángulo":"Seleccionar rectángulo");
        feedback.setText(pickingRectangle?(cornerX<0?"Toca la primera esquina.":"Toca la esquina opuesta."):
                count==0?details:count+" seleccionadas. "+details);
        simulate.setText(count>1?"Simular bloqueo de selección":"Simular bloqueo");
        simulate.setEnabled(!pickingRectangle&&sample.canSimulate());
        restore.setEnabled(!pickingRectangle&&sample.canRestore());
        paint.setEnabled(!pickingRectangle&&sample.canPaint());
        undo.setEnabled(!pickingRectangle&&sample.canUndo());
        export.setEnabled(!pickingRectangle&&sample.hasSimulation());
    }
}
