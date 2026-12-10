package com.eden.migrator.adapter;

import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Datos del jugador guardados por el servidor: inventario, enderchest, logros, estadisticas. */
public final class VanillaAdapter implements DataAdapter {

    @Override
    public String id() {
        return "vanilla";
    }

    @Override
    public String label() {
        return "Datos del jugador (inventario, enderchest, logros, estadisticas)";
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        String from = ctx.from().toString();
        String to = ctx.to().toString();
        int copied = 0;
        List<String> mismatched = new ArrayList<>();
        List<File> roots = worldFolders();
        List<File> allRoots = new ArrayList<>(roots);
        for (File root : roots) allRoots.addAll(dimensionFolders(root));
        for (File root : allRoots) {
            // Formato clasico y formato nuevo de Paper 26.x.
            String[][] files = {
                    {"playerdata", from + ".dat", to + ".dat"},
                    {"players/data", from + ".dat", to + ".dat"},
                    {"stats", from + ".json", to + ".json"},
                    {"players/stats", from + ".json", to + ".json"},
                    {"advancements", from + ".json", to + ".json"},
                    {"players/advancements", from + ".json", to + ".json"}
            };
            for (String[] entry : files) {
                int result = copyFile(ctx, root, entry[0], entry[1], entry[2], mismatched);
                if (result > 0) copied++;
            }
        }
        if (!mismatched.isEmpty()) {
            return Outcome.fail(copied + " archivo(s) copiados, pero " + mismatched.size()
                    + " no coinciden con el origen: " + String.join(", ", mismatched) + ".");
        }
        if (copied == 0) {
            ctx.log().accept("No encontre datos de jugador. Carpetas revisadas: " + allRoots);
            return Outcome.skip("No hay archivos de jugador del emisor.");
        }
        return Outcome.ok(copied + " archivos copiados y verificados (" + from.substring(0, 8)
                + " » " + to.substring(0, 8) + ").");
    }

    /** 1 = copiado, 0 = no existe, -1 = no coincide. */
    private int copyFile(MigrationContext ctx, File root, String folder, String fromName,
                         String toName, List<String> mismatched) {
        File source = new File(new File(root, folder), fromName);
        if (!source.isFile()) return 0;
        File target = new File(new File(root, folder), toName);
        try {
            if (ctx.copyVerified(source, target)) return 1;
            mismatched.add(folder + "/" + toName);
            return -1;
        } catch (Exception e) {
            ctx.log().accept("Error copiando " + source.getName() + ": " + e.getMessage());
            mismatched.add(folder + "/" + toName);
            return -1;
        }
    }

    private List<File> worldFolders() {
        List<File> roots = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (World world : Bukkit.getWorlds()) addRoot(roots, seen, world.getWorldFolder());
        File[] candidates = Bukkit.getWorldContainer().listFiles(File::isDirectory);
        if (candidates != null) {
            for (File dir : candidates) {
                if (new File(dir, "playerdata").isDirectory()
                        || new File(dir, "players/data").isDirectory()) {
                    addRoot(roots, seen, dir);
                }
            }
        }
        return roots;
    }

    /** Dimensiones nuevas de Paper: <mundo>/dimensions/<namespace>/<dimension>. */
    private List<File> dimensionFolders(File root) {
        List<File> out = new ArrayList<>();
        File[] namespaces = new File(root, "dimensions").listFiles(File::isDirectory);
        if (namespaces == null) return out;
        for (File namespace : namespaces) {
            File[] dims = namespace.listFiles(File::isDirectory);
            if (dims == null) continue;
            for (File dim : dims) {
                if (new File(dim, "playerdata").isDirectory()
                        || new File(dim, "players/data").isDirectory()) {
                    out.add(dim);
                }
            }
        }
        return out;
    }

    private void addRoot(List<File> roots, Set<String> seen, File dir) {
        try {
            File canonical = dir.getCanonicalFile();
            if (seen.add(canonical.getPath())) roots.add(canonical);
        } catch (Exception ignored) {
        }
    }
}
