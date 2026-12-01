package studio.gba.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Comparación de etiquetas de versión estables con formato vMAJOR.MINOR.PATCH. */
public final class VersionTag {
    private static final Pattern VERSION = Pattern.compile("(?i)^v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$");

    private VersionTag() { }

    public static boolean isNewer(String candidate, String installed) {
        try { return compare(candidate, installed) > 0; }
        catch (IllegalArgumentException invalidVersion) { return false; }
    }

    public static int compare(String left, String right) {
        long[] a = parse(left);
        long[] b = parse(right);
        for (int i = 0; i < a.length; i++) {
            int order = Long.compare(a[i], b[i]);
            if (order != 0) return order;
        }
        return 0;
    }

    private static long[] parse(String value) {
        Matcher matcher = VERSION.matcher(value == null ? "" : value.trim());
        if (!matcher.matches()) throw new IllegalArgumentException("Versión inválida: " + value);
        try {
            return new long[]{Long.parseLong(matcher.group(1)), Long.parseLong(matcher.group(2)), Long.parseLong(matcher.group(3))};
        } catch (NumberFormatException tooLarge) {
            throw new IllegalArgumentException("Componente de versión demasiado grande: " + value, tooLarge);
        }
    }
}
