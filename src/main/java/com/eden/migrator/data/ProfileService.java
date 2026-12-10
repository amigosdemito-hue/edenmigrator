package com.eden.migrator.data;

import com.eden.migrator.EdenMigratorPlugin;
import com.eden.migrator.util.Util;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Combina la base de datos con datos en vivo y archivos de otros plugins. */
public final class ProfileService {

    private final EdenMigratorPlugin plugin;

    public ProfileService(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public List<Map<String, Object>> list(String search, String type, int limit) {
        List<Map<String, Object>> rows = plugin.db().players(search, type, limit);
        for (Map<String, Object> row : rows) {
            decorate(row);
        }
        // Jugadores conectados que aun no estan en la base
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean present = rows.stream().anyMatch(r ->
                    String.valueOf(r.get("uuid")).equals(player.getUniqueId().toString()));
            if (!present) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("uuid", player.getUniqueId().toString());
                row.put("name", player.getName());
                row.put("account_type", Util.accountType(player.getUniqueId(), player.getName()).name());
                row.put("last_seen", System.currentTimeMillis());
                row.put("playtime_ms", player.getStatistic(Statistic.PLAY_ONE_MINUTE) * 50L);
                row.put("address", "");
                row.put("world", player.getWorld().getName());
                row.put("ping", player.getPing());
                decorate(row);
                rows.add(0, row);
            }
        }
        rows.removeIf(row -> type != null && !type.equals("all") && !type.isBlank()
                && !String.valueOf(row.get("account_type")).equalsIgnoreCase(toDbType(type)));
        return rows;
    }

    private String toDbType(String type) {
        return switch (type) {
            case "java" -> "JAVA_PREMIUM";
            case "offline" -> "JAVA_OFFLINE";
            case "bedrock" -> "BEDROCK";
            default -> type.toUpperCase();
        };
    }

    /** Agrega estado en vivo y tipo legible a una fila. */
    public void decorate(Map<String, Object> row) {
        UUID uuid = Util.parseUuid(String.valueOf(row.get("uuid")));
        String name = String.valueOf(row.get("name"));
        Player online = uuid == null ? null : Bukkit.getPlayer(uuid);
        if (online != null) {
            row.put("online", true);
            row.put("ping", online.getPing());
            row.put("world", online.getWorld().getName());
            row.put("x", online.getLocation().getX());
            row.put("y", online.getLocation().getY());
            row.put("z", online.getLocation().getZ());
            row.put("playtime_ms", online.getStatistic(Statistic.PLAY_ONE_MINUTE) * 50L);
            row.put("last_seen", System.currentTimeMillis());
            name = online.getName();
            row.put("name", name);
        } else {
            row.put("online", false);
        }
        Util.AccountType account = Util.accountType(uuid, name);
        row.put("account_type", account.name());
        row.put("type_label", Util.typeLabel(account));
        row.put("type_key", Util.typeKey(account));
        row.put("head", headUrl(uuid, name, account));
        row.put("banned", isBanned(uuid));
        row.put("has_joined", ((Number) row.getOrDefault("last_seen", 0)).longValue() > 0);
        row.put("playtime_hours", Math.round(
                ((Number) row.getOrDefault("playtime_ms", 0)).longValue() / 3600000.0 * 10.0) / 10.0);
        row.remove("inventory");
        row.remove("enderchest");
        row.remove("address");
    }

    public static String headUrl(UUID uuid, String name, Util.AccountType type) {
        // DiscordSRV Heads resuelve Java y Bedrock por UUID (Floodgate incluido).
        if (uuid != null) {
            return "https://heads.discordsrv.com/" + uuid + "/head/96";
        }
        String clean = name == null ? "" : name.trim().replace(".", "");
        if (clean.matches("[A-Za-z0-9_]{1,32}")) {
            return "https://mc-heads.net/avatar/" + clean + "/96";
        }
        return "https://mc-heads.net/avatar/Steve/96";
    }

    private boolean isBanned(UUID uuid) {
        try {
            OfflinePlayer off = Bukkit.getOfflinePlayer(uuid);
            return off.isBanned();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Detalle completo para el panel. */
    public JsonObject detail(UUID uuid) {
        Map<String, Object> row = plugin.db().player(uuid);
        JsonObject out = new JsonObject();
        String inventoryRaw = row == null ? null : (String) row.get("inventory");
        String enderchestRaw = row == null ? null : (String) row.get("enderchest");
        String homesRaw = row == null ? null : (String) row.get("homes");

        // En linea: inventario en vivo. Sin datos guardados: se lee el .dat
        // del jugador, asi la vista funciona aunque nunca haya entrado.
        String[] items = itemData(uuid, row);
        inventoryRaw = items[0];
        enderchestRaw = items[1];
        if (row != null) {
            decorate(row);
            out.add("player", EdenMigratorPlugin.GSON.toJsonTree(row));
        } else {
            JsonObject empty = new JsonObject();
            empty.addProperty("uuid", uuid.toString());
            empty.addProperty("name", shortName(uuid));
            empty.addProperty("account_type", Util.accountType(uuid, null).name());
            empty.addProperty("online", Bukkit.getPlayer(uuid) != null);
            empty.addProperty("has_joined", false);
            empty.addProperty("balance", 0);
            empty.addProperty("rank", "");
            empty.addProperty("playtime_ms", 0);
            empty.addProperty("last_seen", 0);
            empty.addProperty("head", headUrl(uuid, null, Util.accountType(uuid, null)));
            out.add("player", empty);
        }

        out.add("inventory", asJson(inventoryRaw));
        out.add("enderchest", asJson(enderchestRaw));
        out.add("homes", asJson(homesRaw));

        JsonObject essentials = essentials(uuid);
        if (row == null || !out.getAsJsonObject("player").has("rank")
                || out.getAsJsonObject("player").get("rank").isJsonNull()) {
            out.getAsJsonObject("player").addProperty("rank", essentials.has("rank")
                    ? essentials.get("rank").getAsString() : "");
        }
        if (essentials.has("balance")) {
            out.getAsJsonObject("player").addProperty("balance", essentials.get("balance").getAsDouble());
        }
        if (essentials.has("homes") && (!out.get("homes").isJsonArray()
                || out.getAsJsonArray("homes").isEmpty())) {
            out.add("homes", essentials.get("homes"));
        }
        out.add("essentials", essentials);
        out.add("deaths", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().deaths(uuid, 15)));
        out.add("last_death", EdenMigratorPlugin.GSON.toJsonTree(
                plugin.db().deaths(uuid, 1).stream().findFirst().orElse(null)));
        out.add("sessions", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().sessions(uuid, 10)));
        out.add("chats", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().chats(uuid, 25)));
        out.add("commands", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().commands(uuid, 15)));
        out.add("suspicion", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().suspicionFor(uuid, 30)));
        out.add("active_job", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().activeJob(uuid)));
        return out;
    }

    private static boolean isEmptyItems(String raw) {
        return raw == null || raw.isBlank() || raw.equals("[]");
    }

    /**
     * Solo inventario y enderchest, para refrescar la ficha abierta.
     * Es barato: no lee muertes, chats ni permisos.
     */
    public JsonObject inventory(UUID uuid) {
        Map<String, Object> row = plugin.db().player(uuid);
        String[] items = itemData(uuid, row);
        JsonObject out = new JsonObject();
        out.addProperty("online", Bukkit.getPlayer(uuid) != null);
        out.addProperty("at", System.currentTimeMillis());
        out.addProperty("saved_at", row == null ? 0
                : ((Number) row.getOrDefault("last_seen", 0)).longValue());
        out.add("inventory", asJson(items[0]));
        out.add("enderchest", asJson(items[1]));
        return out;
    }

    /**
     * Inventario y enderchest: en vivo si el jugador esta conectado, si no
     * lo ultimo guardado y el .dat. La lectura en vivo va al hilo del servidor.
     */
    private String[] itemData(UUID uuid, Map<String, Object> row) {
        if (!Bukkit.isPrimaryThread()) {
            try {
                return Bukkit.getScheduler().callSyncMethod(plugin, () -> itemData(uuid, row))
                        .get(5, TimeUnit.SECONDS);
            } catch (Exception e) {
                return storedItems(row);
            }
        }
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            return new String[]{
                    Util.itemsToJson(online.getInventory().getContents()),
                    Util.itemsToJson(online.getEnderChest().getContents())};
        }
        String[] saved = storedItems(row);
        if (isEmptyItems(saved[0]) || isEmptyItems(saved[1])) {
            // Completa solo lo que falta: un inventario vacio no debe ocultar
            // el enderchest guardado, ni al contrario.
            PlayerDataFile.Saved file = PlayerDataFile.read(PlayerDataFile.find(plugin, uuid));
            if (file != null) {
                if (isEmptyItems(saved[0])) saved[0] = file.inventory();
                if (isEmptyItems(saved[1])) saved[1] = file.enderchest();
            }
        }
        return saved;
    }

    private static String[] storedItems(Map<String, Object> row) {
        return new String[]{
                row == null ? null : (String) row.get("inventory"),
                row == null ? null : (String) row.get("enderchest")};
    }

    /** Guarda inventario, enderchest, homes y saldo del jugador conectado. */
    public void snapshot(Player player) {
        try {
            JsonObject essentials = essentials(player.getUniqueId());
            String homes = essentials.has("homes") ? essentials.get("homes").toString() : "[]";
            double balance = essentials.has("balance") ? essentials.get("balance").getAsDouble() : 0.0;
            String rank = essentials.has("rank") ? essentials.get("rank").getAsString() : "";
            plugin.db().saveSnapshot(player,
                    Util.itemsToJson(player.getInventory().getContents()),
                    Util.itemsToJson(player.getEnderChest().getContents()),
                    homes, balance, rank);
        } catch (Throwable t) {
            plugin.getLogger().warning("snapshot(" + player.getName() + "): " + t.getMessage());
        }
    }

    private String shortName(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) return online.getName();
        OfflinePlayer off = Bukkit.getOfflinePlayer(uuid);
        return off.getName() == null ? uuid.toString().substring(0, 8) : off.getName();
    }

    private JsonElement asJson(Object raw) {
        if (raw == null) return new com.google.gson.JsonArray();
        String text = String.valueOf(raw);
        try {
            return JsonParser.parseString(text);
        } catch (Throwable t) {
            return new com.google.gson.JsonArray();
        }
    }

    /**
     * Lee el archivo de usuario de EssentialsX directamente:
     * saldo, rango (via LuckPerms) y homes con sus ubicaciones.
     */
    public JsonObject essentials(UUID uuid) {
        JsonObject out = new JsonObject();
        out.addProperty("balance", 0.0);
        out.add("homes", new com.google.gson.JsonArray());
        out.addProperty("rank", rank(uuid));

        File file = new File(new File(plugin.getDataFolder().getParentFile(), "Essentials"),
                "userdata" + File.separator + uuid + ".yml");
        if (!file.isFile()) return out;
        try {
            org.bukkit.configuration.file.YamlConfiguration yaml =
                    org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
            out.addProperty("balance", yaml.getDouble("money", 0.0));
            var section = yaml.getConfigurationSection("homes");
            if (section != null) {
                var homes = new com.google.gson.JsonArray();
                for (String key : section.getKeys(false)) {
                    var loc = section.getConfigurationSection(key);
                    JsonObject home = new JsonObject();
                    home.addProperty("name", key);
                    if (loc != null) {
                        home.addProperty("world", loc.getString("world", "world"));
                        home.addProperty("x", loc.getDouble("x"));
                        home.addProperty("y", loc.getDouble("y"));
                        home.addProperty("z", loc.getDouble("z"));
                    }
                    homes.add(home);
                }
                out.add("homes", homes);
            }
            if (yaml.contains("last-logout")) {
                out.addProperty("last_logout", yaml.getLong("last-logout"));
            }
            if (yaml.contains("kit")) {
                out.addProperty("kits", String.join(",", yaml.getStringList("kit")));
            }
        } catch (Throwable t) {
            plugin.getLogger().fine("essentials(" + uuid + "): " + t.getMessage());
        }
        return out;
    }

    /** Rango principal de LuckPerms por reflexion (dependencia opcional). */
    public String rank(UUID uuid) {
        try {
            var lp = Bukkit.getPluginManager().getPlugin("LuckPerms");
            if (lp == null) return "";
            Method getProvider = lp.getClass().getMethod("getProvider");
            Object provider = getProvider.invoke(lp);
            Object userManager = provider.getClass().getMethod("getUserManager").invoke(provider);
            Object future = userManager.getClass().getMethod("loadUser", UUID.class).invoke(userManager, uuid);
            Object optional = future.getClass().getMethod("join").invoke(future);
            if (!(Boolean) optional.getClass().getMethod("isPresent").invoke(optional)) return "";
            Object user = optional.getClass().getMethod("get").invoke(optional);
            Object group = user.getClass().getMethod("getPrimaryGroup").invoke(user);
            return group == null ? "" : String.valueOf(group);
        } catch (Throwable t) {
            return "";
        }
    }

    public JsonObject status() {
        JsonObject out = new JsonObject();
        out.addProperty("online", Bukkit.getOnlinePlayers().size());
        out.addProperty("max", Bukkit.getMaxPlayers());
        out.addProperty("players", plugin.db().count("players"));
        out.addProperty("deaths", plugin.db().count("deaths"));
        out.addProperty("migrations", plugin.db().count("migrations"));
        out.addProperty("suspicious", plugin.db().suspiciousPlayers());
        out.addProperty("tps", Math.round(Bukkit.getTPS()[0] * 100.0) / 100.0);
        out.addProperty("uptime_ms", java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime());
        out.add("history", plugin.history().status());
        out.addProperty("version", Bukkit.getVersion());
        out.addProperty("server", Bukkit.getName());
        out.addProperty("paper", plugin.getServer().getVersion());
        out.addProperty("brand", plugin.cfg().brand());
        out.addProperty("subtitle", plugin.cfg().subtitle());
        out.add("worlds", EdenMigratorPlugin.GSON.toJsonTree(
                Bukkit.getWorlds().stream().map(w -> Map.of(
                        "name", w.getName(),
                        "players", w.getPlayers().size(),
                        "environment", w.getEnvironment().name())).toList()));
        out.add("online_players", EdenMigratorPlugin.GSON.toJsonTree(
                Bukkit.getOnlinePlayers().stream().map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", p.getName());
                    m.put("uuid", p.getUniqueId().toString());
                    m.put("world", p.getWorld().getName());
                    m.put("ping", p.getPing());
                    return m;
                }).toList()));
        out.add("active_jobs", EdenMigratorPlugin.GSON.toJsonTree(
                plugin.db().jobs(6).stream().toList()));
        return out;
    }

    public List<Map<String, Object>> online() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uuid", p.getUniqueId().toString());
            m.put("name", p.getName());
            m.put("world", p.getWorld().getName());
            m.put("ping", p.getPing());
            m.put("playtime_ms", p.getStatistic(Statistic.PLAY_ONE_MINUTE) * 50L);
            m.put("head", headUrl(p.getUniqueId(), p.getName(),
                    Util.accountType(p.getUniqueId(), p.getName())));
            m.put("type_label", Util.typeLabel(Util.accountType(p.getUniqueId(), p.getName())));
            out.add(m);
        }
        return out;
    }
}
