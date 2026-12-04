---

description: "Task list for feature 003-weather-visual-ui"
---

# Tasks: Interfaz visual que refleja el tiempo

**Input**: Design documents from `specs/003-weather-visual-ui/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/openapi.yaml](./contracts/openapi.yaml), [quickstart.md](./quickstart.md)

**Tests**: SE INCLUYEN. La constitución (Principio II, Test-First) obliga a escribir las pruebas antes que la implementación y a tener pruebas de contrato por endpoint. Cada tarea de prueba DEBE fallar antes de empezar la tarea de implementación correspondiente. Las pruebas no usan la red.

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Backend: `backend/src/main/java/ar/chiflete/weather/` (código) y `backend/src/test/java/ar/chiflete/weather/` (pruebas); fixtures en `backend/src/test/resources/openmeteo/`
- Frontend: `frontend/src/` (código), `frontend/tests/unit/` (Vitest) y `frontend/tests/e2e/` (Playwright, 320 × 640)
- Contrato: `contract/openapi.yaml` (fuente única). Los tipos se regeneran con `make generate`; nunca se escriben a mano
- Todo texto visible al usuario, incluidos textos alternativos y `aria-label`, va en `frontend/src/i18n/messages/es.json` (Principio VIII). `t(key)` no interpola. Los SVG no llevan `<title>` ni `<text>` con texto
- Antes de escribir código de Next.js, consultar `frontend/node_modules/next/dist/docs/` (`frontend/AGENTS.md`)
- Todo punto "Pendiente de verificar" de plan.md se verifica en la tarea indicada. Si falla, se aplica la alternativa de research.md y se anota en la sección "Verificado durante la implementación" del README del componente
- El comportamiento de 001 y 002 no cambia (FR-017). Si una prueba existente falla, solo se pueden cambiar sus **selectores**, nunca lo que verifica (SC-007)
- Paleta y reglas visuales: research R6 (tabla de colores), R9 (atenuación), R13 (composición y tokens de tema)

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Contrato 1.2.0, fixtures reales, ADR, fuente y dependencia de pruebas.

- [X] T001 Copiar `specs/003-weather-visual-ui/contracts/openapi.yaml` a `contract/openapi.yaml` (versión 1.2.0: esquema `WeatherCondition` con `enum: [CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, THUNDERSTORM]` y propiedades opcionales `condition` e `isDay: boolean` en `CurrentWeather`) y ejecutar `make generate`. Verificar en `backend/target/generated-sources` el nombre y paquete del enum generado (`ar.chiflete.weather.adapter.in.web.model.WeatherCondition`) y los setters `setCondition`/`setIsDay` del modelo `CurrentWeather` (plan, "Pendiente de verificar"). Verificar también que `frontend/src/lib/api-types.ts` tiene `components["schemas"]["WeatherCondition"]` y `condition?`/`isDay?` en `CurrentWeather`. `./mvnw compile` y `npx tsc --noEmit` deben pasar
- [X] T002 [P] Capturar respuestas reales de Open-Meteo como fixtures. Es la única tarea con red y solo usa coordenadas de ciudades. Guardarlas en `backend/src/test/resources/openmeteo/`:
  - `forecast-cordoba-condition.json`: `GET https://api.open-meteo.com/v1/forecast?latitude=-31.4135&longitude=-64.18105&current=temperature_2m,precipitation,wind_speed_10m,wind_direction_10m,relative_humidity_2m,pressure_msl,visibility,weather_code,is_day&timeformat=unixtime&timezone=GMT`;
  - `forecast-tokyo-night.json`: misma consulta con `latitude=35.6895&longitude=139.69171`, capturada cuando allí sea de noche (`"is_day":0`; si no lo es, elegir una ciudad donde sí lo sea y anotarla);
  - `forecast-unknown-code.json`, derivada de `forecast-cordoba-condition.json`, con `"weather_code":4` y `"is_day":2`.

  Documentar petición, fecha y valores de `weather_code`/`is_day` de cada una en `backend/src/test/resources/openmeteo/README.md` (sección "Añadidas el AAAA-MM-DD para la funcionalidad 003")
- [X] T003 [P] Crear `docs/adr/0003-presentacion-de-la-condicion.md`:
  - **Contexto:** FR-001 a FR-005, FR-027 y FR-028.
  - **Decisión:** clasificación WMO → 8 categorías en el dominio y enum en el contrato (research R2, R3); SVG propios animados con CSS (R4, R5); fuente local con `next/font/local` (R8); paleta en TS como fuente única y probada (R6).
  - **Alternativas:** código WMO crudo en el contrato, Meteocons/Weather Icons, Lottie, imágenes rasterizadas, `next/font/google`, Motion.
  - **Consecuencias:** sin peticiones a terceros, el build no necesita red, contraste verificado por prueba, contrato 1.2.0 compatible.
  - **Diagrama C4 de componentes del frontend en Mermaid:** `page.tsx` → `WeatherScene` → `weather-presentation.ts`, `ConditionIcon`, `illustrations/*`, con `CurrentWeatherCard` dentro de la escena. Añadir también la línea que va del adaptador `OpenMeteoWeatherProvider` al dominio `WeatherCondition`.

  Enlazarlo desde `docs/adr/0001-arquitectura-inicial.md` (lista de ADR posteriores), igual que el 0002
- [X] T004 [P] Añadir la fuente Bricolage Grotesque (research R8):
  1. En el scratchpad, `npm pack @fontsource-variable/bricolage-grotesque@5.3.0` y extraer el paquete.
  2. Copiar `files/bricolage-grotesque-latin-wght-normal.woff2` y `files/bricolage-grotesque-latin-ext-wght-normal.woff2` a `frontend/src/app/fonts/`.
  3. Copiar el texto de la licencia SIL OFL 1.1 del paquete a `frontend/src/app/fonts/OFL.txt`.
  4. Comprobar que los dos archivos suman ≤ 64 KB.

  NO añadir el paquete a `package.json`
