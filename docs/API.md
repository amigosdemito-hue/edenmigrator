# API del panel

El panel expone una API JSON en el mismo puerto de la interfaz. Todas las rutas
`/api/` piden la clave. La página estática no pide clave para poder mostrar el
formulario de acceso.

## Autenticación

Tres formas, cualquiera vale:

| Forma | Ejemplo |
|---|---|
| Cabecera estándar | `Authorization: Bearer CLAVE` |
| Cabecera propia | `X-Panel-Token: CLAVE` |
| Parámetro | `?token=CLAVE` |

```bash
curl -H "Authorization: Bearer CLAVE" https://panel.ejemplo.com/api/health
```

Sin clave o con clave mala: `401` y `{"error":"Clave del panel incorrecta o ausente."}`.

La comparación es en tiempo constante. La clave está en
`plugins/EdenMigrator/config.yml`, campo `panel.token`. Si está vacío, el plugin
genera una en el primer arranque.

## Códigos de estado

| Código | Significado |
|---|---|
| `200` | Correcto. |
| `400` | Parámetro inválido, por ejemplo un UUID mal escrito. |
| `401` | Falta la clave o no coincide. |
| `404` | Ruta o trabajo no encontrado. |
| `500` | Error interno. Mira la consola del servidor. |

## Rutas

### `GET /api/health`

```json
{
  "ok": true,
  "plugin": "EdenMigrator",
  "panel": "EDEN MIGRATOR",
  "public_url": "https://panel.ejemplo.com",
  "https": "auto"
}
```

### `GET /api/status`

Resumen del servidor y del plugin para la cabecera del panel.

### `GET /api/online`

Jugadores conectados con ping, mundo, modo, vida y sesión.

### `GET /api/players`

| Parámetro | Por defecto | Límite |
|---|---|---|
| `search` | vacío | Nombre o UUID parcial. |
| `type` | `all` | `all`, `online`, `offline`, `suspicious`… |
| `limit` | 200 | 1 a 5000 |

### `GET /api/player/{uuid}`

Ficha completa: nombre, última conexión, IPs, saldo, homes, rangos, muertes y
estadísticas.

### `GET /api/player/{uuid}/inventory`

Inventario guardado, con la vista de 36 + 4 espacios.

### `GET /api/references/{uuid}?name=Nombre`

Busca el UUID y el nombre viejos en los archivos de otros plugins. Devuelve cada
archivo, la línea y el texto encontrado. No escribe nada.

### `GET /api/deaths?limit=60`

Muertes recientes. Máximo 200.

### `GET /api/suspicion`

```json
{
  "players": [ { "uuid": "…", "name": "…", "score": 14 } ],
  "recent": [ { "uuid": "…", "reason": "chat", "at": 1700000000 } ]
}
```

### `GET /api/monitor`

TPS de 1, 5 y 15 minutos, CPU del proceso, RAM del heap, ping medio, mundos y
versiones. Los datos vienen del historial guardado en `data.db`.

### `GET /api/tab`

Lista para la vista **Conectados**: nombre, ping, mundo, modo, vida, sesión y
coordenadas.

### `GET /api/network`

IPs registradas, países, cuentas por IP y últimas conexiones geolocalizadas.

### `GET /api/plugins`

Estado de cada adaptador:

```json
[
  {
    "id": "essentials",
    "label": "EssentialsX (homes, saldo, kits)",
    "plugin": "Essentials",
    "installed": true,
    "supported": true,
    "enabled": true,
    "note": "Copia el archivo del jugador y libera la cache."
  }
]
```

### `GET /api/jobs` y `GET /api/jobs/{id}`

Historial de migraciones y detalle de un trabajo, con cada paso y su estado.

### `GET /api/history` · `POST /api/history`

`GET` devuelve el estado del escaneo de archivos antiguos. `POST` lo lanza ahora.

### `POST /api/migrate?from={uuid}&to={uuid}`

Inicia una migración. Cabecera opcional `X-Operator` para el nombre de quien la
lanza; por defecto `panel`.

```bash
curl -X POST \
  -H "Authorization: Bearer CLAVE" \
  -H "X-Operator: Gabi" \
  "https://panel.ejemplo.com/api/migrate?from=11111111-1111-1111-1111-111111111111&to=22222222-2222-2222-2222-222222222222"
```

Respuesta:

```json
{ "id": "a1b2c3d4e5f6", "ok": true }
```

Errores posibles con `400`:

| Mensaje | Motivo |
|---|---|
| `Cuenta invalida.` | UUID nulo o mal formado. |
| `Las cuentas deben ser distintas.` | Origen y destino son la misma cuenta. |
| `La cuenta receptora debe haber entrado al menos una vez.` | El destino no tiene datos. |
| `Una de las cuentas ya tiene una migracion en curso.` | Hay otro trabajo activo. |

### `POST /api/reload`

Recarga `config.yml` y reinicia monitor, geolocalización y panel. No reinicia el
servidor.

## Ejemplos con JavaScript

```js
const base = "https://panel.ejemplo.com";
const headers = { "Authorization": "Bearer " + clave };

const estado = await fetch(base + "/api/status", { headers }).then(r => r.json());
const jugadores = await fetch(base + "/api/players?search=gabi", { headers }).then(r => r.json());
```

## Notas

- Las rutas que tocan el servidor se ejecutan en el hilo principal de Paper y
  esperan como máximo 10 segundos.
- El panel usa 4 hilos propios, marcados como daemon.
- No hay CORS abierto: la interfaz se sirve desde el mismo origen.
- La API no permite borrar datos. Solo lee y lanza migraciones o recargas.
