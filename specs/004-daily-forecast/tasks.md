---

description: "Task list for feature 004-daily-forecast"
---

# Tasks: Pronóstico de los próximos días

**Input**: Design documents from `specs/004-daily-forecast/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/openapi.yaml](./contracts/openapi.yaml), [quickstart.md](./quickstart.md)

**Tests**: SE INCLUYEN. La constitución (Principio II, Test-First) obliga a escribir las pruebas antes que la implementación y a tener pruebas de contrato por endpoint. Cada tarea de prueba DEBE fallar antes de empezar la tarea de implementación correspondiente. Las pruebas no usan la red.

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Backend: `backend/src/main/java/ar/chiflete/weather/` (código) y `backend/src/test/java/ar/chiflete/weather/` (pruebas); fixtures en `backend/src/test/resources/openmeteo/`.
- Frontend: `frontend/src/` (código), `frontend/tests/unit/` (Vitest) y `frontend/tests/e2e/` (Playwright, 320 × 640).
- Contrato: `contract/openapi.yaml` es la fuente única. Los tipos se regeneran con `make generate`; nunca se escriben a mano.
- Textos visibles:
  - Todo texto visible al usuario, incluidos textos alternativos, `aria-label` y textos `sr-only`, va en `frontend/src/i18n/messages/es.json` (Principio VIII).
  - `t(key)` no interpola: los textos compuestos se arman concatenando claves.
- Next.js: antes de escribir código, consultar `frontend/node_modules/next/dist/docs/` (`frontend/AGENTS.md`).
- Puntos "Pendiente de verificar" de plan.md:
  - Cada uno se verifica en la tarea indicada.
  - Si falla, se aplica la alternativa de research.md.
  - El resultado se anota en la sección "Verificado durante la implementación" del README del componente.
- Pruebas existentes de 001, 002 y 003:
  - Solo cambia lo declarado en SC-008: "Actualizar" también refresca el pronóstico, el pronóstico puede verse cuando falla el clima actual y sus fallos muestran "No se pudo cargar el pronóstico".
  - Si una prueba existente falla por otro motivo, solo se pueden **acotar sus selectores** o ampliar el backend simulado, nunca cambiar lo que afirma.
- Zona horaria: el pronóstico no usa nunca la zona del dispositivo (FR-006a, research R2).
- Colores: todos en `frontend/src/lib/weather-presentation.ts` (research R5).

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Contrato 1.3.0, fixtures reales, ADR y referencia de colores de la OMS.

- [X] T001 Copiar `specs/004-daily-forecast/contracts/openapi.yaml` a `contract/openapi.yaml` y ejecutar `make generate`. Novedades de la versión 1.3.0:
  - `GET /api/v1/daily-forecast` (`operationId: getDailyForecast`, tag `weather`);
  - esquemas `DailyForecast` (`required: [measurementSystem, days]`, `days` con `minItems: 1` y `maxItems: 7`) y `ForecastDay` (`required: [date]`, `date` con `format: date`; el resto opcionales);
  - `sunrise`/`sunset` con `pattern: '^([01][0-9]|2[0-3]):[0-5][0-9]$'`.

  Verificar (plan, "Pendiente de verificar"):
  - En `backend/target/generated-sources`: el método `getDailyForecast(Double latitude, Double longitude)` en `WeatherApi`, y los modelos `DailyForecast` y `ForecastDay` con `date` de tipo `LocalDate`.
  - En `frontend/src/lib/api-types.ts`: `components["schemas"]["DailyForecast"]` con `days: ForecastDay[]` y los campos opcionales con `?`.
  - Como el generador usa `skipDefaultInterface: true` (`backend/pom.xml`), el método nuevo de `WeatherApi` es abstracto. Para que el backend siga compilando y las pruebas de la fase 2 puedan ejecutarse y fallar por el motivo correcto, añadir a `backend/src/main/java/ar/chiflete/weather/adapter/in/web/CitiesController.java` un `getDailyForecast` provisorio que solo lance `new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED)`. Se sustituye en T016.
  - `./mvnw compile` y `npx tsc --noEmit` DEBEN pasar, y `make test` sigue en verde.
- [X] T002 [P] Capturar las fixtures de Open-Meteo en `backend/src/test/resources/openmeteo/`. Es la única tarea con red y solo usa coordenadas de ciudades. Consulta base (research R1):

  `GET https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset&timezone=auto&forecast_days=7`

  Capturas reales:
  - `daily-cordoba.json` con (−31.4135, −64.18105).
  - `daily-tokyo.json` con (35.6895, 139.69171). Capturarla cuando en Argentina sea después de las 12:00, para que `daily.time[0]` sea el día siguiente al de Argentina. Anotar la hora de captura.
  - `daily-longyearbyen-polar-night.json` con (78.22, 15.65). Entre noviembre y enero; `sunrise` y `sunset` = `"DT00:00"`.
  - `daily-mcmurdo-midnight-sun.json` con (−77.85, 166.67). Entre noviembre y enero; `sunrise` = `"DT00:00"` y `sunset` = `"(D+1)T00:00"`.

  Derivadas de `daily-cordoba.json`:
  - `daily-partial.json`: `null` en `temperature_2m_min[1]`, `precipitation_probability_max[2]`, `wind_direction_10m_dominant[3]`, `weather_code[4]` y `sunrise[5]`; sin la clave `uv_index_max`; `precipitation_probability_max[0]` = 0 y `wind_speed_10m_max[0]` = 0.0.
  - `daily-empty.json`: todos los arrays vacíos.
  - `daily-uv-boundaries.json`: `uv_index_max` = `[2.49, 2.5, 5.5, 7.5, 10.5, 0, 11.2]`.

  Documentar petición, fecha, hora y qué cubre cada una en `backend/src/test/resources/openmeteo/README.md`, en una sección "Añadidas el AAAA-MM-DD para la funcionalidad 004". Indicar cuáles son derivadas. Comprobar si el proveedor usa `null` dentro de los arrays para los valores ausentes (plan, "Pendiente de verificar").
- [X] T003 [P] Crear `docs/adr/0004-pronostico-diario.md`:
  - **Contexto**: FR-001 a FR-008, FR-019 a FR-022 y FR-006a.
  - **Decisión**:
    - endpoint y llamada propios con `timezone=auto` (research R1, R2);
    - regla del `00:00` para el sol que no sale o no se pone (R3);
    - UV redondeado en el dominio y nivel en el frontend (R4);
    - etiqueta UV con colores de la OMS y borde (R5);
    - sección fuera de la escena, sobre el tema (R6);
    - disclosure accesible (R7).
  - **Alternativas**: ampliar `current-weather`, `timeformat=unixtime` + IANA, `daylight_duration`, enum `uvLevel` en el contrato, sección dentro de la escena, `<details>`.
  - **Consecuencias**:
    - el proveedor usa el `00:00` como marca de "no ocurre", así que un amanecer o atardecer real exactamente a las 00:00 no se puede distinguir y se muestra como "-"; mirar el par amanecer/atardecer no lo resuelve y fallaría en los días de transición (research R3);
    - el contrato usa `HH:mm` sin fecha: un atardecer después de medianoche (p. ej. `D+1 T00:10`, cerca de los círculos polares) se muestra como "00:10" en el día D;
    - dos peticiones por ciudad;
    - contrato 1.3.0 compatible.
  - **Diagramas C4 en Mermaid**:
    - contenedores: navegador → Next.js `/api/daily-forecast` → backend `/api/v1/daily-forecast` → Open-Meteo `/v1/forecast`;
    - componentes del backend: `CitiesController` → `GetDailyForecastService` → `DailyForecastProvider` ← `OpenMeteoDailyForecastProvider`, con el dominio `DailyForecast`/`ForecastDay`/`WeatherCondition`;
    - componentes del frontend: `page.tsx` → `DailyForecast` → `ForecastDayRow` → `ConditionIcon`, `NoConditionIcon`, `UvBadge` → `weather-presentation.ts`.

  Enlazarlo desde la lista de ADR posteriores de `docs/adr/0001-arquitectura-inicial.md`.
- [X] T004 [P] Verificar los colores de referencia contra el anexo D de la guía de la OMS "Global Solar UV Index: A Practical Guide" (2002) (plan, "Pendiente de verificar").
  - **Si coinciden** con la tabla de research R5 (`#289500`, `#f7e400`, `#f85900`, `#d8001d`, `#6b49c8`): anotarlo en el ADR 0004.
  - **Si difieren**: actualizar la tabla de `specs/004-daily-forecast/research.md` (R5) con los valores del anexo y recalcular el relleno, el texto, el matiz OKLCH y el contraste. Usar esos valores en T037.
  - **Si no se puede acceder al anexo**: usar los de R5 y dejar constancia en el ADR.

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: El endpoint completo del backend (dominio, adaptador, servicio, contrato, métricas y privacidad), la ruta del proxy, el backend simulado y el ayudante de matiz. Todas las historias consumen el mismo endpoint.

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T005 [P] Prueba `backend/src/test/java/ar/chiflete/weather/domain/ForecastDayTest.java` para `ForecastDay.from(DailyObservation)` (data-model.md):
  - **Condición**: `weatherCode` 3 → `Optional.of(CLOUDY)`; `null` y 4 → vacío (reutiliza `WeatherCondition.fromWmoCode`).
  - **UV**: "`(int) Math.floor(uvIndexMax + 0.5)`". 2.49 → 2, 2.5 → 3, 5.5 → 6, 7.5 → 8, 10.5 → 11, 0.0 → 0, `null` → vacío.
  - **Amanecer/atardecer**: `2026-12-04T06:04` → `LocalTime 06:04`. `2026-12-04T00:00` y `2026-12-05T00:00` → vacío (R3). `null` → vacío.
  - **Cero no es ausente**: `precipitationProbabilityPercent` 0 → `Optional.of(0)` y `windSpeedMaxKmh` 0.0 → `Optional.of(0.0)` (FR-015).
  - **Copia directa**: temperaturas, viento y dirección se copian sin cambios.