- [X] T005 [P] Añadir `@axe-core/playwright` 4.14.x como devDependency en `frontend/package.json` con `npm install --save-dev @axe-core/playwright@4.14` (research R10). Debe actualizarse `frontend/package-lock.json`. Ninguna dependencia de ejecución nueva

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Ayudante de contraste, temas claro/oscuro, fuente aplicada, regla de movimiento reducido y backend simulado con condiciones. Bloquea todas las historias.

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [X] T006 [P] Prueba `frontend/tests/unit/lib/contrast.test.ts` para el ayudante de pruebas `frontend/tests/unit/lib/contrast.ts`:
  - `contrastRatio("#000000", "#ffffff")` = 21 (±0,01);
  - `contrastRatio("#777777", "#ffffff")` ≈ 4,48;
  - `contrastRatio("#0f2433", "#7891a8")` ≈ 4,85;
  - es simétrica;
  - acepta `#rrggbb` en mayúsculas y minúsculas y lanza un error ante otro formato.
- [X] T007 Implementar `frontend/tests/unit/lib/contrast.ts` (luminancia relativa WCAG 2.2 con umbral 0,03928 y `contrastRatio(a, b)`, ≈ 15 líneas, solo pruebas) para que pase T006
- [X] T008 Prueba `frontend/tests/unit/lib/weather-presentation.test.ts`, bloque "temas neutrales":
  - `neutralThemes.light` = `{ skyFrom: "#e6ecf0", skyTo: "#e6ecf0", ground: "#e6ecf0", ink: "#0f2433" }`;
  - `neutralThemes.dark` = `{ skyFrom: "#121c26", skyTo: "#121c26", ground: "#121c26", ink: "#e3eaef" }`;
  - contraste `ink` contra cada color ≥ 4,5;
  - los valores de tinta, fondo, superficie, acento, aviso, error y foco de ambos temas coinciden con las variables de `frontend/src/app/globals.css` (leer el archivo con `node:fs` y comparar cada `--nombre: #valor` dentro de `:root` y de `@media (prefers-color-scheme: dark)`);
  - contraste ≥ 4,5 del texto normal contra superficie y fondo, y ≥ 3 del acento y del foco contra superficie y fondo, en ambos temas (research R7, R13);
  - `globals.css` contiene la regla `@media (prefers-reduced-motion: reduce)` que anula `animation` y `transition` en `*, *::before, *::after` (FR-023) y declara `font-family: var(--font-sans)` en `body`.
- [X] T009 Crear `frontend/src/lib/weather-presentation.ts` con:
  - el tipo `ScenePalette = { skyFrom: string; skyTo: string; ground: string; ink: string }`;
  - `neutralThemes: Record<"light" | "dark", ScenePalette>`;
  - `themeTokens: Record<"light" | "dark", { background, surface, ink, muted, border, accent, warning, error, focus }>`. Valores iniciales de research R13: tinta `#0f2433`, bruma `#e6ecf0`, noche `#121c26`, acento `#1f6fb2` / `#7ab8ec`, aviso `#8a5a00` / `#f0c36a`, error `#a3221b` / `#ff9b8f`. Superficie, `muted`, borde y foco se eligen para que pase el contraste.

  Reescribir `frontend/src/app/globals.css` con:
  - esas variables en `:root` y en `@media (prefers-color-scheme: dark)`;
  - su exposición con `@theme inline` (`--color-background`, `--color-surface`, `--color-ink`, `--color-muted`, `--color-border`, `--color-accent`, `--color-warning`, `--color-error`, `--color-focus`);
  - la regla global `@media (prefers-reduced-motion: reduce) { *, *::before, *::after { animation: none !important; transition: none !important; } }` (FR-023, research R5).

  Debe pasar T008
- [X] T010 [P] Prueba E2E `frontend/tests/e2e/assets.spec.ts`:
  - la familia tipográfica calculada de `document.body` no empieza por `system-ui` y `document.fonts` tiene una fuente cargada (`status === "loaded"`) servida desde `/_next/static/media/*.woff2` del mismo origen (research R8);
  - registrar todas las peticiones de la página (`page.on("request")`) desde que se abre hasta que se muestra el clima de Mendoza y exigir que todas vayan al origen de la aplicación (FR-028);
  - usa Mendoza del backend simulado (T012) y debe fallar antes de T011.
- [X] T011 Aplicar la fuente en `frontend/src/app/layout.tsx` con `localFont` de `next/font/local`:
  - archivos de T004, `display: "swap"`, `variable: "--font-sans"` y respaldo `system-ui`;
  - en `globals.css`, `font-family: var(--font-sans)` en `body` y `--font-sans` en `@theme inline`;
  - comprobar en `frontend/node_modules/next/dist/docs/01-app/03-api-reference/02-components/font.md` cómo declarar dos archivos con distinto `unicode-range` (`declarations` o dos instancias) y anotar el resultado (plan, "Pendiente de verificar");
  - `npm run build` debe terminar sin acceso a red.

  Debe pasar T010.
