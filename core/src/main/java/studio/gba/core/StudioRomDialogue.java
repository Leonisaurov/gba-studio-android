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
    private static final int DISPLAY_CHARS=63, EMPTY_KEY=0x811c9dc5;
    private static final List<String> BUTTONS=List.of("A","B","SELECT","START","RIGHT","LEFT","UP","DOWN");
    private final StudioRomTerrain terrain;
    private final File base;
    private final CompiledBpsExport.Reference reference;
    private final List<Line> lines;
    private StudioRomDialogue(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference ref,List<Line> lines){
        this.terrain=terrain;this.base=base;reference=ref;this.lines=List.copyOf(lines);
    }
    private static final int MUSIC_PLAYBACK=-1, SAMPLE_WAVEFORM=-2;
    private static final String HEX_NIBBLES="0123456789ABCDEF";

    public enum MusicPlayback {
        TRACK_ONE_ONCE("Canal 1 · una vez",0), TRACK_ONE_LOOP("Canal 1 · repetir",1),
        TRACK_TWO_ONCE("Canal 2 · una vez",2), TRACK_TWO_LOOP("Canal 2 · repetir",3);
        public final String label;
        private final int bits;
        MusicPlayback(String label,int bits){this.label=label;this.bits=bits;}
        private static MusicPlayback fromLabel(String label){
            for(var mode:values())if(mode.label.equals(label))return mode;
            return null;
        }
    }

    public enum ToneField {
        FREQUENCY("Frecuencia del tono",65,2000,"Hz") {
            @Override int encode(int value){return GbaRomExporter.toneRegister(value);}
        },
        DURATION("Duración del tono",1,15,"cuadros"),
        SAMPLE_FREQUENCY("Frecuencia de la muestra",65,2000,"Hz") {
            @Override int encode(int value){return GbaRomExporter.toneRegister(value);}
        },
        SAMPLE_DURATION("Duración de la muestra",1,15,"cuadros");
        public final String label,unit;
        public final int min,max;
        ToneField(String label,int min,int max,String unit){
            this.label=label;this.min=min;this.max=max;this.unit=unit;
        }
        int encode(int value){return value;}
        public boolean frequency(){return this==FREQUENCY||this==SAMPLE_FREQUENCY;}
        public boolean sample(){return this==SAMPLE_FREQUENCY||this==SAMPLE_DURATION;}
    }

    public enum VariableMode {
        ASSIGN("Asignar",GameEvent.Action.SET_VARIABLE), ADD("Sumar",GameEvent.Action.ADD_VARIABLE);
        public final String label;
        private final int opcode;
        VariableMode(String label,GameEvent.Action action){this.label=label;this.opcode=action.ordinal();}
    }

    public enum ScriptMode {
        ASSIGN("Asignar",GameScriptCompiler.Op.SET), ADD("Sumar",GameScriptCompiler.Op.ADD),
        SUBTRACT("Restar",GameScriptCompiler.Op.SUB), MULTIPLY("Multiplicar",GameScriptCompiler.Op.MUL),
        DIVIDE("Dividir",GameScriptCompiler.Op.DIV);
        public final String label;
        private final GameScriptCompiler.Op operation;
        ScriptMode(String label,GameScriptCompiler.Op operation){this.label=label;this.operation=operation;}
        static ScriptMode forOperation(GameScriptCompiler.Op operation){
            for(var mode:values())if(mode.operation==operation)return mode;
            return null;
        }
    }

    /** Only comparisons with the same signed operand and variable-key ABI. */
    public enum Comparison {
        EQUAL("=",GameEvent.Condition.VARIABLE_EQUALS),
        DIFFERENT("≠",GameEvent.Condition.VARIABLE_NOT_EQUALS),
        GREATER(">",GameEvent.Condition.VARIABLE_GREATER),
        LESS("<",GameEvent.Condition.VARIABLE_LESS),
        AT_LEAST("≥",GameEvent.Condition.VARIABLE_AT_LEAST),
        AT_MOST("≤",GameEvent.Condition.VARIABLE_AT_MOST);
        public final String symbol;
        private final GameEvent.Condition condition;
        Comparison(String symbol,GameEvent.Condition condition){this.symbol=symbol;this.condition=condition;}
        static Comparison forCondition(GameEvent.Condition condition){
            for(var candidate:values())if(candidate.condition==condition)return candidate;
            return null;
        }
    }

    public enum ScriptFlagMode {
        OFF("Apagada","0"), ON("Encendida","1"), TOGGLE("Alternar","Alternar");
        public final String label;
        private final String token;
        ScriptFlagMode(String label,String token){this.label=label;this.token=token;}
        private static ScriptFlagMode fromToken(String token){
            for(var mode:values())if(mode.token.equals(token))return mode;
            throw new IllegalArgumentException("Operación de bandera del script no reconocida.");
        }
    }

    public enum FlagMode {
        SET("Activar",GameEvent.Action.SET_FLAG),
        TOGGLE("Alternar",GameEvent.Action.TOGGLE_FLAG);
        public final String label;
        private final GameEvent.Action action;
        FlagMode(String label,GameEvent.Action action){this.label=label;this.action=action;}
        static FlagMode forAction(int action){
            for(var mode:values())if(mode.action.ordinal()==action)return mode;
            return null;
        }
    }

    public static final class Line {
        public final int scene,event;
        public final String original,trigger;
        public final int maxChars;
        private final int start;
        private final Choice choice;
        private final int field;
        public final String conditionOperator,variableAction;
        private final int availableButtons;
        public final ToneField tone;
        public final Movement movement;
        private final SceneJump jump;
        public final int musicLimit;
        public final String item;
        public final boolean itemEffect;
        public final FlagMode flagMode;
        public final List<MovableObject> moveObjects;
        public final boolean classicBattle;
        public final ScriptOperand scriptOperand;
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,Choice choice,int field,String conditionOperator,int availableButtons,String variableAction,ToneField tone){
            this(scene,event,start,original,trigger,maxChars,choice,field,conditionOperator,availableButtons,
                    variableAction,tone,null,null,0,null,false);
        }
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,Choice choice,int field,
                     String conditionOperator,int availableButtons,String variableAction,ToneField tone,Movement movement,SceneJump jump,int musicLimit,String item,boolean itemEffect){
            this(scene,event,start,original,trigger,maxChars,choice,field,conditionOperator,availableButtons,
                    variableAction,tone,movement,jump,musicLimit,item,itemEffect,null);
        }
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,Choice choice,int field,
                     String conditionOperator,int availableButtons,String variableAction,ToneField tone,Movement movement,
                     SceneJump jump,int musicLimit,String item,boolean itemEffect,FlagMode flagMode){
            this(scene,event,start,original,trigger,maxChars,choice,field,conditionOperator,availableButtons,
                    variableAction,tone,movement,jump,musicLimit,item,itemEffect,flagMode,List.of());
        }
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,Choice choice,int field,
                     String conditionOperator,int availableButtons,String variableAction,ToneField tone,Movement movement,
                     SceneJump jump,int musicLimit,String item,boolean itemEffect,FlagMode flagMode,List<MovableObject> moveObjects){
            this(scene,event,start,original,trigger,maxChars,choice,field,conditionOperator,
                    availableButtons,variableAction,tone,movement,jump,musicLimit,item,itemEffect,flagMode,moveObjects,false);
        }
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,Choice choice,int field,
                     String conditionOperator,int availableButtons,String variableAction,ToneField tone,Movement movement,
                     SceneJump jump,int musicLimit,String item,boolean itemEffect,FlagMode flagMode,
                     List<MovableObject> moveObjects,boolean classicBattle){
            this(scene,event,start,original,trigger,maxChars,choice,field,conditionOperator,
                    availableButtons,variableAction,tone,movement,jump,musicLimit,item,itemEffect,
                    flagMode,moveObjects,classicBattle,null);
        }
        private Line(int scene,int event,int start,String original,String trigger,int maxChars,Choice choice,int field,
                     String conditionOperator,int availableButtons,String variableAction,ToneField tone,Movement movement,
                     SceneJump jump,int musicLimit,String item,boolean itemEffect,FlagMode flagMode,
                     List<MovableObject> moveObjects,boolean classicBattle,ScriptOperand scriptOperand){
            this.classicBattle=classicBattle;this.scriptOperand=scriptOperand;
            this.flagMode=flagMode;this.moveObjects=moveObjects;
            this.scene=scene;this.event=event;this.start=start;this.original=original;this.trigger=trigger;
            this.maxChars=maxChars;this.choice=choice;this.field=field;this.conditionOperator=conditionOperator;this.availableButtons=availableButtons;this.variableAction=variableAction;this.tone=tone;this.movement=movement;this.jump=jump;this.musicLimit=musicLimit;this.item=item;this.itemEffect=itemEffect;
        }
        public ScriptFlagMode originalScriptFlagMode(){
            return scriptOperand!=null&&scriptOperand.flagState()?ScriptFlagMode.fromToken(original):null;
        }
        public ScriptMode scriptMode(){
            return scriptOperand==null?null:ScriptMode.forOperation(scriptOperand.operation());
        }
        public VariableMode variableMode(){
            return variableAction==null?null:variableAction.equals("Asignar variable")?VariableMode.ASSIGN:VariableMode.ADD;
        }
        public Comparison comparison(){
            String symbol=conditionOperator;
            if(scriptOperand!=null&&!scriptOperand.jumpDestination())symbol=scriptOperand.comparator();
            if(symbol!=null)for(var candidate:Comparison.values())
                if(candidate.symbol.equals(symbol))return candidate;
            return null;
        }
        public MusicPlayback musicPlayback(){
            return field==MUSIC_PLAYBACK?MusicPlayback.fromLabel(original):null;
        }
        public boolean sampleWaveform(){return field==SAMPLE_WAVEFORM;}
        public boolean movementTarget(){return !moveObjects.isEmpty();}
        public boolean scriptMoveTarget(){return movementTarget()&&scriptOperand!=null
                &&(scriptOperand.relativeMovement()||scriptOperand.absolutePosition());}
        public boolean removalTarget(){return movementTarget()&&scriptOperand!=null&&scriptOperand.removalTarget();}
        public boolean sceneJump(){return jump!=null;}
        public boolean numeric(){return signedNumber()||tone!=null||item!=null;}
        public boolean scriptItemName(){return scriptOperand!=null&&scriptOperand.itemNames()!=null;}
        public boolean signedNumber(){return conditionOperator!=null||variableAction!=null||itemEffect||scriptOperand!=null&&!scriptItemName()&&!scriptOperand.relativeMovement()&&!scriptOperand.absolutePosition()&&!scriptOperand.removalTarget();}
        public boolean buttonBinding(){return availableButtons>=0;}
        public boolean choicePrompt(){return choice!=null&&field==0;}
        public int optionNumber(){return choice!=null?field:0;}
        public String label(){return "Escena "+(scene+1)+" · Evento "+(event+1)+" · "+trigger
                +(scriptOperand!=null?" · "+scriptOperand.label():classicBattle?" · Valores del combate":flagMode!=null?" · Bandera del evento":item!=null?(itemEffect?" · Efecto al usar ":" · Entregar ")+item:sampleWaveform()?" · Forma de onda PCM":musicPlayback()!=null?" · Reproducción musical":musicLimit>0?" · Secuencia musical":sceneJump()?" · Destino de escena":movementTarget()?" · Objeto del movimiento":movement!=null?" · Desplazamiento del objeto":tone!=null?" · "+tone.label+" ("+tone.unit+")":variableAction!=null?" · "+variableAction:buttonBinding()?" · Botón del evento":conditionOperator!=null?" · Condición: variable "+conditionOperator:choicePrompt()?" · Encabezado de opciones":field>0?" · Opción "+field:"")+"\n"+original;}
    }

    private record ScriptNames(int start,int end) {}

    public record ScriptOperand(int instruction,GameScriptCompiler.Op operation,int key,int targetStep,String comparator,int destinationLimit,String item,ScriptNames itemNames) {
        ScriptOperand(int instruction,GameScriptCompiler.Op operation,int key,int targetStep,String comparator,int destinationLimit,String item){
            this(instruction,operation,key,targetStep,comparator,destinationLimit,item,null);
        }
        ScriptOperand(int instruction,GameScriptCompiler.Op operation,int key,int targetStep,String comparator,int destinationLimit){
            this(instruction,operation,key,targetStep,comparator,destinationLimit,null);
        }
        ScriptOperand(int instruction,GameScriptCompiler.Op operation,int key,int targetStep,String comparator){
            this(instruction,operation,key,targetStep,comparator,0);
        }
        public boolean jumpDestination(){return destinationLimit>0;}
        public boolean spawnPosition(){return operation==GameScriptCompiler.Op.SPAWN;}
        public boolean absolutePosition(){return operation==GameScriptCompiler.Op.SETPOS||spawnPosition();}
        public boolean removalTarget(){return operation==GameScriptCompiler.Op.REMOVE;}
        public boolean relativeMovement(){return operation==GameScriptCompiler.Op.MOVE;}
        public boolean sceneDestination(){return operation==GameScriptCompiler.Op.SCENE;}
        public boolean flagState(){return operation==GameScriptCompiler.Op.FLAG||operation==GameScriptCompiler.Op.TOGGLE;}
        public int firstDestination(){
            return instruction+1;
        }
        public String label(){
            if(removalTarget())return "Script · Paso "+instruction+" · Retirar decoración activa";
            if(spawnPosition())return "Script · Paso "+instruction+" · Posición de la copia";
            if(absolutePosition())return "Script · Paso "+instruction+" · Posición absoluta";
            if(relativeMovement())return "Script · Paso "+instruction+" · Desplazamiento relativo";
            if(sceneDestination())return "Script · Paso "+instruction+" · Destino de escena";
            if(itemNames!=null)return "Script · Paso "+instruction+" · Objeto que se entrega";
            if(item!=null)return "Script · Paso "+instruction+" · Entregar "+item;
            if(jumpDestination())return "Script · Paso "+instruction+" · "
                    +(comparator==null?"Salto directo":"Destino del salto condicional");
            String field=flagState()?"Estado de la bandera":comparator==null?operation.name():"Umbral si "+comparator;
            return "Script · Paso "+instruction+" · "+field+" · Variable #"+String.format(Locale.ROOT,"%08X",key);
        }
    }
    private static GameScriptCompiler.Op scriptArithmetic(int opcode){
        for(var mode:ScriptMode.values())if(mode.operation.id==opcode)return mode.operation;
        return null;
    }
    private static final List<GameScriptCompiler.Op> WIDE_SCRIPT_COMPARISONS=List.of(
            GameScriptCompiler.Op.JUMP_IF_EQ,GameScriptCompiler.Op.JUMP_IF_NE,GameScriptCompiler.Op.JUMP_IF_GT,
            GameScriptCompiler.Op.JUMP_IF_LT,GameScriptCompiler.Op.JUMP_IF_GE,GameScriptCompiler.Op.JUMP_IF_LE);
    private static final List<String> SCRIPT_COMPARATORS=List.of("=","≠",">","<","≥","≤");

    private static int scriptItemKey(String text){
        int hash=EMPTY_KEY;
        for(int i=0;i<text.length();i++)hash=(hash^text.charAt(i))*0x01000193;
        return hash;
    }

    private static String readScriptItem(byte[] rom,int begin,int tail,int expectedKey){
        int hash=EMPTY_KEY, offset=begin;
        while(offset<tail&&rom[offset]!=0){
            int symbol=rom[offset++]&255;
            if(!(symbol>='A'&&symbol<='Z'||symbol>='0'&&symbol<='9'||symbol==' '))return null;
            hash=(hash^symbol)*0x01000193;
        }
        if(offset==begin||offset>=tail||hash!=expectedKey)return null;
        String text=new String(rom,begin,offset-begin,StandardCharsets.US_ASCII);
        return text.isBlank()||!text.equals(text.strip())?null:text;
    }

    private static ScriptOperand inspectScriptOperand(byte[] rom,int cursor,int instruction,int size,int names,int tail,int sceneCount){
        int opcode=rom[cursor]&255, aux=rom[cursor+1]&255, variable=u32(rom,cursor+2);
        if(opcode==GameScriptCompiler.Op.JUMP.id){
            if(variable!=0||u16(rom,cursor+6)!=0||aux<=instruction||aux>=size)return null;
            return new ScriptOperand(instruction+1,GameScriptCompiler.Op.JUMP,0,aux+1,null,size);
        }
        if(opcode==GameScriptCompiler.Op.SCENE.id){
            if(variable!=0||u16(rom,cursor+6)!=0||aux>=sceneCount)return null;
            return new ScriptOperand(instruction+1,GameScriptCompiler.Op.SCENE,0,aux+1,null);
        }
        if(opcode==GameScriptCompiler.Op.SETPOS.id||opcode==GameScriptCompiler.Op.SPAWN.id){
            int x=variable>>>16,y=variable&0xffff;
            if(x>=GameScene.MAX_TILE_MAP_WIDTH*GameScene.TILE_SIZE||y>=GameScene.MAX_TILE_MAP_HEIGHT*GameScene.TILE_SIZE
                    ||u16(rom,cursor+6)!=((x&255)<<8|(y&255)))return null;
            var op=opcode==GameScriptCompiler.Op.SPAWN.id?GameScriptCompiler.Op.SPAWN:GameScriptCompiler.Op.SETPOS;
            return new ScriptOperand(instruction+1,op,variable,aux+1,null);
        }
        if(opcode==GameScriptCompiler.Op.REMOVE.id){
            if(variable!=0||u16(rom,cursor+6)!=0)return null;
            return new ScriptOperand(instruction+1,GameScriptCompiler.Op.REMOVE,0,aux+1,null);
        }
        if(opcode==GameScriptCompiler.Op.MOVE.id){
            if(variable!=0)return null;
            return new ScriptOperand(instruction+1,GameScriptCompiler.Op.MOVE,0,aux+1,null);
        }
        if(variable==0||variable==EMPTY_KEY)return null;
        if(opcode==GameScriptCompiler.Op.FLAG.id||opcode==GameScriptCompiler.Op.TOGGLE.id){
            boolean toggle=opcode==GameScriptCompiler.Op.TOGGLE.id;
            if(aux!=0||u16(rom,cursor+6)>(toggle?0:1))return null;
            var op=toggle?GameScriptCompiler.Op.TOGGLE:GameScriptCompiler.Op.FLAG;
            return new ScriptOperand(instruction+1,op,variable,0,null);
        }
        if(opcode==GameScriptCompiler.Op.GIVE.id){
            if(aux!=0||(short)u16(rom,cursor+6)<1)return null;
            String item=readScriptItem(rom,names,tail,variable);
            return item==null?null:new ScriptOperand(instruction+1,GameScriptCompiler.Op.GIVE,variable,0,null,0,item);
        }
        var arithmetic=scriptArithmetic(opcode);
        if(arithmetic!=null){
            if(aux!=0||arithmetic==GameScriptCompiler.Op.DIV&&u16(rom,cursor+6)==0)return null;
            return new ScriptOperand(instruction+1,arithmetic,variable,0,null);
        }
        if(opcode==GameScriptCompiler.Op.JUMP_IF.id){
            int index=aux&7, target=aux>>>3;
            if(index>=SCRIPT_COMPARATORS.size()||target<=instruction||target>=size)return null;
            return new ScriptOperand(instruction+1,GameScriptCompiler.Op.JUMP_IF,variable,target+1,SCRIPT_COMPARATORS.get(index));
        }
        for(int index=0;index<WIDE_SCRIPT_COMPARISONS.size();index++){
            var op=WIDE_SCRIPT_COMPARISONS.get(index);
            if(op.id!=opcode)continue;
            if(aux<32||aux<=instruction||aux>=size)return null;
            return new ScriptOperand(instruction+1,op,variable,aux+1,SCRIPT_COMPARATORS.get(index));
        }
        return null;
    }

    public record Movement(int object,int maxX,int maxY) {}
    public record MovableObject(int number,GameObject.Kind kind,int x,int y) {
        public String label(){
            String type=switch(kind){
                case ENEMY -> "Enemigo";
                case ITEM -> "Objeto";
                case PLATFORM -> "Plataforma";
                case DECORATION -> "Decoración";
                default -> throw new IllegalStateException("Tipo de objeto no editable.");
            };
            return "#"+number+" · "+type+" ("+x+", "+y+")";
        }
    }

    private static List<MovableObject> movableObjects(byte[] rom,int scene,int count,int maxX,int maxY){
        var result=new ArrayList<MovableObject>();
        for(int object=0;object<count;object++){
            int at=scene+GbaRomExporter.SCENE_HEADER_SIZE+object*GbaRomExporter.OBJECT_SIZE;
            int kind=u16(rom,at+10),x=(short)u16(rom,at),y=(short)u16(rom,at+2);
            int w=u16(rom,at+4),h=u16(rom,at+6);
            if(kind<=GameObject.Kind.HERO.ordinal()||kind>=GameObject.Kind.PORTAL.ordinal()
                    ||x<0||y<0||w==0||h==0||x+w>maxX||y+h>maxY)continue;
            result.add(new MovableObject(object+1,GameObject.Kind.values()[kind],x,y));
        }
        return List.copyOf(result);
    }


    private record SceneJump(List<Integer> candidates) {}

    private static List<Integer> viableSceneEntries(StudioRomTerrain terrain,byte[] rom){
        var viable=new ArrayList<Integer>();
        for(var scene:terrain.scenes()){
            int at=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET
                    +scene.number*GbaRomExporter.SCENE_STRIDE;
            int count=u16(rom,at+2),heroes=0;
            boolean clear=false;
            for(int i=0;i<count;i++){
                int obj=at+GbaRomExporter.SCENE_HEADER_SIZE+i*GbaRomExporter.OBJECT_SIZE;
                if(u16(rom,obj+10)!=GameObject.Kind.HERO.ordinal())continue;
                heroes++;
                clear=terrain.clearSpawnTerrain(scene,u16(rom,obj),u16(rom,obj+2),u16(rom,obj+4),u16(rom,obj+6));
            }
            if(heroes==1&&clear)viable.add(scene.number);
        }
        return List.copyOf(viable);
    }

    private static final class Choice {
        final int start,capacity;
        final String[] originals;
        Choice(int start,int capacity,String[] originals){
            this.start=start;this.capacity=capacity;this.originals=originals;
        }
        void write(byte[] rom,String[] values){
            java.util.Arrays.fill(rom,start,start+capacity,(byte)0);
            int at=start;
            for(String value:values){
                byte[] ascii=value.getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(ascii,0,rom,at,ascii.length);
                at+=ascii.length+1;
            }
        }
    }

    // Package-private: only StudioRomTerrain's exact-runtime validated import calls this.
    static StudioRomDialogue inspect(StudioRomTerrain terrain,File base,CompiledBpsExport.Reference ref,int scenes,byte[] rom){
        List<Line> lines=new ArrayList<>(), bindings=new ArrayList<>();
        var conditions=GameEvent.Condition.values();
        var entries=viableSceneEntries(terrain,rom);
        String[] triggers={"Al entrar","Al hablar","Al pulsar"};
        for(int s=0;s<scenes;s++){
            int scene=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET+s*GbaRomExporter.SCENE_STRIDE;
            int count=u16(rom,scene+6);
            var scriptMovable=movableObjects(rom,scene,u16(rom,scene+2),
                    u16(rom,scene+8)*GameScene.TILE_SIZE,u16(rom,scene+10)*GameScene.TILE_SIZE);
            int musicCount=0;
            for(int e=0;e<count;e++){
                int at=scene+GbaRomExporter.EVENTS_OFFSET+e*GbaRomExporter.EVENT_DATA_SIZE;
                if((rom[at+1]&255)==GameEvent.Action.PLAY_MUSIC.ordinal())musicCount++;
            }
            for(int e=0;e<count;e++){
                int at=scene+GbaRomExporter.EVENTS_OFFSET+e*GbaRomExporter.EVENT_DATA_SIZE;
                int trigger=rom[at]&255,condition=u16(rom,at+6),action=rom[at+1]&255;
                boolean music=action==GameEvent.Action.PLAY_MUSIC.ordinal();
                // Only music reserves high condition bits for loop/channel.
                if(music){
                    if((condition&~0x03ff)!=0)continue;
                    condition&=255;
                }
                if(trigger>=triggers.length||condition>=conditions.length)continue;
                int tail=at+GbaRomExporter.EVENT_DATA_SIZE;
                if(music){
                    int prefix=conditions[condition].comparesVariable()?2:0;
                    int max=GbaRomExporter.MAX_MUSIC_NOTES-(prefix==0?0:1);
                    int notes=u16(rom,at+8), bpm=u16(rom,at+10);
                    int data=at+16+prefix;
                    if(trigger!=GameEvent.Trigger.ON_START.ordinal()||notes<1||notes>max
                            ||(rom[at+2]&255)!=0||(rom[at+3]&255)!=255||(rom[at+4]&255)!=255
                            ||!allZero(rom,data+notes*3,tail))continue;
                    int[][] sequence=new int[notes][2];
                    for(int i=0;i<notes;i++){
                        sequence[i][0]=u16(rom,data+i*3);
                        sequence[i][1]=rom[data+i*3+2]&255;
                    }
                    String spec=StudioMusicSequence.canonical(bpm,sequence);
                    if(spec!=null)bindings.add(new Line(s,e,data,spec,triggers[trigger],200,null,0,null,-1,
                            null,null,null,null,max,null,false));
                    // Moving a score to another channel can silently replace a second
                    // authored score, so expose this only with one music event here.
                    boolean unconditional=condition==GameEvent.Condition.NONE.ordinal();
                    int conditionKey=u32(rom,at+12);
                    if(spec!=null&&musicCount==1&&(rom[at+5]&255)==255
                            &&(unconditional?conditionKey==EMPTY_KEY:conditionKey!=0&&conditionKey!=EMPTY_KEY)){
                        var playback=MusicPlayback.values()[rom[at+7]&3];
                        bindings.add(new Line(s,e,at+7,playback.label,triggers[trigger],0,
                                null,MUSIC_PLAYBACK,null,-1,null,null));
                    }
                    continue;
                }
                if(action==GameEvent.Action.GO_TO_SCENE.ordinal()){
                    int target=rom[at+5]&255, button=rom[at+2]&255;
                    // Restrict to manually activated fixed jumps, not load-time chains or object/portal events.
                    if(trigger==GameEvent.Trigger.BUTTON.ordinal()&&Integer.bitCount(button)==1
                            &&(rom[at+3]&255)==255&&(rom[at+4]&255)==255&&target<scenes
                            &&u16(rom,at+8)==0&&u16(rom,at+10)==0
                            &&allZero(rom,at+16+(conditions[condition].comparesVariable()?2:0),tail)){
                        var choices=new ArrayList<Integer>();
                        for(int candidate:entries)if(candidate!=s&&candidate!=target)choices.add(candidate+1);
                        if(!choices.isEmpty())bindings.add(new Line(s,e,at+5,Integer.toString(target+1),
                                triggers[trigger],3,null,0,null,-1,null,null,null,new SceneJump(List.copyOf(choices)),0,null,false));
                        if(target!=s&&entries.contains(target))addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,"Cambiar escena");
                    }
                    continue;
                }
                if(action==GameEvent.Action.START_BATTLE.ordinal()){
                    int hp=u16(rom,at+8),player=u16(rom,at+10),enemy=rom[at+4]&255;
                    boolean unconditional=condition==GameEvent.Condition.NONE.ordinal();
                    int data=at+16+(conditions[condition].comparesVariable()?2:0);
                    int label=data+(unconditional?0:4);
                    int end=terminatedAscii(rom,label,tail,63);
                    // This is only the fixed-stat ABI. The table marker, noncanonical
                    // bindings and unrecognized payload variants remain untouched.
                    if(trigger==GameEvent.Trigger.INTERACT.ordinal()&&(rom[at+2]&255)==0
                            &&((rom[at+3]&255)==255||(rom[at+3]&255)<u16(rom,scene+2))
                            &&(rom[at+5]&255)==255&&hp>=1&&hp<=99&&player>=1&&player<=30&&enemy>=1&&enemy<=99
                            &&(unconditional?u32(rom,at+12)==EMPTY_KEY:
                                u32(rom,at+12)!=0&&u32(rom,at+12)!=EMPTY_KEY&&u32(rom,data)==EMPTY_KEY)
                            &&end>=label&&allZero(rom,end+1,tail)){
                        bindings.add(new Line(s,e,at,hp+","+player+","+enemy,triggers[trigger],8,
                                null,0,null,-1,null,null,null,null,0,null,false,null,List.of(),true));
                    }
                    continue;
                }
                if(action==GameEvent.Action.MOVE_OBJECT.ordinal()){
                    int target=rom[at+4]&255, objects=u16(rom,scene+2);
                    int dx=(short)u16(rom,at+8),dy=(short)u16(rom,at+10);
                    int maxX=u16(rom,scene+8)*GameScene.TILE_SIZE;
                    int maxY=u16(rom,scene+10)*GameScene.TILE_SIZE;
                    int targetAt=scene+GbaRomExporter.SCENE_HEADER_SIZE+target*GbaRomExporter.OBJECT_SIZE;
                    if(target<objects&&u16(rom,targetAt+10)<GameObject.Kind.values().length
                            &&u16(rom,targetAt+4)>0&&u16(rom,targetAt+6)>0
                            &&Math.abs(dx)<=maxX&&Math.abs(dy)<=maxY
                            &&(trigger!=GameEvent.Trigger.BUTTON.ordinal()||(rom[at+2]&255)!=0)
                            &&(trigger!=GameEvent.Trigger.INTERACT.ordinal()||(rom[at+3]&255)==255||(rom[at+3]&255)<objects)
                            &&allZero(rom,at+16+(conditions[condition].comparesVariable()?2:0),tail)){
                        bindings.add(new Line(s,e,at+8,dx+","+dy,triggers[trigger],13,null,0,null,-1,null,null,
                                new Movement(target,maxX,maxY),null,0,null,false));
                        addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,"Mover objeto");
                        // Only fixed, single-button moves; don't retarget hero
                        // or portals, or records whose condition is not known.
                        int conditionKey=u32(rom,at+12);
                        if(trigger==GameEvent.Trigger.BUTTON.ordinal()&&Integer.bitCount(rom[at+2]&255)==1
                                &&(rom[at+3]&255)==255&&(rom[at+5]&255)==255
                                &&(condition==GameEvent.Condition.NONE.ordinal()
                                        ||conditionKey!=0&&conditionKey!=EMPTY_KEY)){
                            var candidates=movableObjects(rom,scene,objects,maxX,maxY);
                            if(candidates.size()>1&&candidates.stream().anyMatch(object->object.number()==target+1))
                                bindings.add(new Line(s,e,at+4,Integer.toString(target+1),triggers[trigger],3,null,0,null,-1,
                                        null,null,null,null,0,null,false,null,candidates));
                        }

                    }
                    continue;
                }
                if(action==GameEvent.Action.RUN_SCRIPT.ordinal()){
                    int size=u16(rom,at+8), key=u32(rom,at+12);
                    boolean unconditional=condition==GameEvent.Condition.NONE.ordinal();
                    int start=at+16+(conditions[condition].comparesVariable()?2:0);
                    if(trigger!=GameEvent.Trigger.BUTTON.ordinal()||Integer.bitCount(rom[at+2]&255)!=1
                            ||(rom[at+3]&255)!=255||(rom[at+4]&255)!=255||(rom[at+5]&255)!=255
                            ||u16(rom,at+10)!=0||(unconditional?key!=EMPTY_KEY:key==0||key==EMPTY_KEY)
                            ||size<1||size>GameScriptCompiler.MAX_INSTRUCTIONS||start+size*8>tail)continue;
                    var operands=new ArrayList<Line>();
                    int verified=0, names=start+size*8;
                    var nameRange=new ScriptNames(names,tail);
                    for(int i=0;i<size;i++){
                        int cursor=start+8*i;
                        var operand=inspectScriptOperand(rom,cursor,i,size,names,tail,scenes);
                        if(operand==null)break;
                        if(operand.item()!=null){
                            var nameOperand=new ScriptOperand(operand.instruction(),operand.operation(),operand.key(),0,null,0,null,nameRange);
                            operands.add(new Line(s,e,cursor+2,operand.item(),triggers[trigger],Math.max(DISPLAY_CHARS,operand.item().length()),
                                    null,0,null,-1,null,null,null,null,0,null,false,null,List.of(),false,nameOperand));
                            names+=operand.item().length()+1;
                        }
                        if(operand.removalTarget()){
                            // REMOVE resolves the highest active instance of this template.
                            // Keep the selector limited to in-bounds decoration templates.
                            var decorations=scriptMovable.stream()
                                    .filter(candidate->candidate.kind()==GameObject.Kind.DECORATION).toList();
                            int current=operand.targetStep();
                            if(decorations.stream().noneMatch(candidate->candidate.number()==current))break;
                            verified++;
                            if(decorations.size()>1)operands.add(new Line(s,e,cursor+1,Integer.toString(current),
                                    triggers[trigger],3,null,0,null,-1,null,null,null,null,0,null,false,
                                    null,decorations,false,operand));
                            continue;
                        }
                        if(operand.absolutePosition()){
                            if(operand.spawnPosition()&&u16(rom,scene+2)>=GbaRomExporter.MAX_OBJECTS)break;
                            int object=operand.targetStep();
                            var current=scriptMovable.stream().filter(candidate->candidate.number()==object)
                                    .findFirst().orElse(null);
                            if(current==null)break;
                            int objectStart=scene+GbaRomExporter.SCENE_HEADER_SIZE;
                            int objectAt=objectStart+(object-1)*GbaRomExporter.OBJECT_SIZE;
                            int width=u16(rom,objectAt+4),height=u16(rom,objectAt+6);
                            int maxX=u16(rom,scene+8)*GameScene.TILE_SIZE-width;
                            int maxY=u16(rom,scene+10)*GameScene.TILE_SIZE-height;
                            int x=operand.key()>>>16,y=operand.key()&0xffff;
                            if(x>maxX||y>maxY)break;
                            verified++;
                            // Equal footprints keep the coordinate validation valid for either draft order.
                            var candidates=scriptMovable.stream().filter(candidate->{
                                int candidateAt=objectStart+(candidate.number()-1)*GbaRomExporter.OBJECT_SIZE;
                                return candidate.kind()==current.kind()&&u16(rom,candidateAt+4)==width
                                        &&u16(rom,candidateAt+6)==height;
                            }).toList();
                            if(candidates.size()>1)operands.add(new Line(s,e,cursor+1,Integer.toString(object),
                                    triggers[trigger],3,null,0,null,-1,null,null,null,null,0,null,false,
                                    null,candidates,false,operand));
                            operands.add(new Line(s,e,cursor+2,x+","+y,triggers[trigger],9,null,0,null,-1,
                                    null,null,new Movement(object,maxX,maxY),null,0,null,false,null,List.of(),false,operand));
                            continue;
                        }
                        if(operand.relativeMovement()){
                            int object=operand.targetStep();
                            var current=scriptMovable.stream().filter(candidate->candidate.number()==object)
                                    .findFirst().orElse(null);
                            if(current==null)break;
                            verified++;
                            // The runtime resolves the latest active instance of this template.
                            // Keep the target's role unchanged; the vector remains independent.
                            var candidates=scriptMovable.stream()
                                    .filter(candidate->candidate.kind()==current.kind()).toList();
                            if(candidates.size()>1)operands.add(new Line(s,e,cursor+1,Integer.toString(object),
                                    triggers[trigger],3,null,0,null,-1,null,null,null,null,0,null,false,
                                    null,candidates,false,operand));
                            String delta=(int)rom[cursor+6]+","+(int)rom[cursor+7];
                            operands.add(new Line(s,e,cursor+6,delta,triggers[trigger],9,null,0,null,-1,
                                    null,null,new Movement(object,128,128),null,0,null,false,null,List.of(),false,operand));
                            continue;
                        }
                        if(operand.sceneDestination()){
                            int target=operand.targetStep()-1;
                            if(target==s||!entries.contains(target))break;
                            verified++;
                            var choices=new ArrayList<Integer>();
                            for(int candidate:entries)if(candidate!=s&&candidate!=target)choices.add(candidate+1);
                            if(!choices.isEmpty())operands.add(new Line(s,e,cursor+1,Integer.toString(target+1),triggers[trigger],3,
                                    null,0,null,-1,null,null,null,new SceneJump(List.copyOf(choices)),0,null,false,null,
                                    List.of(),false,operand));
                            continue;
                        }
                        verified++;
                        int value=operand.jumpDestination()?operand.targetStep():(short)u16(rom,cursor+6);
                        String original=operand.operation()==GameScriptCompiler.Op.TOGGLE
                                ?ScriptFlagMode.TOGGLE.token:Integer.toString(value);
                        operands.add(new Line(s,e,cursor+(operand.jumpDestination()?1:6),original,triggers[trigger],6,
                                null,0,null,-1,null,null,null,null,0,null,false,null,List.of(),false,operand));
                        if(operand.comparator()!=null){
                            var target=new ScriptOperand(operand.instruction(),operand.operation(),operand.key(),
                                    operand.targetStep(),operand.comparator(),size);
                            if(target.firstDestination()<size)
                                operands.add(new Line(s,e,cursor+1,Integer.toString(target.targetStep()),triggers[trigger],6,
                                        null,0,null,-1,null,null,null,null,0,null,false,null,List.of(),false,target));
                        }
                    }
                    // A partially inferred program is never editable. Only arithmetic,
                    // canonical flags, forward branches, scene transitions, safe positions, relative moves,
                    // decoration removal and item grants are admitted.
                    if(verified==size&&allZero(rom,names,tail)){
                        bindings.addAll(operands);
                        addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,"Ejecutar script");
                    }
                    continue;
                }
                if(action==GameEvent.Action.PLAY_SAMPLE.ordinal()){
                    int reg=u16(rom,at+8),duration=u16(rom,at+10);
                    int hz=nominalToneHz(reg);
                    boolean unconditional=condition==GameEvent.Condition.NONE.ordinal();
                    int parameters=at+16+(conditions[condition].comparesVariable()?2:0);
                    int wave=parameters+(unconditional?0:4);
                    int key=u32(rom,at+12);
                    if(trigger==GameEvent.Trigger.BUTTON.ordinal()&&Integer.bitCount(rom[at+2]&255)==1
                            &&(rom[at+3]&255)==255&&(rom[at+4]&255)==255&&(rom[at+5]&255)==255
                            &&hz>=ToneField.SAMPLE_FREQUENCY.min&&GbaRomExporter.toneRegister(hz)==reg
                            &&duration>=ToneField.SAMPLE_DURATION.min&&duration<=ToneField.SAMPLE_DURATION.max
                            &&(unconditional?key==EMPTY_KEY:key!=0&&key!=EMPTY_KEY&&u32(rom,parameters)==EMPTY_KEY)
                            &&wave+16<=tail&&allZero(rom,wave+16,tail)){
                        bindings.add(new Line(s,e,at+8,Integer.toString(hz),triggers[trigger],
                                4,null,0,null,-1,null,ToneField.SAMPLE_FREQUENCY));
                        bindings.add(new Line(s,e,at+10,Integer.toString(duration),triggers[trigger],
                                2,null,0,null,-1,null,ToneField.SAMPLE_DURATION));
                        var samples=new StringBuilder(32);
                        for(int i=0;i<16;i++){
                            int packed=rom[wave+i]&255;
                            samples.append(HEX_NIBBLES.charAt(packed&15)).append(HEX_NIBBLES.charAt(packed>>>4));
                        }
                        bindings.add(new Line(s,e,wave,samples.toString(),triggers[trigger],
                                32,null,SAMPLE_WAVEFORM,null,-1,null,null));
                        addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,"Tocar muestra PCM");
                    }
                    continue;
                }
                if(action==GameEvent.Action.PLAY_TONE.ordinal()){
                    int reg=u16(rom,at+8), duration=u16(rom,at+10);
                    int hz=nominalToneHz(reg);
                    if(hz>=ToneField.FREQUENCY.min&&GbaRomExporter.toneRegister(hz)==reg
                            &&duration>=ToneField.DURATION.min&&duration<=ToneField.DURATION.max
                            &&(trigger!=GameEvent.Trigger.BUTTON.ordinal()||(rom[at+2]&255)!=0)
                            &&allZero(rom,at+16+(conditions[condition].comparesVariable()?2:0),tail)){
                        bindings.add(new Line(s,e,at+8,Integer.toString(hz),triggers[trigger],
                                4,null,0,null,-1,null,ToneField.FREQUENCY));
                        bindings.add(new Line(s,e,at+10,Integer.toString(duration),triggers[trigger],
                                2,null,0,null,-1,null,ToneField.DURATION));
                        addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,"Tocar tono");
                    }
                    continue;
                }
                if(action==GameEvent.Action.GIVE_ITEM.ordinal()||action==GameEvent.Action.USE_ITEM.ordinal()){
                    boolean use=action==GameEvent.Action.USE_ITEM.ordinal();
                    int amount=use?(short)u16(rom,at+8):u16(rom,at+8);
                    int data=at+16+(conditions[condition].comparesVariable()?2:0);
                    boolean unconditional=condition==GameEvent.Condition.NONE.ordinal();
                    int key=unconditional?u32(rom,at+12):u32(rom,data);
                    int label=unconditional?data:data+4;
                    int effect=use?u32(rom,label):0;
                    if(use)label+=4;
                    int end=terminatedAscii(rom,label,tail,63);
                    // With no variable hash the encoded amount is unused.
                    if((use?effect!=0&&effect!=EMPTY_KEY:amount>=1&&amount<=99)
                            &&u16(rom,at+10)==0&&key!=0&&key!=EMPTY_KEY&&end>label
                            &&(unconditional||u32(rom,at+12)!=0&&u32(rom,at+12)!=EMPTY_KEY)
                            &&(trigger!=GameEvent.Trigger.BUTTON.ordinal()||Integer.bitCount(rom[at+2]&255)==1)
                            &&(trigger!=GameEvent.Trigger.INTERACT.ordinal()||(rom[at+3]&255)==255
                                    ||(rom[at+3]&255)<u16(rom,scene+2))
                            &&(rom[at+4]&255)==255&&(rom[at+5]&255)==255
                            &&allZero(rom,end+1,tail)){
                        String item=new String(rom,label,end-label,StandardCharsets.US_ASCII);
                        if(!item.isBlank()){
                            bindings.add(new Line(s,e,at+8,Integer.toString(amount),triggers[trigger],
                                    use?6:2,null,0,null,-1,null,null,null,null,0,item,use));
                            addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,use?"Usar "+item:"Entregar "+item);
                        }
                    }
                    continue;
                }
                var flagMode=FlagMode.forAction(action);
                if(flagMode!=null){
                    boolean unconditional=condition==GameEvent.Condition.NONE.ordinal();
                    int data=at+16+(conditions[condition].comparesVariable()?2:0);
                    int key=u32(rom,unconditional?at+12:data);
                    int conditionKey=u32(rom,at+12);
                    if(key!=0&&key!=EMPTY_KEY&&(unconditional||conditionKey!=0&&conditionKey!=EMPTY_KEY)
                            &&u16(rom,at+8)==0&&u16(rom,at+10)==0
                            &&(rom[at+4]&255)==255&&(rom[at+5]&255)==255
                            &&(trigger!=GameEvent.Trigger.BUTTON.ordinal()||Integer.bitCount(rom[at+2]&255)==1)
                            &&(trigger!=GameEvent.Trigger.INTERACT.ordinal()||(rom[at+3]&255)==255
                                    ||(rom[at+3]&255)<u16(rom,scene+2))
                            &&allZero(rom,unconditional?at+16:data+4,tail)){
                        bindings.add(new Line(s,e,at+1,flagMode.label,triggers[trigger],0,null,0,null,-1,null,null,
                                null,null,0,null,false,flagMode));
                        addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,"Bandera");
                    }
                    continue;
                }
                if(action==GameEvent.Action.SET_VARIABLE.ordinal()||action==GameEvent.Action.ADD_VARIABLE.ordinal()){
                    int data=at+16+(conditions[condition].comparesVariable()?2:0);
                    int key=condition==GameEvent.Condition.NONE.ordinal()?u32(rom,at+12):u32(rom,data);
                    int padding=condition==GameEvent.Condition.NONE.ordinal()?at+16:data+4;
                    if(u16(rom,at+10)==0&&key!=0&&key!=EMPTY_KEY
                            &&(condition==GameEvent.Condition.NONE.ordinal()||u32(rom,at+12)!=0&&u32(rom,at+12)!=EMPTY_KEY)
                            &&(trigger!=GameEvent.Trigger.BUTTON.ordinal()||Integer.bitCount(rom[at+2]&255)==1)
                            &&(rom[at+4]&255)==255&&(rom[at+5]&255)==255
                            &&(trigger!=GameEvent.Trigger.INTERACT.ordinal()||(rom[at+3]&255)==255
                                    ||(rom[at+3]&255)<u16(rom,scene+2))
                            &&allZero(rom,padding,tail)){
                        String operation=action==GameEvent.Action.SET_VARIABLE.ordinal()?"Asignar variable":"Sumar a variable";
                        bindings.add(new Line(s,e,at+8,Integer.toString((short)u16(rom,at+8)),triggers[trigger],
                                6,null,0,null,-1,operation,null));
                        addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,operation);
                    }
                    continue;
                }
                boolean choice=action==GameEvent.Action.SHOW_CHOICES.ordinal();
                if(!choice&&action!=GameEvent.Action.SHOW_TEXT.ordinal())continue;
                int prefix=(conditions[condition].comparesVariable()?2:0)
                        +(choice&&condition!=GameEvent.Condition.NONE.ordinal()?4:0);
                int start=at+16+prefix;
                int end=at+GbaRomExporter.EVENT_DATA_SIZE, max=choice?52:DISPLAY_CHARS;
                int textEnd=terminatedAscii(rom,start,end,max);
                if(textEnd<0)continue;
                int pos=textEnd+1;
                String[] fields=null;
                String heading=new String(rom,start,textEnd-start,StandardCharsets.US_ASCII);
                if(choice){
                    int optionCount=u16(rom,at+8);
                    if(optionCount<2||optionCount>3||u16(rom,at+10)!=0)continue;
                    fields=new String[optionCount+1];
                    fields[0]=heading;
                    boolean complete=true;
                    for(int i=1;i<fields.length;i++){
                        int optionEnd=terminatedAscii(rom,pos,end,51);
                        if(optionEnd<=pos){complete=false;break;}
                        fields[i]=new String(rom,pos,optionEnd-pos,StandardCharsets.US_ASCII);
                        pos=optionEnd+1;
                    }
                    if(!complete||pos-start>64-prefix)continue;
                }
                if(!allZero(rom,pos,end))continue;
                if(fields==null)lines.add(new Line(s,e,start,heading,triggers[trigger],max,null,0,null,-1,null,null));
                else{
                    var menu=new Choice(start,64-prefix,fields);
                    for(int i=0;i<fields.length;i++)
                        lines.add(new Line(s,e,start,fields[i],triggers[trigger],
                                Math.min(i==0?52:51,menu.capacity-(pos-start)+fields[i].length()),menu,i,null,-1,null,null));
                }
                var comparison=Comparison.forCondition(conditions[condition]);
                if(comparison!=null&&u32(rom,at+12)!=0&&u32(rom,at+12)!=EMPTY_KEY)lines.add(new Line(s,e,at+16,
                        Integer.toString((short)u16(rom,at+16)),triggers[trigger],6,null,0,comparison.symbol,-1,null,null));
                addButtonBinding(bindings,rom,scene,count,s,e,at,trigger,
                        choice?"Menú":"Diálogo");
            }
        }
        lines.addAll(bindings);
        return new StudioRomDialogue(terrain,base,ref,lines);
    }
    /** Add a remap only after recognizing the full event's own ABI. Never split a same-key sequence. */
    private static void addButtonBinding(List<Line> out,byte[] rom,int scene,int count,int s,int e,int at,
                                        int trigger,String label){
        int button=rom[at+2]&255;
        if(trigger!=GameEvent.Trigger.BUTTON.ordinal()||Integer.bitCount(button)!=1||(rom[at+3]&255)!=255)return;
        int occupied=0;
        for(int other=0;other<count;other++)if(other!=e){
            int neighbor=scene+GbaRomExporter.EVENTS_OFFSET+other*GbaRomExporter.EVENT_DATA_SIZE;
            if((rom[neighbor]&255)==GameEvent.Trigger.BUTTON.ordinal())occupied|=rom[neighbor+2]&255;
        }
        if((occupied&button)!=0)return;
        int alternatives=255&~(occupied|button);
        if(alternatives!=0)out.add(new Line(s,e,at+2,BUTTONS.get(Integer.numberOfTrailingZeros(button)),
                "Al pulsar · "+label,0,null,0,null,alternatives,null,null));
    }

    private static int terminatedAscii(byte[] rom,int start,int end,int max){
        for(int i=start;i<end&&i-start<=max;i++){
            if(rom[i]==0)return i;
            if(rom[i]<32||rom[i]>126)return -1;
        }
        return -1;
    }

    private static int nominalToneHz(int register){
        return register<2048?Math.min(ToneField.FREQUENCY.max,131072/(2048-register)):0;
    }

    private static boolean allZero(byte[] rom,int start,int end){
        for(int i=start;i<end;i++)if(rom[i]!=0)return false;
        return true;
    }

    public List<Line> lines(){return lines;}
    /** One picker entry for each complete menu; its fields still exist in the draft. */
    public List<Line> editorRows(){return lines.stream().filter(line->line.optionNumber()==0).toList();}

    public Edit plan(Line line,String entered)throws IOException{
        if(!lines.contains(line))throw new IOException("Este evento no pertenece a esta ROM.");
        return plan(line,entered,line.maxChars);
    }

    private Edit plan(Line line,String entered,int limit)throws IOException{
        if(line.sampleWaveform()){
            if(entered==null||entered.length()!=32||!entered.matches("[0-9A-Fa-f]{32}"))
                throw new IOException("Escribe exactamente 32 muestras hexadecimales (0–9, A–F).");
            String wave=entered.toUpperCase(java.util.Locale.ROOT);
            if(wave.equals(line.original))throw new IOException("La forma de onda no cambió.");
            return new Edit(line,wave);
        }
        if(line.musicPlayback()!=null){
            var mode=MusicPlayback.fromLabel(entered);
            if(mode==null||mode==line.musicPlayback())
                throw new IOException("Elige otra configuración de reproducción.");
            return new Edit(line,mode.label);
        }
        if(line.classicBattle){
            String spec=entered==null?"":entered.trim();
            if(spec.length()>32||!spec.matches("[0-9]{1,2} *, *[0-9]{1,2} *, *[0-9]{1,2}"))
                throw new IOException("Escribe tres enteros: vida rival, ataque propio, ataque rival.");
            String[] parts=spec.split(",");
            int hp=Integer.parseInt(parts[0].trim()),player=Integer.parseInt(parts[1].trim()),
                    enemy=Integer.parseInt(parts[2].trim());
            if(hp<1||hp>99||player<1||player>30||enemy<1||enemy>99)
                throw new IOException("Usa vida rival y ataque rival de 1 a 99, y ataque propio de 1 a 30.");
            String value=hp+","+player+","+enemy;
            if(value.equals(line.original))throw new IOException("Los valores no cambiaron.");
            return new Edit(line,value);
        }
        if(line.flagMode!=null){
            for(var mode:FlagMode.values())
                if(mode!=line.flagMode&&mode.label.equals(entered))return new Edit(line,mode.label);
            throw new IOException("Elige otra operación de bandera.");
        }
        if(line.item!=null&&!line.itemEffect){
            String amount=entered==null?"":entered.trim();
            if(!amount.matches("[0-9]{1,2}")||Integer.parseInt(amount)<1)
                throw new IOException("Escribe una cantidad entre 1 y 99.");
            String value=Integer.toString(Integer.parseInt(amount));
            if(value.equals(line.original))throw new IOException("La cantidad no cambió.");
            return new Edit(line,value);
        }
        if(line.musicLimit>0){
            var music=entered==null||entered.length()>200?null:GbaRomExporter.musicParameters(entered.trim());
            if(music==null||music.notes.length>line.musicLimit)
                throw new IOException("Usa BPM|NOTA:PULSOS (60–240 BPM, 1–4 pulsos, hasta "+line.musicLimit+" notas).");
            String canonical=StudioMusicSequence.canonical(music.bpm,music.notes);
            if(canonical==null||canonical.equals(line.original))throw new IOException("La secuencia no cambió.");
            return new Edit(line,canonical);
        }
        if(line.sceneJump()){
            String target=entered==null?"":entered.trim();
            if(!target.matches("[0-9]{1,3}")||!line.jump.candidates.contains(Integer.parseInt(target)))
                throw new IOException("Elige una escena distinta con un personaje inicial válido.");
            return new Edit(line,Integer.toString(Integer.parseInt(target)));
        }
        if(line.movementTarget()){
            String value=entered==null?"":entered.trim();
            if(!value.matches("[1-9][0-9]{0,2}")||value.equals(line.original)
                    ||line.moveObjects.stream().noneMatch(object->object.number()==Integer.parseInt(value)))
                throw new IOException("Elige otro objeto compatible en la misma escena.");
            return new Edit(line,value);
        }
        if(line.movement!=null){
            String pair=entered==null?"":entered.trim();
            if(pair.length()>32||!pair.matches("-?[0-9]{1,5} *, *-?[0-9]{1,5}"))
                throw new IOException("Escribe los dos valores enteros X, Y separados por una coma.");
            String[] parts=pair.split(",",2);
            int dx=Integer.parseInt(parts[0].trim()),dy=Integer.parseInt(parts[1].trim());
            if(line.scriptOperand!=null&&line.scriptOperand.absolutePosition()&&(dx<0||dy<0))
                throw new IOException("Las coordenadas de la posición no pueden ser negativas.");
            if(line.scriptOperand!=null&&line.scriptOperand.relativeMovement()
                    &&(dx<Byte.MIN_VALUE||dx>Byte.MAX_VALUE||dy<Byte.MIN_VALUE||dy>Byte.MAX_VALUE))
                throw new IOException("El desplazamiento del script limita cada eje a −128–127 px.");
            if(Math.abs(dx)>line.movement.maxX||Math.abs(dy)>line.movement.maxY)
                throw new IOException("El desplazamiento supera el tamaño de la escena.");
            String value=dx+","+dy;
            if(value.equals(line.original))throw new IOException("El desplazamiento no cambió.");
            return new Edit(line,value);
        }
        if(line.buttonBinding()){
            int button=entered==null?-1:BUTTONS.indexOf(entered);
            if(button<0||(line.availableButtons&(1<<button))==0)
                throw new IOException("Elige otro botón libre en esta escena.");
            return new Edit(line,entered);
        }
        if(line.tone!=null){
            String number=entered==null?"":entered.trim();
            var tone=line.tone;
            if(!number.matches("[0-9]{1,4}"))
                throw new IOException("Escribe un entero entre "+tone.min+" y "+tone.max+" "+tone.unit+".");
            int value=Integer.parseInt(number);
            if(value<tone.min||value>tone.max)throw new IOException("Valor fuera del rango del sonido.");
            if(tone.encode(value)==tone.encode(Integer.parseInt(line.original)))
                throw new IOException("El valor del sonido no cambió.");
            int nominal=tone.frequency()?nominalToneHz(tone.encode(value)):value;
            return new Edit(line,Integer.toString(nominal));
        }
        if(line.scriptItemName()){
            String item=normalizeText(entered,limit);
            int key=scriptItemKey(item);
            if(key==0||key==EMPTY_KEY||key==line.scriptOperand.key())
                throw new IOException("El nombre no distingue otro objeto del inventario.");
            return new Edit(line,item);
        }
        if(line.signedNumber()){
            String canonical=signedValue(entered);
            if(line.scriptOperand!=null&&line.scriptOperand.jumpDestination()){
                int step=Integer.parseInt(canonical);
                if(step<line.scriptOperand.firstDestination()||step>line.scriptOperand.destinationLimit())
                    throw new IOException("Elige un paso posterior dentro del mismo script.");
            }
            if(line.scriptOperand!=null&&line.scriptOperand.item()!=null&&Integer.parseInt(canonical)<1)
                throw new IOException("La cantidad del script debe estar entre 1 y 32767.");
            if(line.scriptOperand!=null&&line.scriptOperand.flagState()&&!canonical.equals("0")&&!canonical.equals("1"))
                throw new IOException("Elige una bandera apagada (0) o encendida (1).");
            if(line.scriptMode()==ScriptMode.DIVIDE&&canonical.equals("0"))
                throw new IOException("El divisor del script no puede ser cero.");
            if(canonical.equals(line.original))throw new IOException("El valor no cambió.");
            return new Edit(line,canonical);
        }
        String text=normalizeText(entered,limit);
        if(text.equals(line.original))throw new IOException("El texto no cambió.");
        return new Edit(line,text);
    }

    private static String normalizeText(String entered,int limit)throws IOException{
        if(limit<1)throw new IOException("Acorta antes otro texto del menú para liberar espacio.");
        if(entered==null||entered.length()>256)throw new IOException("Usa entre 1 y "+limit+" letras, números o espacios.");
        String text=Normalizer.normalize(entered,Normalizer.Form.NFD).replaceAll("\\p{M}+","")
                .toUpperCase(Locale.ROOT).trim();
        if(!text.matches("[A-Z0-9 ]{1,"+limit+"}"))
            throw new IOException("El motor visual muestra entre 1 y "+limit+" letras, números o espacios, sin signos.");
        return text;
    }

    private static String signedValue(String entered)throws IOException{
        String number=entered==null?"":entered.trim();
        if(!number.matches("-?[0-9]{1,5}"))
            throw new IOException("Escribe un entero entre -32768 y 32767.");
        int value=Integer.parseInt(number);
        if(value<Short.MIN_VALUE||value>Short.MAX_VALUE)
            throw new IOException("Escribe un entero entre -32768 y 32767.");
        return Integer.toString(value);
    }

    public Draft draft(){return new Draft();}

    public final class Draft {
        private static final int MAX_LINES=64, MAX_UNDO=128;
        private record Change(Line line,Edit before){}
        private record Step(List<Change> fields){}
        private final java.util.Map<Line,Edit> changes=new java.util.LinkedHashMap<>();
        private final java.util.ArrayDeque<Step> history=new java.util.ArrayDeque<>();
        StudioRomTerrain terrain(){return terrain;}
        public int count(){return changes.size();}
        public String text(Line line){
            var edit=changes.get(line);
            return edit==null?line.original:edit.replacement;
        }
        public int limit(Line line){
            if(!lines.contains(line))throw new IllegalArgumentException("Diálogo de otra ROM.");
            if(line.scriptItemName()){
                var group=line.scriptOperand.itemNames();
                int available=group.end()-group.start()-1;
                for(Line other:lines)if(other!=line&&other.scriptItemName()&&other.scriptOperand.itemNames().equals(group))
                    available-=text(other).length()+1;
                return Math.min(line.maxChars,available);
            }
            if(line.choice==null)return line.maxChars;
            int available=line.choice.capacity-line.choice.originals.length;
            for(Line other:lines)if(other!=line&&other.choice==line.choice)
                available-=text(other).length();
            return Math.min(line.choicePrompt()?52:51,available);
        }
        public Edit plan(Line line,String entered)throws IOException{
            if(!lines.contains(line))throw new IOException("Este evento no pertenece a esta ROM.");
            if(line.scriptMode()!=null)return planScriptMode(line,scriptMode(line),entered);
            if(line.variableMode()!=null)return planVariable(line,variableMode(line),entered);
            if(line.comparison()!=null)return planComparison(line,comparison(line),entered);
            return StudioRomDialogue.this.plan(line,entered,limit(line));
        }
        /** Companion row of a conditional branch in this exact editable script. */
        public Line branchDestination(Line condition){
            if(condition==null||!lines.contains(condition)||condition.scriptOperand==null
                    ||condition.scriptOperand.jumpDestination()||condition.comparison()==null)return null;
            return lines.stream().filter(row->row.scene==condition.scene&&row.event==condition.event
                    &&row.start==condition.start-5&&row.scriptOperand!=null&&row.scriptOperand.jumpDestination()
                    &&row.scriptOperand.instruction()==condition.scriptOperand.instruction()).findFirst().orElse(null);
        }

        public final class BranchEdit {
            private final Line condition,destination;
            private final Edit beforeCondition,beforeDestination,nextCondition,nextDestination;
            public final String threshold,target;
            private BranchEdit(Line condition,Line destination,Edit nextCondition,Edit nextDestination,
                               String threshold,String target){
                this.condition=condition;this.destination=destination;
                this.beforeCondition=changes.get(condition);this.beforeDestination=changes.get(destination);
                this.nextCondition=nextCondition;this.nextDestination=nextDestination;
                this.threshold=threshold;this.target=target;
            }
            private Draft owner(){return Draft.this;}
        }

        /** Validate the complete branch before offering a single review/undo step. */
        public BranchEdit planBranch(Line condition,Comparison mode,String entered,String targetStep)throws IOException{
            var destination=branchDestination(condition);
            if(destination==null||mode==null)throw new IOException("Selecciona un salto condicional reconocido.");
            String threshold=signedValue(entered);
            String target=targetStep!=null?targetStep.trim():"";
            if(!target.matches("[0-9]{1,3}"))throw new IOException("Escribe un número de paso válido.");
            target=Integer.toString(Integer.parseInt(target));
            if(mode==comparison(condition)&&threshold.equals(text(condition))&&target.equals(text(destination)))
                throw new IOException("El salto no cambió.");
            Edit nextCondition=mode==condition.comparison()&&threshold.equals(condition.original)
                    ?null:planComparison(condition,mode,threshold);
            Edit nextDestination=target.equals(destination.original)?null:StudioRomDialogue.this.plan(destination,target);
            return new BranchEdit(condition,destination,nextCondition,nextDestination,threshold,target);
        }

        public void applyBranch(BranchEdit edit)throws IOException{
            if(edit==null||edit.owner()!=this||changes.get(edit.condition)!=edit.beforeCondition
                    ||changes.get(edit.destination)!=edit.beforeDestination)
                throw new IOException("El borrador cambió. Revisa el salto de nuevo.");
            var prior=new ArrayList<Change>();
            if(edit.beforeCondition!=null||edit.nextCondition!=null)prior.add(new Change(edit.condition,edit.beforeCondition));
            if(edit.beforeDestination!=null||edit.nextDestination!=null)prior.add(new Change(edit.destination,edit.beforeDestination));
            int count=changes.size()-prior.stream().mapToInt(change->change.before==null?0:1).sum()
                    +(edit.nextCondition==null?0:1)+(edit.nextDestination==null?0:1);
            if(count>MAX_LINES)throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            remember(prior);
            put(edit.condition,edit.nextCondition);put(edit.destination,edit.nextDestination);
        }

        public Line movementPartner(Line line){
            if(line==null||!lines.contains(line)||line.scriptOperand==null
                    ||!(line.scriptOperand.relativeMovement()||line.scriptOperand.absolutePosition()))return null;
            boolean target=line.scriptMoveTarget();
            return lines.stream().filter(row->row!=line&&row.scene==line.scene&&row.event==line.event
                    &&row.scriptOperand==line.scriptOperand&&(target?row.movement!=null:row.scriptMoveTarget()))
                    .findFirst().orElse(null);
        }

        public final class MovementEdit {
            private final Line target,vector;
            private final Edit beforeTarget,beforeVector,nextTarget,nextVector;
            public final String object,coordinates;
            private MovementEdit(Line target,Line vector,Edit nextTarget,Edit nextVector,String object,String coordinates){
                this.target=target;this.vector=vector;this.beforeTarget=changes.get(target);
                this.beforeVector=changes.get(vector);this.nextTarget=nextTarget;this.nextVector=nextVector;
                this.object=object;this.coordinates=coordinates;
            }
            private Draft owner(){return Draft.this;}
        }

        public MovementEdit planMovement(Line row,String object,String coordinates)throws IOException{
            Line partner=movementPartner(row);
            if(partner==null)throw new IOException("Selecciona un paso de movimiento reconocido.");
            Line target=row.scriptMoveTarget()?row:partner, vector=target==row?partner:row;
            object=object==null?"":object.trim();
            String pair=coordinates==null?"":coordinates.trim();
            if(pair.length()>32||!pair.matches("-?[0-9]{1,5} *, *-?[0-9]{1,5}"))
                throw new IOException("Escribe los dos valores enteros X, Y separados por una coma.");
            String[] parts=pair.split(",",2);
            pair=Integer.parseInt(parts[0].trim())+","+Integer.parseInt(parts[1].trim());
            Edit nextTarget=target.original.equals(object)?null:StudioRomDialogue.this.plan(target,object);
            Edit nextVector=vector.original.equals(pair)?null:StudioRomDialogue.this.plan(vector,pair);
            if(object.equals(text(target))&&pair.equals(text(vector)))throw new IOException("El movimiento no cambió.");
            return new MovementEdit(target,vector,nextTarget,nextVector,object,pair);
        }

        public void applyMovement(MovementEdit edit)throws IOException{
            if(edit==null||edit.owner()!=this||changes.get(edit.target)!=edit.beforeTarget
                    ||changes.get(edit.vector)!=edit.beforeVector)
                throw new IOException("El borrador cambió. Revisa el movimiento de nuevo.");
            int count=changes.size()-(edit.beforeTarget==null?0:1)-(edit.beforeVector==null?0:1)
                    +(edit.nextTarget==null?0:1)+(edit.nextVector==null?0:1);
            if(count>MAX_LINES)throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            remember(List.of(new Change(edit.target,edit.beforeTarget),new Change(edit.vector,edit.beforeVector)));
            put(edit.target,edit.nextTarget);put(edit.vector,edit.nextVector);
        }

        public ScriptFlagMode scriptFlagMode(Line line){
            if(line==null||!lines.contains(line)||line.scriptOperand==null||!line.scriptOperand.flagState())
                throw new IllegalArgumentException("No es una bandera de este script.");
            return ScriptFlagMode.fromToken(text(line));
        }
        public Edit planScriptFlag(Line line,ScriptFlagMode mode)throws IOException{
            if(line==null||!lines.contains(line)||line.scriptOperand==null||!line.scriptOperand.flagState()||mode==null)
                throw new IOException("Selecciona una operación de bandera válida.");
            if(mode.token.equals(line.original))throw new IOException("La operación no cambió.");
            return new Edit(line,mode.token);
        }
        public ScriptMode scriptMode(Line line){
            if(line==null||!lines.contains(line)||line.scriptMode()==null)
                throw new IllegalArgumentException("No es una operación de este script.");
            var edit=changes.get(line);
            return edit==null?line.scriptMode():edit.scriptMode;
        }
        public Edit planScriptMode(Line line,ScriptMode mode,String entered)throws IOException{
            if(line==null||!lines.contains(line)||line.scriptMode()==null||mode==null)
                throw new IOException("Selecciona una operación aritmética válida.");
            String value=signedValue(entered);
            if(mode==ScriptMode.DIVIDE&&value.equals("0"))throw new IOException("El divisor del script no puede ser cero.");
            if(mode==line.scriptMode()&&value.equals(line.original))throw new IOException("La operación no cambió.");
            return new Edit(line,value,null,null,mode);
        }
        public VariableMode variableMode(Line line){
            if(!lines.contains(line)||line.variableMode()==null)throw new IllegalArgumentException("No es una variable de esta ROM.");
            var edit=changes.get(line);
            return edit==null?line.variableMode():edit.variableMode;
        }
        public Edit planVariable(Line line,VariableMode mode,String entered)throws IOException{
            if(line==null||!lines.contains(line)||line.variableMode()==null||mode==null)
                throw new IOException("Selecciona una operación de variable válida.");
            String value=signedValue(entered);
            if(mode==line.variableMode()&&value.equals(line.original))throw new IOException("La variable no cambió.");
            return new Edit(line,value,mode);
        }
        public Comparison comparison(Line line){
            if(line==null||!lines.contains(line)||line.comparison()==null)
                throw new IllegalArgumentException("No es una comparación de esta ROM.");
            var edit=changes.get(line);
            return edit==null?line.comparison():edit.comparison;
        }
        public Edit planComparison(Line line,Comparison operation,String entered)throws IOException{
            if(line==null||!lines.contains(line)||line.comparison()==null||operation==null)
                throw new IOException("Selecciona un operador de comparación válido.");
            String value=signedValue(entered);
            if(operation==line.comparison()&&value.equals(line.original))
                throw new IOException("La condición no cambió.");
            return new Edit(line,value,null,operation);
        }
        public FlagMode flagMode(Line line){
            if(line==null||!lines.contains(line)||line.flagMode==null)
                throw new IllegalArgumentException("No es una bandera de esta ROM.");
            String current=text(line);
            for(var mode:FlagMode.values())if(mode.label.equals(current))return mode;
            throw new IllegalStateException("Operación de bandera no reconocida.");
        }
        public Edit planFlag(Line line,FlagMode mode)throws IOException{
            if(line==null||!lines.contains(line)||line.flagMode==null||mode==null)
                throw new IOException("Selecciona una operación de bandera válida.");
            return plan(line,mode.label);
        }
        public List<Integer> sceneChoices(Line line){
            if(!lines.contains(line)||!line.sceneJump())return List.of();
            var list=new ArrayList<Integer>();
            list.add(Integer.parseInt(line.original));
            list.addAll(line.jump.candidates);
            return List.copyOf(list);
        }
        public List<String> buttonChoices(Line line){
            if(!lines.contains(line)||!line.buttonBinding())return List.of();
            var choices=new ArrayList<String>();
            for(String button:BUTTONS){
                if(button.equals(text(line))||button.equals(line.original)
                        || (line.availableButtons&(1<<BUTTONS.indexOf(button)))!=0&&!occupiedInDraft(line,button))
                    choices.add(button);
            }
            return List.copyOf(choices);
        }
        private boolean occupiedInDraft(Line line,String button){
            for(var other:changes.values())if(other.line!=line&&other.line.buttonBinding()
                    &&other.line.scene==line.scene&&other.replacement.equals(button))return true;
            return false;
        }
        public void add(Edit edit)throws IOException{
            if(edit==null||edit.source()!=StudioRomDialogue.this)throw new IOException("Diálogo de otra ROM.");
            set(edit.line,edit);
        }
        public void restore(Line line)throws IOException{
            if(!lines.contains(line))throw new IOException("Diálogo de otra ROM.");
            set(line,null);
        }
        /** Restore all edited fields of the selected event as one undo step. */
        public boolean restoreEvent(Line row)throws IOException{
            if(row==null||!lines.contains(row))throw new IOException("Evento de otra ROM.");
            var prior=new ArrayList<Change>();
            for(var edit:changes.values())
                if(edit.line.scene==row.scene&&edit.line.event==row.event)
                    prior.add(new Change(edit.line,edit));
            if(prior.isEmpty())return false;
            remember(prior);
            for(var change:prior)put(change.line,null);
            return true;
        }
        private void set(Line line,Edit next)throws IOException{
            Edit old=changes.get(line);
            if(old==next||old!=null&&next!=null&&old.replacement.equals(next.replacement)
                    &&old.variableMode==next.variableMode&&old.comparison==next.comparison&&old.scriptMode==next.scriptMode)return;
            if(next!=null&&old==null&&changes.size()==MAX_LINES)throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            if(line.buttonBinding()&&next!=null&&occupiedInDraft(line,next.replacement))
                throw new IOException("Otro evento del borrador ya usa ese botón.");
            if(line.scriptItemName()&&(next==null?line.original:next.replacement).length()>limit(line))
                throw new IOException("Los nombres del script superan su espacio. Acorta primero otro nombre.");
            if(line.choice!=null&&(next==null?line.original:next.replacement).length()>limit(line))
                throw new IOException("El encabezado y las opciones superan juntos el espacio del menú.");
            remember(List.of(new Change(line,old)));
            put(line,next);
        }
        private void put(Line line,Edit edit){
            if(edit==null)changes.remove(line);else changes.put(line,edit);
        }
        public String scriptGrantItem(Line line){
            if(!lines.contains(line)||line.scriptOperand==null||line.scriptOperand.item()==null)
                throw new IllegalArgumentException("Entrega de script no reconocida.");
            return lines.stream().filter(other->other.scene==line.scene&&other.event==line.event
                            &&other.scriptItemName()&&other.scriptOperand.instruction()==line.scriptOperand.instruction())
                    .findFirst().map(this::text).orElse(line.scriptOperand.item());
        }
        public String editorLabel(Line line){
            if(!lines.contains(line))throw new IllegalArgumentException("Evento de otra ROM.");
            String current=text(line);
            if(line.scriptOperand!=null&&line.scriptOperand.flagState())return line.label()+" · "+
                    scriptFlagMode(line).label;
            if(line.scriptMode()!=null&&changes.containsKey(line))return line.label()+" → "+scriptMode(line).label+" "+current;
            if(line.variableMode()!=null&&changes.containsKey(line))return line.label()+" → "+variableMode(line).label+" "+current;
            if(line.comparison()!=null&&changes.containsKey(line))return line.label()+" → "+comparison(line).symbol+" "+current;
            if(line.movementTarget()){
                int selected=Integer.parseInt(current);
                return "Escena "+(line.scene+1)+" · Evento "+(line.event+1)+" · "
                        +(line.removalTarget()?line.scriptOperand.label():line.scriptMoveTarget()
                        ?"Script · Paso "+line.scriptOperand.instruction()+" · "
                        +(line.scriptOperand.spawnPosition()?"Objeto que se copia":
                            line.scriptOperand.absolutePosition()?"Objeto que se recoloca":"Objeto que se mueve")
                        :"Objeto del movimiento")+"\n"
                        +line.moveObjects.stream().filter(object->object.number()==selected).findFirst().orElseThrow().label();
            }
            if(line.scriptOperand!=null&&line.scriptOperand.item()!=null)
                return "Escena "+(line.scene+1)+" · Evento "+(line.event+1)+" · "+line.trigger
                        +" · Script · Paso "+line.scriptOperand.instruction()+" · Entregar "+scriptGrantItem(line)
                        +"\n"+current;
            if(!line.choicePrompt())return current.equals(line.original)?line.label():line.label()+" → "+current;
            var fields=menuFields(line);
            int edited=0;
            for(var field:fields)if(changes.containsKey(field))edited++;
            return "Escena "+(line.scene+1)+" · Evento "+(line.event+1)+" · "+line.trigger
                    +" · Menú de "+(fields.size()-1)+" opciones"+(edited==0?"":" · "+edited+" cambios")
                    +"\n"+current;
        }
        public Line musicPartner(Line line){
            if(line==null||!lines.contains(line)||line.musicLimit==0&&line.musicPlayback()==null)return null;
            return lines.stream().filter(other->other.scene==line.scene&&other.event==line.event
                    &&(line.musicLimit>0?other.musicPlayback()!=null:other.musicLimit>0)).findFirst().orElse(null);
        }

        /** Update the score and playback flags together, after validating both. */
        public void replaceMusic(Line line,MusicPlayback mode,String entered)throws IOException{
            var partner=musicPartner(line);
            if(partner==null||mode==null)throw new IOException("Elige una secuencia con reproducción editable.");
            Line score=line.musicLimit>0?line:partner, playback=score==line?partner:line;
            String value=entered==null?"":entered.trim();
            var music=value.length()>200?null:GbaRomExporter.musicParameters(value);
            if(music==null||music.notes.length>score.musicLimit)
                throw new IOException("Usa BPM|NOTA:PULSOS (60–240 BPM, 1–4 pulsos, hasta "+score.musicLimit+" notas).");
            value=StudioMusicSequence.canonical(music.bpm,music.notes);
            if(value==null)throw new IOException("La secuencia no se puede representar.");
            if(value.equals(text(score))&&mode.label.equals(text(playback)))return;
            Edit previousScore=changes.get(score), previousPlayback=changes.get(playback);
            Edit nextScore=value.equals(score.original)?null:new Edit(score,value);
            Edit nextPlayback=mode==playback.musicPlayback()?null:new Edit(playback,mode.label);
            if(changes.size()-(previousScore==null?0:1)-(previousPlayback==null?0:1)
                    +(nextScore==null?0:1)+(nextPlayback==null?0:1)>MAX_LINES)
                throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            remember(List.of(new Change(score,previousScore),new Change(playback,previousPlayback)));
            put(score,nextScore);put(playback,nextPlayback);
        }

        public List<Line> menuFields(Line line){
            if(!lines.contains(line)||line.choice==null)return List.of();
            return lines.stream().filter(field->field.choice==line.choice).toList();
        }
        public List<Line> grantNameFields(Line line){
            if(!lines.contains(line)||!line.scriptItemName())return List.of();
            var range=line.scriptOperand.itemNames();
            return lines.stream().filter(field->field.scriptItemName()
                    &&field.scriptOperand.itemNames().equals(range)).toList();
        }
        public List<Line> grantQuantityFields(Line line){
            var names=grantNameFields(line);
            var quantities=new ArrayList<Line>();
            for(var name:names){
                var matches=lines.stream().filter(other->other.scene==name.scene&&other.event==name.event
                        &&other.scriptOperand!=null&&other.scriptOperand.item()!=null
                        &&other.scriptOperand.instruction()==name.scriptOperand.instruction()).toList();
                if(matches.size()!=1)return List.of();
                quantities.add(matches.get(0));
            }
            return List.copyOf(quantities);
        }

        /** Replace a verified script's grant names as one budget check and undo step. */
        public void replaceGrantNames(Line line,List<String> entered)throws IOException{
            replaceGrants(line,entered,null);
        }

        /** Replace the names and quantities of all recognized grants as a single undo step. */
        public void replaceGrants(Line line,List<String> entered,List<String> amounts)throws IOException{
            var fields=grantNameFields(line);
            var quantities=amounts==null?List.<Line>of():grantQuantityFields(line);
            if(fields.isEmpty()||entered==null||entered.size()!=fields.size()
                    ||amounts!=null&&(amounts.size()!=fields.size()||quantities.size()!=fields.size()))
                throw new IOException("Elige un script y conserva su número de entregas.");
            var range=line.scriptOperand.itemNames();
            int used=fields.size(), count=changes.size();
            var next=new ArrayList<Edit>();
            var prior=new ArrayList<Change>();
            for(int i=0;i<fields.size();i++){
                Line field=fields.get(i);
                String raw=entered.get(i);
                String value=text(field).equals(raw)?raw:normalizeText(raw,field.maxChars);
                used+=value.length();
                if(value.equals(text(field)))continue;
                Edit before=changes.get(field);
                Edit after=value.equals(field.original)?null:StudioRomDialogue.this.plan(field,value,field.maxChars);
                prior.add(new Change(field,before));
                next.add(after);
                count+=(after==null?0:1)-(before==null?0:1);
            }
            if(used>range.end()-range.start())
                throw new IOException("Los nombres del script superan juntos el espacio de las entregas.");
            for(int i=0;i<quantities.size();i++){
                var field=quantities.get(i);
                String value=signedValue(amounts.get(i));
                if(Integer.parseInt(value)<1)throw new IOException("La cantidad del script debe estar entre 1 y 32767.");
                if(value.equals(text(field)))continue;
                Edit before=changes.get(field);
                Edit after=value.equals(field.original)?null:StudioRomDialogue.this.plan(field,value,field.maxChars);
                prior.add(new Change(field,before));
                next.add(after);
                count+=(after==null?0:1)-(before==null?0:1);
            }
            if(count>MAX_LINES)throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            if(prior.isEmpty())return;
            remember(prior);
            for(int i=0;i<prior.size();i++)put(prior.get(i).line,next.get(i));
        }

        /** Rewrite all existing fields together, without depending on intermediate byte budgets. */
        public void replaceMenu(Line line,List<String> entered)throws IOException{
            var fields=menuFields(line);
            if(fields.isEmpty()||entered==null||entered.size()!=fields.size())
                throw new IOException("Elige un menú y conserva su número de opciones.");
            int used=fields.size(), count=changes.size();
            var next=new ArrayList<Edit>();
            var prior=new ArrayList<Change>();
            for(int i=0;i<fields.size();i++){
                Line field=fields.get(i);
                String raw=entered.get(i);
                String value=text(field).equals(raw)?raw:normalizeText(raw,i==0?52:51);
                used+=value.length();
                Edit before=changes.get(field);
                Edit after=value.equals(field.original)?null:new Edit(field,value);
                if(!value.equals(text(field))){
                    prior.add(new Change(field,before));
                    next.add(after);
                    count+=(after==null?0:1)-(before==null?0:1);
                }
            }
            if(used>line.choice.capacity)
                throw new IOException("El encabezado y las opciones superan juntos el espacio del menú.");
            if(count>MAX_LINES)throw new IOException("Exporta este borrador antes de añadir más diálogos.");
            if(prior.isEmpty())return;
            remember(prior);
            for(int i=0;i<prior.size();i++)put(prior.get(i).line,next.get(i));
        }
        private void remember(List<Change> fields){
            if(history.size()==MAX_UNDO)history.removeFirst();
            history.addLast(new Step(List.copyOf(fields)));
        }
        public boolean canUndo(){return !history.isEmpty();}
        public void undo(){
            var step=history.pollLast();
            if(step!=null)for(var change:step.fields)put(change.line,change.before);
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
        void apply(byte[] rom){
            var menus=new java.util.LinkedHashMap<Choice,String[]>();
            var names=new java.util.LinkedHashMap<ScriptNames,java.util.Map<Line,String>>();
            for(Edit edit:edits){
                var line=edit.line;
                if(line.choice==null)edit.writeDialogue(rom);
                else menus.computeIfAbsent(line.choice,key->key.originals.clone())[line.field]=edit.replacement;
                if(line.scriptItemName())names.computeIfAbsent(line.scriptOperand.itemNames(),key->new java.util.HashMap<>())
                        .put(line,edit.replacement);
            }
            menus.forEach((menu,values)->menu.write(rom,values));
            names.forEach((range,values)->{
                // Rebuild each validated suffix once, in original instruction order.
                int cursor=range.start();
                java.util.Arrays.fill(rom,range.start(),range.end(),(byte)0);
                for(Line line:lines)if(line.scriptItemName()&&line.scriptOperand.itemNames().equals(range)){
                    byte[] label=values.getOrDefault(line,line.original).getBytes(StandardCharsets.US_ASCII);
                    System.arraycopy(label,0,rom,cursor,label.length);
                    cursor+=label.length+1;
                }
            });
        }
    }

    public final class Edit {
        private final Line line;
        public final String replacement;
        private final VariableMode variableMode;
        private final Comparison comparison;
        private final ScriptMode scriptMode;
        private Edit(Line line,String replacement){this(line,replacement,line.variableMode(),line.comparison());}
        private Edit(Line line,String replacement,VariableMode variableMode){this(line,replacement,variableMode,null);}
        private Edit(Line line,String replacement,VariableMode variableMode,Comparison comparison){
            this(line,replacement,variableMode,comparison,line.scriptMode());
        }
        private Edit(Line line,String replacement,VariableMode variableMode,Comparison comparison,ScriptMode scriptMode){
            this.line=line;this.replacement=replacement;this.variableMode=variableMode;this.comparison=comparison;
            this.scriptMode=scriptMode;
        }
        public void export(File path)throws IOException{
            Draft draft=draft();
            draft.add(this);
            draft.snapshot().export(path);
        }
        private StudioRomDialogue source(){return StudioRomDialogue.this;}
        private void writeDialogue(byte[] rom){
            if(line.scriptItemName()){
                int key=scriptItemKey(replacement);
                for(int i=0;i<4;i++)rom[line.start+i]=(byte)(key>>>(8*i));
                return;
            }
            if(line.scriptOperand!=null&&line.scriptOperand.jumpDestination()){
                int target=Integer.parseInt(replacement)-1;
                if(line.scriptOperand.comparator()!=null){
                    int at=line.start-1;
                    // The comparison row may already have changed the selector.
                    int selector=(rom[at]&255)==GameScriptCompiler.Op.JUMP_IF.id
                            ?rom[at+1]&7:(rom[at]&255)-GameScriptCompiler.Op.JUMP_IF_EQ.id;
                    rom[at]=(byte)(target<32?GameScriptCompiler.Op.JUMP_IF.id:WIDE_SCRIPT_COMPARISONS.get(selector).id);
                    rom[at+1]=(byte)(target<32?(target<<3)|selector:target);
                }else rom[line.start]=(byte)target;
                return;
            }
            if(line.sampleWaveform()){
                for(int i=0;i<16;i++){
                    int low=HEX_NIBBLES.indexOf(replacement.charAt(i*2));
                    int high=HEX_NIBBLES.indexOf(replacement.charAt(i*2+1));
                    rom[line.start+i]=(byte)(low|(high<<4));
                }
                return;
            }
            if(line.musicPlayback()!=null){
                int value=MusicPlayback.fromLabel(replacement).bits;
                rom[line.start]=(byte)((rom[line.start]&~3)|value);
                return;
            }
            if(line.classicBattle){
                String[] stats=replacement.split(",");
                rom[line.start+8]=(byte)Integer.parseInt(stats[0]);
                rom[line.start+10]=(byte)Integer.parseInt(stats[1]);
                rom[line.start+4]=(byte)Integer.parseInt(stats[2]);
                return;
            }
            if(line.scriptOperand!=null&&line.scriptOperand.flagState()){
                var mode=ScriptFlagMode.fromToken(replacement);
                rom[line.start-6]=(byte)(mode==ScriptFlagMode.TOGGLE
                        ?GameScriptCompiler.Op.TOGGLE.id:GameScriptCompiler.Op.FLAG.id);
                rom[line.start]=(byte)(mode==ScriptFlagMode.ON?1:0);
                rom[line.start+1]=0;
                return;
            }
            if(line.flagMode!=null){
                for(var mode:FlagMode.values())if(mode.label.equals(replacement)){
                    rom[line.start]=(byte)mode.action.ordinal();return;
                }
                throw new IllegalStateException("Operación de bandera no reconocida.");
            }
            if(line.musicLimit>0){
                var music=GbaRomExporter.musicParameters(replacement);
                int row=GbaRomExporter.GAME_DATA_OFFSET+GbaRomExporter.SCENES_OFFSET
                        +line.scene*GbaRomExporter.SCENE_STRIDE+GbaRomExporter.EVENTS_OFFSET
                        +line.event*GbaRomExporter.EVENT_DATA_SIZE;
                rom[row+8]=(byte)music.notes.length;rom[row+9]=0;
                rom[row+10]=(byte)music.bpm;rom[row+11]=0;
                java.util.Arrays.fill(rom,line.start,line.start+line.musicLimit*3,(byte)0);
                for(int i=0;i<music.notes.length;i++){
                    int[] note=music.notes[i];
                    int at=line.start+i*3;
                    rom[at]=(byte)note[0];rom[at+1]=(byte)(note[0]>>>8);rom[at+2]=(byte)note[1];
                }
                return;
            }
            if(line.sceneJump()){
                rom[line.start]=(byte)(Integer.parseInt(replacement)-1);
                return;
            }
            if(line.movementTarget()){
                rom[line.start]=(byte)(Integer.parseInt(replacement)-1);
                return;
            }
            if(line.movement!=null){
                String[] delta=replacement.split(",",2);
                int dx=Integer.parseInt(delta[0]),dy=Integer.parseInt(delta[1]);
                if(line.scriptOperand!=null&&line.scriptOperand.absolutePosition()){
                    rom[line.start]=(byte)dy;rom[line.start+1]=(byte)(dy>>>8);
                    rom[line.start+2]=(byte)dx;rom[line.start+3]=(byte)(dx>>>8);
                    rom[line.start+4]=(byte)dy;rom[line.start+5]=(byte)dx;
                    return;
                }
                rom[line.start]=(byte)dx;
                if(line.scriptOperand!=null&&line.scriptOperand.relativeMovement()){
                    rom[line.start+1]=(byte)dy;
                    return;
                }
                rom[line.start+1]=(byte)(dx>>>8);
                rom[line.start+2]=(byte)dy;
                rom[line.start+3]=(byte)(dy>>>8);
                return;
            }
            if(line.buttonBinding()){
                rom[line.start]=(byte)(1<<BUTTONS.indexOf(replacement));
                return;
            }
            if(line.numeric()){
                // Variable actions share the same signed value, key, and optional condition prefix ABI.
                if(scriptMode!=null)rom[line.start-6]=(byte)scriptMode.operation.id;
                if(variableMode!=null)rom[line.start-7]=(byte)variableMode.opcode;
                if(comparison!=null){
                    if(line.scriptOperand!=null){
                        int selector=SCRIPT_COMPARATORS.indexOf(comparison.symbol);
                        // The destination row can already have changed the encoding.
                        if((rom[line.start-6]&255)==GameScriptCompiler.Op.JUMP_IF.id){
                            int aux=line.start-5;
                            rom[aux]=(byte)((rom[aux]&0xf8)|selector);
                        }else rom[line.start-6]=(byte)WIDE_SCRIPT_COMPARISONS.get(selector).id;
                    }else rom[line.start-10]=(byte)comparison.condition.ordinal();
                }
                int threshold=Integer.parseInt(replacement);
                if(line.tone!=null)threshold=line.tone.encode(threshold);
                rom[line.start]=(byte)threshold;
                rom[line.start+1]=(byte)(threshold>>>8);
                return;
            }
            byte[] text=replacement.getBytes(StandardCharsets.US_ASCII);
            java.util.Arrays.fill(rom,line.start,line.start+DISPLAY_CHARS+1,(byte)0);
            System.arraycopy(text,0,rom,line.start,text.length);
        }
    }
    private static int u32(byte[] a,int i){return u16(a,i)|(u16(a,i+2)<<16);}
    private static int u16(byte[] a,int i){return (a[i]&255)|(a[i+1]&255)<<8;}
}
