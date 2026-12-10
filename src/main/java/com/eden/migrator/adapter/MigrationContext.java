package com.eden.migrator.adapter;

import com.eden.migrator.EdenMigratorPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.Consumer;

/** Datos compartidos por los adaptadores durante una migracion. */
public final class MigrationContext {

    private final EdenMigratorPlugin plugin;
    private final String jobId;
    private final UUID from;
    private final UUID to;
    private final String fromName;
    private final String toName;
    private final File backupDir;
    private final Consumer<String> log;

    public MigrationContext(EdenMigratorPlugin plugin, String jobId, UUID from, String fromName,
                            UUID to, String toName, Consumer<String> log) {
        this.plugin = plugin;
        this.jobId = jobId;
        this.from = from;
        this.fromName = fromName;
        this.to = to;
        this.toName = toName;
        this.log = log;
        this.backupDir = new File(new File(plugin.getDataFolder(), "backups"), jobId);
    }

    public EdenMigratorPlugin plugin() { return plugin; }
    public String jobId() { return jobId; }
    public UUID from() { return from; }
    public UUID to() { return to; }
    public String fromName() { return fromName; }
    public String toName() { return toName; }
    public Consumer<String> log() { return log; }

    /** Copia un archivo a la carpeta de respaldo del trabajo. */
    public void backup(File file) {
        if (file == null || !file.isFile()) return;
        try {
            Path root = plugin.getDataFolder().toPath().toAbsolutePath().normalize().getParent();
            if (root == null) root = plugin.getDataFolder().toPath().toAbsolutePath();
            if (root.getParent() != null) root = root.getParent();
            Path source = file.toPath().toAbsolutePath().normalize();
            Path relative;
            try {
                relative = root.relativize(source);
            } catch (IllegalArgumentException e) {
                relative = Path.of(file.getName());
            }
            if (relative.startsWith("..")) relative = Path.of(file.getName());
            Path target = backupDir.toPath().resolve(relative.toString().replace(':', '_'));
            Files.createDirectories(target.getParent());
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.accept("Aviso: no se pudo respaldar " + file.getName() + ": " + e.getMessage());
        }
    }

    /** Guarda un respaldo de texto (por ejemplo un volcado SQL). */
    public void backupText(String name, String content) {
        try {
            Files.createDirectories(backupDir.toPath());
            Files.writeString(backupDir.toPath().resolve(name), content, StandardCharsets.UTF_8);
            log.accept("Respaldo guardado: " + name);
        } catch (IOException e) {
            log.accept("Aviso: no se pudo guardar " + name + ": " + e.getMessage());
        }
    }

    /**
     * Copia y comprueba que el destino quedo igual al origen.
     * Devuelve false si el archivo no existe o los bytes no coinciden.
     */
    public boolean copyVerified(File from, File to) throws IOException {
        if (!from.isFile()) return false;
        copy(from, to);
        if (!to.isFile()) {
            log.accept("Fallo: no se creo " + to.getName() + ".");
            return false;
        }
        String source = sha256(from);
        String target = sha256(to);
        if (!source.equals(target)) {
            log.accept("Fallo de verificacion: " + to.getName() + " no coincide con el origen ("
                    + source.substring(0, 12) + " » " + target.substring(0, 12) + ").");
            return false;
        }
        log.accept("Verificado " + to.getName() + " (SHA-256 " + source.substring(0, 12) + ").");
        return true;
    }

    private static String sha256(File file) throws IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (var stream = Files.newInputStream(file.toPath())) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = stream.read(buffer)) > 0) digest.update(buffer, 0, read);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 no disponible", e);
        }
    }

    /** Copia from -> to con respaldo previo del destino. */
    public boolean copy(File from, File to) throws IOException {
        if (!from.isFile()) return false;
        Files.createDirectories(to.getParentFile().toPath());
        if (to.isFile()) backup(to);
        Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        log.accept("Copiado " + from.getName() + " » " + to.getName());
        return true;
    }
}
