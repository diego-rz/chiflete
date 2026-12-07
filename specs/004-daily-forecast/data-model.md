# Data Model: Pronóstico de los próximos días

**Feature**: 004-daily-forecast | **Date**: 2026-12-04 | **Plan**: [plan.md](./plan.md)

No hay persistencia ni caché, como en 001, 002 y 003. Este documento describe los datos nuevos y
cómo viajan del proveedor a la pantalla. ➕ = nuevo, ✏️ = modificado.

## Backend (dominio)

Todo en `ar.chiflete.weather.domain`, sin dependencias de Spring ni de Jackson
(`HexagonalArchitectureTest`).

### DailyObservation ➕

Un día tal como lo entrega el proveedor (research R1). Todo campo salvo `date` puede ser `null`.

| Campo | Tipo | Origen (`daily.*[i]`) | Notas |
|-------|------|-----------------------|-------|
| `date` | `LocalDate` | `time` | Fecha local de la ciudad (`timezone=auto`) |
| `weatherCode` | `Integer` | `weather_code` | WMO crudo; la clasificación no es del adaptador |
| `temperatureMaxCelsius` | `Double` | `temperature_2m_max` | |
| `temperatureMinCelsius` | `Double` | `temperature_2m_min` | |
| `precipitationProbabilityPercent` | `Integer` | `precipitation_probability_max` | |
| `windSpeedMaxKmh` | `Double` | `wind_speed_10m_max` | Sostenido, sin ráfagas |
| `windDirectionDegrees` | `Integer` | `wind_direction_10m_dominant` | |
| `uvIndexMax` | `Double` | `uv_index_max` | Adimensional, sin redondear |
| `sunrise` | `LocalDateTime` | `sunrise` | Hora local de la ciudad, sin desplazamiento |
| `sunset` | `LocalDateTime` | `sunset` | Ídem; en el sol de medianoche es `D+1 T00:00` (R3) |

### ForecastDay ➕

Un día del pronóstico que entrega el sistema (spec, "Día del pronóstico").

| Campo | Tipo | Regla |
|-------|------|-------|
| `date` | `LocalDate` | Obligatorio |
| `condition` | `Optional<WeatherCondition>` | `WeatherCondition.fromWmoCode(weatherCode)` (003). `null` o desconocido → vacío (FR-005) |
| `temperatureMax` | `Optional<Double>` | Tal cual |
| `temperatureMin` | `Optional<Double>` | Tal cual |
| `precipitationProbability` | `Optional<Integer>` | Tal cual; `0` no es ausente (FR-015) |
| `windSpeedMax` | `Optional<Double>` | Tal cual |
| `windDirection` | `Optional<Integer>` | Tal cual |
| `uvIndex` | `Optional<Integer>` | `(int) Math.floor(uvIndexMax + 0.5)`; `null` → vacío (R4) |
| `sunrise` | `Optional<LocalTime>` | `sunrise.toLocalTime()`, salvo `00:00` o `null` → vacío (R3, FR-002a) |
| `sunset` | `Optional<LocalTime>` | Ídem con `sunset` |

- `static ForecastDay from(DailyObservation observation)`: aplica las reglas sin conocer ni el
  reloj ni la zona horaria (las fechas ya vienen locales de la ciudad).

### DailyForecast ➕

| Campo | Tipo | Regla |
|-------|------|-------|
| `measurementSystem` | `MeasurementSystem` | Siempre `METRIC` (001 FR-013a) |
| `days` | `List<ForecastDay>` | De 1 a 7, en el orden del proveedor (cronológico) |

- `static DailyForecast from(List<DailyObservation> observations)`: lanza
  `IllegalStateException` si la lista está vacía. No pasa nunca, porque el caso de uso lo
  comprueba antes (R10). Se queda con los 7 primeros.

### WeatherCondition (003) — sin cambios

Se reutiliza `fromWmoCode`. El reparto de códigos es el mismo para el código diario (FR-005).

## Backend (aplicación)

| Elemento | Tipo | Responsabilidad |
|----------|------|-----------------|
| `port.in.GetDailyForecast` ➕ | interfaz | `DailyForecast daily(double latitude, double longitude)`; `IllegalArgumentException` si las coordenadas están fuera de rango |
| `port.out.DailyForecastProvider` ➕ | interfaz | `List<DailyObservation> daily(double latitude, double longitude)`; lanza las excepciones de puerto existentes |
| `service.GetDailyForecastService` ➕ | clase | Valida, registra con `OperationLog("DAILY_FORECAST")`, llama al proveedor; lista vacía → `ProviderUnavailableException` dentro de la llamada registrada (R10, R12) |

Línea de log por petición (R12):

| Clave | Valor |
|-------|-------|
| `operation` | `DAILY_FORECAST` |
| `outcome` | `SUCCESS`, `PROVIDER_ERROR` o `TIMEOUT` |
| `latitude`, `longitude` | Coordenadas de la ciudad consultada |
| `days` | Número de días recibidos (solo con `SUCCESS`) |
| `durationMs` | Duración |

## Backend (adaptadores)

- `adapter.out.openmeteo.OpenMeteoDailyForecastProvider` ➕: hace la consulta de research R1 con
  el cliente del `forecast-url`. Lee `daily` con registros internos de Jackson
  (`@JsonIgnoreProperties(ignoreUnknown = true)`). Cada array puede faltar, ser más corto o
  contener `null` (R10). Sin `daily` o sin `time` → lista vacía. Un `sunrise` o `sunset`
  ilegible → ausente; una fecha de `time` ausente o ilegible → `ProviderUnavailableException`.
