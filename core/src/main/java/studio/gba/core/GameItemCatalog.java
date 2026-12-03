package studio.gba.core;

/** Resolves reusable item effects from a project's editable data tables. */
final class GameItemCatalog {
    private GameItemCatalog() { }

    static GameDataTable.Record find(GameProject project, String itemName) {
        if (project == null || itemName == null || itemName.trim().isEmpty()) return null;
        for (GameDataTable table : project.getDataTables()) {
            if (!isItemTable(table)) continue;
            String nameField = findField(table, "Nombre", "Name", "Objeto", "Item");
            if (nameField == null && !table.getFields().isEmpty()) nameField = table.getFields().get(0);
            if (nameField == null) continue;
            for (GameDataTable.Record record : table.getRecords()) {
                if (record.get(nameField).trim().equalsIgnoreCase(itemName.trim())) return record;
            }
        }
        return null;
    }

    static String effectVariable(GameDataTable.Record item, String fallback) {
        if (!clean(fallback).isEmpty()) return clean(fallback);
        return field(item, "Variable", "Estadística", "Estadistica", "Stat", "Atributo");
    }

    static Integer effectAmount(GameDataTable.Record item, Integer fallback) {
        if (fallback != null) return fallback;
        String value = field(item, "Efecto", "Cambio", "Curación", "Curacion", "Cantidad");
        if (value.isEmpty()) return null;
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed >= Short.MIN_VALUE && parsed <= Short.MAX_VALUE ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    static String equipmentSlot(GameDataTable.Record item, String fallback) {
        if (!clean(fallback).isEmpty()) return clean(fallback);
        String value = field(item, "Ranura", "Slot", "Tipo de equipo");
        return value.isEmpty() ? "Arma" : value;
    }

    private static boolean isItemTable(GameDataTable table) {
        String name = table.getName().trim();
        return name.equalsIgnoreCase("Objetos") || name.equalsIgnoreCase("Ítems")
                || name.equalsIgnoreCase("Items") || name.equalsIgnoreCase("Item catalog");
    }

    private static String field(GameDataTable.Record record, String... candidates) {
        if (record == null) return "";
        for (String key : record.getValues().keySet()) {
            for (String candidate : candidates) {
                if (key.trim().equalsIgnoreCase(candidate)) return clean(record.get(key));
            }
        }
        return "";
    }

    private static String findField(GameDataTable table, String... candidates) {
        for (String field : table.getFields()) {
            for (String candidate : candidates) if (field.trim().equalsIgnoreCase(candidate)) return field;
        }
        return null;
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