- [X] T006 [P] Prueba `backend/src/test/java/ar/chiflete/weather/domain/DailyForecastTest.java`:
  - `DailyForecast.from(lista)` conserva el orden;
  - se queda con los 7 primeros si llegan más;
  - `measurementSystem` = `METRIC`;
  - lanza `IllegalStateException` con una lista vacía.
- [X] T007 Crear en `backend/src/main/java/ar/chiflete/weather/domain/` los records `DailyObservation.java`, `ForecastDay.java` y `DailyForecast.java` con los campos y reglas de data-model.md (sin Spring ni Jackson), para que pasen T005 y T006.
- [X] T008 [P] Prueba `backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoDailyForecastProviderTest.java` con `MockRestServiceServer` y las fixtures de T002 (cargarlas con `Fixtures.java`, añadiendo sus nombres):
  - **URI esperada** (exacta): `/v1/forecast?latitude=-31.4135&longitude=-64.18105&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset&timezone=auto&forecast_days=7`.
  - **Córdoba**: 7 `DailyObservation` con las fechas y los valores de la fixture.
  - **Tokio**: `date` del primer día = `daily.time[0]` de la fixture.
  - **Noche polar y sol de medianoche**: `sunrise`/`sunset` crudos como `LocalDateTime`, incluido el `D+1 T00:00`.
  - **Parcial**: `null` en los índices de T002 y `uvIndexMax` `null` en todos los días.
  - **Vacía**: lista vacía.
  - **Sin `daily`** (`{}`): lista vacía.
