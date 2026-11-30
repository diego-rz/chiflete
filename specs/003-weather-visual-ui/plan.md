# Implementation Plan: Interfaz visual que refleja el tiempo

**Branch**: `003-weather-visual-ui` | **Date**: 2026-11-30 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/003-weather-visual-ui/spec.md`

## Summary

La misma llamada a Open-Meteo `/v1/forecast` que ya hace el backend pide además `weather_code` e
`is_day`. El dominio clasifica el código WMO en 8 categorías (`WeatherCondition`) y el contrato
1.2.0 añade a `CurrentWeather` dos campos opcionales: `condition` e `isDay`. En el frontend, una
escena a sangre ("cielo, horizonte y suelo") muestra un icono, el nombre de la condición, "De
día"/"De noche", un degradado y una ilustración SVG propia animada con CSS. La escena se atenúa
si los datos están desactualizados y vuelve a una presentación neutra al cargar, ante un error o
sin condición. Toda la aplicación se rediseña con un lenguaje visual común: tipografía Bricolage
Grotesque local y tema claro/oscuro según el sistema. Sin dependencias de ejecución nuevas. Solo
se añade `@axe-core/playwright` para las pruebas. Detalle en [research.md](./research.md).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 5.9.x en modo `strict` (frontend). Sin
cambios respecto de 001/002.

**Primary Dependencies**: las de 001/002. **Sin dependencias de ejecución nuevas.**
DevDependency nueva: `@axe-core/playwright` 4.14.x (research R10). Fuente Bricolage Grotesque
(OFL 1.1) versionada como archivos `woff2` con `next/font/local` (R8). Iconos e ilustraciones
SVG propios (R4). Animación con CSS (R5).

**Storage**: N/A. Nada se guarda en el navegador (tampoco la preferencia de tema: se lee del
sistema).

**Testing**: JUnit, MockMvc, `MockRestServiceServer` y el validador OpenAPI en el backend;
Vitest, Testing Library, Playwright y axe en el frontend. Sin capturas de referencia (R11).

**Target Platform**: la de 001: navegadores modernos, móvil primero; Docker para el despliegue.

**Project Type**: aplicación web (frontend + backend).

**Performance Goals**: clima con la presentación completa en ≤ 3 s (p95) desde que se elige la
ciudad (SC-005). La llamada al proveedor no cambia de número ni de destino. Fuente ≤ 64 KB y SVG
≤ 45 KB sin comprimir (R12).

**Constraints**:
- WCAG 2.2 AA en las 16 presentaciones de condición, la neutral en los dos temas y sus versiones
  atenuadas (FR-022). La paleta inicial ya se verificó (R6).
- Sin texto sobre la ilustración, para que el contraste no dependa del fotograma (R6).
- `prefers-reduced-motion` desactiva toda animación y transición (FR-023).
- Ningún recurso de terceros en el navegador (FR-028). El build no puede necesitar red (R8).
- 320 px sin scroll horizontal y objetivos táctiles ≥ 44 × 44 px.
- El comportamiento de 001/002 no cambia (FR-017, SC-007).

**Scale/Scope**: 2 campos en 1 endpoint existente; 17 presentaciones (8 × día/noche + neutral);
rediseño de 8 componentes existentes y 1 página.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| # | Principio / gate | Cómo lo cumple el plan | Pre | Post |
|---|------------------|-------------------------|-----|------|
| I | Contrato primero | `WeatherCondition`, `CurrentWeather.condition` y `CurrentWeather.isDay` se añaden primero a `contract/openapi.yaml` (1.2.0, cambio compatible). Se regeneran la interfaz Spring y los tipos TS. El backend simulado de E2E usa `satisfies` con los nuevos campos. | ✅ | ✅ |
| II | Test-first | Cada tarea empieza con la prueba que falla: clasificación WMO, mapeo de `is_day`, adaptador con fixtures reales nuevas, contrato, presentación y contraste, componentes, E2E y axe. Sin red: fixtures capturadas y backend simulado. Comando único: `make test`. | ✅ | ✅ |
| III | Documentación | ADR 0003 (presentación de la condición: clasificación en el dominio, recursos visuales propios y locales, animación CSS) con diagrama C4 de componentes del frontend. Se actualizan: `frontend/README.md` (escena, temas, movimiento reducido, fuente y licencia, axe), `backend/README.md` (condición y día/noche), README de fixtures de Open-Meteo y OpenAPI. | ✅ | ✅ |
| IV | Privacidad | No se recoge ningún dato nuevo del usuario. La preferencia de tema y de movimiento se leen con CSS y no se guardan ni se envían. Fuente e ilustraciones se sirven desde el propio dominio: ningún tercero ve la IP del usuario (FR-028). | ✅ | ✅ |
| V | Observabilidad | Sin cambios: `CURRENT_WEATHER` se sigue registrando igual. La condición no se añade al log porque no sirve para diagnosticar (R14). Las métricas existentes cubren la misma llamada. | ✅ | ✅ |
| VI | Simplicidad | Sin dependencias de ejecución, capas ni contenedores nuevos. Lo nuevo se justifica en la tabla siguiente. | ✅ | ✅ |
| VII | Mobile-first | La escena se diseña a 320 px y escala a una columna de 36 rem como máximo. `expectMobileFriendly` se llama en cada estado de los E2E nuevos. | ✅ | ✅ |
| VIII | i18n | Se añaden al catálogo los nombres de condición, "De día"/"De noche", los textos alternativos de los iconos y las etiquetas de los iconos de interfaz. `no-literals.test.ts` cubre los componentes nuevos. Los SVG no contienen `<title>` ni `<text>` con texto. | ✅ | ✅ |
| IX | Sistema de medida | Sin magnitudes nuevas: `condition` es una categoría e `isDay` un booleano. Las unidades de 001 no cambian. | ✅ | ✅ |

**Justificación de lo nuevo (Principio VI)**:

| Elemento | Problema que resuelve | Por qué no basta lo más simple |
|----------|-----------------------|--------------------------------|
| `WeatherCondition` en el dominio + enum en el contrato | Categorías cerradas (FR-003) y regla de desconocidos (FR-004) en un solo lugar | El código WMO crudo obligaría al frontend a conocer al proveedor y no permitiría presentaciones exhaustivas por tipos (R2) |
| `@axe-core/playwright` (solo pruebas) | Auditoría automática A/AA en todos los estados (SC-004) | Reimplementar las reglas de axe no es razonable; Lighthouse y pa11y son más pesados (R10) |
| Fuente Bricolage Grotesque local (2 archivos `woff2` + `OFL.txt`) | Identidad visual del rediseño (FR-014) | `system-ui` no da identidad. `next/font/google` necesita red al compilar. Un paquete npm añade una dependencia para dos archivos (R8) |
| `src/lib/weather-presentation.ts` (paletas, `dim`, variante) | Una fuente única de colores para la escena y la prueba de contraste (FR-022) | Colores solo en CSS no se pueden recorrer en una prueba sin navegador, y axe no evalúa degradados (R6) |
| Componentes SVG propios (≈ 17 ilustraciones, ≈ 21 iconos) | Icono e ilustración por variante (FR-005), sin terceros (FR-027, FR-028) | Los packs libres no traen escenas ni comparten trazo con los iconos de interfaz; Lottie y las imágenes rasterizadas pesan más (R4) |

## Decisiones abiertas

Ninguna bloqueante. Una decisión de diseño queda para la implementación, con un criterio
medible:

1. **División de las ilustraciones por condición** (`next/dynamic`): solo si el JS de la página
   crece más de 20 KB gzip respecto de `master` (R12).

## Project Structure

### Documentation (this feature)

```text
specs/003-weather-visual-ui/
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
└── openapi.yaml                              ✏️ 1.2.0: WeatherCondition, CurrentWeather.condition / isDay

