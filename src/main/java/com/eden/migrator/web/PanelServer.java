package com.eden.migrator.web;

import com.eden.migrator.EdenMigratorPlugin;
import com.eden.migrator.adapter.PluginCatalog;
import com.eden.migrator.util.Util;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Servidor HTTP del panel. Sirve la interfaz y la API JSON. */
public final class PanelServer {

    private final EdenMigratorPlugin plugin;
    private HttpServer server;
    private ExecutorService pool;

    public PanelServer(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        try {
            server = createServer();
            server.createContext("/api/", this::handleApi);
            server.createContext("/", this::handleStatic);
            pool = Executors.newFixedThreadPool(4, r -> {
                Thread thread = new Thread(r, "EdenMigrator-Panel");
                thread.setDaemon(true);
                return thread;
            });
            server.setExecutor(pool);
            server.start();
            boolean secure = server instanceof HttpsServer
                    || "proxy".equals(plugin.cfg().httpsMode());
            String scheme = secure ? "https://" : "http://";
            String publicUrl = plugin.cfg().publicUrl();
            plugin.getLogger().info("Panel web: " + scheme + plugin.cfg().bind() + ":"
                    + plugin.cfg().port()
                    + (publicUrl.isBlank() ? "" : " · publico: " + publicUrl));
        } catch (Exception e) {
            plugin.getLogger().severe("No se pudo iniciar el panel: " + e.getMessage());
            server = null;
        }
    }

    /** HTTPS con certificado propio si esta activo; si falla, HTTP normal. */
    private HttpServer createServer() throws Exception {
        InetSocketAddress address = new InetSocketAddress(plugin.cfg().bind(), plugin.cfg().port());
        if (plugin.cfg().https()) {
            try {
                HttpsServer secure = HttpsServer.create(address, 0);
                secure.setHttpsConfigurator(new HttpsConfigurator(PanelTls.context(
                        plugin.getDataFolder().toPath(), plugin.getLogger(),
                        plugin.cfg().keystore(), plugin.cfg().keystorePassword(),
                        plugin.cfg().publicHost())));
                return secure;
            } catch (Exception e) {
                plugin.getLogger().warning("HTTPS no disponible (" + e.getMessage()
                        + "). El panel sigue por HTTP sin cifrar.");
            }
        }
        return HttpServer.create(address, 0);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
    }

    // ------------------------------------------------------------------
    //  API
    // ------------------------------------------------------------------

