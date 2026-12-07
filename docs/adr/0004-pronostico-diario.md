# ADR 0004: Pronóstico diario de los próximos días

- **Estado**: Aceptado
- **Fecha**: 2026-12-04
- **Funcionalidad**: [004 Pronóstico de los próximos días](../../specs/004-daily-forecast/spec.md)
- **Fuentes**: [plan.md](../../specs/004-daily-forecast/plan.md) y
  [research.md](../../specs/004-daily-forecast/research.md) (R1–R14)
- **Relacionado**: [ADR 0001](./0001-arquitectura-inicial.md) (arquitectura inicial) y
  [ADR 0003](./0003-presentacion-de-la-condicion.md) (condición meteorológica y presentación)

## Contexto

La funcionalidad 004 añade, debajo del clima actual, el pronóstico de hoy y los 6 días siguientes
de la ciudad mostrada, buscada o identificada por ubicación (FR-001).

- De cada día hay que obtener la condición más significativa, la máxima y la mínima, la
  probabilidad máxima de precipitación, el viento máximo y su dirección dominante, el índice UV
  máximo y el amanecer y el atardecer, tal como los informa el proveedor (FR-002). Solo se
  permiten derivaciones de presentación: redondear el UV y obtener su nivel, el punto cardinal,
  la clasificación de la condición y "-" para un amanecer o atardecer que no ocurre (FR-002a).
- El proveedor es el mismo del clima actual, sin credenciales nuevas (FR-003). El contrato se
  amplía antes de implementar, con unidades y sin datos vacíos (FR-004). La condición usa las 8
  categorías de 003 (FR-005).
- Los días siguen el calendario de la ciudad, no el del dispositivo: "Hoy" es la fecha local de
  la ciudad al consultar (FR-006). Como excepción a FR-017 de 001, las fechas y el amanecer y el
  atardecer se expresan en hora local de la ciudad (FR-006a). La máxima y la mínima de hoy cubren
  el día completo (FR-007), y no hay datos por horas (FR-008).
- El clima actual y el pronóstico se obtienen y se muestran de forma independiente: el fallo o la
  demora de uno no afecta al otro (FR-019). El pronóstico tiene su propio error, "No se pudo
  cargar el pronóstico", con "Reintentar" (FR-020, FR-021), y puede mostrarse aunque falle el
  clima actual (FR-022).

## Decisión

1. **Endpoint y llamada propios** (research R1): `GET /api/v1/daily-forecast?latitude&longitude`
   en el backend y su ruta `/api/daily-forecast` en el proxy de Next.js. El backend hace una
   llamada a Open-Meteo `/v1/forecast` distinta de la del clima actual, con
   `daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset&timezone=auto&forecast_days=7`.
   Siempre con las coordenadas de la ciudad, nunca con la ubicación del usuario (FR-032).
2. **`timezone=auto`** (R2): el proveedor resuelve la zona de la ciudad, su horario de verano y
   las fechas locales. El contrato transporta `date` (`format: date`) y `sunrise`/`sunset` como
   `HH:mm` en hora local de la ciudad. Nadie convierte zonas horarias: el frontend los muestra
   tal cual.
3. **Regla del `00:00`** (R3): Open-Meteo no omite el amanecer ni el atardecer que no ocurren; los
   marca con una medianoche (`DT00:00` en la noche polar; `DT00:00` y `(D+1)T00:00` en el sol de
   medianoche). El dominio trata como ausente todo `sunrise` o `sunset` cuya hora local sea
   exactamente `00:00`, y el contrato lo omite. Una hora ilegible se trata igual que un `null`
   (dato ausente); una fecha de `time` ausente o ilegible invalida la respuesta (`502`), como
   decidió la revisión de la fase 2 (research R10).
4. **UV** (R4): el dominio redondea `uv_index_max` al entero más cercano con las mitades hacia
   arriba (`(int) Math.floor(uv + 0.5)`) y el contrato expone ese entero. El nivel de la OMS
   (bajo, moderado, alto, muy alto, extremo) lo calcula el frontend a partir del entero
   (`uvLevelOf`), junto a sus colores.
5. **Etiqueta UV con colores de la OMS y borde** (R5): relleno del color de la OMS del nivel,
   texto del nivel con contraste ≥ 4,5:1 y borde `--ink` del tema, que da ≥ 3:1 frente a cualquier
   superficie en ambos temas. Los colores viven en `frontend/src/lib/weather-presentation.ts`, la
   fuente única de colores de 003.
6. **Sección fuera de la escena, sobre el tema** (R6): una tarjeta "Próximos días" debajo de la
   escena de la condición, sobre `--background`/`--surface`. No hereda los degradados ni la
   atenuación de los datos desactualizados.