backend/
├── README.md                                 ✏️ condición y día/noche
└── src/
    ├── main/java/ar/chiflete/weather/
    │   ├── domain/
    │   │   ├── WeatherCondition.java         ➕ 8 categorías + fromWmoCode
    │   │   ├── WeatherObservation.java       ✏️ + weatherCode, isDay
    │   │   └── CurrentWeather.java           ✏️ + condition, isDay
    │   ├── adapter/in/web/
    │   │   └── CitiesController.java         ✏️ mapea condition / isDay al modelo generado
    │   └── adapter/out/openmeteo/
    │       └── OpenMeteoWeatherProvider.java ✏️ current=…,weather_code,is_day
    └── test/
        ├── java/ar/chiflete/weather/
        │   ├── domain/                       ➕ WeatherConditionTest; ✏️ CurrentWeatherTest
        │   ├── adapter/in/web/               ✏️ CurrentWeatherContractTest
        │   └── adapter/out/openmeteo/        ✏️ OpenMeteoWeatherProviderTest, Fixtures
        └── resources/openmeteo/
            ├── forecast-cordoba-condition.json  ➕ captura real (día)
            ├── forecast-tokyo-night.json        ➕ captura real (noche)
            ├── forecast-unknown-code.json       ➕ derivada: weather_code fuera de la tabla
            └── README.md                        ✏️

