package com.eden.migrator.adapter;

import org.bukkit.Bukkit;

import java.io.File;

/** Copia un archivo por jugador (uuid o nombre) de otro plugin. */
public final class FilePluginAdapter implements DataAdapter {

    private final PluginSpec spec;

    public FilePluginAdapter(PluginSpec spec) {
        this.spec = spec;
    }

    @Override
    public String id() {
        return spec.id();
    }

    @Override
    public String label() {
        return spec.label();
    }

    @Override
    public boolean available() {
        return spec.pluginName().isEmpty()
                || Bukkit.getPluginManager().getPlugin(spec.pluginName()) != null;
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        int copied = 0;
        for (String pattern : spec.paths()) {
            File from = PluginFiles.resolveOne(ctx.plugin(), pattern, ctx.from().toString(),
                    ctx.from().toString().replace("-", ""), ctx.fromName());
            if (from == null || !from.isFile()) continue;
            File to = PluginFiles.resolveOne(ctx.plugin(), pattern, ctx.to().toString(),
                    ctx.to().toString().replace("-", ""), ctx.toName());
            if (to == null) continue;
            if (ctx.copy(from, to)) copied++;
        }
        if (copied == 0) return Outcome.skip("Sin datos del emisor.");
        return Outcome.ok(copied + " archivo(s) copiados.");
    }
}
