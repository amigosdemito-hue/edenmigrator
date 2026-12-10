package com.eden.migrator.adapter;

import org.bukkit.Bukkit;

import java.io.File;

/** Copia el archivo de usuario de EssentialsX: homes, saldo, kits, correo, ultima salida. */
public final class EssentialsAdapter implements DataAdapter {

    @Override
    public String id() {
        return "essentials";
    }

    @Override
    public String label() {
        return "EssentialsX (homes, saldo, kits, correo, ultima conexion)";
    }

    @Override
    public boolean available() {
        return Bukkit.getPluginManager().getPlugin("Essentials") != null;
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        File dir = new File(new File(ctx.plugin().getDataFolder().getParentFile(), "Essentials"), "userdata");
        File from = new File(dir, ctx.from() + ".yml");
        File to = new File(dir, ctx.to() + ".yml");
        if (!from.isFile()) return Outcome.skip("EssentialsX no tiene datos del emisor.");
        ctx.copy(from, to);
        unload(ctx.to());
        unload(ctx.from());
        return Outcome.ok("Datos de EssentialsX copiados y cache liberada.");
    }

    /** EssentialsX mantiene usuarios en memoria; hay que sacarlos tras cambiar el archivo. */
    private void unload(java.util.UUID uuid) {
        try {
            Object essentials = Bukkit.getPluginManager().getPlugin("Essentials");
            if (essentials == null) return;
            Object userMap = essentials.getClass().getMethod("getUserMap").invoke(essentials);
            userMap.getClass().getMethod("removeUser", java.util.UUID.class).invoke(userMap, uuid);
        } catch (Throwable ignored) {
        }
    }
}
