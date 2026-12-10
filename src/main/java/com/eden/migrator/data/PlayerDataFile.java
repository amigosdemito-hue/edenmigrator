package com.eden.migrator.data;

import com.eden.migrator.EdenMigratorPlugin;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Lee el archivo .dat del jugador sin entrar al juego: fecha, nombre,
 * inventario y enderchest. Sirve para cuentas que ya no pueden entrar.
 */
public final class PlayerDataFile {

    public record Saved(String inventory, String enderchest, long lastPlayed, String name) {
    }

    private static final int MAX_DEPTH = 64;
    private static final int MAX_LIST = 2_000_000;
    private static final long MAX_FILE = 64L * 1024 * 1024;
    private static final List<String> FOLDERS = List.of("playerdata", "players/data");

    private PlayerDataFile() {
    }

    /** Lee el .dat. Devuelve null si el archivo no es un NBT valido. */
    public static Saved read(File file) {
        if (file == null || !file.isFile() || file.length() <= 0 || file.length() > MAX_FILE) {
            return null;
        }
        try {
            byte[] raw = Files.readAllBytes(file.toPath());
            if (raw.length < 3) return null;
            InputStream stream = raw[0] == 0x1f && raw[1] == (byte) 0x8b
                    ? new GZIPInputStream(new ByteArrayInputStream(raw))
                    : new ByteArrayInputStream(raw);
            DataInputStream data = new DataInputStream(new BufferedInputStream(stream));
            if (data.readUnsignedByte() != 10) return null;
            readString(data);
            Object root = payload(data, 10, 0);
            data.close();
            if (!(root instanceof Map<?, ?>)) return null;
            Map<String, Object> tags = cast(root);

            long last = Math.max(number(tags.get("lastplayed"), 0),
                    Math.max(number(tags.get("lastlogin"), 0),
                            number(tags.get("lastseen"), 0)));
            String name = text(tags.get("lastknownname"));
            if (name.isEmpty()) name = text(tags.get("playername"));
            return new Saved(items(tags.get("inventory")), items(tags.get("enderitems")),
                    last, name);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Busca el .dat de un jugador en todos los mundos (formato viejo y nuevo). */
    public static File find(EdenMigratorPlugin plugin, UUID uuid) {
        if (uuid == null) return null;
        File best = null;
        for (File world : worlds(plugin)) {
            for (String folder : FOLDERS) {
                File file = new File(new File(world, folder), uuid + ".dat");
                if (!file.isFile()) continue;
                if (best == null || file.lastModified() > best.lastModified()) best = file;
            }
            File dimensions = new File(world, "dimensions");
            File[] namespaces = dimensions.listFiles(File::isDirectory);
            if (namespaces == null) continue;
            for (File namespace : namespaces) {
                File[] dims = namespace.listFiles(File::isDirectory);
                if (dims == null) continue;
                for (File dim : dims) {
                    for (String folder : FOLDERS) {
                        File file = new File(new File(dim, folder), uuid + ".dat");
                        if (!file.isFile()) continue;
                        if (best == null || file.lastModified() > best.lastModified()) best = file;
                    }
                }
            }
        }
        return best;
    }

    private static List<File> worlds(EdenMigratorPlugin plugin) {
        List<File> out = new ArrayList<>();
        try {
            for (World world : Bukkit.getWorlds()) add(out, world.getWorldFolder());
        } catch (Throwable ignored) {
        }
        File container = null;
        try {
            container = Bukkit.getWorldContainer();
        } catch (Throwable ignored) {
        }
        if (container == null) container = plugin.getDataFolder().getParentFile();
        if (container == null) return out;
        File[] list = container.listFiles(File::isDirectory);
        if (list == null) return out;
        for (File dir : list) {
            if (new File(dir, "playerdata").isDirectory()
                    || new File(dir, "players/data").isDirectory()) {
                add(out, dir);
            }
        }
        return out;
    }

    private static void add(List<File> out, File dir) {
        if (dir == null) return;
        try {
            File canonical = dir.getCanonicalFile();
            if (out.stream().noneMatch(f -> f.equals(canonical))) out.add(canonical);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------
    //  NBT
    // ------------------------------------------------------------------

    private static Object payload(DataInputStream data, int type, int depth) throws Exception {
        if (depth > MAX_DEPTH) throw new IllegalStateException("NBT demasiado profundo.");
        switch (type) {
            case 1 -> {
                return data.readByte();
            }
            case 2 -> {
                return data.readShort();
            }
            case 3 -> {
                return data.readInt();
            }
            case 4 -> {
                return data.readLong();
            }
            case 5 -> {
                return data.readFloat();
            }
            case 6 -> {
                return data.readDouble();
            }
            case 7 -> {
                int length = data.readInt();
                if (length < 0 || length > 64 * 1024 * 1024) {
                    throw new IllegalStateException("Matriz NBT invalida.");
                }
                data.skipNBytes(length);
                return null;
            }
            case 8 -> {
                return readString(data);
            }
            case 9 -> {
                int element = data.readUnsignedByte();
                int length = data.readInt();
                if (length < 0 || length > MAX_LIST) throw new IllegalStateException("Lista NBT invalida.");
                List<Object> list = new ArrayList<>(Math.min(length, 4096));
                for (int i = 0; i < length; i++) list.add(payload(data, element, depth + 1));
                return list;
            }
            case 10 -> {
                Map<String, Object> map = new LinkedHashMap<>();
                while (true) {
                    int child = data.readUnsignedByte();
                    if (child == 0) break;
                    String key = readString(data);
                    Object value = payload(data, child, depth + 1);
                    if (key != null && !key.isEmpty()) map.put(key.toLowerCase(Locale.ROOT), value);
                }
                return map;
            }
            case 11 -> {
                int length = data.readInt();
                if (length < 0 || length > 16 * 1024 * 1024) throw new IllegalStateException("Matriz NBT invalida.");
                data.skipNBytes(4L * length);
                return null;
            }
            case 12 -> {
                int length = data.readInt();
                if (length < 0 || length > 16 * 1024 * 1024) throw new IllegalStateException("Matriz NBT invalida.");
                data.skipNBytes(8L * length);
                return null;
            }
            default -> throw new IllegalStateException("Etiqueta NBT desconocida: " + type);
        }
    }

    private static String readString(DataInputStream data) throws Exception {
        int length = data.readUnsignedShort();
        if (length <= 0) return "";
        byte[] bytes = new byte[length];
        data.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    //  Objetos
    // ------------------------------------------------------------------

    private static String items(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object element : list) {
                if (!(element instanceof Map<?, ?> item)) continue;
                String id = text(item.get("id"));
                if (id.isEmpty()) continue;
                String clean = id.toLowerCase(Locale.ROOT);
                if (clean.startsWith("minecraft:")) clean = clean.substring("minecraft:".length());
                if (clean.isEmpty() || clean.equals("air")) continue;
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("slot", (int) number(item.get("slot"), out.size()));
                map.put("type", clean.toUpperCase(Locale.ROOT));
                map.put("amount", Math.max(1, (int) number(item.get("count"), 1)));
                Object components = item.get("components");
                String name = customName(components);
                if (!name.isEmpty()) map.put("name", name);
                List<String> lore = lore(components);
                if (!lore.isEmpty()) map.put("lore", lore);
                Map<String, Integer> enchants = enchantments(components);
                if (!enchants.isEmpty()) map.put("enchants", enchants);
                out.add(map);
            }
        }
        return EdenMigratorPlugin.GSON.toJson(out);
    }

    private static String customName(Object raw) {
        if (!(raw instanceof Map<?, ?> components)) return "";
        return plainComponent(components.get("minecraft:custom_name"));
    }

    /** Lineas de descripcion del item (componente lore). */
    private static List<String> lore(Object raw) {
        List<String> out = new ArrayList<>();
        if (!(raw instanceof Map<?, ?> components)) return out;
        Object value = components.get("minecraft:lore");
        if (!(value instanceof List<?> lines)) return out;
        for (Object line : lines) {
            String text = plainComponent(line);
            if (!text.isEmpty() && out.size() < 20) out.add(text);
        }
        return out;
    }

    /** Texto visible de un componente: cadena JSON, SNBT o compuesto NBT. */
    private static String plainComponent(Object value) {
        if (value instanceof String text) return plainText(text);
        if (value instanceof Map<?, ?> map) return plainMap(map);
        return "";
    }

    private static String plainMap(Map<?, ?> map) {
        StringBuilder sb = new StringBuilder();
        Object text = map.get("text");
        if (text instanceof String string) sb.append(string);
        Object extra = map.get("extra");
        if (extra instanceof List<?> list) {
            for (Object item : list) sb.append(plainComponent(item));
        }
        return sb.toString().trim();
    }

    /** Encantamientos del item (components: enchantments o stored_enchantments). */
    private static Map<String, Integer> enchantments(Object raw) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (!(raw instanceof Map<?, ?> components)) return out;
        readEnchantments(components.get("minecraft:enchantments"), out);
        readEnchantments(components.get("minecraft:stored_enchantments"), out);
        return out;
    }

    private static void readEnchantments(Object value, Map<String, Integer> out) {
        if (value instanceof Map<?, ?> map) {
            Object levels = map.get("levels");
            Map<?, ?> source = levels instanceof Map<?, ?> levelMap ? levelMap : map;
            for (var entry : source.entrySet()) {
                String key = cleanKey(String.valueOf(entry.getKey()));
                if (key.isEmpty() || !(entry.getValue() instanceof Number number)) continue;
                out.put(key, Math.max(1, number.intValue()));
            }
            return;
        }
        if (!(value instanceof String text) || text.isBlank()) return;
        // Formato SNBT: {levels:{"minecraft:sharpness":5}}
        Matcher matcher = Pattern.compile("([a-z0-9_]+(?::[a-z0-9_]+)?)\"?\\s*:\\s*(\\d+)")
                .matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String key = matcher.group(1);
            if (key.equals("levels")) continue;
            out.put(key, Math.max(1, Integer.parseInt(matcher.group(2))));
        }
    }

    private static String cleanKey(String raw) {
        String key = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("minecraft:")) key = key.substring("minecraft:".length());
        // Se conservan los encantamientos de plugins (ej. excellentenchants:...).
        return key.matches("[a-z0-9_:/.-]{1,96}") ? key : "";
    }

    private static String plainText(String text) {
        try {
            JsonElement parsed = JsonParser.parseString(text);
            if (parsed.isJsonObject()) return plain(parsed.getAsJsonObject());
            if (parsed.isJsonPrimitive()) return parsed.getAsString().trim();
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String plain(JsonObject json) {
        StringBuilder sb = new StringBuilder();
        if (json.has("text") && json.get("text").isJsonPrimitive()) {
            sb.append(json.get("text").getAsString());
        }
        JsonElement extra = json.get("extra");
        if (extra != null && extra.isJsonArray()) {
            JsonArray array = extra.getAsJsonArray();
            for (JsonElement item : array) {
                if (item.isJsonObject()) sb.append(plain(item.getAsJsonObject()));
            }
        }
        return sb.toString().trim();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object value) {
        return (Map<String, Object>) value;
    }

    private static String text(Object value) {
        return value instanceof String text ? text.trim() : "";
    }

    private static long number(Object value, long fallback) {
        if (value instanceof Number number) return number.longValue();
        return fallback;
    }
}
