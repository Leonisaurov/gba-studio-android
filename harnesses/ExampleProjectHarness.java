package studio.gba.harness;

import studio.gba.core.CBlockCompiler;
import studio.gba.core.ExampleProjectCatalog;
import studio.gba.core.GameProject;
import studio.gba.core.GbaCProjectAssets;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.ProjectCodec;
import studio.gba.core.ProjectValidator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Exercises sample creation, project round-trips, validation, and ROM/C asset generation. */
public final class ExampleProjectHarness {
    public static void main(String[] args) throws Exception {
        Set<String> ids = new HashSet<>();
        ProjectCodec codec = new ProjectCodec();
        ProjectValidator validator = new ProjectValidator();
        GbaRomExporter romExporter = new GbaRomExporter();
        int cCount = 0;
        int visualCount = 0;
        for (ExampleProjectCatalog.Example example : ExampleProjectCatalog.all()) {
            check(ids.add(example.id), "Los identificadores de muestras deben ser únicos.");
            GameProject project = ExampleProjectCatalog.create(example.id, "Copia " + example.title);
            check(project.getName().equals("Copia " + example.title), example.id + ": conserva el nombre de la copia.");
            check(project.getStartScene() != null, example.id + ": necesita una escena inicial.");
            check(!validator.hasErrors(project), example.id + ": el validador detectó errores: " + messages(validator, project));

            GameProject restored = codec.decode(codec.encode(project));
            check(restored.getName().equals(project.getName())
                            && restored.getScenes().size() == project.getScenes().size()
                            && restored.getTiles().size() == project.getTiles().size()
                            && restored.getDataTables().size() == project.getDataTables().size(),
                    example.id + ": conserva escenas y recursos al guardar y abrir.");
            if (project.isCModeEnabled()) {
                cCount++;
                check(restored.isCModeEnabled(), example.id + ": conserva el modo C.");
                check(!project.getCFilesForBuild().isEmpty(), example.id + ": genera al menos una unidad C.");
                check(GbaCProjectAssets.generate(project).header.contains("GBA_PROJECT_SCENE_COUNT"),
                        example.id + ": genera cabeceras de recursos para el compilador C.");
                if (args.length > 0) writeCProject(Path.of(args[0]).resolve(example.id), project);
                if (project.isCBlocksEnabled()) {
                    String generated = new CBlockCompiler().compile(project);
                    check(generated.contains("void game_main(void)") && generated.contains("gba_debug_value"),
                            "Los bloques C generan un punto de entrada con trazas.");
                }
            } else {
                visualCount++;
                byte[] rom = romExporter.exportProject(project);
                check(romExporter.validate(rom).isEmpty(), example.id + ": la ROM pasa la autovalidación.");
                check(rom.length >= GbaRomExporter.MIN_ROM_SIZE, example.id + ": genera una ROM completa.");
            }
        }
        check(ids.size() >= 14, "La biblioteca debe cubrir una colección amplia de sistemas del editor.");
        check(cCount >= 7 && visualCount >= 5, "Las muestras deben abarcar proyectos C y proyectos visuales.");
        GameProject independentA = ExampleProjectCatalog.create("large-map", null);
        GameProject independentB = ExampleProjectCatalog.create("large-map", null);
        independentA.getStartScene().setName("Modificada");
        check(!independentB.getStartScene().getName().equals("Modificada"), "Cada muestra debe ser una copia independiente.");
        System.out.println("ExampleProjectHarness: OK — " + ids.size() + " muestras, " + visualCount + " proyectos ROM y " + cCount + " proyectos C.");
    }

    private static void writeCProject(Path directory, GameProject project) throws Exception {
        Files.createDirectories(directory);
        for (java.util.Map.Entry<String, String> file : project.getCFilesForBuild().entrySet()) {
            Files.writeString(directory.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
        }
        GbaCProjectAssets.Export assets = GbaCProjectAssets.generate(project);
        Files.writeString(directory.resolve("gba_project_assets.h"), assets.header, StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("gba_project_assets.c"), assets.source, StandardCharsets.UTF_8);
    }

    private static String messages(ProjectValidator validator, GameProject project) {
        StringBuilder result = new StringBuilder();
        for (ProjectValidator.Issue issue : validator.validate(project)) {
            if (issue.level == ProjectValidator.Level.ERROR) {
                if (result.length() > 0) result.append(" | ");
                result.append(issue.message);
            }
        }
        return result.toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
