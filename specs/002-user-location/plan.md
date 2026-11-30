# Implementation Plan: Clima en mi ubicación

**Branch**: `002-user-location` | **Date**: 2026-11-22 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/002-user-location/spec.md`

## Summary

Un botón "Usar mi ubicación" junto al cuadro de búsqueda pide la ubicación al navegador solo al
pulsarlo, la redondea a 2 decimales (~1 km) y la envía por `POST` al nuevo endpoint
`/api/v1/nearest-city`. El backend vuelve a redondearla, pide a la API web gratuita de GeoNames
(`findNearbyPlaceName`, localidades de 1 000 habitantes o más hasta 300 km) la localidad más
cercana, la completa con Open-Meteo `/v1/get?id=` para
obtener el mismo registro que la búsqueda de 001, y devuelve la ciudad y su distancia en km. La
pantalla muestra directamente su clima con el flujo de 001 más la distancia. La ubicación nunca
se registra ni se guarda; a GeoNames llega redondeada, desde el backend y sin identificadores.
Detalle en [research.md](./research.md).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 5.9.x en modo `strict` (frontend). Sin cambios
respecto de 001.

**Primary Dependencies**: las de 001, **sin dependencias nuevas**. Servicios externos: se añade
la API web gratuita de GeoNames (`secure.geonames.org`, requiere `username`). En el navegador,
`navigator.geolocation`; en las pruebas, la geolocalización simulada de Playwright.

**Storage**: N/A (FR-019). Sin listados ni datos locales nuevos.

**Testing**: las herramientas de 001 (JUnit, MockMvc, `MockRestServiceServer`, validador
OpenAPI, Vitest, React Testing Library, Playwright). Ver research R12.

**Target Platform**: la de 001. La geolocalización exige contexto seguro (HTTPS o `localhost`),
research R8.

**Project Type**: aplicación web (frontend + backend)

**Performance Goals**: < 3 s (p95) desde que el navegador entrega la ubicación hasta ver el clima
(SC-002): GeoNames + Open-Meteo `/v1/get` + la petición de clima de 001.

**Constraints**:
- Ubicación con precisión ≤ ~1 km antes de salir del dispositivo y antes de salir del backend
  (FR-018).
- La ubicación no aparece en URLs propias, logs, métricas, respuestas de error ni almacenamiento
  del navegador (FR-019, FR-020).
- Dos llamadas a proveedores en serie con 1,5 s de conexión y 2 s de tope por llamada (en el
  cliente del JDK, la lectura cuenta toda la petición): ≤ 4 s, por debajo del límite de 5 s del
  frontend (FR-014, research R5).
- Alcance de GeoNames: localidades de 1 000 habitantes o más (`cities1000`) hasta 300 km
  (máximo del servicio gratuito, research R2).
- Cupo de GeoNames: 1 000 peticiones por hora y 10 000 por día para toda la aplicación.
- 10 s para que el dispositivo entregue la ubicación (FR-004).
- 320 px sin scroll horizontal y objetivos táctiles ≥ 44 × 44 px.

**Scale/Scope**: 1 endpoint nuevo, 1 botón y sus mensajes en la pantalla existente. El volumen
máximo lo fija el cupo gratuito de GeoNames.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| # | Principio / gate | Cómo lo cumple el plan | Pre | Post |
|---|------------------|-------------------------|-----|------|
| I | Contrato primero | `POST /api/v1/nearest-city`, `UserLocation`, `NearestCity` y `NO_CITY_FOUND` se añaden primero a `contract/openapi.yaml` (1.1.0); interfaz Spring y tipos TS regenerados. El Route Handler tipa el cuerpo con el tipo generado y el backend simulado de E2E usa `satisfies`. | ✅ | ✅ |
| II | Test-first | Cada tarea empieza con la prueba que falla. `NearestCityContractTest` cubre el endpoint. GeoNames, Open-Meteo y la geolocalización se simulan: sin red y deterministas. Comando único: `make test`. | ✅ | ✅ |
| III | Documentación | ADR 0002 (geocodificación inversa con GeoNames) con diagramas C4 de contexto, contenedores y componentes actualizados; `backend/README.md` (cuenta y variable `GEONAMES_USERNAME`, cupos, códigos de error); `frontend/README.md` (HTTPS, estados); OpenAPI con el endpoint. | ✅ | ✅ |
| IV | Privacidad | La ubicación va en el cuerpo y no en la URL, se reduce a ~1 km en el navegador y otra vez en el backend, y no se guarda. GeoNames la recibe solo redondeada, desde la IP del backend y sin identificadores: no puede vincularla a un usuario. Se justifica en el ADR 0002 (ver tabla siguiente). `GEONAMES_USERNAME` solo por configuración externa, nunca en el repo ni en logs. Errores solo con `code`. | ✅ | ✅ |
| V | Observabilidad | Línea ECS por petición `NEAREST_CITY` con `outcome`, `durationMs` y el código de error de GeoNames si lo hay; **sin** coordenadas, id de ciudad, distancia ni credencial. Métricas de Actuator por ruta y por plantilla de cliente. `LocationPrivacyTest` verifica que ni la ubicación ni la credencial aparecen en logs, métricas ni errores (research R11). | ✅ | ✅ |
| VI | Simplicidad | Sin dependencias, capas ni contenedores nuevos. Un puerto y un adaptador de salida nuevos, justificados abajo. | ✅ | ✅ |
| VII | Mobile-first | El botón y los mensajes se diseñan a 320 px; los E2E nuevos llaman a `expectMobileFriendly`. | ✅ | ✅ |
| VIII | i18n | Etiqueta del botón, carga, mensajes de permiso, ubicación no disponible, sin ciudad y distancia van en `es.json`; `no-literals.test.ts` los cubre. | ✅ | ✅ |
| IX | Sistema de medida | `distance` en km con `x-unit: { METRIC: km }`; coordenadas en ° como en 001. Sin conversiones. | ✅ | ✅ |

**Justificación de lo nuevo (Principios IV y VI)**:

| Elemento | Problema que resuelve | Por qué no basta lo más simple |
|----------|-----------------------|--------------------------------|
| API web de GeoNames (`findNearbyPlaceName`) | Encontrar la localidad más cercana a unas coordenadas (FR-007) | Open-Meteo no tiene geocodificación inversa. El índice local se descartó por mantener el listado en el repositorio; las demás APIs tienen límites más estrictos o datos que no coinciden con 001 (research R1) |
| Envío de la ubicación redondeada a GeoNames | Es la entrada de la consulta | Sin ella no hay geocodificación inversa externa; se minimiza con ~1 km de precisión, sin IP del usuario ni identificadores, y queda registrado en el ADR 0002 como exige el Principio IV |
| Credencial `GEONAMES_USERNAME` | GeoNames la exige en cada petición | La cuenta `demo` está prohibida en aplicaciones; se suministra por entorno (research R4) |
| Puerto `NearbyPlaceFinder` + adaptador `adapter.out.geonames` | Mantener dominio y aplicación libres de GeoNames (`HexagonalArchitectureTest`) | Llamar a GeoNames desde el caso de uso rompe la regla de dependencias de 001 |
| `CityCatalog.findById` (Open-Meteo `/v1/get`) | Mostrar la ciudad con el mismo nombre, provincia y país que la búsqueda (FR-007) | Los nombres de GeoNames no siguen las reglas de nombre de 001 (español si existe, `admin1` de Open-Meteo) |
| Clientes HTTP con tiempos propios (1,5 s de conexión, 2 s de tope) | Dos llamadas en serie dentro de 5 s (FR-014) | Con los tiempos de 001 el peor caso son 6 s (research R5) |

## Decisiones abiertas

Ninguna. Las dos que quedaban se verificaron el 2026-11-22 con la cuenta del proyecto
(research R2), y el spec se enmendó el mismo día con la aprobación del responsable:

1. ~~**Barrios (FR-007)**~~ — **Resuelta**: sin filtro, GeoNames devuelve barrios (`PPLX`); se
   usa `cities=cities1000` y FR-007 se limita a ciudades de 1 000 habitantes o más (o capitales).
2. ~~**Alcance (FR-011)**~~ — **Resuelta**: el radio máximo gratuito es 300 km; se usa
   `radius=300` y FR-011, FR-011b y SC-008 se enmendaron para ese alcance.

## Project Structure

### Documentation (this feature)

```text
specs/002-user-location/
├── plan.md              # Este archivo
├── research.md          # Fase 0
├── data-model.md        # Fase 1
├── quickstart.md        # Fase 1
├── contracts/
│   └── openapi.yaml     # Fase 1 (se copia a contract/openapi.yaml al implementar)
├── checklists/
└── tasks.md             # Fase 2 (/speckit-tasks)
```

### Source Code (repository root)

Solo archivos nuevos (➕) o modificados (✏️):

```text
contract/
└── openapi.yaml                              ✏️ 1.1.0: nearest-city, UserLocation, NearestCity, NO_CITY_FOUND

