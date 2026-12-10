package com.eden.migrator.adapter;

/** Mueve los registros propios: muertes, chats, comandos, sesiones y alertas. */
public final class InternalDbAdapter implements DataAdapter {

    @Override
    public String id() {
        return "internal";
    }

    @Override
    public String label() {
        return "Registros internos (muertes, chats, sesiones, sanciones)";
    }

    @Override
    public Outcome run(MigrationContext ctx) {
        if (!ctx.plugin().cfg().migrateInternalDb()) {
            return Outcome.skip("Desactivado en config.yml.");
        }
        int moved = ctx.plugin().db().moveInternalData(ctx.from(), ctx.to(), ctx.toName());
        ctx.plugin().db().mergePlaytime(ctx.from(), ctx.to());
        return Outcome.ok(moved + " registros movidos al receptor.");
    }
}
