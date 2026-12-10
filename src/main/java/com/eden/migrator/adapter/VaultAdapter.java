package com.eden.migrator.adapter;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/** Transfiere el saldo por Vault. Solo se usa si economy-via-vault esta activo. */
public final class VaultAdapter implements DataAdapter {

    @Override
    public String id() {
        return "vault";
    }

    @Override
    public String label() {
        return "Economia Vault (saldo)";
    }

    @Override
    public boolean available() {
        return Bukkit.getPluginManager().getPlugin("Vault") != null;
    }

    @Override
    public Outcome run(MigrationContext ctx) throws Exception {
        if (!ctx.plugin().cfg().economyViaVault()) {
            return Outcome.skip("Desactivado: EssentialsX ya copia el saldo.");
        }
        RegisteredServiceProvider<Economy> provider =
                Bukkit.getServicesManager().getRegistration(Economy.class);
        if (provider == null) return Outcome.skip("No hay proveedor de economia.");
        Economy economy = provider.getProvider();
        OfflinePlayer source = Bukkit.getOfflinePlayer(ctx.from());
        OfflinePlayer target = Bukkit.getOfflinePlayer(ctx.to());
        double balance = economy.getBalance(source);
        if (balance <= 0) return Outcome.skip("Saldo del emisor: 0.");
        // Primero se saca del emisor: si el deposito falla, se devuelve.
        var withdraw = economy.withdrawPlayer(source, balance);
        if (!withdraw.transactionSuccess()) return Outcome.fail("Vault rechazo el retiro del emisor.");
        var deposit = economy.depositPlayer(target, balance);
        if (!deposit.transactionSuccess()) {
            economy.depositPlayer(source, balance);
            return Outcome.fail("Vault rechazo el deposito. Se devolvio el saldo al emisor.");
        }
        return Outcome.ok(String.format("Transferidos %.2f al receptor.", balance));
    }
}