- [X] T009 [P] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/ProviderFailuresTest.java` con los mismos casos que el clima actual (`400` con `error-400.json`, `500`, tiempo agotado de lectura, cuerpo ilegible) para `new OpenMeteoDailyForecastProvider(client).daily(999, 0)`. Debe dar `ProviderUnavailableException` o `ProviderTimeoutException`, sin mensaje ni causa.
- [X] T010 Crear el puerto y el adaptador para que pasen T008 y T009:
  - `backend/src/main/java/ar/chiflete/weather/application/port/out/DailyForecastProvider.java`: `List<DailyObservation> daily(double latitude, double longitude)`.
  - `backend/src/main/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoDailyForecastProvider.java`: llamada con `ProviderCalls.call`; registros internos de Jackson con `@JsonIgnoreProperties(ignoreUnknown = true)`; lectura por índice tolerante a arrays ausentes, cortos o con `null` (research R10); como mucho 7 días; `LocalDate`/`LocalDateTime` desde `iso8601`.
- [X] T011 [P] Prueba `backend/src/test/java/ar/chiflete/weather/application/service/GetDailyForecastServiceTest.java` (proveedor falso y `LogCapture`):
  - **Coordenadas fuera de rango** (91, 0) y (0, 181): `IllegalArgumentException` y ninguna llamada al proveedor.
  - **Éxito**: devuelve `DailyForecast` y registra una línea con `operation=DAILY_FORECAST`, `outcome=SUCCESS`, `latitude`, `longitude`, `days=7` y `durationMs`.
  - **Lista vacía**: `ProviderUnavailableException` y `outcome=PROVIDER_ERROR`.
  - **Tiempo agotado**: propaga `ProviderTimeoutException` y `outcome=TIMEOUT`.
- [X] T012 Crear el caso de uso para que pase T011, con el patrón de `GetCurrentWeatherService` (research R10, R12):
  - `backend/src/main/java/ar/chiflete/weather/application/port/in/GetDailyForecast.java`;
  - `backend/src/main/java/ar/chiflete/weather/application/service/GetDailyForecastService.java`. La lista vacía lanza `ProviderUnavailableException` DENTRO del `Supplier` de `operation.run(...)`, para que se registre como `PROVIDER_ERROR`.
- [X] T013 [P] Prueba `backend/src/test/java/ar/chiflete/weather/adapter/in/web/DailyForecastContractTest.java` (patrón de `CurrentWeatherContractTest`, validada contra `contract/openapi.yaml`):
  - **`200` completo con Córdoba**: 7 días; `date` como `"2026-12-04"`; `sunrise` como `"06:04"`.
  - **`200` parcial**: sin las claves ausentes; `precipitationProbability: 0` presente.
  - **`200` noche polar**: sin `sunrise` ni `sunset`.
  - **`400`**: con `latitude=91` y sin `longitude`.
  - **`502`** `{"code":"PROVIDER_UNAVAILABLE"}`: con proveedor caído y con `daily-empty.json`.
  - **`504`** `{"code":"PROVIDER_TIMEOUT"}`.
  - **Cuerpos de error**: no contienen nada más que `code`.

  Antes de T016 debe fallar por el motivo correcto: el método provisorio de T001 responde `501` en lugar de `200`.
- [X] T014 [P] Ampliar `backend/src/test/java/ar/chiflete/weather/observability/MetricsTest.java`:
  - servir `/v1/forecast` según la consulta: con `daily` → `daily-cordoba.json`; si no, la fixture actual;
  - hacer `GET /api/v1/daily-forecast?latitude=-31.4135&longitude=-64.18105`;
  - comprobar el temporizador `http.server.requests` con `uri=/api/v1/daily-forecast` y `status=200` (`count ≥ 1`, tiempo > 0);
  - comprobar un `http.client.requests` cuya `uri` es la plantilla de la consulta diaria;
  - ninguna etiqueta contiene `31.4` ni `64.1` (FR-035).
- [X] T015 [P] Crear `backend/src/test/java/ar/chiflete/weather/observability/ForecastPrivacyTest.java` (patrón de `LocationPrivacyTest`: `HttpServer` del JDK, `OutputCaptureExtension`). Peticiones:
  - un pronóstico con las coordenadas de Córdoba (`200`);
  - uno con el proveedor respondiendo `500` (`502`);
  - uno con `latitude=91` (`400`).

  Comprobaciones:
  - las respuestas de error son exactamente `{"code":…}`;
  - ni la salida capturada ni las etiquetas de métricas contienen las trazas de ubicación de usuario de `LocationPrivacyTest` (`31.43777`, `64.21999`, `31.44`, `64.22`), ni direcciones IP de `X-Forwarded-For` (FR-032, SC-011).
- [X] T016 Sustituir el `getDailyForecast` provisorio de T001 en `backend/src/main/java/ar/chiflete/weather/adapter/in/web/CitiesController.java` por la implementación real:
  - inyectar `GetDailyForecast`;
  - mapear al modelo generado: `LocalTime` → `"HH:mm"` con `DateTimeFormatter.ofPattern("HH:mm")`; vacíos → `null`; `WeatherCondition.fromValue(c.name())`.

  Registrar en `backend/src/main/java/ar/chiflete/weather/config/OpenMeteoConfig.java` los beans `DailyForecastProvider` (mismo `forecast-url` y builder clonado, plazos de `spring.http.clients.*`) y `GetDailyForecast`.

  Deben pasar T013, T014, T015 y `HexagonalArchitectureTest`, y `./mvnw verify` en verde. Verificar la serialización de `LocalDate` con Jackson 3 (plan, "Pendiente de verificar").
- [X] T017 [P] Prueba `frontend/tests/unit/api/daily-forecast-route.test.ts` (patrón de `current-weather-route.test.ts`):
  - `GET /api/daily-forecast?latitude=-31.4135&longitude=-64.18105` llama a `http://backend.internal:8080/api/v1/daily-forecast?latitude=-31.4135&longitude=-64.18105` y reenvía estado y cuerpo;
  - backend inaccesible → `502 {"code":"PROVIDER_UNAVAILABLE"}`; `AbortSignal` de tiempo agotado → `504 {"code":"PROVIDER_TIMEOUT"}`;
  - el log JSON tiene `operation: "DAILY_FORECAST"` y no contiene la query string.
