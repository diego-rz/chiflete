# Data Model: Endurecimiento del servicio

**Feature**: 005 | **Date**: 2026-12-12 | **Plan**: [plan.md](./plan.md)

Nada se persiste. Todo el estado nuevo vive en la memoria del backend, sin relación con personas ni
peticiones, y se pierde al reiniciar.

## Backend

### Provider (enum, `application.port.out`)

| Valor | Consumo por llamada | Períodos con tope (por defecto) |
|---|---|---|
| `OPEN_METEO` | 1 | 60 s: 480 · 60 min: 4 000 · 24 h: 8 000 |
| `GEONAMES` | 3 (créditos) | 60 min: 800 · 24 h: 8 000 |

### BusyReason (enum, `application.port.out`)

`LIMIT_REACHED` (tope alcanzado) o `QUOTA_EXHAUSTED` (el proveedor informó que su cupo está agotado).

### ProviderLimits (record, `application.service`)

Topes de un proveedor: lista de `(período, máximo)`. **Validación**: máximo entero y positivo; si no, el
servicio no arranca y el mensaje nombra la propiedad (FR-004).

### ProviderGate (`application.service`)

Por proveedor: el consumo en curso, una cola por período de consumos terminados `(instante del final,
cantidad)` con su suma, y el final de la pausa (`pausedUntil`, opcional).

| Operación | Regla |
|---|---|
| `acquire(Provider…)` → `Reservation` | Atómica. Falla con `QUOTA_EXHAUSTED` si algún proveedor está en pausa y con `LIMIT_REACHED` si alguno pasaría de un tope; en ambos casos no anota nada. Si no falla, suma el consumo de todos al consumo en curso |
| `Reservation.call(Provider, llamada)` | Comprueba la pausa, llama fuera del cerrojo y, al acabar de cualquier forma, pasa su consumo de en curso a terminado con el instante actual. Si el adaptador señala cupo agotado, pausa 60 s o 15 min y falla con `QUOTA_EXHAUSTED` |
| `Reservation.close()` | Termina los consumos que no llegaron a llamar. Repetirla no tiene efecto |

Un consumo cuenta mientras está en curso y, después, mientras `ahora − final < período`. Condición para
admitir, en cada período: `en curso + terminados + cantidad ≤ tope`. El instante del final nunca es anterior
al último anotado, aunque el reloj retroceda.

```mermaid
stateDiagram-v2
    [*] --> Disponible
    Disponible --> TopeAlcanzado: el consumo siguiente pasaría del tope
    TopeAlcanzado --> Disponible: los consumos antiguos salen del período
    Disponible --> EnPausa: el proveedor informa cupo agotado
    TopeAlcanzado --> EnPausa: llamada en curso informa cupo agotado
    EnPausa --> EnPausa: otro aviso (final más lejano)
    EnPausa --> Disponible: pasan 60 s o 15 min
```

### Excepciones (`application.port.out`, sin mensaje ni causa)

- `ProviderQuotaExhaustedException(boolean perMinute)`: la lanza un adaptador y solo la ve `ProviderGate`.
- `ProviderBusyException(Provider, BusyReason)`: la ve el adaptador web → `503 SERVICE_BUSY`.

### CityCoordinates (record, `domain`)

`latitude`, `longitude`: las de la ciudad consultada, nunca las del usuario. Igualdad por valor numérico
exacto; `-0.0` se normaliza a `0.0` (FR-060).

### RecentResponses&lt;V&gt; (`application.service`)

Mapa `CityCoordinates → (valor, obtenida en)` en orden de obtención. Una instancia para el clima y otra
para el pronóstico.

| Regla | Valor |
|---|---|
| Vigencia | `0 ≤ ahora − obtenida < 5 min`; servir no la prolonga (FR-061) |
| Máximo | 1 000; se descarta la más antigua (FR-064) |
| Valor del clima | `WeatherObservation`; `stale` se calcula al servir (FR-067) |
| Valor del pronóstico | `ObservedForecast`: días del proveedor y zona de la ciudad |
| Vigencia adicional del pronóstico | el primer día es la fecha actual en la zona de la ciudad (FR-066) |
| No se guarda | fallos, rechazos, pronóstico sin días o sin zona legible (FR-063) |

### UsageMetrics (puerto, `application.port.out`)

| Métrica | Etiquetas |
|---|---|
| `chiflete.requests.busy` | `provider` = `open_meteo`, `geonames`; `reason` = `limit_reached`, `quota_exhausted` |
| `chiflete.responses` | `data` = `current_weather`, `daily_forecast`; `source` = `saved`, `provider` |

Todas las combinaciones se registran al arrancar con valor 0. `nearest-city` con los dos proveedores
saturados cuenta una vez, por GeoNames. `source=provider` cuenta solo las atendidas con éxito.

### OperationLog (cambios)

| Campo | Cuándo |
|---|---|
| `outcome: SERVICE_BUSY`, `provider`, `reason` | Rechazo por saturación (FR-054) |
| `saved: true` o `false` | Éxito de clima o pronóstico (FR-072) |

### NearbyPlaceFinder (puerto existente, cambio)

`isConfigured()`: falso si no hay credencial. El servicio responde entonces 502 sin reservar consumo.

### CitySearchQuery (cambio)

`0 ≤ offset ≤ 99` se comprueba antes que `offset + limit ≤ 100`.

## Frontend

### Fallo de una petición

`ApiError { status, code }`, que lanza el único ayudante de `fetch` del navegador. `failureKind(error)`
devuelve `"busy"` solo con 503 y `SERVICE_BUSY`; en otro caso, `"failure"` (SC-002).

### Estados de pantalla

| Estado existente | Cambio |
|---|---|
| `SearchState.error`, `WeatherState.error`, `LocationState.error`, `DailyForecastView.error` | Añaden `kind: "busy" \| "failure"` |
| `SearchState.loaded.more` | Añade `"busy"` junto a `"failed"` |

El mensaje es `error.busy` en `es.json`. Cada estado conserva su lugar, su forma de reintentar y su
`role="alert"` (FR-015, FR-018). Ningún estado reintenta solo (FR-016).

### Resultado en el registro del proxy

Se añaden `SERVICE_BUSY` y `CANCELLED` (FR-054, FR-056).
