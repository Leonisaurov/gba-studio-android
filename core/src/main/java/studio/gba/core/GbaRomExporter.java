package studio.gba.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Exportador experimental de una escena fija a modo 3. Genera código ARM7TDMI
 * sencillo; todavía no compila la lógica de juego ni crea controles jugables.
 */
public final class GbaRomExporter {
    public static final int HEADER_SIZE = 0xC0;
    public static final int MIN_ROM_SIZE = 32 * 1024;
    private static final int VRAM = 0x06000000;
    private static final int DISPLAY_CONTROL = 0x04000000;

    public byte[] exportScene(GameProject project, GameScene scene) {
        if (project == null || scene == null) throw new IllegalArgumentException("Selecciona un proyecto y una escena.");
        ProjectValidator validator = new ProjectValidator();
        if (validator.hasErrors(project)) throw new IllegalArgumentException("Corrige los errores del proyecto antes de generar la ROM.");

        ByteArrayOutputStream code = new ByteArrayOutputStream();
        // Activa el modo 3 (bitmap de 240 × 160) y la capa BG2.
        emit(code, 0xE59F0008); // LDR r0, [pc, #8]
        emit(code, 0xE59F1008); // LDR r1, [pc, #8]
        emit(code, 0xE1C010B0); // STRH r1, [r0]
        emit(code, 0xEA000001); // B después de los dos literales
        emit(code, DISPLAY_CONTROL);
        emit(code, 0x00000403);
        emitRectangle(code, 0, 0, GameProject.SCREEN_WIDTH, GameProject.SCREEN_HEIGHT, scene.getBackgroundColor());
        for (GameObject object : scene.getObjects()) {
            emitRectangle(code, object.getX(), object.getY(), object.getWidth(), object.getHeight(), object.getColor());
        }
        emit(code, 0xEAFFFFFE); // Mantiene el programa en un bucle seguro.

        byte[] machineCode = code.toByteArray();
        int used = HEADER_SIZE + machineCode.length;
        int romLength = MIN_ROM_SIZE;
        while (romLength < used) romLength <<= 1;
        byte[] rom = new byte[romLength];
        write32(rom, 0, 0xEA00002E); // Salto desde el vector de entrada a 0x080000C0.
        byte[] title = title(project.getName(), 12);
        System.arraycopy(title, 0, rom, 0xA0, title.length);
        putAscii(rom, 0xAC, "PGS1", 4);
        putAscii(rom, 0xB0, "01", 2);
        rom[0xB2] = (byte) 0x96;
        rom[0xBC] = 0; // versión del software
        int checksum = 0;
        for (int i = 0xA0; i <= 0xBC; i++) checksum = (checksum - (rom[i] & 0xFF)) & 0xFF;
        rom[0xBD] = (byte) ((checksum - 0x19) & 0xFF);
        System.arraycopy(machineCode, 0, rom, HEADER_SIZE, machineCode.length);
        return rom;
    }

    public List<String> validate(byte[] rom) {
        List<String> issues = new ArrayList<>();
        if (rom == null || rom.length < MIN_ROM_SIZE) {
            issues.add("La imagen ROM debe medir al menos 32 KiB.");
            return issues;
        }
        if ((rom.length & (rom.length - 1)) != 0) issues.add("El tamaño ROM debe ser una potencia de dos.");
        if (read32(rom, 0) != 0xEA00002E) issues.add("No se encontró el salto de entrada esperado a 0x080000C0.");
        if ((rom[0xB2] & 0xFF) != 0x96) issues.add("El byte fijo del encabezado GBA no es 0x96.");
        int sum = 0;
        for (int i = 0xA0; i <= 0xBD; i++) sum = (sum + (rom[i] & 0xFF)) & 0xFF;
        if (sum != 0xE7) issues.add("La suma de comprobación del encabezado no coincide.");
        if (rom.length <= HEADER_SIZE) issues.add("No hay código ARM después del encabezado.");
        return issues;
    }

    private static void emitRectangle(ByteArrayOutputStream code, int x, int y, int width, int height, String color) {
        int left = Math.max(0, x);
        int top = Math.max(0, y);
        int right = Math.min(GameProject.SCREEN_WIDTH, x + width);
        int bottom = Math.min(GameProject.SCREEN_HEIGHT, y + height);
        if (right <= left || bottom <= top) return;
        int w = right - left;
        int h = bottom - top;
        int startAddress = VRAM + ((top * GameProject.SCREEN_WIDTH + left) * 2);
        int pixelColor = gbaColor(color);
        int rowSkip = (GameProject.SCREEN_WIDTH - w) * 2;

        // Cinco cargas relativas a un pool local evitan límites de alcance al crecer el código.
        emit(code, 0xE59F0030); // LDR r0, [pc, #48] — destino en VRAM
        emit(code, 0xE59F1030); // LDR r1, [pc, #48] — color BGR555
        emit(code, 0xE59F5030); // LDR r5, [pc, #48] — ancho
        emit(code, 0xE59F2030); // LDR r2, [pc, #48] — alto
        emit(code, 0xE59F4030); // LDR r4, [pc, #48] — bytes hasta la fila siguiente
        emit(code, 0xE1A03005); // fila: MOV r3, r5
        emit(code, 0xE1C010B0); // píxel: STRH r1, [r0]
        emit(code, 0xE2800002); // ADD r0, r0, #2
        emit(code, 0xE2533001); // SUBS r3, r3, #1
        emit(code, 0x1AFFFFFB); // BNE píxel
        emit(code, 0xE0800004); // ADD r0, r0, r4
        emit(code, 0xE2522001); // SUBS r2, r2, #1
        emit(code, 0x1AFFFFF7); // BNE fila
        emit(code, 0xEA000004); // Salta el pool de cinco palabras.
        emit(code, startAddress);
        emit(code, pixelColor);
        emit(code, w);
        emit(code, h);
        emit(code, rowSkip);
    }

    private static int gbaColor(String color) {
        try {
            String value = color.startsWith("#") ? color.substring(1) : color;
            int rgb = (int) Long.parseLong(value, 16);
            int red = (rgb >> 16) & 0xFF;
            int green = (rgb >> 8) & 0xFF;
            int blue = rgb & 0xFF;
            return (red >> 3) | ((green >> 3) << 5) | ((blue >> 3) << 10);
        } catch (RuntimeException invalidColor) {
            return 0x7FFF;
        }
    }

    private static byte[] title(String name, int limit) {
        String normalized = name.toUpperCase().replaceAll("[^A-Z0-9 ]", " ").trim();
        byte[] raw = normalized.getBytes(StandardCharsets.US_ASCII);
        byte[] result = new byte[Math.min(limit, raw.length)];
        System.arraycopy(raw, 0, result, 0, result.length);
        return result;
    }

    private static void putAscii(byte[] target, int offset, String value, int max) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, target, offset, Math.min(max, bytes.length));
    }

    private static void emit(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    private static void write32(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
        target[offset + 2] = (byte) (value >>> 16);
        target[offset + 3] = (byte) (value >>> 24);
    }

    private static int read32(byte[] source, int offset) {
        return (source[offset] & 0xFF) | ((source[offset + 1] & 0xFF) << 8)
                | ((source[offset + 2] & 0xFF) << 16) | ((source[offset + 3] & 0xFF) << 24);
    }
}
