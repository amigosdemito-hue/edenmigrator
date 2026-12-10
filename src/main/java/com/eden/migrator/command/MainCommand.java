package com.eden.migrator.command;

import com.eden.migrator.EdenMigratorPlugin;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/** Unico comando del plugin: recarga la configuracion. */
public final class MainCommand implements CommandExecutor, TabCompleter {

    private final EdenMigratorPlugin plugin;

    public MainCommand(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("eden.migrator.admin")) {
            sender.sendMessage(MiniMessage.miniMessage().deserialize(
                    "<red>No tienes permiso.</red>"));
            return true;
        }
        if (args.length == 0) {
            plugin.reloadAll();
            sender.sendMessage(MiniMessage.miniMessage().deserialize(
                    "<gradient:#FFB300:#FFE082><bold>EdenMigrator</bold></gradient> "
                            + "<gray>recargado. Panel:</gray> <white>http://"
                            + plugin.cfg().bind() + ":" + plugin.cfg().port() + "</white>"));
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            plugin.reloadAll();
            sender.sendMessage(MiniMessage.miniMessage().deserialize(
                    "<green>Configuracion recargada.</green>"));
            return true;
        }
        sender.sendMessage(MiniMessage.miniMessage().deserialize(
                "<gray>Uso:</gray> <white>/" + label + " reload</white>"));
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String label, @NotNull String[] args) {
        if (args.length == 1 && sender.hasPermission("eden.migrator.admin")) {
            return List.of("reload").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        return List.of();
    }
}
