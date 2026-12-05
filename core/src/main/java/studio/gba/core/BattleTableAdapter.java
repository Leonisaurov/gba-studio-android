package studio.gba.core;

import java.util.ArrayList;
import java.util.List;

/** Convierte registros de una tabla con campos arbitrarios en participantes de una prueba de combate. */
public final class BattleTableAdapter {
    private BattleTableAdapter() { }

    public static List<TurnBattleEngine.Combatant> createCombatants(GameDataTable table,
            String nameField, String teamField, String vitalityField, String powerField,
            String defenseField, String speedField) {
        if (table == null || table.getRecords().size() < 2) {
            throw new IllegalArgumentException("La tabla debe tener al menos dos registros.");
        }
        String name = resolveField(table, nameField);
        String team = resolveField(table, teamField);
        String vitality = resolveField(table, vitalityField);
        String power = resolveField(table, powerField);
        String defense = resolveField(table, defenseField);
        String speed = resolveField(table, speedField);
        int split = (table.getRecords().size() + 1) / 2;
        List<TurnBattleEngine.Combatant> combatants = new ArrayList<>();
        for (int i = 0; i < table.getRecords().size(); i++) {
            GameDataTable.Record record = table.getRecords().get(i);
            String actorName = value(record, name);
            if (actorName.isEmpty()) actorName = "Integrante " + (i + 1);
            String teamName = value(record, team);
            if (teamName.isEmpty()) teamName = i < split ? "Equipo A" : "Equipo B";
            combatants.add(new TurnBattleEngine.Combatant(actorName, "", teamName,
                    number(record, vitality, 30, 1), number(record, power, 10, 1),
                    number(record, defense, 8, 1), number(record, speed, 5, 0)));
        }
        return combatants;
    }

    private static String resolveField(GameDataTable table, String requested) {
        if (requested == null || requested.trim().isEmpty()) return "";
        for (String field : table.getFields()) if (field.equalsIgnoreCase(requested.trim())) return field;
        throw new IllegalArgumentException("El campo «" + requested + "» no pertenece a la tabla «" + table.getName() + "».");
    }

    private static String value(GameDataTable.Record record, String field) {
        return field.isEmpty() ? "" : record.get(field).trim();
    }

    private static int number(GameDataTable.Record record, String field, int fallback, int minimum) {
        int parsed = fallback;
        if (!field.isEmpty()) {
            try { parsed = Integer.parseInt(record.get(field).trim()); }
            catch (RuntimeException ignored) { /* Los valores vacíos usan el atributo predeterminado. */ }
        }
        return Math.max(minimum, Math.min(999, parsed));
    }
}
