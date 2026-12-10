# EdenMigrator

**Move every player's data from one Minecraft account to another, and see your whole server from one panel.**

![EdenMigrator server monitor](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-monitor.jpg)

---

## The problem

A player changes account. They lose **everything**: balance, homes, ranks, claims, quests, punishments, playtime, statistics.

Most servers fix this by hand: editing YAML files, running SQL by hand, guessing which plugin stores what. One mistake and the player loses data, or keeps the old account's balance twice.

## The fix

EdenMigrator does it in one job, with a backup and a report for every step.

| | |
|---|---|
| **One job, 30+ plugins** | Vanilla, EssentialsX, LuckPerms, Vault, lands, homes, money, quests, punishments, SQLite and MySQL. |
| **Safe by default** | Freezes both accounts, waits for the server to save their data, backs up the receiver, then writes. |
| **Visible** | Every step shows `pending`, `running`, `done`, `skipped` or `failed`, with the reason. |
| **Recoverable** | If the server stops mid-way, the job is marked failed on startup and the accounts are released. |
| **Free panel** | No Node, no PHP, no extra database. The plugin serves its own HTTPS panel. |

---

## Inside the panel

Not a blank dashboard: real telemetry from your server, saved to a local SQLite file.

### Migration

Pick the source account and the target account. The job list shows what is about to move, then the live progress.

![Migration screen](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-migration.png)

### Player profile

Balance, homes, ranks, playtime, last IPs, deaths and a full inventory view, including armour and off-hand.

![Player profile](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-detalle.png)

### Step progress

![Migration progress](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-progreso.png)

### What the panel shows

| View | Content |
|---|---|
| **Migration** | Search accounts, choose source and target, run the job, follow each step. |
| **Monitor** | TPS at 1, 5 and 15 minutes, CPU, heap, ping, health rings, worlds and versions. Charts from 15 minutes to 24 hours. |
| **Online** | Live tab list with ping, world, game mode, health, session time and coordinates. |
| **Network** | World map of connections, countries, and accounts that share an IP. |
| **Players** | Every account found in the server history, with last seen and search. |
| **Behaviour** | Alerts for chat floods, command bursts, quick rejoins and mining; suspicion ranking. |

Charts are drawn in plain canvas. No external CDN, no tracking script, no internet needed.

---

## How a migration runs

```
Freeze accounts ──▶ Kick players ──▶ Wait for save
        │
        ▼
Back up receiver ──▶ Copy vanilla ──▶ Copy plugins ──▶ Copy databases
        │
        ▼
Search old UUID in text files ──▶ Release accounts ──▶ Report
```

| Step | Detail |
|---|---|
| **1. Freeze** | Both accounts are locked so nothing changes during the copy. |
| **2. Kick** | The player leaves and the server writes their data to disk. Timeout: 90 seconds. |
| **3. Backup** | The receiver's files are copied before any write. |
| **4. Vanilla** | `playerdata`, statistics and advancements. |
| **5. Plugins** | One adapter per plugin, each with its own reader. |
| **6. Databases** | Rows with the UUID are copied and the UUID is updated. |
| **7. References** | Finds the old UUID and name in other plugins' text files. It only reports by default. |
| **8. Release** | Accounts are unlocked and the receiver can join. |

> The old account is never deleted. Its data is copied, not moved.

---

## Supported plugins

| Plugin | What moves | How |
|---|---|---|
| **Vanilla** | Player data, statistics, advancements | Files |
| **EssentialsX** | Homes, balance, kits, warps | Files |
| **LuckPerms** | Ranks, permissions, prefixes, metadata | API |
| **Vault** | Balance | API, optional |
| **Lands** | Lands, trusts, nations, balances | SQLite / MySQL |
| **GriefPrevention** | Claims and player data | Files |
| **WorldGuard** | Region owners and members | Regions |
| **dHomeGUI** | Homes and player data | YAML / MySQL |
| **DyHomes** | Homes | Files |
| **HuskHomes** | Users, homes, cooldowns | SQLite / MySQL |
| **CMI** | User, homes, inventories, playtime | SQLite / MySQL |
| **XConomy** | Balance, history, payments | SQLite / MySQL |
| **CoinsEngine** | Every currency | SQLite / MySQL |
| **PlayerPoints** | Points and name cache | SQLite / MySQL |
| **EconomyShopGUI** | Limits, dynamic prices, modifiers | SQLite / MySQL |
| **mcMMO** | Skills row | Shared YAML |
| **Jobs Reborn** | Jobs, levels, points | SQLite / MySQL |
| **BetonQuest** | Quests, tags, points | SQLite / MySQL |
| **DeluxeTags** | Selected tag | Shared YAML |
| **VotingPlugin** | Votes, points, streaks | SQLite / MySQL |
| **LiteBans** | Punishments and history | SQLite / MySQL |
| **LibertyBans** | Punishments | Manual |
| **nLogin** | Account data, password hash included | Files / MySQL |
| **Any other plugin** | Files named after the UUID, and SQLite rows with a UUID column | Automatic |

Plugins that are not installed are skipped. Nothing breaks.

### Adding your own plugin

No code needed. Add it to `plugins.extra`:

