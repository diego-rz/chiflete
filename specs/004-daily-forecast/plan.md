# Implementation Plan: Pronóstico de los próximos días

**Branch**: `004-daily-forecast` | **Date**: 2026-12-04 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/004-daily-forecast/spec.md`

## Summary

Un endpoint nuevo, `GET /api/v1/daily-forecast` (contrato 1.3.0), devuelve hoy y los 6 días
siguientes para las coordenadas de la ciudad. El backend hace una llamada propia a Open-Meteo
`/v1/forecast`, distinta de la del clima actual, con `daily=…&timezone=auto&forecast_days=7`.
El proveedor ya entrega las fechas y el amanecer/atardecer en hora local de la ciudad. El dominio:

- clasifica el código WMO diario con el `WeatherCondition` de 003;
- redondea el UV;
- trata el `00:00` del proveedor como "el sol no sale o no se pone".

El frontend lo pide en paralelo al clima actual, con su propio estado, para que los errores sean
independientes. Lo muestra en una tarjeta "Próximos días" debajo de la escena de 003, sobre el
fondo del tema. Cada fila es un botón de disclosure: al desplegarlo aparecen el viento, la etiqueta
UV (colores de la OMS con borde) y el amanecer/atardecer.

No hay dependencias, capas ni contenedores nuevos. Detalle en [research.md](./research.md).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 5.9.x en modo `strict` (frontend). Sin
cambios.

**Primary Dependencies**: las de 001 a 003. **Sin dependencias nuevas** (ni de ejecución ni de
pruebas). Se reutilizan `ConditionIcon`, `weather-presentation.ts`, `useLatestRequest`,
`backend-client.ts`, `OperationLog`, `ProviderCalls` y `WeatherCondition`.

**Storage**: N/A. Nada se guarda en el navegador ni en el servidor (FR-033).

**Testing**: JUnit, MockMvc, `MockRestServiceServer`, el validador OpenAPI y fixtures reales en el
backend; Vitest, Testing Library, Playwright y axe en el frontend. Sin red (Principio II).

**Target Platform**: la de 001: navegadores modernos, móvil primero; Docker para el despliegue.

**Project Type**: aplicación web (frontend + backend).

**Performance Goals**:
- Pronóstico completo en ≤ 3 s (p95) desde que se elige la ciudad (SC-001), en paralelo al
  clima actual.
- Una llamada al proveedor por petición, con los plazos existentes: 1 s + 3 s en el backend y
  5 s en el frontend (R11).

**Constraints**:
- Días y horas en el calendario de la ciudad. Nunca se usa la zona del dispositivo para el
  pronóstico (FR-006, FR-006a, R2).
- Etiqueta UV:
  - matiz OKLCH a ±10° de la referencia de la OMS;
  - texto ≥ 4,5:1 frente al relleno;
  - borde ≥ 3:1 frente a `--background` y `--surface` en ambos temas (FR-012b, R5, R6).
- 320 px sin scroll horizontal y objetivos táctiles ≥ 44 × 44 px (FR-027, FR-028).
- El comportamiento de 001, 002 y 003 solo cambia en las excepciones declaradas de SC-008.

**Scale/Scope**: 1 endpoint nuevo, 2 esquemas, 1 puerto de entrada, 1 de salida, 1 adaptador,
3 componentes nuevos y 1 icono neutro; 7 días por consulta.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| # | Principio / gate | Cómo lo cumple el plan | Pre | Post |
|---|------------------|-------------------------|-----|------|
| I | Contrato primero | `GET /api/v1/daily-forecast`, `DailyForecast` y `ForecastDay` se añaden primero a `contract/openapi.yaml` (1.3.0, compatible), copiado de [contracts/openapi.yaml](./contracts/openapi.yaml). Interfaz Spring y tipos TS regenerados; el backend simulado usa `satisfies DailyForecast`. Cada magnitud lleva su unidad (`x-unit`), incluido el UV adimensional (`'1'`). | ✅ | ✅ |
| II | Test-first | El primer paso deja un `getDailyForecast` provisorio (`501`) para que el backend compile tras regenerar las interfaces y cada prueba falle por el motivo correcto. Cada tarea de implementación va precedida de su prueba, que debe fallar: dominio, adaptador con fixtures reales, servicio, contrato, métricas, privacidad, ruta, presentación y contraste, formato, componentes, página, E2E y axe. Sin red. Comando único: `make test`. | ✅ | ✅ |
| III | Documentación | ADR 0004 (pronóstico diario: endpoint propio, `timezone=auto`, regla del `00:00`, nivel UV en el frontend, sección fuera de la escena) con diagramas C4 de contenedores y componentes en Mermaid, enlazado desde el 0001. Se actualizan `backend/README.md`, `frontend/README.md`, el README de fixtures de Open-Meteo y OpenAPI. | ✅ | ✅ |
| IV | Privacidad | El pronóstico se pide con las coordenadas de la ciudad, nunca con la ubicación del usuario (FR-032). Errores solo `{"code"}`. Nada se guarda (FR-033). Ningún recurso de terceros (FR-031). Verificado por `ForecastPrivacyTest`, `page.test.tsx` y `location.spec.ts` (R13). | ✅ | ✅ |
| V | Observabilidad | `OperationLog` `DAILY_FORECAST` con resultado, duración, coordenadas de la ciudad y número de días. Temporizador propio en `http.server.requests` (`uri=/api/v1/daily-forecast`) y `http.client.requests`. El proxy registra `DAILY_FORECAST`. Exclusión de datos sensibles probada (`MetricsTest`, `ForecastPrivacyTest`). | ✅ | ✅ |
| VI | Simplicidad | Sin dependencias, capas ni contenedores nuevos. Lo nuevo se justifica en la tabla siguiente. | ✅ | ✅ |
| VII | Mobile-first | Filas diseñadas a 320 px (resumen en una línea que se ajusta; detalle en lista de pares). Fila completa como botón ≥ 44 px. `expectMobileFriendly` en cada estado de las E2E nuevas. | ✅ | ✅ |
| VIII | i18n | Todos los textos nuevos en `es.json`: títulos, "Hoy", días de la semana, niveles UV, "hora local de la ciudad", error y "Reintentar". `no-literals.test.ts` cubre los componentes nuevos. Los días de la semana no salen de `Intl` (R8). | ✅ | ✅ |
| IX | Sistema de medida | °C, %, km/h y grados, como en 001; UV adimensional. Sin conversiones: las unidades por defecto del proveedor ya son métricas. `measurementSystem: METRIC` en la respuesta. | ✅ | ✅ |

**Justificación de lo nuevo (Principio VI)**:

| Elemento | Problema que resuelve | Por qué no basta lo más simple |
|----------|-----------------------|--------------------------------|
| Endpoint `GET /api/v1/daily-forecast` y ruta `/api/daily-forecast` | Clima actual y pronóstico con fallos y demoras independientes (FR-019 a FR-022) | Ampliar `current-weather` acoplaría los errores y cambiaría un endpoint que usan 001 a 003 (R1) |
| Puerto `DailyForecastProvider` + adaptador `OpenMeteoDailyForecastProvider` | La arquitectura hexagonal exige un puerto para cada llamada al exterior | Ampliar `WeatherProvider` mezclaría dos consultas con formatos de hora distintos y obligaría a cambiar sus dobles de prueba (R10) |
| Puerto `GetDailyForecast` + `GetDailyForecastService` | Validación, registro (`OperationLog`) y la regla "sin días = fallo" fuera del controlador | Es el mismo patrón que los tres casos de uso existentes; meterlo en el controlador rompería `HexagonalArchitectureTest` |
| `DailyObservation`, `ForecastDay` y `DailyForecast` en el dominio | Reglas de UV, `00:00` y ausentes probadas sin Spring | Hacerlo en el adaptador mezclaría el JSON del proveedor con las reglas del spec (como `WeatherObservation`/`CurrentWeather` en 001) |
| `NoConditionIcon` en `ConditionIcon.tsx` | Icono neutro para un día sin condición (FR-014, decisión del usuario) | 003 no tiene variante neutra de icono; un "-" solo no cumple FR-014. Comparte el `<svg>` y el trazo de `ConditionIcon`, sin un componente genérico nuevo |
| Componentes `DailyForecast`, `ForecastDayRow` y `UvBadge` | Sección con sus estados, fila desplegable y etiqueta con colores verificados | Un único componente sería difícil de probar por partes; no hay abstracciones genéricas |
| `uvLevelOf` y colores UV en `weather-presentation.ts` | Una fuente única de colores, como pide 003, y su prueba de contraste y matiz (FR-012b) | Colores en CSS no se pueden recorrer en Vitest; un enum en el contrato duplicaría el entero (R4) |
| Segunda instancia de `useLatestRequest` en `page.tsx` | Peticiones independientes, respuestas fuera de orden descartadas | Ya existe; no hace falta ninguna librería de datos (R9) |

## Decisiones abiertas

Ninguna. Dos decisiones de diseño propuestas en el plan, confirmadas por el usuario el
2026-12-04:

1. **Sección fuera de la escena** (R6): una tarjeta debajo de la escena, sobre el fondo del tema,
   en lugar de dentro del degradado de la condición. Simplifica el contraste y no toca las
   afirmaciones de 001/003 sobre la ficha.
2. **Formato de los días**: "Hoy" y luego "Mié 9" (completo para lectores de pantalla, R8); el
   amanecer y el atardecer en 24 h (`06:04`), como los entrega el proveedor.

## Project Structure

### Documentation (this feature)

```text
specs/004-daily-forecast/
├── plan.md              # Este archivo
├── research.md          # Fase 0
├── data-model.md        # Fase 1
├── quickstart.md        # Fase 1
├── contracts/
│   └── openapi.yaml     # Fase 1 (se copia a contract/openapi.yaml al implementar)
├── checklists/
│   └── requirements.md
└── tasks.md             # Fase 2 (/speckit-tasks)
```

### Source Code (repository root)

Solo archivos nuevos (➕) o modificados (✏️):

```text
contract/
└── openapi.yaml                                     ✏️ 1.3.0: /api/v1/daily-forecast, DailyForecast, ForecastDay

