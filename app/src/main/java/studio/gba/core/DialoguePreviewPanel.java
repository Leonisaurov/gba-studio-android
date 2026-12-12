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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Fixture-only panel for integration in the existing editor; no cartridge or saved project is accepted. */
public final class DialoguePreviewPanel extends LinearLayout {
    private final DialoguePreviewSample sample=new DialoguePreviewSample();
    private final EditText proposal;
    private final TextView description;
    private final Button confirm;
    private final File cache;

    public DialoguePreviewPanel(Context context){
        super(context);
        cache=context.getCacheDir();
        setOrientation(VERTICAL);
        var title=new TextView(context);
        title.setText("Vista previa de diálogo · Muestra");
        addView(title);
        proposal=new EditText(context);
        proposal.setSingleLine();
        proposal.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        proposal.setHint("Nuevo texto");
        addView(proposal);
        var preview=new Button(context);
        preview.setText("Ver cambios");
        preview.setOnClickListener(v->preview());
        addView(preview);
        description=new TextView(context);
        description.setText("Cambiarás solo las cuatro letras de la muestra.");
        addView(description);
        confirm=new Button(context);
        confirm.setText("Confirmar muestra");
        confirm.setEnabled(false);
        confirm.setOnClickListener(v->confirm());
        addView(confirm);
        var cancel=new Button(context);
        cancel.setText("Cancelar vista previa");
        cancel.setOnClickListener(v->invalidatePreview("Vista previa cancelada."));
        addView(cancel);
        proposal.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                invalidatePreview("Revisa los cambios antes de confirmar.");
            }
            public void afterTextChanged(Editable s){}
        });
    }

    @Override protected void onDetachedFromWindow(){
        invalidatePreview("Revisa los cambios antes de confirmar.");
        super.onDetachedFromWindow();
    }

    private void invalidatePreview(String status){
        sample.cancel();
        confirm.setEnabled(false);
        description.setText(status);
    }

    private void preview(){
        try{
            var view=withSample(file->sample.preview(file,proposal.getText().toString()));
            description.setText("Antes: "+view.left+"["+view.original+"]"+view.right
                    +"\nDespués: "+view.left+"["+view.proposed+"]"+view.right
                    +(view.trailingPadding==0?"":"\nRelleno: "+view.trailingPadding+" espacios"));
            confirm.setEnabled(true);
        }catch(IOException e){invalidatePreview(e.getMessage());}
    }

    private void confirm(){
        try{
            withSample(file->{sample.confirm(file,proposal.getText().toString());return null;});
            invalidatePreview("Muestra verificada. No se modificó ningún archivo de juego.");
        }catch(IOException e){invalidatePreview(e.getMessage());}
    }

    private interface Operation<T>{T run(RandomAccessFile file)throws IOException;}

    private <T> T withSample(Operation<T> operation)throws IOException{
        File temp=File.createTempFile("dialogue-sample",".bin",cache);
        try{
            try(var out=new FileOutputStream(temp)){out.write(DialoguePreviewSample.fixture());}
            try(var file=new RandomAccessFile(temp,"r")){return operation.run(file);}
        }finally{
            if(!temp.delete())throw new IOException("No se pudo limpiar la muestra temporal.");
        }
    }
}