frontend/
├── README.md                                 ✏️ escena, temas, movimiento reducido, fuente, axe
├── package.json                              ✏️ devDependency @axe-core/playwright
└── src/
    ├── app/
    │   ├── fonts/                            ➕ bricolage-grotesque-{latin,latin-ext}-wght.woff2 + OFL.txt
    │   ├── layout.tsx                        ✏️ next/font/local
    │   ├── globals.css                       ✏️ variables de tema claro/oscuro, @keyframes, reduced motion
    │   └── page.tsx                          ✏️ composición: cabecera, búsqueda, escena
    ├── components/
    │   ├── WeatherScene.tsx                  ➕ cielo + horizonte + suelo; variables CSS de la paleta
    │   ├── ConditionIcon.tsx                 ➕ icono por variante, con aria-label
    │   ├── illustrations/                    ➕ un componente SVG por categoría (día/noche) + neutral
    │   ├── icons/                            ➕ iconos de interfaz (buscar, ubicación, aviso, error, actualizar)
    │   ├── CurrentWeatherCard.tsx            ✏️ datos sobre el "suelo" de la escena
    │   ├── CitySearch.tsx, CityResultList.tsx, LoadMoreButton.tsx      ✏️ estilo
    │   ├── LocateButton.tsx, LocationMessage.tsx                       ✏️ estilo + icono
    │   └── ErrorMessage.tsx, StaleWarning.tsx                          ✏️ estilo + icono
    ├── lib/
    │   └── weather-presentation.ts           ➕ variante, paletas, dim()
    └── i18n/messages/es.json                 ✏️ condition.*, daylight.*, conditionIcon.*, icon.*
    tests/
    ├── unit/
    │   ├── lib/weather-presentation.test.ts  ➕ exhaustividad, unicidad, contraste, temas = globals.css
    │   ├── lib/contrast.ts                   ➕ fórmula WCAG (solo pruebas)
    │   └── components/                       ➕ WeatherScene, ConditionIcon; ✏️ los afectados
    └── e2e/
        ├── condition.spec.ts                 ➕ día/noche, sin condición, stale, cambio de ciudad, motion, tema
        ├── accessibility.spec.ts             ➕ axe en todos los estados × claro/oscuro
        └── mock-backend.mts                  ✏️ condition / isDay; ciudades por condición

docs/adr/
└── 0003-presentacion-de-la-condicion.md      ➕ contexto, decisión, alternativas, consecuencias y C4
```

**Structure Decision**: se mantiene la estructura de 001/002: dos componentes y el contrato en
`contract/`. En el backend, la clasificación es dominio puro y el adaptador solo amplía la
consulta, así que `HexagonalArchitectureTest` la cubre sin cambios. En el frontend se añaden
componentes y un módulo de `lib/`, sin capas nuevas. Los nombres de los componentes son
orientativos y se fijan en `/speckit-tasks`.

## Diseño por capas (resumen)

- **Flujo**: elegir ciudad (o ubicarla) → `GET /api/current-weather` (sin cambios) → el
  backend pide `current=…,weather_code,is_day` → `CurrentWeather.from` clasifica y mapea →
  JSON con `condition` e `isDay` cuando se conocen → `page.tsx` pasa el estado a `WeatherScene`
  → `weather-presentation.ts` resuelve la variante y la paleta (atenuada si `stale`) → la escena
  aplica las variables CSS y monta el icono y la ilustración.
- **Neutral**: inicial, cargando, error o sin condición. Al cambiar de ciudad siempre se pasa
  por `loading`, así que nunca queda la condición anterior.
- **Movimiento**: animaciones CSS con `motion-safe:` y una regla global de
  `prefers-reduced-motion`. Sin JavaScript de animación.
- **Temas**: variables CSS en `:root` y en `@media (prefers-color-scheme: dark)`. La escena con
  condición no las usa.
- **Errores y datos ausentes**: sin cambios respecto de 001/002. `condition` o `isDay` ausentes
  siguen las reglas de FR-008 y FR-009.

## Pendiente de verificar durante la implementación

| Punto | Dónde |
|-------|-------|
| Nombre y tipo que genera openapi-generator 7.26.0 para un enum referenciado (`WeatherCondition`) y un `Boolean` opcional | R2 |
| `next/font/local` con dos archivos de distinto `unicode-range` en Next 16 (`declarations` o dos instancias) | R8, `node_modules/next/dist/docs/01-app/03-api-reference/02-components/font.md` |
| Variante `motion-safe:` y `@theme --animate-*` en Tailwind v4 con el plugin de Turbopack | R5 |
| Que axe no marca como infracción el contraste del texto sobre degradados (debería salir como "incomplete") | R6, R10 |
| Peso real de la fuente y del JS de la página tras el build | R12 |

## Complexity Tracking

No hay violaciones de la constitución que justificar.
