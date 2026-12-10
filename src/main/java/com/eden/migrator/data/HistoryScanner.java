package com.eden.migrator.data;

import com.eden.migrator.EdenMigratorPlugin;
import com.eden.migrator.util.Util;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.sqlite.SQLiteConfig;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Lee el servidor completo al arrancar y recupera cuentas que existian antes
 * de instalar el plugin: datos de jugador, estadisticas, Essentials, otros
 * plugins, bases SQLite y los registros de consola.
 */
public final class HistoryScanner {

    /** Cuenta recuperada de los archivos del servidor. */
    public record Legacy(UUID uuid, String name, long firstSeen, long lastSeen,
                         long playtimeMs, String address, String source,
                         String inventory, String enderchest) {
    }

    private static final Pattern FILE_UUID = Pattern.compile(
            "^([0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12})$");
    private static final Pattern NAMED_UUID = Pattern.compile(
            "UUID of player (\\S{1,32}) is ([0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12})");
    private static final Pattern PROFILE = Pattern.compile(
            "\\[id=([0-9a-fA-F-]{36}),name=([^,\\]]{1,32})");
    private static final Pattern LOGIN = Pattern.compile(
            "(\\S{1,32})\\[/([0-9a-fA-F:.]{3,45}):\\d+] logged in with entity id");
    private static final Pattern JOINED = Pattern.compile(
            ": ([A-Za-z0-9_.]{1,32}) joined the game");
    private static final Pattern LOG_TIME = Pattern.compile("^\\[(\\d{2}):(\\d{2}):(\\d{2})]");
    private static final Pattern LOG_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");
    private static final Pattern IP_TEXT = Pattern.compile(
            "(?<!\\d)(\\d{1,3}(?:\\.\\d{1,3}){3})(?!\\d)");
    private static final Pattern UUID_ANY = Pattern.compile(
            "([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})");

    private static final List<String> PROFILE_NAME_KEYS = List.of(
            "last-account-name", "lastaccountname", "lastknownname", "playername",
            "player-name", "username", "user-name", "name", "displayname", "display-name",
            "last_name", "lastname");
    private static final Set<String> PROFILE_TIME_KEYS = Set.of(
            "last-seen", "lastseen", "last-login", "lastlogin", "last-played", "lastplayed",
            "last-connection", "lastconnection", "last_online", "lastonline",
            "logout", "last-logout", "lastlogout", "login");

    /** Sube cuando el escaneo aprende datos nuevos (por ejemplo inventarios). */
    private static final String SCAN_VERSION = "3";

    private final EdenMigratorPlugin plugin;
    private final Map<UUID, Entry> found = new ConcurrentHashMap<>();

    private volatile boolean running;
    private volatile boolean stopping;
    private volatile String phase = "en espera";
    private volatile int files;
    private volatile int inserted;
    private volatile int inventories;
    private volatile int scans;
    private volatile long total;
    private volatile long startedAt;
    private volatile long finishedAt;
    private volatile String error = "";

    public HistoryScanner(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
        this.total = parseLong(plugin.db().meta("history.lastTotal"));
        this.finishedAt = parseLong(plugin.db().meta("history.lastScan"));
        this.scans = (int) parseLong(plugin.db().meta("history.scans"));
        this.inserted = (int) parseLong(plugin.db().meta("history.lastInserted"));
    }

    // ------------------------------------------------------------------
    //  Control
    // ------------------------------------------------------------------

    /** Arranca solo si toca: primera vez o tras las horas configuradas. */
    /** Evita escribir en la base si el plugin se apaga a mitad del escaneo. */
    public void stop() {
        stopping = true;
    }

