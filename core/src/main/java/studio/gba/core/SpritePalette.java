package studio.gba.core;

/** Paleta compartida de 16 colores para sprites 4bpp del GBA; el índice 0 es transparente. */
public final class SpritePalette {
    public static final String[] HEX = {
            "#00000000", "#241C39", "#503E72", "#816DB0",
            "#B6A2DD", "#2C5B45", "#4C9C60", "#83C77B",
            "#52DAC7", "#368D88", "#3F6AC6", "#62AEDD",
            "#FFBE4A", "#F26868", "#A83E59", "#FAF2E0"
    };

    private SpritePalette() { }

    public static int gbaColor(int index) {
        if (index <= 0 || index >= HEX.length) return 0;
        String hex = HEX[index].substring(1);
        int rgb = Integer.parseInt(hex, 16);
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        return (red >> 3) | ((green >> 3) << 5) | ((blue >> 3) << 10);
    }
}
