package com.eden.migrator.listener;

import com.eden.migrator.EdenMigratorPlugin;
import com.eden.migrator.util.Util;
import com.google.gson.JsonObject;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Guarda actividad y hace instantaneas de cada jugador. */
public final class TrackerListener implements Listener {

    private final EdenMigratorPlugin plugin;
    private final Map<UUID, Long> sessions = new HashMap<>();

    public TrackerListener(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        String ip = "";
        try {
            if (player.getAddress() != null && player.getAddress().getAddress() != null) {
                ip = player.getAddress().getAddress().getHostAddress();
            }
        } catch (Throwable ignored) {
        }
        plugin.db().touch(player.getUniqueId(), player.getName(), now, ip);
        plugin.geo().track(ip, player.getUniqueId(), player.getName());
        long id = plugin.db().openSession(player.getUniqueId(), player.getName(), now, ip);
        sessions.put(player.getUniqueId(), id);
        plugin.suspicion().join(player);
        snapshot(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        snapshot(player);
        Long id = sessions.remove(player.getUniqueId());
        if (id != null) plugin.db().closeSession(id, System.currentTimeMillis());
        plugin.suspicion().forget(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        String cause = "desconocida";
        String killer = "";
        String killerUuid = "";
        try {
            var damage = player.getLastDamageCause();
            if (damage != null && damage.getCause() != null) cause = damage.getCause().name();
            if (player.getKiller() != null) {
                killer = player.getKiller().getName();
                killerUuid = player.getKiller().getUniqueId().toString();
                cause = cause + " (" + killer + ")";
            }
        } catch (Throwable ignored) {
        }
        var loc = player.getLocation();
        plugin.db().addDeath(player.getUniqueId(), player.getName(), cause, killer, killerUuid,
                loc.getWorld() == null ? "" : loc.getWorld().getName(),
                loc.getX(), loc.getY(), loc.getZ(),
                Util.itemsToJson(player.getInventory().getContents()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        String message = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (message.length() > 400) message = message.substring(0, 400);
        Player player = event.getPlayer();
        plugin.db().addChat(player.getUniqueId(), player.getName(), message,
                event.getClass().getSimpleName());
        plugin.suspicion().chat(player, message);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage();
        if (command.length() > 300) command = command.substring(0, 300);
        plugin.db().addCommand(event.getPlayer().getUniqueId(), event.getPlayer().getName(), command);
        plugin.suspicion().command(event.getPlayer(), command);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        plugin.suspicion().blockBreak(event.getPlayer());
    }

    private void snapshot(Player player) {
        plugin.profiles().snapshot(player);
    }
}