- [X] T012 [P] Ampliar el backend simulado `frontend/tests/e2e/mock-backend.mts`:
  - Añadir `condition`/`isDay` a las entradas existentes de `weatherByCityId`:
    - Córdoba 3860259: `condition: "CLEAR", isDay: false`;
    - Rosario 3838583: `condition: "RAIN", isDay: false`;
    - Ushuaia 3833367: **sin** `condition` ni `isDay` (caso "condición no informada");
    - Vostok 6255152: `condition: "SNOW", isDay: true` (sigue con `stale: true`).
  - Añadir a `cities` y a `weatherByCityId` estas ciudades. Ninguna empieza por "San" ni "Cor", para no alterar las búsquedas de 001:

    | Ciudad | id | Datos de clima |
    |--------|----|----------------|
    | Mendoza (Provincia de Mendoza, Argentina) | 3844421 | `CLEAR`, `isDay: true` |
    | Salta (Provincia de Salta, Argentina) | 3838233 | `PARTLY_CLOUDY`, **sin** `isDay` |
    | Neuquén (Provincia del Neuquén, Argentina) | 3843123 | `CLOUDY`, `isDay: true` |
    | Lima (Lima, Perú) | 3936456 | `FOG`, `isDay: true` |
    | La Plata (Provincia de Buenos Aires, Argentina) | 3432043 | `DRIZZLE`, `isDay: true` |
    | Posadas (Provincia de Misiones, Argentina) | 3429886 | `THUNDERSTORM`, `isDay: false` |

    Cada una con temperatura y demás datos completos, `satisfies CurrentWeather`.
  - `tsc` debe pasar. Las E2E existentes de 001 y 002 deben seguir pasando.

**Checkpoint**: temas, fuente, regla de movimiento reducido y simulador listos. Las historias pueden empezar.

---

## Phase 3: User Story 1 - Entender el tiempo de un vistazo (Priority: P1) 🎯 MVP

**Goal**: el backend informa `condition` e `isDay`, y la ficha del clima se convierte en una escena con icono, nombre de la condición, "De día"/"De noche", degradado e ilustración animada. Usa la presentación neutral cuando no hay condición, mientras carga o con error, y se atenúa si los datos están desactualizados.

**Independent Test**: con el backend simulado, buscar Mendoza (despejado de día), Córdoba (despejado de noche), Salta (sin `isDay` → día), Ushuaia (sin condición → neutral y "-") y Vostok (desactualizado → atenuado). En cada caso se comprueban `data-condition`, `data-daylight`, `data-stale`, el nombre visible, el `aria-label` del icono y las variables CSS de la paleta. Al cambiar de ciudad, la carga muestra la escena neutral.

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T013 [P] [US1] Prueba de dominio `backend/src/test/java/ar/chiflete/weather/domain/WeatherConditionTest.java`. Parametrizar `WeatherCondition.fromWmoCode` con la tabla de data-model.md:
  - `CLEAR` "0, 1"; `PARTLY_CLOUDY` "2"; `CLOUDY` "3"; `FOG` "45, 48";
  - `DRIZZLE` "51, 53, 55, 56, 57"; `RAIN` "61, 63, 65, 66, 67, 80, 81, 82";
  - `SNOW` "71, 73, 75, 77, 85, 86"; `THUNDERSTORM` "95, 96, 99";
  - `null`, -1, 4, 44, 50, 100 → `Optional.empty()` (FR-004).
- [X] T014 [P] [US1] Ampliar `backend/src/test/java/ar/chiflete/weather/domain/CurrentWeatherTest.java`:
  - `weatherCode` 61 → `condition` `Optional.of(RAIN)`; `weatherCode` 4 o `null` → `Optional.empty()`;
  - `isDay` 1 → `Optional.of(true)`, 0 → `Optional.of(false)`, 2 o `null` → `Optional.empty()`;
  - `condition` e `isDay` son independientes (código desconocido con `isDay` 1 → sin condición y `isDay` true);
  - el resto de campos y `stale` no cambian.
- [X] T015 [P] [US1] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoWeatherProviderTest.java`:
  - `EXPECTED_URL` debe pedir `current=…,visibility,weather_code,is_day`;
  - con `forecast-cordoba-condition.json` la observación trae el `weatherCode` y el `isDay` capturados;
  - con `forecast-tokyo-night.json`, `isDay` 0;
  - con `forecast-unknown-code.json`, `weatherCode` 4 e `isDay` 2 (el adaptador no clasifica: entrega el código crudo);
  - con `forecast-cordoba.json` (sin esos campos), ambos `null`.
- [X] T016 [P] [US1] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/in/web/CurrentWeatherContractTest.java`:
  - una respuesta con `condition: "CLEAR"` e `isDay: false` es válida contra `contract/openapi.yaml` y trae exactamente esos valores;
  - con condición desconocida, el JSON no contiene la clave `condition` (ni `null`) y sí `isDay` si se conoce (FR-002);
  - las pruebas existentes siguen pasando.
- [X] T017 [P] [US1] Ampliar `frontend/tests/unit/lib/weather-presentation.test.ts` con los bloques "variante", "paletas" y "atenuación":
  - `variantOf` sigue la tabla de data-model.md:
    - `idle`/`loading`/`error` → neutral;
    - sin `condition` → neutral;
    - `isDay: true` → day; `isDay: false` → night;
    - sin `isDay` → day (FR-009).
  - `palettes` tiene las 16 combinaciones con los valores exactos de research R6. Las 16 + 2 neutrales son distintas entre sí (SC-002).
  - Para cada paleta y para `dim(paleta)`: contraste de `ink` ≥ 4,5 contra `skyFrom`, `skyTo` y `ground` (FR-022, SC-003).
  - `dim` conserva `ink` y cambia los otros tres colores.
  - `dim` mezcla al 70 % con el gris de igual luminancia: la luminancia de cada color atenuado difiere < 0,01 de la original.
- [X] T018 [P] [US1] Prueba `frontend/tests/unit/components/ConditionIcon.test.tsx`. Para cada una de las 16 combinaciones, el icono:
  - es un `svg` con `role="img"`;
  - tiene el `aria-label` de `conditionIcon.{CONDICIÓN}.{day|night}` del catálogo;
  - es distinto entre día y noche de la misma condición (atributo `data-variant`).

  La variante neutral no tiene icono de condición.
