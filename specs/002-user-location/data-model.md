# Data Model: Clima en mi ubicación

**Feature**: [spec.md](./spec.md) | **Research**: [research.md](./research.md) |
**Contrato**: [contracts/openapi.yaml](./contracts/openapi.yaml)

Solo se describe lo nuevo. `City` y `CurrentWeather` no cambian; ver el
[data model de 001](../001-city-current-weather/data-model.md). No hay persistencia: todo existe
solo durante una petición o en la memoria de la pantalla.

## UserLocation (Ubicación del usuario) — solo entrada

Cuerpo de `POST /api/v1/nearest-city`.

| Campo | Tipo | Unidad | Reglas |
|-------|------|--------|--------|
| `latitude` | número | ° (WGS84) | Obligatorio, −90 a 90. El cliente lo envía con 2 decimales. |
| `longitude` | número | ° (WGS84) | Obligatorio, −180 a 180. El cliente lo envía con 2 decimales. |

- **Redondeo** (FR-018, research R5): el navegador redondea a 2 decimales antes de enviar; el
  dominio vuelve a redondear a 2 decimales al construir el valor. Ningún cálculo posterior usa
  más precisión.
- **Validación**: fuera de rango, no numérico o cuerpo ilegible → `400 INVALID_REQUEST`. Ni el
  mensaje de la excepción ni el log incluyen los valores recibidos.
- **Ciclo de vida**: existe solo durante la petición. Ya redondeada, se envía a GeoNames para
  encontrar la localidad más cercana (research R1); nunca se registra, se mide ni se guarda
  (FR-019, FR-020).

## NearestCity (Ciudad identificada) — salida

Respuesta `200` de `POST /api/v1/nearest-city`.

| Campo | Tipo | Unidad | Reglas |
|-------|------|--------|--------|
| `city` | `City` (de 001) | — | Obligatorio. Mismo registro, nombres y coordenadas que devuelve la búsqueda (FR-007). |
| `distance` | número ≥ 0 | km | Obligatorio. Distancia de haversine entre la `UserLocation` redondeada y las coordenadas de `city`, con 1 decimal. |

- **Elección** (FR-007, FR-011): la localidad poblada que GeoNames `findNearbyPlaceName`
  devuelve como la más cercana; su `geonameId` se resuelve con Open-Meteo `/v1/get` para obtener
  `city`. Solo localidades de 1 000 habitantes o más (o capitales) hasta 300 km (research R2).
- **Sin ciudad** (FR-011b): si GeoNames no devuelve ninguna localidad (lista vacía o error `15`)
  o Open-Meteo no conoce el id, no hay `NearestCity`: la respuesta es `404 NO_CITY_FOUND`.
- **Presentación** (FR-011a): el frontend muestra `distance < 1` como "a menos de 1 km de tu
  ubicación" y si no, `Math.round(distance)` km.

## NearbyPlace (Localidad cercana) — interno del backend

Resultado del puerto `NearbyPlaceFinder`: solo el `geonameId` (entero largo) de la localidad más
cercana según GeoNames. Los demás campos de su respuesta (nombre, distancia, provincia) se
ignoran: los nombres vienen de Open-Meteo y la distancia la calcula el dominio (research R3).

## Errores (contrato)

Se añade un valor al enum `Error.code`:

| Código | Estado | Cuándo | Mensaje en la UI |
|--------|--------|--------|------------------|
| `NO_CITY_FOUND` | 404 | GeoNames no devuelve ninguna localidad u Open-Meteo no conoce su id | `location.noCity` |
| `INVALID_REQUEST` | 400 | Ubicación ausente, fuera de rango o cuerpo ilegible | "Error interno" |
| `PROVIDER_UNAVAILABLE` | 502 | GeoNames u Open-Meteo fallan, cupo de GeoNames agotado o credencial ausente o inválida | "Error interno" |
| `PROVIDER_TIMEOUT` | 504 | GeoNames u Open-Meteo no responden a tiempo | "Error interno" |

## Estados de la detección en la UI (frontend, no se transmiten)

```text
idle ──clic──▶ locating ──posición──▶ resolving ──200──▶ (clima de 001 con distance)
                 │                       ├──404──▶ noCity
                 ├──PERMISSION_DENIED──▶ denied
                 ├──POSITION_UNAVAILABLE / TIMEOUT (10 s)──▶ unavailable
                 │                       └──otro error / 5 s──▶ error ("Error interno")
cualquier estado ──el usuario escribe o elige una ciudad──▶ idle (resultado pendiente descartado)
denied / unavailable / noCity / error ──clic──▶ locating (reintento, FR-016)
```

- `locating` y `resolving` muestran la indicación de carga y deshabilitan el botón (FR-005).
- El clima obtenido por ubicación guarda `{ city, distance }` en memoria. "Actualizar" usa
  `city` sin volver a detectar (FR-010); elegir una ciudad en la búsqueda descarta `distance`.
- Nada de esto se guarda en `localStorage`, `sessionStorage` ni cookies (FR-019).