7. **Disclosure accesible** (R7): cada día es un `<button aria-expanded aria-controls>` de ancho
   completo (≥ 44 px) con el resumen; el detalle (viento, UV, amanecer y atardecer) se oculta con
   `hidden`. Cada fila se despliega de forma independiente, sin animación. Un día sin condición
   usa el icono neutro `NoConditionIcon` junto a "-".

### Colores de referencia de la OMS (verificado el 2026-12-04)

Se comprobaron contra la guía "Global Solar UV Index: A Practical Guide" (OMS, 2002) en el PDF
que publica la OMS (IRIS, handle `10665/42459`). **No coinciden** con los valores de partida del
plan (`#289500`, `#f7e400`, `#f85900`, `#d8001d`, `#6b49c8`). La guía define los colores por su
referencia Pantone (tabla 4) y los dibuja en un espacio `CalRGB` con `WhitePoint
[0.9505 1 1.089]` (D65), `Gamma [2.22221 2.22221 2.22221]` y la matriz de sRGB; los mismos cinco
aparecen en la escala graduada del anexo D. Con esos parámetros los componentes se leen como sRGB
codificado; la conversión exacta de la gamma pura difiere como mucho 5 unidades por canal y 1,0°
de matiz (research R5). Se adoptan esos valores, confirmados por el usuario, y se recalculó la
tabla de research R5:

| Nivel | Pantone | Referencia y relleno | Matiz OKLCH | Texto | Contraste texto/relleno |
|-------|---------|----------------------|-------------|-------|-------------------------|
| Bajo (0–2) | PMS 375 | `#53b732` | 139,2° | `#0f2433` | 6,20 |
| Moderado (3–5) | PMS 102 | `#f8f100` | 107,6° | `#0f2433` | 13,31 |
| Alto (6–7) | PMS 151 | `#efa000` | 73,8° | `#0f2433` | 7,34 |
| Muy alto (8–10) | PMS 032 | `#de0029` | 24,1° | `#ffffff` | 5,07 |
| Extremo (11+) | PMS 265 | `#c578a9` | 342,0° | `#0f2433` | 5,02 |

Ningún relleno necesita ajuste de luminosidad: el matiz coincide con la referencia (tolerancia
de FR-012b: ±10°). El violeta que publica la guía es un malva claro, por lo que su texto es
oscuro.

## Diagramas C4

El diagrama de contexto del [ADR 0002](./0002-geocodificacion-inversa-geonames.md) no cambia: no
hay sistemas externos nuevos. Open-Meteo pasa a usarse también para el pronóstico diario.

### Contenedores

```mermaid
C4Container
  title Chiflete — Contenedores: pronóstico diario (004)
  Person(user, "Usuario")
  System_Boundary(chiflete, "Chiflete") {
    Container(frontend, "Frontend", "Next.js 16, React 19", "Pantalla única; Route Handler /api/daily-forecast, en paralelo a /api/current-weather")
    Container(backend, "Backend", "Java 25, Spring Boot 4.1", "GET /api/v1/daily-forecast. Solo en la red interna")
  }
  System_Ext(openmeteo, "Open-Meteo", "Forecast API /v1/forecast")
  Rel(user, frontend, "GET /api/daily-forecast?latitude&longitude (coordenadas de la ciudad)", "HTTPS/JSON")
  Rel(frontend, backend, "GET /api/v1/daily-forecast, corte a 5 s", "HTTP/JSON")
  Rel(backend, openmeteo, "GET /v1/forecast?daily=…&timezone=auto&forecast_days=7, una llamada", "HTTPS/JSON")
```

### Componentes del backend

```mermaid
C4Component
  title Backend — Pronóstico diario (004)
  Container_Boundary(backend, "Backend") {
    Component(controller, "CitiesController", "adapter.in.web, Spring MVC", "Implementa getDailyForecast de WeatherApi (generada) y mapea al modelo del contrato; omite los vacíos")
    Component(inport, "GetDailyForecast", "application.port.in", "Puerto de entrada: el caso de uso del pronóstico diario")
    Component(service, "GetDailyForecastService", "application.service", "Valida coordenadas, registra DAILY_FORECAST con OperationLog; sin días = PROVIDER_UNAVAILABLE")
    Component(port, "DailyForecastProvider", "application.port.out", "Puerto de salida: daily(lat, lon) → List<DailyObservation>")
    Component(adapter, "OpenMeteoDailyForecastProvider", "adapter.out.openmeteo, RestClient", "Consulta daily con timezone=auto; null, índice inexistente u hora ilegible = dato ausente; fecha ilegible = PROVIDER_UNAVAILABLE")
    Component(domain, "DailyForecast / ForecastDay / WeatherCondition", "domain", "Hasta 7 días; UV redondeado; 00:00 = el sol no sale o no se pone; condición WMO en 8 categorías")
  }
  System_Ext(openmeteo, "Open-Meteo", "Forecast API")
  Rel(controller, inport, "Usa")
  Rel(service, inport, "Implementa")
  Rel(service, port, "daily(lat, lon)")
  Rel(adapter, port, "Implementa")
  Rel(service, domain, "DailyForecast.from(observaciones)")
  Rel(adapter, openmeteo, "HTTPS/JSON")
```

