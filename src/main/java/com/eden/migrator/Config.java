package com.eden.migrator;

import com.eden.migrator.adapter.PluginSpec;
import org.bukkit.configuration.file.FileConfiguration;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lectura central de config.yml. */
public final class Config {

    private final EdenMigratorPlugin plugin;

    private String bind;
    private int port;
    private String token;
    private String httpsMode;
    private String publicHost;
    private String keystore;
    private String keystorePassword;
    private String brand;
    private String subtitle;
    private int freezeTimeout;
    private boolean backup;
    private boolean referenceRewrite;
    private int referenceLimitMb;
    private boolean economyViaVault;
    private boolean migrateInternalDb;
    private String kickMessage;
    private int chatWindow;
    private int chatMax;
    private int commandWindow;
    private int commandMax;
    private int rejoinWindow;
    private int rejoinMax;
    private int blockWindow;
    private int blockMax;
    private int alertWeight;
    private int keepDeaths;
    private int keepChats;
    private int keepCommands;
    private int retentionDays;
    private int monitorInterval;
    private int monitorHistoryHours;
    private boolean geoEnabled;
    private String geoEndpoint;
    private int geoCacheDays;
    private int geoRateLimit;
    private int geoRetryMinutes;
    private int geoMaxAttempts;
    private boolean historyEnabled;
    private boolean historyScanOnStart;
    private int historyRescanHours;
    private boolean historyLogs;
    private int historyMaxLogs;
    private boolean historyDatabases;

    public Config(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();
        bind = c.getString("panel.bind", "127.0.0.1");
        port = c.getInt("panel.port", 8099);
        token = c.getString("panel.token", "");
        httpsMode = normalizeHttps(c.get("panel.https"));
        publicHost = c.getString("panel.public-host", "");
        keystore = c.getString("panel.keystore", "");
        keystorePassword = c.getString("panel.keystore-password", "");
        brand = c.getString("panel.brand", "EDEN MIGRATOR");
        subtitle = c.getString("panel.subtitle", "Panel de migracion y control");

        if (token == null || token.isBlank()) {
            token = generateToken();
            c.set("panel.token", token);
            plugin.saveConfig();
            plugin.getLogger().warning("Panel token generado. Revisa panel.token en config.yml.");
        }

        freezeTimeout = Math.max(5, c.getInt("migration.freeze-timeout-seconds", 90));
        backup = c.getBoolean("migration.backup", true);
        referenceRewrite = c.getBoolean("migration.reference-rewrite", false);
        referenceLimitMb = Math.max(1, c.getInt("migration.reference-scan-limit-mb", 8));
        economyViaVault = c.getBoolean("migration.economy-via-vault", false);
        migrateInternalDb = c.getBoolean("migration.migrate-internal-db", true);
        kickMessage = c.getString("migration.kick-message",
                "<red>Migracion de datos en curso.</red> <gray>Vuelve en unos minutos.</gray>");

        chatWindow = Math.max(1, c.getInt("suspicion.chat-window-seconds", 10));
        chatMax = Math.max(1, c.getInt("suspicion.chat-max-messages", 8));
        commandWindow = Math.max(1, c.getInt("suspicion.command-window-seconds", 10));
        commandMax = Math.max(1, c.getInt("suspicion.command-max-messages", 12));
        rejoinWindow = Math.max(5, c.getInt("suspicion.rejoin-window-seconds", 120));
        rejoinMax = Math.max(1, c.getInt("suspicion.rejoin-max", 5));
        blockWindow = Math.max(1, c.getInt("suspicion.block-window-seconds", 3));
        blockMax = Math.max(5, c.getInt("suspicion.block-max-breaks", 40));
        alertWeight = Math.max(1, c.getInt("suspicion.alert-weight", 6));

        keepDeaths = Math.max(20, c.getInt("status.keep-deaths", 200));
        keepChats = Math.max(100, c.getInt("status.keep-chats", 3000));
        keepCommands = Math.max(100, c.getInt("status.keep-commands", 3000));
        retentionDays = Math.max(0, c.getInt("status.retention-days", 120));

        monitorInterval = Math.min(60, Math.max(2, c.getInt("monitor.interval-seconds", 5)));
        monitorHistoryHours = Math.min(168, Math.max(1, c.getInt("monitor.history-hours", 24)));
        geoEnabled = c.getBoolean("monitor.geo.enabled", true);
        geoEndpoint = c.getString("monitor.geo.endpoint", "http://ip-api.com/json/{ip}?fields=status,country,countryCode,regionName,city,isp,as,lat,lon,proxy,hosting");
        geoCacheDays = Math.max(1, c.getInt("monitor.geo.cache-days", 30));
        geoRateLimit = Math.min(45, Math.max(1, c.getInt("monitor.geo.requests-per-minute", 40)));
        geoRetryMinutes = Math.max(1, c.getInt("monitor.geo.retry-minutes", 15));
        geoMaxAttempts = Math.max(1, c.getInt("monitor.geo.max-attempts", 5));

        historyEnabled = c.getBoolean("history.enabled", true);
        historyScanOnStart = c.getBoolean("history.scan-on-start", true);
        historyRescanHours = Math.max(0, c.getInt("history.rescan-hours", 6));
        historyLogs = c.getBoolean("history.read-logs", true);
        historyMaxLogs = Math.max(0, c.getInt("history.max-log-files", 800));
        historyDatabases = c.getBoolean("history.read-plugin-databases", true);
    }

