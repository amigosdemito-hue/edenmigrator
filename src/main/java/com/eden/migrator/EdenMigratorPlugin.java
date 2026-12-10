package com.eden.migrator;

import com.eden.migrator.data.Database;
import com.eden.migrator.data.HistoryScanner;
import com.eden.migrator.data.ProfileService;
import com.eden.migrator.data.SuspicionService;
import com.eden.migrator.command.MainCommand;
import com.eden.migrator.listener.GuardListener;
import com.eden.migrator.listener.TrackerListener;
import com.eden.migrator.migrate.MigrationService;
import com.eden.migrator.monitor.GeoService;
import com.eden.migrator.monitor.MonitorService;
import com.eden.migrator.web.PanelServer;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.bukkit.plugin.java.JavaPlugin;

public final class EdenMigratorPlugin extends JavaPlugin {

    public static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private static EdenMigratorPlugin instance;

    private Config config;
    private Database database;
    private ProfileService profiles;
    private HistoryScanner history;
    private SuspicionService suspicion;
    private MigrationService migrations;
    private MonitorService monitor;
    private GeoService geo;
    private PanelServer panel;

    public static EdenMigratorPlugin get() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        getDataFolder().mkdirs();

        config = new Config(this);
        database = new Database(this);
        try {
            database.open();
        } catch (Exception e) {
            getLogger().severe("No se pudo abrir la base de datos: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        int stale = database.failStaleJobs();
        if (stale > 0) {
            getLogger().warning("Se marcaron " + stale
                    + " migracion(es) interrumpida(s) como fallidas para liberar las cuentas.");
        }

        profiles = new ProfileService(this);
        history = new HistoryScanner(this);
        suspicion = new SuspicionService(this);
        migrations = new MigrationService(this);

        geo = new GeoService(this);
        geo.start();
        monitor = new MonitorService(this);
        monitor.start();

        // Recupera las cuentas que ya existian antes de instalar el plugin.
        if (config.historyScanOnStart()) history.startIfDue();

        getServer().getPluginManager().registerEvents(new TrackerListener(this), this);

        // Actualiza el inventario visible del panel cada minuto, sin esperar a que
        // el jugador salga del servidor.
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (var player : getServer().getOnlinePlayers()) profiles.snapshot(player);
        }, 20L * 30, 20L * 60);

        // Registra las IPs de quien ya estaba conectado (recarga del plugin).
        getServer().getScheduler().runTask(this, () -> {
            for (var player : getServer().getOnlinePlayers()) {
                geo.track(MonitorService.address(player), player.getUniqueId(), player.getName());
            }
        });
        getServer().getPluginManager().registerEvents(new GuardListener(this), this);

        var cmd = getCommand("edenmigrator");
        if (cmd != null) {
            MainCommand handler = new MainCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        panel = new PanelServer(this);
        panel.start();

        String scheme = "off".equals(config.httpsMode()) ? "http://" : "https://";
        getLogger().info("EdenMigrator listo. Panel: " + scheme + config.bind() + ":" + config.port()
                + (config.publicUrl().isBlank() ? "" : " · " + config.publicUrl()));
    }

    @Override
    public void onDisable() {
        if (panel != null) panel.stop();
        if (history != null) history.stop();
        if (monitor != null) monitor.stop();
        if (geo != null) geo.stop();
        if (migrations != null) migrations.shutdown();
        if (database != null) database.close();
        instance = null;
    }

    public void reloadAll() {
        config.reload();
        if (geo != null) {
            geo.stop();
            geo.start();
        }
        if (monitor != null) {
            monitor.stop();
            monitor.start();
        }
        if (panel != null) {
            panel.stop();
            panel = new PanelServer(this);
            panel.start();
        }
    }

    public Config cfg() { return config; }
    public Database db() { return database; }
    public ProfileService profiles() { return profiles; }
    public HistoryScanner history() { return history; }
    public SuspicionService suspicion() { return suspicion; }
    public MigrationService migrations() { return migrations; }
    public MonitorService monitor() { return monitor; }
    public GeoService geo() { return geo; }
    public PanelServer panel() { return panel; }
}
