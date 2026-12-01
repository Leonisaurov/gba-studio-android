package studio.gba.core;

import java.util.UUID;

/** Entidad sencilla que se coloca en una escena GBA de 240 × 160 píxeles. */
public final class GameObject {
    public enum Kind { HERO, ENEMY, ITEM, PLATFORM, DECORATION, PORTAL }

    private final String id;
    private String name;
    private Kind kind;
    private int x;
    private int y;
    private int width;
    private int height;
    private String color;
    private int speed;
    private String spritePixels;

    public GameObject(String id, String name, Kind kind, int x, int y, int width, int height, String color, int speed) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.name = name == null ? "Objeto" : name;
        this.kind = kind == null ? Kind.DECORATION : kind;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.color = color == null ? "#FFBE4A" : color;
        this.speed = speed;
        this.spritePixels = defaultSprite(this.kind);
    }

    public static GameObject create(Kind kind, int x, int y) {
        String label;
        String color;
        int width = 16;
        int height = 16;
        switch (kind) {
            case HERO: label = "Héroe"; color = "#FFBE4A"; break;
            case ENEMY: label = "Enemigo"; color = "#F26868"; break;
            case ITEM: label = "Objeto"; color = "#52DAC7"; break;
            case PLATFORM: label = "Plataforma"; color = "#9B69D0"; width = 32; height = 8; break;
            case PORTAL: label = "Portal"; color = "#62AEDD"; width = 16; height = 24; break;
            default: label = "Decoración"; color = "#4C9C60"; width = 24; height = 24; break;
        }
        return new GameObject(null, label, kind, x, y, width, height, color, kind == Kind.HERO ? 2 : 0);
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name == null ? "Objeto" : name; }
    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { if (kind != null) this.kind = kind; }
    public int getX() { return x; }
    public void setX(int x) { this.x = x; }
    public int getY() { return y; }
    public void setY(int y) { this.y = y; }
    public int getWidth() { return width; }
    public void setWidth(int width) { this.width = width; }
    public int getHeight() { return height; }
    public void setHeight(int height) { this.height = height; }
    public String getColor() { return color; }
    public void setColor(String color) { if (color != null) this.color = color; }
    public int getSpeed() { return speed; }
    public void setSpeed(int speed) { this.speed = speed; }
    public String getSpritePixels() { return spritePixels; }
    public void setSpritePixels(String pixels) {
        if (pixels == null) {
            spritePixels = "0".repeat(64);
            return;
        }
        if (pixels.length() != 64) throw new IllegalArgumentException("Un sprite debe tener 64 píxeles.");
        StringBuilder normalized = new StringBuilder(64);
        for (int i = 0; i < pixels.length(); i++) {
            char value = Character.toUpperCase(pixels.charAt(i));
            if (Character.digit(value, 16) < 0) throw new IllegalArgumentException("El sprite contiene un color inválido.");
            normalized.append(value);
        }
        spritePixels = normalized.toString();
    }

    public boolean hasSprite() {
        for (int i = 0; i < spritePixels.length(); i++) if (spritePixels.charAt(i) != '0') return true;
        return false;
    }

    private static String defaultSprite(Kind kind) {
        String[] rows;
        switch (kind) {
            case HERO:
                rows = new String[] {"00011000", "001CC100", "01CFFC10", "01CFFC10", "001CC100", "00311300", "03111310", "11111111"};
                break;
            case ENEMY:
                rows = new String[] {"000CC000", "00C11C00", "0C1111C0", "C1F11F1C", "C111111C", "0C1111C0", "00C11C00", "000CC000"};
                break;
            case ITEM:
                rows = new String[] {"000CC000", "00CEEC00", "0CEFFEC0", "CEFFFFEC", "CEFFFFEC", "0CEFFEC0", "00CEEC00", "000CC000"};
                break;
            case PORTAL:
                rows = new String[] {"00111100", "013CC310", "13C44C31", "13C44C31", "13C44C31", "13C44C31", "013CC310", "00111100"};
                break;
            case PLATFORM:
                rows = new String[] {"CCCCCCCC", "77777777", "CC55CC55", "CC55CC55", "CC55CC55", "CC55CC55", "CC55CC55", "CCCCCCCC"};
                break;
            default:
                rows = new String[] {"00000000", "000CC000", "00C77C00", "0C7887C0", "C78AA87C", "0C7887C0", "00CCC000", "00000000"};
                break;
        }
        StringBuilder result = new StringBuilder(64);
        for (String row : rows) result.append(row);
        return result.toString();
    }

    public boolean contains(int px, int py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }
}
