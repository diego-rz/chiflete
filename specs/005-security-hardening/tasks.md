---

description: "Task list for feature 005-security-hardening"
---

# Tasks: Endurecimiento del servicio

**Input**: Design documents from `specs/005-security-hardening/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/openapi.yaml](./contracts/openapi.yaml), [quickstart.md](./quickstart.md)

**Tests**: SE INCLUYEN (Principio II). En cada historia, las tareas marcadas **[ACEPTACIÓN]** o **[CONTRATO]** van primero, las escribe `sdd-test-designer` y DEBEN fallar antes de implementar, salvo las aserciones que fijan un comportamiento que ya se cumple, que se señalan en la tarea. Las pruebas unitarias se escriben junto a su implementación, también antes que el código.

**Organization**: una fase por historia, en el orden del plan. US1 se divide en dos fases, backend y frontend.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: archivos distintos y sin dependencias pendientes dentro de la fase.
- **[Story]**: historia a la que pertenece.

## Convenciones

- Backend: `backend/src/main/java/ar/chiflete/weather/` se abrevia `main/` y `backend/src/test/java/ar/chiflete/weather/`, `test/`. Frontend: rutas desde `frontend/`.
- Cada prueba de aceptación cita en la misma línea la funcionalidad y el requisito: `(005, FR-009)`.
- Sin red. Proveedores simulados con `MockRestServiceServer` o un `HttpServer` local; tiempo, con un `Clock` de pruebas que avanza (`test/support/MutableClock.java`) o con los temporizadores falsos de Vitest.
- **Estado compartido**: los topes, las pausas y las respuestas guardadas viven en beans, y Spring reutiliza el contexto entre clases de prueba. Cada clase usa ciudades propias o avanza su reloj más de 24 horas entre pruebas.
- Las pruebas de 001 a 004 conservan lo que afirman. Solo se adaptan constructores, tiempos de espera y lo que enumera SC-010.
- Ningún archivo versionado contiene credenciales, ni se describe en él el comportamiento anterior como un fallo.
- La batería exige **Node 24** en el `PATH` (`node -v`); con otra versión hay pruebas que no arrancan.
- **Métodos** (tabla de research R6): HEAD acompaña a GET y OPTIONS se responde con el `Allow` real en las rutas publicadas de la API y del backend; en la página, OPTIONS da 405. "Método no admitido" es cualquier otro de los registrados.
- Antes de escribir código de Next.js, consultar `frontend/node_modules/next/dist/docs/`.
- Cada fase termina con `make test` en verde y con la documentación de lo que cambia.

---

## Phase 1: Setup

**Purpose**: contrato 1.4.0, fixtures y ADR aceptados.

- [X] T001 Copiar `specs/005-security-hardening/contracts/openapi.yaml` a `contract/openapi.yaml` y ejecutar `make generate`. Cubre FR-010, FR-029 y FR-074. **Terminado**: versión 1.4.0 con `SERVICE_BUSY`, 503 en las cuatro operaciones, 413 y 415 en `nearest-city`, formato de las coordenadas y antigüedad de hasta 5 minutos; `make test` en verde sin tocar código.
- [X] T002 [P] Crear las fixtures `backend/src/test/resources/openmeteo/error-429-{minutely,hourly,daily,concurrent}.json` y `backend/src/test/resources/geonames/error-{hourly,weekly}-limit.json`, derivadas de las fuentes de research R2, **sin llamar a los proveedores**. Documentarlas como derivadas, con las cabeceras que las acompañan, en el `README.md` de cada carpeta. Prepara FR-005. **Terminado**: mismo formato que `error-400.json` y `error-daily-limit.json`.
- [X] T003 [P] Pasar a "Aceptado" `docs/adr/0005-uso-acotado-de-proveedores.md` y `docs/adr/0006-guarda-de-peticiones-del-frontend.md`, y enlazarlos desde "Ampliado por" de `docs/adr/0001-arquitectura-inicial.md` y desde `docs/adr/0002-geocodificacion-inversa-geonames.md`. Cubre FR-057. **Terminado**: enlaces en ambos sentidos.

---

## Phase 2: US1 backend - Topes, pausa y respuesta de saturación (P1, MVP)

**Goal**: el backend nunca pasa de los topes, respeta la pausa y responde `503 SERVICE_BUSY`.

**Independent Test**: topes pequeños, proveedor simulado y reloj controlado; se cuentan las llamadas.

### Pruebas de aceptación y de contrato

- [X] T004 [P] [US1] **[ACEPTACIÓN]** `test/config/LimitsConfigurationTest.java`, con `ApplicationContextRunner`: valores por defecto 480, 4 000 y 8 000 de Open-Meteo, 800 y 8 000 de GeoNames; cada uno se cambia por su variable (FR-003); con 0, negativo, vacío, decimal o texto no arranca y el mensaje nombra la propiedad (FR-004).
- [X] T005 [P] [US1] **[ACEPTACIÓN]** `test/usage/ProviderLimitsAcceptanceTest.java` (y `test/support/MutableClock.java`), aplicación completa, proveedor `HttpServer` que cuenta llamadas:
  - demanda de 10 veces el tope, secuencial y con hilos simultáneos: ningún período móvil lo supera, sumando búsqueda, clima, pronóstico y ubicación (FR-001, FR-002, SC-001);
  - el proveedor simulado **avanza el reloj 2 s dentro de la llamada a GeoNames** y hasta 4 s en las directas: con las identificaciones que caben en el tope, llamadas directas hasta llenarlo y demanda continua al cumplirse los 60 s, las llamadas recibidas por Open-Meteo en cualquier período de 60 s no pasan del tope, contadas al empezar y al terminar (FR-001, SC-001);
  - tras éxitos, fallos, tiempos agotados y ubicaciones sin ciudad, al pasar el período vuelve a admitirse el tope completo: ningún consumo queda retenido (FR-008);
  - cupo agotado: pausa de 60 s solo para el aviso por minuto y de 15 min para el resto, incluidos los códigos 18, 19 y 20 de GeoNames, y nueva pausa si se repite (FR-005);
  - GeoNames en pausa: búsqueda, clima y pronóstico funcionan (FR-006); cualquiera de los dos saturado: `nearest-city` no llama a ninguno (FR-007);
  - al terminar el período o la pausa se atiende sin intervención (FR-008); una petición inválida no consume; una llamada fallida sí; sin `GEONAMES_USERNAME`, `nearest-city` responde siempre 502 y no consume, también tras más peticiones que el tope;
  - el rechazo se responde en menos de 500 ms (SC-003).
- [X] T006 [P] [US1] **[CONTRATO]** `test/adapter/in/web/ServiceBusyContractTest.java`: las cuatro operaciones saturadas responden 503 y `{"code":"SERVICE_BUSY"}`, válido según `contract/openapi.yaml`, por tope y por cupo agotado (FR-009) y con la respuesta 503 declarada en las cuatro operaciones (FR-010).
- [X] T007 [P] [US1] **[ACEPTACIÓN]** `test/observability/BusyObservabilityTest.java`: el registro del rechazo lleva `SERVICE_BUSY`, proveedor y motivo (FR-054); `chiflete.requests.busy` aumenta en uno por petición y por combinación, y existe con 0 al arrancar (FR-055); con texto buscado, ubicación, credencial y cabeceras `X-Forwarded-For` y `Forwarded` conocidas, ninguna aparece en registros, métricas ni cuerpos (FR-053, SC-009). Añadir a `test/architecture/` una comprobación del código de los dos componentes: ningún uso de la dirección del cliente ni de esas cabeceras (FR-076; ya se cumple).

### Implementación

- [X] T008 [US1] `main/application/port/out/{Provider,BusyReason,ProviderBusyException,ProviderQuotaExhaustedException}.java`, `main/application/service/{ProviderLimits,ProviderGate}.java` según data-model, con `test/application/service/ProviderGateTest.java` escrita antes: bordes del período (59,999 s y 60 s), todo o nada con dos proveedores, final de pausa más lejano, llamada fuera del cerrojo, concurrencia; **el consumo en curso no caduca y su período empieza al terminar la llamada**, con el reloj avanzando entre GeoNames y Open-Meteo; toda reserva se cierra con éxito, excepción, `Error`, pausa intermedia o sin llegar a llamar, y cerrar dos veces no cambia nada; reloj que retrocede. Cubre FR-001, FR-002, FR-005, FR-007 y FR-008. **Terminado**: sin Spring; `HexagonalArchitectureTest` en verde; uso con `try-with-resources` (research R1).
- [X] T009 [P] [US1] Señalar el cupo agotado según la tabla de research R2 en `main/adapter/out/ProviderCalls.java`, `main/adapter/out/openmeteo/*` y `main/adapter/out/geonames/GeoNamesNearbyPlaceFinder.java`. Antes, los casos en `ProviderFailuresTest` y `GeoNamesNearbyPlaceFinderTest`, incluido "demasiadas peticiones simultáneas", que sigue dando 502. Cubre FR-005 y FR-053. **Terminado**: el texto del proveedor no llega a ninguna excepción ni registro.
- [X] T010 [US1] `main/config/{LimitsProperties,LimitsConfig}.java` y `backend/src/main/resources/application.yaml` con las propiedades y variables de research R4, y las cinco variables en `compose.yaml` con `${VAR:-valor}`. Cubre FR-003 y FR-004. **Terminado**: T004 en verde, también con un valor no numérico.
- [X] T011 [US1] Usar `ProviderGate` en los cuatro servicios de `main/application/service/`, en el orden validar → topes → proveedor, con la reserva conjunta en `FindNearestCityService`, que antes comprueba `NearbyPlaceFinder.isConfigured()` (nuevo en el puerto y en `GeoNamesNearbyPlaceFinder`) y responde 502 sin reservar si falta la credencial; puerto `main/application/port/out/UsageMetrics.java` y `main/adapter/out/metrics/MicrometerUsageMetrics.java`; proveedor y motivo en `OperationLog`; `ProviderBusyException` → 503 en `main/adapter/in/web/ApiExceptionHandler.java`; beans en `main/config/`. Pruebas unitarias antes, en los `*ServiceTest` y `ApiExceptionHandlerTest`. Cubre FR-006, FR-007, FR-009, FR-054 y FR-055.
- [X] T012 [US1] Adaptar las pruebas de 002 que esperan 502 con cupo agotado (`NearestCityContractTest`, `FindNearestCityServiceTest`, `GeoNamesNearbyPlaceFinderTest`) a FR-009; la cobertura del 502 se conserva con otro código de GeoNames.
- [X] T013 [P] [US1] Documentar: `docs/adr/0002-geocodificacion-inversa-geonames.md` y `backend/README.md` con el cupo en créditos y su equivalencia (1 000 por hora = 333 identificaciones; tope de 800 = 266; 10 000 por día = 3 333; tope de 8 000 = 2 666) (FR-058); variables, pausa, `SERVICE_BUSY`, métrica y registro en `backend/README.md` (FR-059); los puntos de uso de proveedores de `CLAUDE.md`.
- [X] T014 [US1] Cerrar la fase: `make test` en verde con las pruebas de T004 a T007.

**Checkpoint**: el backend protege los cupos. El frontend actual muestra su error habitual ante el 503.

---

## Phase 3: US1 frontend - Mensaje, espera y cancelación (P1, MVP)

**Goal**: la pantalla explica la saturación, busca tras 300 ms de pausa y cancela lo abandonado.

**Independent Test**: backend simulado que responde 503 en ciudades concretas.

### Pruebas de aceptación

- [X] T015 [US1] Ampliar `tests/e2e/mock-backend.mts` con ciudades que no use otra prueba: una cuya búsqueda responde 503, una con la segunda tanda saturada, una con clima y pronóstico saturados, una con solo el pronóstico saturado y una ubicación saturada; un contador de peticiones recibidas y una respuesta lenta que anota si se cancela. Tipos con `satisfies`.
- [X] T016 [US1] **[ACEPTACIÓN]** `tests/e2e/service-busy.spec.ts`: el mensaje literal aparece en la búsqueda, en "Ver más resultados" con la lista conservada, en la ubicación, en la ficha y en el pronóstico (FR-014); siguen "Actualizar", "Reintentar", el botón de ubicación y la siguiente búsqueda (FR-015); sin acción de la persona no hay más peticiones (FR-016); `role="alert"` como el error al que sustituye (FR-018); `expectMobileFriendly` a 320 px en cada lugar (FR-019); un 502, un 504 y un 503 sin ese código muestran el error de siempre (SC-002).
- [X] T017 [P] [US1] **[ACEPTACIÓN]** `tests/unit/components/CitySearch.debounce.test.tsx`, con temporizadores falsos: 10 letras con menos de 300 ms entre ellas producen una búsqueda con el texto final (FR-012, SC-004); la lista anterior desaparece y la carga aparece desde el cambio; con menos de 3 caracteres antes de los 300 ms no hay búsqueda; "Ver más resultados" no espera. En `tests/unit/components/ErrorMessage.test.tsx`, el texto sale de `error.busy` de `es.json` (FR-017).
- [X] T018 [P] [US1] **[ACEPTACIÓN]** `tests/unit/api/cancellation.test.ts` y un caso E2E en `tests/e2e/service-busy.spec.ts`: si el cliente abandona, se aborta la llamada al backend en las cuatro rutas (FR-011) y se registra `CANCELLED` con nivel informativo, no fallo ni tiempo agotado (FR-056); `SERVICE_BUSY` se registra como tal (FR-054).

### Implementación

- [X] T019 [US1] `src/lib/backend-client.ts`: señal opcional combinada con `AbortSignal.any`, resultados `CANCELLED` y `SERVICE_BUSY`; las cuatro rutas de `src/app/api/*/route.ts` pasan `request.signal`. Ampliar antes `tests/unit/lib/backend-client.test.ts` sin cambiar sus casos. Cubre FR-011, FR-054 y FR-056.
- [X] T020 [US1] `src/lib/api-error.ts` (`ApiError`, `failureKind` y el ayudante de `fetch`) con `tests/unit/lib/api-error.test.ts` antes; `src/lib/use-latest-request.ts` entrega el error a `onError`. Cubre FR-014. **Terminado**: "saturado" solo con 503 y `SERVICE_BUSY`.
- [X] T021 [US1] `error.busy` en `src/i18n/messages/es.json` ("El servicio está saturado. Inténtalo de nuevo más tarde."), `kind` en `src/components/ErrorMessage.tsx` y en los estados de `src/app/page.tsx`, `CitySearch`, `CityResultList`, `LoadMoreButton`, `WeatherScene`, `CurrentWeatherCard` y `DailyForecast`. Pruebas de componente antes. Cubre FR-014 a FR-019. **Terminado**: T016 en verde.
- [X] T022 [US1] Espera cancelable de 300 ms en `src/components/CitySearch.tsx`, dentro de `run`, con "cargando" desde el cambio. Adaptar solo los tiempos de las pruebas existentes de búsqueda. Cubre FR-012. **Terminado**: T017 en verde.
- [X] T023 [US1] Documentar el mensaje, la espera, la cancelación y los resultados nuevos en `frontend/README.md` (FR-059) y cerrar la fase con `make test` en verde.

**Checkpoint**: US1 completa. Primer incremento entregable.

---

## Phase 4: US2 - Las peticiones con contenido están acotadas (P1)

**Goal**: la operación de ubicación acepta solo JSON de 1024 bytes como máximo.

**Independent Test**: contenidos a ambos lados del límite, con y sin tamaño declarado.

- [X] T024 [P] [US2] **[CONTRATO]** `test/adapter/in/web/BoundedContentContractTest.java`, servidor HTTP real y sockets: 1024 bytes se aceptan por tamaño; 1025 declarados y sin enviar → 413 en menos de 1 s (FR-020, FR-021); por partes, 413 con la lectura detenida y los bytes aceptados acotados aunque se ofrezcan 300 MB (SC-005); otro tipo o ninguno → 415, y con juego de caracteres se acepta (FR-022); 413 y 415 declarados en `contract/openapi.yaml` y cuerpos válidos según él (FR-028, FR-029); ningún proveedor recibe llamadas (FR-026); una ubicación válida responde igual que antes.
- [X] T025 [P] [US2] **[ACEPTACIÓN]** Los mismos casos en el frontend: `tests/unit/api/nearest-city-route.test.ts` y `tests/e2e/bounded-content.spec.ts` con `node:net` contra el build (FR-020, FR-021, FR-022), comprobando que el backend simulado no recibe nada (FR-026).
- [X] T026 [US2] `main/adapter/in/web/RequestLimits.java` (interceptor para el tamaño declarado y `RequestBodyAdvice` para la lectura acotada), registro en `main/config/WebConfig.java` y 413 y 415 en `ApiExceptionHandler`. Cubre FR-020 a FR-022, FR-026 y FR-028. Orden y detalle en research R8.
- [X] T027 [US2] `src/lib/api-responses.ts` (respuesta de rechazo con el tipo `Error` del contrato) y `src/app/api/nearest-city/route.ts`: tipo → tamaño declarado → lectura acotada y cancelada al pasar del límite. Cubre FR-020 a FR-022, FR-026 y FR-028.
- [X] T028 [US2] Documentar los límites y los estados 413 y 415 en `backend/README.md` y `frontend/README.md`, y cerrar la fase con `make test` en verde.

**Checkpoint**: las dos historias P1 están completas.

---

## Phase 5: US3 - Las peticiones no previstas reciben una respuesta coherente (P2)

**Goal**: errores de cliente conformes al contrato y sin señales internas falsas.

**Independent Test**: una tabla de peticiones incorrectas contra cada componente.

### Pruebas de aceptación y de contrato

- [X] T029 [US3] **[CONTRATO]** `test/adapter/in/web/UnexpectedRequestsContractTest.java`, servidor HTTP real, tabla de casos; en todos, cuerpo `INVALID_REQUEST` o ninguno (FR-028), cero llamadas a proveedores (FR-026), ningún registro de error ni contenido de la petición en el registro (FR-030, SC-006):
  - coordenadas ausentes, vacías, fuera de rango, con exponente, espacios, sufijos o sin dígitos a un lado del punto → 400; `%2B1.5`, `0`, `±90` y `±180` se aceptan, y `+1.5` sin codificar es un espacio y da 400: se valida el valor decodificado (FR-023);
  - posición de inicio vacía, negativa, 100, enorme o no entera → 400; omitida vale 0 y 99 se acepta (FR-024);
  - `null`, lista, texto, objeto vacío, números como texto, fuera de rango y JSON ilegible → 400; `1e1` se acepta (FR-025);
  - rutas no publicadas → 404 con cualquier método, incluido OPTIONS; en las publicadas, HEAD como GET, OPTIONS → 200 con `Allow: GET,HEAD,OPTIONS` o, en `nearest-city`, `POST,OPTIONS`, en cualquier orden, y el resto de métodos registrados → 405, también con otro formato pedido; formato no ofrecido → 406 sin cuerpo (FR-027);
  - consulta con codificación no válida → 400 en las cuatro operaciones (FR-079);
  - combinaciones de motivos, en el orden 404, 405, 415, 406, 413, 400 y 503, incluido un contenido de más de 1024 bytes enviado por partes junto con una consulta mal codificada → 413 (FR-080);
  - contenido declarado y no enviado, o de 300 MB por partes, en rutas y operaciones que no lo aceptan: se responde sin esperarlo y con los bytes aceptados acotados (FR-081, SC-005).
- [X] T030 [US3] **[ACEPTACIÓN]** `tests/e2e/unexpected-requests.spec.ts`, con `node:http` y `node:net` contra el build; el backend simulado no recibe ninguna de las rechazadas por el frontend y el servidor no registra errores (FR-026, FR-030):
  - en `/api/*`, los mismos valores, contenidos, codificaciones y combinaciones que T029, salvo el 406, que solo da el backend (FR-023, FR-024, FR-025, FR-028, FR-079, FR-080). El formato de los parámetros lo rechaza el backend: aquí se comprueba que se reenvían sin cambiar;
  - métodos (FR-027): OPTIONS → 204 con `Allow: GET, HEAD, OPTIONS` o, en `nearest-city`, `OPTIONS, POST`; HEAD como GET y, en `nearest-city`, 405; el resto de métodos registrados → 405 con el mismo `Allow`;
  - página y recursos estáticos: GET y HEAD se atienden y todos los demás, también OPTIONS, → 405; una ruta desconocida → 404, y en `/api/`, 404 con el cuerpo del contrato con cualquier método, con barra final o con el camino mal codificado (FR-027);
  - la cabecera interna de la guarda enviada por el cliente no tiene efecto;
  - contenido en rutas y métodos que no lo aceptan (FR-081, SC-005; research R8): con el tamaño declarado y nada enviado, respuesta en menos de 1 s; con 300 MB y con 1,2 GB enviados por la misma conexión a un servidor propio de la prueba, tras un envío previo de 300 MB que no se mide (el arranque también sube la memoria), la respuesta llega antes de terminar el envío y el pico de memoria residente (`ps -o rss=`) con 1,2 GB no supera en más de 50 MB al de 300 MB. No se exige un máximo de bytes recibidos.

### Implementación

- [X] T031 [P] [US3] `main/domain/CitySearchQuery.java`: `0 ≤ offset ≤ 99` antes de sumar, con su prueba unitaria antes (incluye `Integer.MAX_VALUE`). Cubre FR-024.
- [X] T032 [US3] Ampliar `RequestLimits` con el formato de los parámetros en crudo y la codificación, después del tamaño; crear `main/adapter/in/web/{ApiErrorController,RequestGuardFilter}.java` y registrar el filtro en `WebConfig` con las rutas `PATH_*` generadas; ampliar `ApiExceptionHandler`. Cubre FR-023 a FR-028 y FR-079 a FR-081. Detalle en research R9.
- [X] T033 [US3] `backend/src/main/resources/application.yaml`: `spring.web.error.*` en lugar de `server.error.*`, sin recursos estáticos, sin conversión de textos a números y sin el aviso de ruta no encontrada. Cubre FR-025, FR-027, FR-030 y FR-053.
- [X] T034 [US3] `src/lib/request-guard.ts`, `src/instrumentation.ts` y `src/instrumentation-node.ts` según research R6 (método, camino, barra final y marca de consulta), con `tests/unit/lib/request-guard.test.ts` antes. La guarda **nunca lanza**: con una petición sin URL, una respuesta que rechaza cabeceras o un mensaje inesperado, la prueba comprueba que no hay excepción y que se registra una línea estructurada sin datos de la petición. Cubre FR-027 y FR-079. **Terminado**: `npm run build` sin avisos; la parte de T030 sobre la guarda, en verde.
- [X] T035 [US3] `src/app/api/[[...path]]/route.ts` (404 del contrato) y las cuatro rutas de `src/app/api/*/route.ts`: `OPTIONS` propio (204) y métodos no admitidos (405), ambos con el `Allow` real de la tabla de research R6, 400 con la marca de consulta, parámetros reenviados como texto sin `Number()`, y validación de la forma y el rango del contenido en `nearest-city`. Pruebas unitarias de ruta antes. Cubre FR-023 a FR-028, FR-079 y FR-080.
- [X] T036 [US3] Documentar el orden de los rechazos, la guarda y las particularidades verificadas en `backend/README.md` y `frontend/README.md`, y cerrar la fase con `make test` en verde.

**Checkpoint**: ninguna petición incorrecta produce un 5xx.

---

## Phase 6: US4 - El navegador aplica protecciones a la página (P2)

**Goal**: protecciones en todas las respuestas, sin cambios de uso.

**Independent Test**: cabeceras por tipo de respuesta y recorrido completo sin avisos.

- [X] T037 [US4] **[ACEPTACIÓN]** `tests/e2e/browser-protections.spec.ts`: en la página, un recurso estático, la API, un 400, un 404 de página y de API, un 405, un 413 y una redirección, los valores exactos de research R7 (FR-031, FR-032, FR-033, FR-034, FR-035, FR-036, FR-038) y ninguna cabecera de producto (FR-037); otro origen no puede mostrar la página en un marco (FR-032); la única relajación es la de los scripts en línea (FR-039).
- [X] T038 [US4] **[ACEPTACIÓN]** `tests/e2e/policy.ts`, que hace fallar la prueba ante un evento `securitypolicyviolation`, usado en los recorridos existentes de 001 a 004 en tema claro y oscuro (FR-031, SC-007). No cambia lo que afirman.
- [X] T039 [P] [US4] **[CONTRATO]** Añadir a `UnexpectedRequestsContractTest` que ninguna respuesta del backend lleva cabeceras de producto (FR-037; ya se cumple).
- [X] T040 [US4] `src/lib/security-headers.ts`, usado por `request-guard.ts` y por `headers()` de `next.config.ts`; además `poweredByHeader: false` e `images.unoptimized: true`. Prueba unitaria antes: `'unsafe-eval'` solo en desarrollo. Cubre FR-031 a FR-039.
- [X] T041 [US4] `src/components/WeatherScene.tsx` y `src/app/globals.css`: la escena neutra toma sus valores de una clase con `var(--background)` y sin `style` en el HTML del servidor. Ampliar antes `WeatherScene.test.tsx`. Cubre FR-031 y FR-039. **Terminado**: mismos colores calculados que antes.
- [X] T042 [US4] Documentar las cabeceras, la relajación y cómo añadir un origen en `frontend/README.md`, y cerrar la fase con `make test` en verde.

**Checkpoint**: 001 a 004 funcionan con la política activa.

---

## Phase 7: US5 - La información operativa está separada de la API (P2)

**Goal**: salud y métricas en el puerto 8081.

**Independent Test**: los dos puertos con el backend en marcha.

- [X] T043 [US5] **[ACEPTACIÓN]** `test/observability/OperationsAccessTest.java`, con los dos puertos aleatorios: salud y métricas responden 404 en el de la API (FR-041) y, en el de operación, con el contenido de antes y la salud sin detalles (FR-040, FR-042); allí, cualquier otra ruta, incluido el índice, → 404 y otro método → 405 (FR-027), sin la ruta en el cuerpo, sin interpretar contenido (FR-081) y sin cabeceras de producto (FR-037). En `test/build/LocalEnvironmentTest.java`, que lee `compose.yaml`: solo se publica el 3000 (FR-043) y la salud del backend se consulta en el 8081.
- [X] T044 [US5] `application.yaml` (`management.server.port: ${MANAGEMENT_PORT:8081}`, sin índice), `main/config/ManagementWebConfig.java` y `backend/src/main/resources/META-INF/spring/org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration.imports` según research R11; `healthcheck` del backend en `compose.yaml`. Cubre FR-040 a FR-043. Adaptar las pruebas existentes solo si consultan Actuator por el puerto de la API.
- [X] T045 [US5] Documentar el acceso de operación y `MANAGEMENT_PORT` en `backend/README.md`, `CLAUDE.md` y `security/profile.md` (puertos), y cerrar la fase con `make test` en verde. Cubre FR-059.

**Checkpoint**: la API se puede enrutar sin información operativa.

---

## Phase 8: US8 - Las consultas repetidas de una ciudad no gastan cupo (P2)

**Goal**: clima y pronóstico de una ciudad reutilizados durante 5 minutos.

**Independent Test**: proveedor simulado y reloj controlado.

### Pruebas de aceptación y de contrato

- [ ] T046 [US8] **[ACEPTACIÓN]** `test/usage/SavedResponsesAcceptanceTest.java`, aplicación completa con `MutableClock`:
  - 100 consultas en menos de 5 minutos, una llamada, para el clima y para el pronóstico (FR-013, SC-011); a los 5 minutos exactos se vuelve a pedir y servir no prolonga (FR-061, SC-012);
  - clave por tipo y valor numérico: `1`, `1.0` y `%2B1` coinciden, `-0` y `0` también, y una diferencia mínima no (FR-060);
  - búsqueda y ubicación llaman siempre (FR-062); tras un fallo, un tiempo agotado o un rechazo se vuelve a llamar (FR-063);
  - 10 000 ciudades, con topes altos configurados, dejan 1 000 por tipo y se descarta la obtenida hace más tiempo (FR-064, SC-013);
  - con el proveedor saturado, en pausa o caído se sirve la guardada, que no consume (FR-065); clima guardado sin pronóstico: 200 y 503 (escenario 8);
  - cambio de día en la ciudad, en zonas a ambos lados de UTC: se vuelve a pedir (FR-066);
  - una observación que pasa de 2 horas mientras está guardada sale marcada (FR-067) con su hora original (FR-068).
- [ ] T047 [P] [US8] **[ACEPTACIÓN]** `test/observability/SavedResponsesObservabilityTest.java`: `saved` en el registro de clima y pronóstico (FR-072); `chiflete.responses` por dato y origen, sin coordenadas ni nombres (FR-073); lo guardado no contiene texto buscado, ubicación ni forma de saber quién consultó (FR-070). Ampliar `LocationPrivacyTest` y `ForecastPrivacyTest` con una segunda consulta servida de lo guardado (FR-053).
- [ ] T048 [P] [US8] **[CONTRATO]** `Cache-Control: no-store` en éxitos y errores de las operaciones de los dos componentes (FR-071): `test/adapter/in/web/NoStoreContractTest.java` y `tests/e2e/browser-protections.spec.ts`.
- [ ] T049 [P] [US8] **[ACEPTACIÓN]** `tests/e2e/saved-weather.spec.ts`: "Actualizar" y "Reintentar" aceptan la misma observación y muestran su hora (FR-069, FR-068); clima completo con pronóstico saturado y "Reintentar" (escenario 8). La pantalla ya lo cumple.

### Implementación

- [ ] T050 [US8] `main/domain/CityCoordinates.java` y `main/application/service/RecentResponses.java` según data-model, con sus pruebas unitarias antes: 4 min 59,999 s, 5 min, reloj que retrocede, descarte, actualización de una clave y concurrencia. Cubre FR-060, FR-061 y FR-064.
- [ ] T051 [P] [US8] `main/domain/ObservedForecast.java`; `DailyForecastProvider` y `main/adapter/out/openmeteo/OpenMeteoDailyForecastProvider.java` entregan la zona (`timezone`, opcional si falta o es ilegible). Casos antes en `OpenMeteoDailyForecastProviderTest`. Cubre FR-066.
- [ ] T052 [US8] `GetCurrentWeatherService` y `GetDailyForecastService`: validar → guardada → topes → proveedor → guardar; `saved` en `OperationLog`; `UsageMetrics` con el origen; beans en `main/config/`. Pruebas unitarias antes. Cubre FR-013, FR-062, FR-063, FR-065 a FR-068, FR-070, FR-072 y FR-073.
- [ ] T053 [US8] `no-store` en `RequestGuardFilter` y, para `/api/:path*`, en `next.config.ts`. Cubre FR-071.
- [ ] T054 [US8] Aislar las pruebas existentes que repiten ciudad en un mismo contexto, sin cambiar lo que afirman.
- [ ] T055 [US8] Documentar: decisión 5 de `docs/adr/0001-arquitectura-inicial.md` y "Sin persistencia ni caché" de `CLAUDE.md` (FR-075), con enlace al ADR 0005; `backend/README.md`; `security/profile.md` (datos en memoria). Cerrar la fase con `make test` en verde.

**Checkpoint**: todas las historias P1 y P2 están completas.

---

## Phase 9: US6 - La construcción es reproducible y se mantiene al día (P3)

**Goal**: construcción fijada por contenido y propuestas de actualización con margen.

**Independent Test**: revisión automática de los archivos e inspección de las imágenes.

- [ ] T056 [US6] **[ACEPTACIÓN]** `test/build/BuildFilesTest.java`, que lee los archivos del repositorio (research R16): toda imagen externa de los Dockerfile lleva etiqueta y `@sha256:` (FR-044); `dependabot.yml` incluye `docker` para las dos carpetas (FR-045) y `cooldown.default-days: 7` en los cuatro ecosistemas (FR-048); la etapa final del frontend borra npm, npx, corepack y yarn, y la del backend parte de una imagen JRE (FR-046); `distributionSha256Sum` tiene 64 dígitos hexadecimales (FR-047); los enlaces relativos de `SECURITY.md` existen (FR-049).
- [ ] T057 [US6] `backend/Dockerfile` y `frontend/Dockerfile` según research R12, con los índices vigentes al implementar. Cubre FR-044 y FR-046. **Terminado**: con Docker, el paso 6 completo de `quickstart.md`, **incluida la comprobación de la guarda en la imagen**, sale con 0.
- [ ] T058 [P] [US6] `distributionSha256Sum` en `backend/.mvn/wrapper/maven-wrapper.properties`, comprobando antes la descarga con la SHA-512 de Maven Central. Cubre FR-047. **Terminado**: con un dígito cambiado, en una copia temporal, la construcción se detiene.
- [ ] T059 [P] [US6] Versiones de dependencias de plugins en `backend/pom.xml`, incluidas las de los plugins que solo descarga `dependency:go-offline` (research R13; la lista probada la entrega quien dirige el flujo). Cubre FR-078. **Terminado**: `./mvnw clean verify` y `dependency:go-offline` en verde y código generado idéntico salvo las fechas.
- [ ] T060 [P] [US6] `cooldown` en los cuatro ecosistemas de `.github/dependabot.yml`. Cubre FR-045 y FR-048.
- [ ] T061 [P] [US6] Crear `README.md` en la raíz (propósito, cómo levantarlo y probarlo, enlaces a los componentes, al contrato y a los ADR) con la sección "Antes de publicar", condiciones obligatorias: límite de frecuencia por cliente en el borde, más estricto en la operación de ubicación (FR-077); y las siete de FR-082 (solo el frontend accesible; red interna mínima; HTTPS que el navegador recuerda; límites de tamaño y tiempo en el borde; credencial en un gestor de secretos; registros de acceso sin IP, texto ni ubicación; alertas por saturación y por fallos de proveedores). Cubre también FR-049.
- [ ] T062 [US6] Documentar en los README de cada componente cómo renovar los índices, la suma de comprobación y las versiones de los plugins, con el paso 6 de `quickstart.md` como **requisito para aceptar un índice nuevo de Node o una versión nueva de Next.js**, porque ningún flujo automático lo ejecuta, y cerrar la fase con `make test` en verde.

**Checkpoint**: la construcción está fijada y documentada.

---

## Phase 10: US7 - El entorno local aplica límites y comprueba la salud (P3)

**Goal**: contenedores con recursos y privilegios acotados y salud visible.

**Independent Test**: entorno levantado, recorrido completo e inspección.

- [ ] T063 [US7] **[ACEPTACIÓN]** Ampliar `test/build/LocalEnvironmentTest.java`: cada servicio de `compose.yaml` tiene memoria, procesador y procesos limitados (FR-050); sin capacidades, `no-new-privileges` y solo lectura, con los temporales declarados (FR-051); y comprobación de salud (FR-052); la del frontend pide un camino de `/api/` mal codificado y exige 404, que con la versión fijada de Next.js solo responde la guarda; por eso el paso 6 de `quickstart.md` se repite al actualizar Next.js (research R6).
- [ ] T064 [US7] `compose.yaml` según research R15, con la salud del frontend ligada a la guarda. Cubre FR-050 a FR-052. **Terminado**: los dos contenedores `healthy`; desactivando la suscripción de la guarda en una copia temporal, el del frontend queda `unhealthy`; con Docker, el paso 7 de `quickstart.md` pasa, la aplicación funciona completa y los registros no muestran errores de escritura; si hace falta otro temporal o límite, se ajusta y se anota el motivo.
- [ ] T065 [US7] Documentar los límites y la salud en `README.md`, con la indicación de usar la misma comprobación en cualquier otro despliegue, y en los README de los componentes, y cerrar la fase con `make test` en verde.

**Checkpoint**: todas las historias están completas.

---

## Phase 11: Cierre

- [ ] T066 Ejecutar `specs/005-security-hardening/quickstart.md` completo con Docker, incluidos topes mínimos y el recorrido de 001 a 004 en ambos temas (SC-001 a SC-013). **Terminado**: cada resultado esperado, confirmado.
- [ ] T067 Comprobar FR-078 con red: las dependencias de los plugins de `backend/pom.xml` (`./mvnw dependency:resolve-plugins`) y los componentes de la distribución de Maven que descarga el wrapper, contra una base pública de avisos, y `npm audit` en `frontend/`. **Terminado**: ningún aviso con versión corregida compatible. El detalle se comunica a quien dirige el flujo, no se versiona.
- [ ] T068 [P] Revisar `CLAUDE.md`, `security/profile.md`, `README.md`, los README de componente y los ADR 0001, 0002, 0005 y 0006 frente al código final; añadir lo aprendido a "Verificado durante la implementación" (FR-057, FR-058, FR-059, FR-075, FR-077, FR-082).
- [ ] T069 Buscar en el diff IP, texto buscado, ubicación y credenciales, y descripciones del comportamiento anterior como fallo (FR-053, SC-009).
- [ ] T070 Anotar en `README.md` lo que depende de la plataforma del repositorio: alertas de dependencias, actualizaciones de seguridad y canal privado activados, y comprobar, tras integrar, que se proponen los índices nuevos de una etiqueta sin cambios (FR-045, FR-048, FR-049).
- [ ] T071 `make test` y `python3 .claude/skills/sdd-workflow/scripts/sdd_trace.py --stage tests` en verde.

---

## Requisitos sin prueba automática

- Sin prueba automática: FR-074 (texto del contrato: T001)
- Sin prueba automática: FR-057 (documentación: revisión de T003)
- Sin prueba automática: FR-058 (documentación: revisión de T013)
- Sin prueba automática: FR-059 (documentación: revisión de T068)
- Sin prueba automática: FR-075 (documentación: revisión de T055)
- Sin prueba automática: FR-077 (documentación: revisión de T061)
- Sin prueba automática: FR-078 (necesita red y una base de avisos que cambia: se comprueba en T067)
- Sin prueba automática: FR-082 (documentación: revisión de T061)

FR-010 y FR-029 tienen prueba de que el contrato declara las respuestas; que se integre antes es el orden de T001. FR-046, FR-047, FR-050, FR-051 y FR-052 tienen prueba automática de los archivos; su efecto real se comprueba con Docker en `quickstart.md`.

---

## Dependencies & Execution Order

- **Setup** bloquea todo lo demás: el contrato va primero.
- **US1** (fases 2 y 3): la fase 3 usa el backend simulado y solo depende del contrato.
- **US2**: solo depende de Setup. **US3** amplía las piezas de US2; **US4**, la guarda de US3; **US5** reutiliza el filtro de US3; **US8** usa los servicios de US1 y el filtro de US3.
- **US6**: T057 comprueba en la imagen la guarda de US3 y las cabeceras de US4; el resto solo depende de Setup. **US7** usa el puerto de salud de US5.
- Dentro de cada historia: pruebas de aceptación y de contrato → implementación con sus unitarias → documentación y cierre.

### Paralelo

- Setup: T002 y T003.
- US1: T004 a T007; T009 cuando exista `ProviderQuotaExhaustedException`; T017 y T018.
- US2: T024 con T025; T026 con T027, de componentes distintos.
- US8: T047, T048 y T049.
- US6: T058 a T061.

## Implementation Strategy

1. **MVP**: Setup y US1. Protege los cupos y explica la saturación.
2. **Condición para publicar**: además, US2 y las condiciones de FR-077 y FR-082, que dependen del despliegue.
3. **Incrementos**: US3, US4, US5, US8, US6 y US7, cada una con revisión y commit propios: `<tipo>: <descripción en inglés> (005, USn)`.
