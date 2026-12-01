package studio.gba.app;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Extracts the freestanding GBA SDK and asks the bundled ARM compiler to build a ROM. */
final class GbaCCompiler {
    private static final String SDK_ASSET = "gba-sdk";
    private static final String[] SDK_FILES = {
            "runtime.c",
            "include/gba.h", "include/stdint.h", "include/stdbool.h", "include/stddef.h",
            "include/stdlib.h", "include/string.h",
            "lib/arm-libtcc1.a"
    };

    private GbaCCompiler() { }

    static byte[] compile(Context context, String source) throws Exception {
        if (source == null || source.trim().isEmpty()) {
            throw new IllegalArgumentException("Escribe una función game_main() en el editor C.");
        }
        File root = new File(context.getCacheDir(), "gba-studio-sdk-0.2");
        File include = new File(root, "include");
        File library = new File(root, "lib/arm-libtcc1.a");
        File runtime = new File(root, "runtime.c");
        if (!include.isDirectory() && !include.mkdirs()) throw new IllegalStateException("No se pudo preparar el SDK GBA.");
        for (String relative : SDK_FILES) copyAsset(context, SDK_ASSET + "/" + relative, new File(root, relative));
        File elf = File.createTempFile("gba-studio-", ".elf", context.getCacheDir());
        try {
            return NativeGbaEmulator.compileGbaC(source, runtime.getAbsolutePath(), include.getAbsolutePath(),
                    library.getAbsolutePath(), elf.getAbsolutePath());
        } finally {
            // TCC can leave an ELF behind when source compilation fails.
            //noinspection ResultOfMethodCallIgnored
            elf.delete();
        }
    }

    private static void copyAsset(Context context, String asset, File destination) throws Exception {
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IllegalStateException("No se pudo preparar el SDK GBA.");
        }
        if (destination.isFile() && destination.length() > 0) return;
        try (InputStream input = context.getAssets().open(asset);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
        }
    }
}
