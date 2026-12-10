package com.eden.migrator.data;

import com.eden.migrator.EdenMigratorPlugin;
import org.bukkit.entity.Player;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Acceso a SQLite. Un unico conexion con metodos sincronizados:
 * el volumen de escrituras es bajo y evita problemas de concurrencia.
 */
public final class Database {

    private final EdenMigratorPlugin plugin;
    private Connection connection;

    public Database(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public synchronized void open() throws Exception {
        File file = new File(plugin.getDataFolder(), "data.db");
        Class.forName("org.sqlite.JDBC");
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=NORMAL");
            st.execute("""
                CREATE TABLE IF NOT EXISTS players(
                    uuid TEXT PRIMARY KEY,
                    name TEXT,
                    account_type TEXT,
                    first_seen INTEGER DEFAULT 0,
                    last_seen INTEGER DEFAULT 0,
                    playtime_ms INTEGER DEFAULT 0,
                    address TEXT,
                    world TEXT, x REAL, y REAL, z REAL, ping INTEGER DEFAULT 0,
                    inventory TEXT, enderchest TEXT, homes TEXT,
                    balance REAL DEFAULT 0, rank TEXT
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS sessions(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    uuid TEXT, name TEXT, joined INTEGER, left_at INTEGER, address TEXT
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS deaths(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    uuid TEXT, name TEXT, cause TEXT, killer TEXT, killer_uuid TEXT,
                    world TEXT, x REAL, y REAL, z REAL, at INTEGER, inventory TEXT
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS chats(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    uuid TEXT, name TEXT, message TEXT, channel TEXT, at INTEGER
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS commands_log(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    uuid TEXT, name TEXT, command TEXT, at INTEGER
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS suspicion(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    uuid TEXT, name TEXT, signal TEXT, weight INTEGER, detail TEXT, at INTEGER
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS migrations(
                    id TEXT PRIMARY KEY, from_uuid TEXT, from_name TEXT,
                    to_uuid TEXT, to_name TEXT, state TEXT,
                    started INTEGER, finished INTEGER, operator TEXT,
                    steps TEXT, log TEXT
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS metrics(
                    at INTEGER PRIMARY KEY, tps1 REAL, tps5 REAL, tps15 REAL,
                    cpu REAL, sys_cpu REAL, ram_used INTEGER, ram_max INTEGER,
                    sys_used INTEGER, sys_max INTEGER, players INTEGER, ping REAL
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS meta(
                    name TEXT PRIMARY KEY, value TEXT
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS ips(
                    ip TEXT NOT NULL, uuid TEXT NOT NULL, name TEXT,
                    first_seen INTEGER, last_seen INTEGER, joins INTEGER DEFAULT 1,
                    PRIMARY KEY(ip, uuid)
                )""");
            st.execute("""
                CREATE TABLE IF NOT EXISTS geo(
                    ip TEXT PRIMARY KEY, status TEXT, country TEXT, country_code TEXT,
                    region TEXT, city TEXT, isp TEXT, asn TEXT, lat REAL, lon REAL,
                    proxy INTEGER DEFAULT 0, hosting INTEGER DEFAULT 0, at INTEGER,
                    attempts INTEGER DEFAULT 0
                )""");
            try {
                st.execute("ALTER TABLE geo ADD COLUMN attempts INTEGER DEFAULT 0");
            } catch (SQLException ignored) {
                // La columna ya existe.
            }
            st.execute("CREATE INDEX IF NOT EXISTS idx_deaths_uuid ON deaths(uuid)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_ips_uuid ON ips(uuid)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_ips_ip ON ips(ip)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_chats_uuid ON chats(uuid)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_sessions_uuid ON sessions(uuid)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_susp_uuid ON suspicion(uuid)");
        }
    }

    public synchronized void close() {
        try {
            if (connection != null && !connection.isClosed()) connection.close();
        } catch (SQLException ignored) {
        }
    }

    // ------------------------------------------------------------------
    //  Jugadores
    // ------------------------------------------------------------------

    public synchronized void touch(UUID uuid, String name, long now, String address) {
        exec("""
            INSERT INTO players(uuid,name,account_type,first_seen,last_seen,address)
            VALUES(?,?,?,?,?,?)
            ON CONFLICT(uuid) DO UPDATE SET
                name=excluded.name,
                account_type=excluded.account_type,
                last_seen=MAX(players.last_seen, excluded.last_seen),
                address=COALESCE(NULLIF(excluded.address,''), players.address)
            """, uuid.toString(), name, com.eden.migrator.util.Util.accountType(uuid, name).name(),
                now, now, address == null ? "" : address);
    }

