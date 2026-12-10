package com.eden.migrator.util;

import com.eden.migrator.EdenMigratorPlugin;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Utilidades comunes: uuid, tipos de cuenta, serializacion de items. */
public final class Util {

    private Util() {}

    public enum AccountType {
        JAVA_PREMIUM, JAVA_OFFLINE, BEDROCK
    }

    public static UUID parseUuid(String raw) {
        if (raw == null) return null;
        String clean = raw.trim().replace("-", "");
        if (clean.length() != 32) return null;
        try {
            return new UUID(
                    Long.parseUnsignedLong(clean.substring(0, 16), 16),
                    Long.parseUnsignedLong(clean.substring(16), 16));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Floodgate usa uuid con todos los bits altos en cero y nombre con punto.
     * Las cuentas offline usan uuid version 3; las premium, version 4.
     */
    public static AccountType accountType(UUID uuid, String name) {
        if (uuid == null) return AccountType.JAVA_OFFLINE;
        if (uuid.getMostSignificantBits() == 0L || (name != null && name.startsWith("."))) {
            return AccountType.BEDROCK;
        }
        return uuid.version() == 4 ? AccountType.JAVA_PREMIUM : AccountType.JAVA_OFFLINE;
    }

    public static String typeLabel(AccountType type) {
        return switch (type) {
            case JAVA_PREMIUM -> "Java Premium";
            case JAVA_OFFLINE -> "Java No Premium";
            case BEDROCK -> "Bedrock";
        };
    }

    public static String typeKey(AccountType type) {
        return switch (type) {
            case JAVA_PREMIUM -> "java";
            case JAVA_OFFLINE -> "offline";
            case BEDROCK -> "bedrock";
        };
    }

    public static String plain(net.kyori.adventure.text.Component component) {
        if (component == null) return "";
        try {
            return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(component);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Serializa inventario a JSON compacto para la vista previa del panel. */
    public static String itemsToJson(ItemStack[] items) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (items != null) {
            for (int i = 0; i < items.length; i++) {
                ItemStack item = items[i];
                if (item == null || item.getType().isAir()) continue;
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("slot", i);
                map.put("type", item.getType().name());
                map.put("amount", item.getAmount());
                String name = displayName(item);
                if (!name.isEmpty()) map.put("name", name);
                List<String> lore = lore(item);
                if (!lore.isEmpty()) map.put("lore", lore);
                Map<String, Integer> enchants = enchants(item);
                if (!enchants.isEmpty()) map.put("enchants", enchants);
                out.add(map);
            }
        }
        return EdenMigratorPlugin.GSON.toJson(out);
    }

    public static String displayName(ItemStack item) {
        try {
            if (item.getItemMeta() != null && item.getItemMeta().hasDisplayName()) {
                return plain(item.getItemMeta().displayName());
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** Descripcion (lore) del item, sin colores ni lineas vacias. */
    public static List<String> lore(ItemStack item) {
        List<String> out = new ArrayList<>();
        try {
            var meta = item.getItemMeta();
            if (meta == null || !meta.hasLore()) return out;
            var lines = meta.lore();
            if (lines == null) return out;
            for (var line : lines) {
                String text = plain(line).trim();
                if (!text.isEmpty() && out.size() < 20) out.add(text);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Encantamientos del item: clave sin "minecraft:" y nivel. */
    public static Map<String, Integer> enchants(ItemStack item) {
        Map<String, Integer> out = new LinkedHashMap<>();
        try {
            var meta = item.getItemMeta();
            if (meta == null || !meta.hasEnchants()) return out;
            for (var entry : meta.getEnchants().entrySet()) {
                out.put(entry.getKey().getKey().getKey(), entry.getValue());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
