package studio.gba.app;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import studio.gba.core.GameProject;
import studio.gba.core.GbaCProjectAssets;

/** Extracts the freestanding GBA SDK and asks the bundled ARM compiler to build a ROM. */
final class GbaCCompiler {
    private static final String SDK_ASSET = "gba-sdk";
    private static final String[] SDK_FILES = {
            "runtime.c",
            "include/gba.h", "include/stdint.h", "include/stdbool.h", "include/stddef.h", "include/stdarg.h", "include/stdio.h",
            "include/stdlib.h", "include/string.h",
            "lib/arm-libtcc1.a"
    };

    private GbaCCompiler() { }

    static byte[] compile(Context context, GameProject project) throws Exception {
        Map<String, String> sourceFiles = project == null ? null : project.getCFilesForBuild();
        if (sourceFiles == null || sourceFiles.isEmpty()) throw new IllegalArgumentException("Añade un archivo .c al proyecto.");
        boolean hasCode = false;
        for (Map.Entry<String, String> entry : sourceFiles.entrySet()) {
            String filename = entry.getKey();
            // Only the visual compiler may populate this reserved compilation unit.
            boolean generatedBlockUnit = project.isCBlocksEnabled()
                    && "blocks_generated.c".equals(filename) && project.getCFile(filename) == null;
            if (!generatedBlockUnit) validateSourceName(filename);
            if (entry.getKey().endsWith(".c") && entry.getValue() != null && !entry.getValue().trim().isEmpty()) hasCode = true;
        }
        if (!hasCode) throw new IllegalArgumentException("Escribe código en al menos un archivo .c.");
        File root = new File(context.getCacheDir(), "gba-studio-sdk-0.3");
        File include = new File(root, "include");
        File library = new File(root, "lib/arm-libtcc1.a");
        File runtime = new File(root, "runtime.c");
        if (!include.isDirectory() && !include.mkdirs()) throw new IllegalStateException("No se pudo preparar el SDK GBA.");
        for (String relative : SDK_FILES) copyAsset(context, SDK_ASSET + "/" + relative, new File(root, relative));
        File projectDirectory = new File(context.getCacheDir(), "gba-studio-c-" + UUID.randomUUID());
        if (!projectDirectory.mkdir()) throw new IllegalStateException("No se pudo preparar los archivos C.");
        File elf = File.createTempFile("gba-studio-", ".elf", context.getCacheDir());
        try {
            List<String> paths = new ArrayList<>();
            for (Map.Entry<String, String> entry : sourceFiles.entrySet()) {
                File file = new File(projectDirectory, entry.getKey());
                byte[] bytes = (entry.getValue() == null ? "" : entry.getValue()).getBytes(StandardCharsets.UTF_8);
                try (OutputStream output = new FileOutputStream(file)) { output.write(bytes); }
                if (entry.getKey().toLowerCase(java.util.Locale.ROOT).endsWith(".c")) paths.add(file.getAbsolutePath());
            }
            GbaCProjectAssets.Export assets = GbaCProjectAssets.generate(project);
            writeUtf8(new File(projectDirectory, "gba_project_assets.h"), assets.header);
            File generatedAssets = new File(projectDirectory, "gba_project_assets.c");
            writeUtf8(generatedAssets, assets.source);
            return NativeGbaEmulator.compileGbaC(paths.toArray(new String[0]), runtime.getAbsolutePath(),
                    include.getAbsolutePath(), library.getAbsolutePath(), projectDirectory.getAbsolutePath(),
                    generatedAssets.getAbsolutePath(), elf.getAbsolutePath());
        } finally {
            deleteRecursively(projectDirectory);
            //noinspection ResultOfMethodCallIgnored
            elf.delete();
        }
    }

    private static void writeUtf8(File file, String contents) throws Exception {
        try (OutputStream output = new FileOutputStream(file)) {
            output.write(contents.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void validateSourceName(String filename) {
        if (filename == null || filename.length() > 48
                || !filename.matches("[A-Za-z0-9_][A-Za-z0-9_.-]*\\.(c|h)")) {
            throw new IllegalArgumentException("Los archivos C deben llamarse como archivo.c o archivo.h, sin carpetas.");
        }
        if (filename.equalsIgnoreCase("gba_project_assets.c") || filename.equalsIgnoreCase("gba_project_assets.h")) {
            throw new IllegalArgumentException("gba_project_assets.c y gba_project_assets.h se generan al compilar; elige otro nombre.");
        }
        if (filename.equalsIgnoreCase("blocks_generated.c")) {
            throw new IllegalArgumentException("blocks_generated.c se genera desde el editor visual; elige otro nombre.");
        }
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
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
