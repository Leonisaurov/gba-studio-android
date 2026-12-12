package studio.gba.core;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Fixture-only panel for the existing editor. Does not accept a cartridge or modify a saved project. */
public final class DialoguePreviewPanel extends LinearLayout {
    private final EditText proposal;
    private final TextView description, readiness;
    private final Button choose, review, confirm, undo, export;
    private final SaveSample onSave;
    private final File cache;
    private File fixture;
    private DialogueDraftPanelAdapter session;
    private int selection;

    @FunctionalInterface public interface SaveSample {void request(byte[] checkedPatch);}

    public DialoguePreviewPanel(Context context,SaveSample onSave){
        super(context);
        cache=context.getCacheDir();
        this.onSave=onSave;
        setOrientation(VERTICAL);
        var title=new TextView(context);
        title.setText("Borrador de diálogos · Muestra");
        addView(title);
        choose=button(selected().label,this::chooseNext);
        proposal=new EditText(context);
        proposal.setSingleLine();
        proposal.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        proposal.setHint("Nuevo texto");
        addView(proposal);
        review=button("Ver cambios",this::review);
        description=new TextView(context);
        addView(description);
        confirm=button("Confirmar cambio",this::confirm);
        undo=button("Deshacer último",this::undo);
        button("Cancelar borrador",this::cancel);
        export=button("Guardar BPS de muestra",this::export);
        readiness=new TextView(context);
        addView(readiness);
        proposal.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){discardPreview();}
            public void afterTextChanged(Editable s){}
        });
        refresh("Primero revisa el cambio.");
    }

    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        openSample();
    }

    @Override protected void onDetachedFromWindow(){
        cleanup();
        refresh("");
        super.onDetachedFromWindow();
    }

    private Button button(String label,Runnable action){
        var button=new Button(getContext());
        button.setText(label);
        button.setOnClickListener(v->action.run());
        addView(button);
        return button;
    }

    private DialogueDraftPanelAdapter.Literal selected(){
        return DialogueDraftPanelAdapter.Literal.values()[selection];
    }

    private void chooseNext(){
        selection=(selection+1)%DialogueDraftPanelAdapter.Literal.values().length;
        choose.setText(selected().label);
        discardPreview();
    }

    private void refresh(String notice){
        description.setText(notice);
        choose.setEnabled(session!=null);
        review.setEnabled(session!=null);
        confirm.setEnabled(session!=null&&session.canConfirm());
        undo.setEnabled(session!=null&&session.canUndo());
        export.setEnabled(session!=null&&session.canExport());
        readiness.setText(session!=null&&session.canExport()
                ?"Cambios confirmados: listos para un BPS de muestra."
                :"Sin borrador listo para exportar.");
    }

    private void openSample(){
        cleanup();
        try{
            fixture=File.createTempFile("dialogue-sample",".bin",cache);
            Files.write(fixture.toPath(),DialogueDraft.authored());
            session=new DialogueDraftPanelAdapter(fixture.toPath());
            refresh("Primero revisa el cambio.");
        }catch(IOException e){
            cleanup();
            refresh("No se pudo abrir la muestra.");
        }
    }

    private void cleanup(){
        if(session!=null)session.cancel();
        session=null;
        if(fixture!=null)fixture.delete();
        fixture=null;
    }

    private void discardPreview(){
        try{if(session!=null)session.discard();refresh("Primero revisa el cambio.");}
        catch(IOException e){refresh(e.getMessage());}
    }

    private void review(){
        try{
            var view=session.preview(selected(),proposal.getText().toString());
            refresh("Antes: "+view.left+"["+view.original+"]"+view.right
                    +"\nDespués: "+view.left+"["+view.proposed+"]"+view.right
                    +(view.trailingPadding==0?"":"\nRelleno: "+view.trailingPadding+" espacios"));
        }catch(IOException e){refresh(e.getMessage());}
    }

    private void confirm(){
        try{session.confirm(selected(),proposal.getText().toString());refresh("Cambio añadido al borrador.");}
        catch(IOException e){refresh(e.getMessage());}
    }

    private void undo(){
        try{session.undo();refresh("Se deshizo el último cambio.");}
        catch(IOException e){refresh(e.getMessage());}
    }

    private void export(){
        if(session==null||!session.canExport())return;
        try{
            byte[] patch=session.stageExport(cache.toPath());
            refresh("Parche de muestra listo. Elige dónde guardarlo.");
            onSave.request(patch);
        }catch(IOException e){refresh("No se creó el parche: "+e.getMessage());}
    }

    private void cancel(){
        openSample();
        if(session!=null)refresh("Borrador cancelado. No se modificó ningún archivo de juego.");
    }
}
