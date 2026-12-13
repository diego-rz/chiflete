# Fixtures de Open-Meteo

Respuestas reales capturadas el 2026-11-09 (research R1 y R3):

| Archivo | Petición |
|---------|----------|
| `search-cordoba.json` | `GET geocoding-api.open-meteo.com/v1/search?name=cordoba&count=6&language=es&format=json` |
| `search-empty.json` | `GET .../v1/search?name=xyzqwv&count=6&language=es&format=json` (sin campo `results`) |
| `search-no-country.json` | Primer resultado de `GET .../v1/search?name=san%20juan&count=20&language=es&format=json` ("San Juan", Puerto Rico, sin `country`) |
| `forecast-cordoba.json` | `GET api.open-meteo.com/v1/forecast?latitude=-31.4135&longitude=-64.18105&current=temperature_2m,precipitation,wind_speed_10m,wind_direction_10m,relative_humidity_2m,pressure_msl,visibility&timeformat=unixtime&timezone=GMT` |
| `forecast-partial.json` | `forecast-cordoba.json` sin `visibility` ni `wind_direction_10m` (derivado: el proveedor real siempre los informó) |
| `error-400.json` | Cuerpo real de `400` de `GET .../v1/forecast?latitude=999&longitude=0&current=temperature_2m` |

Añadidas el 2026-11-22 para la funcionalidad 002 (research R1):

| Archivo | Petición |
|---------|----------|
| `get-cordoba.json` | `GET geocoding-api.open-meteo.com/v1/get?id=3860259&language=es&format=json` |
| `get-not-found.json` | `GET .../v1/get?id=999999999&language=es&format=json` (responde `400`) |

Añadidas el 2026-11-30 para la funcionalidad 003 (research R1):

| Archivo | Petición | `weather_code` / `is_day` |
|---------|----------|---------------------------|
| `forecast-cordoba-condition.json` | `GET api.open-meteo.com/v1/forecast?latitude=-31.4135&longitude=-64.18105&current=temperature_2m,precipitation,wind_speed_10m,wind_direction_10m,relative_humidity_2m,pressure_msl,visibility,weather_code,is_day&timeformat=unixtime&timezone=GMT` | 3 (cubierto) / 1 (día) |
| `forecast-tokyo-night.json` | La misma consulta con `latitude=35.6895&longitude=139.69171` (Tokio) | 0 (despejado) / 0 (noche) |
| `forecast-unknown-code.json` | `forecast-cordoba-condition.json` con `"weather_code":4` y `"is_day":2` (derivado: valores que el proveedor no usa) | 4 / 2 |

Añadidas el 2026-12-04 para la funcionalidad 004 (research R1, R2, R3 y R14). Las cuatro capturas
reales se hicieron entre las 19:20:00 y las 19:20:03 UTC (16:20 en Argentina, UTC−3), con la
consulta base

`GET api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset&timezone=auto&forecast_days=7`

| Archivo | Origen | Qué cubre |
|---------|--------|-----------|
| `daily-cordoba.json` | Captura real con `latitude=-31.4135&longitude=-64.18105` (Córdoba) | Caso normal: 7 días desde `2026-12-04`, zona `America/Argentina/Cordoba`, amanecer `06:04` y atardecer `20:09` el primer día |
| `daily-tokyo.json` | Captura real con `latitude=35.6895&longitude=139.69171` (Tokio), a las 16:20 de Argentina | Fecha local adelantada: `daily.time[0]` = `2026-12-05`, el día siguiente al de Argentina (SC-010) |
| `daily-longyearbyen-polar-night.json` | Captura real con `latitude=78.22&longitude=15.65` (Longyearbyen) | Noche polar: `sunrise` y `sunset` = `"DT00:00"` los 7 días; `uv_index_max` = 0 |
| `daily-mcmurdo-midnight-sun.json` | Captura real con `latitude=-77.85&longitude=166.67` (McMurdo) | Sol de medianoche: `sunrise` = `"DT00:00"` y `sunset` = `"(D+1)T00:00"`; empieza en `2026-12-05` |
| `daily-partial.json` | **Derivada** de `daily-cordoba.json` | Datos ausentes (FR-015): `null` en `temperature_2m_min[1]`, `precipitation_probability_max[2]`, `wind_direction_10m_dominant[3]`, `weather_code[4]` y `sunrise[5]`; sin la clave `uv_index_max` (ni en `daily` ni en `daily_units`); ceros que no son ausentes: `precipitation_probability_max[0]` = 0 y `wind_speed_10m_max[0]` = 0.0 |
| `daily-empty.json` | **Derivada** de `daily-cordoba.json` | Sin días: todos los arrays de `daily` vacíos (→ `502`, FR-020) |
| `daily-uv-boundaries.json` | **Derivada** de `daily-cordoba.json` | Redondeo y límites del UV: `uv_index_max` = `[2.49, 2.5, 5.5, 7.5, 10.5, 0, 11.2]` |

Valores ausentes: verificado el mismo día que el proveedor **no omite el array** cuando falta un
valor diario, sino que pone `null` en esa posición. Con `forecast_days=16`, los últimos días de
`weather_code` y `precipitation_probability_max` llegan como `null`, y con
`models=ecmwf_ifs025` (que no calcula el UV) `uv_index_max` llega con todos los valores `null`.
Por eso `daily-partial.json` usa `null` dentro de los arrays; la ausencia completa de
`uv_index_max` se conserva para cubrir también un array que no llega.

Añadidas el 2026-12-13 para la funcionalidad 005 (research R2). **Derivadas**: no se obtuvieron
llamando al proveedor ni provocando el límite. Tienen el mismo formato que `error-400.json` y en
`reason` llevan solo el comienzo del texto que cita research R2, sin la frase que, según el proveedor,
lo continúa. El comienzo de `error-429-hourly.json` sigue el mismo patrón que los de `minutely` y `daily`; es una
inferencia (R2 lo abrevia como "Hourly…"). La cabecera `X-RateLimit-Window` también sale de R2. Las cabeceras no forman
parte del cuerpo: cada prueba las añade a la respuesta simulada, junto con el estado HTTP 429.

| Archivo | Cabecera `X-RateLimit-Window` | Qué representa |
|---------|-------------------------------|----------------|
| `error-429-minutely.json` | `60` | Cupo por minuto agotado (pausa de 60 s) |
| `error-429-hourly.json` | `3600` | Cupo por hora agotado (pausa de 15 min) |
| `error-429-daily.json` | `86400` | Cupo por día agotado (pausa de 15 min) |
| `error-429-concurrent.json` | ausente | "Demasiadas peticiones simultáneas": no es cupo agotado y se tratará como fallo del proveedor |

Según R2, la implementación leerá primero la cabecera y, si falta, el comienzo del campo `reason`; el
texto completo no se usará.
