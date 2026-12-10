# Plugins compatibles

EdenMigrator lee los datos de cada plugin con un adaptador. Los que no están
instalados se omiten solos: no dan error ni ensucian el informe.

Activa o desactiva cada uno en `config.yml`, sección `plugins`:

```yaml
plugins:
  essentials:
    enabled: true
  luckperms:
    enabled: true
```

## Núcleo

| id | Plugin | Qué copia |
|---|---|---|
| `vanilla` | Vanilla | Datos de jugador, estadísticas, logros y `playerdata`. |
| `essentials` | EssentialsX | Archivo del jugador: homes, saldo, kits y warp. Libera la caché. |
| `luckperms` | LuckPerms | Rangos, permisos, prefijos y metadatos. |
| `vault` | Vault | Saldo, solo si `migration.economy-via-vault` está activo. |

## Terreno

| id | Plugin | Qué copia | Cómo |
|---|---|---|---|
| `lands` | Lands | Tierras, confianzas, naciones y saldos. | SQLite o MySQL |
| `griefprevention` | GriefPrevention | Datos y pases de claims. | Archivos |
| `worldguard` | WorldGuard | Dueño y miembros de las regiones. | Regiones |

## Homes

| id | Plugin | Qué copia | Cómo |
|---|---|---|---|
| `dhome` | dHomeGUI | Homes y datos del jugador. | YAML compartido |
| `dhome_mysql` | dHomeGUI | Filas con UUID. | MySQL |
| `dyhomes` | DyHomes | Archivo de homes. | Archivo |
| `huskhomes` | HuskHomes | Usuarios, homes y cooldowns. | SQLite o MySQL |
| `cmi` | CMI | Usuario, homes, inventarios y tiempo. | SQLite o MySQL |

## Dinero y tienda

| id | Plugin | Qué copia |
|---|---|---|
| `xconomy` | XConomy | Saldo, historial y datos de pago. |
| `coinsengine` | CoinsEngine | Todas las monedas del jugador. |
| `playerpoints` | PlayerPoints | Puntos y caché de nombres. |
| `economyshopgui` | EconomyShopGUI / Premium | Límites, precios dinámicos y modificadores. |

## Progreso

| id | Plugin | Qué copia |
|---|---|---|
| `mcmmo` | mcMMO | Fila del jugador en `mcmmo.users`. |
| `jobs` | Jobs Reborn | Trabajos, niveles y puntos. |
| `betonquest` | BetonQuest | Misiones, tags y puntos. |
| `deluxetags` | DeluxeTags | Etiqueta elegida. |
| `votingplugin` | VotingPlugin | Votos, puntos y rachas. |

## Sanciones y cuentas

| id | Plugin | Estado |
|---|---|---|
| `litebans` | LiteBans | Automático. Sanciones e historial, archivo o MySQL. |
| `libertybans` | LibertyBans | Manual. Esquema distinto. |
| `nlogin` | nLogin | Archivo por jugador. Copia la contraseña cifrada tal cual. |
| `nlogin_sql` | nLogin | Lo mismo, desde MySQL. |
| `authme` | AuthMe | Manual. Las contraseñas no se migran. |

## Solo informativo

| id | Plugin | Nota |
|---|---|---|
| `coreprotect` | CoreProtect | El historial de bloques no se migra. |
| `xutilities` | xUtilities | No guarda datos por jugador, solo `config.yml`. |
| `placeholderapi` | PlaceholderAPI | No guarda datos por jugador. |

## Detección automática

Con `plugins.auto.enabled: true`, el plugin busca sin lista previa:

- archivos cuyo nombre sea el UUID del jugador en la carpeta de cualquier plugin,
- filas con columna UUID en las bases SQLite de esos plugins.

Es la red de seguridad para plugins raros o propios. No toca MySQL sin
configuración manual.

## Añadir tu propio plugin

En `config.yml`:

```yaml
plugins:
  extra:
    # Archivo por jugador
    - id: "miplugin"
      label: "Mi Plugin"
      type: "file"
      folder: "MiPlugin/userdata"
      file: "{uuid}.yml"
      key: "uuid"

    # Fila dentro de un YAML compartido
    - id: "miplugin_yaml"
      label: "Mi Plugin (YAML)"
      type: "yaml"
      folder: "MiPlugin"
      file: "players.yml"
      key: "uuid"

    # SQLite del plugin
    - id: "miplugin_sqlite"
      label: "Mi Plugin (SQLite)"
      type: "sqlite"
      folder: "MiPlugin"
      file: "data.db"
      key: "uuid"

    # MySQL
    - id: "miplugin_mysql"
      label: "Mi Plugin (MySQL)"
      type: "mysql"
      database: "miplugin"
      table-prefix: "miplugin_"
```

| Campo | Uso |
|---|---|
| `id` | Nombre interno. Debe ser único. |
| `label` | Texto que se ve en el panel. |
| `type` | `file`, `yaml`, `sqlite` o `mysql`. |
| `folder` | Carpeta dentro de `plugins/`. |
| `file` | Nombre del archivo por jugador. |
| `key` | Columna clave: `uuid` por defecto. |
| `database` | Nombre de la base MySQL. Si falta, usa `id`. |
| `table-prefix` | Filtro de tablas. Vacío = todas del esquema. |

### Plantillas

En `folder` y `file` puedes usar:

| Variable | Resultado |
|---|---|
| `{uuid}` | `11111111-1111-1111-1111-111111111111` |
| `{uuid_plain}` | `11111111111111111111111111111111` |
| `{name}` | Nombre del jugador. |

### MySQL

Si usas `type: "mysql"`, activa también la base en `databases`:

```yaml
databases:
  miplugin:
    enabled: true
    host: "127.0.0.1"
    port: 3306
    database: "miplugin"
    user: "usuario"
    password: "clave"
    table-prefix: "miplugin_"
```

## Cómo funciona el copiado

1. El adaptador busca los datos de la cuenta origen.
2. Guarda una copia del receptor si `migration.backup` está activo.
3. Escribe solo los campos del jugador, sin tocar el resto del archivo.
4. En bases, copia filas y actualiza el UUID.
5. Informa cuántos registros cambió.

Si un paso falla, los demás siguen. El trabajo termina con el detalle de cada
paso y el error concreto.
