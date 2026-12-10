<div align="center">

<img src="docs/icon.png" alt="Logo de EdenMigrator" width="96">

<img src="docs/preview-monitor.jpg" alt="Panel de EdenMigrator: monitor del servidor" width="880">

# EdenMigrator

**Migra todos los datos de una cuenta a otra y vigila el servidor desde un panel web.**

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21%2B-3C8527?style=for-the-badge&logo=minecraft&logoColor=white)](https://www.minecraft.net/)
[![Paper](https://img.shields.io/badge/Paper-26.2-FFB300?style=for-the-badge)](https://papermc.io/)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Version](https://img.shields.io/badge/version-1.0.0-blue?style=for-the-badge)](#)
[![Licencia](https://img.shields.io/badge/licencia-uso%20personal%20%C2%B7%20sin%20copia%20ni%20comercio-red?style=for-the-badge)](#-licencia)

[Qué hace](#-qué-hace) · [Capturas](#-capturas) · [Instalación](#-instalación) · [Panel](#-el-panel-web) · [Plugins](#-plugins-compatibles) · [API](#-api-del-panel) · [Compilar](#-compilar-desde-el-código) · [Licencia](#-licencia)

</div>

---

## ✨ Qué hace

EdenMigrator resuelve un problema concreto de los servidores de Minecraft: **un jugador cambia de cuenta y pierde todo**. Saldo, homes, rangos, tierras, misiones, sanciones, estadísticas y hasta el inventario quedan atados al UUID viejo.

Este plugin mueve esos datos de una cuenta a otra, con pasos visibles, copia de seguridad y registro de cada movimiento. Además, incluye un panel web que muestra el servidor en vivo: TPS, CPU, memoria, ping, quién está conectado, de dónde se conecta y qué cuentas comparten IP.

| Bloque | Qué hace |
|---|---|
| 🔁 **Migración** | Congela las dos cuentas, expulsa al jugador, copia los datos de 30+ plugins y libera las cuentas. |
| 🗂️ **Historial** | Lee los archivos viejos del servidor y recupera cuentas que ya no entran. |
| 📈 **Monitor** | TPS, CPU, RAM, ping y mundos, con gráficas de 15 min a 24 h. |
| 🌍 **Red e IPs** | Geolocaliza las IPs y detecta multicuentas. |
| ⚠️ **Comportamiento** | Detecta ráfagas de chat, comandos, reconexiones y minería. |
| 🌐 **Panel web** | Todo lo anterior en el navegador, con clave y HTTPS. |

---

## 🧭 Cómo funciona una migración

```
 Cuenta origen            EdenMigrator                Cuenta destino
 ─────────────            ─────────────               ──────────────
   jugador  ──▶  1. Congela y expulsa   ◀──  jugador
   datos    ──▶  2. Copia de seguridad  ──▶  se conserva
   datos    ──▶  3. Copia por plugin    ──▶  datos nuevos
            ──▶  4. Busca el UUID viejo
            ──▶  5. Libera las cuentas
```

1. **Congela** las dos cuentas y expulsa a los jugadores para que los datos no cambien a mitad de la copia.
2. **Guarda** una copia de los archivos del receptor antes de tocar nada.
3. **Copia** datos de vanilla, EssentialsX, LuckPerms, Vault, claims, homes, dinero, misiones, sanciones y bases SQLite o MySQL.
4. **Busca** el UUID y el nombre viejos en los archivos de texto de otros plugins.
5. **Libera** las cuentas y deja un informe por paso en el historial del panel.

Cada paso tiene estado propio: `pendiente`, `en curso`, `hecho`, `omitido` o `error`. Si el servidor se apaga a mitad, el plugin marca el trabajo como fallido al arrancar y libera las cuentas.

---

## 📸 Capturas

<div align="center">

**Migración: elegir origen y destino**
<img src="docs/preview-migration.png" alt="Pantalla de migración con cuentas de origen y destino" width="420">

**Ficha del jugador con inventario**
<img src="docs/preview-detalle.png" alt="Ficha de jugador con inventario" width="420">

**Progreso por pasos**
<img src="docs/preview-progreso.png" alt="Progreso de la migración por pasos" width="420">

**Receptor de los datos**
<img src="docs/preview-receptor.png" alt="Cuenta que recibe los datos" width="420">

</div>

---

## 📦 Instalación

**Requisitos**

| Elemento | Versión |
|---|---|
| Servidor | Paper 1.21 o superior (probado en Paper 26.2) |
| Java | 21 o superior |
| Memoria | 64 MB libres para el plugin |
| Puertos | Uno libre para el panel, si lo abres fuera del servidor |

**Pasos**

1. Copia `EdenMigrator-1.0.0.jar` en la carpeta `plugins/` del servidor.
2. Arranca el servidor. Se crea `plugins/EdenMigrator/config.yml`.
3. Abre ese archivo y ajusta el panel:

   ```yaml
   panel:
     bind: "127.0.0.1"     # 0.0.0.0 = abierto a internet
     port: 8099
     token: ""             # vacío = el plugin genera una clave
     https: auto           # auto | proxy | off
     public-host: ""       # IP o dominio público del panel
   ```

4. Ejecuta `/edenmigrator reload` o reinicia el servidor.
5. Mira la consola: aparece `Panel web: https://…:8099`. La clave está en `plugins/EdenMigrator/config.yml`, campo `panel.token`.
6. Entra en el panel, pega la clave y listo.

> **Consejo:** deja `bind: 127.0.0.1` y usa un túnel SSH o el proxy del host. Si necesitas abrirlo a internet, usa `https: auto`, un puerto no estándar y una clave larga.

---

## 🖥️ El panel web

El panel es una página propia, sin dependencias externas, servida por el plugin. No necesita Node, PHP ni una base de datos aparte.

| Vista | Contenido |
|---|---|
| **Migración** | Buscar cuentas, elegir origen y destino, lanzar la migración y ver el progreso. |
| **Monitor** | TPS de 1, 5 y 15 min, CPU, RAM, ping, salud, mundos y versiones. |
| **Conectados** | Tab en vivo: ping, mundo, modo, vida, sesión y coordenadas. |
| **Red e IPs** | Mapa de conexiones, países y cuentas que comparten IP. |
| **Jugadores** | Todas las cuentas del historial, con última conexión y búsqueda. |
| **Comportamiento** | Alertas por spam, reconexiones y minería; ranking de sospecha. |

**Seguridad del panel**

- Clave obligatoria en todas las rutas `/api/`, salvo la página estática.
- La clave se acepta por `Authorization: Bearer`, `X-Panel-Token` o `?token=`.
- Comparación en tiempo constante y certificado propio automático.
- `https: proxy` sirve para un dominio con certificado del host.
- El panel no escribe en el servidor salvo al lanzar una migración.

---

## 🔌 Plugins compatibles

Se activan en `config.yml`, sección `plugins`. Los plugins no instalados se omiten solos.

| Grupo | Plugins |
|---|---|
| **Núcleo** | Vanilla, EssentialsX, LuckPerms, Vault |
| **Terreno** | Lands, GriefPrevention, WorldGuard |
| **Homes** | dHomeGUI, DyHomes, HuskHomes, CMI |
| **Dinero** | XConomy, CoinsEngine, PlayerPoints, EconomyShopGUI |
| **Progreso** | mcMMO, Jobs Reborn, BetonQuest, DeluxeTags, VotingPlugin |
| **Sanciones** | LiteBans (automático), LibertyBans (manual) |
| **Cuentas** | nLogin (archivo o MySQL) |
| **Automático** | Cualquier plugin: archivos con UUID y tablas con UUID en SQLite |

**Cómo se leen los datos**

| Tipo | Método |
|---|---|
| `file` | Archivo por jugador, con la ruta como plantilla: `{uuid}`, `{uuid_plain}`, `{name}`. |
| `yaml` | Fila del jugador dentro de un YAML compartido. |
| `sqlite` | Base SQLite del plugin, copiando solo las filas del UUID. |
| `mysql` | Base MySQL remota, con prefijo de tablas opcional. |

¿Tu plugin no está en la lista? Añádelo en `plugins.extra` sin tocar el código:

```yaml
plugins:
  extra:
    - id: "miplugin"
      label: "Mi Plugin"
      type: "file"
      folder: "MiPlugin/userdata"
      file: "{uuid}.yml"
      key: "uuid"
```

Más detalle en **[docs/PLUGINS.md](docs/PLUGINS.md)**.

---

## 🗃️ Historial del servidor

Al arrancar, EdenMigrator lee los archivos que ya existían antes de instalar el plugin:

- datos de jugador, estadísticas y logros de vanilla,
- `userdata` de EssentialsX y archivos de otros plugins,
- bases SQLite y logs de consola,
- nombres, UUIDs e IPs de conexiones antiguas.

Así aparecen las cuentas que ya no entran nunca, con su última conexión. En una prueba real leyó **2008 cuentas, 640 IPs y 3953 archivos** en 51 segundos.

Ajustes en `config.yml`, sección `history`: `scan-on-start`, `rescan-hours`, `read-logs` y `max-log-files`.

---

## ⚙️ Comandos y permisos

| Comando | Qué hace |
|---|---|
| `/edenmigrator` | Recarga la configuración y reinicia el panel. |
| `/edenmigrator reload` | Igual que el anterior. |
| Alias | `/em`, `/edenmig` |

| Permiso | Por defecto | Para qué |
|---|---|---|
| `eden.migrator.admin` | OP | Usar el comando de administración. |

Todo lo demás se hace desde el panel.

---

## 🔗 API del panel

Todas las rutas necesitan la clave. Respuestas en JSON.

| Método | Ruta | Devuelve |
|---|---|---|
| `GET` | `/api/health` | Estado del plugin y URL pública. |
| `GET` | `/api/status` | Resumen general. |
| `GET` | `/api/online` | Jugadores conectados. |
| `GET` | `/api/players?search=&type=&limit=` | Lista de cuentas. |
| `GET` | `/api/player/{uuid}` | Ficha del jugador. |
| `GET` | `/api/player/{uuid}/inventory` | Inventario. |
| `GET` | `/api/references/{uuid}?name=` | Dónde aparece el UUID viejo. |
| `GET` | `/api/deaths?limit=` | Muertes recientes. |
| `GET` | `/api/suspicion` | Alertas y ranking. |
| `GET` | `/api/monitor` | TPS, CPU, RAM y ping. |
| `GET` | `/api/tab` | Tabla de conectados. |
| `GET` | `/api/network` | IPs, países y multicuentas. |
| `GET` | `/api/plugins` | Estado de cada adaptador. |
| `GET` | `/api/jobs` · `/api/jobs/{id}` | Historial y detalle de migraciones. |
| `GET`/`POST` | `/api/history` | Estado del escaneo o lanzarlo. |
| `POST` | `/api/migrate?from=&to=` | Inicia una migración. |
| `POST` | `/api/reload` | Recarga la configuración. |

```bash
curl -H "Authorization: Bearer TU_CLAVE" https://panel.ejemplo.com/api/status
```

Documentación completa en **[docs/API.md](docs/API.md)**.

---

## 🛠️ Compilar desde el código

Necesitas **JDK 21+** y **Maven 3.8+**.

```bash
git clone <este-repositorio>
cd edenmigrator
mvn clean package
```

El jar queda en `target/EdenMigrator-1.0.0.jar`. Las dependencias se incluyen dentro (shade), así que el archivo funciona solo en `plugins/`.

**Estructura**

```
edenmigrator/
├── src/main/java/com/eden/migrator/
│   ├── adapter/      lectores de cada plugin
│   ├── command/      comando /edenmigrator
│   ├── data/         base propia, perfiles e historial
│   ├── migrate/      motor de migración y trabajos
│   ├── monitor/      telemetría y geolocalización
│   ├── web/          panel HTTP y HTTPS
│   └── util/
├── src/main/resources/
│   ├── config.yml    plantilla de configuración
│   ├── plugin.yml
│   └── web/          interfaz del panel
├── docs/             capturas y documentación
└── pom.xml
```

---

## ❓ Preguntas frecuentes

**¿Sirve para migrar de un servidor a otro?**
No. Migra datos entre dos cuentas del mismo servidor. Para pasar de un servidor a otro hay que copiar los archivos del mundo y las carpetas de plugins.

**¿Qué pasa si el jugador está conectado?**
El plugin lo expulsa y espera a que se guarden sus datos. Si no sale en 90 segundos, la migración se cancela.

**¿Se pierden los datos de la cuenta vieja?**
No se borran. Se copian al receptor. La copia de seguridad guarda el estado anterior del receptor.

**¿Funciona con SQLite y MySQL?**
Sí. SQLite se lee del archivo del plugin; MySQL se configura en la sección `databases` con host, usuario, clave y prefijo.

**¿Por qué el navegador avisa del certificado?**
Con `https: auto` el plugin crea su propio certificado. El aviso sale una vez. Para evitarlo, usa `https: proxy` con un dominio del host o pon tu `.p12` en `panel.keystore`.

**¿El panel abre puertos peligrosos?**
Solo abre el que configures. Con `bind: 127.0.0.1` no se puede alcanzar desde fuera del servidor.

---

## 📄 Licencia

**Uso personal. Prohibido el comercio. Prohibida la copia.**

Puedes leer el código y usar el plugin compilado en tu servidor sin ánimo de lucro. No puedes venderlo, incluirlo en un servicio de pago, copiarlo, redistribuirlo, modificarlo ni crear trabajos derivados.

Esta licencia **no es de código abierto**. El código se publica solo para consulta.

Lee el texto completo en **[LICENSE](LICENSE)**.

---

<div align="center">

Hecho por **Gabi Studios**

Si ves una copia no autorizada, abre un issue.

</div>