    private static String generateToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }

    public String bind() { return bind; }
    public int port() { return port; }
    public String token() { return token; }
    /** auto = certificado propio; proxy = el subdominio termina el HTTPS; off = HTTP. */
    public String httpsMode() { return httpsMode; }
    public boolean https() { return "auto".equals(httpsMode); }
    public String publicHost() { return publicHost; }
    public String keystore() { return keystore; }
    public String keystorePassword() { return keystorePassword; }

    /** Direccion publica del panel, o vacia si no hay subdominio configurado. */
    public String publicUrl() {
        String host = publicHost == null ? "" : publicHost.trim();
        if (host.isBlank()) return "";
        if (host.contains("://")) return host;
        boolean proxy = "proxy".equals(httpsMode);
        String scheme = "off".equals(httpsMode) ? "http" : "https";
        // Con proxy el host usa 443. Sin proxy hay que indicar el puerto.
        boolean standard = proxy
                || ("https".equals(scheme) && port == 443)
                || ("http".equals(scheme) && port == 80);
        return scheme + "://" + host + (standard ? "" : ":" + port);
    }

    /** Acepta true/false de configs viejas y los modos auto, proxy y off. */
    private static String normalizeHttps(Object value) {
        String text = value == null ? "" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        return switch (text) {
            case "proxy", "reverso", "reverse", "subdominio", "subdomain" -> "proxy";
            case "off", "false", "no", "http", "ninguno" -> "off";
            default -> "auto";
        };
    }
    public String brand() { return brand; }
    public String subtitle() { return subtitle; }
    public int freezeTimeout() { return freezeTimeout; }
    public boolean backup() { return backup; }
    public boolean referenceRewrite() { return referenceRewrite; }
    public int referenceLimitMb() { return referenceLimitMb; }
    public boolean economyViaVault() { return economyViaVault; }
    public boolean migrateInternalDb() { return migrateInternalDb; }
    public String kickMessage() { return kickMessage; }
    public int chatWindow() { return chatWindow; }
    public int chatMax() { return chatMax; }
    public int commandWindow() { return commandWindow; }
    public int commandMax() { return commandMax; }
    public int rejoinWindow() { return rejoinWindow; }
    public int rejoinMax() { return rejoinMax; }
    public int blockWindow() { return blockWindow; }
    public int blockMax() { return blockMax; }
    public int alertWeight() { return alertWeight; }
    public int keepDeaths() { return keepDeaths; }
    public int keepChats() { return keepChats; }
    public int keepCommands() { return keepCommands; }
    public int retentionDays() { return retentionDays; }
    public int monitorInterval() { return monitorInterval; }
    public int monitorHistoryHours() { return monitorHistoryHours; }
    public boolean geoEnabled() { return geoEnabled; }
    public String geoEndpoint() { return geoEndpoint; }
    public int geoCacheDays() { return geoCacheDays; }
    public int geoRateLimit() { return geoRateLimit; }
    public int geoRetryMinutes() { return geoRetryMinutes; }
    public int geoMaxAttempts() { return geoMaxAttempts; }
    public boolean historyEnabled() { return historyEnabled; }
    public boolean historyScanOnStart() { return historyScanOnStart; }
    public int historyRescanHours() { return historyRescanHours; }
    public boolean historyLogs() { return historyLogs; }
    public int historyMaxLogs() { return historyMaxLogs; }
    public boolean historyDatabases() { return historyDatabases; }

    /** true si el plugin externo esta activo en config.yml. */
    public boolean pluginEnabled(String id) {
        return plugin.getConfig().getBoolean("plugins." + id + ".enabled", true);
    }

    /** Plugins propios definidos en plugins.extra. */
    public List<PluginSpec> extraPlugins() {
        List<PluginSpec> out = new ArrayList<>();
        for (Map<?, ?> map : plugin.getConfig().getMapList("plugins.extra")) {
            String id = text(map.get("id"));
            if (id.isBlank()) continue;
            if (!bool(map.get("enabled"), true)) continue;
            String folder = text(map.get("folder"));
            String file = text(map.get("file"));
            if (file.isBlank()) file = "{uuid}.yml";
            String label = text(map.get("label"));
            if (label.isBlank()) label = id;
            PluginSpec.Key key = "name".equalsIgnoreCase(text(map.get("key")))
                    ? PluginSpec.Key.NAME : PluginSpec.Key.UUID;
            String type = text(map.get("type")).toLowerCase(Locale.ROOT);
            String database = text(map.get("database"));
            if (database.isBlank()) database = id;
            String prefix = text(map.get("table-prefix"));

            PluginSpec.Kind kind;
            List<String> paths;
            PluginSpec.SqlOptions sql = null;
            switch (type) {
                case "yaml" -> {
                    kind = PluginSpec.Kind.SHARED_YAML;
                    paths = List.of(folder + "/" + file);
                }
                case "sqlite" -> {
                    kind = PluginSpec.Kind.SQL;
                    paths = List.of(folder + "/" + file);
                    sql = new PluginSpec.SqlOptions(database, prefix, null, null, null);
                }
                case "mysql" -> {
                    kind = PluginSpec.Kind.SQL;
                    paths = List.of();
                    sql = new PluginSpec.SqlOptions(database, prefix, null, null, null);
                }
                default -> {
                    kind = PluginSpec.Kind.FILE;
                    paths = List.of(folder + "/" + file);
                }
            }
            if (folder.isBlank() && kind != PluginSpec.Kind.SQL) continue;
            out.add(new PluginSpec(id, label, "", kind, paths, key,
                    "Personalizado en config.yml.", sql));
        }
        return out;
    }

    /** Ajustes de una base MySQL. null si no esta activa. */
    public DatabaseSettings database(String name) {
        if (name == null || name.isBlank()) return null;
        String base = "databases." + name + ".";
        if (!plugin.getConfig().getBoolean(base + "enabled", false)) return null;
        return new DatabaseSettings(
                plugin.getConfig().getString(base + "host", "127.0.0.1"),
                Math.max(1, plugin.getConfig().getInt(base + "port", 3306)),
                plugin.getConfig().getString(base + "database", name),
                plugin.getConfig().getString(base + "user", "root"),
                plugin.getConfig().getString(base + "password", ""),
                plugin.getConfig().getString(base + "table-prefix", ""));
    }

    public record DatabaseSettings(String host, int port, String database, String user,
                                   String password, String tablePrefix) {
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean b) return b;
        if (value == null) return fallback;
        return Boolean.parseBoolean(String.valueOf(value));
    }
}