    public synchronized void saveSnapshot(Player player, String inventory, String enderchest,
                                          String homes, double balance, String rank) {
        long now = System.currentTimeMillis();
        String ip = "";
        try {
            if (player.getAddress() != null && player.getAddress().getAddress() != null) {
                ip = player.getAddress().getAddress().getHostAddress();
            }
        } catch (Throwable ignored) {
        }
        exec("""
            INSERT INTO players(uuid,name,account_type,first_seen,last_seen,playtime_ms,address,
                world,x,y,z,ping,inventory,enderchest,homes,balance,rank)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(uuid) DO UPDATE SET
                name=excluded.name,
                account_type=excluded.account_type,
                last_seen=excluded.last_seen,
                playtime_ms=MAX(players.playtime_ms, excluded.playtime_ms),
                address=COALESCE(NULLIF(excluded.address,''), players.address),
                world=excluded.world, x=excluded.x, y=excluded.y, z=excluded.z,
                ping=excluded.ping,
                inventory=COALESCE(excluded.inventory, players.inventory),
                enderchest=COALESCE(excluded.enderchest, players.enderchest),
                homes=COALESCE(excluded.homes, players.homes),
                balance=excluded.balance,
                rank=COALESCE(NULLIF(excluded.rank,''), players.rank)
            """,
                player.getUniqueId().toString(), player.getName(),
                com.eden.migrator.util.Util.accountType(player.getUniqueId(), player.getName()).name(),
                now, now, player.getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE) * 50L,
                ip, player.getWorld().getName(),
                player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(),
                player.getPing(), inventory, enderchest, homes, balance, rank);
    }

    public synchronized Map<String, Object> player(UUID uuid) {
        return queryOne("SELECT * FROM players WHERE uuid=?", uuid.toString());
    }

    public synchronized List<Map<String, Object>> players(String search, String type, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM players WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (search != null && !search.isBlank()) {
            sql.append(" AND (LOWER(name) LIKE ? OR LOWER(uuid) LIKE ?)");
            String like = "%" + search.trim().toLowerCase() + "%";
            args.add(like);
            args.add(like);
        }
        if (type != null && !type.isBlank() && !type.equals("all")) {
            sql.append(" AND account_type=?");
            args.add(switch (type) {
                case "java" -> "JAVA_PREMIUM";
                case "offline" -> "JAVA_OFFLINE";
                case "bedrock" -> "BEDROCK";
                default -> type.toUpperCase();
            });
        }
        sql.append(" ORDER BY last_seen DESC LIMIT ?");
        args.add(limit);
        return query(sql.toString(), args.toArray());
    }

    public synchronized boolean hasJoined(UUID uuid) {
        Map<String, Object> row = player(uuid);
        return row != null && ((Number) row.getOrDefault("last_seen", 0)).longValue() > 0;
    }

    public synchronized long countPlayers() {
        Map<String, Object> row = queryOne("SELECT COUNT(*) AS c FROM players");
        return row == null ? 0 : ((Number) row.getOrDefault("c", 0)).longValue();
    }

    public synchronized void setMeta(String name, String value) {
        exec("""
            INSERT INTO meta(name,value) VALUES(?,?)
            ON CONFLICT(name) DO UPDATE SET value=excluded.value
            """, name, value == null ? "" : value);
    }

    public synchronized String meta(String name) {
        Map<String, Object> row = queryOne("SELECT value FROM meta WHERE name=?", name);
        return row == null ? "" : String.valueOf(row.getOrDefault("value", ""));
    }

    /**
     * Importa cuentas antiguas encontradas en los archivos del servidor.
     * No borra ni baja datos: solo rellena huecos y conserva la fecha mas reciente.
     */
    public synchronized ImportResult importHistory(List<HistoryScanner.Legacy> rows) {
        if (rows == null || rows.isEmpty()) return new ImportResult(0, 0, 0);
        int inserted = 0;
        int ips = 0;
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement exists = connection.prepareStatement(
                    "SELECT 1 FROM players WHERE uuid=?");
                 PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO players(uuid,name,account_type,first_seen,last_seen,playtime_ms,address,
                        inventory,enderchest)
                    VALUES(?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(uuid) DO UPDATE SET
                        name=CASE WHEN excluded.name<>'' AND excluded.last_seen>=players.last_seen
                                  THEN excluded.name ELSE players.name END,
                        first_seen=CASE
                            WHEN excluded.first_seen<=0 THEN players.first_seen
                            WHEN players.first_seen<=0 THEN excluded.first_seen
                            ELSE MIN(players.first_seen, excluded.first_seen) END,
                        last_seen=CASE
                            WHEN excluded.last_seen <= 0 THEN players.last_seen
                            WHEN players.last_seen >
                                 (CAST(strftime('%s','now') AS INTEGER) * 1000 + 300000)
                            THEN excluded.last_seen
                            ELSE MAX(players.last_seen, excluded.last_seen) END,
                        playtime_ms=MAX(players.playtime_ms, excluded.playtime_ms),
                        address=COALESCE(NULLIF(excluded.address,''), players.address),
                        inventory=CASE WHEN excluded.inventory IS NOT NULL
                                        AND excluded.inventory NOT IN ('','[]')
                                       THEN excluded.inventory ELSE players.inventory END,
                        enderchest=CASE WHEN excluded.enderchest IS NOT NULL
                                         AND excluded.enderchest NOT IN ('','[]')
                                        THEN excluded.enderchest ELSE players.enderchest END
                    """);
                 PreparedStatement ip = connection.prepareStatement("""
                    INSERT INTO ips(ip,uuid,name,first_seen,last_seen,joins) VALUES(?,?,?,?,?,1)
                    ON CONFLICT(ip,uuid) DO UPDATE SET
                        name=COALESCE(NULLIF(excluded.name,''), ips.name),
                        first_seen=CASE WHEN ips.first_seen=0 THEN excluded.first_seen
                                        ELSE MIN(ips.first_seen, excluded.first_seen) END,
                        last_seen=MAX(ips.last_seen, excluded.last_seen)
                    """)) {
                for (HistoryScanner.Legacy row : rows) {
                    exists.setString(1, row.uuid().toString());
                    try (ResultSet rs = exists.executeQuery()) {
                        if (!rs.next()) inserted++;
                    }
                    ps.setString(1, row.uuid().toString());
                    ps.setString(2, row.name() == null ? "" : row.name());
                    ps.setString(3, com.eden.migrator.util.Util
                            .accountType(row.uuid(), row.name()).name());
                    ps.setLong(4, row.firstSeen());
                    ps.setLong(5, row.lastSeen());
                    ps.setLong(6, row.playtimeMs());
                    ps.setString(7, row.address() == null ? "" : row.address());
                    ps.setString(8, row.inventory() == null ? "" : row.inventory());
                    ps.setString(9, row.enderchest() == null ? "" : row.enderchest());
                    ps.addBatch();
                    if (row.address() != null && !row.address().isBlank()) {
                        ip.setString(1, row.address());
                        ip.setString(2, row.uuid().toString());
                        ip.setString(3, row.name() == null ? "" : row.name());
                        ip.setLong(4, row.firstSeen());
                        ip.setLong(5, row.lastSeen());
                        ip.addBatch();
                        ips++;
                    }
                }
                ps.executeBatch();
                ip.executeBatch();
            }
            connection.commit();
        } catch (SQLException e) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
            }
            plugin.getLogger().warning("importHistory: " + e.getMessage());
        } finally {
            try {
                connection.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
        return new ImportResult(rows.size(), inserted, ips);
    }

    public record ImportResult(int players, int inserted, int ips) {
    }

    // ------------------------------------------------------------------
    //  Sesiones, muertes, chats, comandos
    // ------------------------------------------------------------------

    public synchronized long openSession(UUID uuid, String name, long at, String address) {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO sessions(uuid,name,joined,left_at,address) VALUES(?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setLong(3, at);
            ps.setLong(4, 0L);
            ps.setString(5, address == null ? "" : address);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("openSession: " + e.getMessage());
            return -1;
        }
    }

    public synchronized void closeSession(long id, long at) {
        if (id <= 0) return;
        exec("UPDATE sessions SET left_at=? WHERE id=?", at, id);
    }

    public synchronized void addDeath(UUID uuid, String name, String cause, String killer,
                                       String killerUuid, String world, double x, double y, double z,
                                       String inventory) {
        exec("INSERT INTO deaths(uuid,name,cause,killer,killer_uuid,world,x,y,z,at,inventory) " +
                        "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                uuid.toString(), name, cause, killer, killerUuid, world, x, y, z,
                System.currentTimeMillis(), inventory);
        trim("deaths", uuid, plugin.cfg().keepDeaths());
    }

    public synchronized void addChat(UUID uuid, String name, String message, String channel) {
        exec("INSERT INTO chats(uuid,name,message,channel,at) VALUES(?,?,?,?,?)",
                uuid.toString(), name, message, channel, System.currentTimeMillis());
        trim("chats", uuid, plugin.cfg().keepChats());
    }

    public synchronized void addCommand(UUID uuid, String name, String command) {
        exec("INSERT INTO commands_log(uuid,name,command,at) VALUES(?,?,?,?)",
                uuid.toString(), name, command, System.currentTimeMillis());
        trim("commands_log", uuid, plugin.cfg().keepCommands());
    }

    public synchronized void addSuspicion(UUID uuid, String name, String signal, int weight, String detail) {
        exec("INSERT INTO suspicion(uuid,name,signal,weight,detail,at) VALUES(?,?,?,?,?,?)",
                uuid.toString(), name, signal, weight, detail, System.currentTimeMillis());
    }

    public synchronized List<Map<String, Object>> deaths(UUID uuid, int limit) {
        if (uuid == null) {
            return query("SELECT * FROM deaths ORDER BY at DESC LIMIT ?", limit);
        }
        return query("SELECT * FROM deaths WHERE uuid=? ORDER BY at DESC LIMIT ?", uuid.toString(), limit);
    }

    public synchronized List<Map<String, Object>> chats(UUID uuid, int limit) {
        return query("SELECT * FROM chats WHERE uuid=? ORDER BY at DESC LIMIT ?", uuid.toString(), limit);
    }

    public synchronized List<Map<String, Object>> commands(UUID uuid, int limit) {
        return query("SELECT * FROM commands_log WHERE uuid=? ORDER BY at DESC LIMIT ?", uuid.toString(), limit);
    }

    public synchronized List<Map<String, Object>> sessions(UUID uuid, int limit) {
        return query("SELECT * FROM sessions WHERE uuid=? ORDER BY joined DESC LIMIT ?", uuid.toString(), limit);
    }

    /** Segundos de la sesion abierta del jugador, o null si no hay. */
    public synchronized Integer sessionSeconds(UUID uuid) {
        Map<String, Object> row = queryOne(
                "SELECT joined FROM sessions WHERE uuid=? AND left_at=0 ORDER BY joined DESC LIMIT 1",
                uuid.toString());
        if (row == null) return null;
        long joined = ((Number) row.getOrDefault("joined", 0)).longValue();
        if (joined <= 0) return null;
        return (int) Math.max(0, (System.currentTimeMillis() - joined) / 1000);
    }

    public synchronized List<Map<String, Object>> suspicionFor(UUID uuid, int limit) {
        return query("SELECT * FROM suspicion WHERE uuid=? ORDER BY at DESC LIMIT ?", uuid.toString(), limit);
    }

    public synchronized List<Map<String, Object>> suspicionRecent(int limit) {
        return query("SELECT * FROM suspicion ORDER BY at DESC LIMIT ?", limit);
    }

    public synchronized List<Map<String, Object>> suspicionTop(int limit) {
        return query("""
            SELECT uuid, MAX(name) AS name, COUNT(*) AS events, SUM(weight) AS score, MAX(at) AS at
            FROM suspicion GROUP BY uuid ORDER BY score DESC LIMIT ?
            """, limit);
    }

    public synchronized int suspiciousPlayers() {
        Map<String, Object> row = queryOne(
                "SELECT COUNT(DISTINCT uuid) AS c FROM suspicion WHERE at > ?",
                System.currentTimeMillis() - 7L * 24 * 3600 * 1000);
        return row == null ? 0 : ((Number) row.getOrDefault("c", 0)).intValue();
    }

    public synchronized long count(String table) {
        if (!List.of("players", "deaths", "chats", "commands_log", "sessions",
                "suspicion", "migrations", "metrics", "ips").contains(table)) {
            return 0;
        }
        Map<String, Object> row = queryOne("SELECT COUNT(*) AS c FROM " + table);
        return row == null ? 0 : ((Number) row.getOrDefault("c", 0)).longValue();
    }

    private void trim(String table, UUID uuid, int keep) {
        exec("DELETE FROM " + table + " WHERE uuid=? AND id NOT IN (" +
                "SELECT id FROM " + table + " WHERE uuid=? ORDER BY id DESC LIMIT ?)",
                uuid.toString(), uuid.toString(), keep);
    }

    // ------------------------------------------------------------------
    //  Monitor: metricas, IPs y geolocalizacion
    // ------------------------------------------------------------------

    public synchronized void recordIp(String ip, UUID uuid, String name) {
        if (ip == null || ip.isBlank() || uuid == null) return;
        long now = System.currentTimeMillis();
        exec("""
            INSERT INTO ips(ip,uuid,name,first_seen,last_seen,joins) VALUES(?,?,?,?,?,1)
            ON CONFLICT(ip,uuid) DO UPDATE SET
                name=excluded.name,
                last_seen=excluded.last_seen,
                joins=ips.joins+1
            """, ip, uuid.toString(), name, now, now);
    }

    public synchronized List<Map<String, Object>> ipRows(int limit) {
        return query("""
            SELECT i.ip, i.uuid, i.name, i.first_seen, i.last_seen, i.joins,
                   g.status AS geo_status, g.country, g.country_code, g.region,
                   g.city, g.isp, g.asn, g.lat, g.lon, g.proxy, g.hosting, g.at AS geo_at,
                   g.attempts AS geo_attempts
            FROM ips i LEFT JOIN geo g ON g.ip = i.ip
            ORDER BY i.last_seen DESC LIMIT ?
            """, limit);
    }

    /**
     * IPs por geolocalizar: nuevas, con cache vieja o con error y reintento disponible.
     *
     * @param resolvedBefore corte de cache para las IPs ya resueltas
     * @param retryBefore    corte para reintentar las que fallaron
     * @param maxAttempts    intentos maximos para una IP con error
     */
    public synchronized List<String> geoPending(long resolvedBefore, long retryBefore,
                                                int maxAttempts) {
        return query("""
            SELECT DISTINCT i.ip FROM ips i LEFT JOIN geo g ON g.ip = i.ip
            WHERE g.ip IS NULL
               OR (g.status = 'ok' AND g.at < ?)
               OR (g.status <> 'ok' AND g.at < ? AND COALESCE(g.attempts, 0) < ?)
            ORDER BY i.last_seen DESC LIMIT 40
            """, resolvedBefore, retryBefore, maxAttempts)
                .stream().map(r -> String.valueOf(r.get("ip"))).toList();
    }

    public synchronized void saveGeo(String ip, String status, String country, String countryCode,
                                     String region, String city, String isp, String asn,
                                     double lat, double lon, boolean proxy, boolean hosting,
                                     int attempts) {
        exec("""
            INSERT INTO geo(ip,status,country,country_code,region,city,isp,asn,lat,lon,proxy,hosting,at,attempts)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(ip) DO UPDATE SET
                status=excluded.status, country=excluded.country,
                country_code=excluded.country_code, region=excluded.region,
                city=excluded.city, isp=excluded.isp, asn=excluded.asn,
                lat=excluded.lat, lon=excluded.lon, proxy=excluded.proxy,
                hosting=excluded.hosting, at=excluded.at, attempts=excluded.attempts
            """, ip, status, country, countryCode, region, city, isp, asn,
                lat, lon, proxy ? 1 : 0, hosting ? 1 : 0, System.currentTimeMillis(), attempts);
    }

    public synchronized int countIps() {
        Map<String, Object> row = queryOne("SELECT COUNT(DISTINCT ip) AS c FROM ips");
        return row == null ? 0 : ((Number) row.getOrDefault("c", 0)).intValue();
    }

    public synchronized void addMetric(long at, double tps1, double tps5, double tps15,
                                       double cpu, double sysCpu, long ramUsed, long ramMax,
                                       long sysUsed, long sysMax, int players, double ping) {
        exec("""
            INSERT OR REPLACE INTO metrics(at,tps1,tps5,tps15,cpu,sys_cpu,ram_used,ram_max,
                sys_used,sys_max,players,ping) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            """, at, tps1, tps5, tps15, cpu, sysCpu, ramUsed, ramMax,
                sysUsed, sysMax, players, ping);
    }

    /** Ultimas muestras del periodo, en orden cronologico (no las mas viejas). */
    public synchronized List<Map<String, Object>> metricsSince(long since, int limit) {
        return query("SELECT * FROM (SELECT * FROM metrics WHERE at >= ? "
                + "ORDER BY at DESC LIMIT ?) ORDER BY at ASC", since, limit);
    }

    public synchronized void pruneMetrics(long cut) {
        exec("DELETE FROM metrics WHERE at < ?", cut);
    }

    // ------------------------------------------------------------------
    //  Migraciones
    // ------------------------------------------------------------------

    public synchronized void createJob(String id, UUID from, String fromName, UUID to, String toName,
                                       String operator, String stepsJson) {
        exec("INSERT INTO migrations(id,from_uuid,from_name,to_uuid,to_name,state,started,finished,operator,steps,log) " +
                        "VALUES(?,?,?,?,?,'RUNNING',?,0,?,?, '')",
                id, from.toString(), fromName, to.toString(), toName,
                System.currentTimeMillis(), operator, stepsJson);
    }

    public synchronized void updateJob(String id, String state, String stepsJson, String log) {
        exec("UPDATE migrations SET state=?, steps=?, log=? WHERE id=?", state, stepsJson, log, id);
    }

    public synchronized void finishJob(String id, String state, String stepsJson, String log) {
        exec("UPDATE migrations SET state=?, steps=?, log=?, finished=? WHERE id=?",
                state, stepsJson, log, System.currentTimeMillis(), id);
    }

    public synchronized Map<String, Object> job(String id) {
        return queryOne("SELECT * FROM migrations WHERE id=?", id);
    }

    public synchronized List<Map<String, Object>> jobs(int limit) {
        return query("SELECT * FROM migrations ORDER BY started DESC LIMIT ?", limit);
    }

    /**
     * Marca como fallidos los trabajos que quedaron a medias por un reinicio.
     * Sin esto, esas cuentas quedan bloqueadas para siempre: las dos tienen
     * un trabajo en estado RUNNING.
     */
    public synchronized int failStaleJobs() {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE migrations SET state='FAILED', finished=? "
                        + "WHERE state IN ('RUNNING','QUEUED')")) {
            ps.setLong(1, System.currentTimeMillis());
            return ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("failStaleJobs: " + e.getMessage());
            return 0;
        }
    }

    public synchronized Map<String, Object> activeJob(UUID uuid) {
        return queryOne("""
            SELECT * FROM migrations WHERE state IN ('QUEUED','RUNNING')
            AND (from_uuid=? OR to_uuid=?) ORDER BY started DESC LIMIT 1
            """, uuid.toString(), uuid.toString());
    }

    /** Mueve los registros propios del emisor al receptor. */
    public synchronized int moveInternalData(UUID from, UUID to, String toName) {
        int moved = 0;
        for (String sql : List.of(
                "UPDATE deaths SET uuid=?, name=? WHERE uuid=?",
                "UPDATE chats SET uuid=?, name=? WHERE uuid=?",
                "UPDATE commands_log SET uuid=?, name=? WHERE uuid=?",
                "UPDATE suspicion SET uuid=?, name=? WHERE uuid=?",
                "UPDATE sessions SET uuid=?, name=? WHERE uuid=?")) {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, to.toString());
                ps.setString(2, toName);
                ps.setString(3, from.toString());
                moved += ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("moveInternalData: " + e.getMessage());
            }
        }
        return moved;
    }

    public synchronized void mergePlaytime(UUID from, UUID to) {
        Map<String, Object> source = player(from);
        if (source == null) return;
        long extra = ((Number) source.getOrDefault("playtime_ms", 0)).longValue();
        exec("UPDATE players SET playtime_ms=playtime_ms+? WHERE uuid=?", extra, to.toString());
    }

    public synchronized void cleanup(int retentionDays) {
        if (retentionDays <= 0) return;
        long cut = System.currentTimeMillis() - retentionDays * 24L * 3600 * 1000;
        for (String table : List.of("deaths", "chats", "commands_log", "suspicion")) {
            exec("DELETE FROM " + table + " WHERE at < ?", cut);
        }
        exec("DELETE FROM sessions WHERE joined < ?", cut);
    }

    // ------------------------------------------------------------------
    //  SQL helpers
    // ------------------------------------------------------------------

    private void exec(String sql, Object... args) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            bind(ps, args);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("SQL error: " + e.getMessage());
        }
    }

    private List<Map<String, Object>> query(String sql, Object... args) {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(row(rs));
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("SQL error: " + e.getMessage());
        }
        return out;
    }

    private Map<String, Object> queryOne(String sql, Object... args) {
        List<Map<String, Object>> rows = query(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            ps.setObject(i + 1, args[i]);
        }
    }

    private static Map<String, Object> row(ResultSet rs) throws SQLException {
        Map<String, Object> map = new LinkedHashMap<>();
        var meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            map.put(meta.getColumnLabel(i), rs.getObject(i));
        }
        return map;
    }
}
