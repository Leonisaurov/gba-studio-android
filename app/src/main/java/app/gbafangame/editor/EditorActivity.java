package app.gbafangame.editor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import studio.gba.core.GbaCodeInspector;
import studio.gba.core.BedroomCollisionDraft;
import studio.gba.core.BedroomMetatileDraft;
import studio.gba.core.FireRedMapReader;
import studio.gba.core.FireRedMapCatalog;
import studio.gba.core.RomMapView;
import studio.gba.app.PixelCanvasView;
import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class EditorActivity extends Activity {
    private static final int OPEN=10, SAVE=11;
    private static final long ROM_LIMIT=32L*1024*1024;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private File original, pendingPatch;
    private String pendingPatchName;
    private Uri selectedRom;
    private List<FangameEditor.Species> species=Collections.emptyList();
    private TextView status;
    private Spinner chooser;
    private EditText name;
    private Button open, export, code, mapButton, mapCatalog;
    private boolean busy;
    private volatile boolean closed;

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size){
        TextView v=new TextView(this); v.setText(value); v.setTextSize(size);
        v.setTextColor(Color.rgb(250,242,224)); return v;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20),dp(20),dp(20),dp(24));
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        scroll.addView(panel);
        if(Build.VERSION.SDK_INT>=30){
            scroll.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets bars=insets.getInsets(
                    WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return insets;
            });
            scroll.requestApplyInsets();
        }else scroll.setFitsSystemWindows(true);
        setContentView(scroll);
        Button back=new Button(this); back.setText("‹  GBA Studio");
        back.setOnClickListener(v->finish()); panel.addView(back);
        panel.addView(text("Editar una ROM",28));
        panel.addView(text("Edita tu copia y guarda solo el parche.",16));
        open=new Button(this); open.setText("Abrir ROM"); panel.addView(open);
        status=text("Selecciona un archivo .gba",15);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); panel.addView(status);
        chooser=new Spinner(this); chooser.setContentDescription("Especie a editar"); panel.addView(chooser);
        name=new EditText(this); name.setSingleLine(true); name.setHint("Nuevo nombre");
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(10)}); panel.addView(name);
        export=new Button(this); export.setText("Exportar parche BPS"); panel.addView(export);
        code=new Button(this); code.setText("Ver código ARM/Thumb"); panel.addView(code);
        code.setOnClickListener(v->showCode());
        mapButton=new Button(this); mapButton.setText("Vista previa del mapa"); panel.addView(mapButton);
        mapButton.setOnClickListener(v->showRomMap());
        mapCatalog=new Button(this); mapCatalog.setText("Explorar mapas"); panel.addView(mapCatalog);
        mapCatalog.setOnClickListener(v->showMapCatalog());
        open.setOnClickListener(v->select(Intent.ACTION_OPEN_DOCUMENT,OPEN));
        export.setOnClickListener(v->makePatch());
        controls(false);
        if(state==null)select(Intent.ACTION_OPEN_DOCUMENT,OPEN);
    }
    private void controls(boolean running){
        busy=running; boolean ready=!species.isEmpty();
        open.setEnabled(!running); chooser.setEnabled(ready&&!running);
        name.setEnabled(ready&&!running); export.setEnabled(ready&&!running);
        code.setEnabled(original!=null&&!running);
        mapButton.setEnabled(ready&&!running);
        mapButton.setVisibility(ready?View.VISIBLE:View.GONE);
        mapCatalog.setEnabled(ready&&!running);
        mapCatalog.setVisibility(ready?View.VISIBLE:View.GONE);
        code.setVisibility(original!=null?View.VISIBLE:View.GONE);
        chooser.setVisibility(ready?View.VISIBLE:View.GONE);
        name.setVisibility(ready?View.VISIBLE:View.GONE);
        export.setVisibility(ready?View.VISIBLE:View.GONE);
    }
    private void select(String action,int request){
        Intent intent=new Intent(action).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE);
        if(request==OPEN) intent.setType("*/*");
        else intent.putExtra(Intent.EXTRA_TITLE,pendingPatchName);
        try{startActivityForResult(intent,request);}
        catch(android.content.ActivityNotFoundException unavailable){
            drop(pendingPatch); pendingPatch=null; controls(false); status.setText("No hay un selector de archivos disponible.");
        }
    }
    @Override public void onActivityResult(int request,int outcome,Intent data){
        super.onActivityResult(request,outcome,data);
        Uri uri=data==null?null:data.getData();
        if(request==OPEN && outcome==RESULT_OK && uri!=null && !busy){openRom(uri);return;}
        if(request!=SAVE || pendingPatch==null)return;
        File file=pendingPatch; pendingPatch=null;
        if(outcome!=RESULT_OK || uri==null){drop(file);controls(false);return;}
        if(sameDocument(selectedRom,uri)){
            drop(file);controls(false);status.setText("El destino no puede ser la ROM original.");return;
        }
        status.setText("Guardando el parche…");
        worker.execute(()->{
            String message;
            try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException("el destino no está disponible");
                copy(in,out,ROM_LIMIT+4096L);
                message="Parche guardado. No se cambió tu ROM.";
            }catch(IOException|SecurityException problem){message=error("No se guardó el parche",problem);}
            finally{drop(file);}
            final String result=message;
            runOnUiThread(()->{if(!closed){controls(false);status.setText(result);}});
        });
    }
    private void openRom(Uri uri){
        drop(original); original=null; selectedRom=null; species=Collections.emptyList(); name.setText("");
        controls(true);status.setText("Leyendo la ROM…");
        worker.execute(()->{
            File local=null;
            try{
                local=File.createTempFile("base-",".gba",getCacheDir());
                try(InputStream in=getContentResolver().openInputStream(uri); OutputStream out=new FileOutputStream(local)){
                    if(in==null)throw new IOException("no se pudo abrir el archivo");
                    copy(in,out,ROM_LIMIT);
                }
                FangameEditor.Inspection meta=FangameEditor.inspect(local);
                final boolean readable=meta.supported||FangameEditor.validGbaHeader(local);
                final File staged=local; local=null;
                runOnUiThread(()->{
                    if(closed){drop(staged);return;}
                    if(readable){original=staged;selectedRom=uri;species=meta.species;}
                    else drop(staged);
                    ArrayList<String> rows=new ArrayList<>();
                    for(FangameEditor.Species entry:species)rows.add(entry.name+"  ·  "+entry.id);
                    ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,rows);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);chooser.setAdapter(adapter);
                    status.setText(meta.supported?meta.title+" · "+meta.gameCode+" · Rev. "+meta.revision:
                        meta.title+" · "+meta.reason);
                    controls(false);
                });
            }catch(IOException|SecurityException problem){
                String message=error("No se abrió la ROM",problem);
                runOnUiThread(()->{if(!closed){status.setText(message);controls(false);}});
            }finally{drop(local);}
        });
    }
    private void showMapCatalog() {
        File base=original;
        if(base==null||busy)return;
        controls(true);
        worker.execute(()->{
            try {
                List<FireRedMapCatalog.Entry> all=FireRedMapCatalog.index(base);
                runOnUiThread(()->{
                    if(closed||base!=original)return;
                    controls(false);
                    java.util.LinkedHashMap<Integer,List<FireRedMapCatalog.Entry>> byGroup=new java.util.LinkedHashMap<>();
                    for(FireRedMapCatalog.Entry e:all)
                        byGroup.computeIfAbsent(e.group,key->new ArrayList<>()).add(e);
                    List<Integer> groups=new ArrayList<>(byGroup.keySet());
                    CharSequence[] rows=new CharSequence[groups.size()];
                    for(int i=0;i<groups.size();i++){
                        int g=groups.get(i); rows[i]="Grupo "+g+" · "+byGroup.get(g).size()+" mapas";
                    }
                    new AlertDialog.Builder(this).setTitle(all.size()+" mapas · Rojo Fuego")
                        .setItems(rows,(d,i)->{
                            if(closed||busy||base!=original)return;
                            List<FireRedMapCatalog.Entry> maps=byGroup.get(groups.get(i));
                            CharSequence[] labels=new CharSequence[maps.size()];
                            for(int j=0;j<maps.size();j++)labels[j]=maps.get(j).label();
                            new AlertDialog.Builder(this).setTitle(rows[i]).setItems(labels,(dialog,j)->{
                                if(closed||busy||base!=original)return;
                                FireRedMapCatalog.Entry e=maps.get(j);
                                if(e.group==4&&e.map==1)showRomMap();
                                else showMapStructure(base,e);
                            }).setNegativeButton("Cerrar",null).show();
                        }).setNegativeButton("Cerrar",null).show();
                });
            } catch (IOException problem) {
                mapCatalogError(base,problem);
            }
        });
    }

    private void showMapStructure(File base,FireRedMapCatalog.Entry chosen) {
        if(base!=original||busy)return;
        controls(true);
        worker.execute(()->{
            try {
                FireRedMapCatalog.MapView view=FireRedMapCatalog.open(base,chosen.group,chosen.map);
                runOnUiThread(()->{
                    if(closed||base!=original)return;
                    controls(false);
                    LinearLayout body=new LinearLayout(this);
                    body.setOrientation(LinearLayout.VERTICAL);
                    body.setPadding(dp(12),dp(8),dp(12),dp(8));
                    FireRedMapCatalog.Entry e=view.entry;
                    body.addView(text("Solo lectura · disposición "+e.layoutId+" · "+e.links.size()+" conexiones",14));
                    TextView detail=text(e.objects+" objetos · "+e.warps+" accesos · "
                        +(e.coordinateEvents+e.backgroundEvents)+" eventos",13);
                    detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    body.addView(detail);
                    PixelCanvasView canvas=new PixelCanvasView(this);
                    canvas.setRomMap(view.structure,null,cell->detail.setText(
                        "Celda "+cell.x+", "+cell.y+" · Metatile "+cell.metatileId+
                        " · Altura "+cell.elevation+" · Colisión "+cell.collision));
                    body.addView(canvas,new LinearLayout.LayoutParams(-1,-2));
                    ScrollView area=new ScrollView(this);
                    area.addView(body);
                    new AlertDialog.Builder(this).setTitle(e.label()).setView(area)
                        .setPositiveButton("Cerrar",null).show();
                });
            } catch (IOException problem) {
                mapCatalogError(base,problem);
            }
        });
    }

    private void mapCatalogError(File base,IOException problem) {
        String message=error("No se abrió el mapa",problem);
        runOnUiThread(()->{
            if(closed||base!=original)return;
            controls(false); status.setText(message);
        });
    }

    private LinearLayout appearanceTile(String label,int[] pixels){
        LinearLayout item=new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.addView(text(label,14));
        ImageView square=new ImageView(this);
        Bitmap bitmap=Bitmap.createBitmap(pixels,16,16,Bitmap.Config.ARGB_8888);
        android.graphics.drawable.BitmapDrawable art=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
        art.setFilterBitmap(false);
        square.setImageDrawable(art);
        square.setScaleType(ImageView.ScaleType.FIT_XY);
        square.setContentDescription(label);
        item.addView(square,new LinearLayout.LayoutParams(dp(56),dp(56)));
        return item;
    }

    private static final int APPEARANCE_ID=0x5c;

    private static MetatilePreviewStrip appearanceStrip(FireRedMapReader.Preview preview,RomMapView map){
        if(preview.backgroundArgb==null||map.width!=12||map.height!=9)return null;
        BedroomMetatileDraft witness=new BedroomMetatileDraft(preview);
        if(!witness.choose(8,7,APPEARANCE_ID))return null;
        RomMapView.Cell source=map.cell(8,7);
        for(RomMapView.Cell donor:map.cells){
            if(!donor.defined||donor.metatileId!=APPEARANCE_ID||
                donor.collision!=source.collision||donor.elevation!=source.elevation)continue;
            MetatilePreviewStrip strip=MetatilePreviewStrip.from(preview.backgroundArgb,map.width,map.height,
                map.cellPixelSize,source.x,source.y,donor.x,donor.y);
            if(strip!=null)return strip;
        }
        return null;
    }

    private void showRomMap(){
        File base=original;
        if(base==null||busy)return;
        controls(true);
        worker.execute(()->{
            try {
                FireRedMapReader.Preview preview=FireRedMapReader.preview(base);
                FireRedMapReader.Inspection result=preview.structure;
                RomMapView decoded=result.map;
                Bitmap background=preview.backgroundArgb==null?null:Bitmap.createBitmap(
                        preview.backgroundArgb,decoded.width*decoded.cellPixelSize,
                        decoded.height*decoded.cellPixelSize,Bitmap.Config.ARGB_8888);
                MetatilePreviewStrip appearance=decoded==null?null:appearanceStrip(preview,decoded);
                runOnUiThread(()->{
                    if(closed)return;
                    controls(false);
                    if(!result.supported){
                        status.setText(result.reason);
                        return;
                    }
                    RomMapView map=result.map;
                    LinearLayout body=new LinearLayout(this);
                    body.setOrientation(LinearLayout.VERTICAL);
                    body.setPadding(dp(18),dp(6),dp(18),dp(10));
                    body.addView(text(map.width+" × "+map.height+(background==null
                        ?" · Vista de estructura"
                        :" · Fondo estático"),14));
                    TextView detail=text("■ Escalera   ● Evento · Toca una celda para inspeccionarla.",14);
                    detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    PixelCanvasView view=new PixelCanvasView(this);
                    Button block=new Button(this);
                    Button undo=new Button(this); undo.setText("Deshacer último");
                    Button decorate=new Button(this); decorate.setText("Cambiar aspecto");
                    LinearLayout comparison=new LinearLayout(this);
                    comparison.setVisibility(View.GONE);
                    if(appearance!=null){
                        comparison.addView(appearanceTile("Antes",appearance.before),new LinearLayout.LayoutParams(0,-2,1));
                        comparison.addView(appearanceTile("Después",appearance.after),new LinearLayout.LayoutParams(0,-2,1));
                    }else decorate.setVisibility(View.GONE);
                    final AlertDialog[] dialogRef={null};
                    BedroomCollisionDraft draft=new BedroomCollisionDraft(preview);
                    BedroomMetatileDraft visual=new BedroomMetatileDraft(preview);
                    Runnable refresh=()->{
                        RomMapView.Cell cell=draft.selected();
                        boolean visualPending=visual.pending()!=null;
                        boolean allowed=!visualPending&&draft.canBlock();
                        boolean canDecorate=appearance!=null&&cell!=null&&cell.x==8&&cell.y==7
                            &&!draft.hasEdits()&&!visualPending;
                        block.setText("Bloquear paso");
                        block.setEnabled(allowed);
                        decorate.setEnabled(canDecorate);
                        comparison.setVisibility(visualPending?View.VISIBLE:View.GONE);
                        undo.setEnabled(draft.hasEdits()||visualPending);
                        if(dialogRef[0]!=null)
                            dialogRef[0].getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(draft.hasEdits()||visualPending);
                        List<RomMapView.Cell> pending=draft.pending();
                        view.setRomCollisionPreview(pending);
                        String summary=visualPending
                            ?"Borrador visual en 8, 7 · Paso y altura sin cambios. Deshaz el cambio para editar el paso."
                            :"Bloqueos en borrador: "+pending.size()+"."+(appearance!=null&&!pending.isEmpty()
                                ?" Deshaz los bloqueos para editar el aspecto.":"");
                        if(cell==null){
                            detail.setText(draft.editingAvailable()
                                ?"■ Escalera   ● Evento · Toca el suelo para editar el paso"
                                    +(appearance!=null?" o el aspecto disponible. ":". ")+summary
                                :"■ Escalera   ● Evento · Solo vista previa para este mapa.");
                            return;
                        }
                        detail.setText("Celda "+cell.x+", "+cell.y+" · Metatile "+cell.metatileId+
                            " · Altura "+cell.elevation+" · Colisión "+cell.collision+"\n"+
                            (visualPending?"":draft.isBlockedInDraft()?"Paso bloqueado en el borrador. ":
                                allowed?"Puedes bloquear esta celda. ":"No se puede bloquear con este borrador. ")+summary);
                    };
                    view.setRomMap(map,background,cell->{draft.select(cell);refresh.run();});
                    body.addView(view,new LinearLayout.LayoutParams(-1,-2));
                    body.addView(detail);
                    LinearLayout actions=new LinearLayout(this);
                    actions.addView(block,new LinearLayout.LayoutParams(0,-2,1));
                    actions.addView(undo,new LinearLayout.LayoutParams(0,-2,1));
                    body.addView(actions);
                    body.addView(decorate);
                    body.addView(comparison);
                    ScrollView mapScroll=new ScrollView(this); mapScroll.addView(body);
                    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(map.label)
                        .setView(mapScroll).setNegativeButton("Cerrar",null)
                        .setPositiveButton("Exportar BPS",null).create();
                    block.setOnClickListener(v->{if(visual.pending()==null)draft.block();refresh.run();});
                    decorate.setOnClickListener(v->{
                        RomMapView.Cell cell=draft.selected();
                        if(appearance!=null&&!draft.hasEdits()&&cell!=null)visual.choose(cell.x,cell.y,APPEARANCE_ID);
                        refresh.run();
                    });
                    undo.setOnClickListener(v->{if(visual.pending()!=null)visual.undo();else draft.undo();refresh.run();});
                    dialog.setOnShowListener(unused->{
                        Button exportButton=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                        dialogRef[0]=dialog;
                        refresh.run();
                        exportButton.setOnClickListener(v->{
                            List<RomMapView.Cell> edits=draft.pending();
                            RomMapView.Cell decorated=visual.pending();
                            if(busy||original!=base||edits.isEmpty()&&decorated==null||!edits.isEmpty()&&decorated!=null)return;
                            dialog.dismiss();
                            if(decorated!=null){
                                RomMapView.Cell stock=map.cell(decorated.x,decorated.y);
                                stagePatch("aspecto-habitacion.bps",target->FangameEditor.exportBedroomMetatile(
                                    base,stock.x,stock.y,stock.raw,decorated.metatileId,target));
                            }else stagePatch("colision-habitacion.bps",
                                target->FangameEditor.exportBedroomCollisions(base,edits,target));
                        });
                    });
                    refresh.run();
                    dialog.show();
                });
            }catch(IOException failure){
                String message=error("No se leyó el mapa",failure);
                runOnUiThread(()->{if(!closed){controls(false);status.setText(message);}});
            }
        });
    }

    private void showCode(){
        File base=original;
        if(base==null||busy)return;
        LinearLayout section=new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(dp(18),dp(8),dp(18),dp(4));
        section.addView(text("Solo lectura · no identifica qué bytes ejecuta el juego.",14));
        EditText address=new EditText(this);
        address.setSingleLine(true); address.setText("08000000");
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setHint("Dirección GBA en hexadecimal"); section.addView(address);
        Spinner mode=new Spinner(this);
        ArrayAdapter<String> modes=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"ARM","Thumb"});
        modes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);mode.setAdapter(modes);
        section.addView(mode);
        ScrollView scroll=new ScrollView(this);
        TextView listing=text("",13); listing.setTypeface(Typeface.MONOSPACE); listing.setTextIsSelectable(true);
        scroll.addView(listing); section.addView(scroll,new LinearLayout.LayoutParams(-1,dp(236)));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Código de la ROM")
                .setView(section).setNegativeButton("Cerrar",null).setPositiveButton("Ir",null).create();
        Runnable load=()->{
            final int pc;
            try{
                String given=address.getText().toString().trim().replaceFirst("^(0x|0X)","");
                if(!given.matches("[0-9a-fA-F]{1,8}"))throw new IllegalArgumentException();
                pc=Integer.parseUnsignedInt(given,16);
            }catch(IllegalArgumentException invalid){address.setError("Usa una dirección como 08000000.");return;}
            GbaCodeInspector.Mode selected=mode.getSelectedItemPosition()==0?GbaCodeInspector.Mode.ARM:GbaCodeInspector.Mode.THUMB;
            final Button go=dialog.getButton(AlertDialog.BUTTON_POSITIVE);go.setEnabled(false);
            listing.setText("Leyendo…");
            worker.execute(()->{
                String output;
                try{
                    StringBuilder rows=new StringBuilder();
                    for(GbaCodeInspector.Row line:GbaCodeInspector.inspect(base,pc,selected,24)){
                        rows.append(String.format(Locale.ROOT,"%08X  %s %s",line.address,line.mnemonic,line.operands));
                        if(line.targetAddress!=null&&!line.targetInRom)rows.append("  [fuera de ROM]");
                        rows.append((char)10);
                    }
                    output=rows.toString();
                } catch(IOException|IllegalArgumentException problem){output=error("No se leyó esa dirección",problem);}
                final String result=output;
                runOnUiThread(()->{if(!closed&&dialog.isShowing()){listing.setText(result);go.setEnabled(true);}});
            });
        };
        dialog.setOnShowListener(unused->{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->load.run());load.run();});
        dialog.show();
    }

    private void makePatch(){
        int selected=chooser.getSelectedItemPosition();
        if(busy||original==null||selected<0||selected>=species.size())return;
        String wanted=name.getText().toString().trim();
        if(wanted.isEmpty()){name.setError("Escribe un nombre.");return;}
        final File base=original; final int id=species.get(selected).id;
        stagePatch("mi-fangame.bps",target->FangameEditor.exportSpeciesRename(base,id,wanted,target));
    }

    private interface PatchWriter { void write(File target) throws IOException; }

    private void stagePatch(String suggestedName,PatchWriter writer){
        controls(true);status.setText("Generando y verificando el parche…");
        worker.execute(()->{
            File staged=null;
            try {
                staged=File.createTempFile("export-",".bps",getCacheDir());
                writer.write(staged);
                final File patch=staged; staged=null;
                runOnUiThread(()->{
                    if(closed){drop(patch);return;}
                    pendingPatch=patch;
                    pendingPatchName=suggestedName;
                    select(Intent.ACTION_CREATE_DOCUMENT,SAVE);
                });
            }catch(IOException|IllegalArgumentException problem){
                String message=error("No se pudo crear el parche",problem);
                runOnUiThread(()->{if(!closed){status.setText(message);controls(false);}});
            }finally{drop(staged);}
        });
    }
    private static boolean sameDocument(Uri base,Uri output){
        if(base==null)return false;
        if(base.equals(output))return true;
        if(!java.util.Objects.equals(base.getAuthority(),output.getAuthority()))return false;
        try{
            return android.provider.DocumentsContract.getDocumentId(base)
                .equals(android.provider.DocumentsContract.getDocumentId(output));
        }catch(IllegalArgumentException nonDocument){return false;}
    }
    private static void copy(InputStream in,OutputStream out,long limit)throws IOException{
        byte[] buffer=new byte[64*1024];
        long written=0;
        for(int n;(n=in.read(buffer))!=-1;){
            if(n==0)throw new IOException("lectura incompleta");
            if(n>limit-written)throw new IOException("archivo demasiado grande");
            out.write(buffer,0,n);written+=n;
        }
    }
    private static String error(String action,Exception ex){
        String message=ex.getMessage();return message==null?action:action+": "+message;
    }
    private static void drop(File file){if(file!=null)file.delete();}
    @Override public void onDestroy(){
        closed=true;
        final File base=original,patch=pendingPatch;
        worker.execute(()->{drop(base);drop(patch);});
        worker.shutdown(); super.onDestroy();
    }
}
