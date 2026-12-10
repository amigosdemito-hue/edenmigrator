package com.eden.migrator.web;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Certificado del panel. Usa el .p12 del usuario si esta configurado;
 * si no, genera un certificado propio en el primer arranque.
 */
final class PanelTls {

    private static final String ALIAS = "edenpanel";
    private static final String FILE = "panel-selfsigned.p12";
    private static final char[] PASSWORD = "edenpanel-local".toCharArray();

    private PanelTls() {
    }

    /** SSLContext listo para el panel. */
    static SSLContext context(Path folder, Logger log, String keystore, String password,
                              String publicHost) throws Exception {
        if (keystore != null && !keystore.isBlank()) {
            Path custom = customStore(folder, keystore);
            if (custom == null) {
                log.warning("No existe el certificado " + keystore
                        + ". Se usa el certificado interno del panel.");
            } else {
                char[] pass = password == null ? new char[0] : password.toCharArray();
                try {
                    X509Certificate cert = certificate(custom, pass);
                    if (cert == null) throw new IllegalStateException("no tiene certificado");
                    if (cert.getNotAfter().before(new Date())) {
                        throw new IllegalStateException("caduco el "
                                + cert.getNotAfter().toInstant()
                                .atZone(ZoneId.systemDefault()).toLocalDate());
                    }
                    SSLContext context = load(custom, pass);
                    log.info("Certificado del panel: " + subject(cert) + " · vence "
                            + cert.getNotAfter().toInstant()
                            .atZone(ZoneId.systemDefault()).toLocalDate());
                    warnNames(cert, publicHost, log);
                    return context;
                } catch (Exception e) {
                    log.warning("No se pudo usar " + custom.getFileName() + " ("
                            + e.getMessage() + "). Se usa el certificado interno del panel.");
                }
            }
        }
        Path store = folder.resolve(FILE);
        Set<String> names = names(publicHost);
        if (!usable(store, names)) {
            generate(folder, store, names, log);
        }
        return load(store, PASSWORD);
    }

    private static SSLContext load(Path store, char[] password) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, password);
        }
        KeyManagerFactory factory = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        return context;
    }

    /** Ruta del .p12 propio: absoluta o dentro de la carpeta del plugin. */
    private static Path customStore(Path folder, String value) {
        Path path = Path.of(value.trim());
        if (!path.isAbsolute()) path = folder.resolve(path);
        return Files.isRegularFile(path) ? path : null;
    }

    private static X509Certificate certificate(Path store, char[] password) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, password);
        }
        for (String alias : Collections.list(keys.aliases())) {
            Certificate cert = keys.getCertificate(alias);
            if (cert instanceof X509Certificate x509) return x509;
        }
        return null;
    }

    private static String subject(X509Certificate cert) {
        String name = cert.getSubjectX500Principal().getName();
        int cn = name.indexOf("CN=");
        if (cn < 0) return name;
        String rest = name.substring(cn + 3);
        int comma = rest.indexOf(',');
        return comma > 0 ? rest.substring(0, comma) : rest;
    }

    /** Avisa si el certificado no cubre el subdominio configurado. */
    private static void warnNames(X509Certificate cert, String publicHost, Logger log) {
        if (publicHost == null || publicHost.isBlank()) return;
        String host = publicHost.trim();
        int colon = host.indexOf(':');
        if (colon > 0) host = host.substring(0, colon);
        try {
            Set<String> names = alternativeNames(cert);
            boolean ip = host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
            if (!names.contains((ip ? "IP:" : "DNS:") + host)) {
                log.warning("El certificado no incluye " + host
                        + ". El navegador puede avisar que el nombre no coincide.");
            }
        } catch (Exception ignored) {
            // Sin nombres legibles no hay aviso.
        }
    }

    /** true si el archivo existe, no caduca pronto y cubre todos los nombres. */
    private static boolean usable(Path store, Set<String> names) {
        if (!Files.isRegularFile(store)) return false;
        try (InputStream in = Files.newInputStream(store)) {
            KeyStore keys = KeyStore.getInstance("PKCS12");
            keys.load(in, PASSWORD);
            if (!keys.containsAlias(ALIAS)) return false;
            Certificate certificate = keys.getCertificate(ALIAS);
            if (!(certificate instanceof X509Certificate cert)) return false;
            Date limit = new Date(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30));
            if (!cert.getNotAfter().after(limit)) return false;
            return alternativeNames(cert).containsAll(names);
        } catch (Exception e) {
            return false;
        }
    }

    private static Set<String> alternativeNames(X509Certificate cert) throws Exception {
        Set<String> out = new LinkedHashSet<>();
        java.util.Collection<List<?>> entries = cert.getSubjectAlternativeNames();
        if (entries == null) return out;
        for (List<?> entry : entries) {
            if (entry.size() < 2) continue;
            Object type = entry.get(0);
            Object value = entry.get(1);
            if (!(type instanceof Integer kind) || value == null) continue;
            if (kind == 7) out.add("IP:" + value);
            if (kind == 2) out.add("DNS:" + value);
        }
        return out;
    }

    private static void generate(Path folder, Path store, Set<String> names, Logger log)
            throws Exception {
        Files.createDirectories(folder);
        Files.deleteIfExists(store);
        List<String> command = new java.util.ArrayList<>();
        command.add(keytool());
        command.add("-genkeypair");
        command.add("-alias");
        command.add(ALIAS);
        command.add("-keyalg");
        command.add("RSA");
        command.add("-keysize");
        command.add("2048");
        command.add("-validity");
        command.add("3650");
        command.add("-storetype");
        command.add("PKCS12");
        command.add("-keystore");
        command.add(store.toAbsolutePath().toString());
        command.add("-storepass");
        command.add(new String(PASSWORD));
        command.add("-keypass");
        command.add(new String(PASSWORD));
        command.add("-dname");
        command.add("CN=EdenMigrator Panel");
        command.add("-ext");
        command.add("SAN=" + String.join(",", names));

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("keytool no termino a tiempo.");
        }
        if (process.exitValue() != 0 || !Files.isRegularFile(store)) {
            throw new IllegalStateException("keytool fallo: " + output);
        }
        log.info("Certificado del panel generado en " + store.getFileName()
                + " (valido 10 anios).");
    }

    /** Nombres del certificado propio: IP locales, localhost y el host publico. */
    private static Set<String> names(String publicHost) {
        Set<String> names = new LinkedHashSet<>();
        names.add("IP:127.0.0.1");
        names.add("DNS:localhost");
        try {
            var interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) continue;
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()
                            && !address.isLinkLocalAddress()) {
                        names.add("IP:" + address.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
            // Sin nombres extra el certificado sigue sirviendo para localhost.
        }
        if (publicHost != null && !publicHost.isBlank()) {
            String host = publicHost.trim();
            int colon = host.indexOf(':');
            if (colon > 0) host = host.substring(0, colon);
            names.add(host.matches("\\d{1,3}(\\.\\d{1,3}){3}")
                    ? "IP:" + host : "DNS:" + host);
        }
        return names;
    }

    private static String keytool() {
        Path local = Path.of(System.getProperty("java.home"), "bin", "keytool");
        return Files.isRegularFile(local) ? local.toString() : "keytool";
    }
}
