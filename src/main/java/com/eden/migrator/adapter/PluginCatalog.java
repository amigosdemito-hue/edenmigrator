package com.eden.migrator.adapter;

import com.eden.migrator.EdenMigratorPlugin;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;

/** Lista de plugins externos que EdenMigrator puede leer. */
public final class PluginCatalog {

    private static final List<PluginSpec> BUILTIN = List.of(
            new PluginSpec("essentials", "EssentialsX (homes, saldo, kits)", "Essentials",
                    PluginSpec.Kind.API, List.of(), PluginSpec.Key.UUID,
                    "Copia el archivo del jugador y libera la cache."),
            new PluginSpec("luckperms", "LuckPerms (rangos y permisos)", "LuckPerms",
                    PluginSpec.Kind.API, List.of(), PluginSpec.Key.UUID,
                    "Copia rangos, permisos, prefijos y metadatos."),
            new PluginSpec("vault", "Vault (economia)", "Vault",
                    PluginSpec.Kind.API, List.of(), PluginSpec.Key.UUID,
                    "Transfiere el saldo si economy-via-vault esta activo."),
            new PluginSpec("griefprevention", "GriefPrevention (claims)", "GriefPrevention",
                    PluginSpec.Kind.CLAIMS, List.of("GriefPreventionData/PlayerData/{uuid}"),
                    PluginSpec.Key.UUID, "Copia datos y pasa los claims al receptor."),
            new PluginSpec("mcmmo", "mcMMO (habilidades)", "mcMMO",
                    PluginSpec.Kind.SHARED_YAML, List.of("mcMMO/flatfile/mcmmo.users"),
                    PluginSpec.Key.UUID, "Copia la fila del jugador en el archivo plano."),
            new PluginSpec("deluxetags", "DeluxeTags (etiquetas)", "DeluxeTags",
                    PluginSpec.Kind.SHARED_YAML, List.of("DeluxeTags/userdata/player_tags.yml"),
                    PluginSpec.Key.UUID, "Copia la etiqueta elegida por el jugador."),
            new PluginSpec("worldguard", "WorldGuard (regiones)", "WorldGuard",
                    PluginSpec.Kind.REGIONS, List.of("WorldGuard/worlds/*/regions.yml"),
                    PluginSpec.Key.UUID, "Cambia dueno y miembros en las regiones."),

            // ---------------------------------------------------------- homes
            new PluginSpec("dhome", "dHomeGUI (homes)", "dHomeGUI",
                    PluginSpec.Kind.SHARED_YAML,
                    List.of("dHomeGUI/homes.yml", "dHomeGUI/playerdata.yml"),
                    PluginSpec.Key.UUID, "Copia homes y datos del jugador en YAML."),
            new PluginSpec("dhome_mysql", "dHomeGUI MySQL (homes)", "dHomeGUI",
                    PluginSpec.Kind.SQL, List.of(), PluginSpec.Key.UUID,
                    "Copia filas con uuid. Activa databases.dhome.",
                    new PluginSpec.SqlOptions("dhome", "", null, null, null)),
            new PluginSpec("dyhomes", "DyHomes (homes)", "DyHomes",
                    PluginSpec.Kind.FILE, List.of("DyHomes/homes/{uuid}.yml"),
                    PluginSpec.Key.UUID, "Copia el archivo de homes del jugador."),
            new PluginSpec("huskhomes", "HuskHomes (homes)", "HuskHomes",
                    PluginSpec.Kind.SQL, List.of("HuskHomes/HuskHomesData.db"),
                    PluginSpec.Key.UUID, "Copia usuarios, homes y cooldowns.",
                    new PluginSpec.SqlOptions("huskhomes", "huskhomes_", null, null, null)),

            // ---------------------------------------------------------- dinero
            new PluginSpec("xconomy", "XConomy (dinero)", "XConomy",
                    PluginSpec.Kind.SQL, List.of("XConomy/data.db"),
                    PluginSpec.Key.UUID, "Copia saldo, historial y datos de pago.",
                    new PluginSpec.SqlOptions("xconomy", "", null, null, null)),
            new PluginSpec("coinsengine", "CoinsEngine (monedas)", "CoinsEngine",
                    PluginSpec.Kind.SQL, List.of("CoinsEngine/data.db"),
                    PluginSpec.Key.UUID, "Copia todas las monedas del jugador.",
                    new PluginSpec.SqlOptions("coinsengine", "", null, null, null)),
            new PluginSpec("cmi", "CMI (homes, dinero, datos)", "CMI",
                    PluginSpec.Kind.SQL, List.of("CMI/cmi.sqlite.db"),
                    PluginSpec.Key.UUID, "Copia usuario, homes, inventarios y tiempo.",
                    new PluginSpec.SqlOptions("cmi", "CMI_", "CMI_users", "player_uuid", "player_id")),

            // ---------------------------------------------------------- otros
            new PluginSpec("jobs", "Jobs Reborn (trabajos)", "Jobs",
                    PluginSpec.Kind.SQL, List.of("Jobs/jobs.sqlite.db"),
                    PluginSpec.Key.UUID, "Copia trabajos, niveles y puntos.",
                    new PluginSpec.SqlOptions("jobs", "", null, null, null)),
            new PluginSpec("playerpoints", "PlayerPoints (puntos)", "PlayerPoints",
                    PluginSpec.Kind.SQL, List.of("PlayerPoints/*.db"),
                    PluginSpec.Key.UUID, "Copia puntos y cache de nombres.",
                    new PluginSpec.SqlOptions("playerpoints", "", null, null, null)),
            new PluginSpec("votingplugin", "VotingPlugin (votos)", "VotingPlugin",
                    PluginSpec.Kind.SQL, List.of("VotingPlugin/Users.db"),
                    PluginSpec.Key.UUID, "Copia votos, puntos y rachas.",
                    new PluginSpec.SqlOptions("votingplugin", "", null, null, null)),
            new PluginSpec("betonquest", "BetonQuest (misiones)", "BetonQuest",
                    PluginSpec.Kind.SQL, List.of("BetonQuest/database.db"),
                    PluginSpec.Key.UUID, "Copia misiones, tags y puntos.",
                    new PluginSpec.SqlOptions("betonquest", "", null, null, null)),
            new PluginSpec("litebans", "LiteBans (sanciones)", "LiteBans",
                    PluginSpec.Kind.SQL, List.of(), PluginSpec.Key.UUID,
                    "Copia sanciones e historial. Activa databases.litebans.",
                    new PluginSpec.SqlOptions("litebans", "litebans_", null, null, null)),

            // ---------------------------------------------------------- de paga
            new PluginSpec("lands", "Lands (tierras y naciones)", "Lands",
                    PluginSpec.Kind.SQL,
                    List.of("Lands/*.db", "Lands/*.sqlite", "Lands/database/*.db",
                            "Lands/storage/*.db"),
                    PluginSpec.Key.UUID,
                    "Copia tierras, confianzas, naciones y saldos.",
                    new PluginSpec.SqlOptions("lands", "", null, null, null)),
            new PluginSpec("economyshopgui", "EconomyShopGUI (tienda)", "EconomyShopGUI",
                    PluginSpec.Kind.SQL,
                    List.of("EconomyShopGUI/*.db", "EconomyShopGUI/*.sqlite",
                            "EconomyShopGUI/database/*.db", "EconomyShopGUI-Premium/*.db",
                            "EconomyShopGUI-Premium/*.sqlite",
                            "EconomyShopGUI-Premium/database/*.db"),
                    PluginSpec.Key.UUID,
                    "Copia limites, precios dinamicos y modificadores de la tienda.",
                    new PluginSpec.SqlOptions("economyshopgui", "", null, null, null)),
            new PluginSpec("nlogin", "nLogin (cuentas)", "nLogin",
                    PluginSpec.Kind.FILE,
                    List.of("nLogin/data/{uuid}.yml", "nLogin/users/{uuid}.yml",
                            "nLogin/userdata/{uuid}.yml", "nLogin/{uuid}.yml"),
                    PluginSpec.Key.UUID,
                    "Copia la cuenta y sus datos. Incluye la contrasena cifrada tal cual."),
            new PluginSpec("nlogin_sql", "nLogin MySQL (cuentas)", "nLogin",
                    PluginSpec.Kind.SQL, List.of(), PluginSpec.Key.UUID,
                    "Copia cuentas desde MySQL. Activa databases.nlogin.",
                    new PluginSpec.SqlOptions("nlogin", "", null, null, null)),

            // ---------------------------------------------------------- automatico
            new PluginSpec("auto", "Deteccion automatica (cualquier plugin)", "",
                    PluginSpec.Kind.FILE, List.of(), PluginSpec.Key.UUID,
                    "Copia archivos por UUID y filas con UUID en las bases SQLite de cualquier plugin."),

            // ---------------------------------------------------------- manual
            new PluginSpec("libertybans", "LibertyBans (sanciones)", "LibertyBans",
                    PluginSpec.Kind.MANUAL, List.of(), PluginSpec.Key.UUID,
                    "Esquema distinto. Migra las sanciones a mano."),
            new PluginSpec("coreprotect", "CoreProtect (historial)", "CoreProtect",
                    PluginSpec.Kind.MANUAL, List.of(), PluginSpec.Key.UUID,
                    "El historial de bloques no se migra."),
            new PluginSpec("authme", "AuthMe (contrasenas)", "AuthMe",
                    PluginSpec.Kind.MANUAL, List.of(), PluginSpec.Key.UUID,
                    "Las contrasenas no se migran por seguridad."),
            new PluginSpec("xutilities", "xUtilities (comandos)", "xUtilities",
                    PluginSpec.Kind.MANUAL, List.of(), PluginSpec.Key.UUID,
                    "No guarda datos por jugador, solo config.yml."),
            new PluginSpec("placeholderapi", "PlaceholderAPI", "PlaceholderAPI",
                    PluginSpec.Kind.MANUAL, List.of(), PluginSpec.Key.UUID,
                    "No guarda datos por jugador.")
    );

