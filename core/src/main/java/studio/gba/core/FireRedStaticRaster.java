package studio.gba.core;

/** Works on decoded immutable FireRed tileset assets; no ROM I/O, BGM, scripts or animation.
 * Screen priorities are stock regular-BG defaults, not a framebuffer capture. */
public final class FireRedStaticRaster {
    public static final int PRIMARY_TILES = 640;
    public static final int TOTAL_TILES = 1024;
    public static final int PRIMARY_METATILES = 640;
    public static final int TOTAL_METATILES = 1024;
    public static final int PRIMARY_PALETTES = 7;
    public static final int TOTAL_PALETTES = 13;
    public static final int CELL_SIZE = 16;

    private final byte[] tiles;
    private final short[] palettes;
    private final Bank primary;
    private final Bank secondary;

    /** Metatiles in ROM order, eight little-endian 16-bit descriptors decoded to shorts each. */
    public static final class Bank {
        private final short[] metatiles;
        private final int[] attributes;

        public Bank(short[] metatiles, int[] attributes) {
            if (metatiles == null || attributes == null || attributes.length > TOTAL_METATILES ||
                metatiles.length != attributes.length * 8) {
                throw new IllegalArgumentException("Invalid metatile bank");
            }
            this.metatiles = metatiles.clone();
            this.attributes = attributes.clone();
        }
    }

    /** Tile slots already arranged as in VRAM, palette slots already arranged in BG palette order. */
    public FireRedStaticRaster(byte[] tiles4bpp, short[] bgr555, Bank primary, Bank secondary) {
        if (tiles4bpp == null || tiles4bpp.length != TOTAL_TILES * 32 ||
            bgr555 == null || bgr555.length != TOTAL_PALETTES * 16 ||
            primary == null || primary.attributes.length > PRIMARY_METATILES ||
            secondary == null || secondary.attributes.length > TOTAL_METATILES - PRIMARY_METATILES) {
            throw new IllegalArgumentException("Invalid raster assets");
        }
        this.tiles = tiles4bpp.clone();
        this.palettes = bgr555.clone();
        // LoadTilesetPalette explicitly forces primary palette entry 0 to black.
        this.palettes[0] = 0;
        this.primary = primary;
        this.secondary = secondary;
    }

    /** Copies one flattened cell into a caller-owned ARGB viewport. Invalid inputs do not write pixels.
     * A caller validating the raw map cell must resolve undefined cells/borders before this call. */
    public void render(int metatileId, int[] argb, int offset, int stride) {
        if (argb == null || offset < 0 || stride < CELL_SIZE ||
            (long) offset + (long) stride * (CELL_SIZE - 1) + CELL_SIZE > argb.length) {
            throw new IllegalArgumentException("Invalid raster viewport");
        }
        if (metatileId < 0 || metatileId >= TOTAL_METATILES) {
            throw new IllegalArgumentException("Invalid metatile index");
        }
        Bank bank = metatileId < PRIMARY_METATILES ? primary : secondary;
        int localId = metatileId < PRIMARY_METATILES ? metatileId : metatileId - PRIMARY_METATILES;
        if (localId >= bank.attributes.length) {
            throw new IllegalArgumentException("Missing metatile");
        }
        int type = bank.attributes[localId] >>> 29 & 3;
        if (type == 3) throw new IllegalArgumentException("Unsupported metatile layer type");
        int pos = localId * 8;
        for (int d = 0; d < 8; d++) {
            if ((bank.metatiles[pos + d] & 0xffff) >>> 12 >= TOTAL_PALETTES) {
                throw new IllegalArgumentException("Metatile refers to an unavailable BG palette");
            }
        }
        // field_camera.c chooses the slots; overworld.c gives BG1 > BG2 > BG3.
        for (int q = 0; q < 4; q++) {
            int lower = bank.metatiles[pos + q] & 0xffff;
            int upper = bank.metatiles[pos + 4 + q] & 0xffff;
            int bg3 = type == 0 ? 0x3014 : lower;
            int bg2 = type == 0 ? lower : type == 1 ? upper : 0;
            int bg1 = type == 1 ? 0 : upper;
            int row = offset + (q >>> 1) * 8 * stride + (q & 1) * 8;
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int pixel = sample(bg1, x, y);
                    if (pixel == 0) pixel = sample(bg2, x, y);
                    if (pixel == 0) pixel = sample(bg3, x, y);
                    argb[row + y * stride + x] = pixel == 0 ? toArgb(palettes[0]) : pixel;
                }
            }
        }
    }

    private int sample(int descriptor, int x, int y) {
        int tile = descriptor & 1023;
        if ((descriptor & 0x0400) != 0) x = 7 - x;
        if ((descriptor & 0x0800) != 0) y = 7 - y;
        int index = ((tiles[(tile << 5) + (y << 2) + (x >>> 1)] & 255) >>> ((x & 1) << 2)) & 15;
        if (index == 0) return 0;
        return toArgb(palettes[(descriptor >>> 12) * 16 + index]);
    }

    /** Converts GBA RGB555 (red in the low five bits) to non-color-managed sRGB bytes. */
    public static int toArgb(short color) {
        int r = color & 31, g = color >>> 5 & 31, b = color >>> 10 & 31;
        return 0xff000000 | ((r << 3) | (r >>> 2)) << 16
            | ((g << 3) | (g >>> 2)) << 8 | (b << 3) | (b >>> 2);
    }
}
