package studio.gba.core;

import app.gbafangame.editor.CompiledBpsExport;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Inspect supported dialogue fields in a ROM already admitted by Studio's exact visual runtime. */
public final class StudioRomDialogue {
    private static final int DISPLAY_CHARS=63;
    private final StudioRomTerrain terrain;
    private final File base;
    private final CompiledBpsExport.Reference reference;
    private final List<Line> lines;
    private StudioRomDialogue(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference ref,List<Line> lines){
        this.terrain=terrain;this.base=base;reference=ref;this.lines=List.copyOf(lines);
    }
    public static final class Line {
        public final int scene,event;
        public final String original,trigger;
        public final int maxChars;
        private final int start;
        private final byte[] choiceSuffix;
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,byte[] choiceSuffix){
            this.scene=scene;this.event=event;this.start=start;this.original=original;this.trigger=trigger;
            this.maxChars=maxChars;this.choiceSuffix=choiceSuffix;
        }
        public boolean choicePrompt(){return choiceSuffix!=null;}
        public String label(){return "Escena "+(scene+1)+" · Evento "+(event+1)+" · "+trigger
                +(choicePrompt()?" · Encabezado de opciones":"")+"\n"+original;}
    }

    // Package-private: only StudioRomTerrain's exact-runtime validated import calls this.
    static StudioRomDialogue inspect(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference ref,int scenes,byte[] rom){
        List<Line> lines=new ArrayList<>();
        var conditions=GameEvent.Condition.values();
        String[] triggers={"Al entrar","Al hablar","Al pulsar"};
        for(int s=0;s<scenes;s++){
            int scene=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+s*GbaRomExporter.SCENE_STRIDE;
            int count=u16(rom,scene+6);
            for(int e=0;e<count;e++){
                int at=scene+GbaRomExporter.EVENTS_OFFSET+e*GbaRomExporter.EVENT_DATA_SIZE;
                int trigger=rom[at]&255,condition=u16(rom,at+6),action=rom[at+1]&255;
                boolean choice=action==GameEvent.Action.SHOW_CHOICES.ordinal();
                if((!choice&&action!=GameEvent.Action.SHOW_TEXT.ordinal())
                        ||trigger>=triggers.length||condition>=conditions.length)continue;
                int prefix=(conditions[condition].comparesVariable()?2:0)
                        +(choice&&condition!=GameEvent.Condition.NONE.ordinal()?4:0);
                int start=at+16+prefix;
                int end=at+GbaRomExporter.EVENT_DATA_SIZE, max=choice?52:DISPLAY_CHARS;
                int textEnd=terminatedAscii(rom,start,end,max);
                if(textEnd<0)continue;
                int pos=textEnd+1;
                byte[] choiceSuffix=null;
                if(choice){
                    int optionCount=u16(rom,at+8);
                    if(optionCount<2||optionCount>3||u16(rom,at+10)!=0)continue;
                    boolean complete=true;
                    for(int i=0;i<optionCount;i++){
                        int optionEnd=terminatedAscii(rom,pos,end,51);
                        if(optionEnd<=pos){complete=false;break;}
                        pos=optionEnd+1;
                    }
                    if(!complete)continue;
                    choiceSuffix=java.util.Arrays.copyOfRange(rom,textEnd+1,pos);
                    // Stay within the authored exporter budget, including the two
                    // optional condition prefixes and all preserved terminators.
                    max=Math.min(max,64-prefix-choiceSuffix.length-1);
                    if(max<1||textEnd-start>max)continue;
                }
                boolean onlyText=true;
                for(int i=pos;i<end;i++)if(rom[i]!=0){onlyText=false;break;}
                if(onlyText)lines.add(new Line(s,e,start,
                        new String(rom,start,textEnd-start,StandardCharsets.US_ASCII),triggers[trigger],max,choiceSuffix));
            }
        }
        return new StudioRomDialogue(terrain,base,ref,lines);
    }
    private static int terminatedAscii(byte[] rom,int start,int end,int max){
        for(int i=start;i<end&&i-start<=max;i++){
            if(rom[i]==0)return i;
            if(rom[i]<32||rom[i]>126)return -1;
        }
        return -1;
    }

    public List<Line> lines(){return lines;}

    public Edit plan(Line line,String entered)throws IOException{
        if(!lines.contains(line))throw new IOException("Este evento no pertenece a esta ROM.");
        if(entered==null||entered.length()>256)throw new IOException("Usa entre 1 y "+line.maxChars+" letras, números o espacios.");
        String text=Normalizer.normalize(entered,Normalizer.Form.NFD).replaceAll("\\p{M}+","")
                .toUpperCase(Locale.ROOT).trim();
        if(!text.matches("[A-Z0-9 ]{1,"+line.maxChars+"}"))
            throw new IOException("El motor visual muestra entre 1 y "+line.maxChars+" letras, números o espacios, sin signos.");
        if(text.equals(line.original))throw new IOException("El texto no cambió.");
        return new Edit(line,text);
    }

    public Draft draft(){return new Draft();}

    public final class Draft {
        private static final int MAX_LINES=64, MAX_UNDO=128;
        private record Change(Line line,Edit before){}
        private final java.util.Map<Line,Edit> changes=new java.util.LinkedHashMap<>();
        private final java.util.ArrayDeque<Change> history=new java.util.ArrayDeque<>();
        StudioRomTerrain terrain(){return terrain;}
        public int count(){return changes.size();}
        public String text(Line line){
            var edit=changes.get(line);
            return edit==null?line.original:edit.replacement;
        }
        public void add(Edit edit)throws IOException{
            if(edit==null||edit.source()!=StudioRomDialogue.this)throw new IOException("Diálogo de otra ROM.");
            set(edit.line,edit);
        }
        public void restore(Line line)throws IOException{
            if(!lines.contains(line))throw new IOException("Diálogo de otra ROM.");
            set(line,null);
        }
        private void set(Line line,Edit next)throws IOException{
            Edit old=changes.get(line);
            if(old==next||old!=null&&next!=null&&old.replacement.equals(next.replacement))return;
            if(next!=null&&old==null&&changes.size()==MAX_LINES)throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            if(history.size()==MAX_UNDO)history.removeFirst();
            history.addLast(new Change(line,old));
            put(line,next);
        }
        private void put(Line line,Edit edit){
            if(edit==null)changes.remove(line);else changes.put(line,edit);
        }
        public boolean canUndo(){return !history.isEmpty();}
        public void undo(){
            var change=history.pollLast();
            if(change!=null)put(change.line,change.before);
        }
        public Batch snapshot()throws IOException{
            if(changes.isEmpty())throw new IOException("No hay cambios para exportar.");
            return new Batch(List.copyOf(changes.values()));
        }
    }
    public final class Batch {
        private final List<Edit> edits;
        private Batch(List<Edit> edits){this.edits=edits;}
        public void export(File path)throws IOException{
            byte[] rom=StudioRomTerrain.read(base,reference);
            apply(rom);
            StudioRomTerrain.writeVerifiedPatch(base,reference,rom,path);
        }
        int count(){return edits.size();}
        void apply(byte[] rom){for(Edit edit:edits)edit.apply(rom);}
    }

    public final class Edit {
        private final Line line;
        public final String replacement;
        private Edit(Line line,String replacement){this.line=line;this.replacement=replacement;}
        public void export(File path)throws IOException{
            byte[] rom=StudioRomTerrain.read(base,reference);
            apply(rom);
            StudioRomTerrain.writeVerifiedPatch(base,reference,rom,path);
        }
        private StudioRomDialogue source(){return StudioRomDialogue.this;}
        private void apply(byte[] rom){
            byte[] text=replacement.getBytes(StandardCharsets.US_ASCII);
            int clear=line.choicePrompt()?Math.max(line.original.length(),text.length)+1+line.choiceSuffix.length
                    :DISPLAY_CHARS+1;
            java.util.Arrays.fill(rom,line.start,line.start+clear,(byte)0);
            System.arraycopy(text,0,rom,line.start,text.length);
            if(line.choicePrompt())
                System.arraycopy(line.choiceSuffix,0,rom,line.start+text.length+1,line.choiceSuffix.length);
        }
    }
    private static int u16(byte[] a,int i){return (a[i]&255)|(a[i+1]&255)<<8;}
}
