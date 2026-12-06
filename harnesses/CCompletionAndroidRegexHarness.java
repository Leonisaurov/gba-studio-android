package studio.gba.app;

import java.util.Map;
import java.util.regex.Pattern;

/** Regression harness for regexes evaluated during Android's C editor initialization. */
public final class CCompletionAndroidRegexHarness {
    public static void main(String[] args) throws Exception {
        java.lang.reflect.Field patternField = CCompletionEngine.class.getDeclaredField("STRUCT_BODY");
        patternField.setAccessible(true);
        Pattern structPattern = (Pattern) patternField.get(null);
        check(structPattern.pattern().contains("\\}"),
                "The struct pattern must escape its closing brace for Android ICU compatibility.");
        Map<String, Map<String, String>> structures = CCompletionEngine.extractStructureMembers(
                "struct { int score; char name[12]; } player;\n"
                        + "typedef struct Node { int value; struct Node *next; } Node;");
        check(structures.containsKey("player") && structures.get("player").containsKey("score"),
                "Anonymous structs must be parsed at class initialization.");
        check(structures.containsKey("Node") && structures.get("Node").containsKey("next"),
                "Tagged typedef structs must preserve their member names.");
        System.out.println("CCompletionAndroidRegexHarness: OK — class initialization and C declaration patterns.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
