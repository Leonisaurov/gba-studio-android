package studio.gba.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Datos editables para cualquier género: criaturas, ataques, niveles, cartas o reglas. */
public final class GameDataTable {
    public static final class Record {
        private final String id;
        private final Map<String, String> values = new LinkedHashMap<>();

        public Record(String id, Map<String, String> values) {
            this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
            if (values != null) this.values.putAll(values);
        }
        public String getId() { return id; }
        public Map<String, String> getValues() { return values; }
        public String get(String field) { return values.getOrDefault(field, ""); }
        public void put(String field, String value) { values.put(field, value == null ? "" : value); }
    }

    private final String id;
    private String name;
    private final List<String> fields = new ArrayList<>();
    private final List<Record> records = new ArrayList<>();

    public GameDataTable(String id, String name, List<String> fields) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.name = name == null || name.trim().isEmpty() ? "Tabla nueva" : name.trim();
        if (fields != null) for (String field : fields) addField(field);
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { if (name != null && !name.trim().isEmpty()) this.name = name.trim(); }
    public List<String> getFields() { return fields; }
    public List<Record> getRecords() { return records; }

    public boolean addField(String field) {
        if (field == null || field.trim().isEmpty()) return false;
        String clean = field.trim();
        for (String existing : fields) if (existing.equalsIgnoreCase(clean)) return false;
        fields.add(clean);
        for (Record record : records) record.put(clean, "");
        return true;
    }

    public Record addRecord() {
        Record record = new Record(null, null);
        for (String field : fields) record.put(field, "");
        records.add(record);
        return record;
    }
}