- [X] T018 Añadir `"DAILY_FORECAST"` al tipo `Operation` de `frontend/src/lib/backend-client.ts` y crear `frontend/src/app/api/daily-forecast/route.ts` (tipado con `operations["getDailyForecast"]["parameters"]["query"]`, como `current-weather/route.ts`) para que pase T017.
- [X] T019 [P] Ampliar `frontend/tests/e2e/mock-backend.mts`:
  - **Ruta**: `/api/v1/daily-forecast`, con respuestas tipadas `satisfies DailyForecast`.
  - **Pronóstico por defecto** de 7 días para cualquier coordenada, con fechas fijas `2026-12-04` a `2026-12-10`, las 8 condiciones repartidas y valores de 1 decimal.
  - **Córdoba (3860259)**: 7 días con los valores de `daily-cordoba.json` (UV 9, `06:04`/`20:09`).
  - **Ciudad nueva "Tokio"** (`{ id: 1850147, name: "Tokio", province: "Tokio", country: "Japón", latitude: 35.6895, longitude: 139.69171 }`): primer día `2026-12-05`, amanecer `"06:35"`.
  - **Ciudad nueva "Longyearbyen"** (`{ id: 2729907, name: "Longyearbyen", province: "Svalbard", country: "Noruega", latitude: 78.22, longitude: 15.65 }`): sin `sunrise` ni `sunset`, `uvIndex: 0`.
  - **Ciudad nueva "Trelew"** (`{ id: 3833883, name: "Trelew", province: "Provincia del Chubut", country: "Argentina", latitude: -43.24895, longitude: -65.30505 }`): un día sin `temperatureMin`, sin `condition` ni `uvIndex`, y otro con `precipitationProbability: 0`.
  - **Límites UV**: un día con cada nivel (2, 3, 6, 8, 11) entre las ciudades.
  - **Ciudades de error** (para quickstart §2; no empiezan por "San" ni por "Cor"):
    - "Paraná" (`{ id: 3841956, name: "Paraná", province: "Provincia de Entre Ríos", country: "Argentina", latitude: -31.73197, longitude: -60.5238 }`): clima normal y `/api/v1/daily-forecast` → `502 PROVIDER_UNAVAILABLE`.
    - "Resistencia" (`{ id: 3839307, name: "Resistencia", province: "Provincia del Chaco", country: "Argentina", latitude: -27.46056, longitude: -58.98389 }`): `/api/v1/current-weather` → `502` y pronóstico normal.
    - "Formosa" (`{ id: 3433955, name: "Formosa", province: "Provincia de Formosa", country: "Argentina", latitude: -26.17753, longitude: -58.17814 }`): los dos → `502`.

  Las ciudades nuevas no empiezan por "San" ni por "Cor", para no alterar las cuentas de resultados de 001 (`load-more.spec.ts`, `search-and-weather.spec.ts`).
- [X] T020 [P] Añadir `oklchHue(hex: string): number` (grados 0–360, conversión sRGB → OKLab → OKLCH) a `frontend/tests/unit/lib/contrast.ts`, con pruebas en `frontend/tests/unit/lib/contrast.test.ts`: `#289500` ≈ 140,4°, `#f7e400` ≈ 103,4° y `#6b49c8` ≈ 290,6° (±0,2°). Es un ayudante solo de pruebas.

**Checkpoint**: `make test` en verde con el endpoint, la ruta y el simulador listos.

---

## Phase 3: User Story 1 - Ver cómo estará el tiempo los próximos días (Priority: P1) 🎯 MVP

**Goal**: Debajo del clima actual, una lista de 7 filas (hoy primero) con día, icono de la condición, máxima, mínima y probabilidad de precipitación, para una ciudad buscada o identificada por ubicación.

**Independent Test**: Con el backend simulado, elegir Córdoba muestra 7 filas en orden, empezando por "Hoy", con sus unidades. Con Tokio, "Hoy" es la fecha de Tokio aunque el navegador esté en otra zona.

### Tests for User Story 1 ⚠️

- [X] T021 [P] [US1] Pruebas de `forecastDayLabel(date, index)` en `frontend/tests/unit/lib/format.test.ts` (research R8):
  - índice 0 → `{ short: "Hoy", long: "Hoy" }`;
  - `("2026-12-09", 5)` → `{ short: "Mié 9", long: "Miércoles 9" }`;
  - `("2026-12-06", 2)` → domingo;
  - mismo resultado con `process.env.TZ` = `"Pacific/Kiritimati"` y `"Pacific/Pago_Pago"` (usar `vi.stubEnv` o calcular con `Date.UTC`): la zona del dispositivo no desplaza el día.
- [X] T022 [P] [US1] Ampliar `frontend/tests/unit/components/ConditionIcon.test.tsx` con `NoConditionIcon` (icono neutro de FR-014):
  - `role="img"` con `aria-label` "Condición no informada" (`conditionIcon.none` del catálogo);
  - `data-variant="none"`, `viewBox="0 0 24 24"`, `fill="none"`, `stroke="currentColor"`, `strokeWidth` 1,75 y extremos redondeados, como los iconos de 003;
  - su dibujo no reutiliza ninguno de los trazos de sol, luna, nube ni precipitación de `ConditionIcon` (comparar los atributos `d`/`cx` de sus elementos con los de las 16 variantes);
  - contraste: se dibuja en `currentColor`, que en la sección es `--ink` sobre `--surface`; añadir a `frontend/tests/unit/lib/weather-presentation.test.ts` la comprobación `contrastRatio(ink, surface)` ≥ 3 (icono informativo) en ambos temas, si no existe ya.
- [X] T023 [P] [US1] Prueba `frontend/tests/unit/components/DailyForecast.test.tsx` para el estado cargado (datos en `frontend/tests/unit/components/fixtures.ts`, tipados con `DailyForecast`):
  - **Encabezado**: "Próximos días" con un `id` que nombra la sección (`aria-labelledby`).
  - **Lista**: `listitem` en orden, el primero "Hoy".
  - **Cada fila**:
    - icono `role="img"` con el `aria-label` de `conditionIcon.<COND>.day`;
    - nombre de la condición en texto accesible;
    - máxima y mínima con `formatNumber` y "°C" (p. ej. "24,8 °C" y "14,8 °C") con sus etiquetas accesibles "Máxima"/"Mínima";
    - probabilidad "0 %".
  - **Datos ausentes**: "-" en lugar de cada dato ausente. Sin condición, la fila muestra el icono neutro (`NoConditionIcon`, `aria-label` "Condición no informada") y "-" como nombre de la condición (FR-014). "0 %" se muestra como 0.
  - **Carga**: `role="status"` con "Cargando pronóstico…" y sin filas.