- [X] T019 [P] [US1] Prueba `frontend/tests/unit/components/WeatherScene.test.tsx`:
  - con `weather` cargado de condición `CLEAR` e `isDay: false`:
    - la escena tiene `data-condition="CLEAR"`, `data-daylight="night"` y `data-stale="false"`;
    - muestra el texto de `condition.CLEAR` y de `daylight.night`;
    - la ilustración tiene `aria-hidden="true"`;
    - el atributo `style` contiene `--sky-from: #0b1a3a`, `--sky-to: #26407a`, `--ground: #1b2a3f` y `--ink: #f4f8fb`;
  - sin `condition`: `data-condition="none"`, nombre de condición `weather.missing` ("-") y sin icono de condición (FR-008);
  - con `stale: true`:
    - `data-stale="true"` y variables con los colores de `dim(...)`;
    - la ilustración tiene la clase de escala de grises;
    - el aviso de 001 sigue visible (FR-010);
  - en estado `loading` y `error`: escena neutral, nunca la condición pasada por props anteriores. Rerenderizar de `loaded` (RAIN) a `loading` y comprobar que no queda `data-condition="RAIN"` (FR-011);
  - recorrer las 8 categorías × día/noche y comprobar que cada una monta una ilustración distinta (`data-illustration`);
  - la transición de opacidad de la escena solo se declara con la variante `motion-safe:` (clase de la escena) y la ilustración atenuada no lleva clases `animate-*`.
- [X] T020 [P] [US1] Actualizar `frontend/tests/unit/components/CurrentWeatherCard.test.tsx`: siguen pasando todas las aserciones de 001 y 002 (siete datos, unidades, "-", hora, aviso, distancia, "Actualizar"). Solo cambian selectores si el marcado cambió (FR-007)
- [X] T021 [P] [US1] Prueba E2E `frontend/tests/e2e/condition.spec.ts`, bloque US1, con `expectMobileFriendly` tras cada paso:
  - buscar y elegir Mendoza → escena `data-condition="CLEAR"` `data-daylight="day"` y nombre "Despejado" visible antes que la temperatura en el orden del DOM (FR-006);
  - Córdoba (Argentina) → `data-daylight="night"`;
  - Salta → `PARTLY_CLOUDY` de día;
  - Ushuaia → `data-condition="none"` y "-" como nombre;
  - Vostok → `data-stale="true"` y aviso "Datos desactualizados";
  - con el clima de Córdoba en pantalla, elegir Rosario retrasando la respuesta del backend (`page.route` con demora en `/api/current-weather`): durante la carga la escena es neutral y nunca muestra `CLEAR`; luego `RAIN` de noche (criterio 4 de US1);
  - "Usar mi ubicación" con la geolocalización simulada que ya usa `location.spec.ts` → escena con la condición de la ciudad identificada (criterio 5 de US1);
  - con el clima de Córdoba en pantalla, interceptar `/api/current-weather` con `page.route` para que la siguiente respuesta traiga `condition: "RAIN"`, pulsar "Actualizar" y comprobar que la escena pasa a `data-condition="RAIN"` (criterio 6 de US1);
  - buscar la ciudad de nombre largo del simulador: el título de la ciudad y la ilustración no se solapan (sus `boundingBox` no se intersecan) y no hay scroll horizontal (caso límite "nombres de ciudad largos");
  - bloque de movimiento:
    - sin emulación y con el clima de Posadas (tormenta), al menos un `[data-animated]` tiene `animationName` distinto de `none` (FR-013);
    - el elemento `[data-animated="lightning"]` tiene `animationDuration` ≥ 6 s (como máximo un destello cada 6 s);
    - con `page.emulateMedia({ reducedMotion: "reduce" })`, todo `[data-animated]` tiene `animationName === "none"` y la escena tiene `transitionDuration` "0s" (FR-023).

### Implementation for User Story 1

- [X] T022 [US1] Crear `backend/src/main/java/ar/chiflete/weather/domain/WeatherCondition.java` (enum con las 8 categorías y `static Optional<WeatherCondition> fromWmoCode(Integer code)` según la tabla de research R3; sin Spring ni Jackson) para que pase T013
- [X] T023 [US1] Añadir `Integer weatherCode` e `Integer isDay` a `backend/src/main/java/ar/chiflete/weather/domain/WeatherObservation.java`, y `Optional<WeatherCondition> condition` y `Optional<Boolean> isDay` a `backend/src/main/java/ar/chiflete/weather/domain/CurrentWeather.java`. En `from()`: `isDay` "1 → true, 0 → false, cualquier otro valor o null → vacío" (data-model.md). Actualizar `NO_DATA` y los constructores usados en pruebas existentes. Debe pasar T014
- [X] T024 [US1] En `backend/src/main/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoWeatherProvider.java`:
  - añadir `,weather_code,is_day` a `FORECAST_URI`;
  - añadir `@JsonProperty("weather_code") Integer weatherCode` e `@JsonProperty("is_day") Integer isDay` al record `Current`;
  - pasarlos a `WeatherObservation`.

  Debe pasar T015
- [X] T025 [US1] En `getCurrentWeather` de `backend/src/main/java/ar/chiflete/weather/adapter/in/web/CitiesController.java`, mapear `weather.condition()` al enum generado (`WeatherCondition.fromValue(c.name())`) y `weather.isDay()` con los setters del modelo, con `orElse(null)` para que Jackson `non_null` los omita. Debe pasar T016. `HexagonalArchitectureTest` debe seguir pasando
- [X] T026 [US1] Añadir a `frontend/src/i18n/messages/es.json`:
  - `condition.CLEAR` "Despejado", `condition.PARTLY_CLOUDY` "Parcialmente nublado", `condition.CLOUDY` "Nublado", `condition.FOG` "Niebla", `condition.DRIZZLE` "Llovizna", `condition.RAIN` "Lluvia", `condition.SNOW` "Nieve", `condition.THUNDERSTORM` "Tormenta";
  - `daylight.day` "De día", `daylight.night` "De noche";
  - las 16 claves `conditionIcon.{CONDICIÓN}.{day|night}` con una descripción breve del icono, p. ej. `conditionIcon.CLEAR.day` "Sol en un cielo despejado" y `conditionIcon.CLEAR.night` "Luna en un cielo despejado".
