package studio.gba.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;

final class DialoguePreviewSampleHarness {
    interface Check {void run()throws IOException;}
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static void refuses(Check check)throws IOException{
        try{check.run();}catch(IOException expected){return;}
        throw new AssertionError("unexpected confirmation");
    }
    public static void main(String[] args)throws Exception{
        var path=Files.createTempFile("dialogue-sample",".bin");
        var pristine=DialoguePreviewSample.fixture();
        Files.write(path,pristine);
        try(var file=new RandomAccessFile(path.toFile(),"r")){
            var sample=new DialoguePreviewSample();
            refuses(()->sample.confirm(file,"Luna"));
            var view=sample.preview(file,"Luna");
            check(view.original.equals("Hola")&&view.proposed.equals("Luna")&&view.right.equals(" Sol"));
            sample.confirm(file,"Luna");
            refuses(()->sample.confirm(file,"Luna"));
            sample.preview(file,"Luna");
            sample.cancel();
            refuses(()->sample.confirm(file,"Luna"));
            sample.preview(file,"Luna");
            refuses(()->sample.confirm(file,"Casa"));
            refuses(()->sample.confirm(file,"Luna"));
            sample.preview(file,"Luna");
            refuses(()->sample.preview(file,"😀"));
            refuses(()->sample.confirm(file,"Luna"));
            check(Arrays.equals(pristine,Files.readAllBytes(path)));
            sample.preview(file,"Luna");
            var changed=pristine.clone();changed[10]=1;
            Files.write(path,changed);
            refuses(()->sample.confirm(file,"Luna"));
            refuses(()->sample.preview(file,"Luna"));
            Files.write(path,pristine);
            refuses(()->sample.confirm(file,"Luna"));
            check(Arrays.equals(pristine,Files.readAllBytes(path)));
        }finally{Files.deleteIfExists(path);}
        System.out.println("STUDIO_AUTHORED_DIALOGUE_PANEL_CONFIRM_CANCEL_RECHECK_OK");
    }
}
