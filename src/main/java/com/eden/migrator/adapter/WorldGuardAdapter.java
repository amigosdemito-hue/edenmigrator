package com.eden.migrator.adapter;

import org.bukkit.Bukkit;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Cambia el dueno y los miembros del emisor en las regiones de WorldGuard. */
public final class WorldGuardAdapter implements DataAdapter {

    private final PluginSpec spec;

    public WorldGuardAdapter(PluginSpec spec) {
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
        return Bukkit.getPluginManager().getPlugin(spec.pluginName()) != null;
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        int changed = 0;
        for (String pattern : spec.paths()) {
            for (File file : PluginFiles.resolve(ctx.plugin(), pattern)) {
                Map<String, Object> data = load(file);
                if (data == null) continue;
                Object regions = data.get("regions");
                if (!(regions instanceof Map<?, ?> map)) continue;
                boolean touched = false;
                for (Object value : map.values()) {
                    if (value instanceof Map<?, ?> region) {
                        touched |= rewriteRegion(region, ctx);
                    }
                }
                if (!touched) continue;
                ctx.backup(file);
                save(file, data);
                ctx.log().accept("Regiones actualizadas en " + file.getParentFile().getName()
                        + "/" + file.getName() + ".");
                changed++;
            }
        }
        if (changed == 0) return Outcome.skip("El emisor no es dueno ni miembro de regiones.");
        return Outcome.ok(changed + " archivo(s) de regiones actualizados. Reinicia para aplicarlos.");
    }

    @SuppressWarnings("unchecked")
    private boolean rewriteRegion(Map<?, ?> raw, MigrationContext ctx) {
        Map<String, Object> region = (Map<String, Object>) raw;
        boolean changed = false;
        for (String side : List.of("owners", "members")) {
            Object value = region.get(side);
            if (!(value instanceof Map<?, ?> map)) continue;
            Map<String, Object> section = (Map<String, Object>) map;
            changed |= rewriteList(section, "unique-ids", ctx.from().toString(),
                    ctx.to().toString(), true);
            changed |= rewriteList(section, "players", ctx.fromName(), ctx.toName(), false);
        }
        return changed;
    }

    private boolean rewriteList(Map<String, Object> section, String key, String from,
                                String to, boolean uuid) {
        Object value = section.get(key);
        if (!(value instanceof List<?> list)) return false;
        List<Object> out = new ArrayList<>();
        boolean changed = false;
        for (Object item : list) {
            String text = String.valueOf(item);
            boolean match = uuid
                    ? text.replace("-", "").equalsIgnoreCase(from.replace("-", ""))
                    : text.equalsIgnoreCase(from);
            if (match) {
                out.add(to);
                changed = true;
            } else {
                out.add(item);
            }
        }
        if (changed) section.put(key, out);
        return changed;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> load(File file) {
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            Object data = new Yaml().load(reader);
            if (!(data instanceof Map<?, ?> map)) return null;
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                out.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private void save(File file, Map<String, Object> data) throws Exception {
        try (Writer writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            new Yaml().dump(data, writer);
        }
    }
}