- [X] T027 [US1] Completar `frontend/src/lib/weather-presentation.ts`:
  - tipos `Daylight = "day" | "night"` y `ConditionVariant` (data-model.md);
  - `variantOf(state)`;
  - `palettes: Record<WeatherCondition, Record<Daylight, ScenePalette>>` con los valores de research R6, usando el tipo generado `components["schemas"]["WeatherCondition"]`;
  - `dim(palette)`: mezcla al 70 % con el gris de igual luminancia, sin tocar `ink` (research R9);
  - `presentationOf(variant, stale, theme)`, que devuelve `nameKey`, `daylightKey`, `iconLabelKey` y `palette`.

  Debe pasar T017

  **Desviación**: en lugar de `presentationOf` se implementó `sceneVariables(variant, stale)`, que devuelve solo las variables CSS de la escena (`--sky-from`, `--sky-to`, `--ground` y, con condición, `--ink`), ya con `dim` si `stale`. No recibe `theme`: la paleta de una condición no depende del tema, y la escena neutral apunta a `var(--background)` y hereda `--ink` del tema, así que sigue la preferencia del sistema sin JavaScript (FR-018). Las claves (`condition.*`, `daylight.*`, `conditionIcon.*.*`) se derivan de la variante en `WeatherScene.tsx` y `ConditionIcon.tsx`, que son quienes las muestran; agruparlas en un objeto intermedio no aportaba nada. El comportamiento y las pruebas (T017–T019) son los mismos. Ver la nota en `data-model.md` ("ConditionPresentation")
- [X] T028 [P] [US1] Crear `frontend/src/components/ConditionIcon.tsx`, con los 16 iconos SVG propios (retícula 24 × 24, trazo 1,75, extremos redondeados, `currentColor`). Cada uno lleva `role="img"`, `aria-label={t(iconLabelKey)}` y `data-variant`. Debe pasar T018
- [X] T029 [P] [US1] Crear las ilustraciones SVG propias en `frontend/src/components/illustrations/`, una por categoría (`Clear.tsx`, `PartlyCloudy.tsx`, `Cloudy.tsx`, `Fog.tsx`, `Drizzle.tsx`, `Rain.tsx`, `Snow.tsx`, `Thunderstorm.tsx`) con prop `daylight`, más `Neutral.tsx`, que solo dibuja el horizonte: sin sol, luna, nubes, niebla ni precipitación (FR-008). Requisitos:
  - `aria-hidden="true"`, `data-illustration="{categoría}-{daylight}"`, `viewBox` fijo y `preserveAspectRatio="xMidYMax slice"` (**desviación**: se usa `"xMidYMid meet"`, ver la nota al final de la tarea);
  - colores desde las variables de la escena;
  - ≤ 3 KB por variante;
  - dibujadas en reposo: el primer fotograma es el representativo (FR-013).

  **Desviación** (`preserveAspectRatio`): la franja de la ilustración tiene alto fijo (`h-36`, 144 px) y el `viewBox` es 320 × 144, así que a 320 px encaja exacto con cualquiera de los dos valores. A más ancho, `slice` escala para llenar el ancho y recorta por arriba: a 576 px (ancho máximo de la columna) escala 1,8 y solo deja visibles las 80 unidades inferiores, con lo que se pierden el sol, la luna, las estrellas y la parte alta de las nubes (dibujados entre y = 20 y 90). Con `meet` la ilustración se ve entera y centrada sobre el degradado del cielo, que sí llena la franja, así que no quedan márgenes de otro color.

  Añadir a `frontend/src/app/globals.css` los `@keyframes` y las utilidades `--animate-*` de research R5: deriva de nubes 18–30 s, niebla 24 s, caída de gotas 0,9–1,6 s, copos 6–9 s, titileo de estrellas 4–7 s y relámpago que aparece y se desvanece una vez cada 6 s. Solo animan `transform` y `opacity`. Aplicarlos a grupos del SVG con `motion-safe:animate-*` y `data-animated`. Comprobar que `motion-safe:` y `@theme --animate-*` funcionan con el plugin de Turbopack (plan, "Pendiente de verificar")
- [X] T030 [US1] Crear `frontend/src/components/WeatherScene.tsx`, una sección a sangre con:
  - el cielo (degradado `var(--sky-from)` → `var(--sky-to)`) con la ilustración en su propia franja;
  - el nombre de la condición en 39 px / 700 / −0,02 em;
  - "De día"/"De noche", el icono, la temperatura en 31 px / 600, y la ciudad y región;
  - el horizonte (silueta de lomas) y el "suelo" (`var(--ground)`) que contiene `CurrentWeatherCard`.

  Reglas:
  - Ningún texto ni icono informativo encima de la ilustración (research R6).
  - Expone `data-condition`, `data-daylight` y `data-stale`, y aplica las variables CSS de `presentationOf` en `style`.
  - Con `stale`, la ilustración lleva `grayscale` y no se anima, y el aviso "Datos desactualizados" va encima del nombre de la condición (research R9).
  - Fundido de opacidad de 400 ms al cambiar de variante, solo con `motion-safe:`.

  Debe pasar T019
- [X] T031 [US1] Adaptar `frontend/src/components/CurrentWeatherCard.tsx` para mostrarse sobre el "suelo" de la escena:
  - datos en pares etiqueta/valor con `tabular-nums` (2 columnas a ≥ 640 px);
  - color `var(--ink)`;
  - aviso de desactualización, hora de observación, distancia y "Actualizar" con los mismos textos y el mismo comportamiento.

  Debe pasar T020
