package com.eden.migrator.adapter;

import java.util.List;

/** Describe como se migran los datos de un plugin externo. */
public record PluginSpec(
        String id,
        String label,
        String pluginName,
        Kind kind,
        List<String> paths,
        Key key,
        String note,
        SqlOptions sql) {

    public enum Kind {
        /** Un archivo por jugador, con nombre de uuid o de cuenta. */
        FILE,
        /** Un YAML compartido con una entrada por jugador. */
        SHARED_YAML,
        /** Base SQLite o MySQL con filas que llevan el uuid del jugador. */
        SQL,
        /** Regiones de WorldGuard: cambia dueno y miembros. */
        REGIONS,
        /** Claims de GriefPrevention: cambia el dueno. */
        CLAIMS,
        /** Se migra por codigo propio (EssentialsX, LuckPerms, Vault). */
        API,
        /** No se puede migrar de forma segura. */
        MANUAL
    }

    public enum Key { UUID, NAME }

    /** Ajustes de una base SQL. database = clave en config.yml databases. */
    public record SqlOptions(String database, String tablePrefix, String parentTable,
                             String uuidColumn, String linkColumn) {
    }

    public PluginSpec(String id, String label, String pluginName, Kind kind, List<String> paths,
                      Key key, String note) {
        this(id, label, pluginName, kind, paths, key, note, null);
    }

    public boolean supported() {
        return kind != Kind.MANUAL;
    }
}
