package studio.gba.harness;

import studio.gba.core.GameProject;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.GameObject;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class RomHarness {
    public static void main(String[] args) {
        GameProject project = GameProject.blank("ROM Test");
        project.getStartScene().getObjects().add(GameObject.create(GameObject.Kind.HERO, 40, 96));
        GbaRomExporter exporter = new GbaRomExporter();
        byte[] rom = exporter.exportScene(project, project.getStartScene());
        List<String> issues = exporter.validate(rom);
        check(issues.isEmpty(), "La ROM generada debe pasar su autovalidación: " + issues);
        check(rom.length >= GbaRomExporter.MIN_ROM_SIZE, "La ROM debe tener al menos 32 KiB.");
        check(read32(rom, 0) == 0xEA00002E, "El vector de entrada debe apuntar a 0x080000C0.");
        check(new String(rom, 0xAC, 4, StandardCharsets.US_ASCII).equals("PGS1"), "El identificador de homebrew debe estar en el encabezado.");

        byte[] broken = rom.clone();
        broken[0xBD] ^= 1;
        check(!exporter.validate(broken).isEmpty(), "La suma de comprobación alterada debe detectarse.");
        System.out.println("RomHarness: OK — encabezado, vector ARM y suma de comprobación.");
        System.out.println("Aviso: este arnés valida estructura; no ejecuta la ROM en hardware o emulador.");
    }

    private static int read32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16) | ((bytes[offset + 3] & 0xFF) << 24);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
