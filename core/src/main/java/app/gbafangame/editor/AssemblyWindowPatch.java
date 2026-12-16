package app.gbafangame.editor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import studio.gba.core.GbaCodeInspector;

/** Reimports only Studio's fixed-width byte literals; never invokes an assembler. */
public final class AssemblyWindowPatch {
    public static final int MAX_TEXT=64*1024, MAX_CHANGES=16, MAX_WINDOWS=8;
    private static final int HEADER=192;
    private static final Pattern META=Pattern.compile(
        " \\* ROM bytes: [0-9]+; inicio CPU: 0x([0-9A-F]{8}); offset ROM: 0x[0-9A-F]{8}; modo: (ARM|THUMB)");
    private static final Pattern DATA=Pattern.compile(
        "  \\.byte (0x[0-9A-Fa-f]{2}(?:, 0x[0-9A-Fa-f]{2}){0,3})");

    private AssemblyWindowPatch(){}

    private static final class Change {
        final int offset,before,after;
        Change(int offset,int before,int after){this.offset=offset;this.before=before;this.after=after;}
    }

    public static final class Draft {
        private final CompiledBpsExport.Reference base;
        private final List<Change> changes;
        private final List<GbaCodeInspector.Row> rows;
        private final GbaCodeInspector.Mode mode;
        private Draft(CompiledBpsExport.Reference base,List<Change> changes,
                      List<GbaCodeInspector.Row> rows,GbaCodeInspector.Mode mode){
            this.base=base;this.changes=List.copyOf(changes);this.rows=List.copyOf(rows);this.mode=mode;
        }
        public String review(){
            StringBuilder out=new StringBuilder();
            for(Change c:changes)out.append(String.format(Locale.ROOT,"0x%08X: %02X → %02X\n",
                GbaCodeInspector.ROM_BASE+c.offset,c.before,c.after));
            return out.toString();
        }
        public void export(File original,File patch)throws IOException{
            combine(List.of(this)).export(original,patch);
        }
        private int start(){return rows.get(0).address;}
        private int end(){
            var last=rows.get(rows.size()-1);
            return last.address+last.width;
        }
        private void verifyEdited(File copy)throws IOException{
            var edited=GbaCodeInspector.inspect(copy,start(),mode,rows.size());
            if(edited.size()!=rows.size())throw new IOException("La edición cambió los límites de instrucciones");
            for(int i=0;i<rows.size();i++){
                var before=rows.get(i);var after=edited.get(i);
                if(before.width!=after.width||before.address!=after.address)
                    throw new IOException("La edición cambió los límites de instrucciones");
                if(before.raw!=after.raw&&(after.kind==GbaCodeInspector.Kind.UNKNOWN||
                                          after.kind==GbaCodeInspector.Kind.TRUNCATED))
                    throw new IOException("La edición creó una instrucción no reconocida");
            }
        }
    }

    public static Batch combine(List<Draft> drafts)throws IOException{
        if(drafts==null||drafts.isEmpty()||drafts.size()>MAX_WINDOWS||drafts.stream().anyMatch(java.util.Objects::isNull))
            throw new IOException("Elige entre 1 y 8 ventanas ASM válidas");
        var sorted=new ArrayList<>(drafts);
        sorted.sort(Comparator.comparingInt(Draft::start));
        var base=sorted.get(0).base;
        int end=0;
        for(var draft:sorted){
            if(draft.base.size!=base.size||!draft.base.sha256.equals(base.sha256))
                throw new IOException("Las ventanas no pertenecen a la misma ROM base");
            if(draft.start()<end)throw new IOException("Las ventanas ASM se solapan");
            end=draft.end();
        }
        return new Batch(base,sorted);
    }