- [X] T032 [US1] Integrar `WeatherScene` en `frontend/src/app/page.tsx` en lugar del `CurrentWeatherCard` suelto:
  - la escena recibe el `WeatherState` actual y se muestra neutral en `idle`, `loading` y `error`;
  - sin cambios en `loadWeather`, `locateUser`, `useLatestRequest` ni en los estados (FR-017).

  Deben pasar T021 y todas las E2E existentes

**Checkpoint**: User Story 1 completa y comprobable por sí sola (MVP).

---

## Phase 4: User Story 2 - Una aplicación coherente y agradable en todas sus pantallas (Priority: P2)

**Goal**: búsqueda, resultados, "Ver más resultados", ubicación y sus mensajes, aviso, error y atribución comparten tipografía, paleta, formas e iconografía. Los estados de carga, vacío, aviso y error se distinguen por icono y texto, y el tema sigue la preferencia del sistema.

**Independent Test**: recorrer todos los estados (inicial, buscando, resultados, sin resultados, cargando más, detectando ubicación, permiso denegado, ubicación no disponible, sin ciudad, cargando clima, error interno) en tema claro y oscuro a 320 px. Cada uno debe tener su presentación con icono y texto, y el cambio de tema con la página abierta se aplica sin recargar.

### Tests for User Story 2 ⚠️

- [X] T033 [P] [US2] Actualizar las pruebas de componentes:
  - `frontend/tests/unit/components/LocationMessage.test.tsx`, `ErrorMessage.test.tsx` y `StaleWarning.test.tsx`: cada mensaje muestra su texto actual y un icono decorativo `aria-hidden="true"`; el error usa `role="alert"` y el aviso, `role="status"`, como en 001 y 002 (FR-015);
  - `CitySearch.test.tsx`: el indicador de carga "Buscando…" aparece en el lugar de la lista (FR-016) y "Sin resultados" se distingue de la carga por texto e icono;
  - `LocateButton.test.tsx` y `LoadMoreButton.test.tsx`: icono `aria-hidden` junto al texto y textos y comportamiento sin cambios.
- [X] T034 [P] [US2] Prueba E2E `frontend/tests/e2e/visual-language.spec.ts`:
  - pantalla inicial: escena neutral (`data-condition="none"`) sin nombre de condición, con búsqueda y "Usar mi ubicación" visibles (criterio 1 de US2);
  - con `test.use({ colorScheme: "dark" })` y con `"light"`: `getComputedStyle(document.body).backgroundColor` coincide con el fondo del tema correspondiente (`themeTokens`);
  - con la página abierta en claro, `page.emulateMedia({ colorScheme: "dark" })` cambia el fondo sin recargar y no cambia las variables de una escena con condición cargada (caso límite "cambio de tema");
  - estados buscando, sin resultados (búsqueda "xyzqwv"), error ("error…") y mensajes de ubicación (permiso denegado) visibles con su icono y su texto;
  - `expectMobileFriendly` en cada estado y en ambos temas (criterio 5 de US2).

### Implementation for User Story 2

- [X] T035 [P] [US2] Crear los iconos de interfaz en `frontend/src/components/icons/` (`SearchIcon.tsx`, `LocationIcon.tsx`, `WarningIcon.tsx`, `ErrorIcon.tsx`, `RefreshIcon.tsx`, `EmptyIcon.tsx`), con el mismo trazo que `ConditionIcon`. Son decorativos por defecto (`aria-hidden="true"`). Solo si un icono va sin texto visible acepta `labelKey` para `aria-label` con claves `icon.*` nuevas en `frontend/src/i18n/messages/es.json`

  **Desviación**: los iconos se implementaron como exportaciones con nombre de un solo archivo, `frontend/src/components/icons/index.tsx` (`SearchIcon`, `LocationIcon`, `WarningIcon`, `ErrorIcon`, `RefreshIcon`, `EmptyIcon`, más `MoreIcon` y `LoadingIcon`), con el marco común (retícula, trazo, `aria-hidden`) en `icons/Icon.tsx`. Cada icono son dos o tres trazos; un archivo por icono solo repetía el envoltorio. Ninguno va sin texto visible, así que no hizo falta `labelKey` ni claves `icon.*`
- [X] T036 [P] [US2] Rediseñar `frontend/src/components/CitySearch.tsx`, `CityResultList.tsx` y `LoadMoreButton.tsx` con los tokens de tema:
  - campo con `SearchIcon` y radio de 6 px;
  - lista sobre `surface` con separadores `border`;
  - carga en el lugar de la lista y estado vacío con `EmptyIcon`.

  Sin cambiar lógica, textos ni roles. Debe pasar su parte de T033
- [X] T037 [P] [US2] Rediseñar `frontend/src/components/LocateButton.tsx` (con `LocationIcon` y estado ocupado visible) y `LocationMessage.tsx` (con `WarningIcon` y color `warning`), sin cambiar lógica ni textos. Debe pasar su parte de T033
- [X] T038 [P] [US2] Rediseñar `frontend/src/components/ErrorMessage.tsx` (con `ErrorIcon` y color `error`) y `StaleWarning.tsx` (con `WarningIcon`). Ambos deben ser legibles sobre la superficie del tema y sobre el "suelo" de la escena. Debe pasar su parte de T033
- [X] T039 [US2] Componer `frontend/src/app/page.tsx` y `frontend/src/app/layout.tsx`:
  - cabecera con el nombre de la aplicación (`h1`) y "Usar mi ubicación";
  - búsqueda;
  - escena a sangre;
  - pie con la atribución de Open-Meteo y GeoNames legible sobre el fondo del tema (FR-019);
  - columna máxima de 36 rem centrada a ≥ 640 px, alineación a la izquierda.

  Deben pasar T034 y las E2E de 001/002 (FR-017)

**Checkpoint**: User Stories 1 y 2 funcionan juntas y por separado.

---

## Phase 5: User Story 3 - Accesible para todas las personas (Priority: P3)