```yaml
plugins:
  extra:
    - id: "miplugin"
      label: "My Plugin"
      type: "file"              # file | yaml | sqlite | mysql
      folder: "MyPlugin/userdata"
      file: "{uuid}.yml"
      key: "uuid"
```

Placeholders: `{uuid}`, `{uuid_plain}`, `{name}`.

---

## History: accounts that never come back

On startup the plugin reads what was already on the server before it was installed:

- vanilla player data, statistics and advancements,
- EssentialsX and other plugin folders,
- SQLite databases of other plugins,
- console logs with old names, UUIDs and IPs.

A real scan of a full server found **2008 accounts, 640 IPs and 3953 files in 51 seconds**. Those accounts appear in the panel with their last connection, even if they never join again.

Tune it in `history`: `scan-on-start`, `rescan-hours`, `read-logs`, `max-log-files`.

---

## Install

1. Copy the jar to `plugins/` and start the server.
2. Edit `plugins/EdenMigrator/config.yml`:

   ```yaml
   panel:
     bind: "127.0.0.1"      # 0.0.0.0 = reachable from the internet
     port: 8099
     token: ""              # empty = generated on first start
     https: auto            # auto | proxy | off
     public-host: ""        # domain or public IP, no scheme, no port
   ```

3. Run `/edenmigrator reload` or restart.
4. The console prints `Panel web: https://…:8099`. The token is in `panel.token`.
5. Open the panel, paste the token, done.

### HTTPS modes

| Mode | Use it when | What happens |
|---|---|---|
| `auto` | Direct IP or port | The plugin creates its own certificate. The browser warns once. |
| `proxy` | Domain with a certificate from your host | The panel speaks HTTP; the proxy adds HTTPS. |
| `off` | Local network or SSH tunnel | No encryption. Do not use it on the internet. |

### Requirements

| Item | Version |
|---|---|
| Server | Paper 1.21 or newer (tested on Paper 26.2) |
| Java | 21 or newer |
| Panel port | One free port, only if you open it outside the server |

---

## Commands and permissions

| Command | What it does |
|---|---|
| `/edenmigrator` | Reloads the config and restarts monitor, geo and panel. |
| `/edenmigrator reload` | Same as above. |
| Aliases | `/em`, `/edenmig` |

| Permission | Default | For |
|---|---|---|
| `eden.migrator.admin` | OP | Use the admin command. |

Everything else happens in the panel.

---

## Panel API

Every `/api/` route needs the token. Send it as `Authorization: Bearer`, `X-Panel-Token` or `?token=`.

```bash
curl -H "Authorization: Bearer YOUR_TOKEN" https://panel.example.com/api/status
```

| Method | Route | Returns |
|---|---|---|
| `GET` | `/api/health` | Plugin state and public URL |
| `GET` | `/api/status` | Server summary |
| `GET` | `/api/online` | Online players |
| `GET` | `/api/players` | Account list with search |
| `GET` | `/api/player/{uuid}` | Profile |
| `GET` | `/api/references/{uuid}` | Where the old UUID appears |
| `GET` | `/api/monitor` | TPS, CPU, RAM, ping |
| `GET` | `/api/network` | IPs, countries, alt accounts |
| `GET` | `/api/jobs` | Migration history |
| `POST` | `/api/migrate?from=&to=` | Start a migration |
| `POST` | `/api/reload` | Reload the config |

---

## Security

- Token required on every API route, compared in constant time.
- Panel serves its own certificate, or uses your `.p12`.
- The panel only writes when you start a migration.
- `bind: 127.0.0.1` keeps the panel off the internet.
- A backup is written before the receiver's files change.

---

## FAQ

**Does it move data between servers?**
No. It moves data between two accounts on the same server. For a full server move, copy the world and the plugin folders.

**Is the old account deleted?**
No. Its data is copied to the receiver and stays in place.

**What if the player is online?**
The plugin kicks them and waits for the save. If they do not leave in 90 seconds, the job is cancelled.

**Does it work with SQLite and MySQL?**
Yes. SQLite is read from the plugin's file. MySQL is set in `databases` with host, user, password and table prefix.

**Why does the browser warn about the certificate?**
With `https: auto` the plugin makes its own certificate. To remove the warning, use `https: proxy` with a domain or put your `.p12` in `panel.keystore`.

**Can I add a plugin that is not listed?**
Yes. Use `plugins.extra` or leave automatic detection on. It finds files and SQLite rows by UUID.

---

## Links

- **Source and full docs:** https://github.com/amigosdemito-hue/edenmigrator
- **Install guide:** https://github.com/amigosdemito-hue/edenmigrator/blob/main/docs/INSTALACION.md
- **Panel API:** https://github.com/amigosdemito-hue/edenmigrator/blob/main/docs/API.md
- **Issues:** https://github.com/amigosdemito-hue/edenmigrator/issues

---

## License

**Personal use only. No commercial use. No copying.**

You may run the compiled plugin on your own server for free. You may not sell it, bundle it into a paid service, copy it, redistribute it, modify it or publish derived work. The full text is in the repository.

---

### Made by Gabi Studios

*Built for servers that care about their players' history.*