- `adapter.in.web.CitiesController` ✏️: implementa `getDailyForecast` de la interfaz generada
  `WeatherApi` y traduce `DailyForecast` al modelo generado. `LocalTime` se formatea como `HH:mm`
  y los vacíos van como `null` (Jackson `non_null` los omite).
- `config.OpenMeteoConfig` ✏️: beans `DailyForecastProvider` y `GetDailyForecast`.

## Contrato (1.3.0)

Ver [contracts/openapi.yaml](./contracts/openapi.yaml): `GET /api/v1/daily-forecast` y los
esquemas `DailyForecast` y `ForecastDay`. Es un cambio compatible: no modifica nada existente,
salvo la descripción de `WeatherCondition`.

## Frontend

### Tipos (generados, nunca a mano)

`components["schemas"]["DailyForecast"]` y `components["schemas"]["ForecastDay"]` en
`src/lib/api-types.ts` (regenerado).

### ForecastState (página) ➕

```text
idle
loading  { city }
loaded   { city, forecast: DailyForecast, generation: number }
error    { city }
```

| Evento | Clima actual (sin cambios) | Pronóstico |
|--------|----------------------------|------------|
| Elegir ciudad / ciudad por ubicación | `loading` → `loaded`/`error` | `loading` → `loaded`/`error` (en paralelo) |
| "Actualizar" | ídem | ídem (FR-018, FR-018a) |
| "Reintentar" del pronóstico | sin cambios | `loading` → `loaded`/`error` (FR-021) |
| Error de detección de ubicación | `idle` | `idle` (FR-017a) |
| Otra ciudad durante la carga | solo la última | solo la última (`useLatestRequest`) |

- La sección se renderiza solo si el clima no está en `idle` (FR-017a).
- `generation` aumenta con cada respuesta. La lista lleva `key={generation}`, así que cada
  pronóstico nuevo empieza con todas las filas plegadas (FR-011, FR-018a).

### Presentación (`src/lib/weather-presentation.ts` ✏️)

| Elemento | Definición |
|----------|------------|
| `UvLevel` | `"LOW" \| "MODERATE" \| "HIGH" \| "VERY_HIGH" \| "EXTREME"` |
| `uvLevelOf(index: number): UvLevel` | 0–2, 3–5, 6–7, 8–10, ≥ 11 (FR-012) |
| `uvReferenceColors: Record<UvLevel, string>` | Referencias de la OMS (research R5) |
| `uvBadgeColors: Record<UvLevel, { fill: string; text: string }>` | Relleno y texto (research R5) |
| Borde de la etiqueta | `var(--ink)` del tema (`themeTokens[theme].ink`) |

### Icono neutro (`src/components/ConditionIcon.tsx` ✏️)

`NoConditionIcon({ className })`: el mismo `<svg>` que `ConditionIcon` (24 × 24, trazo 1,75,
`currentColor`, `role="img"`), con un círculo discontinuo y `aria-label` `conditionIcon.none`.
Se usa en la fila cuando el día no tiene condición, junto al nombre "-" (FR-014).

### Formato (`src/lib/format.ts` ✏️)

| Función | Resultado |
|---------|-----------|
| `forecastDayLabel(date: string, index: number)` | `{ short, long }`: índice 0 → `forecast.today` en los dos; si no, `weekday.short.N` / `weekday.long.N` + `" "` + día del mes (research R8) |
| Amanecer y atardecer | Se muestran tal cual llegan (`"06:04"`), seguidos de la indicación `forecast.localTime` |

### Catálogo (`src/i18n/messages/es.json` ✏️)

`forecast.title`, `forecast.today`, `forecast.loading`, `forecast.error` ("No se pudo cargar el
pronóstico"), `forecast.retry` ("Reintentar"), `forecast.max`, `forecast.min`,
`forecast.precipitationProbability`, `forecast.windMax`, `forecast.windDirection`, `forecast.uv`,
`forecast.sunrise`, `forecast.sunset`, `forecast.localTime` ("hora local de la ciudad"),
`forecast.condition`, `uvLevel.LOW` … `uvLevel.EXTREME`, `weekday.short.0` … `weekday.short.6`,
`weekday.long.0` … `weekday.long.6`, `conditionIcon.none` ("Condición no informada"). Se reutilizan `unit.*`, `cardinal.*`, `condition.*`,
`conditionIcon.*.day` y `weather.missing`.

## Validaciones y reglas (trazabilidad)

| Regla | Dónde | Prueba |
|-------|-------|--------|
| 7 días, hoy primero, orden (FR-001, SC-002) | Proveedor + `DailyForecast.from` | `OpenMeteoDailyForecastProviderTest`, `DailyForecastTest` |
| Sin días → fallo (FR-020) | `GetDailyForecastService` | `GetDailyForecastServiceTest`, `DailyForecastContractTest` |
| Ausentes omitidos, 0 no es ausente (FR-004, FR-015) | `ForecastDay.from`, controlador | `ForecastDayTest`, `DailyForecastContractTest` |
| Sol que no sale o no se pone → vacío (FR-002a) | `ForecastDay.from` | `ForecastDayTest` con fixtures polares |
| UV redondeado y nivel (FR-012, SC-009) | `ForecastDay.from`, `uvLevelOf` | `ForecastDayTest`, `weather-presentation.test.ts` |
| Colores UV: ±10° de matiz, texto ≥ 4,5, borde ≥ 3 (FR-012b) | `weather-presentation.ts` | `weather-presentation.test.ts` |
| Hora local de la ciudad (FR-006a, SC-010) | Proveedor (`timezone=auto`) | `OpenMeteoDailyForecastProviderTest` (Tokio), `forecast.spec.ts` con otra `timezoneId` |
