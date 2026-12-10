package com.eden.migrator.adapter;

import org.bukkit.Bukkit;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Copia la entrada de un jugador dentro de un YAML compartido. */
public final class SharedYamlAdapter implements DataAdapter {

    private final PluginSpec spec;

    public SharedYamlAdapter(PluginSpec spec) {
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
            for (File file : PluginFiles.resolve(ctx.plugin(), pattern)) {
                if (!file.isFile()) continue;
                Map<String, Object> data = load(file);
                if (data == null) {
                    ctx.log().accept("Aviso: " + file.getName() + " no es un YAML valido.");
                    continue;
                }
                Entry entry = findEntry(data, ctx.from(), ctx.fromName(), 0);
                if (entry == null || entry.value() == null) continue;
                entry.parent().put(ctx.to().toString(), entry.value());
                ctx.backup(file);
                save(file, data);
                ctx.log().accept("Entrada copiada en " + file.getName() + " (" + entry.key() + ").");
                copied++;
            }
        }
        if (copied == 0) return Outcome.skip("Sin datos del emisor.");
        return Outcome.ok(copied + " archivo(s) actualizados.");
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

    @SuppressWarnings("unchecked")
    private Entry findEntry(Map<String, Object> data, UUID uuid, String name, int depth) {
        String key = findKey(data, uuid, name);
        if (key != null) return new Entry(data, key, data.get(key));
        if (depth >= 2) return null;
        for (Object value : data.values()) {
            if (!(value instanceof Map<?, ?> map)) continue;
            Entry entry = findEntry((Map<String, Object>) map, uuid, name, depth + 1);
            if (entry != null) return entry;
        }
        return null;
    }

    private record Entry(Map<String, Object> parent, String key, Object value) {
    }

    private String findKey(Map<String, Object> data, UUID uuid, String name) {
        List<String> candidates = List.of(
                uuid.toString(),
                uuid.toString().replace("-", ""),
                uuid.toString().toLowerCase(java.util.Locale.ROOT),
                uuid.toString().replace("-", "").toLowerCase(java.util.Locale.ROOT));
        for (String candidate : candidates) {
            if (data.containsKey(candidate)) return candidate;
        }
        String dashed = uuid.toString();
        String plain = dashed.replace("-", "");
        for (String key : data.keySet()) {
            String clean = key.replace("-", "");
            if (clean.equalsIgnoreCase(plain)) return key;
            if (name != null && key.equalsIgnoreCase(name)) return key;
        }
        return null;
    }
}