backend/
├── README.md                                        ✏️ pronóstico diario, verificado durante la implementación
└── src/
    ├── main/java/ar/chiflete/weather/
    │   ├── domain/
    │   │   ├── DailyObservation.java                ➕
    │   │   ├── ForecastDay.java                     ➕ reglas de UV, 00:00 y ausentes
    │   │   └── DailyForecast.java                   ➕
    │   ├── application/
    │   │   ├── port/in/GetDailyForecast.java        ➕
    │   │   ├── port/out/DailyForecastProvider.java  ➕
    │   │   └── service/GetDailyForecastService.java ➕ OperationLog DAILY_FORECAST
    │   ├── adapter/in/web/CitiesController.java     ✏️ getDailyForecast
    │   ├── adapter/out/openmeteo/
    │   │   └── OpenMeteoDailyForecastProvider.java  ➕ daily=…&timezone=auto&forecast_days=7
    │   └── config/OpenMeteoConfig.java              ✏️ beans nuevos
    └── test/
        ├── java/ar/chiflete/weather/
        │   ├── domain/                              ➕ ForecastDayTest, DailyForecastTest
        │   ├── application/service/                 ➕ GetDailyForecastServiceTest
        │   ├── adapter/in/web/                      ➕ DailyForecastContractTest
        │   ├── adapter/out/openmeteo/               ➕ OpenMeteoDailyForecastProviderTest; ✏️ Fixtures, ProviderFailuresTest
        │   └── observability/                       ➕ ForecastPrivacyTest; ✏️ MetricsTest
        └── resources/openmeteo/
            ├── daily-cordoba.json                   ➕ captura real
            ├── daily-tokyo.json                     ➕ captura real (fecha adelantada)
            ├── daily-longyearbyen-polar-night.json  ➕ captura real
            ├── daily-mcmurdo-midnight-sun.json      ➕ captura real
            ├── daily-partial.json                   ➕ derivada
            ├── daily-empty.json                     ➕ derivada
            ├── daily-uv-boundaries.json             ➕ derivada
            └── README.md                            ✏️

