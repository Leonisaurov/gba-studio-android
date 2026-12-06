package studio.gba.app;

public final class DebugConsoleHarness {
    public static void main(String[] args) {
        DebugConsoleBuffer console = new DebugConsoleBuffer();
        console.add("stdout> vida=42\ntraza de colisión\nstdout+ x=7", 123);
        String all = console.render(DebugConsoleBuffer.Filter.ALL, "");
        check(all.contains("[F000123] OUT  vida=42"), "Identifica printf como stdout y añade el cuadro GBA.");
        check(all.contains("[F000123] LOG  traza de colisión"), "Mantiene diferenciadas las trazas gba_debug_log.");
        check(console.render(DebugConsoleBuffer.Filter.STDOUT, "X=7").contains("↳ x=7"),
                "Filtra stdout y busca sin distinguir mayúsculas.");
        check(!console.render(DebugConsoleBuffer.Filter.TRACE, "").contains("vida=42"),
                "El filtro de trazas excluye stdout.");

        console.clear();
        for (int i = 0; i < 520; i++) console.add("log-" + i, i);
        check(console.size() == 512 && console.droppedCount() == 8,
                "Limita la memoria de la consola y cuenta las líneas descartadas.");
        String bounded = console.render(DebugConsoleBuffer.Filter.ALL, "log-519");
        check(bounded.contains("búfer: 8") && bounded.contains("log-519"),
                "Muestra la pérdida del historial y conserva el filtro de búsqueda.");
        console.clear();
        check(console.size() == 0 && console.droppedCount() == 0,
                "Vacía el historial y restablece el contador.");
        System.out.println("DebugConsoleHarness: OK — stdout, canales, búsqueda y búfer acotado.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
