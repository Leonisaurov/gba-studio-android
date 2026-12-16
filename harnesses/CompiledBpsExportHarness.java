package studio.gba.harness;

import app.gbafangame.editor.BpsPatch;
import app.gbafangame.editor.CompiledBpsExport;
import studio.gba.core.GameProject;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectCodec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.CRC32;

public final class CompiledBpsExportHarness {
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    interface Step{void run()throws Exception;}
    private static void rejects(Step step,String label)throws Exception{
        try{step.run();throw new AssertionError(label+": accepted");}catch(IOException expected){}
    }
    private static byte[] hash(Path p)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] b=new byte[4096];
        try(java.io.InputStream in=Files.newInputStream(p)){
            for(int n;(n=in.read(b))!=-1;)sha.update(b,0,n);
        }
        return sha.digest();
    }
    private static byte[] rom(int size,int seed){
        byte[] a=new byte[size];
        Arrays.fill(a,(byte)seed);
        System.arraycopy("SOURCE TEST QAA1".getBytes(StandardCharsets.US_ASCII),0,a,0xa0,16);
        a[0xb2]=(byte)0x96;
        a[0xbc]=(byte)seed;
        int sum=0x19;
        for(int i=0xa0;i<=0xbc;i++)sum+=a[i]&255;
        a[0xbd]=(byte)-sum;
        return a;
    }
    private static long crc(byte[] data,int size){
        CRC32 c=new CRC32();c.update(data,0,size);return c.getValue();
    }
    private static long little(byte[] data,int at){
        long n=0;
        for(int i=0;i<4;i++)n|=(long)(data[at+i]&255)<<(8*i);
        return n;
    }
    private static void requireFooter(Path base,Path target,Path patch)throws Exception{
        byte[] b=Files.readAllBytes(base),t=Files.readAllBytes(target),p=Files.readAllBytes(patch);
        check(little(p,p.length-12)==crc(b,b.length),"base CRC");
        check(little(p,p.length-8)==crc(t,t.length),"compiled CRC");
        check(little(p,p.length-4)==crc(p,p.length-4),"patch CRC");
    }

    private static void assertProjectBinding(Path base,Path alias,CompiledBpsExport.Reference reference)throws Exception{
        ProjectCodec codec=new ProjectCodec();
        byte[] unchanged=Files.readAllBytes(base), wrong=unchanged.clone();
        wrong[wrong.length-1]^=1;
        Files.write(alias,wrong);
        CompiledBpsExport.Reference other=CompiledBpsExport.inspectReference(alias.toFile());
        check(other.size==reference.size&&other.revision==reference.revision&&
            other.title.equals(reference.title)&&other.gameCode.equals(reference.gameCode),
            "the wrong base has the same size and visible GBA header");
        for(String preset:new String[]{"none","c-multifile","c-blocks"}){
            GameProject project=preset.equals("none")?GameProject.blank("Base binding"):
                studio.gba.core.ExampleProjectCatalog.create(preset,"Base binding");
            String unbound=codec.encode(project);
            check(unbound.contains("\"formatVersion\":23")&&codec.decode(unbound).getPatchBaseIdentity()==null,
                "unbound projects remain backward compatible");
            project.setPatchBaseIdentity(reference.identity());
            String bound=codec.encode(project);
            check(bound.contains("\"formatVersion\":24")&&!bound.contains(base.toString())&&
                !bound.contains(alias.toString()),"never store paths or document references");
            GameProject imported=codec.decode(bound);
            check(codec.encode(imported).equals(bound),"binding round trips with project contents");
            CompiledBpsExport.inspectReference(base.toFile(),imported.getPatchBaseIdentity());
            rejects(()->CompiledBpsExport.inspectReference(alias.toFile(),imported.getPatchBaseIdentity()),
                "imported project rejects same-looking replacement");
            imported.setPatchBaseIdentity(null);
            check(codec.encode(imported).equals(unbound),"unlink leaves all project contents untouched");
            CompiledBpsExport.inspectReference(alias.toFile(),imported.getPatchBaseIdentity());
            for(String broken:new String[]{bound.replace(reference.sha256,"wrong"),
                    bound.replace("\"size\":"+reference.size,"\"size\":1.5"),
                    bound.replace("\"patchBase\"","\"missingBase\"")}){
                try{codec.decode(broken);throw new AssertionError("malformed binding accepted");}
                catch(IllegalArgumentException expected){}
            }
        }
        check(Arrays.equals(unchanged,Files.readAllBytes(base))&&Arrays.equals(wrong,Files.readAllBytes(alias)),
            "binding must not write either cartridge");
        Files.delete(alias);
    }

    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("studio-compiled-bps-");
        try{
            Path base=temp.resolve("base.gba"),target=temp.resolve("compiled.gba"),restored=temp.resolve("restored.gba"),
                patch=temp.resolve("delta.bps"), alias=temp.resolve("alias.bps"), projectFile=temp.resolve("project.json");
            GameProject project=GameProject.blank("Compiled BPS");
            GbaRomExporter exporter=new GbaRomExporter();
            Files.write(base,exporter.exportProject(project));
            CompiledBpsExport.Reference ref=CompiledBpsExport.inspectReference(base.toFile());
            check(ref.gameCode.equals("GBAS")&&ref.revision==0&&ref.size==Files.size(base)&&
                ref.sha256.matches("[0-9a-f]{64}"),"real cartridge reference identity");
            assertProjectBinding(base,alias,ref);
            project.getStartScene().setBackgroundColor("#C048A3");
            Files.write(projectFile,new ProjectCodec().encode(project).getBytes(StandardCharsets.UTF_8));
            Files.write(target,exporter.exportProject(project));
            byte[] sourceHash=hash(projectFile),baseHash=hash(base),targetHash=hash(target);
            check(!Arrays.equals(baseHash,targetHash),"real project compilation produced different bytes");
            CompiledBpsExport.Result result=CompiledBpsExport.export(base.toFile(),ref,target.toFile(),patch.toFile());
            check(!result.noOp&&result.patchBytes==Files.size(patch)&&result.patchBytes<1024,"small deterministic real output delta");
            BpsPatch.apply(base.toFile(),patch.toFile(),restored.toFile());
            check(Arrays.equals(targetHash,hash(restored)),"actual rebuilt ROM SHA-256");
            check(Arrays.equals(sourceHash,hash(projectFile))&&Arrays.equals(baseHash,hash(base))&&
                Arrays.equals(targetHash,hash(target)),"project/base/output inputs are unmodified");
            byte[] good=Files.readAllBytes(patch);
            CompiledBpsExport.Result unchanged=CompiledBpsExport.export(base.toFile(),ref,base.toFile(),patch.toFile());
            check(unchanged.noOp&&unchanged.patchBytes==0&&Arrays.equals(good,Files.readAllBytes(patch)),
                "unchanged ROM does not replace existing patch");
            Path absent=temp.resolve("absent.bps");
            check(CompiledBpsExport.export(base.toFile(),ref,base.toFile(),absent.toFile()).noOp&&!Files.exists(absent),
                "unchanged ROM does not create output");
            rejects(()->CompiledBpsExport.export(base.toFile(),ref,target.toFile(),base.toFile()),"base output alias");
            rejects(()->CompiledBpsExport.export(base.toFile(),ref,target.toFile(),target.toFile()),"target output alias");
            Files.createLink(alias,target);
            rejects(()->CompiledBpsExport.export(base.toFile(),ref,target.toFile(),alias.toFile()),"hard link output alias");
            Files.delete(alias);
            Files.createSymbolicLink(alias,patch);
            rejects(()->CompiledBpsExport.export(base.toFile(),ref,target.toFile(),alias.toFile()),"symbolic output destination");
            rejects(()->CompiledBpsExport.export(base.toFile(),null,target.toFile(),patch.toFile()),"missing base confirmation");
            try(java.io.RandomAccessFile f=new java.io.RandomAccessFile(base.toFile(),"rw")){
                f.seek(0x29000);int b=f.readUnsignedByte();f.seek(0x29000);f.write(b^0xff);
            }
            rejects(()->CompiledBpsExport.export(base.toFile(),ref,target.toFile(),patch.toFile()),"same-size base no longer pinned");
            check(Arrays.equals(good,Files.readAllBytes(patch)),"prior output survives wrong base");
            byte[] growthBase=rom(65535,7),growth=rom(65537,8);
            Files.write(base,growthBase);Files.write(target,growth);
            for(int i=0;i<2;i++){
                CompiledBpsExport.Reference selected=CompiledBpsExport.inspectReference(base.toFile());
                CompiledBpsExport.Result resized=CompiledBpsExport.export(base.toFile(),selected,target.toFile(),patch.toFile());
                check(resized.patchBytes<512,"repeated compiled regions compress across 64 KiB boundaries");
                requireFooter(base,target,patch);
                BpsPatch.apply(base.toFile(),patch.toFile(),restored.toFile());
                check(Arrays.equals(hash(target),hash(restored)),"different-size cartridge exact replay");
                Files.write(base,growth);Files.write(target,growthBase);
            }
            byte[] bad=rom(205,1);bad[0xbd]^=17;Files.write(target,bad);
            rejects(()->CompiledBpsExport.inspectReference(target.toFile()),"malformed base header");
            CompiledBpsExport.Reference selected=CompiledBpsExport.inspectReference(base.toFile());
            rejects(()->CompiledBpsExport.export(base.toFile(),selected,target.toFile(),patch.toFile()),"malformed compiled header");
            try(java.util.stream.Stream<Path> files=Files.list(temp)){
                check(files.noneMatch(p->p.toString().endsWith(".part")),"no leftover work products");
            }
            System.out.println("PASS real Studio project compilation to verified BPS; exact reference, no-op, aliases, size changes, CRCs, persisted base bindings");
        }finally{
            try(java.util.stream.Stream<Path> files=Files.list(temp)){
                for(Path p:(Iterable<Path>)files::iterator)Files.delete(p);
            }
            Files.delete(temp);
        }
    }
}
