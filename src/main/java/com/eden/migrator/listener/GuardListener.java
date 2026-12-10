package com.eden.migrator.listener;

import com.eden.migrator.EdenMigratorPlugin;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;

/** Bloquea la entrada de las cuentas que estan en migracion. */
public final class GuardListener implements Listener {

    private final EdenMigratorPlugin plugin;

    public GuardListener(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLogin(PlayerLoginEvent event) {
        if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) return;
        if (!plugin.migrations().isFrozen(event.getPlayer().getUniqueId())) return;
        event.disallow(PlayerLoginEvent.Result.KICK_OTHER,
                MiniMessage.miniMessage().deserialize(plugin.cfg().kickMessage()));
    }
}