    public void startIfDue() {
        if (!plugin.cfg().historyEnabled() || running) return;
        long last = parseLong(plugin.db().meta("history.lastScan"));
        long hours = plugin.cfg().historyRescanHours();
        boolean outdated = !SCAN_VERSION.equals(plugin.db().meta("history.scanVersion"));
        if (!outdated && last > 0 && hours > 0
                && System.currentTimeMillis() - last < hours * 3600_000L) {
            plugin.getLogger().info("Historial del servidor ya escaneado. Siguiente pasada en "
                    + hours + " h (history.rescan-hours).");
            return;
        }
        start();
    }

    /** Fuerza un escaneo. Debe llamarse desde el hilo principal. */
    public void start() {
        if (!plugin.cfg().historyEnabled()) {
            plugin.getLogger().warning("El escaneo de historial esta desactivado en config.yml.");
            return;
        }
        if (running) return;
        stopping = false;
        running = true;
        error = "";
        files = 0;
        inserted = 0;
        inventories = 0;
        startedAt = System.currentTimeMillis();
        finishedAt = 0;
        phase = "preparando";
        found.clear();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, this::runScan);
    }

    private void runScan() {
        long begin = System.currentTimeMillis();
        try {
            File root = serverRoot();
            if (root == null || !root.isDirectory()) {
                error = "No encuentro la carpeta del servidor (" + root + ").";
                plugin.getLogger().warning("Historial: " + error);
                return;
            }
            plugin.getLogger().info("Historial: leyendo " + root.getAbsolutePath());
            phase = "archivos raiz";
            scanRootFiles(root);
            phase = "mundos";
            scanWorlds(root);
            phase = "Essentials";
            scanEssentials();
            phase = "otros plugins";
            scanPluginProfiles();
            if (plugin.cfg().historyDatabases()) {
                phase = "bases de datos";
                scanPluginDatabases();
            }
            if (plugin.cfg().historyLogs()) {
                phase = "registros";
                scanLogs(root);
            }

            if (stopping) return;
            phase = "guardando";
            List<Legacy> rows = snapshot();
            Database.ImportResult result = plugin.db().importHistory(rows);
            inserted = result.inserted();
            total = plugin.db().countPlayers();
            scans++;
            finishedAt = System.currentTimeMillis();
            plugin.db().setMeta("history.lastScan", String.valueOf(finishedAt));
            plugin.db().setMeta("history.lastTotal", String.valueOf(total));
            plugin.db().setMeta("history.lastInserted", String.valueOf(inserted));
            plugin.db().setMeta("history.scans", String.valueOf(scans));
            plugin.db().setMeta("history.scanVersion", SCAN_VERSION);
            plugin.getLogger().info("Historial del servidor: " + rows.size()
                    + " cuentas encontradas (" + inserted + " nuevas), "
                    + result.ips() + " IPs y " + files + " archivos en "
                    + ((finishedAt - begin) / 1000) + " s. Total en el panel: " + total + ".");
        } catch (Throwable t) {
            error = String.valueOf(t.getMessage());
            plugin.getLogger().warning("Historial del servidor: " + t);
        } finally {
            if (finishedAt == 0) finishedAt = System.currentTimeMillis();
            phase = "terminado";
            running = false;
        }
    }

    // ------------------------------------------------------------------
    //  Estado para el panel
    // ------------------------------------------------------------------

    public JsonObject status() {
        JsonObject out = new JsonObject();
        out.addProperty("enabled", plugin.cfg().historyEnabled());
        out.addProperty("running", running);
        out.addProperty("phase", phase);
        out.addProperty("files", files);
        out.addProperty("found", found.size());
        out.addProperty("inserted", inserted);
        out.addProperty("inventories", inventories);
        out.addProperty("total", total);
        out.addProperty("scans", scans);
        out.addProperty("started_at", startedAt);
        out.addProperty("last_scan", finishedAt);
        out.addProperty("error", error);
        return out;
    }

    // ------------------------------------------------------------------
    //  Archivos de la raiz
    // ------------------------------------------------------------------

    private File serverRoot() {
        try {
            File container = Bukkit.getWorldContainer();
            if (container != null && container.isDirectory()) return container.getAbsoluteFile();
        } catch (Throwable ignored) {
        }
        File plugins = plugin.getDataFolder().getAbsoluteFile().getParentFile();
        return plugins == null ? null : plugins.getParentFile();
    }

    private File pluginsDir() {
        File root = serverRoot();
        return root == null ? new File("plugins") : new File(root, "plugins");
    }

    private void scanRootFiles(File root) {
        readUsersJson(new File(root, "usercache.json"));
        readUsersJson(new File(root, "usernamecache.json"));
        for (String name : List.of("ops.json", "whitelist.json", "banned-players.json")) {
            readUsersJson(new File(root, name));
        }
    }

    private void readUsersJson(File file) {
        if (!file.isFile()) return;
        files++;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            JsonElement element = JsonParser.parseReader(reader);
            if (element.isJsonObject()) {
                // Formato antiguo: { "Nombre": "uuid", ... }
                for (var entry : element.getAsJsonObject().entrySet()) {
                    if (!entry.getValue().isJsonPrimitive()) continue;
                    UUID uuid = Util.parseUuid(entry.getValue().getAsString());
                    if (uuid != null) {
                        track(uuid, cleanName(entry.getKey()), 0, 0, 0, null, "usercache");
                    }
                }
                return;
            }
            if (!element.isJsonArray()) return;
            for (JsonElement item : element.getAsJsonArray()) {
                if (!item.isJsonObject()) continue;
                JsonObject object = item.getAsJsonObject();
                UUID uuid = Util.parseUuid(text(object, "uuid"));
                if (uuid == null) continue;
                // usercache solo aporta el nombre: su fecha de expiracion no es
                // la ultima conexion real. Las fechas salen de los datos del jugador.
                track(uuid, cleanName(text(object, "name")), 0, 0, 0, null, "usercache");
            }
        } catch (Throwable t) {
            plugin.getLogger().fine("Historial " + file.getName() + ": " + t.getMessage());
        }
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    // ------------------------------------------------------------------
    //  Mundos: datos de jugador, estadisticas y logros
    // ------------------------------------------------------------------

    private void scanWorlds(File root) {
        Set<File> worlds = new LinkedHashSet<>();
        File main = new File(root, "world");
        if (main.isDirectory()) worlds.add(main);
        String levelName = readLevelName(root);
        if (!levelName.isBlank()) {
            File custom = new File(root, levelName);
            if (custom.isDirectory()) worlds.add(custom);
        }
        File[] children = root.listFiles();
        if (children != null) {
            for (File dir : children) {
                if (!dir.isDirectory()) continue;
                if (dir.getName().startsWith("world") || dir.getName().equals(levelName)
                        || new File(dir, "playerdata").isDirectory()
                        || new File(dir, "players/data").isDirectory()) {
                    worlds.add(dir);
                }
            }
        }

        for (File world : worlds) {
            scanPlayerData(new File(world, "playerdata"));
            scanPlayerData(new File(world, "players/data"));
            scanStats(new File(world, "stats"));
            scanStats(new File(world, "players/stats"));
            scanStats(new File(world, "advancements"));
            scanStats(new File(world, "players/advancements"));

            File dimensions = new File(world, "dimensions");
            File[] namespaces = dimensions.listFiles();
            if (namespaces == null) continue;
            for (File namespace : namespaces) {
                File[] dims = namespace.listFiles();
                if (dims == null) continue;
                for (File dim : dims) {
                    scanPlayerData(new File(dim, "playerdata"));
                    scanPlayerData(new File(dim, "players/data"));
                    scanStats(new File(dim, "stats"));
                    scanStats(new File(dim, "players/stats"));
                    walkWorld(dim, 0);
                }
            }

            // Barrido completo del mundo: cualquier carpeta con archivos por uuid
            // (datos de jugador de otros plugins, backups, dimensiones, etc.).
            walkWorld(world, 0);
        }
    }

    private void walkWorld(File dir, int depth) {
        if (stopping || depth > 3) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File file : list) {
            String name = file.getName();
            if (file.isDirectory()) {
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.equals("region") || lower.equals("poi") || lower.equals("entities")
                        || lower.equals("datapacks") || lower.equals("advancements")
                        || lower.equals("stats") || lower.equals("playerdata")
                        || lower.equals("players") || lower.equals("dimensions")) {
                    continue; // ya leidos arriba
                }
                walkWorld(file, depth + 1);
                continue;
            }
            if (!file.isFile() || file.length() > 32L * 1024 * 1024) continue;
            UUID uuid = fileNameUuid(name);
            if (uuid == null) continue;
            files++;
            if (name.endsWith(".dat")) {
                readPlayerNbt(file, uuid);
                continue;
            }
            String body = readSmallText(file, 512 * 1024);
            if (body.isEmpty() || body.indexOf('\0') >= 0) continue;
            track(uuid, profileName(body), 0, profileTime(body), 0, firstIp(body), "world");
        }
    }

    private static String readLevelName(File root) {
        File file = new File(root, "server.properties");
        if (!file.isFile()) return "";
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                if (line.startsWith("level-name=")) {
                    return line.substring("level-name=".length()).trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private void scanPlayerData(File dir) {
        if (!dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File file : list) {
            String name = file.getName();
            if (!file.isFile() || !name.endsWith(".dat") || name.endsWith("_old")) continue;
            UUID uuid = fileNameUuid(name);
            if (uuid == null) continue;
            files++;
            readPlayerNbt(file, uuid);
        }
    }

    private UUID fileNameUuid(String name) {
        int dot = name.indexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot);
        UUID uuid = Util.parseUuid(base);
        if (uuid != null) return uuid;
        Matcher matcher = FILE_UUID.matcher(base);
        return matcher.matches() ? Util.parseUuid(matcher.group(1)) : null;
    }

    /** Lee el .dat del jugador (comprimido o no): fecha, nombre e inventario. */
    private void readPlayerNbt(File file, UUID uuid) {
        try {
            PlayerDataFile.Saved saved = PlayerDataFile.read(file);
            if (saved == null) return;
            long last = saved.lastPlayed() > 0 ? saved.lastPlayed() : file.lastModified();
            String inventory = saved.inventory();
            String enderchest = saved.enderchest();
            if (hasItems(inventory) || hasItems(enderchest)) inventories++;
            track(uuid, cleanName(saved.name()), 0, last, 0, null, "playerdata",
                    inventory, enderchest);
        } catch (Throwable t) {
            plugin.getLogger().fine("Historial " + file.getName() + ": " + t.getMessage());
        }
    }

    private static boolean hasItems(String json) {
        return json != null && json.length() > 2;
    }

    private void scanStats(File dir) {
        if (!dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File file : list) {
            String name = file.getName();
            if (!file.isFile() || !name.endsWith(".json")) continue;
            UUID uuid = fileNameUuid(name);
            if (uuid == null) continue;
            files++;
            long playtime = 0;
            if (dir.getName().equals("stats")) {
                try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                    JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                    JsonObject stats = root.has("stats")
                            ? root.getAsJsonObject("stats") : new JsonObject();
                    JsonObject custom = stats.has("minecraft:custom")
                            ? stats.getAsJsonObject("minecraft:custom") : new JsonObject();
                    long ticks = 0;
                    if (custom.has("minecraft:play_time")) {
                        ticks = custom.get("minecraft:play_time").getAsLong();
                    } else if (custom.has("minecraft:play_one_minute")) {
                        ticks = custom.get("minecraft:play_one_minute").getAsLong();
                    }
                    if (ticks > 0) playtime = ticks * 50L;
                } catch (Throwable ignored) {
                }
            }
            // La fecha del archivo no sirve: el servidor la toca al arrancar.
            // Solo se usa para sumar tiempo jugado; la fecha viene de otras fuentes.
            track(uuid, "", 0, 0, playtime, null, "stats");
        }
    }

    // ------------------------------------------------------------------
    //  Essentials y otros plugins
    // ------------------------------------------------------------------

    private void scanEssentials() {
        File dir = new File(new File(pluginsDir(), "Essentials"), "userdata");
        if (!dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File file : list) {
            String name = file.getName();
            if (!file.isFile() || !(name.endsWith(".yml") || name.endsWith(".yaml"))) continue;
            UUID uuid = fileNameUuid(name);
            if (uuid == null) continue;
            files++;
            String body = readSmallText(file, 512 * 1024);
            if (body.isEmpty()) continue;
            String account = firstMatch(body,
                    "(?mi)^\\s*last-account-name\\s*:\\s*[\"']?([A-Za-z0-9_.]{1,32})");
            String ip = firstIp(body);
            long login = firstNumber(body, "(?mi)^\\s+login\\s*:\\s*(\\d{6,})");
            long logout = firstNumber(body, "(?mi)^\\s+logout\\s*:\\s*(\\d{6,})");
            long last = maxTime(login, logout);
            track(uuid, account, login, last, 0, ip, "essentials");
        }
    }

    private void scanPluginProfiles() {
        File[] plugins = pluginsDir().listFiles();
        if (plugins == null) return;
        for (File pluginDir : plugins) {
            if (!pluginDir.isDirectory() || pluginDir.getName().equals("EdenMigrator")
                    || pluginDir.getName().equals("Essentials")) {
                continue;
            }
            for (String sub : List.of("userdata", "playerdata", "players", "profiles",
                    "accounts", "data", "database", "databases", "users", "storage", "homes")) {
                File dir = new File(pluginDir, sub);
                if (dir.isDirectory()) walkProfiles(dir, 0);
            }
        }
    }

    private void walkProfiles(File dir, int depth) {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File file : list) {
            if (file.isDirectory()) {
                if (depth < 3) walkProfiles(file, depth + 1);
                continue;
            }
            UUID uuid = fileNameUuid(file.getName());
            if (uuid == null) continue;
            files++;
            String body = readSmallText(file, 256 * 1024);
            if (body.isEmpty() || body.indexOf('\0') >= 0) continue;
            String name = profileName(body);
            String ip = firstIp(body);
            long last = profileTime(body);
            track(uuid, name, 0, last, 0, ip, "plugin");
        }
    }

    private static String profileName(String body) {
        for (String key : PROFILE_NAME_KEYS) {
            String quoted = Pattern.quote(key);
            String name = firstMatch(body, "(?mi)^\\s*[\"']?" + quoted + "[\"']?\\s*[:=]\\s*[\"']?([A-Za-z0-9_.]{1,32})");
            if (name.isEmpty()) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("true") || lower.equals("false") || lower.equals("null")
                    || lower.equals("none")) {
                continue;
            }
            if (Util.parseUuid(name) != null) continue;
            return name;
        }
        return "";
    }

    private static long profileTime(String body) {
        long best = 0;
        for (String key : PROFILE_TIME_KEYS) {
            String quoted = Pattern.quote(key);
            Matcher matcher = Pattern.compile("(?mi)^\\s*[\"']?" + quoted
                    + "[\"']?\\s*[:=]\\s*(\\d{6,})").matcher(body);
            while (matcher.find()) {
                best = Math.max(best, millis(parseLong(matcher.group(1))));
            }
        }
        return best;
    }

    private static String readSmallText(File file, int max) {
        try {
            long size = file.length();
            if (size <= 0 || size > max) return "";
            byte[] raw = Files.readAllBytes(file.toPath());
            return new String(raw, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String firstMatch(String body, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(body);
        return matcher.find() ? cleanName(matcher.group(1)) : "";
    }

    private static long firstNumber(String body, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(body);
        return matcher.find() ? millis(parseLong(matcher.group(1))) : 0;
    }

    private static String firstIp(String body) {
        Matcher matcher = Pattern.compile(
                "(?mi)^\\s*[\"']?ip(?:-address|address)?[\"']?\\s*:\\s*[\"']?([0-9a-fA-F:.]{3,45})")
                .matcher(body);
        if (matcher.find()) return cleanIp(matcher.group(1));
        return "";
    }

    // ------------------------------------------------------------------
    //  Bases SQLite de otros plugins (usuarios y ultima conexion)
    // ------------------------------------------------------------------

    private void scanPluginDatabases() {
        File[] plugins = pluginsDir().listFiles();
        if (plugins == null) return;
        for (File pluginDir : plugins) {
            if (!pluginDir.isDirectory() || pluginDir.getName().equals("EdenMigrator")) continue;
            File[] list = pluginDir.listFiles();
            if (list == null) continue;
            for (File file : list) {
                String name = file.getName().toLowerCase(Locale.ROOT);
                if (!file.isFile() || !(name.endsWith(".db") || name.endsWith(".sqlite"))) continue;
                if (file.length() > 1024L * 1024 * 1024) continue;
                files++;
                scanSqlite(file);
            }
        }
    }

    private void scanSqlite(File file) {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        config.setBusyTimeout(2000);
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + file.getAbsolutePath(), config.toProperties())) {
            List<String> tables = new ArrayList<>();
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT name FROM sqlite_master WHERE type='table'")) {
                while (rs.next()) tables.add(rs.getString(1));
            }
            // Todas las tablas: readSqliteUsers solo lee las que tengan columna uuid.
            for (String table : tables) readSqliteUsers(connection, table);
        } catch (Throwable t) {
            plugin.getLogger().fine("Historial SQLite " + file.getName() + ": " + t.getMessage());
        }
    }

    private void readSqliteUsers(Connection connection, String table) {
        Map<String, String> columns = new LinkedHashMap<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA table_info(" + quote(table) + ")")) {
            while (rs.next()) columns.put(rs.getString("name").toLowerCase(Locale.ROOT), rs.getString("name"));
        } catch (Throwable t) {
            return;
        }
        String uuidColumn = null;
        String nameColumn = null;
        String timeColumn = null;
        for (var column : columns.entrySet()) {
            String key = column.getKey();
            if (uuidColumn == null && key.contains("uuid")) uuidColumn = column.getValue();
            if (nameColumn == null && (key.equals("name") || key.equals("username")
                    || key.equals("player") || key.equals("playername")
                    || key.equals("last_name") || key.equals("lastname"))) {
                nameColumn = column.getValue();
            }
            if (timeColumn == null && ((key.contains("last") && (key.contains("seen")
                    || key.contains("login") || key.contains("play")
                    || key.contains("connection") || key.contains("online")))
                    || key.equals("updated_at"))) {
                timeColumn = column.getValue();
            }
        }
        if (uuidColumn == null) return;

        String sql = "SELECT " + quote(uuidColumn)
                + (nameColumn == null ? "" : "," + quote(nameColumn))
                + (timeColumn == null ? "" : "," + quote(timeColumn))
                + " FROM " + quote(table) + " WHERE " + quote(uuidColumn)
                + " IS NOT NULL LIMIT 200000";
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                UUID uuid = uuidFrom(rs.getObject(1));
                if (uuid == null) continue;
                String name = nameColumn == null ? "" : cleanName(rs.getString(2));
                long last = 0;
                if (timeColumn != null) {
                    Object raw = rs.getObject(3);
                    if (raw instanceof Number number) last = millis(number.longValue());
                    else if (raw != null) last = millis(parseLong(String.valueOf(raw)));
                }
                track(uuid, name, 0, last, 0, null, "sqlite");
            }
        } catch (Throwable t) {
            plugin.getLogger().fine("Historial SQLite " + table + ": " + t.getMessage());
        }
    }

    private static UUID uuidFrom(Object raw) {
        if (raw instanceof byte[] bytes && bytes.length == 16) {
            long most = 0;
            long least = 0;
            for (int i = 0; i < 8; i++) most = (most << 8) | (bytes[i] & 0xffL);
            for (int i = 8; i < 16; i++) least = (least << 8) | (bytes[i] & 0xffL);
            return new UUID(most, least);
        }
        return raw == null ? null : Util.parseUuid(String.valueOf(raw));
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    // ------------------------------------------------------------------
    //  Logs de consola
    // ------------------------------------------------------------------

    private void scanLogs(File root) {
        File dir = new File(root, "logs");
        File[] list = dir.listFiles();
        if (list == null) return;
        List<File> logs = new ArrayList<>();
        for (File file : list) {
            String name = file.getName();
            if (file.isFile() && (name.endsWith(".log") || name.endsWith(".log.gz"))) {
                logs.add(file);
            }
        }
        logs.sort(Comparator.comparingLong(File::lastModified));
        int max = plugin.cfg().historyMaxLogs();
        if (max > 0 && logs.size() > max) {
            logs = new ArrayList<>(logs.subList(logs.size() - max, logs.size()));
        }
        for (File file : logs) {
            files++;
            readLog(file);
        }
    }

    private void readLog(File file) {
        String name = file.getName();
        long modified = file.lastModified();
        LocalDate date = dateFromName(name, modified);
        try {
            if (file.length() > 64L * 1024 * 1024) return;
            byte[] raw = Files.readAllBytes(file.toPath());
            if (raw.length < 2) return;
            InputStream stream = raw[0] == 0x1f && raw[1] == (byte) 0x8b
                    ? new GZIPInputStream(new ByteArrayInputStream(raw))
                    : new ByteArrayInputStream(raw);
            String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            stream.close();

            Map<String, UUID> names = new HashMap<>();
            for (String line : text.split("\\r?\\n")) {
                long at = timestamp(line, date, modified);

                Matcher named = NAMED_UUID.matcher(line);
                if (named.find()) {
                    UUID uuid = Util.parseUuid(named.group(2));
                    String player = cleanName(named.group(1));
                    if (uuid != null) {
                        names.put(player.toLowerCase(Locale.ROOT), uuid);
                        track(uuid, player, 0, at, 0, null, "logs");
                    }
                }

                Matcher profile = PROFILE.matcher(line);
                if (profile.find()) {
                    UUID uuid = Util.parseUuid(profile.group(1));
                    String player = cleanName(profile.group(2));
                    if (uuid != null) {
                        names.put(player.toLowerCase(Locale.ROOT), uuid);
                        track(uuid, player, 0, at, 0, null, "logs");
                    }
                }

                Matcher login = LOGIN.matcher(line);
                if (login.find()) {
                    String player = cleanName(login.group(1));
                    String ip = cleanIp(login.group(2));
                    UUID uuid = names.get(player.toLowerCase(Locale.ROOT));
                    if (uuid != null) track(uuid, player, 0, at, 0, ip, "logs");
                } else {
                    Matcher joined = JOINED.matcher(line);
                    if (joined.find()) {
                        String player = cleanName(joined.group(1));
                        UUID uuid = names.get(player.toLowerCase(Locale.ROOT));
                        if (uuid != null) track(uuid, player, 0, at, 0, null, "logs");
                    }
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().fine("Historial log " + file.getName() + ": " + t.getMessage());
        }
    }

    private static LocalDate dateFromName(String name, long modified) {
        Matcher matcher = LOG_DATE.matcher(name);
        if (matcher.find()) {
            try {
                return LocalDate.of(Integer.parseInt(matcher.group(1)),
                        Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
            } catch (Throwable ignored) {
            }
        }
        return java.time.Instant.ofEpochMilli(modified)
                .atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static long timestamp(String line, LocalDate date, long fallback) {
        Matcher matcher = LOG_TIME.matcher(line);
        if (!matcher.find()) return fallback;
        try {
            LocalDateTime moment = LocalDateTime.of(date, LocalTime.of(
                    Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3))));
            return moment.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (Throwable t) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------
    //  Mezcla y utilidades
    // ------------------------------------------------------------------

    private void track(UUID uuid, String name, long firstSeen, long lastSeen,
                       long playtimeMs, String address, String source) {
        track(uuid, name, firstSeen, lastSeen, playtimeMs, address, source, null, null);
    }

    private void track(UUID uuid, String name, long firstSeen, long lastSeen,
                       long playtimeMs, String address, String source,
                       String inventory, String enderchest) {
        if (uuid == null) return;
        String clean = cleanName(name);
        String ip = cleanIp(address);
        long last = millis(lastSeen);
        long first = millis(firstSeen);
        Entry entry = found.computeIfAbsent(uuid, Entry::new);
        if (last > 0 && last >= entry.lastSeen) {
            if (!clean.isEmpty()) entry.name = clean;
            if (!ip.isEmpty()) entry.address = ip;
        } else if (entry.name.isEmpty() && !clean.isEmpty()) {
            entry.name = clean;
        }
        if (!ip.isEmpty() && entry.address.isEmpty()) entry.address = ip;
        if (last > entry.lastSeen) entry.lastSeen = last;
        if (first > 0 && (entry.firstSeen == 0 || first < entry.firstSeen)) entry.firstSeen = first;
        if (playtimeMs > entry.playtime) entry.playtime = playtimeMs;
        if (entry.source.isEmpty()) entry.source = source;
        if (hasItems(inventory)) entry.inventory = inventory;
        if (hasItems(enderchest)) entry.enderchest = enderchest;
    }

    private List<Legacy> snapshot() {
        List<Legacy> out = new ArrayList<>(found.size());
        for (Entry entry : found.values()) {
            out.add(new Legacy(entry.uuid, entry.name, entry.firstSeen, entry.lastSeen,
                    entry.playtime, entry.address, entry.source, entry.inventory,
                    entry.enderchest));
        }
        return out;
    }

    private static String cleanName(String raw) {
        if (raw == null) return "";
        String value = raw.trim().replace("\"", "").replace("'", "");
        if (value.length() > 32) value = value.substring(0, 32);
        return value.matches("[A-Za-z0-9_.]{1,32}") ? value : "";
    }

    private static String cleanIp(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        Matcher matcher = IP_TEXT.matcher(value);
        if (matcher.find()) return matcher.group(1);
        if (value.matches("[0-9a-fA-F:]{3,45}")) return value;
        return "";
    }

    private static long maxTime(Object... values) {
        long best = 0;
        for (Object value : values) best = Math.max(best, millis(value));
        return best;
    }

    /** Acepta milisegundos o segundos y descarta valores que no son fechas. */
    private static long millis(long value) {
        if (value <= 0) return 0;
        if (value < 100_000_000_000L) {
            return value > 1_000_000_000L ? value * 1000 : 0;
        }
        return value;
    }

    private static long millis(Object value) {
        if (value instanceof Number number) return millis(number.longValue());
        if (value instanceof String text) return millis(parseLong(text));
        return 0;
    }

    private static long parseLong(String raw) {
        if (raw == null) return 0;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final class Entry {
        private final UUID uuid;
        private String name = "";
        private String address = "";
        private String source = "";
        private String inventory = "";
        private String enderchest = "";
        private long firstSeen;
        private long lastSeen;
        private long playtime;

        private Entry(UUID uuid) {
            this.uuid = uuid;
        }
    }
}