compose.yaml                                  ✏️ GEONAMES_USERNAME desde el entorno / .env

backend/
├── README.md                                 ✏️ cuenta de GeoNames, variable, cupos, errores
└── src/
    ├── main/java/ar/chiflete/weather/
    │   ├── domain/
    │   │   ├── UserLocation.java             ➕ coordenadas validadas y redondeadas a 2 decimales
    │   │   ├── Distance.java                 ➕ haversine en km
    │   │   └── NearestCity.java              ➕ ciudad + distancia
    │   ├── application/
    │   │   ├── port/in/FindNearestCity.java  ➕
    │   │   ├── port/out/NearbyPlaceFinder.java  ➕ geonameId de la localidad más cercana
    │   │   ├── port/out/CityCatalog.java     ✏️ + findById(long): Optional<City>
    │   │   └── service/FindNearestCityService.java  ➕ registra NEAREST_CITY sin la ubicación
    │   ├── adapter/in/web/
    │   │   ├── CitiesController.java         ✏️ implementa findNearestCity
    │   │   └── ApiExceptionHandler.java      ✏️ HttpMessageNotReadableException → 400
    │   ├── adapter/out/geonames/
    │   │   └── GeoNamesNearbyPlaceFinder.java  ➕ findNearbyPlaceNameJSON; interpreta `status`
    │   ├── adapter/out/openmeteo/
    │   │   └── OpenMeteoCityCatalog.java     ✏️ + findById (/v1/get?id={id}); 400 "not found" → vacío
    │   └── config/                           ✏️ GeoNamesConfig; clientes con 1,5 s de conexión y 2 s de tope
    ├── main/resources/application.yaml       ✏️ chiflete.geonames.{url,username}
    └── test/
        ├── java/ar/chiflete/weather/
        │   ├── domain/                       ➕ UserLocationTest, DistanceTest
        │   ├── application/service/          ➕ FindNearestCityServiceTest
        │   ├── adapter/in/web/               ➕ NearestCityContractTest
        │   ├── adapter/out/geonames/         ➕ GeoNamesNearbyPlaceFinderTest
        │   ├── adapter/out/openmeteo/        ✏️ findById en OpenMeteoCityCatalogTest
        │   └── observability/                ➕ LocationPrivacyTest
        └── resources/
            ├── geonames/*.json               ➕ respuestas reales capturadas (éxito, vacío, errores)
            └── openmeteo/get-*.json          ➕ respuestas reales capturadas

frontend/
├── README.md                                 ✏️ geolocalización y HTTPS
└── src/
    ├── app/
    │   ├── page.tsx                          ✏️ estado de la detección y distancia
    │   └── api/nearest-city/route.ts         ➕ POST → backend POST /api/v1/nearest-city
    ├── components/
    │   ├── LocateButton.tsx                  ➕ "Usar mi ubicación" (solo si hay soporte)
    │   ├── LocationMessage.tsx               ➕ permiso denegado / no disponible / sin ciudad
    │   ├── CitySearch.tsx                    ✏️ prop onTextChange
    │   └── CurrentWeatherCard.tsx            ✏️ distance opcional
    ├── lib/
    │   ├── geolocation.ts                    ➕ soporte, getCurrentPosition, redondeo, errores
    │   ├── backend-client.ts                 ✏️ método y cuerpo opcionales, operación NEAREST_CITY
    │   └── format.ts                         ✏️ formato de distancia
    └── i18n/messages/es.json                 ✏️ location.*
    tests/
    ├── unit/                                 ➕ geolocation, route, LocateButton, LocationMessage; ✏️ los afectados
    └── e2e/
        ├── location.spec.ts                  ➕ feliz, lejos, sin ciudad, errores, almacenamiento vacío
        └── mock-backend.mts                  ✏️ POST /api/v1/nearest-city

docs/adr/
└── 0002-geocodificacion-inversa-geonames.md  ➕ contexto, decisión, alternativas, consecuencias y C4
```

**Structure Decision**: se mantiene la estructura de 001 (dos componentes y contrato en
`contract/`). El nuevo adaptador de salida `adapter.out.geonames` sigue la arquitectura hexagonal
y queda cubierto por `HexagonalArchitectureTest`. Los nombres de los componentes nuevos del
frontend son orientativos; se fijan en `/speckit-tasks`.

## Diseño por capas (resumen)

- **Flujo**: clic en "Usar mi ubicación" → `geolocation.ts` obtiene la posición (10 s, sin alta
  precisión) y la redondea → `POST /api/nearest-city` en Next.js → el Route Handler reenvía a
  `POST /api/v1/nearest-city` → el caso de uso `FindNearestCity` crea `UserLocation` (redondeo),
  pide el `geonameId` a `NearbyPlaceFinder` (GeoNames), pide la ciudad a `CityCatalog.findById`
  (Open-Meteo) y calcula `Distance` → la página muestra el clima con el mismo `loadWeather(city)`
  de 001 y la distancia.
- **Errores**: sin localidad o id desconocido → `NO_CITY_FOUND` (404); cualquier `status` de
  error de GeoNames (con o sin estado HTTP de error), credencial ausente y fallos de Open-Meteo →
  excepciones de puerto de 001 (502/504); validación y cuerpo ilegible → 400 sin eco de los
  valores. En la UI: 404 → mensaje de "sin ciudad"; cualquier otro no 2xx → "Error interno".
- **Concurrencia en la UI**: un contador de generación descarta la detección si el usuario
  escribe o elige otra ciudad; el botón queda deshabilitado durante la operación.
- **Registro**: el caso de uso registra `NEAREST_CITY` con resultado, duración y código de error
  del proveedor; nada de la ubicación. El clima posterior se registra como en 001.

## Pendiente de verificar durante la implementación

| Punto | Dónde |
|-------|-------|
| Si el tiempo de conexión del cliente HTTP incluye el TLS, y latencia desde el despliegue real | R5 |
| API de Spring Boot 4.1 para tiempos de espera por `RestClient` | R5 |
| Firma que genera openapi-generator 7.26.0 para una operación con `requestBody` | R6 |
| Route Handler `POST` en Next.js 16 según `node_modules/next/dist/docs/` | R10 |
| Que Spring no registra el cuerpo al fallar la lectura del JSON una vez manejada la excepción | R11 |
| `context.setGeolocation` y `grantPermissions` en Playwright contra el build standalone | R12 |

## Complexity Tracking

No hay violaciones de la constitución que justificar. El envío de la ubicación redondeada a un
tercero no viola el Principio IV (no identifica al usuario ni se almacena), pero se documenta en
el ADR 0002 por ser la decisión de privacidad más sensible de la funcionalidad.
