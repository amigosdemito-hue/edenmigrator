package com.eden.migrator.monitor;

import com.eden.migrator.EdenMigratorPlugin;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

/**
 * Toma una muestra del servidor cada pocos segundos: TPS, CPU, RAM y ping.
 * Guarda el historial en SQLite y lo mantiene tambien en memoria.
 */
public final class MonitorService {

    private final EdenMigratorPlugin plugin;
    private final Deque<JsonObject> history = new ArrayDeque<>();
    private final long startedAt = System.currentTimeMillis();
    private BukkitTask task;
    private JsonObject last = new JsonObject();

    public MonitorService(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        loadHistory();
        sample();
        long period = Math.max(2, plugin.cfg().monitorInterval()) * 20L;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::sample, period, period);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void loadHistory() {
        history.clear();
        long since = System.currentTimeMillis() - plugin.cfg().monitorHistoryHours() * 3600_000L;
        int max = 1200;
        for (Map<String, Object> row : plugin.db().metricsSince(since, max)) {
            JsonObject point = new JsonObject();
            point.addProperty("at", number(row.get("at")).longValue());
            point.addProperty("tps", round(number(row.get("tps1")).doubleValue(), 2));
            point.addProperty("tps5", round(number(row.get("tps5")).doubleValue(), 2));
            point.addProperty("tps15", round(number(row.get("tps15")).doubleValue(), 2));
            point.addProperty("cpu", round(number(row.get("cpu")).doubleValue(), 1));
            point.addProperty("sys_cpu", round(number(row.get("sys_cpu")).doubleValue(), 1));
            point.addProperty("ram", number(row.get("ram_used")).longValue());
            point.addProperty("ram_max", number(row.get("ram_max")).longValue());
            point.addProperty("sys_used", number(row.get("sys_used")).longValue());
            point.addProperty("sys_max", number(row.get("sys_max")).longValue());
            point.addProperty("ping", round(number(row.get("ping")).doubleValue(), 1));
            point.addProperty("players", number(row.get("players")).intValue());
            history.addLast(point);
        }
    }

    /** Muestra actual. Se ejecuta en el hilo principal. */
    public synchronized void sample() {
        double[] tps = Bukkit.getTPS();
        Runtime runtime = Runtime.getRuntime();
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();

        long ramUsed = heap.getUsed();
        long ramMax = heap.getMax() > 0 ? heap.getMax() : runtime.maxMemory();

        double sysCpu = -1;
        long sysUsed = runtime.totalMemory() - runtime.freeMemory();
        long sysMax = runtime.maxMemory();
        double processCpu = -1;
        try {
            var os = ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
                processCpu = sun.getProcessCpuLoad() * 100.0;
                sysCpu = sun.getCpuLoad() * 100.0;
                if (sun.getTotalMemorySize() > 0) {
                    sysUsed = sun.getTotalMemorySize() - sun.getFreeMemorySize();
                    sysMax = sun.getTotalMemorySize();
                }
            }
        } catch (Throwable ignored) {
        }