### Componentes del frontend

```mermaid
C4Component
  title Frontend — Pronóstico diario (004)
  Container_Boundary(frontend, "Frontend (Next.js)") {
    Component(page, "page.tsx", "React, cliente", "Estado del pronóstico independiente del clima (segundo useLatestRequest); Actualizar y Reintentar")
    Component(section, "DailyForecast", "React", "Sección Próximos días: cargando, error con Reintentar o lista")
    Component(row, "ForecastDayRow", "React", "Disclosure: resumen (día, icono, máx., mín., probabilidad) y detalle (viento, UV, amanecer y atardecer)")
    Component(icon, "ConditionIcon", "SVG en JSX", "Icono diurno de la condición (003), en currentColor")
    Component(noicon, "NoConditionIcon", "SVG en JSX", "Icono neutro (círculo discontinuo) para un día sin condición, en currentColor")
    Component(badge, "UvBadge", "React", "Número, nivel en texto y color de la OMS con borde")
    Component(presentation, "weather-presentation.ts", "TypeScript", "uvLevelOf y colores UV; fuente única de colores")
    Component(route, "/api/daily-forecast", "Route Handler", "Reenvía al backend con backend-client.ts")
  }
  Container(backend, "Backend", "Spring Boot", "GET /api/v1/daily-forecast")
  Rel(page, route, "fetch con las coordenadas de la ciudad")
  Rel(route, backend, "HTTP/JSON")
  Rel(page, section, "Pasa el estado del pronóstico")
  Rel(section, row, "Una por día")
  Rel(row, icon, "Monta")
  Rel(row, noicon, "Monta si no hay condición")
  Rel(row, badge, "Monta en el detalle")
  Rel(badge, presentation, "Nivel y colores")
  Rel(icon, presentation, "Tipos WeatherCondition y Daylight")
```

## Alternativas consideradas

| Alternativa | Por qué se descartó |
|-------------|---------------------|
| Ampliar `GET /api/v1/current-weather` con el bloque `daily` | Un fallo o una demora tumbaría a la vez el clima actual y el pronóstico (contradice FR-019 a FR-022), y cambiaría un endpoint que usan 001 a 003. Además, el clima actual pide `timezone=GMT` |
| `timeformat=unixtime` y el nombre IANA de la zona en el contrato | Obliga a convertir en el navegador con sus bases de zonas lo que el proveedor ya resolvió, y añade un campo (`timeZone`) que ningún requisito pide |
| Pedir `daylight_duration` para detectar noche polar o sol de medianoche | Un dato más que tampoco distingue los días de transición, en los que uno de los eventos sigue marcado con `00:00` |
| Enum `uvLevel` en el contrato | Redundante con el entero `uvIndex`; dos campos que tendrían que coincidir, sin beneficio para el usuario |
| Sección dentro de la escena de la condición | El contraste habría que verificarlo sobre 16 degradados, la presentación neutra, su versión atenuada y los fotogramas de las animaciones, y metería el pronóstico en la ficha de 001 |
| `<details>`/`<summary>` para las filas | Anuncio desigual entre lectores de pantalla, marcador distinto por navegador y más difícil plegar todas las filas al recargar |

## Consecuencias

- **Ambigüedad del `00:00`**: el proveedor usa la medianoche como marca de "no ocurre", así que
  un amanecer o atardecer real exactamente a las 00:00 no se puede distinguir de esa marca y se
  muestra como "-". Mirar el par amanecer/atardecer no lo resuelve y fallaría en los días de
  transición, en los que solo uno de los dos eventos ocurre (research R3).
- **Horas sin fecha**: el contrato usa `HH:mm` sin fecha. Un atardecer después de medianoche
  (p. ej. `D+1 T00:10`, cerca de los círculos polares) se muestra como "00:10" en el día D.
- **Dos peticiones por ciudad**: el navegador, el proxy y el backend hacen dos peticiones en
  paralelo por ciudad (clima actual y pronóstico), y el backend dos llamadas a Open-Meteo. Cada
  una conserva sus plazos (1 s + 3 s en el backend, 5 s en el frontend).
- **Contrato 1.3.0 compatible**: solo añade una operación y dos esquemas; los clientes de 1.2.0
  siguen funcionando.
- **Colores UV**: se usan los de la guía de la OMS sin ajustar. Si la guía se actualizara,
  cambiarían solo en `weather-presentation.ts`, y su prueba volvería a verificar matiz y
  contraste.
