package com.eden.migrator.monitor;

import com.eden.migrator.EdenMigratorPlugin;
import com.eden.migrator.data.ProfileService;
import com.eden.migrator.util.Util;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Registra la IP de cada jugador y la geolocaliza como Plan.
 * Acepta las respuestas de ip-api.com y de ipwho.is.
 * Las IPs que fallan se reintentan con un limite de intentos.
 */
public final class GeoService {

    private final EdenMigratorPlugin plugin;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Map<String, Map<String, Object>> cache = new ConcurrentHashMap<>();
    private final Map<String, Integer> attempts = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<String> queue = new ConcurrentLinkedQueue<>();
    private ScheduledExecutorService worker;
    private volatile long lastRequest;
    private volatile long lastScan;
    private volatile boolean warned;

    public GeoService(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        refreshCache();
        if (!plugin.cfg().geoEnabled()) return;
        enqueuePending();
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "EdenMigrator-Geo");
            thread.setDaemon(true);
            return thread;
        });
        worker.scheduleWithFixedDelay(this::pump, 3, 2, TimeUnit.SECONDS);
    }

    public void stop() {
        if (worker != null) {
            worker.shutdownNow();
            worker = null;
        }
    }

    private void refreshCache() {
        for (Map<String, Object> row : plugin.db().ipRows(4000)) {
            String ip = String.valueOf(row.get("ip"));
            if (row.get("geo_status") == null) continue;
            int tries = number(row.get("geo_attempts")).intValue();
            if (tries > 0) attempts.put(ip, tries);
            if (cache.containsKey(ip)) continue;
            Map<String, Object> geo = new LinkedHashMap<>();
            geo.put("country", row.get("country"));
            geo.put("country_code", row.get("country_code"));
            geo.put("region", row.get("region"));
            geo.put("city", row.get("city"));
            geo.put("isp", row.get("isp"));
            geo.put("asn", row.get("asn"));
            geo.put("lat", row.get("lat"));
            geo.put("lon", row.get("lon"));
            geo.put("proxy", row.get("proxy"));
            geo.put("hosting", row.get("hosting"));
            geo.put("status", row.get("geo_status"));
            if ("ok".equals(String.valueOf(row.get("geo_status")))) cache.put(ip, geo);
        }
    }

    /** Guarda la IP y pide su geolocalizacion si falta. */
    public void track(String ip, UUID uuid, String name) {
        if (ip == null || ip.isBlank()) return;
        plugin.db().recordIp(ip, uuid, name);
        if (plugin.cfg().geoEnabled() && isPublic(ip) && !cache.containsKey(ip)) {
            enqueue(ip);
        }
    }

    public Map<String, Object> geoFor(String ip) {
        if (ip == null || ip.isBlank()) return null;
        Map<String, Object> geo = cache.get(ip);
        if (geo == null && plugin.cfg().geoEnabled() && isPublic(ip)) {
            enqueue(ip);
        }
        return geo;
    }

    private void enqueue(String ip) {
        if (!queue.contains(ip)) queue.add(ip);
    }

    private void enqueuePending() {
        long now = System.currentTimeMillis();
        long resolvedBefore = now - plugin.cfg().geoCacheDays() * 86400_000L;
        long retryBefore = now - plugin.cfg().geoRetryMinutes() * 60_000L;
        for (String ip : plugin.db().geoPending(resolvedBefore, retryBefore,
                plugin.cfg().geoMaxAttempts())) {
            if (isPublic(ip) && !cache.containsKey(ip)) enqueue(ip);
        }
    }

    private void pump() {
        try {
            if (!plugin.cfg().geoEnabled()) return;
            if (System.currentTimeMillis() - lastScan > 30_000) {
                lastScan = System.currentTimeMillis();
                enqueuePending();
            }
            if (queue.isEmpty()) return;
            long gap = Math.max(1200L, 60_000L / Math.max(1, plugin.cfg().geoRateLimit()));
            if (System.currentTimeMillis() - lastRequest < gap) return;
            String ip = queue.poll();
            int guard = 0;
            while (ip != null && (!isPublic(ip) || cache.containsKey(ip)) && guard++ < 50) {
                ip = queue.poll();
            }
            if (ip == null) return;
            lastRequest = System.currentTimeMillis();
            resolve(ip);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                plugin.getLogger().warning("Geolocalizacion: " + t.getMessage());
            }
        }
    }

    private void resolve(String ip) {
        String url = plugin.cfg().geoEndpoint().replace("{ip}", ip);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "EdenMigrator/1.0")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                failed(ip);
                return;
            }
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            Map<String, Object> geo = parseGeo(json);
            if (!Boolean.TRUE.equals(geo.get("ok"))) {
                failed(ip);
                return;
            }
            String country = str(geo.get("country"));
            String code = str(geo.get("country_code"));
            String region = str(geo.get("region"));
            String city = str(geo.get("city"));
            String isp = str(geo.get("isp"));
            String asn = str(geo.get("asn"));
            double lat = num(geo.get("lat"));
            double lon = num(geo.get("lon"));
            boolean proxy = Boolean.TRUE.equals(geo.get("proxy"));
            boolean hosting = Boolean.TRUE.equals(geo.get("hosting"));

            plugin.db().saveGeo(ip, "ok", country, code, region, city, isp, asn,
                    lat, lon, proxy, hosting, 0);
            attempts.remove(ip);

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("country", country);
            entry.put("country_code", code);
            entry.put("region", region);
            entry.put("city", city);
            entry.put("isp", isp);
            entry.put("asn", asn);
            entry.put("lat", lat);
            entry.put("lon", lon);
            entry.put("proxy", proxy ? 1 : 0);
            entry.put("hosting", hosting ? 1 : 0);
            entry.put("status", "ok");
            cache.put(ip, entry);
        } catch (Throwable t) {
            plugin.getLogger().fine("geo(" + ip + "): " + t.getMessage());
            failed(ip);
        }
    }

    /** Anota un fallo. Si ya hay un dato bueno, no lo pisa. */
    private void failed(String ip) {
        int tries = attempts.merge(ip, 1, Integer::sum);
        if (cache.containsKey(ip)) return;
        plugin.db().saveGeo(ip, "error", "", "", "", "", "", "", 0, 0, false, false, tries);
    }

    /**
     * Lee una respuesta de ip-api.com o de ipwho.is.
     * ip-api usa lat/lon; ipwho.is usa latitude/longitude y anida el ISP.
     */
    static Map<String, Object> parseGeo(JsonObject json) {
        Map<String, Object> out = new LinkedHashMap<>();
        String status = text(json, "status");
        boolean ok;
        if (!status.isBlank()) {
            ok = status.equalsIgnoreCase("success");
        } else if (json.has("success") && !json.get("success").isJsonNull()) {
            ok = bool(json, "success");
        } else {
            ok = !text(json, "country").isBlank();
        }
        out.put("ok", ok);
        if (!ok) return out;

        JsonObject connection = json.has("connection") && json.get("connection").isJsonObject()
                ? json.getAsJsonObject("connection") : null;

        String isp = text(json, "isp");
        String asn = text(json, "as");
        if (connection != null) {
            if (isp.isBlank()) isp = text(connection, "isp");
            if (isp.isBlank()) isp = text(connection, "org");
            if (asn.isBlank()) asn = text(connection, "asn");
        }

        out.put("country", firstText(json, "country", "country_name"));
        out.put("country_code", firstText(json, "countryCode", "country_code"));
        out.put("region", firstText(json, "regionName", "region"));
        out.put("city", text(json, "city"));
        out.put("isp", isp);
        out.put("asn", asn);
        out.put("lat", firstNumber(json, "lat", "latitude"));
        out.put("lon", firstNumber(json, "lon", "longitude"));
        out.put("proxy", bool(json, "proxy"));
        out.put("hosting", bool(json, "hosting"));
        return out;
    }

    /** Red completa: IPs, cuentas por IP, paises y cuentas que comparten IP. */
    public JsonObject network() {
        List<Map<String, Object>> rows = plugin.db().ipRows(4000);
        Map<String, JsonObject> groups = new LinkedHashMap<>();
        Map<String, JsonObject> countries = new LinkedHashMap<>();

        for (Map<String, Object> row : rows) {
            String ip = String.valueOf(row.get("ip"));
            JsonObject group = groups.computeIfAbsent(ip, key -> {
                JsonObject g = new JsonObject();
                g.addProperty("ip", key);
                g.add("accounts", new JsonArray());
                g.addProperty("first_seen", 0L);
                g.addProperty("last_seen", 0L);
                g.addProperty("joins", 0);
                g.addProperty("geo", false);
                return g;
            });
            JsonObject account = new JsonObject();
            UUID uuid = Util.parseUuid(String.valueOf(row.get("uuid")));
            String name = String.valueOf(row.get("name"));
            account.addProperty("uuid", String.valueOf(row.get("uuid")));
            account.addProperty("name", name);
            account.addProperty("head", ProfileService.headUrl(uuid, name,
                    Util.accountType(uuid, name)));
            account.addProperty("type_label", Util.typeLabel(Util.accountType(uuid, name)));
            account.addProperty("joins", number(row.get("joins")).intValue());
            account.addProperty("last_seen", number(row.get("last_seen")).longValue());
            group.getAsJsonArray("accounts").add(account);

            group.addProperty("first_seen", Math.min(
                    number(group.get("first_seen")).longValue() == 0 ? Long.MAX_VALUE
                            : number(group.get("first_seen")).longValue(),
                    number(row.get("first_seen")).longValue()));
            group.addProperty("last_seen", Math.max(number(group.get("last_seen")).longValue(),
                    number(row.get("last_seen")).longValue()));
            group.addProperty("joins", number(group.get("joins")).intValue()
                    + number(row.get("joins")).intValue());

            if (row.get("geo_status") != null && "ok".equals(String.valueOf(row.get("geo_status")))) {
                group.addProperty("geo", true);
                group.addProperty("country", str(row.get("country")));
                group.addProperty("country_code", str(row.get("country_code")));
                group.addProperty("region", str(row.get("region")));
                group.addProperty("city", str(row.get("city")));
                group.addProperty("isp", str(row.get("isp")));
                group.addProperty("asn", str(row.get("asn")));
                group.addProperty("lat", number(row.get("lat")).doubleValue());
                group.addProperty("lon", number(row.get("lon")).doubleValue());
                group.addProperty("proxy", number(row.get("proxy")).intValue() == 1);
                group.addProperty("hosting", number(row.get("hosting")).intValue() == 1);
                account.addProperty("country_code", str(row.get("country_code")));

                String code = str(row.get("country_code")).toUpperCase(Locale.ROOT);
                if (!code.isBlank()) {
                    JsonObject c = countries.computeIfAbsent(code, key -> {
                        JsonObject o = new JsonObject();
                        o.addProperty("code", key);
                        o.addProperty("country", "");
                        o.addProperty("accounts", 0);
                        o.addProperty("ips", 0);
                        return o;
                    });
                    c.addProperty("country", str(row.get("country")));
                    c.addProperty("accounts", c.get("accounts").getAsInt() + 1);
                }
            }
        }

        // Conteo de IPs por pais sin duplicar
        Map<String, java.util.Set<String>> countryIps = new LinkedHashMap<>();
        for (JsonObject group : groups.values()) {
            if (!group.get("geo").getAsBoolean()) continue;
            String code = str(group.get("country_code")).toUpperCase(Locale.ROOT);
            if (code.isBlank()) continue;
            countryIps.computeIfAbsent(code, k -> new java.util.HashSet<>())
                    .add(group.get("ip").getAsString());
        }
        countryIps.forEach((code, set) -> {
            JsonObject c = countries.get(code);
            if (c != null) c.addProperty("ips", set.size());
        });

        List<JsonObject> groupList = new ArrayList<>(groups.values());
        groupList.sort(Comparator.comparingLong((JsonObject g) -> g.get("last_seen").getAsLong()).reversed());

        List<JsonObject> shared = new ArrayList<>();
        for (JsonObject group : groupList) {
            if (group.getAsJsonArray("accounts").size() > 1) shared.add(group);
        }

        JsonArray countryList = new JsonArray();
        List<JsonObject> countryValues = new ArrayList<>(countries.values());
        countryValues.sort(Comparator.comparingInt((JsonObject c) -> c.get("accounts").getAsInt()).reversed());
        countryValues.forEach(countryList::add);

        int geoCount = 0;
        for (JsonObject group : groupList) if (group.get("geo").getAsBoolean()) geoCount++;

        JsonObject totals = new JsonObject();
        totals.addProperty("ips", groupList.size());
        totals.addProperty("geo", geoCount);
        java.util.Set<String> accounts = new java.util.HashSet<>();
        for (Map<String, Object> row : rows) accounts.add(String.valueOf(row.get("uuid")));
        totals.addProperty("accounts", accounts.size());
        totals.addProperty("countries", countryList.size());
        totals.addProperty("shared", shared.size());
        totals.addProperty("online", Bukkit.getOnlinePlayers().size());

        JsonObject out = new JsonObject();
        out.add("ips", toLimited(groupList, 600));
        out.add("countries", countryList);
        out.add("shared", toLimited(shared, 120));
        out.add("totals", totals);
        out.addProperty("enabled", plugin.cfg().geoEnabled());
        out.addProperty("pending", queue.size());
        out.addProperty("failed", attempts.size());
        return out;
    }

    private static JsonArray toLimited(List<JsonObject> list, int max) {
        JsonArray array = new JsonArray();
        for (int i = 0; i < Math.min(list.size(), max); i++) array.add(list.get(i));
        return array;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static Number number(Object value) {
        return value instanceof Number n ? n : 0;
    }

    private static double num(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0;
    }

    private static String text(JsonObject json, String key) {
        try {
            return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String firstText(JsonObject json, String... keys) {
        for (String key : keys) {
            String value = text(json, key);
            if (!value.isBlank()) return value;
        }
        return "";
    }

    private static double firstNumber(JsonObject json, String... keys) {
        for (String key : keys) {
            if (!json.has(key) || json.get(key).isJsonNull()) continue;
            try {
                return json.get(key).getAsDouble();
            } catch (Throwable ignored) {
            }
        }
        return 0;
    }

    private static boolean bool(JsonObject json, String key) {
        try {
            return json.has(key) && !json.get(key).isJsonNull() && json.get(key).getAsBoolean();
        } catch (Throwable t) {
            return false;
        }
    }

    /** true para IPs publicas (no privadas, loopback ni enlace local). */
    public static boolean isPublic(String ip) {
        if (ip == null || ip.isBlank()) return false;
        if (ip.contains(":")) return false;
        String[] parts = ip.split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            if (a == 10 || a == 127 || a == 0) return false;
            if (a == 192 && b == 168) return false;
            if (a == 172 && b >= 16 && b <= 31) return false;
            if (a == 169 && b == 254) return false;
            if (a == 100 && b >= 64 && b <= 127) return false;
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
