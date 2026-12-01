package studio.gba.harness;

import studio.gba.core.GameProject;
import studio.gba.core.GbaRomExporter;
import studio.gba.core.GameObject;
import studio.gba.core.GameScene;
import studio.gba.core.GameEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class RomHarness {
    public static void main(String[] args) throws Exception {
        GameProject project = GameProject.blank("ROM Test");
        GameScene start = project.getStartScene();
        GameObject hero = GameObject.create(GameObject.Kind.HERO, 40, 96);
        hero.setColor("#00FF00");
        hero.setSpritePixels("C2011111" + "11111111".repeat(7));
        GameObject portal = GameObject.create(GameObject.Kind.PORTAL, 80, 96);
        start.getObjects().add(hero);
        start.getObjects().add(portal);
        GameScene next = new GameScene(null, "Destino", "#123456");
        GameObject destinationHero = GameObject.create(GameObject.Kind.HERO, 20, 32);
        destinationHero.setSpritePixels("1111111111111111111111111111111111111111111111111111111111111111");
        next.getObjects().add(destinationHero);
        project.getScenes().add(next);
        start.getEvents().add(new GameEvent(null, GameEvent.Trigger.INTERACT,
                GameEvent.Action.GO_TO_SCENE, portal.getId(), next.getId(), ""));
        GbaRomExporter exporter = new GbaRomExporter();
        byte[] rom = exporter.exportProject(project);
        List<String> issues = exporter.validate(rom);
        check(issues.isEmpty(), "La ROM generada debe pasar su autovalidación: " + issues);
        check(rom.length >= GbaRomExporter.MIN_ROM_SIZE, "La ROM debe tener sitio para el runtime y el juego completo.");
        check(read32(rom, 0) == 0xEA00002E, "El vector de entrada debe apuntar a 0x080000C0.");
        check(new String(rom, 0xAC, 4, StandardCharsets.US_ASCII).equals("GBAS"), "El identificador de homebrew debe estar en el encabezado.");
        check(read16(rom, 0x10000) == 2, "La ROM incluye las dos escenas del proyecto.");
        int firstScene = 0x10000 + 4;
        check(read16(rom, firstScene + 2) == 2, "La escena inicial incluye sus dos objetos.");
        check(read16(rom, firstScene + 4) == 1, "La transición de portal se compila.");
        int transition = firstScene + 8 + GbaRomExporter.MAX_OBJECTS * 48;
        check(read16(rom, transition) == 1 && read16(rom, transition + 2) == 1,
                "El portal apunta al objeto y escena de destino correctos.");
        check((rom[firstScene + 8 + 16] & 0xFF) == 0x2C, "El sprite 4bpp se serializa con dos índices de color por byte.");
        check(read16(rom, firstScene + 8 + 8) == 0x03E0, "El color principal del sprite se puede cambiar y se compila a BGR555.");
        check((rom[0x04] & 0xFF) == 0x24 && (rom[0x05] & 0xFF) == 0xFF,
                "El encabezado lleva el logo GBA requerido.");
        check(rom[0xC0] != 0 || rom[0xC1] != 0, "La ROM incluye el runtime ARM7TDMI compilado.");
        if (args.length > 0) Files.write(Path.of(args[0]), rom);

        byte[] broken = rom.clone();
        broken[0xBD] ^= 1;
        check(!exporter.validate(broken).isEmpty(), "La suma de comprobación alterada debe detectarse.");
        System.out.println("RomHarness: OK — encabezado GBA, runtime ARM, 2 escenas y transición de portal.");
    }

    private static int read32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16) | ((bytes[offset + 3] & 0xFF) << 24);
    }
    private static int read16(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
