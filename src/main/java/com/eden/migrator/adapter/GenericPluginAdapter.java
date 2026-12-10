package com.eden.migrator.adapter;

import com.eden.migrator.util.Util;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Ultimo recurso para plugins sin adaptador propio: recorre la carpeta plugins
 * y copia cualquier archivo con el uuid del jugador y cualquier fila con su
 * uuid en las bases SQLite. Las bases que ya tienen adaptador se saltan.
 */
public final class GenericPluginAdapter implements DataAdapter {

    private static final int MAX_DEPTH = 5;
    private static final long MAX_FILE = 64L * 1024 * 1024;
    private static final Set<String> SKIP_DIRS = Set.of(
            "edenmigrator", "backups", "cache", "logs", ".git");
    private static final Set<String> SKIP_EXTENSIONS = Set.of(
            "jar", "zip", "log", "gz", "mca", "lock", "tmp", "bak");

    @Override
    public String id() {
        return "auto";
    }

    @Override
    public String label() {
        return "Deteccion automatica de otros plugins";
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        File root = ctx.plugin().getDataFolder().getParentFile();
        if (root == null || !root.isDirectory()) {
            return Outcome.skip("No encuentro la carpeta plugins.");
        }
        Set<String> handled = handledDatabases(ctx);
        int[] files = new int[1];
        walkFiles(root, 0, ctx, files);
        int[] rows = new int[2];
        int databases = walkDatabases(root, 0, ctx, handled, rows);
        if (files[0] == 0 && rows[1] == 0) {
            return Outcome.skip("Sin archivos ni filas nuevas del emisor.");
        }
        String detail = files[0] + " archivo(s)";
        if (rows[1] > 0) detail += " y " + rows[1] + " fila(s) en " + databases + " base(s)";
        return Outcome.ok(detail + " copiados.");
    }

    private void walkFiles(File dir, int depth, MigrationContext ctx, int[] copied) {
        if (depth > MAX_DEPTH) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File file : list) {
            String name = file.getName();
            if (file.isDirectory()) {
                String lower = name.toLowerCase(Locale.ROOT);
                if (depth == 0 && SKIP_DIRS.contains(lower)) continue;
                walkFiles(file, depth + 1, ctx, copied);
                continue;
            }
            if (!file.isFile() || file.length() > MAX_FILE) continue;
            String ext = extension(name);
            if (SKIP_EXTENSIONS.contains(ext)) continue;
            String base = ext.isEmpty() ? name : name.substring(0, name.length() - ext.length() - 1);
            UUID uuid = Util.parseUuid(base);
            if (uuid == null || !uuid.equals(ctx.from())) continue;
            String targetName = ctx.to().toString() + (ext.isEmpty() ? "" : "." + ext);
            File target = new File(file.getParentFile(), targetName);
            try {
                if (ctx.copy(file, target)) copied[0]++;
            } catch (Exception e) {
                ctx.log().accept("Aviso: no se pudo copiar " + file.getPath() + ": " + e.getMessage());
            }
        }
    }

    private int walkDatabases(File dir, int depth, MigrationContext ctx, Set<String> handled,
                              int[] rows) {
        if (depth > MAX_DEPTH) return 0;
        File[] list = dir.listFiles();
        if (list == null) return 0;
        int count = 0;
        for (File file : list) {
            if (file.isDirectory()) {
                String lower = file.getName().toLowerCase(Locale.ROOT);
                if (depth == 0 && SKIP_DIRS.contains(lower)) continue;
                count += walkDatabases(file, depth + 1, ctx, handled, rows);
                continue;
            }
            String ext = extension(file.getName());
            if (!ext.equals("db") && !ext.equals("sqlite") && !ext.equals("sqlite3")) continue;
            if (file.length() > 2L * 1024 * 1024 * 1024) continue;
            if (handled.contains(path(file))) continue;
            int[] result = copyDatabase(file, ctx);
            rows[0] += result[0];
            rows[1] += result[1];
            count++;
        }
        return count;
    }

    private int[] copyDatabase(File file, MigrationContext ctx) {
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
            int[] result = SqlRowCopier.copyAll(connection, SqlRowCopier.Dialect.SQLITE, "",
                    ctx.from(), ctx.fromName(), ctx.to(), ctx.toName(), ctx.log());
            connection.commit();
            return result;
        } catch (SQLException e) {
            ctx.log().accept("Aviso en " + file.getName() + ": " + e.getMessage());
            return new int[]{0, 0};
        }
    }

    /** Bases que ya maneja un adaptador propio: no se tocan dos veces. */
    private Set<String> handledDatabases(MigrationContext ctx) {
        Set<String> out = new HashSet<>();
        for (PluginSpec spec : PluginCatalog.all(ctx.plugin())) {
            if (spec.kind() != PluginSpec.Kind.SQL) continue;
            for (String pattern : spec.paths()) {
                for (File file : PluginFiles.resolve(ctx.plugin(), pattern)) {
                    out.add(path(file));
                }
            }
        }
        return out;
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String path(File file) {
        try {
            return file.getCanonicalPath();
        } catch (Exception e) {
            return file.getAbsolutePath();
        }
    }
}
