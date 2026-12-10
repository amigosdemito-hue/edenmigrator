package com.eden.migrator.data;

import com.eden.migrator.EdenMigratorPlugin;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Deteccion sencilla de comportamiento sospechoso.
 * Solo observa; no sanciona ni cancela eventos.
 */
public final class SuspicionService {

    private final EdenMigratorPlugin plugin;
    private final Map<UUID, Deque<Long>> chats = new HashMap<>();
    private final Map<UUID, Deque<Long>> commands = new HashMap<>();
    private final Map<UUID, Deque<Long>> rejoins = new HashMap<>();
    private final Map<UUID, Deque<Long>> breaks = new HashMap<>();
    private final Map<String, Set<UUID>> addresses = new HashMap<>();
    private final Map<UUID, Long> lastAlert = new HashMap<>();

    public SuspicionService(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public void chat(Player player, String message) {
        int count = count(chats, player.getUniqueId(), plugin.cfg().chatWindow());
        if (count >= plugin.cfg().chatMax()) {
            flag(player, "chat_flood", 2, count + " mensajes en "
                    + plugin.cfg().chatWindow() + "s");
        }
    }

    public void command(Player player, String command) {
        int count = count(commands, player.getUniqueId(), plugin.cfg().commandWindow());
        if (count >= plugin.cfg().commandMax()) {
            flag(player, "command_flood", 2, count + " comandos en "
                    + plugin.cfg().commandWindow() + "s");
        }
    }

    public void join(Player player) {
        int count = count(rejoins, player.getUniqueId(), plugin.cfg().rejoinWindow());
        if (count >= plugin.cfg().rejoinMax()) {
            flag(player, "rejoin_loop", 3, count + " entradas en "
                    + plugin.cfg().rejoinWindow() + "s");
        }
        try {
            String ip = player.getAddress() == null || player.getAddress().getAddress() == null
                    ? "" : player.getAddress().getAddress().getHostAddress();
            if (ip.isEmpty()) return;
            Set<UUID> set = addresses.computeIfAbsent(ip, k -> new HashSet<>());
            for (UUID other : set) {
                if (other.equals(player.getUniqueId())) continue;
                var otherPlayer = Bukkit.getOfflinePlayer(other);
                flag(player, "shared_address", 4,
                        "comparte IP con " + (otherPlayer.getName() == null ? other : otherPlayer.getName()));
                plugin.db().addSuspicion(other, otherPlayer.getName() == null ? "" : otherPlayer.getName(),
                        "shared_address", 3, "comparte IP con " + player.getName());
            }
            set.add(player.getUniqueId());
        } catch (Throwable ignored) {
        }
    }

    public void blockBreak(Player player) {
        int count = count(breaks, player.getUniqueId(), plugin.cfg().blockWindow());
        if (count >= plugin.cfg().blockMax()) {
            flag(player, "break_burst", 3, count + " bloques en "
                    + plugin.cfg().blockWindow() + "s");
        }
    }

    public void forget(Player player) {
        chats.remove(player.getUniqueId());
        commands.remove(player.getUniqueId());
        breaks.remove(player.getUniqueId());
    }

    private int count(Map<UUID, Deque<Long>> map, UUID uuid, int seconds) {
        long now = System.currentTimeMillis();
        Deque<Long> deque = map.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        deque.addLast(now);
        while (!deque.isEmpty() && deque.peekFirst() < now - seconds * 1000L) deque.pollFirst();
        return deque.size();
    }

    private void flag(Player player, String signal, int weight, String detail) {
        long now = System.currentTimeMillis();
        Long previous = lastAlert.get(player.getUniqueId());
        if (previous != null && now - previous < 15_000L) return;
        lastAlert.put(player.getUniqueId(), now);
        plugin.db().addSuspicion(player.getUniqueId(), player.getName(), signal, weight, detail);

        if (weight >= plugin.cfg().alertWeight() - 2) {
            var msg = MiniMessage.miniMessage().deserialize(
                    "<dark_gray>[</dark_gray><gradient:#FFB300:#FFE082><bold>EDEN</bold></gradient><dark_gray>]</dark_gray> "
                            + "<gray>Patron sospechoso de</gray> <white>" + player.getName() + "</white> "
                            + "<dark_gray>»</dark_gray> <yellow>" + detail + "</yellow>");
            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (staff.hasPermission("eden.migrator.admin")) staff.sendMessage(msg);
            }
        }
    }
}