**Goal**:
- la condición y el día/noche se anuncian como texto y las ilustraciones no se anuncian;
- contraste AA en todo;
- foco visible en todos los fondos;
- con movimiento reducido, nada se mueve.

**Independent Test**: auditoría de axe sin infracciones en todos los estados y en ambos temas; con `reducedMotion: "reduce"`, todo elemento `[data-animated]` tiene `animationName === "none"`; recorrido con teclado con foco visible.

### Tests for User Story 3 ⚠️

- [X] T040 [P] [US3] Prueba E2E `frontend/tests/e2e/accessibility.spec.ts` con `AxeBuilder` de `@axe-core/playwright` y `withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])`. Exige `violations` vacío en cada estado:
  - inicial;
  - buscando;
  - resultados de "Cor";
  - sin resultados;
  - permiso de ubicación denegado;
  - cargando clima (respuesta demorada con `page.route`);
  - clima de Mendoza, Córdoba, Posadas, Lima y Ushuaia;
  - Vostok desactualizado;
  - error interno.

  Repetir con `colorScheme: "light"` y `"dark"` (SC-004). Registrar en el README los resultados `incomplete` por degradados, que se cubren con T017 (plan, "Pendiente de verificar")
- [X] T041 [P] [US3] Ampliar `frontend/tests/e2e/condition.spec.ts` con el movimiento fuera de la escena: con `page.emulateMedia({ reducedMotion: "reduce" })`, en los estados buscando, resultados, detectando ubicación y cargando clima, ningún elemento de la página tiene `animationName` distinto de `none` ni `transitionDuration` distinto de "0s" (FR-023, criterio 3 de US3). Las animaciones de la escena ya las cubre T021
- [X] T042 [P] [US3] Prueba E2E `frontend/tests/e2e/keyboard.spec.ts`:
  - recorrer con `Tab` desde el inicio: "Usar mi ubicación", el campo de búsqueda, los resultados, "Ver más resultados", "Actualizar" y los enlaces de atribución, en ese orden (criterio 4 de US3);
  - cada elemento enfocado tiene `outlineStyle` distinto de `none` y `outlineWidth` ≥ 2 px, en tema claro y oscuro y con una escena de noche y otra de día cargadas (FR-024).
- [X] T043 [P] [US3] Ampliar `frontend/tests/unit/lib/weather-presentation.test.ts`:
  - el color del anillo de foco dentro de la escena (`ink`) tiene contraste ≥ 3 contra `skyTo` y `ground` de cada paleta y de su `dim` (WCAG 1.4.11);
  - `themeTokens.*.focus` tiene contraste ≥ 3 contra `surface` y `background`.
- [X] T044 [P] [US3] Ampliar `frontend/tests/unit/components/WeatherScene.test.tsx`:
  - la escena es una `section` con `aria-labelledby` apuntando al nombre de la ciudad;
  - el nombre de la condición y el texto de día/noche son texto del DOM (no solo `aria-label`);
  - con `loading`, el indicador tiene `role="status"`;
  - ninguna ilustración es enfocable (`focusable="false"` y sin `tabindex`) (FR-020, FR-021).

### Implementation for User Story 3

- [X] T045 [US3] Añadir en `frontend/src/app/globals.css` un estilo `:focus-visible` común: anillo de 2 px con `outline-offset: 2px`, color `var(--color-focus)` en superficies del tema y `var(--ink)` dentro de la escena. Revisar `WeatherScene.tsx` y las ilustraciones para cumplir T044 (`focusable="false"` y roles). Deben pasar T042, T043 y T044
- [X] T046 [US3] Corregir las infracciones que reporte T040 en los componentes afectados (`frontend/src/components/*.tsx`, `frontend/src/app/page.tsx`), sin cambiar comportamiento ni textos salvo en `es.json`. Ajustar valores de `themeTokens`/`globals.css` si hace falta y mantener T008 y T017 en verde. Debe pasar T040
- [X] T047 [US3] Verificar la regla global de movimiento reducido y el uso de `motion-safe:` en las ilustraciones de `frontend/src/components/illustrations/` y en el fundido de `WeatherScene.tsx`. Revisar también las transiciones de los componentes rediseñados en US2. Ajustar si algún elemento sigue animado. Debe pasar T041

**Checkpoint**: las tres historias funcionan juntas y por separado.

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: documentación, presupuestos de rendimiento y validación final.

- [X] T048 [P] Actualizar `frontend/README.md`:
  - escena y presentaciones (17), temas claro y oscuro, movimiento reducido;
  - fuente Bricolage Grotesque con su licencia OFL en `src/app/fonts/OFL.txt`;
  - auditoría con axe y cómo ver cada condición con el backend simulado;
  - "Verificado durante la implementación" con los puntos pendientes del plan (fuente local con dos `unicode-range`, `motion-safe:` y `--animate-*` en Tailwind v4, resultados `incomplete` de axe).
- [X] T049 [P] Actualizar `backend/README.md`:
  - campos `condition` e `isDay`;
  - reparto de códigos WMO (enlace a research R3);
  - comportamiento con códigos desconocidos;
  - nombre y tipo generados por openapi-generator para el enum.
- [X] T050 [P] Actualizar `CLAUDE.md`, sección "Arquitectura", con una línea sobre la condición (clasificación WMO en el dominio, `condition`/`isDay` opcionales) y la presentación (paletas en `frontend/src/lib/weather-presentation.ts` como fuente única, probadas por contraste). Añadir a "Avisos" que la fuente es local porque `next/font/google` necesita red al compilar
- [X] T051 Medir los presupuestos de research R12 con `npm run build` en `frontend/`:
  - suma de `.next/static/media/*.woff2` ≤ 64 KB;
  - JS de la página principal ≤ 20 KB gzip por encima de `master` (comparar con un build de `master` en un worktree temporal).

  Si se supera el segundo, dividir las ilustraciones con `next/dynamic` en `frontend/src/components/WeatherScene.tsx` (plan, "Decisiones abiertas"). Anotar las cifras en `frontend/README.md`. Además, medir SC-005 a mano como indica `quickstart.md` §4: con *Fast 4G* en DevTools, elegir 10 ciudades y anotar el tiempo hasta ver la escena completa. Ninguna medición debe pasar de 3 s
