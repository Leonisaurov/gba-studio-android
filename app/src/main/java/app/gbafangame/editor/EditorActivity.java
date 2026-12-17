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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import studio.gba.core.GbaCodeInspector;
import studio.gba.core.DialoguePreviewPanel;
import studio.gba.core.BedroomCollisionDraft;
import studio.gba.core.FireRedMapReader;
import studio.gba.core.FireRedMapCatalog;
import studio.gba.core.RomMapView;
import studio.gba.core.RomMapNavigation;
import studio.gba.core.StudioRomTerrain;
import studio.gba.core.StudioRomPortals;
import studio.gba.core.StudioRomDialogue;
import studio.gba.core.TileRectangle;
import studio.gba.app.PixelCanvasView;
import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class EditorActivity extends Activity {
    public static final String EXTRA_DIALOGUE_SAMPLE="studio.gba.editor.DIALOGUE_SAMPLE";
    private static final int OPEN=10, SAVE=11, SAVE_LAB_SAMPLE=12, SAVE_CODE=13, OPEN_ASM=14, SAVE_ASM_PATCH=15;
    private byte[] pendingLabSample;
    private boolean sampleExportBusy;
    private boolean terrainArchive;
    private TextView dialogueStatus;
    private static final long ROM_LIMIT=32L*1024*1024;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private File original, pendingPatch;
    private String pendingPatchName;
    private Uri selectedRom;
    private List<Uri> pendingAsmInputs=List.of();
    private List<FangameEditor.Species> species=Collections.emptyList();
    private TextView status;
    private Spinner chooser;
    private EditText name;
    private Button open, export, code, mapButton, mapCatalog, studioMaps, studioDialogues;
    private StudioRomTerrain studioTerrain;
    private StudioRomTerrain.Draft terrainDraft;
    private StudioRomPortals portalSource;
    private StudioRomPortals.Draft portalDraft;
    private boolean busy;
    private volatile boolean closed;

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size){
        TextView v=new TextView(this); v.setText(value); v.setTextSize(size);
        v.setTextColor(Color.rgb(250,242,224)); return v;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        final android.content.res.AssetManager assets=getApplicationContext().getAssets();
        studio.gba.core.GbaRomExporter.setBundledEngineSource(()->assets.open("studio-engine/gba-engine.bin"));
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
        if(getIntent().getBooleanExtra(EXTRA_DIALOGUE_SAMPLE,false)){
            panel.addView(text("Laboratorio de diálogos",28));
            panel.addView(text("La muestra es sintética. No se abre ni se modifica una ROM.",16));
            dialogueStatus=text("",15);
            dialogueStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            panel.addView(dialogueStatus);
            Button terrainSample=new Button(this);
            terrainSample.setText("Muestra de terreno");
            terrainSample.setOnClickListener(v->showTerrainSample());
            panel.addView(terrainSample);
            Button eventSample=new Button(this);
            eventSample.setText("Muestra de eventos");
            eventSample.setOnClickListener(v->showEventSample());
            panel.addView(eventSample);
            panel.addView(new DialoguePreviewPanel(this,this::offerDialogueSample));
            return;
        }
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
        studioMaps=new Button(this); studioMaps.setText("Editar terreno de Studio"); panel.addView(studioMaps);
        studioMaps.setOnClickListener(v->chooseStudioTerrain());
        studioDialogues=new Button(this);studioDialogues.setText("Editar eventos de Studio");panel.addView(studioDialogues);
        studioDialogues.setOnClickListener(v->chooseStudioDialogue());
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
        studioMaps.setEnabled(studioTerrain!=null&&!running);
        studioMaps.setVisibility(studioTerrain!=null?View.VISIBLE:View.GONE);
        studioDialogues.setEnabled(studioTerrain!=null&&!running);
        studioDialogues.setVisibility(studioTerrain!=null?View.VISIBLE:View.GONE);
        code.setVisibility(original!=null?View.VISIBLE:View.GONE);
        chooser.setVisibility(ready?View.VISIBLE:View.GONE);
        name.setVisibility(ready?View.VISIBLE:View.GONE);
        export.setVisibility(ready?View.VISIBLE:View.GONE);
    }
    private void select(String action,int request){
        Intent intent=new Intent(action).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE);
        if(request==OPEN_ASM)intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        if(request==OPEN||request==OPEN_ASM) intent.setType("*/*");
        else {
            if(request==SAVE_CODE)intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TITLE,pendingPatchName);
        }
        try{startActivityForResult(intent,request);}
        catch(android.content.ActivityNotFoundException unavailable){
            drop(pendingPatch); pendingPatch=null; pendingAsmInputs=List.of(); controls(false); status.setText("No hay un selector de archivos disponible.");
        }
    }
    private void showTerrainSample(){
        ScrollView container=new ScrollView(this);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Impacto en las rutas de suelo")
                .setView(container).setPositiveButton("Cerrar",null).create();
        container.addView(new studio.gba.core.TerrainImpactSamplePanel(this,source->prepareTerrainArchive(source,dialog)));
        dialog.show();
    }
    private void showEventSample(){
        ScrollView container=new ScrollView(this);
        container.addView(new studio.gba.core.RomMapEventSamplePanel(this));
        new AlertDialog.Builder(this).setTitle("Eventos del mapa de muestra")
                .setView(container).setPositiveButton("Cerrar",null).show();
    }
    private void prepareTerrainArchive(studio.gba.core.TerrainImpactSamplePanel.Bundle build,AlertDialog owner){
        if(closed||dialogueStatus==null||sampleExportBusy||pendingLabSample!=null||!owner.isShowing())return;
        sampleExportBusy=true;
        worker.execute(()->{
            try{
                byte[] zip=build.build();
                runOnUiThread(()->{
                    sampleExportBusy=false;
                    if(owner.isShowing())offerLabExport(zip,true);
                });
            }catch(IOException|SecurityException problem){
                runOnUiThread(()->{
                    sampleExportBusy=false;
                    if(!closed&&owner.isShowing())dialogueStatus.setText(error("No se pudo preparar la muestra",problem));
                });
            }
        });
    }
    private void offerDialogueSample(byte[] patch){offerLabExport(patch,false);}
    private void offerLabExport(byte[] bytes,boolean isTerrain){
        if(closed||dialogueStatus==null||sampleExportBusy||pendingLabSample!=null)return;
        pendingLabSample=bytes.clone();
        terrainArchive=isTerrain;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(isTerrain?"application/zip":"application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,isTerrain?
                        "Studio-Terreno-Muestra.zip":"Studio-Dialogos-Muestra.bps");
        try{
            startActivityForResult(intent,SAVE_LAB_SAMPLE);
        }catch(android.content.ActivityNotFoundException unavailable){
            pendingLabSample=null;
            dialogueStatus.setText("No hay un selector de archivos disponible.");
        }
    }
    private void finishLabSample(int outcome,Uri destination){
        byte[] patch=pendingLabSample;
        boolean isTerrain=terrainArchive;
        pendingLabSample=null;
        if(closed||dialogueStatus==null||patch==null)return;
        if(outcome!=RESULT_OK||destination==null){
            dialogueStatus.setText("Guardado cancelado.");
            return;
        }
        if(!"content".equals(destination.getScheme())){
            dialogueStatus.setText("El destino del parche no es válido.");
            return;
        }
        dialogueStatus.setText(isTerrain?"Guardando ZIP de muestra…":"Guardando parche de muestra…");
        sampleExportBusy=true;
        worker.execute(()->{
            String message;
            try(OutputStream out=getContentResolver().openOutputStream(destination,"wt")){
                if(out==null)throw new IOException("el destino no está disponible");
                out.write(patch);
                message=isTerrain?"Guardados la base de muestra y el BPS. No se modificó una ROM."
                        :"Parche de muestra guardado. No se modificó una ROM.";
            }catch(IOException|SecurityException problem){
                message=error("No se guardó el parche de muestra",problem);
            }
            final String result=message;
            runOnUiThread(()->{
                sampleExportBusy=false;
                if(!closed)dialogueStatus.setText(result);
            });
        });
    }
    @Override public void onActivityResult(int request,int outcome,Intent data){
        super.onActivityResult(request,outcome,data);
        Uri uri=data==null?null:data.getData();
        if(request==SAVE_LAB_SAMPLE){finishLabSample(outcome,uri);return;}
        if(request==OPEN && outcome==RESULT_OK && uri!=null && !busy){openRom(uri);return;}
        if(request==OPEN_ASM){
            if(outcome==RESULT_OK&&data!=null&&!busy&&original!=null){
                var inputs=new ArrayList<Uri>();
                android.content.ClipData clips=data.getClipData();
                if(clips!=null){
                    if(clips.getItemCount()>AssemblyWindowPatch.MAX_WINDOWS){
                        status.setText("Selecciona hasta 8 ventanas ASM.");return;
                    }
                    for(int i=0;i<clips.getItemCount();i++){
                        Uri input=clips.getItemAt(i).getUri();
                        if(input==null){status.setText("La selección contiene un archivo no válido.");return;}
                        inputs.add(input);
                    }
                }else if(uri!=null)inputs.add(uri);
                if(!inputs.isEmpty())reviewAssembly(List.copyOf(inputs));
            }
            return;
        }
        if((request!=SAVE&&request!=SAVE_CODE&&request!=SAVE_ASM_PATCH)||pendingPatch==null)return;
        boolean assembly=request==SAVE_CODE;
        File file=pendingPatch; pendingPatch=null;
        List<Uri> asmInputs=request==SAVE_ASM_PATCH?pendingAsmInputs:List.of();
        pendingAsmInputs=List.of();
        if(outcome!=RESULT_OK || uri==null){drop(file);controls(false);return;}
        if(sameDocument(selectedRom,uri)||asmInputs.stream().anyMatch(input->sameDocument(input,uri))){
            drop(file);controls(false);status.setText("El destino no puede sobrescribir la ROM ni los archivos ASM originales.");return;
        }
        status.setText(assembly?"Guardando la ventana ASM…":"Guardando el parche…");
        worker.execute(()->{
            String message;
            try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException("el destino no está disponible");
                copy(in,out,ROM_LIMIT+4096L);
                message=(assembly?"Ventana ASM guardada. ":"Parche guardado. ")+"No se cambió tu ROM.";
            }catch(IOException|SecurityException problem){message=error(assembly?"No se guardó la ventana ASM":"No se guardó el parche",problem);}
            finally{drop(file);}
            final String result=message;
            runOnUiThread(()->{if(!closed){controls(false);status.setText(result);}});
        });
    }
    private void openRom(Uri uri){
        drop(original); original=null; selectedRom=null; studioTerrain=null; terrainDraft=null; portalSource=null; portalDraft=null; dialogueTerrain=null; dialogueSource=null; dialogueDraft=null;
        species=Collections.emptyList(); name.setText("");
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
                StudioRomTerrain loadedTerrain=null;
                if(readable&&"GBAS".equals(meta.gameCode)){
                    try{loadedTerrain=StudioRomTerrain.open(local);}catch(IOException notThisRuntime){ /* generic inspector remains available */ }
                }
                final StudioRomTerrain terrain=loadedTerrain;
                final File staged=local; local=null;
                runOnUiThread(()->{
                    if(closed){drop(staged);return;}
                    if(readable){original=staged;selectedRom=uri;species=meta.species;studioTerrain=terrain;terrainDraft=terrain==null?null:terrain.newDraft();}
                    else drop(staged);
                    ArrayList<String> rows=new ArrayList<>();
                    for(FangameEditor.Species entry:species)rows.add(entry.name+"  ·  "+entry.id);
                    ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,rows);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);chooser.setAdapter(adapter);
                    status.setText(terrain!=null?meta.title+" · Terreno editable · motor visual de Studio":meta.supported?meta.title+" · "+meta.gameCode+" · Rev. "+meta.revision:
                        meta.title+" · "+meta.reason);
                    controls(false);
                });
            }catch(IOException|SecurityException problem){
                String message=error("No se abrió la ROM",problem);
                runOnUiThread(()->{if(!closed){status.setText(message);controls(false);}});
            }finally{drop(local);}
        });
    }
    private boolean terrainCurrent(StudioRomTerrain terrain){
        return !closed&&!busy&&terrain!=null&&terrain==studioTerrain&&original!=null;
    }
    private enum StudioPatchKind{
        TERRAIN("terreno"),DIALOGUE("diálogos"),PORTALS("portales");
        final String label;
        StudioPatchKind(String label){this.label=label;}
    }
    private void reviewStudioPatch(StudioRomTerrain terrain,StudioPatchKind from){
        reviewStudioPatch(terrain,from,null);
    }
    private void reviewStudioPatch(StudioRomTerrain terrain,StudioPatchKind from,Runnable returnToSource){
        if(!terrainCurrent(terrain))return;
        StudioRomDialogue.Draft text=dialogueTerrain==terrain?dialogueDraft:null;
        StudioRomTerrain.Draft map=terrainDraft;
        StudioRomPortals source=portalSource;
        StudioRomPortals.Draft routes=portalDraft;
        try{
            var patch=terrain.preparePatch(map,text,routes);
            boolean includesTerrain=patch.cells>0||patch.backgrounds>0||patch.atlasColors>0||patch.atlasArtTiles>0;
            int types=(includesTerrain?1:0)+(patch.lines>0?1:0)+(patch.portals>0?1:0);
            boolean own=from==StudioPatchKind.TERRAIN?includesTerrain:
                    from==StudioPatchKind.DIALOGUE?patch.lines>0:patch.portals>0;
            var single=own?terrain.preparePatch(from==StudioPatchKind.TERRAIN?map:null,
                    from==StudioPatchKind.DIALOGUE?text:null,from==StudioPatchKind.PORTALS?routes:null):null;
            String suffix=includesTerrain?"terreno":patch.lines>0?"dialogos":"portales";
            String file=types>1?"cambios-studio.bps":suffix+"-studio.bps";
            StringBuilder summary=new StringBuilder();
            if(patch.cells>0)summary.append(patch.cells).append(" casillas de terreno\n");
            if(patch.backgrounds>0)summary.append(patch.backgrounds).append(" fondos de escena\n");
            if(patch.atlasColors>0)summary.append(patch.atlasColors).append(" colores compartidos del atlas\n");
            if(patch.atlasArtTiles>0)summary.append(patch.atlasArtTiles).append(" dibujos compartidos del atlas\n");
            if(patch.lines>0)summary.append(patch.lines).append(" diálogos\n");
            if(patch.portals>0)summary.append(patch.portals).append(" portales modificados\n");
            var details=patch.portalChanges();
            for(int i=0;i<Math.min(5,details.size());i++)summary.append(details.get(i)).append('\n');
            if(details.size()>5)summary.append("… y ").append(details.size()-5).append(" portales más.\n");
            summary.append("La ROM base no se modifica.");
            var dialog=new AlertDialog.Builder(this).setTitle(types>1?"Combinar cambios en un BPS":"Revisar BPS")
                    .setMessage(summary)
                    .setNegativeButton("Volver",(d,n)->{
                        if(!terrainCurrent(terrain))return;
                        switch(from){
                            case TERRAIN:chooseStudioTerrain();break;
                            case DIALOGUE:chooseStudioDialogue();break;
                            case PORTALS:if(returnToSource!=null)returnToSource.run();else showStudioPortals(terrain,source,routes);break;
                        }
                    }).setPositiveButton(types>1?"Exportar juntos":"Exportar BPS",(d,n)->{
                        if(reviewDraftsCurrent(terrain,map,text,source,routes))stagePatch(file,patch::export);
                    });
            if(types>1&&single!=null)dialog.setNeutralButton("Solo "+from.label,(d,n)->{
                if(reviewDraftsCurrent(terrain,map,text,source,routes))
                    stagePatch((from==StudioPatchKind.DIALOGUE?"dialogos":from.label)+"-studio.bps",single::export);
            });
            dialog.show();
        }catch(IOException denied){status.setText(denied.getMessage());}
    }
    private boolean reviewDraftsCurrent(StudioRomTerrain terrain,StudioRomTerrain.Draft map,
            StudioRomDialogue.Draft text,StudioRomPortals source,StudioRomPortals.Draft routes){
        return terrainCurrent(terrain)&&map==terrainDraft&&text==(dialogueTerrain==terrain?dialogueDraft:null)
                &&source==portalSource&&routes==portalDraft;
    }
    private void chooseStudioPortal(StudioRomTerrain terrain){
        chooseStudioPortal(terrain,null,null);
    }
    private void chooseStudioPortal(StudioRomTerrain terrain,StudioRomTerrain.Scene scene,TileRectangle area){
        if(!terrainCurrent(terrain))return;
        if(portalSource!=null){
            showStudioPortals(terrain,portalSource,portalDraft,scene,area);
            return;
        }
        controls(true);
        worker.execute(()->{
            try{
                StudioRomPortals source=terrain.inspectPortals();
                runOnUiThread(()->{
                    if(closed||terrain!=studioTerrain)return;
                    controls(false);
                    if(source.portals().isEmpty()){
                        status.setText("No se encontraron portales con un destino fijo comprobado.");
                        return;
                    }
                    portalSource=source;portalDraft=source.newDraft();
                    showStudioPortals(terrain,source,portalDraft,scene,area);
                });
            }catch(IOException denied){
                runOnUiThread(()->{
                    if(!closed&&terrain==studioTerrain){controls(false);status.setText(error("Portales no disponibles",denied));}
                });
            }
        });
    }
    private boolean portalCurrent(StudioRomTerrain terrain,StudioRomPortals source,StudioRomPortals.Draft draft){
        return terrainCurrent(terrain)&&source==portalSource&&draft==portalDraft;
    }
    private void chooseStudioPortalDestination(StudioRomTerrain terrain,StudioRomPortals source,
            StudioRomPortals.Draft draft,StudioRomTerrain.Scene scene,TileRectangle area){
        if(!portalCurrent(terrain,source,draft))return;
        var scenes=terrain.scenes();
        String[] choices=scenes.stream().map(target->target.label()+" · "+draft.incoming(target).size()+" entradas")
                .toArray(String[]::new);
        Runnable back=()->showStudioPortals(terrain,source,draft,scene,area);
        new AlertDialog.Builder(this).setTitle("Portales por destino · borrador")
                .setItems(choices,(d,i)->{
                    if(!portalCurrent(terrain,source,draft))return;
                    var target=scenes.get(i);
                    var origins=draft.incoming(target);
                    StringBuilder description=new StringBuilder();
                    for(var portal:origins){
                        if(description.length()>0)description.append('\n');
                        description.append("Escena ").append(portal.scene+1)
                            .append(" · Portal ").append(portal.object+1).append(" (")
                            .append(draft.x(portal)).append(", ").append(draft.y(portal)).append(")");
                        if(portal.destination!=target.number)
                            description.append(" · Antes: escena ").append(portal.destination+1);
                    }
                    var info=new AlertDialog.Builder(this).setTitle(choices[i])
                            .setMessage(origins.isEmpty()?"No hay portales fijos hacia esta escena en el borrador.":description)
                            .setPositiveButton("Volver a destinos",(p,n)->chooseStudioPortalDestination(terrain,source,draft,scene,area))
                            .create();
                    info.setOnCancelListener(p->chooseStudioPortalDestination(terrain,source,draft,scene,area));
                    info.show();
                }).setNegativeButton("Volver a portales",(d,n)->back.run()).show();
    }

    private void showStudioPortals(StudioRomTerrain terrain,StudioRomPortals source,StudioRomPortals.Draft draft){
        showStudioPortals(terrain,source,draft,null,null);
    }
    private void editStudioPortal(StudioRomTerrain terrain,StudioRomPortals source,StudioRomPortals.Draft draft,
            StudioRomPortals.Portal portal,Runnable back){
        if(!portalCurrent(terrain,source,draft))return;
        var map=terrain.scenes().get(portal.scene);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14),dp(8),dp(14),dp(4));
        body.addView(text("Posición actual: "+draft.x(portal)+", "+draft.y(portal)+" px. Deja ambas coordenadas vacías para conservarla.",14));
        EditText x=new EditText(this),y=new EditText(this);
        x.setHint("Columna (0–"+(map.width-1)+")");
        y.setHint("Fila (0–"+(map.height-1)+")");
        for(EditText input:new EditText[]{x,y}){
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);body.addView(input);
        }
        var restore=new android.widget.CheckBox(this);
        restore.setText("Restaurar posición original");
        restore.setVisibility(draft.x(portal)==portal.x&&draft.y(portal)==portal.y?View.GONE:View.VISIBLE);
        restore.setOnCheckedChangeListener((button,checked)->{
            x.setEnabled(!checked);y.setEnabled(!checked);
        });
        body.addView(restore);
        body.addView(text("Tamaño actual: "+draft.width(portal)+" × "+draft.height(portal)
                +" px. Deja ambas medidas vacías para conservarlo.",14));
        EditText width=new EditText(this),height=new EditText(this);
        width.setHint("Ancho en px (1–240)");height.setHint("Alto en px (1–160)");
        for(EditText input:new EditText[]{width,height}){
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);body.addView(input);
        }
        var destinations=new java.util.ArrayList<Integer>();
        destinations.add(portal.destination);
        destinations.addAll(source.alternatives(portal));
        String[] choices=destinations.stream().map(n->terrain.scenes().get(n).label()
                +(n==portal.destination?" · original":"")).toArray(String[]::new);
        var picker=new android.widget.Spinner(this);
        picker.setContentDescription("Escena de destino");
        var adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        picker.setSelection(destinations.indexOf(draft.destination(portal)));
        body.addView(picker);
        var scroll=new ScrollView(this);scroll.addView(body);
        var panel=new AlertDialog.Builder(this).setTitle("Editar portal").setView(scroll)
                .setNegativeButton("Volver",(d,n)->back.run()).setPositiveButton("Vista previa",null).create();
        panel.setOnCancelListener(d->back.run());panel.show();
        panel.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!portalCurrent(terrain,source,draft)||!panel.isShowing())return;
            try{
                String col=x.getText().toString().trim(),row=y.getText().toString().trim();
                boolean reset=restore.isChecked();
                String w=width.getText().toString().trim(),h=height.getText().toString().trim();
                var proposal=draft.preview(portal,destinations.get(picker.getSelectedItemPosition()),
                        reset||col.isEmpty()?null:Integer.valueOf(col),reset||row.isEmpty()?null:Integer.valueOf(row),reset,
                        w.isEmpty()?null:Integer.valueOf(w),h.isEmpty()?null:Integer.valueOf(h));
                new AlertDialog.Builder(this).setTitle("Portal propuesto")
                        .setMessage("Posición: "+proposal.x+", "+proposal.y+" px\nDestino: "
                                +terrain.scenes().get(proposal.destination).label()+"\nTamaño: "+proposal.width+" × "+proposal.height+" px")
                        .setNegativeButton("Volver",null).setPositiveButton("Añadir al borrador",(d,n)->{
                            if(!portalCurrent(terrain,source,draft)||!panel.isShowing())return;
                            try{draft.confirm(proposal);panel.dismiss();back.run();}
                            catch(IOException denied){x.setError(denied.getMessage());}
                        }).show();
            }catch(NumberFormatException denied){x.setError("Escribe coordenadas y medidas válidas.");}
            catch(IOException denied){x.setError(denied.getMessage());}
        });
    }

    private void showStudioPortals(StudioRomTerrain terrain,StudioRomPortals source,StudioRomPortals.Draft draft,
            StudioRomTerrain.Scene scene,TileRectangle area){
        if(!portalCurrent(terrain,source,draft))return;
        var portals=scene==null?source.portals():source.within(scene,area);
        if(portals.isEmpty()){
            new AlertDialog.Builder(this).setMessage("No hay portales fijos en "+(area==null?"esta escena.":"esta zona."))
                .setPositiveButton("Volver",null).show();
            return;
        }
        String[] rows=portals.stream().map(p->p.label()+(draft.destination(p)==p.destination?
                "":" · Nuevo: escena "+(draft.destination(p)+1))
                +(draft.x(p)!=p.x||draft.y(p)!=p.y?" · Nueva posición: ("+draft.x(p)+", "+draft.y(p)+") px":""))
                .toArray(String[]::new);
        rows=java.util.Arrays.copyOf(rows,rows.length+1);
        rows[rows.length-1]="Ver portales por destino…";
        var dialog=new AlertDialog.Builder(this).setTitle((area==null?"Portales":"Portales de la zona")+" · "+draft.count()+" cambios")
                .setItems(rows,(d,i)->{
                    if(!portalCurrent(terrain,source,draft))return;
                    if(i==portals.size()){
                        chooseStudioPortalDestination(terrain,source,draft,scene,area);
                        return;
                    }
                    editStudioPortal(terrain,source,draft,portals.get(i),
                            ()->showStudioPortals(terrain,source,draft,scene,area));
                })
                .setNegativeButton("Volver",(d,n)->{if(scene==null)chooseStudioTerrain();})
                .setNeutralButton("Deshacer",(d,n)->{
                    if(portalCurrent(terrain,source,draft)&&draft.undo())showStudioPortals(terrain,source,draft,scene,area);
                })
                .setPositiveButton("Revisar BPS",(d,n)->{
                    if(portalCurrent(terrain,source,draft))reviewStudioPatch(terrain,StudioPatchKind.PORTALS,
                            ()->showStudioPortals(terrain,source,draft,scene,area));
                }).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(draft.canUndo());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(draft.count()>0);
    }
    private void chooseStudioTerrain(){
        StudioRomTerrain terrain=studioTerrain;
        if(!terrainCurrent(terrain))return;
        List<StudioRomTerrain.Scene> scenes=terrain.scenes();
        StudioRomTerrain.Draft draft=terrainDraft;
        int redoRow=draft.canRedo()?scenes.size()+1:-1;
        boolean canDiscard=draft.canUndo()||draft.canRedo();
        String[] rows=new String[scenes.size()+1+(redoRow>=0?1:0)+(canDiscard?1:0)];
        for(int i=0;i<scenes.size();i++)rows[i]=scenes.get(i).label();
        rows[scenes.size()]="Editar destinos de portales…";
        if(redoRow>=0)rows[redoRow]="Rehacer último cambio";
        if(canDiscard)rows[rows.length-1]="Descartar borrador…";
        String title="Terreno · "+draft.count()+" cambios";
        AlertDialog panel=new AlertDialog.Builder(this).setTitle(title)
            .setItems(rows,(d,i)->{
                if(!terrainCurrent(terrain)||draft!=terrainDraft)return;
                if(i<scenes.size())showStudioTerrain(terrain,scenes.get(i));
                else if(i==scenes.size())chooseStudioPortal(terrain);
                else if(i==redoRow){if(draft.redo())chooseStudioTerrain();}
                else new AlertDialog.Builder(this).setTitle("¿Descartar los cambios pendientes?")
                        .setMessage("El archivo GBA y los parches que ya guardaste no cambiarán.")
                        .setNegativeButton("Conservar",(p,n)->chooseStudioTerrain())
                        .setPositiveButton("Descartar",(p,n)->{
                            if(terrainCurrent(terrain)&&draft==terrainDraft){
                                terrainDraft=terrain.newDraft();chooseStudioTerrain();
                            }
                        }).show();
            })
            .setNegativeButton("Cerrar",null)
            .setNeutralButton("Deshacer",(d,i)->{
                if(terrainCurrent(terrain)&&draft==terrainDraft&&draft.undo())chooseStudioTerrain();
            })
            .setPositiveButton("Exportar BPS",(d,i)->{
                if(!terrainCurrent(terrain)||draft!=terrainDraft)return;
                reviewStudioPatch(terrain,StudioPatchKind.TERRAIN);
            }).create();
        panel.show();
        panel.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(draft.count()>0);
        panel.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(draft.canUndo());
    }
    private void showStudioTerrain(StudioRomTerrain terrain,StudioRomTerrain.Scene scene){
        StudioRomTerrain.Draft draft=terrainDraft;
        RomMapView map=terrain.preview(scene);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(12),dp(6),dp(12),dp(6));
        body.addView(text("Selecciona dos esquinas y una operación. Solo cambia el aspecto, no la física ni los objetos.",14));
        PixelCanvasView canvas=new PixelCanvasView(this);
        body.addView(canvas,new LinearLayout.LayoutParams(-1,-2));
        TextView detail=text("Toca la primera esquina.",14);
        detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(detail);
        Button clear=new Button(this);clear.setText("Nueva selección");body.addView(clear);
        Button choose=new Button(this);choose.setText("Tile de destino");body.addView(choose);
        Button sampleTile=new Button(this);sampleTile.setText("Tomar tile del mapa");body.addView(sampleTile);
        Button backdrop=new Button(this);backdrop.setText("Color de fondo");body.addView(backdrop);
        Button recolor=new Button(this);recolor.setText("Recolorear tile de destino");recolor.setEnabled(false);body.addView(recolor);
        Button paint=new Button(this);paint.setText("Dibujar tile de destino");paint.setEnabled(false);body.addView(paint);
        var matching=new android.widget.CheckBox(this);matching.setText("Solo el tile de la primera esquina");body.addView(matching);
        var contiguous=new android.widget.CheckBox(this);contiguous.setText("Solo casillas conectadas por lados");contiguous.setVisibility(View.GONE);body.addView(contiguous);
        var operation=new android.widget.Spinner(this);
        operation.setContentDescription("Operación sobre la zona");
        var regionOperations=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,
              new String[]{"Reemplazar por el tile elegido","Intercambiar tile inicial ↔ elegido",
                           "Reflejar izquierda ↔ derecha","Reflejar arriba ↔ abajo","Pintar solo el borde",
                           "Girar 90° a la derecha","Girar 90° a la izquierda","Girar 180°",
                           "Repetir fila superior","Repetir columna izquierda",
                           "Desplazar izquierda (cíclico)","Desplazar derecha (cíclico)",
                           "Desplazar arriba (cíclico)","Desplazar abajo (cíclico)",
                           "Repetir fila inferior","Repetir columna derecha",
                           "Reflejar diagonal ↘","Reflejar diagonal ↙","Pintar interior sin tocar el borde",
                           "Damero: casillas alternas desde arriba a la izquierda","Damero: casillas complementarias"});
        regionOperations.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        operation.setAdapter(regionOperations);body.addView(operation);
        java.util.function.Supplier<StudioRomTerrain.Transform> regionTransform=()->switch(operation.getSelectedItemPosition()){
            case 2->StudioRomTerrain.Transform.HORIZONTAL;
            case 3->StudioRomTerrain.Transform.VERTICAL;
            case 5->StudioRomTerrain.Transform.CLOCKWISE;
            case 6->StudioRomTerrain.Transform.COUNTERCLOCKWISE;
            case 7->StudioRomTerrain.Transform.HALF_TURN;
            case 8->StudioRomTerrain.Transform.REPEAT_FIRST_ROW;
            case 9->StudioRomTerrain.Transform.REPEAT_FIRST_COLUMN;
            case 10->StudioRomTerrain.Transform.SHIFT_LEFT;
            case 11->StudioRomTerrain.Transform.SHIFT_RIGHT;
            case 12->StudioRomTerrain.Transform.SHIFT_UP;
            case 13->StudioRomTerrain.Transform.SHIFT_DOWN;
            case 14->StudioRomTerrain.Transform.REPEAT_LAST_ROW;
            case 15->StudioRomTerrain.Transform.REPEAT_LAST_COLUMN;
            case 16->StudioRomTerrain.Transform.MAIN_DIAGONAL;
            case 17->StudioRomTerrain.Transform.OTHER_DIAGONAL;
            default->null;
        };
        Button save=new Button(this);save.setText("Añadir al borrador");save.setEnabled(false);body.addView(save);
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        AlertDialog panel=new AlertDialog.Builder(this).setTitle(scene.label()).setView(scroll)
                .setNegativeButton("Mapas",(d,i)->{if(terrainCurrent(terrain))chooseStudioTerrain();}).create();
        final int[] corner={-1,-1},tile={0};
        final TileRectangle[] area={null};
        final boolean[] samplingTile={false};
        var renderToken=new java.util.concurrent.atomic.AtomicInteger();
        final int[] drawnRasterToken={-1};
        java.util.function.Consumer<StudioRomTerrain.RasterPlan> updateBackground=plan->{
            if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
            int token=renderToken.incrementAndGet();
            worker.execute(()->{
                if(renderToken.get()!=token)return;
                int[] pixels=plan.render();
                if(renderToken.get()!=token)return;
                var bitmap=android.graphics.Bitmap.createBitmap(pixels,plan.width(),plan.height(),
                        android.graphics.Bitmap.Config.ARGB_8888);
                runOnUiThread(()->{
                    if(!closed&&terrain==studioTerrain&&panel.isShowing()&&draft==terrainDraft&&renderToken.get()==token){
                        canvas.replaceRomBackground(bitmap);
                        drawnRasterToken[0]=token;
                        if(samplingTile[0])detail.setText("Toca una casilla para tomar su tile. La selección no cambia.");
                    }
                });
            });
        };
        Button locate=new Button(this);locate.setText("Portales de la escena");body.addView(locate);
        locate.setOnClickListener(v->{
            if(terrainCurrent(terrain)&&panel.isShowing())chooseStudioPortal(terrain,scene,area[0]);
        });
        java.util.function.Supplier<Integer> source=()->matching.isChecked()&&corner[0]>=0
                ?draft.tile(scene,corner[0],corner[1]):null;
        Runnable refresh=()->{
            locate.setText(area[0]==null?"Portales de la escena":"Portales de la zona");
            save.setEnabled(false);
            recolor.setEnabled(!samplingTile[0]&&draft.canRecolorTileNow(tile[0]));
            paint.setEnabled(!samplingTile[0]&&terrain.canPaintTile(tile[0]));
            choose.setText(tile[0]==0?"Tile: vacío":"Tile: "+tile[0]);
            choose.setEnabled(!samplingTile[0]);
            clear.setEnabled(!samplingTile[0]);
            sampleTile.setText(samplingTile[0]?"Cancelar toma de tile":"Tomar tile del mapa");
            canvas.setRomAreaPreview(area[0]!=null?area[0]:corner[0]<0?null:
                    TileRectangle.inside(map.width,map.height,corner[0],corner[1],corner[0],corner[1]));
            int mode=operation.getSelectedItemPosition();
            matching.setVisibility(mode==0?View.VISIBLE:View.GONE);
            contiguous.setVisibility(mode==0&&matching.isChecked()?View.VISIBLE:View.GONE);
            if(samplingTile[0]||area[0]==null){
                updateBackground.accept(draft.raster(scene));
                detail.setText(samplingTile[0]?"Mostrando los tiles del borrador…"
                        :corner[0]<0?"Toca la primera esquina.":"Toca la segunda esquina.");
                return;
            }
            try{
                Integer filter=source.get();
                boolean connected=matching.isChecked()&&contiguous.isChecked();
                int sampled=draft.tile(scene,corner[0],corner[1]);
                var axis=regionTransform.get();
                int edits=axis!=null?draft.previewTransform(scene,area[0],axis)
                        :mode==1?draft.previewSwap(scene,area[0],sampled,tile[0])
                        :mode==4?draft.previewOutline(scene,area[0],tile[0])
                        :mode==18?draft.previewInterior(scene,area[0],tile[0])
                        :mode==19||mode==20?draft.previewChecker(scene,area[0],tile[0],mode==19)
                        :connected?draft.previewConnected(scene,area[0],tile[0],corner[0],corner[1])
                        :draft.preview(scene,area[0],tile[0],filter);
                updateBackground.accept(axis!=null?draft.rasterTransform(scene,area[0],axis)
                        :mode==1?draft.rasterSwap(scene,area[0],sampled,tile[0])
                        :mode==4?draft.rasterOutline(scene,area[0],tile[0])
                        :mode==18?draft.rasterInterior(scene,area[0],tile[0])
                        :mode==19||mode==20?draft.rasterChecker(scene,area[0],tile[0],mode==19)
                        :connected?draft.rasterConnected(scene,area[0],tile[0],corner[0],corner[1])
                        :draft.rasterSelection(scene,area[0],tile[0],filter));
                detail.setText("Vista previa: "+edits+" casillas · "+draft.count()+" cambios ya añadidos.");
                save.setEnabled(true);
            }catch(IOException denied){
                updateBackground.accept(draft.raster(scene));detail.setText(denied.getMessage());
            }
        };
        operation.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                if(terrainCurrent(terrain)&&panel.isShowing())refresh.run();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        matching.setOnCheckedChangeListener((view,checked)->{
            contiguous.setVisibility(operation.getSelectedItemPosition()==0&&checked?View.VISIBLE:View.GONE);
            if(terrainCurrent(terrain)&&panel.isShowing()&&area[0]!=null)refresh.run();
        });
        contiguous.setOnCheckedChangeListener((view,checked)->{
            if(terrainCurrent(terrain)&&panel.isShowing()&&area[0]!=null)refresh.run();
        });
        canvas.setRomMap(map,null,cell->{
            if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
            if(samplingTile[0]){
                if(drawnRasterToken[0]!=renderToken.get())return;
                // Sample actual draft contents, not the uncommitted operation preview.
                tile[0]=draft.tile(scene,cell.x,cell.y);
                samplingTile[0]=false;
                refresh.run();
                return;
            }
            if(area[0]!=null)return;
            if(corner[0]<0){
                corner[0]=cell.x;corner[1]=cell.y;
                canvas.setRomAreaPreview(TileRectangle.inside(map.width,map.height,cell.x,cell.y,cell.x,cell.y));
                detail.setText("Primera esquina: "+cell.x+", "+cell.y+" · Tile "+draft.tile(scene,cell.x,cell.y)+". Toca la segunda.");
            }else{
                area[0]=TileRectangle.inside(map.width,map.height,corner[0],corner[1],cell.x,cell.y);
                refresh.run();
            }
        });
        sampleTile.setOnClickListener(v->{
            if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
            samplingTile[0]=!samplingTile[0];
            refresh.run();
        });
        clear.setOnClickListener(v->{
            if(!terrainCurrent(terrain)||!panel.isShowing())return;
            corner[0]=corner[1]=-1;area[0]=null;refresh.run();detail.setText("Toca la primera esquina.");
        });
        choose.setOnClickListener(v->{
            if(!terrainCurrent(terrain)||!panel.isShowing())return;
            String[] ids=new String[terrain.tileCount()+1];ids[0]="Vacío";
            for(int i=1;i<ids.length;i++)ids[i]="Tile "+i;
            var swatches=new android.graphics.drawable.BitmapDrawable[ids.length];
            ArrayAdapter<String> options=new ArrayAdapter<String>(this,android.R.layout.select_dialog_singlechoice,ids){
                @Override public View getView(int position,View recycled,android.view.ViewGroup parent){
                    TextView row=(TextView)super.getView(position,recycled,parent);
                    if(swatches[position]==null){
                        Bitmap bitmap=Bitmap.createBitmap(draft.tileSwatch(scene,position),8,8,Bitmap.Config.ARGB_8888);
                        var swatch=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
                        swatch.setFilterBitmap(false);
                        swatch.setBounds(0,0,dp(32),dp(32));
                        swatches[position]=swatch;
                    }
                    row.setCompoundDrawablePadding(dp(12));
                    row.setCompoundDrawablesRelative(swatches[position],null,null,null);
                    return row;
                }
            };
            new AlertDialog.Builder(this).setTitle("Tile de destino").setSingleChoiceItems(options,tile[0],(picker,index)->{
                if(terrainCurrent(terrain)&&panel.isShowing()){tile[0]=index;refresh.run();}
                picker.dismiss();
            }).setNegativeButton("Volver",null).show();
        });
        View.OnClickListener editColor=v->{
            if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
            final boolean atlas=v==recolor;
            final int id=tile[0];
            final int previous;
            try{previous=atlas?draft.atlasArgb(id):draft.backgroundArgb(scene);}
            catch(IOException denied){detail.setText(denied.getMessage());return;}
            EditText input=new EditText(this);
            input.setSingleLine(true);input.setHint("#RRGGBB");
            input.setText(String.format(java.util.Locale.ROOT,"#%06X",previous&0xffffff));
            input.setSelectAllOnFocus(true);
            AlertDialog color=new AlertDialog.Builder(this).setTitle(atlas?"Color del tile "+id+" (RGB)":"Color de fondo (RGB)")
                    .setMessage(atlas?"Cambia los píxeles personalizados del tile en todas las escenas.":null)
                    .setView(input).setNegativeButton("Cancelar",null)
                    .setPositiveButton("Añadir al borrador",null).create();
            color.setOnDismissListener(d->{if(panel.isShowing()&&terrainDraft==draft)refresh.run();});
            color.show();
            color.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
                if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft){color.dismiss();return;}
                try{
                    if(atlas)draft.addAtlasColor(id,input.getText().toString());
                    else draft.addBackground(scene,input.getText().toString());
                    color.dismiss();detail.setText("Color añadido · "+draft.count()+" cambios en el borrador.");
                }catch(IOException denied){input.setError(denied.getMessage());}
            });
            input.addTextChangedListener(new android.text.TextWatcher(){
                @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                    if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
                    try{updateBackground.accept(atlas?draft.rasterAtlasColor(scene,id,s.toString())
                            :draft.rasterBackground(scene,s.toString()));}
                    catch(IOException denied){updateBackground.accept(draft.raster(scene));}
                }
                @Override public void afterTextChanged(android.text.Editable e){}
            });
        };
        backdrop.setOnClickListener(editColor);recolor.setOnClickListener(editColor);
        paint.setOnClickListener(v->{
            int id=tile[0];
            if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft||!terrain.canPaintTile(id))return;
            var drawingHistory=new StudioRomTerrain.AtlasDrawing(draft.atlasIndices(id));
            int[] ink={12};
            LinearLayout editor=new LinearLayout(this);editor.setOrientation(LinearLayout.VERTICAL);
            editor.setPadding(dp(8),dp(6),dp(8),dp(6));
            editor.addView(text("Toca un píxel para aplicar el pincel. Intercambiar permuta ambos colores, incluso el transparente. El dibujo se comparte entre las escenas.",14));
            var paintMode=new android.widget.Spinner(this);
            paintMode.setContentDescription("Modo del pincel");
            var modes=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,
                    new String[]{"Píxel","Rellenar zona conectada","Reemplazar índice en el tile","Intercambiar con el índice del pincel"});
            modes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            paintMode.setAdapter(modes);
            editor.addView(paintMode);
            Button brush=new Button(this);
            editor.addView(brush);
            String[] palette=new String[16];
            for(int index=0;index<palette.length;index++){
                int color=draft.atlasInk(scene,id,index)&0xffffff;
                palette[index]=index==0?"Transparente":String.format(java.util.Locale.ROOT,
                        "%s #%06X",index==12?"Personalizado":"Color "+index,color);
            }
            Runnable showBrush=()->brush.setText("Pincel: "+palette[ink[0]]);
            showBrush.run();
            brush.setOnClickListener(b->{
                var colors=new ArrayAdapter<String>(this,android.R.layout.select_dialog_singlechoice,palette){
                    @Override public View getView(int i,View recycled,android.view.ViewGroup parent){
                        TextView row=(TextView)super.getView(i,recycled,parent);
                        var swatch=new android.graphics.drawable.ColorDrawable(draft.atlasInk(scene,id,i));
                        swatch.setBounds(0,0,dp(26),dp(26));
                        row.setCompoundDrawablesRelative(swatch,null,null,null);row.setCompoundDrawablePadding(dp(8));
                        return row;
                    }
                };
                new AlertDialog.Builder(this).setTitle("Paleta del tile")
                        .setSingleChoiceItems(colors,ink[0],(picker,i)->{ink[0]=i;showBrush.run();picker.dismiss();})
                        .setNegativeButton("Volver",null).show();
            });
            Runnable[] repaintCells=new Runnable[64];
            var historyControls=new LinearLayout(this);
            editor.addView(historyControls);
            Button undoStroke=new Button(this),redoStroke=new Button(this);
            undoStroke.setText("Deshacer");redoStroke.setText("Rehacer");
            historyControls.addView(undoStroke,new LinearLayout.LayoutParams(0,-2,1));
            historyControls.addView(redoStroke,new LinearLayout.LayoutParams(0,-2,1));
            undoStroke.setContentDescription("Deshacer último cambio del dibujo");
            redoStroke.setContentDescription("Rehacer cambio del dibujo");
            Button[] addDrawing={null};
            Runnable refreshDrawing=()->{
                for(Runnable update:repaintCells)if(update!=null)update.run();
                undoStroke.setEnabled(drawingHistory.canUndo());
                redoStroke.setEnabled(drawingHistory.canRedo());
                if(addDrawing[0]!=null)addDrawing[0].setEnabled(drawingHistory.isChanged());
            };
            java.util.function.BooleanSupplier drawingCurrent=()->terrainCurrent(terrain)
                    &&panel.isShowing()&&terrainDraft==draft;
            undoStroke.setOnClickListener(b->{if(drawingCurrent.getAsBoolean()&&drawingHistory.undo())refreshDrawing.run();});
            redoStroke.setOnClickListener(b->{if(drawingCurrent.getAsBoolean()&&drawingHistory.redo())refreshDrawing.run();});
            Button copy=new Button(this);copy.setText("Copiar dibujo de otro tile");editor.addView(copy);
            copy.setEnabled(terrain.tileCount()>1);
            copy.setOnClickListener(b->{
                List<Integer> donors=new ArrayList<>();
                for(int candidate=1;candidate<=terrain.tileCount();candidate++)
                    if(candidate!=id&&terrain.canPaintTile(candidate))donors.add(candidate);
                String[] rows=donors.stream().map(donorId->"Tile "+donorId).toArray(String[]::new);
                var swatches=new android.graphics.drawable.BitmapDrawable[rows.length];
                var options=new ArrayAdapter<String>(this,android.R.layout.select_dialog_item,rows){
                    @Override public View getView(int position,View recycled,android.view.ViewGroup parent){
                        TextView row=(TextView)super.getView(position,recycled,parent);
                        if(swatches[position]==null){
                            Bitmap bitmap=Bitmap.createBitmap(draft.tileSwatch(scene,donors.get(position)),
                                    8,8,Bitmap.Config.ARGB_8888);
                            var swatch=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
                            swatch.setFilterBitmap(false);swatch.setBounds(0,0,dp(32),dp(32));
                            swatches[position]=swatch;
                        }
                        row.setCompoundDrawablePadding(dp(12));
                        row.setCompoundDrawablesRelative(swatches[position],null,null,null);
                        return row;
                    }
                };
                new AlertDialog.Builder(this).setTitle("Copiar píxeles · se conserva el color del destino")
                        .setAdapter(options,(picker,i)->{
                            if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
                            try{
                                int[] preview=draft.atlasCopyPreview(donors.get(i),id);
                                if(drawingHistory.replace(preview))refreshDrawing.run();
                            }catch(IOException denied){detail.setText(denied.getMessage());}
                        }).setNegativeButton("Cancelar",null).show();
            });
            Button transform=new Button(this);transform.setText("Girar, reflejar o desplazar");editor.addView(transform);
            transform.setOnClickListener(b->{
                var operations=StudioRomTerrain.AtlasTransform.values();
                String[] actions=new String[operations.length];
                for(int i=0;i<operations.length;i++)actions[i]=switch(operations[i]){
                    case MIRROR_X -> "Reflejar horizontalmente";
                    case MIRROR_Y -> "Reflejar verticalmente";
                    case ROTATE_RIGHT -> "Girar 90° a la derecha";
                    case ROTATE_LEFT -> "Girar 90° a la izquierda";
                    case HALF_TURN -> "Girar 180°";
                    case MIRROR_MAIN_DIAGONAL -> "Reflejar diagonal ↘";
                    case MIRROR_ANTI_DIAGONAL -> "Reflejar diagonal ↙";
                    case SHIFT_LEFT -> "Desplazar 1 píxel hacia la izquierda (cíclico)";
                    case SHIFT_RIGHT -> "Desplazar 1 píxel hacia la derecha (cíclico)";
                    case SHIFT_UP -> "Desplazar 1 píxel hacia arriba (cíclico)";
                    case SHIFT_DOWN -> "Desplazar 1 píxel hacia abajo (cíclico)";
                    case NUDGE_LEFT -> "Mover 1 píxel a la izquierda (bordes transparentes)";
                    case NUDGE_RIGHT -> "Mover 1 píxel a la derecha (bordes transparentes)";
                    case NUDGE_UP -> "Mover 1 píxel hacia arriba (bordes transparentes)";
                    case NUDGE_DOWN -> "Mover 1 píxel hacia abajo (bordes transparentes)";
                };
                new AlertDialog.Builder(this).setTitle("Transformar dibujo")
                        .setItems(actions,(picker,i)->{
                            if(!drawingCurrent.getAsBoolean())return;
                            if(drawingHistory.replace(operations[i].apply(drawingHistory.snapshot())))refreshDrawing.run();
                        }).setNegativeButton("Cancelar",null).show();
            });
            for(int row=0;row<8;row++){
                LinearLayout line=new LinearLayout(this);editor.addView(line);
                for(int col=0;col<8;col++){
                    final int pixel=row*8+col;
                    TextView cell=text("",14);cell.setGravity(android.view.Gravity.CENTER);
                    var size=new LinearLayout.LayoutParams(0,dp(38),1);size.setMargins(dp(1),dp(1),dp(1),dp(1));
                    line.addView(cell,size);
                    Runnable repaint=()->{
                        int index=drawingHistory.index(pixel), color=draft.atlasInk(scene,id,index);
                        cell.setBackgroundColor(color);
                        cell.setText(index==0?"×":"");
                        cell.setTextColor((color&0xffffff)>0x777777?0xff000000:0xffffffff);
                        cell.setContentDescription("Fila "+(pixel/8+1)+", columna "+(pixel%8+1)+": "+palette[index]);
                    };
                    repaintCells[pixel]=repaint;
                    repaint.run();
                    cell.setFocusable(true);
                    cell.setOnClickListener(c->{
                        if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft)return;
                        var mode=switch(paintMode.getSelectedItemPosition()){
                            case 1->StudioRomTerrain.AtlasFill.CONNECTED;
                            case 2->StudioRomTerrain.AtlasFill.SAME_INDEX;
                            case 3->StudioRomTerrain.AtlasFill.SWAP_INDICES;
                            default->StudioRomTerrain.AtlasFill.PIXEL;
                        };
                        if(drawingHistory.replace(mode.apply(drawingHistory.snapshot(),pixel,ink[0])))
                            refreshDrawing.run();
                    });
                }
            }
            ScrollView artwork=new ScrollView(this);artwork.addView(editor);
            AlertDialog drawing=new AlertDialog.Builder(this).setTitle("Dibujo · tile "+id).setView(artwork)
                    .setNegativeButton("Cancelar",null).setPositiveButton("Añadir al borrador",null).create();
            drawing.show();
            addDrawing[0]=drawing.getButton(AlertDialog.BUTTON_POSITIVE);
            refreshDrawing.run();
            addDrawing[0].setOnClickListener(b->{
                if(!terrainCurrent(terrain)||!panel.isShowing()||terrainDraft!=draft){drawing.dismiss();return;}
                try{
                    draft.addAtlasArt(id,drawingHistory.snapshot());
                    drawing.dismiss();refresh.run();
                    detail.setText("Dibujo añadido · "+draft.count()+" cambios en el borrador.");
                }catch(IOException denied){brush.setError(denied.getMessage());}
            });
        });
        save.setOnClickListener(v->{
            if(!terrainCurrent(terrain)||draft!=terrainDraft||!panel.isShowing()||samplingTile[0]||area[0]==null)return;
            try{
                var axis=regionTransform.get();
                if(axis!=null)draft.addTransform(scene,area[0],axis);
                else if(operation.getSelectedItemPosition()==1)
                    draft.addSwap(scene,area[0],draft.tile(scene,corner[0],corner[1]),tile[0]);
                else if(operation.getSelectedItemPosition()==4)draft.addOutline(scene,area[0],tile[0]);
                else if(operation.getSelectedItemPosition()==18)draft.addInterior(scene,area[0],tile[0]);
                else if(operation.getSelectedItemPosition()==19||operation.getSelectedItemPosition()==20)
                    draft.addChecker(scene,area[0],tile[0],operation.getSelectedItemPosition()==19);
                else if(matching.isChecked()&&contiguous.isChecked())
                    draft.addConnected(scene,area[0],tile[0],corner[0],corner[1]);
                else draft.add(scene,area[0],tile[0],source.get());
                corner[0]=corner[1]=-1;area[0]=null;refresh.run();
                detail.setText(draft.count()+" cambios en el borrador. Elige otra zona o vuelve a Mapas.");
            }catch(IOException denied){detail.setText(denied.getMessage());save.setEnabled(false);}
        });
        panel.show();
        updateBackground.accept(draft.raster(scene));
    }

    private StudioRomTerrain dialogueTerrain;
    private StudioRomDialogue dialogueSource;
    private StudioRomDialogue.Draft dialogueDraft;
    private void chooseStudioDialogue(){
        StudioRomTerrain terrain=studioTerrain;
        if(!terrainCurrent(terrain))return;
        if(dialogueTerrain==terrain&&dialogueDraft!=null){
            showStudioDialogues(terrain,dialogueSource,dialogueDraft);
            return;
        }
        dialogueTerrain=null;dialogueSource=null;dialogueDraft=null;
        controls(true);
        worker.execute(()->{
            try{
                StudioRomDialogue source=terrain.inspectDialogues();
                runOnUiThread(()->{
                    if(closed||terrain!=studioTerrain)return;
                    controls(false);
                    var lines=source.lines();
                    if(lines.isEmpty()){
                        status.setText("No se reconocieron eventos editables en esta ROM.");
                        return;
                    }
                    dialogueTerrain=terrain;dialogueSource=source;dialogueDraft=source.draft();
                    showStudioDialogues(terrain,source,dialogueDraft);
                });
            }catch(IOException problem){
                runOnUiThread(()->{
                    if(!closed&&terrain==studioTerrain){controls(false);status.setText(error("Diálogos no disponibles",problem));}
                });
            }
        });
    }
    private void showStudioDialogues(StudioRomTerrain terrain,StudioRomDialogue source,StudioRomDialogue.Draft draft){
        if(!terrainCurrent(terrain))return;
        var rows=source.editorRows();
        String[] labels=rows.stream().map(draft::editorLabel).toArray(String[]::new);
        var panel=new AlertDialog.Builder(this).setTitle("Eventos de Studio · "+draft.count()+" cambios"+
                        (draft.count()>0?"\nMantén pulsado un evento para restaurarlo.":""))
                .setItems(labels,(d,i)->editStudioDialogue(terrain,source,draft,rows.get(i)))
                .setNegativeButton("Cerrar",null)
                .setNeutralButton("Deshacer",(d,n)->{draft.undo();showStudioDialogues(terrain,source,draft);})
                .setPositiveButton("Exportar BPS",(d,n)->{
                    if(!terrainCurrent(terrain))return;
                    if(draft==dialogueDraft)reviewStudioPatch(terrain,StudioPatchKind.DIALOGUE);
                }).create();
        panel.show();
        panel.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(draft.canUndo());
        panel.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(draft.count()>0);
        panel.getListView().setOnItemLongClickListener((parent,view,position,id)->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft)return true;
            var row=rows.get(position);
            new AlertDialog.Builder(this).setTitle("Restaurar este evento")
                    .setMessage("Se quitarán todos los cambios de este evento del borrador. Puedes deshacerlo.")
                    .setNegativeButton("Cancelar",null)
                    .setPositiveButton("Restaurar",(confirm,which)->{
                        if(!terrainCurrent(terrain)||!panel.isShowing()||draft!=dialogueDraft)return;
                        try{
                            if(draft.restoreEvent(row)){
                                panel.dismiss();
                                showStudioDialogues(terrain,source,draft);
                            }
                        }catch(IOException denied){status.setText(denied.getMessage());}
                    }).show();
            return true;
        });
    }
    private void chooseStudioDialogueButton(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        var buttons=draft.buttonChoices(line);
        String[] labels=buttons.stream().map(key->switch(key){
            case "LEFT" -> "Izquierda";
            case "RIGHT" -> "Derecha";
            case "UP" -> "Arriba";
            case "DOWN" -> "Abajo";
            default -> key;
        }).toArray(String[]::new);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var menu=new AlertDialog.Builder(this).setTitle("Botón · "+line.trigger.replace("Al pulsar · ",""))
                .setSingleChoiceItems(labels,buttons.indexOf(draft.text(line)),(picker,i)->{
                    if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                    try{
                        String chosen=buttons.get(i);
                        if(chosen.equals(line.original))draft.restore(line);
                        else if(!chosen.equals(draft.text(line)))draft.add(draft.plan(line,chosen));
                        picker.dismiss();back.run();
                    }catch(IOException denied){status.setText(denied.getMessage());}
                }).setNegativeButton("Volver",(d,i)->back.run()).create();
        menu.setOnCancelListener(d->back.run());
        menu.show();
    }

    private void chooseStudioDialogueScene(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        var scenes=draft.sceneChoices(line);
        String[] labels=scenes.stream().map(n->terrain.scenes().get(n-1).label()
                +(n.toString().equals(line.original)?" · Original":"")).toArray(String[]::new);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var menu=new AlertDialog.Builder(this).setTitle(line.scriptOperand!=null?"Destino del script":"Destino del evento")
                .setSingleChoiceItems(labels,scenes.indexOf(Integer.parseInt(draft.text(line))),(picker,i)->{
                    if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                    try{
                        String chosen=scenes.get(i).toString();
                        if(chosen.equals(line.original))draft.restore(line);
                        else if(!chosen.equals(draft.text(line)))draft.add(draft.plan(line,chosen));
                        picker.dismiss();back.run();
                    }catch(IOException denied){status.setText(denied.getMessage());}
                }).setNegativeButton("Volver",(d,i)->back.run()).create();
        menu.setOnCancelListener(d->back.run());
        menu.show();
    }

    private void editStudioGroupedFields(StudioRomTerrain terrain,StudioRomDialogue source,
                                StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        boolean grantNames=line.scriptItemName();
        var fields=grantNames?draft.grantNameFields(line):draft.menuFields(line);
        var amounts=grantNames?draft.grantQuantityFields(line):java.util.List.<StudioRomDialogue.Line>of();
        if(grantNames&&amounts.size()!=fields.size())return;
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(8),dp(16),dp(8));
        body.addView(text(grantNames?"Cambia los objetos y cantidades juntos. Los nombres comparten espacio; se conservan el orden y los disparadores."
                :"El encabezado y las opciones comparten espacio. Puedes cambiarlos juntos.",14));
        var inputs=new ArrayList<EditText>();
        var amountInputs=new ArrayList<EditText>();
        for(var field:fields){
            String label=grantNames?"Entrega · Paso "+field.scriptOperand.instruction():
                    field.choicePrompt()?"Encabezado":"Opción "+field.optionNumber();
            body.addView(text(label,14));
            EditText input=new EditText(this);
            input.setSingleLine(true);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(grantNames?field.maxChars:field.choicePrompt()?52:51)});
            input.setText(draft.text(field));input.setContentDescription(label);
            inputs.add(input);body.addView(input);
            if(grantNames){
                body.addView(text("Cantidad (1–32767)",14));
                EditText amount=new EditText(this);
                amount.setSingleLine(true);amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                amount.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
                amount.setText(draft.text(amounts.get(amountInputs.size())));
                amount.setContentDescription("Cantidad · "+label);
                amountInputs.add(amount);body.addView(amount);
            }
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        var editor=new AlertDialog.Builder(this).setTitle(grantNames?"Editar entregas del script":"Editar menú del juego").setView(scroll)
                .setNegativeButton("Volver",(d,n)->showStudioDialogues(terrain,source,draft))
                .setPositiveButton("Aplicar al borrador",null).create();
        editor.setOnCancelListener(d->showStudioDialogues(terrain,source,draft));
        editor.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!editor.isShowing())return;
            var values=new ArrayList<String>();
            for(var input:inputs)values.add(input.getText().toString());
            try{
                if(grantNames){
                    var counts=new ArrayList<String>();
                    for(var input:amountInputs)counts.add(input.getText().toString());
                    draft.replaceGrants(line,values,counts);
                }else draft.replaceMenu(line,values);
                editor.dismiss();showStudioDialogues(terrain,source,draft);
            }catch(IOException rejected){inputs.get(0).setError(rejected.getMessage());}
        });
    }

    private void editStudioVariable(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(14),dp(6),dp(14),dp(6));
        body.addView(text("Asignar reemplaza el valor; sumar lo aumenta o lo reduce. El evento y su condición se conservan.",14));
        android.widget.RadioGroup options=new android.widget.RadioGroup(this);
        options.setOrientation(LinearLayout.HORIZONTAL);
        var modes=StudioRomDialogue.VariableMode.values();
        for(int i=0;i<modes.length;i++){
            var button=new android.widget.RadioButton(this);
            button.setId(i+1);button.setText(modes[i].label);options.addView(button);
        }
        options.check(draft.variableMode(line).ordinal()+1);
        body.addView(options);
        EditText value=new EditText(this);
        value.setSingleLine(true);
        value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        value.setText(draft.text(line));value.setContentDescription("Valor de la variable");
        body.addView(value);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var builder=new AlertDialog.Builder(this).setTitle("Operación de variable").setView(body)
                .setNegativeButton("Volver",(d,n)->back.run()).setPositiveButton("Vista previa",null);
        if(draft.variableMode(line)!=line.variableMode()||!draft.text(line).equals(line.original))
            builder.setNeutralButton("Restaurar original",(d,n)->{
                if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                try{draft.restore(line);back.run();}
                catch(IOException denied){status.setText(denied.getMessage());}
            });
        var dialog=builder.create();
        dialog.setOnCancelListener(d->back.run());dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
            try{
                var mode=modes[options.getCheckedRadioButtonId()-1];
                var edit=draft.planVariable(line,mode,value.getText().toString());
                new AlertDialog.Builder(this).setTitle("Operación propuesta")
                        .setMessage(mode.label+" "+edit.replacement)
                        .setNegativeButton("Volver",null).setPositiveButton("Añadir al borrador",(d,n)->{
                            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
                            try{draft.add(edit);dialog.dismiss();back.run();}
                            catch(IOException denied){value.setError(denied.getMessage());}
                        }).show();
            }catch(IOException denied){value.setError(denied.getMessage());}
        });
    }

    private void editStudioScriptMode(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(14),dp(6),dp(14),dp(6));
        body.addView(text("Elige una operación y un entero con signo. No cambia la variable ni el disparador.",14));
        var modes=StudioRomDialogue.ScriptMode.values();
        var options=new android.widget.Spinner(this);
        options.setContentDescription("Operación aritmética");
        String[] names=java.util.Arrays.stream(modes).map(mode->mode.label).toArray(String[]::new);
        var adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        options.setAdapter(adapter);options.setSelection(draft.scriptMode(line).ordinal());body.addView(options);
        EditText value=new EditText(this);
        value.setSingleLine(true);
        value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        value.setText(draft.text(line));value.setContentDescription("Operando de la instrucción");
        body.addView(value);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var builder=new AlertDialog.Builder(this).setTitle("Operación de script").setView(body)
                .setNegativeButton("Volver",(d,n)->back.run()).setPositiveButton("Vista previa",null);
        if(draft.scriptMode(line)!=line.scriptMode()||!draft.text(line).equals(line.original))
            builder.setNeutralButton("Restaurar original",(d,n)->{
                if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                try{draft.restore(line);back.run();}
                catch(IOException denied){status.setText(denied.getMessage());}
            });
        var dialog=builder.create();
        dialog.setOnCancelListener(d->back.run());dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
            try{
                var mode=modes[options.getSelectedItemPosition()];
                var edit=draft.planScriptMode(line,mode,value.getText().toString());
                new AlertDialog.Builder(this).setTitle("Operación propuesta")
                        .setMessage(mode.label+" "+edit.replacement)
                        .setNegativeButton("Volver",null).setPositiveButton("Añadir al borrador",(d,n)->{
                            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
                            try{draft.add(edit);dialog.dismiss();back.run();}
                            catch(IOException denied){value.setError(denied.getMessage());}
                        }).show();
            }catch(IOException denied){value.setError(denied.getMessage());}
        });
    }

    private void editStudioComparison(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(14),dp(6),dp(14),dp(6));
        boolean script=line.scriptOperand!=null;
        var branch=draft.branchDestination(line);
        body.addView(text(branch!=null?"Cambia operador, umbral y paso de destino en una sola edición. La variable no cambia."
                :script?"Cambia el operador y el umbral sin cambiar la variable ni el destino del salto."
                :"Cambia la comparación y su valor sin cambiar la variable ni el evento.",14));
        var modes=StudioRomDialogue.Comparison.values();
        var options=new android.widget.Spinner(this);
        options.setContentDescription("Operador de comparación");
        String[] names={"Igual (=)","Distinto (≠)","Mayor (>)","Menor (<)","Al menos (≥)","Como máximo (≤)"};
        var adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        options.setAdapter(adapter);options.setSelection(draft.comparison(line).ordinal());body.addView(options);
        EditText value=new EditText(this);
        value.setSingleLine(true);
        value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        value.setText(draft.text(line));value.setContentDescription("Valor de la condición");
        body.addView(value);
        EditText destination=new EditText(this);
        if(branch!=null){
            var operand=branch.scriptOperand;
            body.addView(text("Paso de destino: "+operand.firstDestination()+"–"+operand.destinationLimit(),14));
            destination.setSingleLine(true);
            destination.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            destination.setText(draft.text(branch));destination.setContentDescription("Paso de destino");
            body.addView(destination);
        }
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var builder=new AlertDialog.Builder(this).setTitle(script?"Condición de script":"Editar condición").setView(body)
                .setNegativeButton("Volver",(d,n)->back.run()).setPositiveButton("Vista previa",null);
        if(draft.comparison(line)!=line.comparison()||!draft.text(line).equals(line.original)
                ||branch!=null&&!draft.text(branch).equals(branch.original))
            builder.setNeutralButton("Restaurar original",(d,n)->{
                if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                try{
                    if(branch!=null)draft.applyBranch(draft.planBranch(line,line.comparison(),line.original,branch.original));
                    else draft.restore(line);
                    back.run();
                }catch(IOException denied){status.setText(denied.getMessage());}
            });
        var dialog=builder.create();
        dialog.setOnCancelListener(d->back.run());dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
            try{
                var mode=modes[options.getSelectedItemPosition()];
                if(branch!=null){
                    var edit=draft.planBranch(line,mode,value.getText().toString(),destination.getText().toString());
                    new AlertDialog.Builder(this).setTitle("Salto propuesto")
                            .setMessage("Variable "+mode.symbol+" "+edit.threshold+" → paso "+edit.target)
                            .setNegativeButton("Volver",null).setPositiveButton("Añadir al borrador",(d,n)->{
                                if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
                                try{draft.applyBranch(edit);dialog.dismiss();back.run();}
                                catch(IOException denied){destination.setError(denied.getMessage());}
                            }).show();
                    return;
                }
                var edit=draft.planComparison(line,mode,value.getText().toString());
                new AlertDialog.Builder(this).setTitle("Condición propuesta")
                        .setMessage("Variable "+mode.symbol+" "+edit.replacement)
                        .setNegativeButton("Volver",null).setPositiveButton("Añadir al borrador",(d,n)->{
                            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
                            try{draft.add(edit);dialog.dismiss();back.run();}
                            catch(IOException denied){value.setError(denied.getMessage());}
                        }).show();
            }catch(IOException denied){value.setError(denied.getMessage());}
        });
    }

    private void editStudioMusic(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line,StudioRomDialogue.Line partner){
        var score=line.musicLimit>0?line:partner;
        var playback=score==line?partner:line;
        var modes=StudioRomDialogue.MusicPlayback.values();
        String[] labels=java.util.Arrays.stream(modes).map(mode->mode.label).toArray(String[]::new);
        var container=new android.widget.LinearLayout(this);
        container.setOrientation(android.widget.LinearLayout.VERTICAL);
        var value=new android.widget.EditText(this);
        value.setHint("BPM|NOTA:PULSOS");
        value.setText(draft.text(score));
        container.addView(value);
        var selector=new android.widget.Spinner(this);
        selector.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels));
        selector.setSelection(java.util.Arrays.asList(labels).indexOf(draft.text(playback)));
        container.addView(selector);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var dialog=new AlertDialog.Builder(this).setTitle("Secuencia y reproducción musical")
                .setView(container).setNegativeButton("Volver",(d,i)->back.run())
                .setPositiveButton("Añadir al borrador",null).create();
        dialog.setOnCancelListener(d->back.run());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
            try{
                draft.replaceMusic(line,modes[selector.getSelectedItemPosition()],value.getText().toString());
                dialog.dismiss();back.run();
            }catch(IOException denied){value.setError(denied.getMessage());}
        });
    }

    private void chooseStudioFlagMode(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        var modes=StudioRomDialogue.FlagMode.values();
        String[] labels={"Activar · siempre deja la bandera encendida","Alternar · invierte su estado"};
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var dialog=new AlertDialog.Builder(this).setTitle("Bandera del evento")
                .setSingleChoiceItems(labels,draft.flagMode(line).ordinal(),(picker,i)->{
                    if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                    try{
                        var selected=modes[i];
                        if(selected==line.flagMode)draft.restore(line);
                        else if(selected!=draft.flagMode(line))draft.add(draft.planFlag(line,selected));
                        picker.dismiss();back.run();
                    }catch(IOException denied){status.setText(denied.getMessage());}
                }).setNegativeButton("Volver",(d,i)->back.run()).create();
        dialog.setOnCancelListener(d->back.run());
        dialog.show();
    }

    private void chooseStudioScriptFlag(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var modes=StudioRomDialogue.ScriptFlagMode.values();
        String[] labels={"Apagar","Encender","Alternar"};
        var dialog=new AlertDialog.Builder(this).setTitle("Operación de bandera en el script")
                .setSingleChoiceItems(labels,draft.scriptFlagMode(line).ordinal(),(picker,i)->{
                    if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                    try{
                        var selected=modes[i];
                        if(selected==line.originalScriptFlagMode())draft.restore(line);
                        else if(selected!=draft.scriptFlagMode(line))draft.add(draft.planScriptFlag(line,selected));
                        picker.dismiss();back.run();
                    }catch(IOException denied){status.setText(denied.getMessage());}
                }).setNegativeButton("Volver",(d,i)->back.run()).create();
        dialog.setOnCancelListener(d->back.run());
        dialog.show();
    }

    private void chooseStudioMovementTarget(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        var objects=line.moveObjects;
        int selected=0;
        int number=Integer.parseInt(draft.text(line));
        for(int i=0;i<objects.size();i++)if(objects.get(i).number()==number)selected=i;
        String[] labels=objects.stream().map(StudioRomDialogue.MovableObject::label).toArray(String[]::new);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var dialog=new AlertDialog.Builder(this).setTitle(line.removalTarget()?"Decoración que se retira":line.scriptMoveTarget()&&line.scriptOperand.spawnPosition()
                        ?"Objeto que se copia":line.scriptMoveTarget()&&line.scriptOperand.absolutePosition()
                        ?"Objeto que se recoloca":"Objeto que se mueve")
                .setSingleChoiceItems(labels,selected,(picker,i)->{
                    if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                    String chosen=Integer.toString(objects.get(i).number());
                    try{
                        if(chosen.equals(line.original))draft.restore(line);
                        else if(!chosen.equals(draft.text(line)))draft.add(draft.plan(line,chosen));
                        picker.dismiss();back.run();
                    }catch(IOException denied){status.setText(denied.getMessage());}
                }).setNegativeButton("Volver",(d,i)->back.run()).create();
        dialog.setOnCancelListener(d->back.run());
        dialog.show();
    }

    private void editStudioScriptMovement(StudioRomTerrain terrain,StudioRomDialogue source,
            StudioRomDialogue.Draft draft,StudioRomDialogue.Line line,StudioRomDialogue.Line partner){
        var target=line.scriptMoveTarget()?line:partner;
        var vector=target==line?partner:line;
        var objects=target.moveObjects;
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(14),dp(6),dp(14),dp(6));
        var picker=new android.widget.Spinner(this);
        picker.setContentDescription("Objeto del script");
        var labels=objects.stream().map(StudioRomDialogue.MovableObject::label).toArray(String[]::new);
        var adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        int selected=Integer.parseInt(draft.text(target));
        for(int i=0;i<objects.size();i++)if(objects.get(i).number()==selected)picker.setSelection(i);
        body.addView(picker);
        boolean relative=target.scriptOperand.relativeMovement();
        var coordinates=new EditText(this);
        coordinates.setSingleLine(true);coordinates.setText(draft.text(vector));
        coordinates.setContentDescription(relative?"Desplazamiento X, Y":"Posición X, Y");
        body.addView(text(relative?"Desplazamiento X, Y (px)":"Posición X, Y (px)",14));
        body.addView(coordinates);
        Runnable back=()->showStudioDialogues(terrain,source,draft);
        var builder=new AlertDialog.Builder(this)
                .setTitle(relative?"Mover objeto":target.scriptOperand.spawnPosition()?"Copiar objeto":"Recolocar objeto")
                .setView(body).setNegativeButton("Volver",(d,n)->back.run()).setPositiveButton("Vista previa",null);
        if(!draft.text(target).equals(target.original)||!draft.text(vector).equals(vector.original))
            builder.setNeutralButton("Restaurar original",(d,n)->{
                if(!terrainCurrent(terrain)||draft!=dialogueDraft)return;
                try{draft.applyMovement(draft.planMovement(line,target.original,vector.original));back.run();}
                catch(IOException denied){status.setText(denied.getMessage());}
            });
        var dialog=builder.create();
        dialog.setOnCancelListener(d->back.run());dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
            try{
                var object=objects.get(picker.getSelectedItemPosition());
                var edit=draft.planMovement(line,Integer.toString(object.number()),coordinates.getText().toString());
                new AlertDialog.Builder(this).setTitle("Movimiento propuesto")
                        .setMessage(object.label()+" · "+edit.coordinates+" px")
                        .setNegativeButton("Volver",null).setPositiveButton("Añadir al borrador",(d,n)->{
                            if(!terrainCurrent(terrain)||draft!=dialogueDraft||!dialog.isShowing())return;
                            try{draft.applyMovement(edit);dialog.dismiss();back.run();}
                            catch(IOException denied){coordinates.setError(denied.getMessage());}
                        }).show();
            }catch(IOException denied){coordinates.setError(denied.getMessage());}
        });
    }

    private void editStudioDialogue(StudioRomTerrain terrain,StudioRomDialogue source,
                                    StudioRomDialogue.Draft draft,StudioRomDialogue.Line line){
        if(!terrainCurrent(terrain))return;
        if(line.scriptOperand!=null&&line.scriptOperand.flagState()){chooseStudioScriptFlag(terrain,source,draft,line);return;}
        if(line.scriptMode()!=null){editStudioScriptMode(terrain,source,draft,line);return;}
        if(line.variableMode()!=null){editStudioVariable(terrain,source,draft,line);return;}
        var musicPartner=draft.musicPartner(line);
        if(musicPartner!=null){editStudioMusic(terrain,source,draft,line,musicPartner);return;}
        if(line.flagMode!=null){chooseStudioFlagMode(terrain,source,draft,line);return;}
        var movementPartner=draft.movementPartner(line);
        if(movementPartner!=null){editStudioScriptMovement(terrain,source,draft,line,movementPartner);return;}
        if(line.movementTarget()){chooseStudioMovementTarget(terrain,source,draft,line);return;}
        if(line.comparison()!=null){editStudioComparison(terrain,source,draft,line);return;}
        if(line.choicePrompt()||line.scriptItemName()){
            editStudioGroupedFields(terrain,source,draft,line);return;
        }
        if(line.sceneJump()){chooseStudioDialogueScene(terrain,source,draft,line);return;}
        if(line.buttonBinding()){chooseStudioDialogueButton(terrain,source,draft,line);return;}
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(14),dp(6),dp(14),dp(6));
        if(line.sampleWaveform())
            body.addView(text("32 muestras hexadecimales de 4 bits (0–9, A–F), en orden de reproducción. Se conservan la frecuencia, la duración y el activador.",14));
        else if(line.musicLimit>0)
            body.addView(text("Ejemplo: 120|C4:1,R:1,G4:2. R es silencio. Hasta "+line.musicLimit+" notas; el canal y la repetición no cambian.",14));
        else if(line.scriptOperand!=null&&line.scriptOperand.absolutePosition())
            body.addView(text(line.scriptOperand.label()+" · Escribe X, Y en píxeles: X 0–"+line.movement.maxX()
                    +", Y 0–"+line.movement.maxY()+". "+(line.scriptOperand.spawnPosition()
                            ?"Se conserva el objeto original. Solo cambia dónde aparece la copia.":"El objeto no cambia."),14));
        else if(line.scriptOperand!=null&&line.scriptOperand.relativeMovement())
            body.addView(text(line.scriptOperand.label()+" · Escribe X, Y de −128 a 127 píxeles por eje. Esta edición no modifica el objeto seleccionado.",14));
        else if(line.movement!=null)            body.addView(text("Desplazamiento X, Y (píxeles). Los negativos mueven a izquierda o arriba. El motor aplica sus límites de movimiento normales.",14));
        else if(line.tone!=null)
            body.addView(text(line.tone.min+"–"+line.tone.max+" "+line.tone.unit+". El activador y la condición se conservan."
                    +(line.tone.sample()?" La forma de onda no cambia.":"")
                    +(line.tone.frequency()?" La vista previa muestra la frecuencia nominal codificada.":""),14));
        else if(line.scriptItemName())
            body.addView(text("Elige qué objeto entrega este paso. Hasta "+draft.limit(line)
                    +" caracteres según el espacio del script. No cambia la cantidad ni se renombran otros eventos.",14));
        else if(line.scriptOperand!=null&&line.scriptOperand.item()!=null)
            body.addView(text("Cantidad de "+draft.scriptGrantItem(line)+" (1–32767). Se conservan el objeto, la condición y el disparador.",14));
        else if(line.scriptOperand!=null&&line.scriptOperand.jumpDestination())
            body.addView(text(line.scriptOperand.label()+" · Elige un paso posterior: "+line.scriptOperand.firstDestination()+" a "+line.scriptOperand.destinationLimit()+"."
                    +(line.scriptOperand.comparator()!=null?" Se conserva la comparación.":""),14));
        else if(line.scriptOperand!=null)
            body.addView(text(line.scriptOperand.label()+" · Entero de −32768 a 32767. Se conservan la operación, la variable y el disparador."
                    +(line.scriptOperand.comparator()!=null?" No cambia el destino del salto.":""),14));
        else if(line.classicBattle)
            body.addView(text("Vida rival (1–99), ataque propio (1–30), ataque rival (1–99). Escribe los tres separados por comas.",14));
        else if(line.itemEffect)
            body.addView(text("Al usar "+line.item+" se consume una unidad y se suma este valor a su variable (−32768 a 32767).",14));
        else if(line.item!=null)
            body.addView(text("Cantidad de 1 a 99. El objeto, el activador y la condición no cambian.",14));
        else if(line.variableAction!=null)
            body.addView(text(line.variableAction+" · entero de -32768 a 32767. Se conserva la variable y el disparador.",14));
        else if(line.conditionOperator!=null)
            body.addView(text("Variable "+line.conditionOperator+" valor · entero de -32768 a 32767. No cambia la variable ni el operador.",14));
        else body.addView(text("Hasta "+draft.limit(line)+" letras, números o espacios. El juego los muestra en mayúsculas y sin acentos.",14));
        EditText input=new EditText(this);
        input.setSingleLine(true);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(
                line.sampleWaveform()?32:line.scriptItemName()?Math.max(1,draft.limit(line)):200)});
        if(line.scriptOperand!=null&&line.scriptOperand.item()!=null)input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        else if(line.signedNumber())input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        else if(line.tone!=null||line.item!=null)input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        boolean absolutePosition=line.scriptOperand!=null&&line.scriptOperand.absolutePosition();
        input.setText(draft.text(line));input.setContentDescription(line.sampleWaveform()?"Forma de onda PCM":line.scriptItemName()?"Objeto que se entrega":line.musicLimit>0?"Secuencia musical":line.movement!=null?(absolutePosition?"Posición X, Y":"Desplazamiento X, Y"):line.classicBattle?"Vida rival, ataque propio y ataque rival":line.itemEffect?"Efecto de "+line.item:line.item!=null?"Cantidad de "+line.item:line.scriptOperand!=null&&line.scriptOperand.item()!=null?"Cantidad de "+draft.scriptGrantItem(line):line.numeric()?"Nuevo valor numérico":"Nuevo texto del diálogo");body.addView(input);
        AlertDialog editor=new AlertDialog.Builder(this).setTitle(line.sampleWaveform()?"Editar forma de onda PCM":line.scriptItemName()?"Objeto que se entrega":line.musicLimit>0?"Editar secuencia musical":line.movement!=null?(absolutePosition?(line.scriptOperand.spawnPosition()?"Posición de la copia":"Posición del objeto"):"Desplazamiento del objeto"):line.tone!=null?line.tone.label:line.scriptOperand!=null?"Operando de script":line.classicBattle?"Valores del combate":line.itemEffect?"Efecto de "+line.item:line.item!=null?"Cantidad de "+line.item:line.variableAction!=null?line.variableAction:line.conditionOperator!=null?"Editar condición":"Editar diálogo").setView(body)
                .setNegativeButton("Volver",(d,n)->showStudioDialogues(terrain,source,draft))
                .setPositiveButton("Vista previa",null).create();
        editor.setOnCancelListener(d->showStudioDialogues(terrain,source,draft));
        if(!draft.text(line).equals(line.original))editor.setButton(AlertDialog.BUTTON_NEUTRAL,"Restaurar original",(d,n)->{
            if(!terrainCurrent(terrain))return;
            try{draft.restore(line);showStudioDialogues(terrain,source,draft);}
            catch(IOException denied){status.setText(denied.getMessage());}
        });
        editor.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!terrainCurrent(terrain)||!editor.isShowing())return;
            try{
                StudioRomDialogue.Edit edit=draft.plan(line,input.getText().toString());
                new AlertDialog.Builder(this).setTitle(line.sampleWaveform()?"Forma de onda propuesta":line.musicLimit>0?"Secuencia propuesta":line.movement!=null?(absolutePosition?"Posición propuesta":"Desplazamiento propuesto"):(line.numeric()||line.classicBattle)?"Valor propuesto":"Así se verá el texto")
                        .setMessage(line.movement!=null?edit.replacement+" px":line.tone!=null?edit.replacement+" "+line.tone.unit:line.itemEffect?line.item+" · cambio de variable: "+edit.replacement:line.item!=null?line.item+" × "+edit.replacement:line.variableAction!=null?line.variableAction+": "+edit.replacement
                                :line.conditionOperator==null?edit.replacement:"Variable "+line.conditionOperator+" "+edit.replacement)
                        .setNegativeButton("Volver",null)
                        .setPositiveButton("Añadir al borrador",(p,n)->{
                            if(!terrainCurrent(terrain)||!editor.isShowing())return;
                            try{
                                draft.add(edit);editor.dismiss();showStudioDialogues(terrain,source,draft);
                            }catch(IOException denied){input.setError(denied.getMessage());}
                        }).show();
            }catch(IOException denied){input.setError(denied.getMessage());}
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
                    presentMapCatalog(base,all);
                });
            } catch (IOException problem) {
                mapCatalogError(base,problem);
            }
        });
    }

    private void presentMapCatalog(File base,List<FireRedMapCatalog.Entry> all) {
        presentMapCatalog(base,all,FireRedMapCatalog.Filter.ALL);
    }

    private void presentMapCatalog(File base,List<FireRedMapCatalog.Entry> all,FireRedMapCatalog.Filter filter) {
        if(closed||busy||base!=original)return;
        var visible=filter.select(all);
        java.util.LinkedHashMap<Integer,List<FireRedMapCatalog.Entry>> byGroup=new java.util.LinkedHashMap<>();
        for(FireRedMapCatalog.Entry e:visible)
            byGroup.computeIfAbsent(e.group,key->new ArrayList<>()).add(e);
        List<Integer> groups=new ArrayList<>(byGroup.keySet());
        CharSequence[] rows=new CharSequence[groups.size()];
        for(int i=0;i<groups.size();i++){
            int g=groups.get(i); rows[i]="Grupo "+g+" · "+byGroup.get(g).size()+" mapas";
        }
        String heading=filter==FireRedMapCatalog.Filter.ALL?all.size()+" mapas · Rojo Fuego":
                visible.size()+" de "+all.size()+" mapas · "+filter.label;
        var dialog=new AlertDialog.Builder(this).setTitle(heading);
        if(rows.length==0)dialog.setMessage("No hay mapas con ese tipo de registro estático.");
        else dialog.setItems(rows,(d,i)->{
            if(closed||busy||base!=original)return;
            List<FireRedMapCatalog.Entry> maps=byGroup.get(groups.get(i));
            CharSequence[] labels=new CharSequence[maps.size()];
            for(int j=0;j<maps.size();j++)labels[j]=maps.get(j).label();
            new AlertDialog.Builder(this).setTitle(rows[i]).setItems(labels,(mapDialog,j)->{
                if(closed||busy||base!=original)return;
                FireRedMapCatalog.Entry e=maps.get(j);
                // Browse the whole catalog after opening a filtered map.
                showMapStructure(base,RomMapNavigation.start(all,e),null);
            }).setNegativeButton("Volver",(mapDialog,n)->presentMapCatalog(base,all,filter)).show();
        });
        dialog.setNeutralButton("Ir a mapa por ID",(d,i)->showMapIdLookup(base,all))
            .setPositiveButton("Filtrar",(d,i)->chooseMapCatalogFilter(base,all,filter))
            .setNegativeButton("Cerrar",null).show();
    }

    private void chooseMapCatalogFilter(File base,List<FireRedMapCatalog.Entry> all,FireRedMapCatalog.Filter active) {
        if(closed||busy||base!=original)return;
        var filters=FireRedMapCatalog.Filter.values();
        CharSequence[] labels=new CharSequence[filters.length];
        for(int i=0;i<labels.length;i++)labels[i]=filters[i].label+" · "+filters[i].select(all).size();
        new AlertDialog.Builder(this).setTitle("Filtrar por registros estáticos")
            .setSingleChoiceItems(labels,active.ordinal(),(choice,i)->{
                if(closed||busy||base!=original){choice.dismiss();return;}
                choice.dismiss();
                presentMapCatalog(base,all,filters[i]);
            }).setNegativeButton("Volver",(choice,n)->presentMapCatalog(base,all,active)).show();
    }

    private void showMapIdLookup(File base,List<FireRedMapCatalog.Entry> all) {
        if(closed||busy||base!=original)return;
        LinearLayout fields=new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText group=new EditText(this), map=new EditText(this);
        group.setHint("Grupo"); map.setHint("Mapa");
        for(EditText field:new EditText[]{group,map}){
            field.setSingleLine(true);
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            fields.addView(field,new LinearLayout.LayoutParams(-1,-2));
        }
        var dialog=new AlertDialog.Builder(this).setTitle("Ir a mapa por ID").setView(fields)
            .setNegativeButton("Volver al catálogo",(d,n)->{
                presentMapCatalog(base,all);
            }).setPositiveButton("Abrir",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(closed||busy||base!=original||!dialog.isShowing())return;
            int g=studio.gba.core.RomMapId.parse(group.getText().toString());
            int m=studio.gba.core.RomMapId.parse(map.getText().toString());
            group.setError(g<0?"Grupo: usa un número de 0 a 255":null);
            map.setError(m<0?"Mapa: usa un número de 0 a 255":null);
            if(g<0||m<0)return;
            var entry=studio.gba.core.RomMapId.find(all,g,m);
            if(entry==null){map.setError("Ese mapa no está en el grupo "+g);return;}
            dialog.dismiss();
            showMapStructure(base,RomMapNavigation.start(all,entry),null);
        });
    }

    private void showMapStructure(File base,RomMapNavigation navigation,AlertDialog previous) {
        showMapStructure(base,navigation,previous,null);
    }

    private void showMapStructure(File base,RomMapNavigation navigation,AlertDialog previous,
                                  RomMapNavigation.Warp arrival) {
        showMapStructure(base,navigation,previous,arrival,null);
    }

    private void showMapStructure(File base,RomMapNavigation navigation,AlertDialog previous,
                                  RomMapNavigation.Warp arrival,studio.gba.core.RomMapLayoutIndex.Peer terrain) {
        showMapStructure(base,navigation,previous,arrival,terrain,null);
    }

    private void showMapStructure(File base,RomMapNavigation navigation,AlertDialog previous,
                                  RomMapNavigation.Warp arrival,studio.gba.core.RomMapLayoutIndex.Peer terrain,
                                  TileRectangle border) {
        showMapStructure(base,navigation,previous,arrival,terrain,border,null);
    }

    private void showMapStructure(File base,RomMapNavigation sourceNavigation,AlertDialog previous,
                                  RomMapNavigation.Warp arrival,studio.gba.core.RomMapLayoutIndex.Peer terrain,
                                  TileRectangle border,RomMapNavigation.CloneLink clone) {
        if(closed||base!=original||busy||(previous!=null&&!previous.isShowing()))return;
        FireRedMapCatalog.Entry chosen=clone==null?sourceNavigation.current:clone.target;
        controls(true);
        worker.execute(()->{
            try {
                FireRedMapCatalog.MapView view=FireRedMapCatalog.open(base,chosen.group,chosen.map);
                var cloneArrival=clone==null?null:sourceNavigation.cloneTarget(clone,view);
                if(clone!=null&&cloneArrival==null)
                    throw new IOException("El destino del clon no coincide con un objeto único del mapa.");
                var navigation=cloneArrival==null?sourceNavigation:cloneArrival.navigation;
                var cloneLinks=navigation.cloneLinks(view);
                var headerPeers=navigation.sharedHeaderTargets();
                var mapDirectoryAliases=navigation.mapDirectoryAliases();
                var connectionListPeers=navigation.sharedConnectionLists();
                var connectionGrids=navigation.connectionGridOverlaps();
                var mapMetadata=navigation.mapMetadataOverlaps();
                RomMapNavigation.Arrival landing=arrival==null?null:navigation.arrival(arrival,view);
                if(arrival!=null&&landing==null)
                    throw new IOException("La casilla de llegada no está confirmada.");
                var connectionReferences=navigation.connectionReferences();
                var sharedTerrain=navigation.layoutPeers();
                var incomingReferences=navigation.incomingReferences(view);
                var incoming=new ArrayList<RomMapNavigation.IncomingWarp>();
                for(var row:incomingReferences)if(row.confirmed()!=null)incoming.add(row.confirmed());
                var outgoing=navigation.outgoingWarps(view);
                var warps=navigation.warps(view);
                var events=new studio.gba.core.RomMapEventInspector(view.structure);
                runOnUiThread(()->{
                    if(closed||base!=original)return;
                    controls(false);
                    if(previous!=null&&!previous.isShowing())return;
                    LinearLayout body=new LinearLayout(this);
                    body.setOrientation(LinearLayout.VERTICAL);
                    body.setPadding(dp(12),dp(8),dp(12),dp(8));
                    FireRedMapCatalog.Entry e=view.entry;
                    body.addView(text("Solo lectura · disposición "+e.layoutId+" · "+e.links.size()+" conexiones",14));
                    String originalDetail=e.objects+" objetos · "+e.warps+" accesos · "
                        +(e.coordinateEvents+e.backgroundEvents)+" eventos";
                    TextView detail=text(originalDetail,13);
                    detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    PixelCanvasView canvas=new PixelCanvasView(this);
                    body.addView(canvas,new LinearLayout.LayoutParams(-1,-2));
                    body.addView(detail);
                    ScrollView area=new ScrollView(this);
                    area.addView(body);
                    AlertDialog mapDialog=new AlertDialog.Builder(this).setTitle(e.label()).setView(area)
                        .setPositiveButton("Cerrar",null).create();

                    Button provenance=new Button(this);
                    provenance.setText("Estructura reconocida en la ROM");
                    provenance.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        new AlertDialog.Builder(this).setTitle("Estructura reconocida · Solo lectura")
                            .setMessage(String.join("\n",e.provenance())+"\n\n"
                                +"Son rangos de registros validados, no todos los datos del mapa. "
                                +"El contenido de los scripts no se ejecuta ni se muestra aquí. Esto no recupera código fuente "
                                +"ni significa que estos datos se puedan editar.")
                            .setPositiveButton("Volver al mapa",null).show();
                    });
                    body.addView(provenance);
                    if(e.mapScripts){
                        Button scripts=new Button(this);
                        scripts.setText("Cuándo se llaman los scripts");
                        scripts.setOnClickListener(v->showImportedMapScripts(base,e.group,e.map,mapDialog,scripts));
                        body.addView(scripts);
                    }

                    if(!mapDirectoryAliases.isEmpty()){
                        Button aliases=new Button(this);
                        aliases.setText("Otros mapas con la misma cabecera ("+mapDirectoryAliases.size()+")");
                        aliases.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var labels=mapDirectoryAliases.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Entradas del directorio · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    showMapStructure(base,navigation.inspectMapDirectoryAlias(mapDirectoryAliases.get(i)),mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(aliases);
                    }
                    Button resources=new Button(this);
                    resources.setText("Recursos gráficos compartidos");
                    resources.setOnClickListener(v->showMapTilesetUses(base,navigation,mapDialog));
                    body.addView(resources);
                    var overlappingHeaders=navigation.tilesetHeaderOverlaps();
                    if(!overlappingHeaders.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cabeceras gráficas solapadas ("+overlappingHeaders.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var rows=overlappingHeaders.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Solapamiento parcial de cabeceras · Solo lectura")
                                .setItems(rows,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    showMapStructure(base,navigation.inspectTilesetHeaderOverlap(overlappingHeaders.get(i)),mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var headerTerrain=navigation.tilesetTerrainOverlaps();
                    if(!headerTerrain.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cabeceras gráficas, terreno y borde ("+headerTerrain.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=headerTerrain.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectTilesetTerrainOverlap(headerTerrain.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var headerMetadata=navigation.tilesetMetadataOverlaps();
                    if(!headerMetadata.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cabeceras gráficas, mapas y disposiciones solapados ("+headerMetadata.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=headerMetadata.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectTilesetMetadataOverlap(headerMetadata.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var headerEvents=navigation.tilesetEventOverlaps();
                    if(!headerEvents.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cabeceras gráficas y eventos ("+headerEvents.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=headerEvents.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectTilesetEventOverlap(headerEvents.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var borderPeers=navigation.borderPeers();
                    Button borderPattern=new Button(this);
                    borderPattern.setText("Patrón de borde ("+e.border.width+" × "+e.border.height+")"
                        +(borderPeers.isEmpty()?"":" · Compartido"));
                    borderPattern.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        StringBuilder words=new StringBuilder();
                        for(int y=0;y<e.border.height;y++){
                            if(y>0)words.append('\n');
                            for(int x=0;x<e.border.width;x++){
                                if(x>0)words.append("  ");
                                words.append(String.format(java.util.Locale.ROOT,"%04X",e.border.wordAt(x,y)));
                            }
                        }
                        TextView grid=text(words.toString(),14);
                        grid.setTypeface(android.graphics.Typeface.MONOSPACE);
                        grid.setPadding(dp(16),dp(12),dp(16),dp(12));
                        android.widget.HorizontalScrollView across=new android.widget.HorizontalScrollView(this);
                        across.addView(grid);
                        ScrollView down=new ScrollView(this);
                        down.addView(across);
                        var borderDialog=new AlertDialog.Builder(this)
                            .setTitle("Patrón de borde · Valores hexadecimales")
                            .setView(down).setPositiveButton("Volver al mapa",null);
                        if(!borderPeers.isEmpty())borderDialog.setNeutralButton("Otros mapas ("+borderPeers.size()+")",
                            (dialog,which)->{
                                if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                String[] labels=borderPeers.stream().map(row->row.label()).toArray(String[]::new);
                                new AlertDialog.Builder(this).setTitle("Bordes compartidos · Solo lectura")
                                    .setItems(labels,(picker,i)->{
                                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                        showMapStructure(base,navigation.inspectBorderPeer(borderPeers.get(i)),mapDialog);
                                    }).setNegativeButton("Volver al mapa",null).show();
                            });
                        borderDialog.show();
                    });
                    body.addView(borderPattern);
                    var borderTerrain=navigation.borderTerrainOverlaps();
                    if(!borderTerrain.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Borde y terreno solapados ("+borderTerrain.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=borderTerrain.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectBorderTerrainOverlap(borderTerrain.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    if(!connectionGrids.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Conexiones y cuadrículas solapadas ("+connectionGrids.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=connectionGrids.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectConnectionGridOverlap(connectionGrids.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    if(!mapMetadata.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cabeceras de mapa o disposición y cuadrículas solapadas ("+mapMetadata.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=mapMetadata.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectMapMetadataOverlap(mapMetadata.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var metadataEvents=navigation.metadataEventOverlaps();
                    if(!metadataEvents.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cabeceras y disposiciones solapadas con eventos ("+metadataEvents.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=metadataEvents.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectMetadataEventOverlap(metadataEvents.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var gridEvents=navigation.gridEventOverlaps();
                    if(!gridEvents.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Cuadrículas y eventos solapados ("+gridEvents.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=gridEvents.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectGridEventOverlap(gridEvents.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var eventOverlaps=navigation.eventOverlaps();
                    if(!eventOverlaps.isEmpty()){
                        Button sharedEvents=new Button(this);
                        sharedEvents.setText("Solapes en tablas de eventos ("+eventOverlaps.size()+")");
                        sharedEvents.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=new String[eventOverlaps.size()];
                            for(int i=0;i<labels.length;i++)labels[i]=eventOverlaps.get(i).label();
                            new AlertDialog.Builder(this).setTitle("Bytes de eventos · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectEventOverlap(eventOverlaps.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(sharedEvents);
                    }
                    if(!headerPeers.isEmpty()){
                        Button sharedHeaders=new Button(this);
                        sharedHeaders.setText("Referencias compartidas ("+headerPeers.size()+")");
                        sharedHeaders.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=headerPeers.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Punteros de cabecera · Solo lectura")
                                .setItems(labels,(picker,i)->showMapStructure(base,
                                    navigation.inspectHeaderPeer(headerPeers.get(i)),mapDialog))
                                .setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(sharedHeaders);
                    }
                    if(!cloneLinks.isEmpty()){
                        Button clones=new Button(this);
                        clones.setText("Destinos de clones ("+cloneLinks.size()+")");
                        clones.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=new String[cloneLinks.size()];
                            for(int i=0;i<labels.length;i++)labels[i]=cloneLinks.get(i).label();
                            new AlertDialog.Builder(this).setTitle("Clones · Solo registros del mapa")
                                .setItems(labels,(picker,i)->showMapStructure(base,navigation,mapDialog,
                                    null,null,null,cloneLinks.get(i)))
                                .setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(clones);
                    }
                    var selection=new studio.gba.core.RomMapEventAreaSelection(events,incoming);
                    Button outgoingReport=new Button(this);
                    var connections=navigation.connections();
                    Button travel=new Button(this);
                    var incomingConnections=navigation.incomingConnections();
                    Button origins=new Button(this);
                    String allOrigins="Conexiones hacia aquí ("+incomingConnections.size()+")";
                    origins.setText(allOrigins);
                    travel.setText("Mapas conectados ("+connections.size()+")");
                    Button common=new Button(this);
                    common.setText("Terreno compartido ("+sharedTerrain.size()+")");
                    Button inspectArea=new Button(this);inspectArea.setText("Inspeccionar área");
                    Button areaEvents=new Button(this);areaEvents.setVisibility(View.GONE);
                    Button areaTerrain=new Button(this);areaTerrain.setVisibility(View.GONE);
                    Button areaIncoming=new Button(this);areaIncoming.setVisibility(View.GONE);
                    Runnable clearSelection=()->{
                        selection.cancel();canvas.setRomAreaPreview(null);
                        inspectArea.setText("Inspeccionar área");
                        areaEvents.setVisibility(View.GONE);
                        areaTerrain.setVisibility(View.GONE);
                        areaIncoming.setVisibility(View.GONE);
                        outgoingReport.setText("Inspeccionar salidas ("+outgoing.size()+")");
                        travel.setText("Mapas conectados ("+connections.size()+")");
                        origins.setText(allOrigins);
                        common.setText("Terreno compartido ("+sharedTerrain.size()+")");
                    };
                    inspectArea.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        if(selection.active()){
                            clearSelection.run();
                            canvas.clearRomCellOutline();
                            detail.setText(originalDetail);
                        }else{
                            selection.begin();
                            canvas.setRomAreaPreview(null);
                            canvas.clearRomCellOutline();
                            detail.setText(selection.label());
                            inspectArea.setText("Quitar área");
                        }
                    });
                    if(!view.structure.overlays.isEmpty()){
                        var filters=studio.gba.core.RomMapOverlayFilter.values();
                        var activeFilter=new int[]{0};
                        Button markers=new Button(this);
                        int total=filters[0].visible(view.structure).size();
                        markers.setText("Marcadores: "+filters[0].label+" ("+total+")");
                        markers.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] options=new String[filters.length];
                            for(int i=0;i<filters.length;i++)options[i]=filters[i].label;
                            new AlertDialog.Builder(this).setTitle("Marcadores del mapa · Solo visual")
                                .setSingleChoiceItems(options,activeFilter[0],(picker,which)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing()){picker.dismiss();return;}
                                    activeFilter[0]=which;
                                    var filter=filters[which];
                                    int shown=canvas.setRomOverlayFilter(filter);
                                    markers.setText("Marcadores: "+filter.label+" ("+shown+")");
                                    picker.dismiss();
                                }).setNegativeButton("Cancelar",null).show();
                        });
                        body.addView(markers);
                    }
                    body.addView(inspectArea);
                    Button terrainProfile=new Button(this);
                    terrainProfile.setText("Perfil de altura y colisión");
                    terrainProfile.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        var captured=selection.complete()?selection.preview():null;
                        var profile=studio.gba.core.RomMapTerrainProfile.read(view.structure,captured);
                        new AlertDialog.Builder(this).setTitle(captured==null
                                ?"Perfil del mapa · Solo lectura":"Perfil del área · Solo lectura")
                            .setMessage(profile.summary()).setPositiveButton("Volver al mapa",null).show();
                    });
                    body.addView(terrainProfile);
                    if(view.entry.objects>0){
                        Button graphicsReferences=new Button(this);
                        graphicsReferences.setText("IDs gráficos de objetos");
                        graphicsReferences.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            long selectionRevision=selection.revision();
                            java.util.function.BooleanSupplier isCurrent=()->!closed&&!busy&&base==original
                                &&mapDialog.isShowing()&&selection.revision()==selectionRevision;
                            var refs=studio.gba.core.RomMapObjectGraphics.read(view.structure,captured);
                            var report=new AlertDialog.Builder(this)
                                .setTitle((captured==null?"Objetos del mapa":"Objetos del área")+" · Solo lectura")
                                .setNegativeButton("Volver al mapa",null);
                            if(refs.graphics.isEmpty())report.setMessage(refs.summary());
                            else report.setNeutralButton("Alcance",(d,i)->{
                                if(!isCurrent.getAsBoolean())return;
                                new AlertDialog.Builder(this).setTitle("Alcance del informe")
                                    .setMessage(refs.summary()).setPositiveButton("Volver al mapa",null).show();
                            }).setItems(refs.graphics.stream().map(g->g.label()).toArray(String[]::new),(d,i)->{
                                if(!isCurrent.getAsBoolean())return;
                                var graphic=refs.graphics.get(i);
                                new AlertDialog.Builder(this).setTitle(graphic.label()+" · Solo lectura")
                                    .setItems(graphic.occurrences.stream().map(o->o.label()).toArray(String[]::new),(list,pos)->{
                                        if(!isCurrent.getAsBoolean())return;
                                        var occurrence=graphic.occurrences.get(pos);
                                        if(canvas.outlineRomCell(occurrence.x,occurrence.y)){
                                            detail.setText(graphic.label()+"\n"+occurrence.label());
                                            area.smoothScrollTo(0,0);
                                        }
                                    }).setNegativeButton("Volver al mapa",null).show();
                            });
                            report.show();
                        });
                        body.addView(graphicsReferences);
                    }
                    if(view.entry.coordinateEvents>0||view.entry.objects>0
                            ||view.structure.overlays.stream().anyMatch(o->o.kind==studio.gba.core.RomMapView.OverlayKind.BACKGROUND
                                &&o.scriptReference!=null)){
                        Button scriptReferences=new Button(this);
                        scriptReferences.setText("Referencias de script");
                        scriptReferences.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            long selectionRevision=selection.revision();
                            java.util.function.BooleanSupplier isCurrent=()->!closed&&!busy&&base==original
                                &&mapDialog.isShowing()&&selection.revision()==selectionRevision;
                            var refs=studio.gba.core.RomMapCoordinateScripts.read(view.structure,captured,true);
                            var report=new AlertDialog.Builder(this).setTitle(captured==null
                                ?"Scripts del mapa · Solo lectura":"Scripts del área · Solo lectura")
                                .setNegativeButton("Volver al mapa",null);
                            if(refs.addresses.isEmpty())report.setMessage(refs.summary());
                            else report.setNeutralButton("Alcance",(d,i)->{
                                if(!isCurrent.getAsBoolean())return;
                                new AlertDialog.Builder(this).setTitle("Alcance del informe")
                                    .setMessage(refs.summary()).setPositiveButton("Volver",null).show();
                            }).setItems(refs.addresses.stream().map(a->a.label()).toArray(String[]::new),(d,i)->{
                                if(!isCurrent.getAsBoolean())return;
                                var address=refs.addresses.get(i);
                                new AlertDialog.Builder(this).setTitle(address.label())
                                    .setItems(address.occurrences.stream().map(o->o.label()).toArray(String[]::new),(list,pos)->{
                                        if(!isCurrent.getAsBoolean())return;
                                        var row=address.occurrences.get(pos);
                                        if(!row.canHighlight()){
                                            new AlertDialog.Builder(this).setTitle("Casilla sin confirmar")
                                                .setMessage(row.label()).setPositiveButton("Volver al mapa",null).show();
                                            return;
                                        }
                                        if(canvas.outlineRomCell(row.x,row.y)){
                                            detail.setText(address.label()+"\n"+row.label());
                                            area.smoothScrollTo(0,0);
                                        }
                                    }).setNeutralButton("Buscar en otros mapas",(list,pos)->{
                                        if(isCurrent.getAsBoolean())
                                            showImportedScriptCallers(base,e.group,e.map,address.value,mapDialog,scriptReferences,true);
                                    }).setNegativeButton("Volver al mapa",null).show();
                            });
                            report.show();
                        });
                        body.addView(scriptReferences);
                    }
                    if(view.entry.coordinateEvents>0){
                        Button triggers=new Button(this);
                        triggers.setText("Activadores de coordenadas");
                        triggers.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            long selectionRevision=selection.revision();
                            java.util.function.BooleanSupplier isCurrent=()->!closed&&!busy&&base==original
                                &&mapDialog.isShowing()&&selection.revision()==selectionRevision;
                            var groups=studio.gba.core.RomMapTriggerIndex.read(view.structure,captured);
                            var report=new AlertDialog.Builder(this).setTitle(captured==null
                                ?"Activadores del mapa · Solo lectura":"Activadores del área · Solo lectura")
                                .setNegativeButton("Volver al mapa",null);
                            if(groups.isEmpty())report.setMessage("No hay registros de coordenadas en esta vista.");
                            else report.setItems(groups.stream().map(g->g.label()).toArray(String[]::new),(d,i)->{
                                if(!isCurrent.getAsBoolean())return;
                                var group=groups.get(i);
                                new AlertDialog.Builder(this).setTitle(group.label())
                                    .setItems(group.rows().stream().map(r->r.label()).toArray(String[]::new),(list,pos)->{
                                        if(!isCurrent.getAsBoolean())return;
                                        var row=group.rows().get(pos);
                                        if(!row.canHighlight()){
                                            new AlertDialog.Builder(this).setTitle("Casilla sin confirmar")
                                                .setMessage(row.label()).setPositiveButton("Volver al mapa",null).show();
                                            return;
                                        }
                                        if(canvas.outlineRomCell(row.x(),row.y())){
                                            detail.setText(group.label()+"\n"+row.label());
                                            area.smoothScrollTo(0,0);
                                        }
                                    }).setNegativeButton("Volver al mapa",null).show();
                            }).setNeutralButton("Alcance",(d,i)->{
                                if(!isCurrent.getAsBoolean())return;
                                new AlertDialog.Builder(this).setTitle("Alcance del informe")
                                    .setMessage("Activador e índice son valores registrados; no confirman cuándo se activa el evento.")
                                    .setPositiveButton("Volver",null).show();
                            });
                            report.show();
                        });
                        body.addView(triggers);
                    }
                    body.addView(areaEvents);
                    body.addView(areaTerrain);
                    body.addView(areaIncoming);
                    java.util.function.Consumer<TileRectangle> inspectOwnership=captured->{
                        if(closed||busy||base!=original||!mapDialog.isShowing()||!selection.complete()
                                ||selection.preview()!=captured)return;
                        if(captured==null||(long)captured.rows()*captured.columns()
                                >FireRedMapCatalog.MAX_INSPECTED_TERRAIN_WORDS)return;
                        areaTerrain.setEnabled(false);
                        worker.execute(()->{
                            FireRedMapCatalog.TerrainAreaOwnership found=null;
                            try{found=FireRedMapCatalog.inspectTerrainAreaOwnership(base,e.group,e.map,captured);}
                            catch(IOException rejected){/* No informe parcial si cambió el catálogo. */}
                            var report=found;
                            runOnUiThread(()->{
                                areaTerrain.setEnabled(true);
                                if(closed||busy||base!=original||!mapDialog.isShowing()
                                        ||!selection.complete()||selection.preview()!=captured)return;
                                var dialog=new AlertDialog.Builder(this).setTitle("Uso de bytes · Solo lectura")
                                    .setNegativeButton("Volver al mapa",null);
                                if(report==null){dialog.setMessage("No se pudo comprobar esta selección.").show();return;}
                                String alcance="Solo se comprueban estructuras conocidas. Esto no autoriza editar.";
                                if(report.overlapping()==0){
                                    dialog.setMessage("Sin cruces detectados en "+report.inspected()
                                        +" casillas.\n\n"+alcance).show();
                                }else{
                                    java.util.function.BooleanSupplier current=()->!closed&&!busy&&base==original
                                        &&mapDialog.isShowing()&&selection.complete()&&selection.preview()==captured;
                                    java.util.function.BiConsumer<AlertDialog.Builder,List<FireRedMapCatalog.TerrainOverlapCell>> listCells=(list,cells)->{
                                        String[] labels=cells.stream().map(FireRedMapCatalog.TerrainOverlapCell::label).toArray(String[]::new);
                                        list.setItems(labels,(d,i)->{
                                            if(!current.getAsBoolean())return;
                                            var c=cells.get(i);
                                            if(canvas.outlineRomCell(c.x(),c.y())){
                                                detail.setText(labels[i]+" · Bytes compartidos.\n"+alcance);
                                                area.smoothScrollTo(0,0);
                                            }
                                        }).setNegativeButton("Volver al mapa",null).show();
                                    };
                                    dialog.setTitle(report.overlapping()+" de "+report.inspected()+" casillas comparten bytes")
                                        .setNeutralButton("Filtrar por estructura",(d,i)->{
                                            if(!current.getAsBoolean())return;
                                            var kinds=report.counts();
                                            String[] labels=kinds.stream().map(FireRedMapCatalog.TerrainOwnerCount::label).toArray(String[]::new);
                                            new AlertDialog.Builder(this)
                                                .setTitle("Por estructura · Una casilla puede contar en varios tipos")
                                                .setItems(labels,(picker,j)->{
                                                    if(!current.getAsBoolean())return;
                                                    var count=kinds.get(j);
                                                    listCells.accept(new AlertDialog.Builder(this).setTitle(count.label()+" · Solo lectura"),
                                                            report.cellsOf(count.kind()));
                                                }).setNeutralButton("Alcance",(picker,j)->new AlertDialog.Builder(this)
                                                    .setMessage(alcance).setPositiveButton("Volver",null).show())
                                                .setNegativeButton("Volver al mapa",null).show();
                                        });
                                    listCells.accept(dialog,report.cells());
                                }
                            });
                        });
                    };
                    areaIncoming.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        var captured=selection.preview();
                        var rows=selection.incomingRows();
                        if(captured==null||rows.isEmpty())return;
                        String[] labels=new String[rows.size()];
                        for(int i=0;i<labels.length;i++)labels[i]=rows.get(i).label();
                        new AlertDialog.Builder(this).setTitle("Accesos entrantes · Solo lectura")
                            .setItems(labels,(picker,i)->{
                                if(closed||busy||base!=original||!mapDialog.isShowing()
                                        ||selection.preview()!=captured)return;
                                var row=rows.get(i);
                                if(canvas.outlineRomCell(row.x,row.y)){
                                    detail.setText(labels[i]+"\n"+selection.label());
                                    area.smoothScrollTo(0,0);
                                }
                            }).setNegativeButton("Volver al mapa",null).show();
                    });
                    areaTerrain.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        var captured=selection.preview();
                        var rows=selection.terrainRows();
                        if(captured==null||rows.isEmpty())return;
                        String[] labels=new String[rows.size()];
                        for(int i=0;i<labels.length;i++)labels[i]=rows.get(i).label();
                        var terrainReport=new AlertDialog.Builder(this).setTitle("Terreno del área · Solo lectura");
                        if(selection.complete()&&(long)captured.rows()*captured.columns()
                                <=FireRedMapCatalog.MAX_INSPECTED_TERRAIN_WORDS)
                            terrainReport.setNeutralButton("Comprobar uso de bytes",(d,i)->inspectOwnership.accept(captured));
                        terrainReport.setItems(labels,(picker,i)->{
                                if(closed||busy||base!=original||!mapDialog.isShowing()
                                        ||selection.preview()!=captured)return;
                                var tile=rows.get(i);
                                java.util.function.IntConsumer focusVariant=j->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing()
                                            ||selection.preview()!=captured)return;
                                    var variant=tile.variants.get(j);
                                    java.util.function.BooleanSupplier isCurrent=()->!closed&&!busy
                                        &&base==original&&mapDialog.isShowing()&&selection.preview()==captured;
                                    java.util.function.Consumer<studio.gba.core.RomMapView.Cell> focusCell=cell->{
                                        if(isCurrent.getAsBoolean()&&canvas.outlineRomCell(cell.x,cell.y)){
                                            detail.setText("Metatile "+tile.local.metatileId+" · Casilla "+cell.x+", "+cell.y
                                                +"\n"+variant.label()+"\n"+selection.label());
                                            area.smoothScrollTo(0,0);
                                        }
                                    };
                                    if(variant.local.count==1){focusCell.accept(variant.local.first);return;}
                                    showRomVariantCells(selection,variant,0,isCurrent,focusCell);
                                };
                                if(tile.variants.size()==1){focusVariant.accept(0);return;}
                                String[] variants=new String[tile.variants.size()];
                                for(int j=0;j<variants.length;j++)variants[j]=tile.variants.get(j).label();
                                new AlertDialog.Builder(this)
                                    .setTitle("Metatile "+tile.local.metatileId+" · Variantes")
                                    .setItems(variants,(variantsDialog,j)->focusVariant.accept(j))
                                    .setNegativeButton("Volver al mapa",null).show();
                            }).setNegativeButton("Volver al mapa",null).show();
                    });
                    areaEvents.setOnClickListener(v->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        var captured=selection.preview();
                        var rows=selection.confirmedRows();
                        if(captured==null||rows.isEmpty())return;
                        String[] labels=new String[rows.size()];
                        for(int i=0;i<labels.length;i++)labels[i]=rows.get(i).label;
                        new AlertDialog.Builder(this).setTitle("Eventos confirmados del área")
                            .setItems(labels,(picker,i)->{
                                if(closed||busy||base!=original||!mapDialog.isShowing()
                                        ||selection.preview()!=captured)return;
                                var row=rows.get(i);
                                // Highlight only: the tap callback would start or clear a rectangle.
                                if(canvas.outlineRomCell(row.x,row.y)){
                                    detail.setText(row.label+"\n"+selection.label());
                                    area.smoothScrollTo(0,0);
                                }
                            }).setNegativeButton("Volver al mapa",null).show();
                    });
                    canvas.setRomMap(view.structure,null,cell->{
                        if(closed||busy||base!=original||!mapDialog.isShowing())return;
                        if(selection.capture(cell.x,cell.y)){
                            canvas.setRomAreaPreview(selection.preview());
                            detail.setText(selection.label());
                            int count=selection.confirmedRows().size();
                            areaEvents.setVisibility(count==0?View.GONE:View.VISIBLE);
                            if(count>0)areaEvents.setText("Ver eventos del área ("+count+")");
                            int tiles=selection.terrainRows().size();
                            areaTerrain.setVisibility(tiles==0?View.GONE:View.VISIBLE);
                            if(tiles>0)areaTerrain.setText("Ver terreno del área ("+tiles+")");
                            int arrivals=selection.incomingRows().size();
                            areaIncoming.setVisibility(arrivals==0?View.GONE:View.VISIBLE);
                            if(arrivals>0)areaIncoming.setText("Ver accesos entrantes ("+arrivals+")");
                            if(selection.preview()!=null&&selection.complete()){
                                var rectangle=selection.preview();
                                int departures=0;
                                for(var row:outgoing)if(row.inside(rectangle))departures++;
                                outgoingReport.setText("Inspeccionar salidas del área ("+departures+")");
                                int crossing=0;
                                for(var edge:connections)if(edge.targetBorderFor(rectangle)!=null)crossing++;
                                travel.setText("Conexiones del área ("+crossing+")");
                                int entering=0;
                                for(var link:incomingConnections)if(link.sourceBorderFor(rectangle)!=null)entering++;
                                origins.setText("Conexiones hacia el área ("+entering+")");
                                if(!sharedTerrain.isEmpty()){
                                    int aliases=navigation.layoutPeers(rectangle).size();
                                    common.setText("Terreno compartido del área ("+aliases+")");
                                }
                            }else{
                                    common.setText("Terreno compartido ("+sharedTerrain.size()+")");
                            }
                            return;
                        }
                        if(selection.active())clearSelection.run();
                        else canvas.setRomAreaPreview(null);
                        List<String> localEvents=events.details(cell.x,cell.y);
                        detail.setText(events.cellLabel(cell.x,cell.y)+"\nMetatile "+cell.metatileId+
                            " · Altura "+cell.elevation+" · Colisión "+cell.collision+
                            (localEvents.isEmpty()?"":"\n• "+String.join("\n• ",localEvents)));
                    });
                    if(!sharedTerrain.isEmpty()){
                        common.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            var peers=captured==null?sharedTerrain:navigation.layoutPeers(captured);
                            var report=new AlertDialog.Builder(this)
                                .setTitle(captured==null?"Terreno compartido":"Terreno compartido del área")
                                .setNegativeButton("Volver",null);
                            if(peers.isEmpty()){
                                report.setMessage("Ningún otro mapa usa los bytes de esta selección. Esto no autoriza una edición.");
                            }else{
                                String[] aliases=new String[peers.size()];
                                for(int i=0;i<aliases.length;i++)aliases[i]=peers.get(i).label();
                                report.setItems(aliases,(d,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing()
                                            ||(captured!=null&&selection.preview()!=captured))return;
                                    var peer=peers.get(i);
                                    showMapStructure(base,navigation.inspectLayoutPeer(peer),mapDialog,null,peer);
                                });
                            }
                            report.show();
                        });
                        body.addView(common);
                    }
                    if(!connections.isEmpty()){
                        travel.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            List<RomMapNavigation.Connection> edges=new ArrayList<>();
                            for(var edge:connections)if(captured==null||edge.targetBorderFor(captured)!=null)edges.add(edge);
                            var picker=new AlertDialog.Builder(this).setTitle(captured==null?"Conexiones del mapa":"Conexiones del área");
                            if(edges.isEmpty()){
                                picker.setMessage("La selección no toca el borde de una conexión lateral confirmada.");
                            }else{
                                String[] destinations=new String[edges.size()];
                                for(int i=0;i<destinations.length;i++)destinations[i]=edges.get(i).label();
                                picker.setItems(destinations,(dialog,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing()
                                            ||(captured!=null&&selection.preview()!=captured))return;
                                    var edge=edges.get(i);
                                    var boundary=edge.targetBorderFor(captured);
                                    RomMapNavigation next=navigation.follow(edge);
                                    if(next==navigation){
                                        clearSelection.run();
                                        canvas.setRomAreaPreview(boundary);
                                        detail.setText("Conexión al mismo mapa · "+edge.edgeSummary());
                                        area.smoothScrollTo(0,0);
                                    }else showMapStructure(base,next,mapDialog,null,null,boundary);
                                });
                            }
                            picker.setNegativeButton("Volver",null).show();
                        });
                        body.addView(travel);
                    }
                    var metadataConnections=navigation.metadataConnectionOverlaps();
                    if(!metadataConnections.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Conexiones y cabeceras de mapa o disposición solapadas ("+metadataConnections.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=metadataConnections.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectMetadataConnectionOverlap(metadataConnections.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var tilesetConnections=navigation.tilesetConnectionOverlaps();
                    if(!tilesetConnections.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Conexiones y cabeceras gráficas solapadas ("+tilesetConnections.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=tilesetConnections.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectTilesetConnectionOverlap(tilesetConnections.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    var connectionEvents=navigation.connectionEventOverlaps();
                    if(!connectionEvents.isEmpty()){
                        Button overlap=new Button(this);
                        overlap.setText("Conexiones y eventos solapados ("+connectionEvents.size()+")");
                        overlap.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=connectionEvents.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Mismos bytes · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var next=navigation.inspectConnectionEventOverlap(connectionEvents.get(i));
                                    if(next!=navigation)showMapStructure(base,next,mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(overlap);
                    }
                    if(!connectionListPeers.isEmpty()){
                        Button lists=new Button(this);
                        lists.setText("Listas de conexión compartidas ("+connectionListPeers.size()+")");
                        lists.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=connectionListPeers.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Registros compartidos · Solo lectura")
                                .setItems(labels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    showMapStructure(base,navigation.inspectConnectionListPeer(connectionListPeers.get(i)),mapDialog);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(lists);
                    }
                    if(!connectionReferences.isEmpty()){
                        Button report=new Button(this);
                        report.setText("Revisar conexiones ("+connectionReferences.size()+")");
                        report.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=connectionReferences.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Registros de conexión · Solo lectura")
                                .setItems(labels,(picker,index)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var row=connectionReferences.get(index);
                                    var message=new StringBuilder(labels[index]);
                                    for(var peer:connectionReferences){
                                        var shared=row.sharedOriginWith(peer);
                                        if(shared==null)continue;
                                        message.append("\nComparte borde con fila ").append(peer.slot+1)
                                            .append(": (").append(shared.left).append(", ").append(shared.top)
                                            .append(") – (").append(shared.right).append(", ").append(shared.bottom).append(")");
                                    }
                                    message.append("\nLa geometría no confirma qué camino toma el juego.");
                                    clearSelection.run();
                                    canvas.setRomAreaPreview(row.sourceBorder());
                                    detail.setText(message.toString());
                                    area.smoothScrollTo(0,0);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(report);
                    }
                    if(!incomingConnections.isEmpty()){
                        origins.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            List<RomMapNavigation.IncomingConnection> rows=new ArrayList<>();
                            for(var link:incomingConnections)
                                if(captured==null||link.sourceBorderFor(captured)!=null)rows.add(link);
                            var picker=new AlertDialog.Builder(this).setTitle(captured==null
                                ?"Orígenes de conexión · Solo lectura":"Orígenes del área · Solo lectura");
                            if(rows.isEmpty()){
                                picker.setMessage("El área no toca ningún borde lateral de llegada registrado.");
                            }else{
                                String[] labels=new String[rows.size()];
                                for(int i=0;i<labels.length;i++)
                                    labels[i]=rows.get(i).labelWithSharedArrival(rows,captured);
                                picker.setItems(labels,(dialog,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing()
                                            ||(captured!=null&&selection.preview()!=captured))return;
                                    var link=rows.get(i);
                                    var boundary=link.sourceBorderFor(captured);
                                    var origin=navigation.inspectOrigin(link);
                                    if(origin==navigation){
                                        clearSelection.run();
                                        canvas.setRomAreaPreview(boundary);
                                        detail.setText("Origen en este mapa · Solo geometría");
                                        area.smoothScrollTo(0,0);
                                    }else showMapStructure(base,origin,mapDialog,null,null,boundary);
                                });
                            }
                            picker.setNegativeButton("Volver",null).show();
                        });
                        body.addView(origins);
                    }
                    if(!incomingReferences.isEmpty()){
                        Button incomingReport=new Button(this);
                        incomingReport.setText("Revisar accesos entrantes ("+incoming.size()
                            +" confirmados / "+incomingReferences.size()+")");
                        incomingReport.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] labels=incomingReferences.stream().map(row->row.label()).toArray(String[]::new);
                            new AlertDialog.Builder(this).setTitle("Referencias entrantes del mapa · Solo lectura")
                                .setItems(labels,(picker,index)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var confirmed=incomingReferences.get(index).confirmed();
                                    if(confirmed==null){
                                        new AlertDialog.Builder(this).setTitle("Referencia sin ubicación confirmada")
                                            .setMessage(labels[index]).setPositiveButton("Volver al mapa",null).show();
                                        return;
                                    }
                                    clearSelection.run();
                                    canvas.outlineRomCell(confirmed.x,confirmed.y);
                                    detail.setText(labels[index]);
                                    area.smoothScrollTo(0,0);
                                }).setNegativeButton("Volver al mapa",null).show();
                        });
                        body.addView(incomingReport);
                    }
                    if(!outgoing.isEmpty()){
                        outgoingReport.setText("Inspeccionar salidas ("+outgoing.size()+")");
                        outgoingReport.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var rectangle=selection.complete()?selection.preview():null;
                            var rows=new java.util.ArrayList<String>();
                            for(var row:outgoing)if(rectangle==null||row.inside(rectangle))rows.add(row.label());
                            var dialog=new AlertDialog.Builder(this).setTitle("Salidas estáticas · Solo lectura")
                                .setPositiveButton("Volver al mapa",null);
                            if(rows.isEmpty())dialog.setMessage("Sin accesos salientes registrados en el área.");
                            else dialog.setItems(rows.toArray(new String[0]),(picker,i2)->{
                                if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                detail.setText(rows.get(i2));
                                area.smoothScrollTo(0,0);
                            });
                            dialog.show();
                        });
                        body.addView(outgoingReport);
                    }
                    if(!warps.isEmpty()){
                        Button follow=new Button(this);
                        follow.setText("Seguir un acceso ("+warps.size()+")");
                        follow.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            String[] rows=new String[warps.size()];
                            for(int i=0;i<rows.length;i++)rows[i]=warps.get(i).label();
                            new AlertDialog.Builder(this).setTitle("Destinos registrados · Solo lectura")
                                .setItems(rows,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing())return;
                                    var warp=warps.get(i);
                                    RomMapNavigation next=navigation.follow(warp);
                                    if(next==navigation){
                                        clearSelection.run();
                                        var exact=next.arrival(warp,view);
                                        if(showMapArrival(exact,events,canvas,detail))area.smoothScrollTo(0,0);
                                        else detail.setText("La casilla de llegada no está confirmada.");
                                    }else showMapStructure(base,next,mapDialog,warp);
                                }).setNegativeButton("Cancelar",null).show();
                        });
                        body.addView(follow);
                    }
                    RomMapNavigation back=navigation.back();
                    if(back!=null){
                        Button earlier=new Button(this);
                        earlier.setText("Volver a "+back.current.label());
                        earlier.setOnClickListener(v->showMapStructure(base,back,mapDialog));
                        body.addView(earlier);
                    }
                    RomMapView.OverlayKind[] types={RomMapView.OverlayKind.OBJECT, RomMapView.OverlayKind.WARP,
                        RomMapView.OverlayKind.COORDINATE, RomMapView.OverlayKind.BACKGROUND};
                    String[] names={"Objetos", "Accesos", "Disparadores", "Eventos de fondo"};
                    List<String> labels=new ArrayList<>();
                    List<List<studio.gba.core.RomMapEventInspector.PlacedEvent>> groups=new ArrayList<>();
                    for(int i=0;i<types.length;i++){
                        var rows=events.placed(types[i]);
                        if(rows.isEmpty())continue;
                        labels.add(names[i]+" ("+rows.size()+")");
                        groups.add(rows);
                    }
                    if(!groups.isEmpty()){
                        Button locate=new Button(this);
                        locate.setText("Localizar evento…");
                        locate.setOnClickListener(v->{
                            if(closed||base!=original||!mapDialog.isShowing())return;
                            new AlertDialog.Builder(this).setTitle("Tipo de evento")
                                .setItems(labels.toArray(new String[0]),(typesDialog,which)->{
                                    if(closed||base!=original||!mapDialog.isShowing())return;
                                    var group=groups.get(which);
                                    String[] rows=new String[group.size()];
                                    for(int i=0;i<rows.length;i++)rows[i]=group.get(i).label;
                                    new AlertDialog.Builder(this).setTitle(labels.get(which))
                                        .setItems(rows,(eventDialog,row)->{
                                            if(closed||base!=original||!mapDialog.isShowing())return;
                                            var target=group.get(row);
                                            clearSelection.run();
                                            if(canvas.focusRomCell(target.x,target.y))area.smoothScrollTo(0,0);
                                        }).setNegativeButton("Volver al mapa",null).show();
                                }).setNegativeButton("Cancelar",null).show();
                        });
                        body.addView(locate);
                    }
                    if(events.unresolvedCount()>0){
                        Button unresolved=new Button(this);
                        unresolved.setText("Revisar ubicaciones sin confirmar");
                        unresolved.setOnClickListener(v->{
                            if(closed||busy||base!=original||!mapDialog.isShowing())return;
                            var captured=selection.complete()?selection.preview():null;
                            var groupsByReason=events.unplacedGroups(captured);
                            var report = new AlertDialog.Builder(this)
                                .setTitle(captured==null?"Ubicaciones sin confirmar":"Ubicaciones sin confirmar del área")
                                .setNegativeButton("Volver al mapa",null);
                            if(groupsByReason.isEmpty()){
                                report.setMessage("No hay registros sin ubicación confirmada dentro de esta área.");
                            }else{
                                String[] reasonLabels=new String[groupsByReason.size()];
                                for(int i=0;i<reasonLabels.length;i++)reasonLabels[i]=groupsByReason.get(i).label();
                                report.setItems(reasonLabels,(picker,i)->{
                                    if(closed||busy||base!=original||!mapDialog.isShowing()
                                            ||(selection.complete()?selection.preview():null)!=captured)return;
                                    var group=groupsByReason.get(i);
                                    // Text only: an uncertain record is never focused or followed on the map.
                                    new AlertDialog.Builder(this).setTitle(group.label())
                                        .setItems(group.rows.toArray(new String[0]),null)
                                        .setNegativeButton("Volver al mapa",null).show();
                                });
                            }
                            report.show();
                        });
                        body.addView(unresolved);
                    }
                    mapDialog.show();
                    if(terrain!=null){
                        canvas.outlineRomCell(terrain.targetX,terrain.targetY);
                        detail.setText("Terreno compartido: "+terrain.sharedBytes/2+" celdas. Primera: "
                            +terrain.sourceX+", "+terrain.sourceY+" → "+terrain.targetX+", "+terrain.targetY
                            +". No es una conexión del juego.");
                    }
                    if(border!=null){
                        canvas.setRomAreaPreview(border);
                        detail.setText("Borde de la conexión · Solo geometría; no confirma paso.");
                    }
                    if(landing!=null)showMapArrival(landing,events,canvas,detail);
                    if(cloneArrival!=null&&canvas.focusRomCell(cloneArrival.cell.x,cloneArrival.cell.y)) {
                        int x=cloneArrival.cell.x,y=cloneArrival.cell.y;
                        detail.setText("Objeto "+clone.targetId+" · Destino estático del clon\n"
                            +events.cellLabel(x,y)+"\n"+originalDetail);
                    }
                    if(previous!=null)previous.dismiss();
                });
            } catch (IOException problem) {
                String message=error("No se abrió el mapa",problem);
                runOnUiThread(()->{
                    if(closed||base!=original)return;
                    controls(false);
                    if(previous!=null&&previous.isShowing()){
                        new AlertDialog.Builder(this).setTitle("No se abrió el destino")
                            .setMessage(message).setPositiveButton("Volver al mapa",null).show();
                    }else status.setText(message);
                });
            }
        });
    }

    private boolean showMapArrival(RomMapNavigation.Arrival arrival,
            studio.gba.core.RomMapEventInspector events,PixelCanvasView canvas,TextView detail) {
        String selected=arrival==null?null:arrival.describeIn(events);
        if(selected==null||!canvas.focusRomCell(arrival.cell.x,arrival.cell.y))return false;
        detail.setText(selected+"\n"+detail.getText());
        return true;
    }

    private void showImportedMapScripts(File base,int group,int map,AlertDialog origin,Button button){
        if(closed||busy||base!=original||!origin.isShowing())return;
        button.setEnabled(false);
        worker.execute(()->{
            studio.gba.core.FireRedMapScripts result=null;
            String failure=null;
            try{result=FireRedMapCatalog.inspectScripts(base,group,map);}
            catch(IOException problem){failure=problem.getMessage();}
            final var directory=result;
            final String reason=failure;
            runOnUiThread(()->{
                button.setEnabled(true);
                if(closed||base!=original||!origin.isShowing())return;
                var panel=new AlertDialog.Builder(this).setTitle(String.format(Locale.ROOT,
                    "Scripts · Grupo %d · mapa %d",group,map))
                    .setPositiveButton("Volver al mapa",null);
                if(directory==null){
                    panel.setMessage("No se reconoció la estructura. "+(reason==null?"":reason)).show();
                    return;
                }
                if(!directory.sharedBy.isEmpty()){
                    panel.setNeutralButton("Mapas que comparten la tabla",(dialog,index)->{
                        if(closed||base!=original||!origin.isShowing())return;
                        String[] maps=new String[directory.sharedBy.size()];
                        for(int i=0;i<maps.length;i++){
                            var peer=directory.sharedBy.get(i);
                            maps[i]=String.format(Locale.ROOT,"Grupo %d · mapa %d",peer.group(),peer.map());
                        }
                        new AlertDialog.Builder(this).setTitle("Misma dirección de tabla · Solo lectura")
                            .setItems(maps,(picker,i)->{
                                if(closed||base!=original||!origin.isShowing())return;
                                var peer=directory.sharedBy.get(i);
                                showImportedMapScripts(base,peer.group(),peer.map(),origin,button);
                            }).setNegativeButton("Volver",null).show();
                    });
                }
                if(directory.rows.isEmpty()){
                    panel.setMessage(directory.rootAddress==0?"No hay tabla de scripts.":"La tabla está vacía.").show();
                    return;
                }
                var destinations=directory.destinations();
                if(!destinations.isEmpty())panel.setNegativeButton("Destinos de script",(dialog,index)->{
                    if(closed||base!=original||!origin.isShowing())return;
                    String[] labels=destinations.stream().map(destination->String.format(Locale.ROOT,
                            "0x%08X · %d %s",destination.address(),destination.references().size(),
                            destination.references().size()==1?"referencia":"referencias")).toArray(String[]::new);
                    new AlertDialog.Builder(this).setTitle("Destinos de este mapa · Solo lectura")
                        .setItems(labels,(picker,i)->{
                            if(closed||base!=original||!origin.isShowing())return;
                            var destination=destinations.get(i);
                            StringBuilder detail=new StringBuilder();
                            for(var reference:destination.references()){
                                detail.append(String.format(Locale.ROOT,"%s · 0x%08X",
                                        reference.trigger().label,reference.recordAddress()));
                                if(reference.condition()!=null)detail.append(String.format(Locale.ROOT,
                                        " · 0x%04X / 0x%04X",reference.condition().leftOperand(),
                                        reference.condition().rightOperand()));
                                detail.append('\n');
                            }
                            detail.append("\nLa misma dirección no demuestra que se active ni muestra el código.");
                            new AlertDialog.Builder(this).setTitle(String.format(Locale.ROOT,"Script 0x%08X",destination.address()))
                                .setMessage(detail).setPositiveButton("Volver al mapa",null)
                                .setNeutralButton("Buscar en otros mapas",(d,n)->
                                        showImportedScriptCallers(base,group,map,destination.address(),origin,button)).show();
                        }).setNegativeButton("Volver al mapa",null).show();
                });
                String[] labels=new String[directory.rows.size()];
                for(int i=0;i<labels.length;i++){
                    var row=directory.rows.get(i);
                    labels[i]=row.trigger().label+(row.isConditionalTable()?" · "+row.conditions().size()+" condiciones":"");
                }
                panel.setItems(labels,(dialog,index)->{
                    if(closed||base!=original||!origin.isShowing())return;
                    var row=directory.rows.get(index);
                    StringBuilder detail=new StringBuilder(String.format(Locale.ROOT,
                        "Registro: 0x%08X%n%s: 0x%08X%n",row.recordAddress(),
                        row.isConditionalTable()?"Tabla de condiciones":"Dirección del script",row.targetAddress()));
                    for(var condition:row.conditions()){
                        detail.append(String.format(Locale.ROOT,
                            "%n0x%08X: 0x%04X / 0x%04X → 0x%08X",condition.recordAddress(),
                            condition.leftOperand(),condition.rightOperand(),condition.scriptAddress()));
                    }
                    if(row.isConditionalTable())detail.append("\n\nSe muestran los operandos tal como están en la ROM, no su valor en juego.");
                    detail.append("\nNo se lee el contenido del script ni se comprueba que se ejecute.");
                    new AlertDialog.Builder(this).setTitle(row.trigger().label).setMessage(detail)
                        .setPositiveButton("Volver al mapa",null).show();
                }).show();
            });
        });
    }

    private void showImportedScriptCallers(File base,int group,int map,long address,AlertDialog origin,Button button){
        showImportedScriptCallers(base,group,map,address,origin,button,false);
    }

    private void showImportedScriptCallers(File base,int group,int map,long address,AlertDialog origin,Button button,
            boolean fromEvent){
        if(closed||busy||base!=original||!origin.isShowing()||!button.isEnabled())return;
        button.setEnabled(false);
        worker.execute(()->{
            FireRedMapCatalog.MapScriptCallers result=null;
            String failure=null;
            try{result=fromEvent?FireRedMapCatalog.inspectEventScriptCallers(base,group,map,address)
                    :FireRedMapCatalog.inspectScriptCallers(base,group,map,address);}
            catch(IOException problem){failure=problem.getMessage();}
            final var matches=result;final String reason=failure;
            runOnUiThread(()->{
                button.setEnabled(true);
                if(closed||base!=original||!origin.isShowing())return;
                var panel=new AlertDialog.Builder(this).setTitle(String.format(Locale.ROOT,
                        "Otros mapas · 0x%08X",address)).setPositiveButton("Volver al mapa",null);
                if(matches==null){panel.setMessage("No se pudo buscar. "+(reason==null?"":reason)).show();return;}
                String note=matches.unreadableDirectories()==0?"":("\nTablas no reconocidas: "+matches.unreadableDirectories()+".");
                boolean noPeers=matches.maps().isEmpty()&&matches.eventMaps().isEmpty();
                var rows=new ArrayList<String>();
                for(var caller:matches.maps())rows.add(caller.map().label()+" · Tabla · "
                        +caller.destination().references().size()+" ref.");
                for(var caller:matches.eventMaps())rows.add(caller.map().label()+" · Eventos · "
                        +caller.references().size()+" ref.");
                if(!note.isEmpty()||matches.selectedDirectoryUnreadable())
                    panel.setTitle("Otros mapas · "+(matches.selectedDirectoryUnreadable()
                        ?"tabla actual no reconocida":matches.unreadableDirectories()+" tablas no reconocidas"));
                var fields=matches.pointerFields();
                if(!fields.isEmpty())panel.setNeutralButton("Campos físicos ("+fields.size()+")",(dialog,ignored)->{
                    if(closed||base!=original||!origin.isShowing())return;
                    var labels=new ArrayList<String>();
                    for(var field:fields)labels.add(String.format(Locale.ROOT,
                        "0x%08X · %d contextos%s",field.address(),field.uses().size(),
                        field.uses().isEmpty()?" · solo en este mapa":
                            field.selectedMapUses().isEmpty()?"":" · mismo campo en este mapa"));
                    new AlertDialog.Builder(this).setTitle("Campos de puntero · Solo lectura")
                        .setPositiveButton("Volver al mapa",null)
                        .setItems(labels.toArray(new String[0]),(picker,index)->{
                            if(closed||base!=original||!origin.isShowing())return;
                            var field=fields.get(index);
                            var detail=new StringBuilder(String.format(Locale.ROOT,
                                "Puntero guardado en 0x%08X%nDestino: 0x%08X%n",field.address(),address));
                            if(!field.selectedMapUses().isEmpty())
                                detail.append(field.uses().isEmpty()?"\nReferencias del mapa actual:":"\nEl mapa actual también referencia estos mismos cuatro bytes:");
                            for(var use:field.selectedMapUses()){
                                detail.append(String.format(Locale.ROOT,"%n%s · %s · Registro 0x%08X",
                                    use.map().label(),use.kind(),use.recordAddress()));
                                if(use.row()>=0)detail.append(" · Fila ").append(use.row());
                                detail.append('\n');
                            }
                            for(var use:field.uses()){
                                detail.append(String.format(Locale.ROOT,"%n%s · %s",use.map().label(),use.kind()));
                                if(use.row()>=0)detail.append(" · Fila ").append(use.row());
                                detail.append(String.format(Locale.ROOT,"%nRegistro 0x%08X%n",use.recordAddress()));
                            }
                            if(matches.selectedDirectoryUnreadable())
                                detail.append("\nNo se pudo leer la tabla de scripts del mapa actual; se muestran sus referencias de eventos reconocidas.");
                            detail.append("\nEstas referencias no demuestran que el juego ejecute el script.");
                            new AlertDialog.Builder(this).setTitle("Contextos declarados").setMessage(detail)
                                .setPositiveButton("Volver al mapa",null).show();
                        }).show();
                });
                if(noPeers){
                    panel.setMessage("Ningún otro mapa referencia este destino en tablas o eventos reconocidos."+note
                        +(matches.selectedDirectoryUnreadable()?"\nNo se pudo leer la tabla de scripts del mapa actual.":"")).show();
                    return;
                }
                panel.setItems(rows.toArray(new String[0]),(dialog,i)->{
                    if(closed||base!=original||!origin.isShowing())return;
                    if(i>=matches.maps().size()){
                        var caller=matches.eventMaps().get(i-matches.maps().size());
                        var detail=new StringBuilder(String.format(Locale.ROOT,"Dirección declarada: 0x%08X%n",address));
                        for(var ref:caller.references())detail.append(String.format(Locale.ROOT,
                                "%n%s · Fila %d%nRegistro 0x%08X · Puntero 0x%08X%n",
                                ref.kind(),ref.row(),ref.recordAddress(),ref.pointerAddress()));
                        detail.append("\nNo demuestra que el juego ejecute el script.");
                        new AlertDialog.Builder(this).setTitle(caller.map().label()).setMessage(detail)
                            .setPositiveButton("Volver al mapa",null).show();
                        return;
                    }
                    var caller=matches.maps().get(i);
                    StringBuilder evidence=new StringBuilder(String.format(Locale.ROOT,
                            "Dirección declarada: 0x%08X%n",address));
                    for(var reference:caller.destination().references()){
                        evidence.append(String.format(Locale.ROOT,"%n%s · 0x%08X",
                                reference.trigger().label,reference.recordAddress()));
                        if(reference.condition()!=null)evidence.append(String.format(Locale.ROOT," · 0x%04X / 0x%04X",
                                reference.condition().leftOperand(),reference.condition().rightOperand()));
                    }
                    evidence.append("\n\nNo demuestra que el juego ejecute el script.");
                    new AlertDialog.Builder(this).setTitle(caller.map().label()).setMessage(evidence)
                        .setPositiveButton("Volver al mapa",null).show();
                }).show();
            });
        });
    }

    private void showMapTilesetUses(File base,RomMapNavigation navigation,AlertDialog origin){
        if(closed||busy||base!=original||!origin.isShowing())return;
        var uses=navigation.tilesetUses();
        String[] labels=new String[uses.size()];
        for(int i=0;i<labels.length;i++)labels[i]=uses.get(i).label();
        new AlertDialog.Builder(this).setTitle("Definiciones de tilesets · Solo lectura")
            .setItems(labels,(picker,i)->{
                if(closed||busy||base!=original||!origin.isShowing())return;
                var use=uses.get(i);
                var matching=new AlertDialog.Builder(this)
                    .setTitle(use.label()).setNegativeButton("Volver al mapa",null);
                if(use.peers.isEmpty()){
                    matching.setMessage("Ningún otro mapa del catálogo apunta a esta definición.");
                }else{
                    String[] maps=new String[use.peers.size()];
                    for(int j=0;j<maps.length;j++)maps[j]=use.peers.get(j).label();
                    matching.setTitle(use.label()+" · No es una conexión")
                        .setItems(maps,(dialog,j)->{
                            if(closed||busy||base!=original||!origin.isShowing())return;
                            showMapStructure(base,navigation.inspectTilesetPeer(use.peers.get(j)),origin);
                        });
                }
                matching.show();
            }).setNegativeButton("Volver al mapa",null).show();
    }

    private void showRomVariantCells(studio.gba.core.RomMapEventAreaSelection selection,
            studio.gba.core.RomMapEventInspector.AreaVariant variant,int page,
            java.util.function.BooleanSupplier isCurrent,
            java.util.function.Consumer<studio.gba.core.RomMapView.Cell> focusCell){
        if(!isCurrent.getAsBoolean())return;
        var cells=selection.variantCells(variant,page);
        if(cells.isEmpty())return;
        int start=page*studio.gba.core.RomMapEventAreaSelection.VARIANT_PAGE_SIZE;
        String[] labels=new String[cells.size()];
        for(int i=0;i<labels.length;i++)labels[i]="Casilla "+cells.get(i).x+", "+cells.get(i).y;
        var picker=new AlertDialog.Builder(this)
            .setTitle("Casillas "+(start+1)+"–"+(start+cells.size())+" de "+variant.local.count+" · Solo lectura")
            .setItems(labels,(dialog,i)->focusCell.accept(cells.get(i)))
            .setNegativeButton("Volver al mapa",null);
        if(page>0)picker.setNeutralButton("Anterior",
            (dialog,i)->showRomVariantCells(selection,variant,page-1,isCurrent,focusCell));
        if(start+cells.size()<variant.local.count)picker.setPositiveButton("Siguiente",
            (dialog,i)->showRomVariantCells(selection,variant,page+1,isCurrent,focusCell));
        picker.show();
    }

    private void mapCatalogError(File base,IOException problem) {
        String message=error("No se abrió el mapa",problem);
        runOnUiThread(()->{
            if(closed||base!=original)return;
            controls(false); status.setText(message);
        });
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
                runOnUiThread(()->{
                    if(closed||original!=base)return;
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
                    final AlertDialog[] dialogRef={null};
                    BedroomCollisionDraft draft=new BedroomCollisionDraft(preview);
                    android.widget.CheckBox areaMode=new android.widget.CheckBox(this);
                    areaMode.setText("Seleccionar región");
                    RomMapView.Cell[] corners=new RomMapView.Cell[2];
                    java.util.function.BooleanSupplier current=()->!closed&&!busy&&original==base
                        &&dialogRef[0]!=null&&dialogRef[0].isShowing();
                    Runnable refresh=()->{
                        RomMapView.Cell cell=draft.selected();
                        boolean choosingArea=areaMode.isChecked();
                        BedroomCollisionDraft.Feedback areaImpact=choosingArea&&corners[1]!=null
                            ?draft.areaImpact(corners[0],corners[1]):null;
                        boolean allowed=choosingArea
                            ?areaImpact!=null&&areaImpact.kind==BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED
                            :draft.canBlock();
                        block.setText(choosingArea?"Bloquear región":"Bloquear paso");
                        block.setEnabled(allowed);
                        undo.setEnabled(draft.hasEdits());
                        if(dialogRef[0]!=null)
                            dialogRef[0].getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(draft.hasEdits());
                        List<RomMapView.Cell> pending=draft.pending();
                        view.setRomCollisionPreview(pending);
                        String summary="Bloqueos en borrador: "+pending.size()+".";
                        if(choosingArea){
                            RomMapView.Cell first=corners[0],last=corners[1]==null?first:corners[1];
                            TileRectangle area=first==null?null:TileRectangle.inside(map.width,map.height,
                                first.x,first.y,last.x,last.y);
                            view.setRomAreaPreview(area);
                            String message=area==null?"Toca la primera esquina.":areaImpact==null
                                ?"Toca la segunda esquina.":area.columns()+" × "+area.rows()+" · "+areaImpact.message;
                            detail.setText(message+" "+summary);
                            return;
                        }
                        view.setRomAreaPreview(null);
                        if(cell==null){
                            detail.setText(draft.editingAvailable()
                                ?"■ Escalera   ● Evento · Toca el suelo para editar el paso. "+summary
                                :"■ Escalera   ● Evento · Solo vista previa para este mapa.");
                            return;
                        }
                        detail.setText("Celda "+cell.x+", "+cell.y+" · Metatile "+cell.metatileId+
                            " · Altura "+cell.elevation+" · Colisión "+cell.collision+"\n"+
                            (draft.isBlockedInDraft()?"Paso bloqueado en el borrador. ":
                                allowed?"Puedes bloquear esta celda. ":"No se puede bloquear con este borrador. ")+summary);
                    };
                    view.setRomMap(map,background,cell->{
                        if(!current.getAsBoolean())return;
                        if(!areaMode.isChecked())draft.select(cell);
                        else if(corners[0]==null||corners[1]!=null){corners[0]=cell;corners[1]=null;}
                        else corners[1]=cell;
                        refresh.run();
                    });
                    areaMode.setOnCheckedChangeListener((button,checked)->{
                        corners[0]=corners[1]=null;
                        draft.select(null);
                        refresh.run();
                    });
                    body.addView(view,new LinearLayout.LayoutParams(-1,-2));
                    if(draft.editingAvailable())body.addView(areaMode);
                    body.addView(detail);
                    LinearLayout actions=new LinearLayout(this);
                    actions.addView(block,new LinearLayout.LayoutParams(0,-2,1));
                    actions.addView(undo,new LinearLayout.LayoutParams(0,-2,1));
                    body.addView(actions);
                    ScrollView mapScroll=new ScrollView(this); mapScroll.addView(body);
                    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(map.label)
                        .setView(mapScroll).setNegativeButton("Cerrar",null)
                        .setPositiveButton("Exportar BPS",null).create();
                    block.setOnClickListener(v->{
                        if(!current.getAsBoolean())return;
                        if(!areaMode.isChecked())draft.block();
                        else if(draft.blockArea(corners[0],corners[1]).kind==
                                BedroomCollisionDraft.Feedback.Kind.STRUCTURE_PRESERVED)
                            corners[0]=corners[1]=null;
                        refresh.run();
                    });
                    undo.setOnClickListener(v->{if(current.getAsBoolean()){draft.undo();refresh.run();}});
                    dialog.setOnShowListener(unused->{
                        Button exportButton=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                        dialogRef[0]=dialog;
                        refresh.run();
                        exportButton.setOnClickListener(v->{
                            List<RomMapView.Cell> edits=draft.pending();
                            if(edits.isEmpty()||!current.getAsBoolean())return;
                            dialog.dismiss();
                            stagePatch("colision-habitacion.bps",
                                target->FangameEditor.exportBedroomCollisions(base,edits,target));
                        });
                    });
                    refresh.run();
                    dialog.show();
                });
            }catch(IOException failure){
                String message=error("No se leyó el mapa",failure);
                runOnUiThread(()->{if(!closed&&original==base){controls(false);status.setText(message);}});
            }
        });
    }

    private void reviewAssembly(List<Uri> inputs){
        File base=original;
        controls(true);status.setText("Comprobando las ventanas contra tu ROM…");
        worker.execute(()->{
            try{
                var drafts=new ArrayList<AssemblyWindowPatch.Draft>();
                for(Uri input:inputs)try(InputStream stream=getContentResolver().openInputStream(input)){
                    if(stream==null)throw new IOException("No se abrió un archivo ASM");
                    drafts.add(AssemblyWindowPatch.inspect(base,stream));
                }
                var batch=AssemblyWindowPatch.combine(drafts);
                runOnUiThread(()->{
                    if(closed||original!=base)return;
                    controls(false);status.setText(inputs.size()+" ventanas ASM verificadas.");
                    var preview=text(batch.review()+"La edición puede cambiar el comportamiento del juego. El BPS no sobrescribe la ROM.",14);
                    preview.setTextIsSelectable(true);preview.setPadding(dp(18),dp(10),dp(18),dp(10));
                    var scroll=new ScrollView(this);scroll.addView(preview);
                    new AlertDialog.Builder(this).setTitle("Revisar cambios de bytes").setView(scroll)
                        .setNegativeButton("Cancelar",null).setPositiveButton("Exportar un BPS",(dialog,index)->{
                            if(closed||busy||original!=base)return;
                            pendingAsmInputs=inputs;
                            stageDocument("ventanas-asm.bps",SAVE_ASM_PATCH,target->batch.export(base,target));
                        }).show();
                });
            }catch(IOException|IllegalArgumentException|SecurityException problem){
                String message=error("No se pudieron importar las ventanas ASM",problem);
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
        Button jump=new Button(this);jump.setText("Seguir salto directo");
        jump.setEnabled(false);
        Button back=new Button(this);back.setText("Volver");
        back.setEnabled(false);
        LinearLayout codeActions=new LinearLayout(this);
        codeActions.addView(jump,new LinearLayout.LayoutParams(0,-2,2));
        codeActions.addView(back,new LinearLayout.LayoutParams(0,-2,1));
        section.addView(codeActions);
        Button importAsm=new Button(this);importAsm.setText("Importar hasta 8 ventanas ASM");
        section.addView(importAsm);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Código de la ROM")
                .setView(section).setNegativeButton("Cerrar",null)
                .setNeutralButton("Exportar ASM",null).setPositiveButton("Ir",null).create();
        importAsm.setOnClickListener(v->{
            if(busy||original!=base)return;
            dialog.dismiss();
            select(Intent.ACTION_OPEN_DOCUMENT,OPEN_ASM);
        });
        final class CodeWindow {
            List<GbaCodeInspector.Row> targets=List.of();
            final GbaCodeInspector.Navigation history=new GbaCodeInspector.Navigation();
            boolean reading;
        }
        CodeWindow current=new CodeWindow();
        java.util.function.BiConsumer<GbaCodeInspector.CodeLocation,Boolean> read=(location,returning)->{
            if(closed||busy||original!=base||!dialog.isShowing()||current.reading)return;
            int pc=location.address();
            var selected=location.mode();
            final Button go=dialog.getButton(AlertDialog.BUTTON_POSITIVE);go.setEnabled(false);
            current.reading=true;jump.setEnabled(false);back.setEnabled(false);
            address.setEnabled(false);mode.setEnabled(false);address.setError(null);
            worker.execute(()->{
                String output;
                List<GbaCodeInspector.Row> options=List.of();
                boolean valid;
                try{
                    StringBuilder rows=new StringBuilder();
                    var preview=GbaCodeInspector.previewWithLiterals(base,pc,selected,24);
                    for(GbaCodeInspector.PreviewRow entry:preview){
                        GbaCodeInspector.Row line=entry.instruction;
                        rows.append(String.format(Locale.ROOT,"%08X  ",line.address));
                        if(line.mnemonic.isEmpty()){
                            rows.append(String.format(Locale.ROOT,"0x%0"+(line.width*2)+"X  [%s]",line.raw,
                                    line.kind==GbaCodeInspector.Kind.TRUNCATED?"truncado":"sin decodificar"));
                        }else rows.append(line.mnemonic).append(' ').append(line.operands);
                        if(line.targetAddress!=null&&!line.targetInRom)rows.append("  [fuera de ROM]");
                        if(entry.literalAddress!=null){
                            rows.append(String.format(Locale.ROOT,"%n          dato @%08X",entry.literalAddress));
                            if(entry.literalWord!=null) rows.append(String.format(Locale.ROOT," = %08X",entry.literalWord));
                            else rows.append(" [no leído]");
                        }
                        rows.append((char)10);
                    }
                    options=GbaCodeInspector.directNavigationTargets(preview);
                    output=rows.toString();valid=true;
                } catch(IOException|IllegalArgumentException problem){
                    output=error("No se leyó esa dirección",problem);valid=false;
                }
                final String result=output;
                final var targets=options;
                final boolean success=valid;
                runOnUiThread(()->{
                    if(closed||original!=base||!dialog.isShowing())return;
                    current.reading=false;go.setEnabled(true);address.setEnabled(true);mode.setEnabled(true);
                    if(success&&(!returning||current.history.returnTo(location))){
                        if(!returning)current.history.visit(location);
                        listing.setText(result);scroll.scrollTo(0,0);
                        address.setText(String.format(Locale.ROOT,"%08X",pc));
                        mode.setSelection(selected==GbaCodeInspector.Mode.ARM?0:1);
                        current.targets=targets;
                    }else address.setError(result);
                    jump.setEnabled(!current.targets.isEmpty());back.setEnabled(current.history.previous()!=null);
                });
            });
        };
        Runnable load=()->{
            try{
                String given=address.getText().toString().trim().replaceFirst("^(0x|0X)","");
                if(!given.matches("[0-9a-fA-F]{1,8}"))throw new IllegalArgumentException();
                var selected=mode.getSelectedItemPosition()==0?GbaCodeInspector.Mode.ARM:GbaCodeInspector.Mode.THUMB;
                read.accept(new GbaCodeInspector.CodeLocation(Integer.parseUnsignedInt(given,16),selected),false);
            }catch(IllegalArgumentException invalid){address.setError("Usa una dirección alineada dentro de la ROM.");}
        };
        back.setOnClickListener(v->{
            var previous=current.history.previous();
            if(previous!=null)read.accept(previous,true);
        });
        jump.setOnClickListener(v->{
            if(closed||busy||original!=base||!dialog.isShowing())return;
            var targets=current.targets;
            if(targets.isEmpty())return;
            String[] choices=new String[targets.size()];
            for(int i=0;i<choices.length;i++){
                var row=targets.get(i);
                choices[i]=String.format(Locale.ROOT,"%08X  %s → %08X",row.address,row.mnemonic,row.targetAddress);
            }
            new AlertDialog.Builder(this).setTitle("Saltos de la ventana mostrada")
                .setNegativeButton("Cancelar",null).setItems(choices,(picker,index)->{
                    if(closed||busy||original!=base||!dialog.isShowing()||current.targets!=targets)return;
                    var row=targets.get(index);
                    read.accept(new GbaCodeInspector.CodeLocation(row.targetAddress,row.targetMode),false);
                }).show();
        });
        dialog.setOnShowListener(unused->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->load.run());
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
                if(busy||original!=base||current.reading)return;
                final int pc;
                try{
                    String given=address.getText().toString().trim().replaceFirst("^(0x|0X)","");
                    if(!given.matches("[0-9a-fA-F]{1,8}"))throw new IllegalArgumentException();
                    pc=Integer.parseUnsignedInt(given,16);
                }catch(IllegalArgumentException invalid){address.setError("Usa una dirección como 08000000.");return;}
                GbaCodeInspector.Mode selected=mode.getSelectedItemPosition()==0
                    ?GbaCodeInspector.Mode.ARM:GbaCodeInspector.Mode.THUMB;
                new AlertDialog.Builder(this).setTitle("Exportar ventana ASM")
                    .setMessage("Hasta 256 filas desde la dirección escrita. Conserva los bytes y el SHA-256 de la ROM; no es código C recuperado.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Continuar",(confirm,index)->{
                        if(busy||original!=base||!dialog.isShowing())return;
                        dialog.dismiss();
                        String output=String.format(Locale.ROOT,"gba-%08X-%s.s",pc,selected.name().toLowerCase(Locale.ROOT));
                        stageDocument(output,SAVE_CODE,target->{
                            try(OutputStream stream=new FileOutputStream(target)){
                                GbaCodeInspector.exportAssembly(base,pc,selected,GbaCodeInspector.MAX_ROWS,stream);
                            }
                        });
                    }).show();
            });
            load.run();
        });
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
        stageDocument(suggestedName,SAVE,writer);
    }

    private void stageDocument(String suggestedName,int request,PatchWriter writer){
        boolean assembly=request==SAVE_CODE;
        controls(true);status.setText(assembly?"Preparando la ventana ASM…":"Generando y verificando el parche…");
        worker.execute(()->{
            File staged=null;
            try {
                staged=File.createTempFile("export-",assembly?".s":".bps",getCacheDir());
                writer.write(staged);
                final File patch=staged; staged=null;
                runOnUiThread(()->{
                    if(closed){drop(patch);return;}
                    pendingPatch=patch;
                    pendingPatchName=suggestedName;
                    select(Intent.ACTION_CREATE_DOCUMENT,request);
                });
            }catch(IOException|IllegalArgumentException problem){
                String message=error(assembly?"No se pudo preparar la ventana ASM":"No se pudo crear el parche",problem);
                runOnUiThread(()->{if(!closed){pendingAsmInputs=List.of();status.setText(message);controls(false);}});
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
        pendingLabSample=null;
        closed=true;
        final File base=original,patch=pendingPatch;
        worker.execute(()->{drop(base);drop(patch);});
        worker.shutdown(); super.onDestroy();
    }
}