    private void handleApi(HttpExchange exchange) throws IOException {
        try {
            if (!authorized(exchange)) {
                error(exchange, 401, "Clave del panel incorrecta o ausente.");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            Map<String, String> query = query(exchange);

            if (path.equals("/api/health")) {
                JsonObject json = new JsonObject();
                json.addProperty("ok", true);
                json.addProperty("plugin", "EdenMigrator");
                json.addProperty("panel", plugin.cfg().brand());
                json.addProperty("public_url", plugin.cfg().publicUrl());
                json.addProperty("https", plugin.cfg().httpsMode());
                send(exchange, 200, json);
                return;
            }
            if (path.equals("/api/status") && method.equals("GET")) {
                send(exchange, 200, onMain(plugin.profiles()::status));
                return;
            }
            if (path.equals("/api/online") && method.equals("GET")) {
                send(exchange, 200, EdenMigratorPlugin.GSON.toJsonTree(onMain(plugin.profiles()::online)));
                return;
            }
            if (path.equals("/api/players") && method.equals("GET")) {
                String search = query.getOrDefault("search", "");
                String type = query.getOrDefault("type", "all");
                int limit = Math.max(1, Math.min(parseInt(query.get("limit"), 200), 5000));
                send(exchange, 200, EdenMigratorPlugin.GSON.toJsonTree(
                        plugin.profiles().list(search, type, limit)));
                return;
            }
            if (path.equals("/api/history")) {
                if (method.equals("POST")) {
                    onMain(() -> {
                        plugin.history().start();
                        return true;
                    });
                }
                send(exchange, 200, plugin.history().status());
                return;
            }
            if (path.startsWith("/api/player/") && path.endsWith("/inventory")
                    && method.equals("GET")) {
                String raw = path.substring("/api/player/".length(),
                        path.length() - "/inventory".length());
                UUID uuid = Util.parseUuid(raw);
                if (uuid == null) {
                    error(exchange, 400, "UUID invalido.");
                    return;
                }
                send(exchange, 200, onMain(() -> plugin.profiles().inventory(uuid)));
                return;
            }
            if (path.startsWith("/api/player/") && method.equals("GET")) {
                UUID uuid = Util.parseUuid(path.substring("/api/player/".length()));
                if (uuid == null) {
                    error(exchange, 400, "UUID invalido.");
                    return;
                }
                send(exchange, 200, plugin.profiles().detail(uuid));
                return;
            }
            if (path.startsWith("/api/references/") && method.equals("GET")) {
                UUID uuid = Util.parseUuid(path.substring("/api/references/".length()));
                if (uuid == null) {
                    error(exchange, 400, "UUID invalido.");
                    return;
                }
                String name = query.getOrDefault("name", "");
                send(exchange, 200, plugin.migrations().scanner().scan(uuid, name));
                return;
            }
            if (path.equals("/api/deaths") && method.equals("GET")) {
                int limit = Math.min(parseInt(query.get("limit"), 60), 200);
                send(exchange, 200, EdenMigratorPlugin.GSON.toJsonTree(plugin.db().deaths(null, limit)));
                return;
            }
            if (path.equals("/api/suspicion") && method.equals("GET")) {
                JsonObject json = new JsonObject();
                json.add("players", EdenMigratorPlugin.GSON.toJsonTree(plugin.db().suspicionTop(50)));
                json.add("recent", EdenMigratorPlugin.GSON.toJsonTree(
                        plugin.db().suspicionRecent(40)));
                send(exchange, 200, json);
                return;
            }
            if (path.equals("/api/monitor") && method.equals("GET")) {
                send(exchange, 200, onMain(() -> plugin.monitor().snapshot()));
                return;
            }
            if (path.equals("/api/tab") && method.equals("GET")) {
                send(exchange, 200, onMain(() -> plugin.monitor().tab()));
                return;
            }
            if (path.equals("/api/network") && method.equals("GET")) {
                send(exchange, 200, plugin.geo().network());
                return;
            }
            if (path.equals("/api/plugins") && method.equals("GET")) {
                send(exchange, 200, onMain(() -> PluginCatalog.report(plugin)));
                return;
            }
            if (path.equals("/api/jobs") && method.equals("GET")) {
                send(exchange, 200, EdenMigratorPlugin.GSON.toJsonTree(plugin.migrations().history(20)));
                return;
            }
            if (path.startsWith("/api/jobs/") && method.equals("GET")) {
                var job = plugin.migrations().job(path.substring("/api/jobs/".length()));
                if (job == null) {
                    error(exchange, 404, "Trabajo no encontrado.");
                    return;
                }
                send(exchange, 200, job.toJson());
                return;
            }
            if (path.equals("/api/migrate") && method.equals("POST")) {
                UUID from = Util.parseUuid(query.get("from"));
                UUID to = Util.parseUuid(query.get("to"));
                String operator = exchange.getRequestHeaders().getFirst("X-Operator");
                try {
                    String id = plugin.migrations().start(from, to,
                            operator == null ? "panel" : operator);
                    JsonObject json = new JsonObject();
                    json.addProperty("id", id);
                    json.addProperty("ok", true);
                    send(exchange, 200, json);
                } catch (IllegalArgumentException e) {
                    error(exchange, 400, e.getMessage());
                }
                return;
            }
            if (path.equals("/api/reload") && method.equals("POST")) {
                onMain(() -> {
                    plugin.reloadAll();
                    return true;
                });
                JsonObject json = new JsonObject();
                json.addProperty("ok", true);
                send(exchange, 200, json);
                return;
            }
            error(exchange, 404, "Ruta no encontrada.");
        } catch (Throwable t) {
            plugin.getLogger().warning("Panel API: " + t);
            error(exchange, 500, "Error interno: " + t.getMessage());
        } finally {
            exchange.close();
        }
    }

    /** Ejecuta en el hilo principal de Paper y espera el resultado. */
    private <T> T onMain(Callable<T> task) throws Exception {
        if (Bukkit.isPrimaryThread()) return task.call();
        return Bukkit.getScheduler().callSyncMethod(plugin, task).get(10, TimeUnit.SECONDS);
    }

    private boolean authorized(HttpExchange exchange) {
        String token = plugin.cfg().token();
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            if (constantEquals(header.substring(7).trim(), token)) return true;
        }
        String custom = exchange.getRequestHeaders().getFirst("X-Panel-Token");
        if (custom != null && constantEquals(custom.trim(), token)) return true;
        String query = query(exchange).get("token");
        return query != null && constantEquals(query, token);
    }

    private static boolean constantEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int result = 0;
        for (int i = 0; i < a.length(); i++) result |= a.charAt(i) ^ b.charAt(i);
        return result == 0;
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/") || path.isEmpty()) path = "/index.html";
        if (path.contains("..")) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        String resource = "web" + path;
        try (InputStream in = plugin.getResource(resource)) {
            if (in == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            byte[] body = in.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", contentType(path));
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
    }

    private static String contentType(String path) {
        if (path.endsWith(".html")) return "text/html; charset=utf-8";
        if (path.endsWith(".css")) return "text/css; charset=utf-8";
        if (path.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (path.endsWith(".svg")) return "image/svg+xml";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> out = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            out.put(decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
        }
        return out;
    }

    private static String decode(String value) {
        return java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static void send(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] body = EdenMigratorPlugin.GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static void error(HttpExchange exchange, int status, String message) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("error", message);
        send(exchange, status, json);
    }

}
