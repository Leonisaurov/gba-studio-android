package studio.gba.core;

import java.util.UUID;

/** Tile gráfico 8×8 guardado en el atlas del proyecto. Índice 0 del mapa significa transparente. */
public final class GameTile {
    private final String id;
    private String name;
    private String color;
    private String spritePixels;
    private boolean solid;
    private int friction = 1;
    private int bounce;

    public GameTile(String id, String name, String color, String spritePixels, boolean solid) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.name = name == null || name.trim().isEmpty() ? "Tile" : name.trim();
        this.color = color == null ? "#4C9C60" : color;
        this.solid = solid;
        setSpritePixels(spritePixels == null ? "C".repeat(64) : spritePixels);
    }

    public GameTile(String id, String name, String color, String spritePixels, boolean solid, int friction) {
        this(id, name, color, spritePixels, solid);
        setFriction(friction);
    }

    public GameTile(String id, String name, String color, String spritePixels, boolean solid, int friction, int bounce) {
        this(id, name, color, spritePixels, solid, friction);
        setBounce(bounce);
    }

    public static GameTile create(String name) {
        return new GameTile(null, name, "#4C9C60", "C".repeat(64), true);
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { if (name != null && !name.trim().isEmpty()) this.name = name.trim(); }
    public String getColor() { return color; }
    public void setColor(String color) { if (color != null) this.color = color; }
    public boolean isSolid() { return solid; }
    public void setSolid(boolean solid) { this.solid = solid; }
    /** Ground drag: 0 is ice, 1 is normal, 4 stops horizontal drift quickly. */
    public int getFriction() { return friction; }
    public void setFriction(int friction) { this.friction = Math.max(0, Math.min(4, friction)); }
    /** Rebound strength on downward platform collisions: 0 disables it, 4 uses full jump strength. */
    public int getBounce() { return bounce; }
    public void setBounce(int bounce) { this.bounce = Math.max(0, Math.min(4, bounce)); }
    public String getSpritePixels() { return spritePixels; }

    public void setSpritePixels(String pixels) {
        if (pixels == null || pixels.length() != 64) throw new IllegalArgumentException("Un tile debe tener 64 píxeles.");
        StringBuilder normalized = new StringBuilder(64);
        for (int i = 0; i < pixels.length(); i++) {
            char value = Character.toUpperCase(pixels.charAt(i));
            if (Character.digit(value, 16) < 0) throw new IllegalArgumentException("El tile contiene un color inválido.");
            normalized.append(value);
        }
        spritePixels = normalized.toString();
    }
}
