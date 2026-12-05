package studio.gba.core;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Convierte registros de una tabla con campos arbitrarios en participantes de una prueba de combate. */
public final class BattleTableAdapter {
    public static final String ROM_PROFILE_PREFIX = "BT1:";
    public static final int MAX_ROM_COMBATANTS = 8;

    public static final class RomProfile {
        private final List<TurnBattleEngine.Combatant> combatants;
        private final int[] teams;
        private final int[] hpVariableHashes;
        private final int teamCount;
        RomProfile(List<TurnBattleEngine.Combatant> combatants, int[] teams, int[] hpVariableHashes, int teamCount) {
            this.combatants = combatants;
            this.teams = teams;
            this.hpVariableHashes = hpVariableHashes;
            this.teamCount = teamCount;
        }
        public List<TurnBattleEngine.Combatant> getCombatants() { return combatants; }
        public int getTeamIndex(int index) { return teams[index]; }
        public int getHpVariableHash(int index) { return hpVariableHashes[index]; }
        public int getTeamCount() { return teamCount; }
    }

    private BattleTableAdapter() { }

    public static List<TurnBattleEngine.Combatant> createCombatants(GameDataTable table,
            String nameField, String teamField, String vitalityField, String powerField,
            String defenseField, String speedField) {
        return createCombatants(table, nameField, teamField, vitalityField, powerField, defenseField, speedField, "");
    }

