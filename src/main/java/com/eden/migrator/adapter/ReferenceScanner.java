package com.eden.migrator.adapter;

import com.eden.migrator.EdenMigratorPlugin;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Busca el uuid y el nombre del emisor en los datos de otros plugins
 * (YAML, JSON, TXT, CSV). Con reference-rewrite activo tambien los reemplaza.
 */
public final class ReferenceScanner {

    private static final Set<String> EXTENSIONS = Set.of(
            "yml", "yaml", "json", "json5", "txt", "csv", "conf", "properties", "toml", "ini");

    private final EdenMigratorPlugin plugin;

    public ReferenceScanner(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public JsonObject scan(UUID uuid, String name) {
        JsonObject out = new JsonObject();
        JsonArray files = new JsonArray();
        int[] counters = new int[3];
        long maxBytes = plugin.cfg().referenceLimitMb() * 1024L * 1024L;
        List<File> targets = collect();
        counters[0] = targets.size();
        String dashed = uuid.toString();
        String plain = dashed.replace("-", "");
        String lowerName = name == null ? "" : name.toLowerCase(Locale.ROOT);

        for (File file : targets) {
            try {
                if (file.length() > maxBytes) continue;
                String text = readText(file);
                if (text == null) continue;
                String lower = text.toLowerCase(Locale.ROOT);
                int uuidHits = count(text, dashed) + count(text, plain);
                int nameHits = lowerName.isEmpty() ? 0 : count(lower, lowerName);
                if (uuidHits + nameHits == 0) continue;
                JsonObject entry = new JsonObject();
                entry.addProperty("path", relative(file));
                entry.addProperty("uuid_hits", uuidHits);
                entry.addProperty("name_hits", nameHits);
                entry.addProperty("size", file.length());
                files.add(entry);
                counters[1] += uuidHits;
                counters[2] += nameHits;
            } catch (Throwable ignored) {
            }
        }
        out.addProperty("scanned", counters[0]);
        out.addProperty("uuid_hits", counters[1]);
        out.addProperty("name_hits", counters[2]);
        out.add("files", files);
        out.addProperty("rewrite_enabled", plugin.cfg().referenceRewrite());
        return out;
    }

    public DataAdapter.Outcome rewrite(MigrationContext ctx) {
        if (!plugin.cfg().referenceRewrite()) {
            JsonObject scan = scan(ctx.from(), ctx.fromName());
            return DataAdapter.Outcome.skip("Solo informe: "
                    + scan.get("uuid_hits").getAsInt() + " uuid y "
                    + scan.get("name_hits").getAsInt() + " nombres en otros plugins.");
        }
        String dashed = ctx.from().toString();
        String plain = dashed.replace("-", "");
        String target = ctx.to().toString();
        String targetPlain = target.replace("-", "");
        int changed = 0;
        long maxBytes = plugin.cfg().referenceLimitMb() * 1024L * 1024L;
        for (File file : collect()) {
            try {
                if (file.length() > maxBytes) continue;
                String text = readText(file);
                if (text == null) continue;
                String replaced = text.replace(dashed, target).replace(plain, targetPlain);
                if (ctx.fromName() != null && !ctx.fromName().isEmpty()) {
                    replaced = replaced.replaceAll("(?i)(?<![A-Za-z0-9_])"
                            + java.util.regex.Pattern.quote(ctx.fromName()) + "(?![A-Za-z0-9_])",
                            java.util.regex.Matcher.quoteReplacement(ctx.toName()));
                }
                if (replaced.equals(text)) continue;
                ctx.backup(file);
                Files.writeString(file.toPath(), replaced, StandardCharsets.UTF_8);
                ctx.log().accept("Referencias actualizadas en " + relative(file));
                changed++;
            } catch (Throwable t) {
                ctx.log().accept("Aviso en " + file.getName() + ": " + t.getMessage());
            }
        }
        return DataAdapter.Outcome.ok(changed + " archivos de otros plugins actualizados.");
    }

    /**
     * Lee texto UTF-8 estricto. Si el archivo tiene bytes invalidos (binario o
     * otra codificacion) devuelve null: escribir encima lo corromperia.
     */
    private static String readText(File file) throws IOException {
        byte[] raw = Files.readAllBytes(file.toPath());
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(raw)).toString();
    }

    private List<File> collect() {
        List<File> out = new ArrayList<>();
        File plugins = plugin.getDataFolder().getParentFile();
        File own = plugin.getDataFolder();
        File[] children = plugins.listFiles();
        if (children == null) return out;
        for (File child : children) {
            if (child.equals(own)) continue;
            if (child.isDirectory()) walk(child, out, 0);
        }
        return out;
    }

    private void walk(File dir, List<File> out, int depth) {
        if (depth > 4) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                walk(file, out, depth + 1);
                continue;
            }
            String ext = extension(file);
            if (EXTENSIONS.contains(ext) && !file.getName().startsWith(".")) out.add(file);
        }
    }

    private String extension(File file) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String relative(File file) {
        try {
            return plugin.getDataFolder().getParentFile().toPath()
                    .relativize(file.toPath()).toString();
        } catch (Throwable t) {
            return file.getName();
        }
    }

    private static int count(String text, String needle) {
        if (needle == null || needle.isEmpty()) return 0;
        int hits = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            hits++;
            index += needle.length();
        }
        return hits;
    }
}