    private PluginCatalog() {
    }

    public static List<PluginSpec> all(EdenMigratorPlugin plugin) {
        List<PluginSpec> out = new ArrayList<>(BUILTIN);
        out.addAll(plugin.cfg().extraPlugins());
        return out;
    }

    /** Adaptadores activos segun config.yml. */
    public static List<DataAdapter> adapters(EdenMigratorPlugin plugin) {
        List<DataAdapter> out = new ArrayList<>();
        for (PluginSpec spec : all(plugin)) {
            if (!plugin.cfg().pluginEnabled(spec.id())) continue;
            DataAdapter adapter = switch (spec.kind()) {
                case FILE -> "auto".equals(spec.id())
                        ? new GenericPluginAdapter() : new FilePluginAdapter(spec);
                case SHARED_YAML -> new SharedYamlAdapter(spec);
                case SQL -> new SqlPluginAdapter(spec);
                case REGIONS -> new WorldGuardAdapter(spec);
                case CLAIMS -> new GriefPreventionAdapter(spec);
                default -> null;
            };
            if (adapter != null) out.add(adapter);
        }
        return out;
    }

    /** Informe para el panel: instalado, soportado y nota. */
    public static JsonArray report(EdenMigratorPlugin plugin) {
        JsonArray out = new JsonArray();
        for (PluginSpec spec : all(plugin)) {
            JsonObject json = new JsonObject();
            json.addProperty("id", spec.id());
            json.addProperty("label", spec.label());
            json.addProperty("plugin", spec.pluginName());
            boolean installed = spec.pluginName().isEmpty()
                    || Bukkit.getPluginManager().getPlugin(spec.pluginName()) != null;
            json.addProperty("installed", installed);
            json.addProperty("supported", spec.supported());
            json.addProperty("enabled", plugin.cfg().pluginEnabled(spec.id()));
            json.addProperty("note", spec.note());
            out.add(json);
        }
        return out;
    }
}