    public static List<TurnBattleEngine.Combatant> createCombatants(GameDataTable table,
            String nameField, String teamField, String vitalityField, String powerField,
            String defenseField, String speedField, String actionField) {
        if (table == null || table.getRecords().size() < 2) {
            throw new IllegalArgumentException("La tabla debe tener al menos dos registros.");
        }
        String name = resolveField(table, nameField);
        String team = resolveField(table, teamField);
        String vitality = resolveField(table, vitalityField);
        String power = resolveField(table, powerField);
        String defense = resolveField(table, defenseField);
        String speed = resolveField(table, speedField);
        String action = resolveField(table, actionField);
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
                    number(record, defense, 8, 1), number(record, speed, 5, 0), actionKind(value(record, action))));
        }
        return combatants;
    }

    /** Codifica índices 1-based de tabla dentro del evento; cero significa que el campo no se usa. */
    public static String encodeRomProfileValue(GameDataTable table, String nameField, String teamField,
            String vitalityField, String powerField, String defenseField, String speedField, String actionField) {
        if (table == null) throw new IllegalArgumentException("Selecciona una tabla.");
        return ROM_PROFILE_PREFIX + fieldIndex(table, nameField) + "," + fieldIndex(table, teamField) + ","
                + fieldIndex(table, vitalityField) + "," + fieldIndex(table, powerField) + ","
                + fieldIndex(table, defenseField) + "," + fieldIndex(table, speedField) + ","
                + fieldIndex(table, actionField);
    }

    public static boolean isRomProfileValue(String value) {
        return value != null && value.startsWith(ROM_PROFILE_PREFIX);
    }

    public static RomProfile createRomProfile(GameDataTable table, String profileValue) {
        if (table == null) throw new IllegalArgumentException("No se encontró la tabla de combate.");
        if (table.getRecords().size() < 2 || table.getRecords().size() > MAX_ROM_COMBATANTS) {
            throw new IllegalArgumentException("Un combate GBA necesita entre 2 y 8 registros.");
        }
        int[] map = fieldMap(table, profileValue);
        String nameField = mappedField(table, map[0]);
        String teamField = mappedField(table, map[1]);
        String hpField = mappedField(table, map[2]);
        String attackField = mappedField(table, map[3]);
        String defenseField = mappedField(table, map[4]);
        String speedField = mappedField(table, map[5]);
        String actionField = mappedField(table, map[6]);
        int split = (table.getRecords().size() + 1) / 2;
        Map<String, Integer> teamIds = new LinkedHashMap<>();
        int[] teams = new int[table.getRecords().size()];
        int[] hpVariableHashes = new int[table.getRecords().size()];
        List<TurnBattleEngine.Combatant> combatants = new ArrayList<>();
        for (int index = 0; index < table.getRecords().size(); index++) {
            GameDataTable.Record record = table.getRecords().get(index);
            String actorName = value(record, nameField);
            if (actorName.isEmpty()) actorName = "Actor " + (index + 1);
            int nameBytes = asciiName(actorName).length;
            if (nameBytes < 1 || nameBytes > 19) {
                throw new IllegalArgumentException("El nombre «" + actorName + "» debe ocupar entre 1 y 19 caracteres GBA.");
            }
            String teamName = value(record, teamField);
            if (teamName.isEmpty()) teamName = index < split ? "Equipo A" : "Equipo B";
            String teamKey = teamName.toLowerCase(Locale.ROOT);
            Integer teamId = teamIds.get(teamKey);
            if (teamId == null) { teamId = teamIds.size(); teamIds.put(teamKey, teamId); }
            teams[index] = teamId;
            hpVariableHashes[index] = hashText("BATTLEHP_" + table.getId() + "_" + record.getId());
            TurnBattleEngine.ActionKind defaultAction = romActionKind(value(record, actionField), actorName);
            combatants.add(new TurnBattleEngine.Combatant(actorName, "", teamName,
                    romNumber(record, hpField, 30, 1, "vitalidad"),
                    romNumber(record, attackField, 10, 1, "potencia"),
                    romNumber(record, defenseField, 8, 1, "defensa"),
                    romNumber(record, speedField, 5, 0, "velocidad"), defaultAction));
        }
        if (teamIds.size() != 2) throw new IllegalArgumentException("El combate GBA admite dos equipos; asigna dos valores distintos en la columna de equipo.");
        return new RomProfile(combatants, teams, hpVariableHashes, teamIds.size());
    }

    public static RomProfile createRomProfile(GameProject project, GameEvent event) {
        if (project == null || event == null || !isRomProfileValue(event.getValue())) return null;
        return createRomProfile(project.findDataTableById(event.getObjectId()), event.getValue());
    }

    private static int fieldIndex(GameDataTable table, String field) {
        String resolved = resolveField(table, field);
        return resolved.isEmpty() ? 0 : table.getFields().indexOf(resolved) + 1;
    }

    private static int[] fieldMap(GameDataTable table, String value) {
        if (!isRomProfileValue(value)) throw new IllegalArgumentException("El formato del perfil de combate no es válido.");
        String[] entries = value.substring(ROM_PROFILE_PREFIX.length()).split(",", -1);
        if (entries.length != 7) throw new IllegalArgumentException("El mapeo del combate debe incluir siete campos.");
        int[] result = new int[entries.length];
        for (int index = 0; index < entries.length; index++) {
            try { result[index] = Integer.parseInt(entries[index]); }
            catch (RuntimeException invalid) { throw new IllegalArgumentException("El índice de campo del combate no es numérico."); }
            if (result[index] < 0 || result[index] > table.getFields().size()) {
                throw new IllegalArgumentException("El mapeo del combate apunta fuera de la tabla.");
            }
        }
        return result;
    }

    private static String mappedField(GameDataTable table, int oneBasedIndex) {
        return oneBasedIndex == 0 ? "" : table.getFields().get(oneBasedIndex - 1);
    }

    private static int romNumber(GameDataTable.Record record, String field, int fallback, int minimum, String label) {
        String raw = value(record, field);
        if (raw.isEmpty()) return fallback;
        final int parsed;
        try { parsed = Integer.parseInt(raw); }
        catch (RuntimeException invalid) { throw new IllegalArgumentException("«" + raw + "» no es un número válido para " + label + "."); }
        if (parsed < minimum || parsed > 99) throw new IllegalArgumentException("La " + label + " debe estar entre " + minimum + " y 99 para la ROM GBA.");
        return parsed;
    }

    private static byte[] asciiName(String value) {
        String normalized = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toUpperCase(Locale.ROOT);
        for (int index = 0; index < normalized.length(); index++) {
            char character = normalized.charAt(index);
            if (character < 0x20 || character > 0x7E) {
                throw new IllegalArgumentException("El nombre «" + value + "» usa caracteres que no se pueden mostrar en la ROM GBA.");
            }
        }
        return normalized.getBytes(StandardCharsets.US_ASCII);
    }

    private static int hashText(String value) {
        int hash = 0x811C9DC5;
        for (byte part : value.getBytes(StandardCharsets.UTF_8)) {
            hash ^= part & 0xFF;
            hash *= 0x01000193;
        }
        return hash == 0 ? 1 : hash;
    }

    private static TurnBattleEngine.ActionKind actionKind(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (isHeal(normalized)) return TurnBattleEngine.ActionKind.HEAL;
        if (isDefend(normalized)) return TurnBattleEngine.ActionKind.DEFEND;
        if (isWait(normalized)) return TurnBattleEngine.ActionKind.WAIT;
        return TurnBattleEngine.ActionKind.ATTACK;
    }

    private static TurnBattleEngine.ActionKind romActionKind(String value, String actorName) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || isAttack(normalized)) return TurnBattleEngine.ActionKind.ATTACK;
        if (isHeal(normalized)) return TurnBattleEngine.ActionKind.HEAL;
        if (isDefend(normalized)) return TurnBattleEngine.ActionKind.DEFEND;
        if (isWait(normalized)) return TurnBattleEngine.ActionKind.WAIT;
        throw new IllegalArgumentException("La acción «" + value + "» de «" + actorName
                + "» no se reconoce. Usa ataque, curar, defender o esperar.");
    }

    private static boolean isAttack(String value) {
        return value.equals("atacar") || value.equals("ataque") || value.equals("golpe")
                || value.equals("attack") || value.equals("attacking") || value.equals("strike");
    }
    private static boolean isHeal(String value) {
        return value.equals("curar") || value.equals("cura") || value.equals("heal") || value.equals("healing");
    }
    private static boolean isDefend(String value) {
        return value.equals("defender") || value.equals("defensa") || value.equals("defend")
                || value.equals("guard") || value.equals("proteccion") || value.equals("protección");
    }
    private static boolean isWait(String value) {
        return value.equals("esperar") || value.equals("pasar") || value.equals("wait")
                || value.equals("pass") || value.equals("ninguna") || value.equals("none");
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
