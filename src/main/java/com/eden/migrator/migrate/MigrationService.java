package com.eden.migrator.migrate;

import com.eden.migrator.EdenMigratorPlugin;
import com.eden.migrator.adapter.DataAdapter;
import com.eden.migrator.adapter.EssentialsAdapter;
import com.eden.migrator.adapter.InternalDbAdapter;
import com.eden.migrator.adapter.LuckPermsAdapter;
import com.eden.migrator.adapter.MigrationContext;
import com.eden.migrator.adapter.PluginCatalog;
import com.eden.migrator.adapter.ReferenceScanner;
import com.eden.migrator.adapter.VanillaAdapter;
import com.eden.migrator.adapter.VaultAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Ejecuta las migraciones en un hilo aparte. */
public final class MigrationService {

    private final EdenMigratorPlugin plugin;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "EdenMigrator-Worker");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<UUID> frozen = ConcurrentHashMap.newKeySet();
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final ReferenceScanner referenceScanner;

    public MigrationService(EdenMigratorPlugin plugin) {
        this.plugin = plugin;
        this.referenceScanner = new ReferenceScanner(plugin);
    }

    public void shutdown() {
        worker.shutdownNow();
    }

    public boolean isFrozen(UUID uuid) {
        return frozen.contains(uuid);
    }

    public ReferenceScanner scanner() {
        return referenceScanner;
    }

    public Job job(String id) {
        Job memory = jobs.get(id);
        if (memory != null) return memory;
        Map<String, Object> row = plugin.db().job(id);
        return row == null ? null : Job.fromRow(row);
    }

    public List<JsonObject> history(int limit) {
        List<JsonObject> out = new ArrayList<>();
        for (Map<String, Object> row : plugin.db().jobs(limit)) {
            Job job = Job.fromRow(row);
            if (job != null) out.add(job.toJson());
        }
        return out;
    }

    public String start(UUID from, UUID to, String operator) {
        if (from == null || to == null) throw new IllegalArgumentException("Cuenta invalida.");
        if (from.equals(to)) throw new IllegalArgumentException("Las cuentas deben ser distintas.");
        if (!plugin.db().hasJoined(to)) {
            throw new IllegalArgumentException("La cuenta receptora debe haber entrado al menos una vez.");
        }
        if (plugin.db().activeJob(from) != null || plugin.db().activeJob(to) != null) {
            throw new IllegalArgumentException("Una de las cuentas ya tiene una migracion en curso.");
        }

        String fromName = nameOf(from);
        String toName = nameOf(to);
        List<DataAdapter> adapters = adapters();
        List<String> names = new ArrayList<>();
        names.add("Congelar cuentas y expulsar");
        names.add("Preparar copia de seguridad");
        for (DataAdapter adapter : adapters) names.add(adapter.label());
        names.add("Referencias en otros plugins");
        names.add("Liberar cuentas");
        Job job = new Job(UUID.randomUUID().toString().substring(0, 12), from, to, fromName, toName,
                operator, names);
        jobs.put(job.id, job);
        plugin.db().createJob(job.id, from, fromName, to, toName, operator, job.stepsJson());
        worker.submit(() -> run(job, adapters));
        return job.id;
    }

    /** Adaptadores activos: los propios y los de la lista de plugins externos. */
    private List<DataAdapter> adapters() {
        List<DataAdapter> out = new ArrayList<>();
        if (plugin.cfg().pluginEnabled("vanilla")) out.add(new VanillaAdapter());
        if (plugin.cfg().pluginEnabled("essentials")) out.add(new EssentialsAdapter());
        if (plugin.cfg().pluginEnabled("luckperms")) out.add(new LuckPermsAdapter());
        if (plugin.cfg().pluginEnabled("vault")) out.add(new VaultAdapter());
        if (plugin.cfg().pluginEnabled("internal")) out.add(new InternalDbAdapter());
        out.addAll(PluginCatalog.adapters(plugin));
        out.removeIf(adapter -> !adapter.available());
        return out;
    }

    private String nameOf(UUID uuid) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
        return player.getName() == null ? uuid.toString().substring(0, 8) : player.getName();
    }

    private void run(Job job, List<DataAdapter> adapters) {
        MigrationContext ctx = new MigrationContext(plugin, job.id, job.from, job.fromName,
                job.to, job.toName, job::log);
        try {
            step(job, 0, () -> {
                kick(job.from);
                kick(job.to);
                if (!waitOffline(job.from) || !waitOffline(job.to)) {
                    return DataAdapter.Outcome.fail("Las cuentas no salieron a tiempo.");
                }
                return DataAdapter.Outcome.ok("Cuentas congeladas. Nadie puede entrar hasta terminar.");
            });

            step(job, 1, () -> {
                if (!plugin.cfg().backup()) return DataAdapter.Outcome.skip("Copia desactivada.");
                File dir = new File(new File(plugin.getDataFolder(), "backups"), job.id);
                if (dir.mkdirs() || dir.isDirectory()) {
                    return DataAdapter.Outcome.ok("Carpeta de respaldo creada: backups/" + job.id);
                }
                return DataAdapter.Outcome.fail("No se pudo crear la carpeta de respaldo.");
            });

            int index = 2;
            for (DataAdapter adapter : adapters) {
                runAdapter(job, index++, adapter, ctx);
            }

            step(job, index++, () -> referenceScanner.rewrite(ctx));

            step(job, index, () -> DataAdapter.Outcome.ok("Cuentas liberadas. Ya pueden entrar."));

            job.state = "FINISHED";
            job.log("Migracion terminada: " + job.fromName + " » " + job.toName);
            announce("<green>Migracion terminada:</green> <white>" + job.fromName + "</white> "
                    + "<dark_gray>»</dark_gray> <white>" + job.toName + "</white>");
        } catch (Throwable t) {
            job.state = "FAILED";
            if (t instanceof StepFailure) {
                job.log("Migracion detenida: un paso fallo. Revisa el detalle.");
            } else {
                job.log("Error grave: " + t);
            }
            announce("<red>La migracion fallo.</red> <gray>" + job.fromName + " » "
                    + job.toName + ". Revisa el panel.</gray>");
        } finally {
            frozen.remove(job.from);
            frozen.remove(job.to);
            job.finished = System.currentTimeMillis();
            plugin.db().finishJob(job.id, job.state, job.stepsJson(), job.logText());
        }
    }

    private void runAdapter(Job job, int index, DataAdapter adapter, MigrationContext ctx) {
        step(job, index, () -> {
            if (!adapter.available()) {
                return DataAdapter.Outcome.skip("Plugin no instalado.");
            }
            job.log("Ejecutando " + adapter.label());
            return adapter.run(ctx);
        });
    }

    private void step(Job job, int index, StepBody body) {
        Step step = job.steps.get(index);
        step.state = "RUNNING";
        long start = System.currentTimeMillis();
        try {
            DataAdapter.Outcome outcome = body.run();
            step.ms = System.currentTimeMillis() - start;
            step.state = outcome.ok() ? (outcome.skipped() ? "SKIP" : "OK") : "FAIL";
            step.detail = outcome.detail();
            job.log(step.name + ": " + outcome.detail());
            if (!outcome.ok()) throw new StepFailure();
        } catch (StepFailure failure) {
            throw failure;
        } catch (Throwable t) {
            step.state = "FAIL";
            step.detail = String.valueOf(t.getMessage());
            step.ms = System.currentTimeMillis() - start;
            job.log(step.name + ": error " + t);
            throw new StepFailure();
        } finally {
            plugin.db().updateJob(job.id, "RUNNING", job.stepsJson(), job.logText());
        }
    }

    private void kick(UUID uuid) {
        frozen.add(uuid);
        Bukkit.getScheduler().runTask(plugin, () -> {
            var player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.kick(MiniMessage.miniMessage().deserialize(plugin.cfg().kickMessage()));
            }
        });
    }

    private boolean waitOffline(UUID uuid) {
        long deadline = System.currentTimeMillis() + plugin.cfg().freezeTimeout() * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (Bukkit.getPlayer(uuid) == null) return true;
            try {
                Thread.sleep(400L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return Bukkit.getPlayer(uuid) == null;
    }

    private void announce(String message) {
        var component = MiniMessage.miniMessage().deserialize(
                "<dark_gray>[</dark_gray><gradient:#FFB300:#FFE082><bold>EDEN</bold></gradient><dark_gray>]</dark_gray> "
                        + message);
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (var player : Bukkit.getOnlinePlayers()) {
                if (player.hasPermission("eden.migrator.admin")) player.sendMessage(component);
            }
            plugin.getLogger().info(message.replaceAll("<[^>]+>", ""));
        });
    }

    @FunctionalInterface
    private interface StepBody {
        DataAdapter.Outcome run() throws Exception;
    }

    private static final class StepFailure extends RuntimeException {
        StepFailure() {
            super(null, null, false, false);
        }
    }

    /** Estado de un trabajo en memoria. */
    public static final class Job {
        public final String id;
        public final UUID from;
        public final UUID to;
        public final String fromName;
        public final String toName;
        public final String operator;
        public final long started;
        public final List<Step> steps = new CopyOnWriteArrayList<>();
        public final List<String> log = Collections.synchronizedList(new ArrayList<>());
        public volatile String state = "RUNNING";
        public volatile long finished = 0L;

        private static final List<String> DEFAULT_STEPS = List.of(
                "Congelar cuentas y expulsar",
                "Preparar copia de seguridad",
                "Datos del jugador (inventario, enderchest)",
                "EssentialsX (homes, saldo, kits)",
                "LuckPerms (rangos y permisos)",
                "Economia Vault",
                "Registros internos",
                "Referencias en otros plugins",
                "Liberar cuentas");

        public Job(String id, UUID from, UUID to, String fromName, String toName, String operator,
                   List<String> stepNames) {
            this.id = id;
            this.from = from;
            this.to = to;
            this.fromName = fromName;
            this.toName = toName;
            this.operator = operator == null ? "panel" : operator;
            this.started = System.currentTimeMillis();
            List<String> names = stepNames == null || stepNames.isEmpty()
                    ? DEFAULT_STEPS : stepNames;
            for (String name : names) {
                steps.add(new Step(steps.size() + 1, name));
            }
        }

        public void log(String line) {
            String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
            log.add(time + "  " + line);
            if (log.size() > 300) log.remove(0);
        }

        public String stepsJson() {
            JsonArray array = new JsonArray();
            for (Step step : steps) {
                JsonObject json = new JsonObject();
                json.addProperty("index", step.index);
                json.addProperty("name", step.name);
                json.addProperty("state", step.state);
                json.addProperty("detail", step.detail);
                json.addProperty("ms", step.ms);
                array.add(json);
            }
            return array.toString();
        }

        public String logText() {
            synchronized (log) {
                return String.join("\n", log);
            }
        }

        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("from_uuid", from.toString());
            json.addProperty("from_name", fromName);
            json.addProperty("to_uuid", to.toString());
            json.addProperty("to_name", toName);
            json.addProperty("operator", operator);
            json.addProperty("state", state);
            json.addProperty("started", started);
            json.addProperty("finished", finished);
            json.addProperty("progress", progress());
            json.add("steps", plugin().GSON.toJsonTree(
                    plugin().GSON.fromJson(stepsJson(), JsonArray.class)));
            json.addProperty("log", logText());
            return json;
        }

        private int progress() {
            long done = steps.stream().filter(s -> s.state.equals("OK")
                    || s.state.equals("SKIP") || s.state.equals("FAIL")).count();
            return (int) Math.round(done * 100.0 / steps.size());
        }

        private static EdenMigratorPlugin plugin() {
            return EdenMigratorPlugin.get();
        }

        static Job fromRow(Map<String, Object> row) {
            try {
                UUID from = UUID.fromString(String.valueOf(row.get("from_uuid")));
                UUID to = UUID.fromString(String.valueOf(row.get("to_uuid")));
                String steps = String.valueOf(row.get("steps"));
                JsonArray array = null;
                List<String> names = new ArrayList<>();
                if (steps != null && steps.startsWith("[")) {
                    array = plugin().GSON.fromJson(steps, JsonArray.class);
                    for (int i = 0; i < array.size(); i++) {
                        JsonObject json = array.get(i).getAsJsonObject();
                        if (json.has("name")) names.add(json.get("name").getAsString());
                    }
                }
                Job job = new Job(String.valueOf(row.get("id")), from, to,
                        String.valueOf(row.get("from_name")), String.valueOf(row.get("to_name")),
                        String.valueOf(row.get("operator")), names.isEmpty() ? null : names);
                job.state = String.valueOf(row.get("state"));
                job.finished = ((Number) row.getOrDefault("finished", 0)).longValue();
                if (array != null) {
                    for (int i = 0; i < array.size() && i < job.steps.size(); i++) {
                        JsonObject json = array.get(i).getAsJsonObject();
                        Step step = job.steps.get(i);
                        if (json.has("state")) step.state = json.get("state").getAsString();
                        if (json.has("detail")) step.detail = json.get("detail").getAsString();
                        if (json.has("ms")) step.ms = json.get("ms").getAsLong();
                    }
                }
                String log = String.valueOf(row.get("log"));
                if (log != null && !log.isBlank() && !"null".equals(log)) {
                    for (String line : log.split("\n")) job.log.add(line);
                }
                return job;
            } catch (Throwable t) {
                return null;
            }
        }
    }

    public static final class Step {
        public final int index;
        public final String name;
        public volatile String state = "PENDING";
        public volatile String detail = "";
        public volatile long ms = 0L;

        Step(int index, String name) {
            this.index = index;
            this.name = name;
        }
    }
}
