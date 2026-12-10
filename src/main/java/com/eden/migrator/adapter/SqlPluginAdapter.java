package com.eden.migrator.adapter;

import com.eden.migrator.Config;
import org.bukkit.Bukkit;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Copia filas de una base SQLite o MySQL para un jugador. */
public final class SqlPluginAdapter implements DataAdapter {

    private final PluginSpec spec;

    public SqlPluginAdapter(PluginSpec spec) {
        this.spec = spec;
    }

    @Override
    public String id() {
        return spec.id();
    }

    @Override
    public String label() {
        return spec.label();
    }

    @Override
    public boolean available() {
        return spec.pluginName().isEmpty()
                || Bukkit.getPluginManager().getPlugin(spec.pluginName()) != null;
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        Config.DatabaseSettings database = spec.sql() == null
                ? null : ctx.plugin().cfg().database(spec.sql().database());
        if (database != null) return mysql(ctx, database);
        return sqlite(ctx);
    }

    private Outcome sqlite(MigrationContext ctx) throws Exception {
        List<File> databases = new ArrayList<>();
        for (String pattern : spec.paths()) databases.addAll(PluginFiles.resolve(ctx.plugin(), pattern));
        if (databases.isEmpty()) {
            return Outcome.skip(spec.sql() != null && spec.sql().database() != null
                    ? "Sin base SQLite. Configura databases." + spec.sql().database() + " para MySQL."
                    : "No se encontro la base de datos.");
        }

        int tables = 0;
        int rows = 0;
        int errors = 0;
        for (File file : databases) {
            if (!file.isFile()) continue;
            ctx.backup(file);
            try {
                Class.forName("org.sqlite.JDBC");
            } catch (ClassNotFoundException ignored) {
            }
            try (Connection connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + file.getAbsolutePath())) {
                connection.setAutoCommit(false);
                try (var statement = connection.createStatement()) {
                    statement.execute("PRAGMA busy_timeout=5000");
                    statement.execute("PRAGMA foreign_keys=OFF");
                }
                int[] result = copy(connection, SqlRowCopier.Dialect.SQLITE, ctx);
                connection.commit();
                tables += result[0];
                rows += result[1];
            } catch (SQLException e) {
                errors++;
                ctx.log().accept("Aviso en " + file.getName() + ": " + e.getMessage());
            }
        }
        return outcome(tables, rows, errors, "base(s)");
    }

    private Outcome mysql(MigrationContext ctx, Config.DatabaseSettings database) {
        String url = "jdbc:mysql://" + database.host() + ":" + database.port() + "/"
                + database.database()
                + "?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8"
                + "&serverTimezone=UTC";
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            return Outcome.fail("Falta el controlador MySQL en el jar.");
        }
        try (Connection connection = DriverManager.getConnection(
                url, database.user(), database.password())) {
            connection.setAutoCommit(false);
            backup(connection, database, ctx);
            int[] result = copy(connection, SqlRowCopier.Dialect.MYSQL, ctx);
            connection.commit();
            return outcome(result[0], result[1], 0, "base(s)");
        } catch (SQLException e) {
            return Outcome.fail("MySQL " + database.host() + "/" + database.database()
                    + ": " + e.getMessage());
        }
    }

    private int[] copy(Connection connection, SqlRowCopier.Dialect dialect, MigrationContext ctx)
            throws SQLException {
        String prefix = spec.sql() == null ? "" : spec.sql().tablePrefix();
        if (spec.sql() != null && spec.sql().parentTable() != null
                && !spec.sql().parentTable().isBlank()) {
            return SqlRowCopier.copyLinked(connection, dialect, prefix, spec.sql().parentTable(),
                    spec.sql().uuidColumn(), spec.sql().linkColumn(), ctx.from(), ctx.fromName(),
                    ctx.to(), ctx.toName(), ctx.log());
        }
        return SqlRowCopier.copyAll(connection, dialect, prefix, ctx.from(), ctx.fromName(),
                ctx.to(), ctx.toName(), ctx.log());
    }

    private Outcome outcome(int tables, int rows, int errors, String label) {
        if (rows == 0) {
            return errors > 0
                    ? Outcome.fail("No se pudo leer la base de datos.")
                    : Outcome.skip("Sin filas del emisor.");
        }
        String detail = rows + " fila(s) en " + tables + " tabla(s) copiadas.";
        if (errors > 0) detail += " " + errors + " " + label + " con error.";
        return Outcome.ok(detail);
    }

    /** Guarda las filas del receptor antes de reemplazarlas. */
    private void backup(Connection connection, Config.DatabaseSettings database,
                        MigrationContext ctx) {
        StringBuilder sql = new StringBuilder("-- EdenMigrator backup\n");
        sql.append("-- ").append(database.host()).append("/").append(database.database())
                .append(" receptor ").append(ctx.to()).append("\n");
        String prefix = spec.sql() == null ? "" : spec.sql().tablePrefix();
        try {
            for (String table : SqlRowCopier.tables(connection, SqlRowCopier.Dialect.MYSQL, prefix)) {
                List<SqlRowCopier.Column> columns = SqlRowCopier.columns(
                        connection, SqlRowCopier.Dialect.MYSQL, table);
                SqlRowCopier.Column uuid = SqlRowCopier.findUuid(
                        connection, SqlRowCopier.Dialect.MYSQL, table, columns);
                if (uuid == null) continue;
                Object sample = SqlRowCopier.sample(
                        connection, SqlRowCopier.Dialect.MYSQL, table, uuid);
                if (sample == null) continue;
                Object value = SqlRowCopier.uuidValue(sample, ctx.to());
                for (Map<String, Object> row : SqlRowCopier.select(connection,
                        SqlRowCopier.Dialect.MYSQL, table, uuid.name(), value)) {
                    sql.append(SqlRowCopier.insertStatement(SqlRowCopier.Dialect.MYSQL, table, row))
                            .append(";\n");
                }
            }
        } catch (SQLException e) {
            ctx.log().accept("Aviso: no se pudo guardar el respaldo MySQL: " + e.getMessage());
            return;
        }
        if (sql.length() > 60) {
            ctx.backupText("mysql-" + spec.id() + "-" + ctx.jobId() + ".sql", sql.toString());
        }
    }
}
