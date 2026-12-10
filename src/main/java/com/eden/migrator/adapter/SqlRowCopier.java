package com.eden.migrator.adapter;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Copia filas de una base SQL (SQLite o MySQL). Busca tablas con una columna
 * que guarde el uuid del jugador y copia solo las filas del emisor.
 */
public final class SqlRowCopier {

    public enum Dialect { SQLITE, MYSQL }

    private static final Set<String> NAME_COLUMNS = Set.of(
            "username", "player_name", "playername", "last_name", "lastname", "user_name");

    private SqlRowCopier() {
    }

    public static int[] copyAll(Connection connection, Dialect dialect, String prefix, UUID from,
                                String fromName, UUID to, String toName, Consumer<String> log)
            throws SQLException {
        int tables = 0;
        int rows = 0;
        for (String table : tables(connection, dialect, prefix)) {
            List<Column> columns = columns(connection, dialect, table);
            Column uuid = findUuid(connection, dialect, table, columns);
            if (uuid == null) continue;
            Column name = findName(columns, uuid);
            int copied = copyTable(connection, dialect, table, columns, uuid, name,
                    from, fromName, to, toName, log);
            if (copied > 0) {
                tables++;
                rows += copied;
            }
        }
        return new int[]{tables, rows};
    }

    /**
     * Copia la fila del jugador en la tabla padre y las filas hijas que usan
     * el id interno del padre (por ejemplo CMI_users.id -> CMI_inventories.player_id).
     */
    public static int[] copyLinked(Connection connection, Dialect dialect, String prefix,
                                   String parentTable, String uuidColumn, String linkColumn,
                                   UUID from, String fromName, UUID to, String toName,
                                   Consumer<String> log) throws SQLException {
        String parent = findTable(connection, dialect, prefix, parentTable);
        if (parent == null) return new int[]{0, 0};
        List<Column> parentColumns = columns(connection, dialect, parent);
        Column uuid = findColumn(parentColumns, uuidColumn);
        if (uuid == null) uuid = findUuid(connection, dialect, parent, parentColumns);
        if (uuid == null) return new int[]{0, 0};

        Column name = findName(parentColumns, uuid);
        Object sample = sample(connection, dialect, parent, uuid);
        Column idColumn = findId(parentColumns);
        // Id interno del receptor antes de reemplazar su fila.
        Object targetOldId = (sample == null || idColumn == null) ? null
                : value(connection, dialect, parent, idColumn.name(), uuid.name(),
                uuidValue(sample, to));

        int rows = copyTable(connection, dialect, parent, parentColumns, uuid, name,
                from, fromName, to, toName, log);
        int tables = rows > 0 ? 1 : 0;
        if (idColumn == null || sample == null) return new int[]{tables, rows};

        Object oldId = value(connection, dialect, parent, idColumn.name(), uuid.name(),
                uuidValue(sample, from));
        Object newId = value(connection, dialect, parent, idColumn.name(), uuid.name(),
                uuidValue(sample, to));
        if (oldId == null || newId == null) return new int[]{tables, rows};

        for (String table : tables(connection, dialect, prefix)) {
            if (table.equalsIgnoreCase(parent)) continue;
            List<Column> columns = columns(connection, dialect, table);
            Column link = findColumn(columns, linkColumn);
            if (link == null) continue;
            int copied = copyByValue(connection, dialect, table, columns, link, oldId, newId,
                    targetOldId, log);
            if (copied > 0) {
                tables++;
                rows += copied;
            }
        }
        return new int[]{tables, rows};
    }

