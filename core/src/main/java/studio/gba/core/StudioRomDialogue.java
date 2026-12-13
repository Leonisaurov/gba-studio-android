package studio.gba.core;

import app.gbafangame.editor.CompiledBpsExport;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Inspect standalone text events only, in a ROM already admitted by Studio's exact visual runtime. */
public final class StudioRomDialogue {
    private static final int DISPLAY_CHARS=63;
    private final File base;
    private final CompiledBpsExport.Reference reference;
    private final List<Line> lines;
    private StudioRomDialogue(File base,CompiledBpsExport.Reference ref,List<Line> lines){
        this.base=base;reference=ref;this.lines=List.copyOf(lines);
    }
    public static final class Line {
        public final int scene,event;
        public final String original,trigger;
        private final int start;
        private Line(int scene,int event,int start,String original,String trigger){
            this.scene=scene;this.event=event;this.start=start;this.original=original;this.trigger=trigger;
        }
        public String label(){return "Escena "+(scene+1)+" · Evento "+(event+1)+" · "+trigger+"\n"+original;}
    }

    // Package-private: only StudioRomTerrain's exact-runtime validated import calls this.
    static StudioRomDialogue inspect(File base,CompiledBpsExport.Reference ref,int scenes,byte[] rom){
        List<Line> lines=new ArrayList<>();
        var conditions=GameEvent.Condition.values();
        String[] triggers={"Al entrar","Al hablar","Al pulsar"};
        for(int s=0;s<scenes;s++){
            int scene=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+s*GbaRomExporter.SCENE_STRIDE;
            int count=u16(rom,scene+6);
            for(int e=0;e<count;e++){
                int at=scene+GbaRomExporter.EVENTS_OFFSET+e*GbaRomExporter.EVENT_DATA_SIZE;
                int trigger=rom[at]&255,condition=u16(rom,at+6);
                if((rom[at+1]&255)!=GameEvent.Action.SHOW_TEXT.ordinal()||trigger>=triggers.length||condition>=conditions.length)
                    continue;
                int start=at+16+(conditions[condition].comparesVariable()?2:0);
                int end=at+GbaRomExporter.EVENT_DATA_SIZE, pos=start;
                while(pos<start+DISPLAY_CHARS&&rom[pos]>=32&&rom[pos]<=126)pos++;
                if(rom[pos]!=0)continue;
                boolean onlyText=true;
                for(int i=pos+1;i<end;i++)if(rom[i]!=0){onlyText=false;break;}
                if(onlyText)lines.add(new Line(s,e,start,new String(rom,start,pos-start,StandardCharsets.US_ASCII),
                        triggers[trigger]));
            }
        }
        return new StudioRomDialogue(base,ref,lines);
    }
    public List<Line> lines(){return lines;}

    public Edit plan(Line line,String entered)throws IOException{
        if(!lines.contains(line))throw new IOException("Este evento no pertenece a esta ROM.");
        if(entered==null||entered.length()>256)throw new IOException("Usa entre 1 y 63 letras, números o espacios.");
        String text=Normalizer.normalize(entered,Normalizer.Form.NFD).replaceAll("\\p{M}+","")
                .toUpperCase(Locale.ROOT).trim();
        if(!text.matches("[A-Z0-9 ]{1,63}"))
            throw new IOException("El motor visual muestra entre 1 y 63 letras, números o espacios, sin signos.");
        if(text.equals(line.original))throw new IOException("El texto no cambió.");
        return new Edit(line,text);
    }

    public final class Edit {
        private final Line line;
        public final String replacement;
        private Edit(Line line,String replacement){this.line=line;this.replacement=replacement;}
        public void export(File path)throws IOException{
            byte[] rom=StudioRomTerrain.read(base,reference);
            java.util.Arrays.fill(rom,line.start,line.start+DISPLAY_CHARS+1,(byte)0);
            byte[] text=replacement.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(text,0,rom,line.start,text.length);
            StudioRomTerrain.writeVerifiedPatch(base,reference,rom,path);
        }
    }
    private static int u16(byte[] a,int i){return (a[i]&255)|(a[i+1]&255)<<8;}
}
