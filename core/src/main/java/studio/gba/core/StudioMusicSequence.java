package studio.gba.core;

import java.util.HashMap;
import java.util.Map;

/** Recover a round-trippable spelling only for notes and durations the Studio exporter can write. */
final class StudioMusicSequence {
    private StudioMusicSequence() {}
    private static final Map<Integer,String> SPELLINGS=spellings();
    private static Map<Integer,String> spellings(){
        var notes=new HashMap<Integer,String>();
        notes.put(0,"R");
        for(String accidental:new String[]{"","#","B"})
            for(int octave=3;octave<=6;octave++)
                for(char name:"CDEFGAB".toCharArray()){
                    String note=name+accidental+octave;
                    int register=GbaRomExporter.noteFrequencyRegister(note);
                    if(register>0)notes.putIfAbsent(register,note);
                }
        return Map.copyOf(notes);
    }

    static String canonical(int bpm,int[][] notes){
        if(bpm<60||bpm>240||notes.length==0||notes.length>GbaRomExporter.MAX_MUSIC_NOTES)return null;
        var text=new StringBuilder().append(bpm).append('|');
        for(int i=0;i<notes.length;i++){
            String name=SPELLINGS.get(notes[i][0]);
            if(name==null)return null;
            int beats=1;
            while(beats<=4&&(3600*beats+bpm/2)/bpm!=notes[i][1])beats++;
            if(beats>4)return null;
            if(i>0)text.append(',');
            text.append(name).append(':').append(beats);
        }
        return text.toString();
    }
}
