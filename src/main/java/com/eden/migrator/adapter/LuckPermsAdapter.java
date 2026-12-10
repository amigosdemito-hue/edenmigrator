package com.eden.migrator.adapter;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.Bukkit;

/** Copia rangos, permisos y metadatos de LuckPerms. */
public final class LuckPermsAdapter implements DataAdapter {

    @Override
    public String id() {
        return "luckperms";
    }

    @Override
    public String label() {
        return "LuckPerms (rangos, permisos, prefijos y metadatos)";
    }

    @Override
    public boolean available() {
        return Bukkit.getPluginManager().getPlugin("LuckPerms") != null;
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        LuckPerms lp;
        try {
            lp = LuckPermsProvider.get();
        } catch (Throwable t) {
            return Outcome.skip("LuckPerms no esta disponible por API.");
        }
        User source = lp.getUserManager().loadUser(ctx.from()).join();
        User target = lp.getUserManager().loadUser(ctx.to()).join();
        if (source == null) return Outcome.skip("LuckPerms no tiene datos del emisor.");
        if (target == null) return Outcome.fail("No se pudo cargar el usuario receptor.");

        var data = target.data();
        // Respaldo de los nodos del receptor antes de reemplazarlos.
        StringBuilder backup = new StringBuilder("Rango principal: ")
                .append(target.getPrimaryGroup()).append('\n');
        for (Node node : data.toCollection()) {
            backup.append(node.getKey()).append('\n');
        }
        ctx.backupText("luckperms-" + ctx.jobId() + "-destino.txt", backup.toString());
        data.clear();
        int nodes = 0;
        for (Node node : source.data().toCollection()) {
            if (node.getType() == NodeType.META || node.getType() == NodeType.PREFIX
                    || node.getType() == NodeType.SUFFIX || node instanceof InheritanceNode
                    || node.getType() == NodeType.PERMISSION) {
                data.add(node);
                nodes++;
            }
        }
        target.setPrimaryGroup(source.getPrimaryGroup());
        lp.getUserManager().saveUser(target).join();
        return Outcome.ok(nodes + " nodos copiados. Rango principal: " + source.getPrimaryGroup() + ".");
    }
}