    public static final class Batch {
        private final CompiledBpsExport.Reference base;
        private final List<Draft> drafts;
        private Batch(CompiledBpsExport.Reference base,List<Draft> drafts){
            this.base=base;this.drafts=List.copyOf(drafts);
        }
        public String review(){
            StringBuilder out=new StringBuilder();
            for(Draft draft:drafts){
                if(drafts.size()>1)out.append(String.format(Locale.ROOT,"%s · 0x%08X\n",draft.mode,draft.start()));
                out.append(draft.review());
            }
            return out.toString();
        }
        public void export(File original,File patch)throws IOException{
            if(Files.exists(patch.toPath())&&Files.isSameFile(original.toPath(),patch.toPath()))
                throw new IOException("El destino no puede ser la ROM original");
            Path copy=Files.createTempFile(patch.getAbsoluteFile().toPath().getParent(),".gba-asm-edit-",".part");
            try{
                Files.copy(original.toPath(),copy,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                CompiledBpsExport.inspectReference(copy.toFile(),base.identity());
                try(RandomAccessFile target=new RandomAccessFile(copy.toFile(),"rw")){
                    for(Draft draft:drafts)for(Change c:draft.changes){
                        target.seek(c.offset);
                        if(target.readUnsignedByte()!=c.before)throw new IOException("Cambió la ventana original");
                        target.seek(c.offset);target.write(c.after);
                    }
                }
                for(Draft draft:drafts)draft.verifyEdited(copy.toFile());
                if(CompiledBpsExport.export(original,base,copy.toFile(),patch).noOp)
                    throw new IOException("Sin cambios para exportar");
            }finally{Files.deleteIfExists(copy);}
        }
    }

    public static Draft inspect(File original,InputStream source)throws IOException{
        ByteArrayOutputStream input=new ByteArrayOutputStream();
        byte[] bytes=new byte[4096];
        for(int n;(n=source.read(bytes))!=-1;){
            if(n==0)throw new IOException("No se leyó la ventana ASM");
            if(input.size()>MAX_TEXT-n)throw new IOException("La ventana ASM supera 64 KiB");
            input.write(bytes,0,n);
        }
        String text=new String(input.toByteArray(),StandardCharsets.UTF_8).replace("\r\n","\n");
        String[] proposed=text.split("\n",-1);
        if(proposed.length<12)throw invalid();
        Matcher meta=META.matcher(proposed[3]);
        if(!meta.matches())throw invalid();
        int address=Integer.parseUnsignedInt(meta.group(1),16);
        var mode=GbaCodeInspector.Mode.valueOf(meta.group(2));
        int count=0;
        for(String row:proposed)if(DATA.matcher(row).matches())count++;
        if(count<1||count>GbaCodeInspector.MAX_ROWS)throw invalid();
        int offset=address-GbaCodeInspector.ROM_BASE;
        if(address<GbaCodeInspector.ROM_BASE||offset<HEADER)
            throw new IOException("No se edita la cabecera GBA");

        var ref=CompiledBpsExport.inspectReference(original);
        if(!proposed[2].equals(" * SHA-256 ROM: "+ref.sha256))
            throw new IOException("El ASM pertenece a otra ROM base");
        ByteArrayOutputStream canonical=new ByteArrayOutputStream();
        GbaCodeInspector.exportAssembly(original,address,mode,count,canonical);
        String[] exact=new String(canonical.toByteArray(),StandardCharsets.UTF_8).split("\n",-1);
        if(exact.length!=proposed.length)throw invalid();
        List<Change> changes=new ArrayList<>();
        for(int i=0;i<exact.length;i++){
            Matcher expected=DATA.matcher(exact[i]);
            if(!expected.matches()){
                if(!exact[i].equals(proposed[i]))throw invalid();
                continue;
            }
            Matcher actual=DATA.matcher(proposed[i]);
            if(!actual.matches())throw invalid();
            String[] before=expected.group(1).split(", "),after=actual.group(1).split(", ");
            if(before.length!=after.length)throw invalid();
            for(int j=0;j<before.length;j++,offset++){
                int oldValue=Integer.parseInt(before[j].substring(2),16);
                int newValue=Integer.parseInt(after[j].substring(2),16);
                if(oldValue==newValue)continue;
                if(exact[i-1].contains("  UNKNOWN")||exact[i-1].contains("  TRUNCATED"))
                    throw new IOException("No se editan bytes de filas opacas");
                if(changes.size()==MAX_CHANGES)throw new IOException("Máximo de 16 bytes editados por ventana");
                changes.add(new Change(offset,oldValue,newValue));
            }
        }
        if(changes.isEmpty())throw new IOException("La ventana no contiene cambios");
        return new Draft(ref,changes,GbaCodeInspector.inspect(original,address,mode,count),mode);
    }

    private static IOException invalid(){
        return new IOException("Conserva la ventana ASM original y modifica solo los valores hexadecimales de .byte");
    }
}
