package com.eden.migrator.adapter;

import com.eden.migrator.EdenMigratorPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Resuelve rutas dentro de la carpeta plugins, con soporte de comodines. */
final class PluginFiles {

    private PluginFiles() {
    }

    static List<File> resolve(EdenMigratorPlugin plugin, String pattern) {
        File root = plugin.getDataFolder().getParentFile();
        if (root == null) return List.of();
        if (!pattern.contains("*")) {
            File file = new File(root, pattern);
            return file.exists() ? List.of(file) : List.of();
        }
        int slash = pattern.lastIndexOf('/');
        String dirPart = slash < 0 ? "" : pattern.substring(0, slash);
        String namePart = slash < 0 ? pattern : pattern.substring(slash + 1);
        File dir = new File(root, dirPart);
        File[] files = dir.listFiles();
        if (files == null) return List.of();
        Pattern regex = glob(namePart);
        List<File> out = new ArrayList<>();
        for (File file : files) {
            if (regex.matcher(file.getName()).matches()) out.add(file);
        }
        return out;
    }

    static File resolveOne(EdenMigratorPlugin plugin, String pattern, String uuid, String plain,
                           String name) {
        String path = pattern
                .replace("{uuid}", uuid)
                .replace("{uuid_plain}", plain)
                .replace("{name}", name == null ? "" : name);
        File root = plugin.getDataFolder().getParentFile();
        return root == null ? null : new File(root, path);
    }

    private static Pattern glob(String glob) {
        StringBuilder sb = new StringBuilder("^");
        for (char ch : glob.toCharArray()) {
            if (ch == '*') sb.append(".*");
            else sb.append(Pattern.quote(String.valueOf(ch)));
        }
        sb.append('$');
        return Pattern.compile(sb.toString());
    }
}