- [X] T052 Comprobar que `contract/openapi.yaml` y `specs/003-weather-visual-ui/contracts/openapi.yaml` son idénticos (`diff`). Ejecutar `make test` y `npm run lint` en `frontend/`; todo en verde
- [ ] T053 Ejecutar la prueba manual de `specs/003-weather-visual-ui/quickstart.md` §2 (pasos 1 a 11) con `make up` y anotar cualquier desvío. Programar la prueba con usuarios de §3 (SC-001) y registrar el resultado, sin datos personales, en `specs/003-weather-visual-ui/checklists/user-test.md`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: sin dependencias. T001 primero (los tipos generados los necesitan T012 y US1); T002–T005 en paralelo con T001.
- **Foundational (Phase 2)**: depende de Setup (T009 y la aplicación de la fuente necesitan T004; T012 necesita T001). Bloquea todas las historias.
- **User Story 1 (Phase 3)**: depende de Foundational. Es el MVP.
- **User Story 2 (Phase 4)**: depende de Foundational. T039 integra en `page.tsx` después de T032 si US1 ya está hecha. Si se hace antes que US1, T039 compone la página con `CurrentWeatherCard` y T032 la ajusta después.
- **User Story 3 (Phase 5)**: depende de US1 (escena e ilustraciones) y de US2 (todos los estados rediseñados), porque audita el resultado conjunto.
- **Polish (Phase 6)**: depende de las historias que se entreguen.

### Within Each User Story

- Las pruebas se escriben primero y DEBEN fallar (Principio II).
- Backend: dominio (T022, T023) → adaptador (T024) → controlador (T025).
- Frontend: catálogo (T026) y presentación (T027) → icono e ilustraciones (T028, T029) → escena (T030) → ficha (T031) → página (T032).
- Cada tarea de implementación indica qué prueba debe pasar.

### Parallel Opportunities

- **Setup:** T002, T003, T004 y T005 en paralelo con T001.
- **Foundational:** T006, T010 (prueba de recursos) y T012 en paralelo. T008 → T009 → T011 (fuente) en serie, porque comparten `globals.css`.
- **US1:**
  - las pruebas T013–T021 en paralelo (archivos distintos);
  - el backend (T022–T025) en paralelo con el frontend (T026–T032);
  - T028 y T029 en paralelo entre sí.
- **US2:** T033 y T034 en paralelo; T035–T038 en paralelo; luego T039.
- **US3:** T040–T044 en paralelo; luego T045–T047.
- **Polish:** T048, T049 y T050 en paralelo.

---

## Parallel Example: User Story 1

```bash
# Pruebas de US1 en paralelo (deben fallar):
Task: "WeatherConditionTest en backend/src/test/java/ar/chiflete/weather/domain/WeatherConditionTest.java"
Task: "CurrentWeatherTest en backend/src/test/java/ar/chiflete/weather/domain/CurrentWeatherTest.java"
Task: "OpenMeteoWeatherProviderTest en backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoWeatherProviderTest.java"
Task: "CurrentWeatherContractTest en backend/src/test/java/ar/chiflete/weather/adapter/in/web/CurrentWeatherContractTest.java"
Task: "weather-presentation.test.ts en frontend/tests/unit/lib/weather-presentation.test.ts"
Task: "WeatherScene.test.tsx en frontend/tests/unit/components/WeatherScene.test.tsx"
Task: "condition.spec.ts en frontend/tests/e2e/condition.spec.ts"

# Implementación en paralelo cuando sus pruebas fallan:
Task: "WeatherCondition en backend/src/main/java/ar/chiflete/weather/domain/WeatherCondition.java"
Task: "ConditionIcon en frontend/src/components/ConditionIcon.tsx"
Task: "Ilustraciones en frontend/src/components/illustrations/*.tsx"
```

## Parallel Example: User Story 2

```bash
Task: "Iconos de interfaz en frontend/src/components/icons/*.tsx"
Task: "CitySearch, CityResultList y LoadMoreButton en frontend/src/components/"
Task: "LocateButton y LocationMessage en frontend/src/components/"
Task: "ErrorMessage y StaleWarning en frontend/src/components/"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1: Setup (contrato 1.2.0, fixtures, ADR, fuente, axe).
2. Phase 2: Foundational (temas, fuente aplicada, movimiento reducido, simulador).
3. Phase 3: User Story 1.
4. **STOP and VALIDATE**: `make test` y quickstart §2, pasos 1 a 6.
5. Demo local con `make up`.

### Incremental Delivery

1. Setup + Foundational → base lista.
2. US1 → escena con condición y día/noche (MVP).
3. US2 → lenguaje visual común y temas en todas las pantallas.
4. US3 → auditoría de accesibilidad, foco y movimiento reducido verificados.
5. Polish → documentación, presupuestos y validación manual y con usuarios.

---

## Notes

- [P] tasks = different files, no dependencies
- [Story] label maps task to specific user story for traceability
- Verificar que cada prueba falla antes de implementar (Principio II)
- Ningún texto visible fuera de `es.json` (Principio VIII). Ningún recurso de terceros en el navegador (FR-028). Ningún dato nuevo del usuario guardado ni enviado (Principio IV)
- Si una tarea necesita una dependencia no justificada en plan.md, se actualiza primero el plan (Principio VI)
- Commit after each task or logical group, citando la funcionalidad y la fase o historia, p. ej. `feat: show weather condition scene (003, US1)`