- [X] T024 [P] [US1] Crear `frontend/tests/unit/app/page.test.tsx` (Testing Library, `fetch` simulado que responde según la URL, `locate` de `@/lib/geolocation` simulado con `vi.mock`):
  - **Elegir una ciudad**: lanza `/api/current-weather` y `/api/daily-forecast` con las mismas coordenadas de la ciudad, sin esperar a que termine la primera.
  - **Se muestran por separado** (FR-019): con `/api/current-weather` retenida (promesa sin resolver), las filas del pronóstico aparecen y la ficha sigue en "Cargando…"; al revés, con `/api/daily-forecast` retenida, los datos del clima aparecen y la sección sigue en "Cargando pronóstico…".
  - **"Actualizar"**: vuelve a pedir los dos (FR-018).
  - **Otra ciudad durante la carga**: no se ve nunca el pronóstico de la anterior (FR-017).
  - **Por ubicación**: `locate` devuelve (−31.43777, −64.21999) y `nearest-city` la ciudad Córdoba. La URL del pronóstico lleva las coordenadas de la ciudad y ninguna petición fuera de `/api/nearest-city` contiene `31.43777`, `64.21999`, `31.44` ni `64.22` (FR-032, SC-011).
  - **Detección que falla** con una ciudad en pantalla (`denied`): desaparecen la sección del pronóstico y la ficha (FR-017a, SC-012).
- [X] T025 [P] [US1] Crear `frontend/tests/e2e/forecast.spec.ts` (bloque US1, backend simulado, 320 × 640, `expectMobileFriendly` en cada estado):
  - **Córdoba**: la sección "Próximos días" aparece debajo de la ficha con 7 filas; la primera "Hoy", luego "Sáb 5" … con máxima, mínima y "%".
  - **Por ubicación** (`context.setGeolocation` con la ubicación del simulador que da Córdoba): misma presentación.
  - **Tokio con `test.use({ timezoneId: "America/Argentina/Buenos_Aires" })`** y otra vez con `"Pacific/Honolulu"`: en los dos, "Hoy" corresponde a `2026-12-05` (la siguiente fila es "Dom 6") (SC-010).
  - **Cambio de ciudad**: no queda ninguna fila de la ciudad anterior.
  - **"Actualizar"**: con `/api/daily-forecast` retenida por `page.route` hasta liberarla, la sección muestra "Cargando pronóstico…" y ninguna fila; al liberarla vuelven las 7 filas (FR-018a).

### Implementation for User Story 1

- [X] T026 [US1] Añadir a `frontend/src/i18n/messages/es.json`:
  - `forecast.title` "Próximos días", `forecast.today` "Hoy", `forecast.loading` "Cargando pronóstico…";
  - `forecast.max` "Máxima", `forecast.min` "Mínima", `forecast.precipitationProbability` "Probabilidad de precipitación", `forecast.condition` "Condición";
  - `weekday.short.0` "Dom" … `weekday.short.6` "Sáb";
  - `weekday.long.0` "Domingo" … `weekday.long.6` "Sábado".

  Implementar `forecastDayLabel` en `frontend/src/lib/format.ts` para que pase T021.
- [X] T027 [US1] Añadir `conditionIcon.none` "Condición no informada" a `frontend/src/i18n/messages/es.json` y exportar `NoConditionIcon({ className })` desde `frontend/src/components/ConditionIcon.tsx`: mismo `<svg>` que `ConditionIcon` (retícula 24 × 24, trazo 1,75, `currentColor`, `role="img"`, `focusable="false"`) con un dibujo que no sugiere ningún tiempo: un círculo discontinuo (`<circle cx="12" cy="12" r="8" stroke-dasharray="2.5 3" />`). Debe pasar T022.
- [X] T028 [US1] Crear `frontend/src/components/ForecastDayRow.tsx` con el resumen del día:
  - nombre del día: corto con `aria-hidden` y largo en `sr-only`;
  - `ConditionIcon` con `daylight="day"`, o `NoConditionIcon` (T027) si no hay condición; el nombre de la condición en `sr-only` (`t("weather.missing")` si no hay condición);
  - máxima y mínima con `formatNumber` + `unit.celsius`, con etiquetas `sr-only`;
  - probabilidad con `unit.percent`.

  Maquetación en una línea `flex` que puede pasar a dos (`flex-wrap`), con `tabular-nums` y los tokens del tema de 003.
- [X] T029 [US1] Crear `frontend/src/components/DailyForecast.tsx` para que pase T023:
  - `<section aria-labelledby>` con `h2` `forecast.title`;
  - tarjeta `bg-(--surface)` con borde `--border` y el radio y espaciado de `CityResultList`;
  - estado `loading` con `LoadingIcon` y `role="status"`;
  - estado `loaded` con `<ul>` de `ForecastDayRow`.
  - Props: `state: { status: "loading" } | { status: "loaded"; forecast: DailyForecast; generation: number } | { status: "error" }` (el error se pinta en US3; aquí basta con no pintar filas).
- [X] T030 [US1] Integrar en `frontend/src/app/page.tsx` (research R9, data-model.md "ForecastState") para que pasen T024 y T025:
  - **Estado**: `ForecastState` con una segunda instancia de `useLatestRequest`.
  - **Carga**: `loadForecast(city)` llamado junto a `loadWeather` en `selectCity`, en la identificación por ubicación y en "Actualizar".
  - **Error de la detección**: `cancel()` + `idle` también para el pronóstico (FR-017a).
  - **Visibilidad**: `<DailyForecast>` va después del `div` de `WeatherScene`, dentro de `<main>`, y solo si `state.status !== "idle"`.
- [X] T031 [US1] Ejecutar todas las E2E de 001, 002 y 003. Donde fallen porque la lista o la región del pronóstico coinciden con sus selectores, acotar el selector sin cambiar lo que se afirma (SC-008):
  - `page.getByRole("list")` → la lista de resultados con un ancestro o nombre que la distinga;
  - `getByRole("region")` sin nombre → `getByRole("region", { name: … })` o un selector de la ficha.

  Revisar al menos `search-and-weather.spec.ts:18`, `errors.spec.ts`, `location.spec.ts`, `location-errors.spec.ts`, `accessibility.spec.ts`, `keyboard.spec.ts`, `condition.spec.ts`, `load-more.spec.ts`, `long-names.spec.ts`, `visual-language.spec.ts` y `assets.spec.ts`. Anotar en el mensaje del commit qué selectores se acotaron.