frontend/
├── README.md                                        ✏️ pronóstico, etiqueta UV, verificado durante la implementación
└── src/
    ├── app/
    │   ├── api/daily-forecast/route.ts              ➕ proxy → /api/v1/daily-forecast
    │   └── page.tsx                                 ✏️ ForecastState, carga en paralelo, FR-017a
    ├── components/
    │   ├── ConditionIcon.tsx                        ✏️ NoConditionIcon (icono neutro, FR-014)
    │   ├── DailyForecast.tsx                        ➕ sección: cargando, error + Reintentar, lista
    │   ├── ForecastDayRow.tsx                       ➕ disclosure con resumen y detalle
    │   └── UvBadge.tsx                              ➕ número + nivel + color con borde
    ├── lib/
    │   ├── backend-client.ts                        ✏️ Operation "DAILY_FORECAST"
    │   ├── format.ts                                ✏️ forecastDayLabel
    │   └── weather-presentation.ts                  ✏️ UvLevel, uvLevelOf, colores UV
    └── i18n/messages/es.json                        ✏️ forecast.*, uvLevel.*, weekday.*
    tests/
    ├── unit/
    │   ├── api/daily-forecast-route.test.ts         ➕
    │   ├── app/page.test.tsx                        ➕ paralelismo, reintento, privacidad, FR-017a
    │   ├── components/                              ➕ DailyForecast, ForecastDayRow, UvBadge; ✏️ ConditionIcon, fixtures.ts
    │   └── lib/                                     ✏️ weather-presentation.test.ts, format.test.ts, contrast.ts (+ matiz OKLCH)
    └── e2e/
        ├── forecast.spec.ts                         ➕ US1, US2, zona horaria, 320 px
        ├── forecast-errors.spec.ts                  ➕ US3
        ├── accessibility.spec.ts                    ✏️ estados del pronóstico × temas
        ├── location.spec.ts                         ✏️ pronóstico por ubicación y privacidad
        ├── mock-backend.mts                         ✏️ /api/v1/daily-forecast; Tokio, Longyearbyen, Trelew; Paraná, Resistencia y Formosa (errores)
        └── *.spec.ts de 001/002/003                 ✏️ solo selectores acotados, si hace falta (SC-008)

