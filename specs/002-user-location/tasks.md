---

description: "Task list for feature 002-user-location"
---

# Tasks: Clima en mi ubicación

**Input**: Design documents from `specs/002-user-location/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/openapi.yaml](./contracts/openapi.yaml), [quickstart.md](./quickstart.md)

**Tests**: SE INCLUYEN. La constitución (Principio II, Test-First) obliga a escribir las pruebas antes que la implementación y a tener pruebas de contrato por endpoint. Cada tarea de prueba DEBE fallar antes de empezar la tarea de implementación correspondiente. Las pruebas no usan la red ni la cuenta de GeoNames.

**Organization**: Tasks are grouped by user story to enable independent implementation and testing of each story.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies)
- **[Story]**: Which user story this task belongs to (US1, US2, US3)
- Include exact file paths in descriptions

## Path Conventions

- Backend: `backend/src/main/java/ar/chiflete/weather/` (código) y `backend/src/test/java/ar/chiflete/weather/` (pruebas); recursos en `backend/src/main/resources/` y `backend/src/test/resources/`
- Frontend: `frontend/src/` (código), `frontend/tests/unit/` (Vitest) y `frontend/tests/e2e/` (Playwright)
- Contrato: `contract/openapi.yaml` (fuente única)
- Todo texto visible al usuario va en `frontend/src/i18n/messages/es.json` (Principio VIII). `t(key)` no interpola: los textos con números se arman con varias claves
- El valor de `GEONAMES_USERNAME` NUNCA se escribe en archivos del repositorio, fixtures, logs ni salidas de prueba (Principio IV); las pruebas usan valores ficticios
- Todo punto "pendiente de verificar" de plan.md se verifica en la tarea indicada; si falla, se aplica la alternativa de research.md y se anota en el README del componente
- Antes de escribir código de Next.js, consultar `frontend/node_modules/next/dist/docs/` (`frontend/AGENTS.md`)

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Contrato nuevo, ADR y respuestas reales de los proveedores para las pruebas.

- [X] T001 Copiar `specs/002-user-location/contracts/openapi.yaml` a `contract/openapi.yaml` (versión 1.1.0: `POST /api/v1/nearest-city`, esquemas `UserLocation` y `NearestCity`, código `NO_CITY_FOUND`) y ejecutar `make generate`. Verificar la firma que openapi-generator 7.26.0 genera para `findNearestCity` con `requestBody` en `backend/target/generated-sources` (interfaz y modelos `UserLocation`, `NearestCity`) y que `npm run generate:api` produce `components["schemas"]["UserLocation"]` y `["NearestCity"]` en `frontend/src/lib/api-types.ts` (plan, "Pendiente de verificar", R6). `./mvnw compile` y `npx tsc --noEmit` deben pasar
- [X] T002 [P] Crear `docs/adr/0002-geocodificacion-inversa-geonames.md` con contexto, decisión, alternativas (índice local `cities1000`, Nominatim, Photon, BigDataCloud, Geoapify/LocationIQ/OpenCage; research R1) y consecuencias (ubicación redondeada a ~1 km enviada a GeoNames desde la IP del backend y sin identificadores, credencial `GEONAMES_USERNAME`, cupo de 1 000/h y 10 000/día, dos llamadas en serie, alcance `cities1000` y 300 km). Justificar explícitamente el envío frente al Principio IV. Diagramas C4 en Mermaid: contexto (usuario, Chiflete, Open-Meteo, GeoNames), contenedores (navegador → Next.js → Spring Boot → Open-Meteo y GeoNames) y componentes del backend (nuevo puerto `NearbyPlaceFinder`, adaptador `adapter.out.geonames`, `CityCatalog.findById`). Enlazarlo desde `docs/adr/0001-arquitectura-inicial.md`
- [X] T003 [P] Capturar respuestas reales como fixtures (única tarea con red y con la cuenta; exportar `GEONAMES_USERNAME` solo en la terminal). En `backend/src/test/resources/geonames/`: `nearby-cordoba.json` (`findNearbyPlaceNameJSON?lat=-31.42&lng=-64.18&maxRows=1&cities=cities1000&radius=300`), `nearby-empty.json` (mismos parámetros con `lat=-45&lng=-50`: `{"geonames":[]}`), `error-radius.json` (con `radius=1000`: `status.value` 24), `error-invalid-user.json` (con un usuario inexistente: `status.value` 10, llega con HTTP 401) y `error-daily-limit.json` con el cuerpo observado el 2026-11-22 (`{"status":{"message":"the daily limit of 20000 credits for demo has been exceeded. …","value":18}}`, llega con HTTP 200). En `backend/src/test/resources/openmeteo/`: `get-cordoba.json` (`/v1/get?id=3860259&language=es&format=json`) y `get-not-found.json` (`id=999999999`: `{"reason":"Location ID not found.","error":true}` con HTTP 400). Documentar origen y fecha en `backend/src/test/resources/openmeteo/README.md` y en un `README.md` nuevo en `backend/src/test/resources/geonames/`. Comprobar con `grep -r "$GEONAMES_USERNAME" backend/` que el usuario no quedó en ningún archivo

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Configuración, dominio común, errores base, reenvío de POST en el frontend y backend simulado de E2E. Bloquea todas las historias.

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

### Backend

- [X] T004 Añadir a `backend/src/main/resources/application.yaml` las propiedades `chiflete.geonames.url: ${GEONAMES_URL:https://secure.geonames.org}` y `chiflete.geonames.username: ${GEONAMES_USERNAME:}` (vacío por defecto: el backend arranca sin credencial, research R4)
- [X] T005 [P] Añadir al servicio `backend` de `compose.yaml` las variables `GEONAMES_URL: ${GEONAMES_URL:-https://secure.geonames.org}` y `GEONAMES_USERNAME: ${GEONAMES_USERNAME:-}` (Compose lee el `.env` de la raíz, ignorado por `.gitignore` con `.env*`)
- [X] T006 Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/in/web/ApiExceptionHandlerTest.java` con un endpoint de prueba que recibe un `@RequestBody` JSON: un cuerpo mal formado que contiene un valor reconocible (p. ej. `{"latitude": -31.41666,`) devuelve `400` con cuerpo exactamente `{"code":"INVALID_REQUEST"}`, y la salida capturada (`OutputCaptureExtension`) no contiene `31.41666` (research R11)
- [X] T007 Añadir `HttpMessageNotReadableException` a las excepciones que `backend/src/main/java/ar/chiflete/weather/adapter/in/web/ApiExceptionHandler.java` responde con `400 INVALID_REQUEST`, sin registrar el mensaje de la excepción, para que pase T006
- [X] T008 [P] Prueba de dominio `backend/src/test/java/ar/chiflete/weather/domain/UserLocationTest.java`: `latitude` "Obligatorio, −90 a 90" y `longitude` "Obligatorio, −180 a 180" (data-model.md); al construirse redondea cada coordenada a 2 decimales con `Math.round(valor * 100) / 100.0` (-31.41666 → -31.42, -64.18333 → -64.18, -31.415 → -31.41, igual que `Math.round` de JavaScript); fuera de rango, `NaN` o infinito lanza `IllegalArgumentException` cuyo mensaje NO contiene los valores recibidos
- [X] T009 Implementar el record `backend/src/main/java/ar/chiflete/weather/domain/UserLocation.java` (`double latitude`, `double longitude`, redondeo y validación en el constructor compacto) para que pase T008
- [X] T010 [P] Prueba de dominio `backend/src/test/java/ar/chiflete/weather/domain/DistanceTest.java`: haversine con radio 6 371,0088 km redondeado a 1 decimal; de (-31.42, -64.18) a Córdoba (-31.40648, -64.18853) = 1.7 km; de Córdoba (-31.40648, -64.18853) a Buenos Aires (-34.61315, -58.37723) = 648.5 km; mismo punto = 0.0; simétrica
- [X] T011 Implementar `backend/src/main/java/ar/chiflete/weather/domain/Distance.java` (función estática `kilometers(lat1, lon1, lat2, lon2)` con 1 decimal) y el record `backend/src/main/java/ar/chiflete/weather/domain/NearestCity.java` (`City city`, `double distance` ≥ 0) para que pase T010
- [X] T012 Mover `backend/src/main/java/ar/chiflete/weather/adapter/out/openmeteo/ProviderCalls.java` a `backend/src/main/java/ar/chiflete/weather/adapter/out/ProviderCalls.java` (clase `public final`, mismo comportamiento) para reutilizarla desde el adaptador de GeoNames; actualizar los imports de `OpenMeteoCityCatalog` y `OpenMeteoWeatherProvider`. `ProviderFailuresTest` y `HexagonalArchitectureTest` deben seguir pasando

### Frontend

- [X] T013 Ampliar `frontend/tests/unit/lib/backend-client.test.ts`: `callBackend("NEAREST_CITY", "/api/v1/nearest-city", { method: "POST", body })` hace un `POST` con `content-type: application/json` y el cuerpo recibido, reenvía estado y cuerpo, conserva el corte a los 5 s y la traducción a `502`/`504`, y la línea de log tiene `operation: "NEAREST_CITY"` y NO contiene el cuerpo, la URL ni coordenadas
- [X] T014 Ampliar `frontend/src/lib/backend-client.ts` para que pase T013: tipo `Operation` con `"NEAREST_CITY"` y tercer parámetro opcional `init?: { method: "POST"; body: string }`; las llamadas existentes (`SEARCH`, `CURRENT_WEATHER`) no cambian
- [X] T015 [P] Añadir a `frontend/tests/e2e/mock-backend.mts` la ruta `POST /api/v1/nearest-city`, que lee el cuerpo JSON y responde según las coordenadas exactas, con cuerpos tipados con `satisfies` (`NearestCity` o `Error` de `components["schemas"]`): (-31.42, -64.18) → Córdoba de la lista `cities` con `distance: 1.7`; (-31.43, -64.19) → la misma respuesta tras 1,5 s de espera (para descartar la detección); (-32.95, -61.85) → Rosario con `distance: 120.3`; (-45, -50) → `404 {"code":"NO_CITY_FOUND"}`; (0, 0) → `502 {"code":"PROVIDER_UNAVAILABLE"}`; cualquier otra → `404 NO_CITY_FOUND`. Rosario ya obtiene clima con `defaultWeather`

**Checkpoint**: contrato generado, dominio común y reenvío listos.

---

## Phase 3: User Story 1 - Ver el clima de donde estoy sin escribir (Priority: P1) 🎯 MVP

**Goal**: con una pulsación y el permiso concedido, se ve el clima de la ciudad más cercana con su distancia, sin que la ubicación aparezca en logs, métricas ni almacenamiento.

**Independent Test**: E2E con el navegador situado en Córdoba (-31.4167, -64.1833): pulsar "Usar mi ubicación" y ver "Córdoba", sus siete datos, la hora de observación y "A 2 km de tu ubicación".

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T016 [P] [US1] Prueba del adaptador `backend/src/test/java/ar/chiflete/weather/adapter/out/geonames/GeoNamesNearbyPlaceFinderTest.java` con `MockRestServiceServer`: para `UserLocation(-31.42, -64.18)` y usuario `test-user` espera exactamente `GET /findNearbyPlaceNameJSON?lat=-31.42&lng=-64.18&maxRows=1&cities=cities1000&radius=300&username=test-user` y, con `nearby-cordoba.json`, devuelve el `geonameId` 3860259
- [X] T017 [P] [US1] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoCityCatalogTest.java`: `findById(3860259)` espera `GET /v1/get?id=3860259&language=es&format=json` y, con `get-cordoba.json`, devuelve `City(3860259, "Córdoba", "Provincia de Córdoba", "Argentina", -31.40648, -64.18853)`
- [X] T018 [P] [US1] Prueba del caso de uso `backend/src/test/java/ar/chiflete/weather/application/service/FindNearestCityServiceTest.java` con puertos falsos y `LogCapture`: con (-31.41666, -64.18333) el `NearbyPlaceFinder` recibe `UserLocation(-31.42, -64.18)`; el resultado es la ciudad de `CityCatalog.findById` con `distance` 1.7; se registra una línea con `operation=NEAREST_CITY`, `outcome=SUCCESS` y `durationMs`, y SIN claves ni valores de latitud, longitud, id de ciudad ni distancia (FR-020, FR-021)
- [X] T019 [P] [US1] Prueba de contrato `backend/src/test/java/ar/chiflete/weather/adapter/in/web/NearestCityContractTest.java` con el mismo enfoque que `CurrentWeatherContractTest` (MockMvc + validador OpenAPI sobre `contract/openapi.yaml`, caso de uso simulado): `POST /api/v1/nearest-city` con `{"latitude":-31.42,"longitude":-64.18}` → `200` válido contra `NearestCity`; latitud 91, campo ausente o JSON mal formado → `400 {"code":"INVALID_REQUEST"}`
- [X] T020 [P] [US1] Prueba de privacidad `backend/src/test/java/ar/chiflete/weather/observability/LocationPrivacyTest.java` (`@SpringBootTest`, `OutputCaptureExtension`, proveedores simulados como en `SearchPrivacyTest`, `chiflete.geonames.username=usuario-secreto-zz`): tras un `POST /api/v1/nearest-city` con (-31.41666, -64.18333), ni la salida capturada ni las etiquetas de `/actuator/metrics/http.server.requests` y `/actuator/metrics/http.client.requests` contienen `31.41666`, `64.18333`, `31.42`, `64.18` ni `usuario-secreto-zz` (FR-020, SC-005)
- [X] T021 [P] [US1] Prueba unitaria `frontend/tests/unit/lib/geolocation.test.ts` con `navigator.geolocation` e `isSecureContext` simulados: `isGeolocationAvailable()` es verdadero con contexto seguro y `navigator.geolocation`; `locate()` llama a `getCurrentPosition` con `{ enableHighAccuracy: false, timeout: 10000, maximumAge: 0 }` y resuelve `{ latitude: -31.42, longitude: -64.18 }` a partir de (-31.41666, -64.18333), redondeando con `Math.round(valor * 100) / 100` (FR-018)
- [X] T022 [P] [US1] Prueba del Route Handler `frontend/tests/unit/api/nearest-city-route.test.ts`: `POST /api/nearest-city` con `{"latitude":-31.42,"longitude":-64.18}` llama a `callBackend("NEAREST_CITY", "/api/v1/nearest-city", { method: "POST", body })` con ese JSON y devuelve su respuesta tal cual; un cuerpo que no es JSON responde `400 {"code":"INVALID_REQUEST"}` sin llamar al backend
- [X] T023 [P] [US1] Prueba de componente `frontend/tests/unit/components/LocateButton.test.tsx`: con la detección disponible muestra un botón "Usar mi ubicación" (nombre accesible aunque lleve icono, FR-025) que llama a `onLocate`; con `busy` está deshabilitado y muestra "Buscando tu ubicación…" con `role="status"`; con la detección no disponible no renderiza nada
- [X] T024 [P] [US1] Ampliar `frontend/tests/unit/lib/format.test.ts` y `frontend/tests/unit/components/CurrentWeatherCard.test.tsx`: `formatDistance(1.7)` → "A 2 km de tu ubicación", `formatDistance(120.3)` → "A 120 km de tu ubicación", `formatDistance(0.4)` → "A menos de 1 km de tu ubicación" (`distance < 1` → menos de 1 km; si no, `Math.round(distance)`, FR-011a); la tarjeta muestra ese texto solo cuando recibe `distance`
- [X] T025 [P] [US1] Ampliar `frontend/tests/unit/components/CitySearch.test.tsx`: cada cambio del texto llama a `onTextChange` (también por debajo de 3 caracteres)
- [X] T026 [P] [US1] E2E `frontend/tests/e2e/location.spec.ts` (todas las pruebas terminan con `expectMobileFriendly`): (a) con un `addInitScript` que cuenta las llamadas a `getCurrentPosition`, al cargar la página el contador es 0 y no hay peticiones a `/api/nearest-city` (FR-002, SC-006); (b) con `context.grantPermissions(["geolocation"])` y `context.setGeolocation({ latitude: -31.4167, longitude: -64.1833 })`, pulsar "Usar mi ubicación" muestra la región "Córdoba" con "A 2 km de tu ubicación"; la petición a `/api/nearest-city` es `POST` y su URL no contiene coordenadas; (c) "Actualizar" no hace una nueva petición a `/api/nearest-city` (FR-010); (d) buscar "rosario" y elegirlo quita la distancia; (e) con la ubicación (-31.4333, -64.1899), que el backend simulado demora, escribir "ros" en el cuadro antes de la respuesta hace que el clima de Córdoba no aparezca (FR-006); (f) tras el recorrido, `localStorage`, `sessionStorage` y `document.cookie` están vacíos (FR-019). Verificar que `setGeolocation`/`grantPermissions` funcionan contra el build standalone (plan, "Pendiente de verificar")

### Implementation for User Story 1

- [X] T027 [US1] Crear los puertos: `backend/src/main/java/ar/chiflete/weather/application/port/in/FindNearestCity.java` (`Optional<NearestCity> find(double latitude, double longitude)`), `backend/src/main/java/ar/chiflete/weather/application/port/out/NearbyPlaceFinder.java` (`OptionalLong nearest(UserLocation location)`) y el método `Optional<City> findById(long id)` en `backend/src/main/java/ar/chiflete/weather/application/port/out/CityCatalog.java`
- [X] T028 [P] [US1] Implementar `backend/src/main/java/ar/chiflete/weather/adapter/out/geonames/GeoNamesNearbyPlaceFinder.java` para que pase T016: plantilla `/findNearbyPlaceNameJSON?lat={lat}&lng={lng}&maxRows=1&cities=cities1000&radius=300&username={username}` con todos los valores como variables de plantilla (no aparecen en la etiqueta `uri`, research R2), lectura del primer `geonameId` (los demás campos se ignoran; `lat`, `lng` y `distance` llegan como texto) y llamada envuelta en `ProviderCalls`
- [X] T029 [P] [US1] Añadir `findById` a `backend/src/main/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoCityCatalog.java` para que pase T017, con plantilla `/v1/get?id={id}&language=es&format=json`, la respuesta plana (sin `results`) y un segundo `RestClient` recibido por constructor solo para esta llamada (tiempos cortos, T031); `search` sigue usando el cliente actual
- [X] T030 [US1] Implementar `backend/src/main/java/ar/chiflete/weather/application/service/FindNearestCityService.java` para que pase T018: crea `UserLocation`, pide el id a `NearbyPlaceFinder`, la ciudad a `CityCatalog.findById` y calcula `Distance` contra las coordenadas de esa ciudad; registra con `OperationLog.start(log, "NEAREST_CITY")` sin añadir ningún dato de contexto
- [X] T031 [US1] Crear `backend/src/main/java/ar/chiflete/weather/config/GeoNamesConfig.java` y ajustar `backend/src/main/java/ar/chiflete/weather/config/OpenMeteoConfig.java`: dos clientes clonados del `RestClient.Builder` autoconfigurado (para conservar `http.client.requests`) con 1,5 s de conexión y 2 s de lectura (research R5; verificado: en el cliente del JDK la conexión incluye el TLS y la lectura es el tope de toda la petición), uno con `chiflete.geonames.url` para `GeoNamesNearbyPlaceFinder` y otro con `chiflete.open-meteo.geocoding-url` para `OpenMeteoCityCatalog.findById`; bean `FindNearestCity`. Si `chiflete.geonames.username` está vacío, registrar al arrancar una advertencia sin valores. Verificar la API de Spring Boot 4.1 para fijar tiempos por cliente y si el tiempo de conexión incluye el TLS; anotar el resultado en `backend/README.md` (plan, "Pendiente de verificar")
- [X] T032 [US1] Implementar `findNearestCity` de la interfaz generada en `backend/src/main/java/ar/chiflete/weather/adapter/in/web/CitiesController.java` (`200` con `NearestCity` y `City` mapeada con el `toModel` existente) para que pasen T019 y T020
- [X] T033 [P] [US1] Añadir a `frontend/src/i18n/messages/es.json` las claves `location.use` ("Usar mi ubicación"), `location.locating` ("Buscando tu ubicación…"), `location.distancePrefix` ("A"), `location.distanceSuffix` ("de tu ubicación") y `location.distanceUnderOne` ("A menos de 1 km de tu ubicación")
- [X] T034 [P] [US1] Añadir `formatDistance(distance: number): string` a `frontend/src/lib/format.ts` (combina `location.distancePrefix`, `formatNumber(Math.round(distance))`, `unit.kilometers` y `location.distanceSuffix`; `location.distanceUnderOne` si `distance < 1`) para que pase la parte de T024
- [X] T035 [P] [US1] Crear `frontend/src/lib/geolocation.ts` para que pase T021: `isGeolocationAvailable()` (`window.isSecureContext && "geolocation" in navigator`), `useGeolocationAvailable()` con `useSyncExternalStore` e instantánea de servidor `false` (research R8) y `locate(): Promise<UserLocation>` con las opciones de T021 y el redondeo a 2 decimales
- [X] T036 [P] [US1] Crear `frontend/src/app/api/nearest-city/route.ts` (`export async function POST`) para que pase T022: parsea el JSON, lo tipa como `components["schemas"]["UserLocation"]` y lo reenvía con `callBackend`
- [X] T037 [P] [US1] Crear `frontend/src/components/LocateButton.tsx` para que pase T023 (≥ 44 × 44 px, `disabled` mientras `busy`, textos de `es.json`)
- [X] T038 [P] [US1] Añadir la prop opcional `distance?: number` a `frontend/src/components/CurrentWeatherCard.tsx` y mostrar `formatDistance(distance)` bajo la región, para que pase la parte de T024
- [X] T039 [P] [US1] Añadir la prop opcional `onTextChange?: (text: string) => void` a `frontend/src/components/CitySearch.tsx`, llamada en cada cambio, para que pase T025
- [X] T040 [US1] Integrar en `frontend/src/app/page.tsx`: `LocateButton` junto a `CitySearch`; estados de detección `idle | locating | resolving` (data-model.md); al pulsar, `locate()` → `POST /api/nearest-city` → `loadWeather(city)` de 001 guardando `distance` en el estado del clima; un contador de generación (`useRef`) descarta el resultado si `onTextChange` o `onSelect` ocurren mientras tanto (FR-006); elegir una ciudad de la búsqueda quita `distance`. Nada se guarda en el navegador. Debe pasar T026

**Checkpoint**: US1 funciona de punta a punta y es entregable como MVP.

---

## Phase 4: User Story 2 - Seguir pudiendo usar la aplicación si no comparto mi ubicación (Priority: P2)

**Goal**: ante permiso denegado, ubicación no disponible, tiempo agotado o falta de soporte, el usuario recibe un mensaje claro y la búsqueda escrita sigue funcionando.

**Independent Test**: E2E que sustituye `navigator.geolocation` para provocar cada error y comprueba el mensaje, la ausencia de clima y que escribir lo borra y busca con normalidad.

### Tests for User Story 2 ⚠️

- [X] T041 [P] [US2] Ampliar `frontend/tests/unit/lib/geolocation.test.ts`: `locate()` rechaza con `"denied"` ante `PERMISSION_DENIED` (1) y con `"unavailable"` ante `POSITION_UNAVAILABLE` (2) y `TIMEOUT` (3) (FR-012, FR-013, FR-004); `isGeolocationAvailable()` es falso sin `navigator.geolocation` o con `isSecureContext` falso (FR-003)
- [X] T042 [P] [US2] Prueba de componente `frontend/tests/unit/components/LocationMessage.test.tsx`: `kind="denied"` y `kind="unavailable"` muestran sus textos de `es.json`, ambos indicando que se puede buscar escribiendo, con `role="status"`
- [X] T043 [P] [US2] E2E `frontend/tests/e2e/location-errors.spec.ts` (todas con `expectMobileFriendly`; los errores se provocan con `addInitScript` que sustituye `navigator.geolocation.getCurrentPosition`, research R12): (a) código 1 → mensaje de permiso denegado y ninguna región de clima; pulsar otra vez → el mismo mensaje (US2, escenarios 1 y 2); (b) código 2 y código 3 → mensaje de ubicación no disponible; (c) tras cualquiera, escribir "cordoba" borra el mensaje y muestra 5 resultados (FR-017); (d) sin `navigator.geolocation` (`Object.defineProperty(navigator, "geolocation", { value: undefined })`) el botón "Usar mi ubicación" no existe y la búsqueda funciona (FR-003)

### Implementation for User Story 2

- [X] T044 [P] [US2] Añadir a `frontend/src/i18n/messages/es.json` `location.denied` ("No pudimos usar tu ubicación porque no diste permiso. Puedes buscar la ciudad escribiendo.") y `location.unavailable` ("No pudimos obtener tu ubicación. Puedes buscar la ciudad escribiendo.")
- [X] T045 [P] [US2] Traducir los errores en `frontend/src/lib/geolocation.ts` (1 → `"denied"`; 2 y 3 → `"unavailable"`) para que pase T041
- [X] T046 [P] [US2] Crear `frontend/src/components/LocationMessage.tsx` (`kind: "denied" | "unavailable"`) para que pase T042
- [X] T047 [US2] Integrar en `frontend/src/app/page.tsx` los estados `denied` y `unavailable`: muestran `LocationMessage` bajo el cuadro de búsqueda, sin clima; `onTextChange` los devuelve a `idle` y pulsar de nuevo reintenta (FR-016, FR-017). Debe pasar T043

**Checkpoint**: US1 y US2 funcionan de forma independiente.

---

## Phase 5: User Story 3 - Entender qué pasa si la ciudad está lejos o algo falla (Priority: P3)

**Goal**: la distancia se muestra también para ciudades lejanas; sin ninguna ciudad a 300 km o menos se informa; los fallos de GeoNames u Open-Meteo muestran "Error interno" y se puede reintentar.

**Independent Test**: E2E con una ubicación a 120 km de Rosario, otra en mar abierto y otra que provoca la caída del proveedor; pruebas del backend para cada código de error de GeoNames.

### Tests for User Story 3 ⚠️

- [X] T048 [P] [US3] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/out/geonames/GeoNamesNearbyPlaceFinderTest.java`: `nearby-empty.json` → vacío; `{"status":{"message":"no result","value":15}}` → vacío; `error-daily-limit.json` con `200`, `error-radius.json` con `200` y `error-invalid-user.json` con `401` → `ProviderUnavailableException` con `providerStatus` 18, 24 y 10; un `5xx` sin cuerpo `status` → `ProviderUnavailableException` sin `providerStatus`; tiempo de lectura agotado → `ProviderTimeoutException`; con usuario vacío lanza `ProviderUnavailableException` sin llamar al servidor (research R2, R4)
- [X] T049 [P] [US3] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoCityCatalogTest.java`: `findById` con `get-not-found.json` y `400` → `Optional.empty()`; otro `400`, un `500` o un cuerpo ilegible → `ProviderUnavailableException`
- [X] T050 [P] [US3] Ampliar `backend/src/test/java/ar/chiflete/weather/application/service/FindNearestCityServiceTest.java`: sin `geonameId` o con `findById` vacío → `Optional.empty()` y `outcome=NO_CITY`; `ProviderUnavailableException` con `providerStatus` 18 → se propaga y se registra `outcome=PROVIDER_ERROR` con `providerStatus=18`; `ProviderTimeoutException` → `outcome=TIMEOUT`. En ningún caso se registran coordenadas
- [X] T051 [P] [US3] Ampliar `backend/src/test/java/ar/chiflete/weather/adapter/in/web/NearestCityContractTest.java`: caso de uso vacío → `404 {"code":"NO_CITY_FOUND"}`; `ProviderUnavailableException` → `502 PROVIDER_UNAVAILABLE`; `ProviderTimeoutException` → `504 PROVIDER_TIMEOUT`; todas válidas contra el contrato
- [X] T052 [P] [US3] Ampliar `frontend/tests/unit/components/LocationMessage.test.tsx`: `kind="noCity"` muestra el texto de `location.noCity`
- [X] T053 [P] [US3] Ampliar `frontend/tests/e2e/location.spec.ts` (con `expectMobileFriendly`): (a) ubicación (-32.95, -61.85) → clima de Rosario con "A 120 km de tu ubicación" (US3, escenario 1); (b) (-45, -50) → mensaje de ninguna ciudad y ninguna región de clima (FR-011b); (c) (0, 0) → "Error interno" sin clima; cambiar con `setGeolocation` a Córdoba y pulsar de nuevo → clima normal (FR-014, FR-016)

### Implementation for User Story 3

- [X] T054 [US3] Añadir a `backend/src/main/java/ar/chiflete/weather/application/port/out/ProviderUnavailableException.java` un constructor con `int providerStatus` y el accesor `OptionalInt providerStatus()` (sigue sin mensaje ni causa), y hacer que `backend/src/main/java/ar/chiflete/weather/application/service/OperationLog.java` añada `providerStatus` a la línea cuando exista
- [X] T055 [US3] Interpretar `status` en `backend/src/main/java/ar/chiflete/weather/adapter/out/geonames/GeoNamesNearbyPlaceFinder.java` en toda respuesta, con cualquier estado HTTP (`15` o lista vacía → vacío; cualquier otro código → `ProviderUnavailableException(code)`), y no llamar si el usuario está vacío, para que pase T048
- [X] T056 [US3] En `backend/src/main/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoCityCatalog.java`, `findById` devuelve vacío ante `400` con `"reason":"Location ID not found."`, para que pase T049
- [X] T057 [US3] Completar `backend/src/main/java/ar/chiflete/weather/application/service/FindNearestCityService.java` (`NO_CITY`, `PROVIDER_ERROR` con `providerStatus`, `TIMEOUT`) para que pase T050
- [X] T058 [US3] Crear `backend/src/main/java/ar/chiflete/weather/adapter/in/web/NoCityFoundException.java`, lanzarla desde `CitiesController.findNearestCity` cuando el caso de uso devuelve vacío, y mapearla en `ApiExceptionHandler` a `404` con `Error` `NO_CITY_FOUND`, para que pase T051
- [X] T059 [P] [US3] Añadir `location.noCity` ("No encontramos ninguna ciudad cerca de tu ubicación. Puedes buscarla escribiendo.") a `frontend/src/i18n/messages/es.json` y `kind="noCity"` a `frontend/src/components/LocationMessage.tsx` para que pase T052
- [X] T060 [US3] Integrar en `frontend/src/app/page.tsx`: respuesta `404` de `/api/nearest-city` → estado `noCity` con `LocationMessage`; cualquier otra respuesta no 2xx o error de red → estado `error` con `ErrorMessage` ("Error interno") y sin clima; ambos se reintentan pulsando de nuevo y se borran al escribir. Debe pasar T053

**Checkpoint**: las tres historias funcionan de forma independiente.

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: métricas, documentación y verificación global contra la constitución y la quickstart.

- [X] T061 [P] Ampliar `backend/src/test/java/ar/chiflete/weather/observability/MetricsTest.java`: tras un `POST /api/v1/nearest-city`, `http.server.requests` tiene la serie `uri=/api/v1/nearest-city` y `http.client.requests` las plantillas de GeoNames y de `/v1/get?id={id}`; ninguna etiqueta contiene coordenadas ni el usuario de GeoNames (FR-022)
- [X] T062 [P] Actualizar `backend/README.md`: cuenta gratuita de GeoNames y habilitación de servicios web, `GEONAMES_USERNAME` y `GEONAMES_URL`, cupos (1 000/h, 10 000/día), códigos de error y cómo se registran, tiempos de 1,5 s de conexión y 2 s de tope, y "Verificado durante la implementación" con el resultado de cada punto pendiente del plan
- [X] T063 [P] Actualizar `frontend/README.md`: geolocalización solo en HTTPS o `localhost` (sin el botón en HTTP plano), estados de la detección, ruta `POST /api/nearest-city` y verificaciones de Next.js y Playwright
- [X] T064 [P] Actualizar `CLAUDE.md` (sección Arquitectura: la regla "una sola llamada al proveedor" pasa a tener la excepción de `nearest-city`, con dos llamadas de 1,5 s de conexión y 2 s de tope; el nuevo adaptador `adapter.out.geonames` y `GEONAMES_USERNAME`) y `docs/adr/0002-geocodificacion-inversa-geonames.md` con lo aprendido al implementar
- [X] T065 Ejecutar `make test` y comprobar que pasa por completo, de forma determinista, sin red y sin `GEONAMES_USERNAME` definido
- [ ] T066 Recorrer [quickstart.md](./quickstart.md) completo con `docker compose up --build` y la cuenta real en `.env`, incluidos los fallos de proveedores y la comprobación de que los logs no contienen coordenadas ni el usuario. **Parcial (2026-11-22)**: Docker Desktop no estaba activo, así que se recorrió con los mismos artefactos sin Docker (backend con `spring-boot:run` y el `.env`, frontend con `node .next/standalone/server.js`) contra GeoNames y Open-Meteo reales: casos de §3 por HTTP, los cuatro fallos de §5 y la privacidad de §6 (logs y métricas sin coordenadas, ciudad, distancia ni usuario). Este recorrido detectó y corrigió el tiempo de lectura (research R5). Falta repetirlo con `docker compose up --build` y los pasos manuales de §4 en el navegador

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 primero; T002 y T003 en paralelo con T001.
- **Foundational (Phase 2)**: depende de T001 y bloquea todas las historias. T007 tras T006; T009 tras T008; T011 tras T010; T014 tras T013. T015 depende de T001 (tipos generados).
- **User Stories (Phase 3+)**: dependen de Foundational.
  - US1 primero (MVP): crea el endpoint, el botón y la integración en la página.
  - US2 es solo de frontend y modifica `geolocation.ts` y `page.tsx` de US1.
  - US3 modifica el adaptador de GeoNames, `OpenMeteoCityCatalog`, el caso de uso, el controlador y `page.tsx` de US1. US2 y US3 son independientes entre sí (solo comparten `es.json`, `LocationMessage.tsx` y `page.tsx`).
- **Polish (Phase 6)**: depende de las historias que se quieran entregar.

### Within Each User Story

- Las pruebas se escriben primero y deben FALLAR antes de implementar (Principio II).
- Backend: puertos → adaptadores → caso de uso → configuración → controlador. Frontend: catálogo y utilidades → Route Handler → componentes → página.
- Cada tarea de implementación indica qué prueba debe pasar.

### Parallel Opportunities

- Setup: T002 y T003 en paralelo con T001.
- Foundational: T005, T008, T010 y T015 en paralelo; T012 y T013 en paralelo con ellas.
- US1: las pruebas T016–T026 en paralelo (archivos distintos); luego T028 y T029, y T033–T039 en paralelo.
- US2 (frontend) y la parte de backend de US3 (T048–T051, T054–T058) pueden hacerse en paralelo una vez cerrada US1.

---

## Parallel Example: User Story 1

```bash
# Pruebas de US1 en paralelo (deben fallar):
Task: "GeoNamesNearbyPlaceFinderTest en backend/src/test/java/ar/chiflete/weather/adapter/out/geonames/GeoNamesNearbyPlaceFinderTest.java"
Task: "FindNearestCityServiceTest en backend/src/test/java/ar/chiflete/weather/application/service/FindNearestCityServiceTest.java"
Task: "NearestCityContractTest en backend/src/test/java/ar/chiflete/weather/adapter/in/web/NearestCityContractTest.java"
Task: "LocationPrivacyTest en backend/src/test/java/ar/chiflete/weather/observability/LocationPrivacyTest.java"
Task: "geolocation.test.ts en frontend/tests/unit/lib/geolocation.test.ts"
Task: "LocateButton.test.tsx en frontend/tests/unit/components/LocateButton.test.tsx"

# Implementación en paralelo cuando sus pruebas fallan:
Task: "GeoNamesNearbyPlaceFinder en backend/src/main/java/ar/chiflete/weather/adapter/out/geonames/GeoNamesNearbyPlaceFinder.java"
Task: "findById en backend/src/main/java/ar/chiflete/weather/adapter/out/openmeteo/OpenMeteoCityCatalog.java"
Task: "geolocation.ts en frontend/src/lib/geolocation.ts"
Task: "Route Handler en frontend/src/app/api/nearest-city/route.ts"
Task: "LocateButton en frontend/src/components/LocateButton.tsx"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1: Setup (contrato, ADR, fixtures reales).
2. Phase 2: Foundational.
3. Phase 3: User Story 1.
4. **STOP and VALIDATE**: `make test` y quickstart §1–§4 (escenarios 1 a 6).
5. Demo local con `docker compose up --build` y la cuenta de GeoNames en `.env`.

### Incremental Delivery

1. Setup + Foundational → base lista.
2. US1 → clima por ubicación con distancia (MVP).
3. US2 → permiso denegado, ubicación no disponible y sin soporte.
4. US3 → ciudades lejanas, ninguna ciudad y fallos de proveedores.
5. Polish → métricas, documentación y quickstart completa.

---

## Notes

- [P] tasks = different files, no dependencies
- [Story] label maps task to specific user story for traceability
- Verificar que cada prueba falla antes de implementar (Principio II)
- Ningún texto visible fuera de `es.json` (Principio VIII); ningún secreto en el repositorio, en particular el usuario de GeoNames (Principio IV); ninguna coordenada del usuario en logs, métricas, errores ni almacenamiento del navegador (Principio V, FR-019, FR-020)
- Si una tarea necesita una dependencia no justificada en plan.md, se actualiza primero el plan (Principio VI)
- Commit after each task or logical group, citando la funcionalidad y la fase o historia, p. ej. `feat: show weather for the user's location (002, US1)`