- [X] T032 [US1] Ampliar `frontend/tests/e2e/location.spec.ts`:
  - **Ciudad por ubicación**: con `page.on("request")`, registrar las peticiones a `/api/*` distintas de `/api/nearest-city`. Para cada una, parsear `latitude` y `longitude` de su URL con `URL.searchParams` y comprobar que, si existen, son exactamente `-31.4135` y `-64.18105` (los de la ciudad del simulador) y nunca los de `setGeolocation` ni su redondeo a 2 decimales (`-31.42`/`-64.18`). Comparar valores numéricos, no subcadenas: `-64.18` es prefijo de `-64.18105`. Comprobar también que el cuerpo de esas peticiones está vacío (FR-032).
  - **Permiso denegado con Córdoba en pantalla**: la sección "Próximos días" desaparece con la ficha (FR-017a).

**Checkpoint**: US1 funcional e independiente. `make test` en verde y quickstart §2, pasos 1, 4, 6, 7 y 8.

---

## Phase 4: User Story 2 - Ver el detalle de un día (Priority: P2)

**Goal**: Al tocar una fila se despliegan el viento máximo con su dirección, el UV (número, nivel y etiqueta de color de la OMS) y el amanecer/atardecer en hora local de la ciudad. Al tocarla otra vez se pliega.

**Independent Test**: Con un pronóstico en pantalla, cada fila se despliega y se pliega con toque y con teclado, anuncia `aria-expanded`, y el detalle muestra km/h, punto cardinal, "9 Muy alto" con su etiqueta y "06:04", "20:09" con "hora local de la ciudad".

### Tests for User Story 2 ⚠️

- [X] T033 [P] [US2] Ampliar `frontend/tests/unit/lib/weather-presentation.test.ts` con el bloque "índice UV" (research R4, R5):
  - **Niveles**: `uvLevelOf` en 0, 2 → `LOW`; 3, 5 → `MODERATE`; 6, 7 → `HIGH`; 8, 10 → `VERY_HIGH`; 11, 15 → `EXTREME`.
  - **Cobertura de tipos**: `uvReferenceColors` y `uvBadgeColors` cubren los 5 niveles.
  - **Matiz**: `|oklchHue(fill) − oklchHue(referencia)|` ≤ 10° (diferencia circular) para cada nivel (FR-012b).
  - **Texto**: `contrastRatio(text, fill)` ≥ 4,5 para cada nivel.
  - **Borde**: `contrastRatio(themeTokens[tema].ink, themeTokens[tema].background)` ≥ 3 y `contrastRatio(themeTokens[tema].ink, themeTokens[tema].surface)` ≥ 3, para `light` y `dark` (superficies de research R6).
- [X] T034 [P] [US2] Prueba `frontend/tests/unit/components/UvBadge.test.tsx`:
  - `uvIndex` 9 muestra "9" y "Muy alto";
  - el relleno y el color del texto son los de `uvBadgeColors.VERY_HIGH` (estilo en línea o variables CSS);
  - el borde usa `var(--ink)`;
  - el texto accesible incluye "Índice UV", el número y el nivel;
  - `uvIndex` ausente → "-" sin etiqueta ni color.
- [X] T035 [P] [US2] Prueba `frontend/tests/unit/components/ForecastDayRow.test.tsx` (research R7):
  - **Disclosure**: la fila es un `button` con `aria-expanded="false"` y `aria-controls` apuntando al detalle (`hidden`).
  - **Desplegar**: clic → `aria-expanded="true"`; el detalle muestra:
    - "Viento máximo" con "18 km/h" y "NE" (con `toCardinal`);
    - `UvBadge`;
    - "Amanecer" "06:04" y "Atardecer" "20:09", cada uno con "hora local de la ciudad".
  - **Plegar**: otro clic → plegado.
  - **Teclado**: Enter y Espacio alternan el estado.
  - **Ausentes**: sin `sunrise`/`sunset` → "-"; sin `windDirection` → "-"; sin `condition` → `NoConditionIcon` y "-" en el resumen (FR-014).
  - **Tamaño**: la fila mide ≥ 44 px de alto (clase `min-h-11` o equivalente).
- [X] T036 [P] [US2] Añadir el bloque US2 a `frontend/tests/e2e/forecast.spec.ts`:
  - **Córdoba**: desplegar "Hoy" muestra viento, UV con la etiqueta y su nivel, y amanecer/atardecer con "hora local de la ciudad".
  - **Varias abiertas**: desplegar una segunda fila no pliega la primera.
  - **Teclado**: Tab hasta una fila, Enter despliega y Enter pliega, con foco visible.
  - **Longyearbyen**: amanecer y atardecer "-", "0" "Bajo".
  - **Tokio** con `timezoneId: "Pacific/Honolulu"`: amanecer "06:35".
  - **Tras "Actualizar"**: todas las filas vuelven plegadas (FR-018a).
  - **`page.emulateMedia({ reducedMotion: "reduce" })`**: el detalle aparece sin animación ni transición (computed `transition-duration` 0 s, FR-029).
  - **320 px**: `expectMobileFriendly` con varias filas desplegadas.

### Implementation for User Story 2

- [X] T037 [US2] Añadir a `frontend/src/lib/weather-presentation.ts` (para que pase T033):
  - `UvLevel`, `uvLevelOf`;
  - `uvReferenceColors` (valores de research R5, o de T004 si cambiaron);
  - `uvBadgeColors` (research R5, recalculada en T004): LOW `{ fill: "#53b732", text: "#0f2433" }`, MODERATE `{ fill: "#f8f100", text: "#0f2433" }`, HIGH `{ fill: "#efa000", text: "#0f2433" }`, VERY_HIGH `{ fill: "#de0029", text: "#ffffff" }`, EXTREME `{ fill: "#c578a9", text: "#0f2433" }`.

  Si T004 cambió las referencias, usar la tabla recalculada.
