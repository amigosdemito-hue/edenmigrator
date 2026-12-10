# Instalación y configuración

Guía completa de EdenMigrator. Para el resumen rápido, mira el [README](../README.md).

## 1. Requisitos

| Elemento | Mínimo | Notas |
|---|---|---|
| Servidor | Paper 1.21 | Probado en Paper 26.2 |
| Java | 21 | 25 también funciona |
| Maven | 3.8 | Solo para compilar |
| Puerto libre | 1 | Solo si abres el panel a internet |

Spigot y Purpur suelen funcionar, pero no están probados. El plugin usa la API de Paper y Adventure.

## 2. Instalar

1. Copia el jar en `plugins/`.
2. Arranca el servidor una vez.
3. Edita `plugins/EdenMigrator/config.yml`.
4. Reinicia o ejecuta `/edenmigrator reload`.

En el arranque verás:

```
[EdenMigrator] Enabling EdenMigrator v1.0.0
[EdenMigrator] Panel web: https://127.0.0.1:8099 · publico: https://panel.ejemplo.com
[EdenMigrator] Historial: 2008 cuentas encontradas, 640 IPs
```

## 3. El panel

### Modos de cifrado

| Modo | Cuándo usarlo | Qué hace |
|---|---|---|
| `auto` | Acceso directo por IP o puerto | Genera un certificado propio en `plugins/EdenMigrator/panel-selfsigned.p12`. El navegador avisa una vez. |
| `proxy` | Dominio con certificado del host | El panel habla HTTP y el proxy del host pone el HTTPS. |
| `off` | Red local o túnel SSH | Sin cifrar. No lo uses en internet. |

### Exponerlo con seguridad

```yaml
panel:
  bind: "0.0.0.0"
  port: 25783
  https: auto
  public-host: "45.126.210.104"   # sin https:// y sin puerto
```

Recomendaciones:

- Usa un puerto alto y no estándar.
- Deja la clave que genera el plugin; si la cambias, usa 24 caracteres o más.
- Con `bind: 127.0.0.1`, entra por túnel SSH:

  ```bash
  ssh -L 8099:127.0.0.1:8099 usuario@servidor
  ```

  Luego abre `http://127.0.0.1:8099`.

- El panel solo escribe al lanzar una migración. Para consultar, puede quedarse en solo lectura con una copia del jar.

### Certificado propio válido

Si tienes un `.p12` de tu dominio:

```yaml
panel:
  https: auto
  public-host: "panel.ejemplo.com"
  keystore: "mi-certificado.p12"
  keystore-password: "la-clave-del-p12"
```

## 4. Migración

### Preparar el receptor

La cuenta que recibe **debe haber entrado al menos una vez**. Así el servidor ya creó su UUID y sus archivos.

### Lanzar

1. Panel → **Migración**.
2. Busca la cuenta origen y la destino.
3. Revisa la lista de pasos y confirma.

También por API:

```bash
curl -X POST -H "Authorization: Bearer TU_CLAVE" \
  "https://panel.ejemplo.com/api/migrate?from=UUID_ORIGEN&to=UUID_DESTINO"
```

### Parámetros

| Clave | Por defecto | Qué controla |
|---|---|---|
| `migration.freeze-timeout-seconds` | 90 | Espera a que el jugador salga. |
| `migration.backup` | true | Copia el estado del receptor. |
| `migration.reference-rewrite` | false | Reescribe el UUID en archivos de texto. |
| `migration.reference-scan-limit-mb` | 8 | Tamaño máximo por archivo al buscar. |
| `migration.economy-via-vault` | false | Transfiere saldo por Vault. Déjalo en false con EssentialsX. |
| `migration.migrate-internal-db` | true | Mueve muertes, chats, sesiones y sanciones del propio plugin. |
| `migration.kick-message` | — | Mensaje al expulsar. Acepta MiniMessage. |

### Después de migrar

- Revisa el detalle del trabajo en el panel.
- Entra con la cuenta nueva y comprueba saldo, homes y rangos.
- Los pasos en `error` muestran el motivo; casi siempre es un archivo bloqueado o una base sin permisos.

## 5. Bases de datos externas

Si el plugin usa MySQL, actívalo en `databases`:

```yaml
databases:
  dhome:
    enabled: true
    host: "127.0.0.1"
    port: 3306
    database: "dhome"
    user: "usuario"
    password: "clave"
    table-prefix: ""
```

Si el plugin usa SQLite, deja `enabled: false` y EdenMigrator lee el archivo `.db`
de la carpeta del plugin.

`table-prefix` filtra las tablas. Vacío = todas las del esquema.

## 6. Historial

```yaml
history:
  enabled: true
  scan-on-start: true
  rescan-hours: 6
  read-logs: true
  max-log-files: 800
  read-plugin-databases: true
```

El primer escaneo tarda según el tamaño del servidor. Se puede lanzar a mano con `POST /api/history`.

## 7. Problemas comunes

| Síntoma | Causa | Solución |
|---|---|---|
| `Address already in use` | Otro proceso usa el puerto | Cambia `panel.port`. |
| El panel no responde desde fuera | `bind` en localhost | Pon `0.0.0.0` y abre el puerto. |
| HTTPS no disponible | Fallo al crear el certificado | Revisa los permisos de `plugins/EdenMigrator`. |
| `No tienes permiso` | Falta `eden.migrator.admin` | Añade el permiso al rango. |
| La migración falla en un paso | Archivo bloqueado o sin acceso | Mira el detalle del trabajo en el panel. |
| Aparecen pocas cuentas | Escaneo desactivado | Activa `history.enabled` y reinicia. |

Los logs del plugin están en la consola del servidor, con el prefijo `[EdenMigrator]`.

## 8. Copias de seguridad

Antes de una migración, guarda:

- `plugins/EdenMigrator/data.db`,
- la carpeta del world y `playerdata`,
- las carpetas de los plugins que vayas a migrar.

El plugin hace su propia copia del receptor, pero no sustituye a una copia completa.
