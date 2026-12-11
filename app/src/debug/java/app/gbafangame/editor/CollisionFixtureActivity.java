package app.gbafangame.editor;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import studio.gba.core.CollisionFixture;

public final class CollisionFixtureActivity extends EditorActivity {
    public AlertDialog mapDialog;
    public Uri savedLocation;
    public File base;
    public int exports;
    @Override public void onCreate(Bundle state) {
        // Non-null bundle suppresses the startup picker. The production map dialog and SAF still run.
        super.onCreate(state == null ? new Bundle() : state);
        try {
            base=File.createTempFile("collision-fixture-", ".gba", getCacheDir());
            Files.write(base.toPath(),CollisionFixture.base());
            if(FangameEditor.inspect(base).supported)
                throw new AssertionError("synthetic fixture accepted as a retail ROM");
            mapDialog=showCollisionMap(CollisionFixture.map(base),null,()->true,(cell,dst)->{
                if(cell.x!=8||cell.y!=7||cell.raw!=0x3234)throw new IOException("wrong cell");
                File edited=File.createTempFile("collision-target-", ".gba", getCacheDir());
                try {
                    byte[] bytes=CollisionFixture.base(); bytes[CollisionFixture.TARGET+1]=0x36;
                    Files.write(edited.toPath(),bytes);
                    CompiledBpsExport.export(base,CompiledBpsExport.inspectReference(base),edited,dst);
                } finally { edited.delete(); }
            });
        } catch(IOException problem) { throw new IllegalStateException(problem); }
    }
    @Override public void onActivityResult(int req,int result,Intent data) {
        super.onActivityResult(req,result,data);
        if(result==RESULT_OK&&data!=null){savedLocation=data.getData();exports++;}
    }
    @Override public void onDestroy() {
        super.onDestroy();
        if(base!=null)base.delete();
    }
}