- [X] T038 [US2] Añadir a `frontend/src/i18n/messages/es.json`:
  - `forecast.windMax` "Viento máximo", `forecast.windDirection` "Dirección dominante del viento";
  - `forecast.uv` "Índice UV";
  - `forecast.sunrise` "Amanecer", `forecast.sunset` "Atardecer", `forecast.localTime` "hora local de la ciudad";
  - `uvLevel.LOW` "Bajo", `uvLevel.MODERATE` "Moderado", `uvLevel.HIGH` "Alto", `uvLevel.VERY_HIGH` "Muy alto", `uvLevel.EXTREME` "Extremo".

  Crear `frontend/src/components/UvBadge.tsx`: etiqueta en línea con `background-color`/`color` de `uvBadgeColors`, `border` de 1,5 px `var(--ink)`, radio de 003 y texto "número + nivel". Debe pasar T034.
- [X] T039 [US2] Convertir el resumen de `frontend/src/components/ForecastDayRow.tsx` en un disclosure (research R7) para que pasen T035 y T036:
  - `<button type="button" aria-expanded aria-controls>` de ancho completo y `min-h-11`;
  - detalle con `hidden` cuando está plegado y lista de pares etiqueta/valor (viento + cardinal, `UvBadge`, amanecer y atardecer + `forecast.localTime`);
  - estado local con `useState(false)`;
  - sin transición de altura.

  En `frontend/src/components/DailyForecast.tsx`, dar a la `<ul>` la `key={generation}` para que un pronóstico nuevo se monte plegado (FR-018a).

**Checkpoint**: US1 y US2 funcionan; quickstart §2, pasos 2, 3, 5, 9, 10 y 11.

---

## Phase 5: User Story 3 - El pronóstico falla sin perder el clima actual (Priority: P3)

**Goal**: Si falla el pronóstico, el clima actual sigue completo y la sección muestra "No se pudo cargar el pronóstico" con "Reintentar". Si falla el clima actual, se ve "Error interno" en la ficha y el pronóstico debajo.

**Independent Test**: Con fallos simulados por `page.route`, se comprueban las cuatro combinaciones (solo el pronóstico, solo el clima, ambos y tiempo agotado) y que "Reintentar" recupera el pronóstico sin volver a pedir el clima.

### Tests for User Story 3 ⚠️

- [X] T040 [P] [US3] Ampliar `frontend/tests/unit/components/DailyForecast.test.tsx`:
  - el estado `error` muestra "No se pudo cargar el pronóstico" (`role="alert"` o el patrón de `ErrorMessage`) y un botón "Reintentar" (≥ 44 × 44 px);
  - al pulsarlo se llama a `onRetry`;
  - no hay filas ni el texto "Error interno".
- [X] T041 [P] [US3] Ampliar `frontend/tests/unit/app/page.test.tsx`:
  - **Solo falla el pronóstico** (`502`): ficha con datos y sección con error.
  - **"Reintentar"**: hace UNA petición a `/api/daily-forecast` y NINGUNA a `/api/current-weather` (FR-021); durante la petición se ve "Cargando pronóstico…" en lugar del error (FR-018a).
  - **Solo falla el clima**: "Error interno" en la ficha y lista del pronóstico (FR-022).
  - **Fallan ambos**: los dos mensajes; "Actualizar" vuelve a pedir los dos.
  - **Reintento que vuelve a fallar**: carga y de nuevo error con "Reintentar".
- [X] T042 [P] [US3] Crear `frontend/tests/e2e/forecast-errors.spec.ts` (`page.route("**/api/daily-forecast**")` y `"**/api/current-weather**"`, como en `errors.spec.ts`; `expectMobileFriendly` en cada estado):
  - **Pronóstico `502`**: ficha de Córdoba completa ("20,8 °C"), sección con "No se pudo cargar el pronóstico" y "Reintentar"; tras desactivar el fallo, "Reintentar" muestra 7 filas y la ficha no se vuelve a pedir (contar peticiones).
  - **Pronóstico `504`**: el mismo comportamiento que con `502` (US3, escenario 4).
  - **Clima `502`**: "Error interno" en la región "Córdoba" (la región no contiene "°C") y 7 filas en "Próximos días".
  - **Ambos `502`**: los dos mensajes; "Actualizar" con el fallo desactivado recupera los dos.

### Implementation for User Story 3

- [X] T043 [US3] Añadir `forecast.error` "No se pudo cargar el pronóstico" y `forecast.retry` "Reintentar" a `frontend/src/i18n/messages/es.json`. Implementar el estado `error` en `frontend/src/components/DailyForecast.tsx`:
  - icono de error de `frontend/src/components/icons`, el mismo estilo de error de 003 (`--error`) y un botón con el estilo de "Actualizar";
  - nueva prop `onRetry: () => void`.

  Debe pasar T040.
- [X] T044 [US3] En `frontend/src/app/page.tsx`, pasar `onRetry={() => loadForecast(city)}` sin tocar el estado del clima, para que pasen T041 y T042.

**Checkpoint**: las tres historias funcionan de forma independiente.

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: Accesibilidad auditada, documentación y validación final.

- [X] T045 [P] Ampliar `frontend/tests/e2e/accessibility.spec.ts` (axe A/AA, tema claro y oscuro con `colorScheme`) con estos estados del pronóstico: cargando, cargado plegado, varias filas desplegadas (con las 5 etiquetas UV, usando las ciudades del simulador de T019) y error. Cero infracciones (SC-006). Comprobar que axe no marca la etiqueta UV (plan, "Pendiente de verificar").
- [X] T046 [P] Ampliar `frontend/tests/e2e/keyboard.spec.ts`: el orden de tabulación recorre búsqueda → ficha ("Actualizar") → filas del pronóstico → "Reintentar" (con error) → atribución, con foco visible en cada fila (FR-027).
- [X] T047 [P] Actualizar `backend/README.md`:
  - endpoint `/api/v1/daily-forecast`, `timezone=auto`, regla del `00:00`, redondeo del UV;
  - log `DAILY_FORECAST` y métricas;
  - sección "Verificado durante la implementación" con el resultado de los puntos de T001, T002 y T016.