docs/adr/
├── 0001-arquitectura-inicial.md                     ✏️ enlace al 0004
└── 0004-pronostico-diario.md                        ➕ contexto, decisión, alternativas, consecuencias y C4
```

**Structure Decision**: se mantiene la estructura de 001 a 003: dos componentes y el contrato en
`contract/`. En el backend, una porción vertical nueva por capas (dominio, puertos, servicio,
adaptador), igual que la del clima actual, cubierta por `HexagonalArchitectureTest` sin cambios.
En el frontend se añaden una ruta, tres componentes y funciones en módulos de `lib/` existentes.
Los nombres son orientativos y se fijan en `/speckit-tasks`.

## Diseño por capas (resumen)

- **Flujo**:
  1. Al elegir o ubicar una ciudad, `page.tsx` lanza `GET /api/current-weather` (sin cambios) y
     `GET /api/daily-forecast?latitude&longitude` (coordenadas de la ciudad).
  2. `callBackend("DAILY_FORECAST", …)` lo reenvía con un tope de 5 s.
  3. `CitiesController.getDailyForecast` → `GetDailyForecastService` → `OperationLog` →
     `OpenMeteoDailyForecastProvider` (1 llamada) → `DailyForecast.from` → modelo generado →
     JSON sin vacíos.
  4. `DailyForecast.tsx` pinta la lista y `ForecastDayRow` resuelve icono, etiquetas y
     `UvBadge`.
- **Independencia**: dos estados y dos `useLatestRequest`. "Reintentar" solo toca el pronóstico.
  La sección se pinta solo si hay ficha (FR-017a).
- **Errores**: `400`/`502`/`504` del contrato. "Sin días" = `502`. El frontend muestra
  `forecast.error` y `forecast.retry`; nunca "Error interno" para el pronóstico (FR-020).
- **Hora local**: el proveedor resuelve las fechas, la zona horaria y el horario de verano; el
  frontend no convierte nada (R2).
- **Presentación**: tarjeta sobre `--surface`, iconos en `currentColor`, etiqueta UV con colores
  de `weather-presentation.ts` y borde `var(--ink)`. Sin animación al desplegar (FR-029).

## Pendiente de verificar durante la implementación

| Punto | Dónde |
|-------|-------|
| Valores exactos de los colores en el anexo D de la guía de la OMS (2002). Si difieren de R5, recalcular la tabla y la prueba | R5, tarea de Setup |
| Tipos que genera openapi-generator 7.26.0 para `format: date` (`LocalDate`) y su serialización con Jackson 3 (`"2026-12-04"`, no un array ni un número) | R1, modelo `ForecastDay` |
| Que `openapi-typescript` genera `days: ForecastDay[]` y los opcionales con `?` | Tipos TS |
| Que Open-Meteo devuelve `null` (no omite el array) cuando falta un valor diario, para la fixture derivada `daily-partial.json` | R10, R14 |
| Que axe no marca como infracción la etiqueta UV (texto sobre relleno de color con borde) | R5, `accessibility.spec.ts` |
| Que el resumen de la fila cabe a 320 px con temperaturas de 1 decimal (`-10,2 °C`) sin scroll horizontal; si no, pasa a dos líneas | R7, `forecast.spec.ts` |

## Desviaciones durante la implementación (T049)

Revisión de los quality gates de la tabla "Constitution Check" al terminar las fases 1 a 6
(2026-12-07). Todos se mantienen; se registran estas desviaciones del plan, ninguna de las cuales
cambia lo que se entrega:

| Gate | Desviación | Motivo |
|------|------------|--------|
| II | El `getDailyForecast` provisorio respondía `500`, no `501` | El manejador genérico `@ExceptionHandler(Exception.class)` de `ApiExceptionHandler` captura la `ResponseStatusException`. Las pruebas de la fase 2 fallaron igualmente por el motivo correcto (método sin implementar) |
| II | Los 400 de `DailyForecastContractTest` no se validan contra el contrato | El validador también valida la petición, deliberadamente inválida, y falla antes de mirar la respuesta; se dejó un comentario en la prueba |
| II | En `ForecastDayRow.test.tsx`, Enter y Espacio no se prueban en jsdom | `@testing-library/user-event` no está instalado (Principio VI) y jsdom no activa un botón con el teclado. La unitaria comprueba que la fila es un `<button>` nativo; el teclado real lo prueba `forecast.spec.ts` |
| II | Las E2E nuevas no se pudieron ver fallar en el navegador antes de implementar | El build de Playwright compila con `tsc` y falla mientras las unitarias importan módulos que aún no existen. En la fase 5 se comprobó con una mutación (`onRetry` vacío → fallan las 3 pruebas de "Reintentar") |
| II | `DailyForecastContractTest` usa el servicio y el adaptador reales con `MockRestServiceServer` en lugar de simular el caso de uso | Así la prueba de contrato cubre también la traducción de la respuesta real del proveedor (fase 2) |
| II | Se añadió `@MockitoBean GetDailyForecast` a las otras tres pruebas de contrato | Sus contextos de `@WebMvcTest` cargan `CitiesController`, que ahora necesita el puerto (fase 2) |
| II | `Fixtures.java` no se modificó, aunque T008 pedía añadir nombres | `Fixtures.read(nombre)` ya lee cualquier fixture por su nombre; no hicieron falta constantes nuevas (fase 2) |
| II | El pronóstico por defecto del simulador cubre 7 condiciones, no 8 (la tormenta está en Córdoba) | T019 pedía 8 condiciones en un pronóstico de 7 días, que no es posible (fase 2) |
| II | No se añadió la prueba de contraste `ink`/`surface` ≥ 3 de T022 | `weather-presentation.test.ts` ya exige ≥ 4,5 para esos tokens en ambos temas (fase 3) |
| — | Un amanecer o atardecer ilegible se trata como ausente, no como fallo (`502`) | Decisión de la revisión de la fase 2; documentado en research R10 y data-model |
| VII | El término "Índice UV" del detalle lleva `aria-hidden` | `UvBadge` ya lo anuncia en `sr-only` (T034); así no se lee dos veces. axe no lo marca (T045) |
| SC-008 | `keyboard.spec.ts` se amplió en lugar de solo acotar selectores | Las 7 filas y "Reintentar" entran legítimamente en el orden del tabulador (FR-027): el recorrido pasa de 11 a 18 Tab y la atribución de `slice(9, 11)` a `slice(16, 18)` |

Los puntos de "Pendiente de verificar" quedaron resueltos (resultados en `backend/README.md`,
`frontend/README.md`, el README de fixtures de Open-Meteo y research R5): colores de la OMS
distintos de los de partida (confirmados por el usuario), `LocalDate` → `"2026-12-04"`, tipos TS
con `?`, `null` dentro de los arrays, axe sin infracciones con la etiqueta UV, y `-10,2 °C` a
320 px sin scroll horizontal (Longyearbyen en `forecast.spec.ts`).

Pendiente del usuario: recorrer a mano la quickstart §2 con `make up` y los proveedores reales,
y las mediciones de T050.

## Complexity Tracking

No hay violaciones de la constitución que justificar.