    static List<String> tables(Connection connection, Dialect dialect, String prefix)
            throws SQLException {
        List<String> out = new ArrayList<>();
        String sql = dialect == Dialect.MYSQL
                ? "SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'"
                : "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                String name = rs.getString(1);
                if (prefix == null || prefix.isBlank()
                        || name.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    static List<Column> columns(Connection connection, Dialect dialect, String table)
            throws SQLException {
        List<Column> out = new ArrayList<>();
        if (dialect == Dialect.MYSQL) {
            String sql = "SELECT column_name, data_type, column_key, extra "
                    + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                    + "AND table_name = ? ORDER BY ordinal_position";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, table);
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        String extra = rs.getString("extra");
                        out.add(new Column(rs.getString("column_name"), rs.getString("data_type"),
                                "PRI".equalsIgnoreCase(rs.getString("column_key")),
                                extra != null && extra.toLowerCase(Locale.ROOT).contains("auto_increment")));
                    }
                }
            }
            return out;
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA table_info(" + quote(dialect, table) + ")")) {
            while (rs.next()) {
                String type = rs.getString("type");
                boolean pk = rs.getInt("pk") > 0;
                out.add(new Column(rs.getString("name"), type, pk, pk && isInt(type)));
            }
        }
        return out;
    }

    static Column findUuid(Connection connection, Dialect dialect, String table,
                           List<Column> columns) throws SQLException {
        // El uuid del jugador tiene prioridad sobre otros uuid (homes, mundo, staff).
        for (String preferred : List.of("player_uuid", "owner_uuid", "user_uuid", "player",
                "owner", "uid", "uuid")) {
            for (Column column : columns) {
                if (column.name().equalsIgnoreCase(preferred)
                        && hasUuidValue(connection, dialect, table, column)) {
                    return column;
                }
            }
        }
        for (Column column : columns) {
            if (hasUuidValue(connection, dialect, table, column)) return column;
        }
        return null;
    }

    static Column findName(List<Column> columns, Column uuid) {
        for (Column column : columns) {
            if (column.name().equalsIgnoreCase(uuid.name())) continue;
            if (NAME_COLUMNS.contains(column.name().toLowerCase(Locale.ROOT))) return column;
        }
        return null;
    }

    static Column findId(List<Column> columns) {
        for (Column column : columns) {
            if (column.pk() && isInt(column.type())) return column;
        }
        return null;
    }

    static Column findColumn(List<Column> columns, String name) {
        if (name == null) return null;
        for (Column column : columns) {
            if (column.name().equalsIgnoreCase(name)) return column;
        }
        return null;
    }

    static String findTable(Connection connection, Dialect dialect, String prefix, String name)
            throws SQLException {
        for (String table : tables(connection, dialect, prefix)) {
            if (table.equalsIgnoreCase(name)) return table;
        }
        return null;
    }

    static Object sample(Connection connection, Dialect dialect, String table, Column column)
            throws SQLException {
        String sql = "SELECT " + quote(dialect, column.name()) + " FROM " + quote(dialect, table)
                + " WHERE " + quote(dialect, column.name()) + " IS NOT NULL LIMIT 1";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            return rs.next() ? rs.getObject(1) : null;
        }
    }

    static Object uuidValue(Object sample, UUID uuid) {
        if (sample instanceof byte[] bytes) {
            if (bytes.length == 36) return uuid.toString().getBytes(StandardCharsets.UTF_8);
            ByteBuffer buffer = ByteBuffer.allocate(16);
            buffer.putLong(uuid.getMostSignificantBits());
            buffer.putLong(uuid.getLeastSignificantBits());
            return buffer.array();
        }
        String text = uuid.toString();
        if (sample instanceof String value) {
            if (value.length() == 32 && !value.contains("-")) return text.replace("-", "");
            if (value.equals(value.toUpperCase(Locale.ROOT))) return text.toUpperCase(Locale.ROOT);
        }
        return text;
    }

    static List<Map<String, Object>> select(Connection connection, Dialect dialect, String table,
                                            String column, Object value) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM " + quote(dialect, table) + " WHERE " + where(dialect, column, value))) {
            statement.setObject(1, value);
            try (ResultSet rs = statement.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        row.put(meta.getColumnName(i), rs.getObject(i));
                    }
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    static String insertStatement(Dialect dialect, String table, Map<String, Object> row) {
        String columns = String.join(",", row.keySet().stream()
                .map(name -> quote(dialect, name)).toList());
        String values = String.join(",", row.values().stream()
                .map(SqlRowCopier::literal).toList());
        return "INSERT INTO " + quote(dialect, table) + " (" + columns + ") VALUES (" + values + ")";
    }

    static String quote(Dialect dialect, String name) {
        if (dialect == Dialect.MYSQL) return "`" + name.replace("`", "``") + "`";
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private static int copyTable(Connection connection, Dialect dialect, String table,
                                 List<Column> columns, Column uuid, Column name, UUID from,
                                 String fromName, UUID to, String toName, Consumer<String> log)
            throws SQLException {
        Object sample = sample(connection, dialect, table, uuid);
        if (sample == null) return 0;
        Object fromValue = uuidValue(sample, from);
        Object toValue = uuidValue(sample, to);
        List<Map<String, Object>> rows = select(connection, dialect, table, uuid.name(), fromValue);
        if (rows.isEmpty()) return 0;

        delete(connection, dialect, table, uuid.name(), toValue);
        int inserted = 0;
        for (Map<String, Object> row : rows) {
            row.put(uuid.name(), toValue);
            if (name != null) row.put(name.name(), toName);
            regenerateIds(row, columns, uuid.name());
            inserted += insert(connection, dialect, table, columns, row, log);
        }
        return inserted;
    }

    private static int copyByValue(Connection connection, Dialect dialect, String table,
                                   List<Column> columns, Column link, Object oldValue,
                                   Object newValue, Object deleteValue, Consumer<String> log)
            throws SQLException {
        List<Map<String, Object>> rows = select(connection, dialect, table, link.name(), oldValue);
        if (rows.isEmpty()) return 0;
        delete(connection, dialect, table, link.name(), newValue);
        if (deleteValue != null && !String.valueOf(deleteValue).equals(String.valueOf(newValue))) {
            delete(connection, dialect, table, link.name(), deleteValue);
        }
        int inserted = 0;
        for (Map<String, Object> row : rows) {
            row.put(link.name(), newValue);
            regenerateIds(row, columns, link.name());
            inserted += insert(connection, dialect, table, columns, row, log);
        }
        return inserted;
    }

    /** Cambia los uuid que son clave primaria para no chocar con la fila del emisor. */
    private static void regenerateIds(Map<String, Object> row, List<Column> columns, String keep) {
        for (Column column : columns) {
            if (!column.pk() || column.auto() || column.name().equalsIgnoreCase(keep)) continue;
            Object value = row.get(column.name());
            if (isUuid(value)) row.put(column.name(), uuidValue(value, UUID.randomUUID()));
        }
    }

    private static int insert(Connection connection, Dialect dialect, String table,
                              List<Column> columns, Map<String, Object> row, Consumer<String> log) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            Column column = findColumn(columns, entry.getKey());
            // El id autoincremental se deja libre para que la base cree uno nuevo.
            if (column != null && column.auto()) continue;
            values.put(entry.getKey(), entry.getValue());
        }
        String names = String.join(",", values.keySet().stream()
                .map(name -> quote(dialect, name)).toList());
        String marks = String.join(",", Collections.nCopies(values.size(), "?"));
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + quote(dialect, table) + " (" + names + ") VALUES (" + marks + ")")) {
            int index = 1;
            for (Object value : values.values()) statement.setObject(index++, value);
            statement.executeUpdate();
            return 1;
        } catch (SQLException e) {
            log.accept("Aviso: fila no copiada en " + table + ": " + e.getMessage());
            return 0;
        }
    }

    private static void delete(Connection connection, Dialect dialect, String table,
                               String column, Object value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM " + quote(dialect, table) + " WHERE " + where(dialect, column, value))) {
            statement.setObject(1, value);
            statement.executeUpdate();
        }
    }

    private static Object value(Connection connection, Dialect dialect, String table,
                                String selectColumn, String whereColumn, Object whereValue)
            throws SQLException {
        String sql = "SELECT " + quote(dialect, selectColumn) + " FROM "
                + quote(dialect, table) + " WHERE " + where(dialect, whereColumn, whereValue)
                + " LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, whereValue);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getObject(1) : null;
            }
        }
    }

    private static String where(Dialect dialect, String column, Object value) {
        if (value instanceof byte[]) return quote(dialect, column) + " = ?";
        return "lower(" + quote(dialect, column) + ") = lower(?)";
    }

    private static boolean hasUuidValue(Connection connection, Dialect dialect, String table,
                                        Column column) throws SQLException {
        String sql = "SELECT " + quote(dialect, column.name()) + " FROM " + quote(dialect, table)
                + " WHERE " + quote(dialect, column.name()) + " IS NOT NULL LIMIT 20";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                if (isUuid(rs.getObject(1))) return true;
            }
        }
        return false;
    }

    private static boolean isUuid(Object value) {
        if (value instanceof byte[] bytes) {
            if (bytes.length == 16) return true;
            if (bytes.length == 36) return isUuid(new String(bytes, StandardCharsets.UTF_8));
            return false;
        }
        if (!(value instanceof String text)) return false;
        String clean = text.trim();
        if (clean.length() == 32) {
            try {
                UUID.fromString(clean.replaceFirst(
                        "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{12})",
                        "$1-$2-$3-$4-$5"));
                return true;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        try {
            UUID.fromString(clean);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isInt(String type) {
        return type != null && type.toUpperCase(Locale.ROOT).contains("INT");
    }

    private static String literal(Object value) {
        if (value == null) return "NULL";
        if (value instanceof Boolean bool) return bool ? "1" : "0";
        if (value instanceof Number) return String.valueOf(value);
        if (value instanceof byte[] bytes) {
            StringBuilder hex = new StringBuilder("X'");
            for (byte b : bytes) hex.append(String.format(Locale.ROOT, "%02x", b));
            return hex.append("'").toString();
        }
        String text = String.valueOf(value).replace("\\", "\\\\").replace("'", "''");
        return "'" + text + "'";
    }

    record Column(String name, String type, boolean pk, boolean auto) {
    }
}