- [X] T048 [P] Actualizar `frontend/README.md`:
  - sección del pronóstico: estado independiente, disclosure, etiqueta UV y origen de los colores, hora local de la ciudad;
  - nuevas pruebas;
  - "Verificado durante la implementación" con el resultado de T031, T039 y T045.
  - **Deuda técnica** (revisión de la fase 2): `/api/current-weather` y `/api/daily-forecast` envían `0` al backend cuando falta `latitude` o `longitude` (`Number(null)`), en lugar de responder `400`. Anotarla en el README como deuda compartida de las dos rutas; no se cambia en 004.
- [ ] T049 Ejecutar `make test` completo sin red y recorrer quickstart §1 y §2. Revisar que se cumplen los quality gates del plan (tabla "Constitution Check") y marcar en `specs/004-daily-forecast/plan.md` cualquier desviación.
- [ ] T050 Medir SC-001 según quickstart §4 y realizar la prueba con usuarios de SC-003 (quickstart §3). Registrar los resultados, sin datos personales, en `specs/004-daily-forecast/checklists/validation.md`.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: sin dependencias. T001 primero (los tipos generados los necesitan el backend y el frontend). T002, T003 y T004 en paralelo con T001.
- **Foundational (Phase 2)**: depende de Setup. Las pruebas del adaptador necesitan las fixtures de T002; T016 necesita T001; T019 necesita T001 por los tipos. Bloquea todas las historias.
- **User Story 1 (Phase 3)**: depende de Foundational. Es el MVP.
- **User Story 2 (Phase 4)**: depende de Foundational y de T028–T029 de US1, porque convierte la fila en disclosure. T037 (colores UV) puede empezar al terminar Foundational.
- **User Story 3 (Phase 5)**: depende de Foundational y de T029–T030 de US1 (sección y estado en la página). Es independiente de US2.
- **Polish (Phase 6)**: depende de las historias que se entreguen.

### Within Each User Story

- Las pruebas se escriben primero y DEBEN fallar (Principio II).
- Backend (Foundational): T001 deja un `getDailyForecast` provisorio (`501`) para que el backend compile y cada prueba falle por el motivo correcto (no por un error de compilación). Orden: dominio (T005–T007) → adaptador (T008–T010) → servicio (T011–T012) → contrato, métricas y privacidad (T013–T015, que fallan con `501`) → controlador real y configuración (T016). `make test` sigue en verde fuera de las pruebas nuevas en rojo.
- Frontend: catálogo y `lib/` → componentes → página → E2E.
- Cada tarea de implementación indica qué prueba debe pasar.

### Parallel Opportunities

- **Setup:** T002, T003 y T004 en paralelo con T001.
- **Foundational:**
  - pruebas T005, T006, T008, T009, T011, T013, T014, T015 y T017 en paralelo (archivos distintos);
  - T019 y T020 en paralelo con todo el backend.
- **US1:** T021–T025 en paralelo; luego T026 → T027 (en secuencia: las dos editan `es.json`) → T028 → T029 → T030 → T031/T032.
- **US2:** T033–T036 en paralelo; T037 y T038 en paralelo; luego T039.
- **US3:** T040–T042 en paralelo; luego T043 → T044.
- **Polish:** T045–T048 en paralelo.
- **Entre historias:** US2 y US3 pueden avanzar en paralelo una vez terminada US1, porque tocan archivos distintos salvo `DailyForecast.tsx` (T039 solo añade `key`, T043 el estado de error) y `es.json`.
- **`frontend/src/i18n/messages/es.json`:** las tareas que lo editan (T026, T027, T038 y T043) NO se ejecutan en paralelo entre sí, aunque sean de historias distintas.

---

## Parallel Example: Foundational (backend)

```bash
# Pruebas en paralelo (deben fallar):
Task: "ForecastDayTest en backend/src/test/java/ar/chiflete/weather/domain/ForecastDayTest.java"
Task: "DailyForecastTest en backend/src/test/java/ar/chiflete/weather/domain/DailyForecastTest.java"
Task: "OpenMeteoDailyForecastProviderTest en backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoDailyForecastProviderTest.java"
Task: "GetDailyForecastServiceTest en backend/src/test/java/ar/chiflete/weather/application/service/GetDailyForecastServiceTest.java"
Task: "DailyForecastContractTest en backend/src/test/java/ar/chiflete/weather/adapter/in/web/DailyForecastContractTest.java"
Task: "ForecastPrivacyTest en backend/src/test/java/ar/chiflete/weather/observability/ForecastPrivacyTest.java"
Task: "daily-forecast-route.test.ts en frontend/tests/unit/api/daily-forecast-route.test.ts"
```

## Parallel Example: User Story 1

```bash
Task: "forecastDayLabel en frontend/tests/unit/lib/format.test.ts"
Task: "DailyForecast.test.tsx en frontend/tests/unit/components/DailyForecast.test.tsx"
Task: "page.test.tsx en frontend/tests/unit/app/page.test.tsx"
Task: "forecast.spec.ts en frontend/tests/e2e/forecast.spec.ts"
```

## Parallel Example: User Story 2

```bash
Task: "Bloque UV en frontend/tests/unit/lib/weather-presentation.test.ts"
Task: "UvBadge.test.tsx en frontend/tests/unit/components/UvBadge.test.tsx"
Task: "ForecastDayRow.test.tsx en frontend/tests/unit/components/ForecastDayRow.test.tsx"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1: Setup (contrato 1.3.0, fixtures, ADR, colores de la OMS).
2. Phase 2: Foundational (endpoint completo, ruta, simulador).
3. Phase 3: User Story 1.
4. **STOP and VALIDATE**: `make test` y quickstart §2, pasos 1, 4, 6, 7 y 8.
5. Demo local con `make up`.

### Incremental Delivery

1. Setup + Foundational → endpoint y proxy listos.
2. US1 → lista de 7 días (MVP).
3. US2 → detalle desplegable con viento, UV y sol.
4. US3 → errores independientes con "Reintentar".
5. Polish → accesibilidad auditada, documentación y validación.

---

## Notes

- [P] tasks = different files, no dependencies.
- [Story] label maps task to specific user story for traceability.
- Verify tests fail before implementing.
- Commit after each phase citing the feature and phase or story, p. ej. `feat: daily forecast list (004, US1)`.
- Stop at any checkpoint to validate story independently.
- No escribir tipos de contrato a mano. No usar la red en las pruebas. No añadir dependencias (plan, Principio VI).
