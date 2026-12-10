# EdenMigrator

**Move every player's data from one Minecraft account to another, and watch the server from a built-in web panel.**

When a player changes account they lose balance, homes, ranks, claims, quests, punishments and statistics. EdenMigrator copies all of it to the new account in clear, controlled steps, with a backup and a record of every change. It also ships its own panel with live performance, player list, IP map and alerts.

![Server monitor](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-monitor.jpg)

## What you get

| Part | What it does |
|---|---|
| **Migration** | Freezes both accounts, kicks the player, copies data from 30+ plugins and releases the accounts. |
| **History** | Reads old server files and recovers accounts that never join again. |
| **Monitor** | TPS (1, 5 and 15 min), CPU, RAM, ping, health and worlds. |
| **Network** | Geolocates IPs and finds alt accounts. |
| **Behaviour** | Alerts for chat spam, command bursts, quick rejoins and mining. |
| **Web panel** | Everything above in the browser, with a token and its own HTTPS. |

## How a migration runs

1. **Freeze** both accounts and kick the players.
2. **Back up** the receiver's files.
3. **Copy** vanilla data plus EssentialsX, LuckPerms, Vault, claims, homes, money, quests, punishments, and SQLite or MySQL tables.
4. **Search** for the old UUID and name in other plugins' files.
5. **Release** the accounts and keep a per-step report in the panel.

Each step has its own state: pending, running, done, skipped or failed. If the server stops mid-way, the plugin marks the job as failed on startup and frees the accounts.

## Screenshots

**Pick source and target**
![Migration](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-migration.png)

**Player profile with inventory**
![Player detail](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-detalle.png)

**Step-by-step progress**
![Progress](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-progreso.png)

## Install

1. Put the jar in `plugins/` and start the server.
2. Edit `plugins/EdenMigrator/config.yml`:

   ```yaml
   panel:
     bind: "127.0.0.1"     # 0.0.0.0 = reachable from the internet
     port: 8099
     token: ""             # empty = the plugin generates one
     https: auto           # auto | proxy | off
     public-host: ""
   ```

3. Run `/edenmigrator reload` or restart.
4. The console prints the panel URL. The token is in `panel.token`.
5. Open the panel, paste the token and use it.

Keep `bind: 127.0.0.1` and use an SSH tunnel or your host's proxy. If you expose it to the internet, use HTTPS, a high port and a long token.

## Supported plugins

| Group | Plugins |
|---|---|
| Core | Vanilla, EssentialsX, LuckPerms, Vault |
| Land | Lands, GriefPrevention, WorldGuard |
| Homes | dHomeGUI, DyHomes, HuskHomes, CMI |
| Money | XConomy, CoinsEngine, PlayerPoints, EconomyShopGUI |
| Progress | mcMMO, Jobs Reborn, BetonQuest, DeluxeTags, VotingPlugin |
| Punishments | LiteBans, LibertyBans |
| Accounts | nLogin |
| Automatic | Any plugin: files named after the UUID and SQLite rows with a UUID column |

Plugins that are not installed are skipped. You can add your own plugin in `plugins.extra` without touching the code.

## Commands

| Command | What it does |
|---|---|
| `/edenmigrator` | Reloads the config and restarts the panel. |
| `/edenmigrator reload` | Same as above. |
| Aliases | `/em`, `/edenmig` |

Permission: `eden.migrator.admin` (OP by default).

## Requirements

- Paper 1.21 or newer (tested on Paper 26.2).
- Java 21 or newer.
- One free port only if the panel is open outside the server.

## Docs and source

Install guide, panel API and the full plugin table are on GitHub:

**https://github.com/amigosdemito-hue/edenmigrator**

The full license text is there too.

## License

**Personal use only. No commercial use. No copying.**

You may run the compiled plugin on your own server for free. You may not sell it, bundle it into a paid service, copy it, redistribute it, modify it or publish derived work.

Made by **Gabi Studios**.