        int online = Bukkit.getOnlinePlayers().size();
        long pingSum = 0;
        long pingMax = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            int ping = Math.max(0, player.getPing());
            pingSum += ping;
            pingMax = Math.max(pingMax, ping);
        }
        double pingAvg = online == 0 ? 0 : (double) pingSum / online;

        long at = System.currentTimeMillis();
        JsonObject point = new JsonObject();
        point.addProperty("at", at);
        point.addProperty("tps", round(tps[0], 2));
        point.addProperty("tps5", round(tps[1], 2));
        point.addProperty("tps15", round(tps[2], 2));
        point.addProperty("cpu", round(processCpu, 1));
        point.addProperty("sys_cpu", round(sysCpu, 1));
        point.addProperty("ram", ramUsed);
        point.addProperty("ram_max", ramMax);
        point.addProperty("sys_used", sysUsed);
        point.addProperty("sys_max", sysMax);
        point.addProperty("ping", round(pingAvg, 1));
        point.addProperty("ping_max", pingMax);
        point.addProperty("players", online);
        point.addProperty("max", Bukkit.getMaxPlayers());

        history.addLast(point);
        int keep = 900;
        while (history.size() > keep) history.removeFirst();

        plugin.db().addMetric(at, tps[0], tps[1], tps[2],
                Math.max(0, processCpu), Math.max(0, sysCpu), ramUsed, ramMax,
                sysUsed, sysMax, online, pingAvg);
        if (at % 60_000 < plugin.cfg().monitorInterval() * 1000L) {
            plugin.db().pruneMetrics(at - plugin.cfg().monitorHistoryHours() * 3600_000L);
        }
        last = point;
    }

    /** Estado para el panel: salud, muestras, lista de mundos. */
    public synchronized JsonObject snapshot() {
        JsonObject out = new JsonObject();
        if (last.size() == 0) sample();
        JsonObject point = last;
        double tps = point.get("tps").getAsDouble();
        String health = tps >= 18 ? "ok" : tps >= 15 ? "warn" : "bad";

        out.addProperty("tps", tps);
        out.addProperty("tps5", point.get("tps5").getAsDouble());
        out.addProperty("tps15", point.get("tps15").getAsDouble());
        out.addProperty("cpu", point.get("cpu").getAsDouble());
        out.addProperty("sys_cpu", point.get("sys_cpu").getAsDouble());
        out.addProperty("ram", point.get("ram").getAsLong());
        out.addProperty("ram_max", point.get("ram_max").getAsLong());
        out.addProperty("sys_used", point.get("sys_used").getAsLong());
        out.addProperty("sys_max", point.get("sys_max").getAsLong());
        out.addProperty("ping", point.get("ping").getAsDouble());
        out.addProperty("ping_max", point.get("ping_max") == null ? 0 : point.get("ping_max").getAsLong());
        out.addProperty("players", point.get("players").getAsInt());
        out.addProperty("max", point.get("max") == null ? Bukkit.getMaxPlayers()
                : point.get("max").getAsInt());
        out.addProperty("health", health);
        out.addProperty("uptime_ms", ManagementFactory.getRuntimeMXBean().getUptime());
        out.addProperty("started_ms", startedAt);
        out.addProperty("version", Bukkit.getVersion());
        out.addProperty("paper", Bukkit.getVersion());
        out.addProperty("java", System.getProperty("java.version"));
        out.addProperty("cores", Runtime.getRuntime().availableProcessors());
        out.addProperty("interval", plugin.cfg().monitorInterval());
        out.addProperty("worlds", Bukkit.getWorlds().size());
        out.addProperty("chunks", Bukkit.getWorlds().stream()
                .mapToInt(w -> w.getLoadedChunks().length).sum());
        out.addProperty("entities", Bukkit.getWorlds().stream().mapToInt(w -> w.getEntities().size()).sum());
        out.addProperty("geo_enabled", plugin.cfg().geoEnabled());
        out.addProperty("ping_min", history.stream().mapToLong(p -> p.get("ping").getAsLong())
                .min().orElse(0));

        JsonArray points = new JsonArray();
        for (JsonObject p : history) points.add(p);
        out.add("history", points);

        JsonArray worldsArray = new JsonArray();
        for (World world : Bukkit.getWorlds()) {
            JsonObject w = new JsonObject();
            w.addProperty("name", world.getName());
            w.addProperty("players", world.getPlayers().size());
            w.addProperty("environment", world.getEnvironment().name());
            w.addProperty("chunks", world.getLoadedChunks().length);
            w.addProperty("entities", world.getEntities().size());
            worldsArray.add(w);
        }
        out.add("worlds_list", worldsArray);
        return out;
    }

    /** Datos completos de la lista de conectados (estilo tab). */
    public JsonObject tab() {
        JsonArray list = new JsonArray();
        long now = System.currentTimeMillis();
        int pingSum = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            JsonObject row = new JsonObject();
            row.addProperty("uuid", player.getUniqueId().toString());
            row.addProperty("name", player.getName());
            row.addProperty("display", player.getDisplayName());
            row.addProperty("world", player.getWorld().getName());
            row.addProperty("ping", player.getPing());
            row.addProperty("game_mode", player.getGameMode().name());
            row.addProperty("health", round(player.getHealth(), 1));
            row.addProperty("max_health", round(player.getMaxHealth(), 1));
            row.addProperty("food", player.getFoodLevel());
            row.addProperty("level", player.getLevel());
            row.addProperty("op", player.isOp());
            row.addProperty("vanished", player.isInvisible());
            row.addProperty("x", round(player.getLocation().getX(), 1));
            row.addProperty("y", round(player.getLocation().getY(), 1));
            row.addProperty("z", round(player.getLocation().getZ(), 1));
            row.addProperty("playtime_ms", player.getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE) * 50L);
            row.addProperty("head", com.eden.migrator.data.ProfileService.headUrl(
                    player.getUniqueId(), player.getName(),
                    com.eden.migrator.util.Util.accountType(player.getUniqueId(), player.getName())));
            String ip = address(player);
            row.addProperty("ip", ip);
            Map<String, Object> geo = plugin.geo().geoFor(ip);
            if (geo != null) {
                row.addProperty("country", String.valueOf(geo.get("country")));
                row.addProperty("country_code", String.valueOf(geo.get("country_code")));
                row.addProperty("city", String.valueOf(geo.get("city")));
            }
            Integer session = plugin.db().sessionSeconds(player.getUniqueId());
            row.addProperty("session_s", session == null ? 0 : session);
            pingSum += Math.max(0, player.getPing());
            list.add(row);
        }
        JsonObject out = new JsonObject();
        out.add("players", list);
        out.addProperty("online", list.size());
        out.addProperty("max", Bukkit.getMaxPlayers());
        out.addProperty("ping_avg", list.size() == 0 ? 0 : Math.round((double) pingSum / list.size()));
        out.addProperty("at", now);
        return out;
    }

    public static String address(Player player) {
        try {
            if (player.getAddress() != null && player.getAddress().getAddress() != null) {
                return player.getAddress().getAddress().getHostAddress();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static Number number(Object value) {
        return value instanceof Number n ? n : 0;
    }

    private static double round(double value, int decimals) {
        double factor = Math.pow(10, decimals);
        return Math.round(value * factor) / factor;
    }

}
