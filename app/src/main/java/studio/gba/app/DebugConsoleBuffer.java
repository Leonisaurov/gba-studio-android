package studio.gba.app;

import java.util.ArrayDeque;
import java.util.Locale;

/** Bounded view-model for educational stdout and gba_debug_log traces. */
final class DebugConsoleBuffer {
    enum Filter { ALL, STDOUT, TRACE }

    private static final int CAPACITY = 512;
    private static final class Entry {
        final int frame;
        final Filter channel;
        final String text;
        Entry(int frame, Filter channel, String text) { this.frame = frame; this.channel = channel; this.text = text; }
    }

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private long dropped;

    void add(String batch, int frame) {
        if (batch == null || batch.isEmpty()) return;
        for (String line : batch.split("\\n", -1)) {
            if (line.isEmpty()) continue;
            Filter channel = Filter.TRACE;
            if (line.startsWith("stdout> ")) { channel = Filter.STDOUT; line = line.substring(8); }
            else if (line.startsWith("stdout+ ")) { channel = Filter.STDOUT; line = "↳ " + line.substring(8); }
            append(new Entry(frame, channel, line));
        }
    }

    private void append(Entry entry) {
        if (entries.size() >= CAPACITY) { entries.removeFirst(); dropped++; }
        entries.addLast(entry);
    }

    void clear() { entries.clear(); dropped = 0; }
    int size() { return entries.size(); }
    long droppedCount() { return dropped; }

    String render(Filter filter, String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        StringBuilder output = new StringBuilder();
        if (dropped > 0) output.append("… búfer: ").append(dropped).append(" líneas antiguas descartadas …\n");
        for (Entry entry : entries) {
            if (filter != null && filter != Filter.ALL && filter != entry.channel) continue;
            String tag = entry.channel == Filter.STDOUT ? "OUT" : "LOG";
            String line = String.format(Locale.ROOT, "[F%06d] %-3s  %s", entry.frame, tag, entry.text);
            if (!needle.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(needle)) continue;
            if (output.length() > 0) output.append('\n');
            output.append(line);
        }
        return output.length() == 0 ? "Consola vacía · usa printf() o gba_debug_log()." : output.toString();
    }
}
