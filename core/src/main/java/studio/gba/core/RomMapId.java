package studio.gba.core;

import java.util.List;

/** Exact decimal group/map lookup for a read-only catalog snapshot. */
public final class RomMapId {
    private RomMapId() {}

    // Only bounded, decimal byte IDs. No signs, partial values or masking.
    public static int parse(String input) {
        if (input == null) return -1;
        String id = input.trim();
        if (id.isEmpty() || id.length() > 3) return -1;
        int value = 0;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9') return -1;
            value = value * 10 + c - '0';
        }
        return value <= 255 ? value : -1;
    }

    public static FireRedMapCatalog.Entry find(List<FireRedMapCatalog.Entry> maps, int group, int map) {
        if ((group & ~255) != 0 || (map & ~255) != 0) return null;
        for (var entry : maps) if (entry.group == group && entry.map == map) return entry;
        return null;
    }
}
