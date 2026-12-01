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

    public boolean contains(int px, int py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }
}
