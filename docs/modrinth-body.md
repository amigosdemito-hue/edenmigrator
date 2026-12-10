# EdenMigrator

**Migra todos los datos de una cuenta de Minecraft a otra y vigila el servidor desde un panel web.**

Un jugador cambia de cuenta y pierde saldo, homes, rangos, tierras, misiones, sanciones y estadísticas. EdenMigrator mueve todo eso a la cuenta nueva en pasos controlados, con copia de seguridad y registro de cada movimiento. Además incluye un panel propio con monitor, jugadores, IPs y alertas.

![Monitor del servidor](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-monitor.jpg)

## Qué incluye

| Bloque | Qué hace |
|---|---|
| **Migración** | Congela las dos cuentas, expulsa al jugador, copia los datos de más de 30 plugins y libera las cuentas. |
| **Historial** | Lee los archivos viejos del servidor y recupera cuentas que ya no entran. |
| **Monitor** | TPS de 1, 5 y 15 minutos, CPU, RAM, ping, salud y mundos. |
| **Red e IPs** | Geolocaliza las IPs y detecta multicuentas. |
| **Comportamiento** | Alertas por spam de chat, comandos, reconexiones y minería. |
| **Panel web** | Todo lo anterior en el navegador, con clave y HTTPS propio. |

## Cómo funciona una migración

1. **Congela** las dos cuentas y expulsa a los jugadores.
2. **Guarda** una copia de los archivos del receptor.
3. **Copia** datos de vanilla, EssentialsX, LuckPerms, Vault, claims, homes, dinero, misiones, sanciones y bases SQLite o MySQL.
4. **Busca** el UUID y el nombre viejos en los archivos de otros plugins.
5. **Libera** las cuentas y deja el informe de cada paso en el panel.

Cada paso tiene estado propio: pendiente, en curso, hecho, omitido o error. Si el servidor se apaga a mitad, el plugin marca el trabajo como fallido al arrancar y libera las cuentas.

## Capturas

**Elegir origen y destino**
![Migración](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-migration.png)

**Ficha del jugador con inventario**
![Detalle del jugador](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-detalle.png)

**Progreso por pasos**
![Progreso](https://raw.githubusercontent.com/amigosdemito-hue/edenmigrator/main/docs/preview-progreso.png)

## Instalación

1. Copia el jar en `plugins/` y arranca el servidor.
2. Edita `plugins/EdenMigrator/config.yml`:

   ```yaml
   panel:
     bind: "127.0.0.1"     # 0.0.0.0 = abierto a internet
     port: 8099
     token: ""             # vacío = el plugin genera una clave
     https: auto           # auto | proxy | off
     public-host: ""
   ```

3. Ejecuta `/edenmigrator reload` o reinicia.
4. La consola muestra la URL del panel. La clave está en `panel.token`.
5. Entra, pega la clave y usa el panel.

Deja `bind: 127.0.0.1` y usa un túnel SSH o el proxy del host. Si lo abres a internet, usa HTTPS, un puerto alto y una clave larga.

## Plugins compatibles

| Grupo | Plugins |
|---|---|
| Núcleo | Vanilla, EssentialsX, LuckPerms, Vault |
| Terreno | Lands, GriefPrevention, WorldGuard |
| Homes | dHomeGUI, DyHomes, HuskHomes, CMI |
| Dinero | XConomy, CoinsEngine, PlayerPoints, EconomyShopGUI |
| Progreso | mcMMO, Jobs Reborn, BetonQuest, DeluxeTags, VotingPlugin |
| Sanciones | LiteBans, LibertyBans |
| Cuentas | nLogin |
| Automático | Cualquier plugin: archivos con UUID y tablas con UUID en SQLite |

Los plugins que no están instalados se omiten solos. Puedes añadir un plugin propio en `plugins.extra` sin tocar el código.

## Comandos

| Comando | Qué hace |
|---|---|
| `/edenmigrator` | Recarga la configuración y reinicia el panel. |
| `/edenmigrator reload` | Igual que el anterior. |
| Alias | `/em`, `/edenmig` |

Permiso: `eden.migrator.admin` (por defecto, OP).

## Requisitos

- Paper 1.21 o superior (probado en Paper 26.2).
- Java 21 o superior.
- Un puerto libre solo si abres el panel fuera del servidor.

## Documentación y código

El código, la guía de instalación, la API del panel y la tabla completa de plugins están en GitHub:

**https://github.com/amigosdemito-hue/edenmigrator**

Allí también está la licencia completa.

## Licencia

**Uso personal. Prohibido el comercio. Prohibida la copia.**

Puedes usar el plugin compilado en tu servidor sin ánimo de lucro. No puedes venderlo, incluirlo en un servicio de pago, copiarlo, redistribuirlo, modificarlo ni crear trabajos derivados.

Hecho por **Gabi Studios**.
