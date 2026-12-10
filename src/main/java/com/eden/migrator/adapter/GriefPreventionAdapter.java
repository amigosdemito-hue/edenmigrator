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

/** Copia los datos de GriefPrevention y pasa los claims al receptor. */
public final class GriefPreventionAdapter implements DataAdapter {

    private final PluginSpec spec;

    public GriefPreventionAdapter(PluginSpec spec) {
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
        int files = 0;
        for (String pattern : spec.paths()) {
            File from = PluginFiles.resolveOne(ctx.plugin(), pattern, ctx.from().toString(),
                    ctx.from().toString().replace("-", ""), ctx.fromName());
            if (from == null || !from.isFile()) continue;
            File to = PluginFiles.resolveOne(ctx.plugin(), pattern, ctx.to().toString(),
                    ctx.to().toString().replace("-", ""), ctx.toName());
            if (to != null && ctx.copy(from, to)) files++;
        }

        int claims = 0;
        for (File file : PluginFiles.resolve(ctx.plugin(), "GriefPreventionData/ClaimData/*.yml")) {
            Map<String, Object> data = load(file);
            if (data == null) continue;
            boolean changed = false;
            Object owner = data.get("Owner");
            if (owner != null && sameUuid(String.valueOf(owner), ctx.from().toString())) {
                data.put("Owner", ctx.to().toString());
                changed = true;
            }
            for (String key : List.of("Builders", "Containers", "Accessors", "Managers", "Trust")) {
                changed |= rewriteList(data, key, ctx.from().toString(), ctx.to().toString());
            }
            if (!changed) continue;
            ctx.backup(file);
            save(file, data);
            claims++;
        }

        if (files == 0 && claims == 0) return Outcome.skip("Sin datos del emisor.");
        String detail = files + " archivo(s) y " + claims + " claim(s) actualizados.";
        if (claims > 0) detail += " Reinicia para fijar los claims.";
        return Outcome.ok(detail);
    }

    private boolean rewriteList(Map<String, Object> data, String key, String from, String to) {
        Object value = data.get(key);
        if (!(value instanceof List<?> list)) return false;
        List<Object> out = new ArrayList<>();
        boolean changed = false;
        for (Object item : list) {
            if (sameUuid(String.valueOf(item), from)) {
                out.add(to);
                changed = true;
            } else {
                out.add(item);
            }
        }
        if (changed) data.put(key, out);
        return changed;
    }

    private boolean sameUuid(String a, String b) {
        return a.replace("-", "").equalsIgnoreCase(b.replace("-", ""));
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
