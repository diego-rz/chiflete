# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Chiflete es una aplicación web pública y mobile-first que busca ciudades (o usa la ubicación del
usuario) y muestra su clima actual usando Open-Meteo y, para la geocodificación inversa, GeoNames. Todo el proyecto (código, comentarios, docs, commits) está en español.

## Reglas del proyecto

La constitución en `.specify/memory/constitution.md` prevalece sobre cualquier otra convención.
Léela antes de cambios no triviales. Lo que más condiciona el trabajo diario:

- **Contrato primero**: `contract/openapi.yaml` es la única fuente de verdad entre frontend y
  backend. Un cambio de API se hace primero ahí; el backend genera sus interfaces y el frontend
  sus tipos a partir de él. Nunca se escriben a mano tipos de contrato. Todo campo que sea una
  magnitud indica su unidad (sistema métrico).
- **Test-first**: la prueba se escribe antes y se comprueba que falla. Cada endpoint tiene pruebas
  de contrato. Las pruebas no usan la red.
- **Privacidad**: nada de secretos, IPs, texto buscado ni ubicación del usuario en logs, métricas
  ni respuestas de error. Hay pruebas que lo verifican (`SearchPrivacyTest`,
  `LocationPrivacyTest`, `MetricsTest`). La única credencial, `GEONAMES_USERNAME`, va en el `.env`
  de la raíz (ignorado por git) y nunca se escribe en archivos versionados ni en fixtures.
- **Sin texto incrustado**: todo texto visible sale de `frontend/src/i18n/messages/es.json` vía
  `t(key)`; `tests/unit/i18n/no-literals.test.ts` falla si un componente tiene literales.
- **Mobile-first**: usable a 320 px, sin scroll horizontal, objetivos táctiles ≥ 44 × 44 px
  (lo verifica `frontend/tests/e2e/mobile.ts` en cada spec E2E).
- **Simplicidad justificada**: no se añaden dependencias, capas ni abstracciones que no estén
  justificadas en el `plan.md` de la funcionalidad.
- **Documentación en el mismo cambio**: README de cada componente, ADR en `docs/adr/` (con
  diagramas C4 en Mermaid) y OpenAPI se actualizan junto con el código.

## Flujo Spec Kit

Las funcionalidades se desarrollan con Spec Kit (skills `speckit-*`: specify → clarify → plan →
tasks → implement). Cada funcionalidad tiene una rama `NNN-nombre` y su carpeta en
`specs/NNN-nombre/` con `spec.md`, `plan.md`, `research.md`, `data-model.md`, `tasks.md`,
`quickstart.md` y una copia del contrato en `contracts/`. Los commits citan la funcionalidad y la
fase o historia de usuario, p. ej. `feat: load more search results (001, US2)`.

El flujo completo puede dirigirlo el agente `coordinator` (`claude --agent coordinator`), que no
edita archivos y delega en `planner`, `spec-reviewer`, `implementer` y
`code-reviewer` (`.claude/agents/`). Pide aprobación tras la especificación, tras plan y tareas, y
al final; implementa por fase con revisión y commit de cada una, nunca hace push y escala al usuario
tras 2 rondas de corrección fallidas.

### Harness SDD profesional (`sdd-*`)

`claude --agent sdd-lead` dirige el mismo flujo con agentes genéricos y garantías por hooks. Es
independiente del `coordinator`, que se conserva como versión didáctica. Documentación:
`.claude/skills/sdd-workflow/README.md`.

- `.sdd/config.toml` es el perfil del proyecto (comandos, rutas, autonomía, especialistas): si cambia un
  comando o una ruta, se actualiza ahí. `.sdd/state/` es estado local y no se versiona.
- Los hooks de `.claude/settings.json` (`sdd_hooks.py`) solo actúan sobre los agentes `sdd-*`. Sus
  pruebas: `python3 -B -m unittest discover .claude/skills/sdd-workflow/tests`.
- En este flujo, cada prueba de aceptación cita funcionalidad y requisito en la misma línea, p. ej.
  `(004, FR-014)`; lo comprueba `sdd_trace.py`.

## Auditoría de seguridad

Independiente del flujo anterior: `claude --agent security-lead` coordina a los agentes
`security-*` (modelo de amenazas, código, cadena de suministro, infraestructura, pruebas dinámicas
en local y triaje). Son genéricos y comparten el skill `.claude/skills/security-audit/` (ver su
`README.md`). No corrigen nada: sus hallazgos se corrigen con el flujo de desarrollo, redactados
como requisitos de endurecimiento en términos neutros, porque el repositorio es público.

- `security/profile.md` es el único archivo versionado (contexto, sin vulnerabilidades). El modelo
  de amenazas, los hallazgos y los informes van en `security/private/`, ignorado por git: nunca
  escribas vulnerabilidades abiertas en specs, commits, issues ni PRs.
- `.github/workflows/security.yml` es el gate determinista (gitleaks, osv-scanner, trivy, CodeQL) en
  cada PR y cada día.

## Comandos

Desde la raíz:

```bash
make test        # todas las pruebas (backend + frontend), sin red
make generate    # regenera artefactos derivados del contrato
make up          # docker compose up --build → http://localhost:3000 (solo se publica el frontend)
make down
```

Backend (`backend/`, JDK 25, wrapper de Maven):

```bash
./mvnw verify                                   # pruebas (genera las interfaces del contrato)
./mvnw test -Dtest=SearchCitiesServiceTest      # una clase
./mvnw test -Dtest='SearchCitiesServiceTest#nombreDelMetodo'
./mvnw spring-boot:run                          # API en :8080; salud y métricas en :8081
```

Frontend (`frontend/`, Node 24):

```bash
npm ci
npx playwright install chromium                 # solo la primera vez
npm test                                        # tsc --noEmit + Vitest + Playwright
npm run test:unit -- tests/unit/lib/format.test.ts   # un archivo de Vitest
npm run test:e2e -- tests/e2e/errors.spec.ts         # un spec de Playwright
npm run lint
BACKEND_URL=http://localhost:8080 npm run dev   # http://localhost:3000
```

`src/lib/api-types.ts` no se versiona: lo regeneran `predev`, `prebuild` y `pretest`. Si se
ejecuta `vitest`/`tsc` directamente tras cambiar el contrato, correr antes `npm run generate:api`.

## Arquitectura

Dos contenedores (ver `docs/adr/0001-arquitectura-inicial.md`):

```
navegador → frontend Next.js (:3000, Route Handlers /api/*) → backend Spring Boot (/api/v1/*, red interna) → Open-Meteo
```

- **El navegador solo habla con Next.js.** `frontend/src/app/api/*/route.ts` reenvían al backend
  mediante `src/lib/backend-client.ts`, que lee `BACKEND_URL` en cada petición, corta a los 5 s y
  traduce sus propios fallos a `502 PROVIDER_UNAVAILABLE` / `504 PROVIDER_TIMEOUT` (los mismos
  códigos del contrato). Con la señal del cliente (`request.signal`, que pasan las cuatro rutas)
  aborta la llamada si el navegador se va y lo registra como `CANCELLED` (INFO); un 503
  `SERVICE_BUSY` se reenvía igual y se registra como `SERVICE_BUSY` (005). En el navegador, solo un
  503 con ese código muestra "El servicio está saturado" (`failureKind`, `src/lib/api-error.ts`).
- **Backend hexagonal en paquetes** de `ar.chiflete.weather`, protegido por
  `HexagonalArchitectureTest`: `domain` y `application` no dependen de Spring ni de Jackson;
  `adapter.in.web` implementa las interfaces que `openapi-generator-maven-plugin` genera en
  `target/generated-sources` (paquetes `adapter.in.web.{api,model}`, no se editan);
  `adapter.out.openmeteo` implementa los puertos `CityCatalog` y `WeatherProvider`;
  `adapter.out.geonames` implementa `NearbyPlaceFinder`; `adapter.out.metrics` implementa
  `UsageMetrics`. `adapter.out.ProviderCalls` traduce los fallos de cualquier proveedor a las
  excepciones de puerto, incluido el aviso de cupo agotado (`ProviderQuotaExhaustedException`).
- **Sin persistencia; respuestas guardadas en memoria (005, FR-013 y FR-060 a FR-075,
  `docs/adr/0005-uso-acotado-de-proveedores.md`).** Nada se escribe en disco ni en una base de datos.
  Solo el clima actual y el pronóstico se guardan, por ciudad, en memoria del backend
  (`RecentResponses`, `application.service`): 5 minutos desde que respondió el proveedor (servir no los
  prolonga), 1 000 por tipo y, al llegar al máximo, se descarta la obtenida hace más tiempo. La clave es
  el tipo de dato y las coordenadas de la ciudad (`CityCoordinates`, valor numérico exacto, `-0` igual a
  `0`), nunca el texto buscado ni la ubicación del usuario; la búsqueda y `nearest-city` no se guardan.
  Orden en los casos de uso: validar → guardada → topes → proveedor → guardar. Lo guardado se sirve aunque el
  proveedor esté al tope, en pausa o caído, y no consume cupo. Se guarda la observación del proveedor, no el
  resultado: la marca de desactualizado se calcula en cada petición y la hora es la de la observación. El
  pronóstico se guarda solo con una zona legible (`ObservedForecast`, `timezone` de Open-Meteo) y si su
  primer día es hoy en esa zona; deja de servirse al cambiar el día en la ciudad. Los fallos no se guardan.
  Toda respuesta de `/api/*` lleva `Cache-Control: no-store` (`RequestGuardFilter` y la guarda del
  frontend), para que ese plazo sea el único. El registro lleva `saved` y la métrica
  `chiflete.responses` (`data`, `source`) cuenta lo atendido de cada origen.
  Sin una respuesta guardada vigente, cada petición hace una sola llamada al proveedor
  (1 s de conexión + 3 s de lectura), por debajo del límite de 5 s del frontend. La excepción es
  `POST /api/v1/nearest-city` (ver `docs/adr/0002-geocodificacion-inversa-geonames.md`): GeoNames
  y luego Open-Meteo `/v1/get`, con clientes propios de 1,5 s de conexión y 2 s de lectura cada
  uno. Ojo: en el cliente del JDK la conexión incluye el TLS y la lectura es el tope de TODA la
  petición, conexión incluida (2 s por llamada, 4 s en total). La ubicación viaja en el cuerpo, redondeada a 2
  decimales en el navegador y otra vez en el dominio (`UserLocation`).
- **Topes de uso y pausa (005, `docs/adr/0005-uso-acotado-de-proveedores.md`)**: `ProviderGate`
  (`application.service`, en memoria, sin Spring) suma el consumo de todas las operaciones por
  proveedor con ventanas deslizantes exactas: Open-Meteo 480 por minuto, 4 000 por hora y 8 000 por
  día; GeoNames 800 créditos por hora y 8 000 por día, a 3 créditos por identificación (los topes
  son el 80 % del cupo y se cambian con `OPEN_METEO_LIMIT_PER_*` y `GEONAMES_LIMIT_PER_*`; un valor
  no válido impide arrancar). Los cuatro casos de uso reservan antes de llamar (`gate.call(...)`);
  `nearest-city` reserva GeoNames y Open-Meteo a la vez, con `try-with-resources`, y antes
  comprueba `NearbyPlaceFinder.isConfigured()`. El período de un consumo empieza al terminar la
  llamada y no se devuelve consumo. Si el proveedor informa cupo agotado, pausa de 60 s (aviso por
  minuto de Open-Meteo) o 15 min. La saturación responde `503 SERVICE_BUSY`
  (`ProviderBusyException`), se registra con `provider` y `reason` y se cuenta en
  `chiflete.requests.busy`.
- **Errores**: las excepciones de puerto (`ProviderUnavailableException`,
  `ProviderTimeoutException`) no llevan mensaje ni causa a propósito, para que la URL (que contiene
  el texto buscado, la ubicación o la credencial) no se filtre; `ProviderUnavailableException`
  solo puede llevar el código numérico de error de GeoNames (`providerStatus`). GeoNames informa
  errores con un objeto `status` y a veces con HTTP 200, por eso su adaptador usa `exchange(...)`.
  `ApiExceptionHandler` responde solo `{"code": ...}`. `ProviderBusyException` y
  `ProviderQuotaExhaustedException` tampoco llevan mensaje ni causa; solo la primera sale del
  `ProviderGate`.
- **Observabilidad**: `OperationLog` (capa de aplicación) escribe una línea ECS por petición con
  `operation`, `outcome`, `durationMs` y `offset` o coordenadas de la ciudad (`NEAREST_CITY` no
  añade nada de la ubicación); con `SERVICE_BUSY` añade `provider` y `reason`. Los éxitos de clima y pronóstico añaden `saved`. Actuator expone solo `health` y
  `metrics`, y por un acceso aparte (005, US5): ver "Acceso de operación" abajo.
- **Acceso de operación (005, US5)**: `management.server.port: ${MANAGEMENT_PORT:8081}`. La API (8080) responde
  404 a `/actuator/*`; el 8081 solo publica `GET`/`HEAD`/`OPTIONS` sobre `/actuator/health` (sin detalles) y
  `/actuator/metrics`, y todo lo demás es 404 o 405. Es otro contexto web: `RequestGuardFilter.forOperations()`
  y `allowTrace` se registran allí con `config/ManagementWebConfig` (clase sin `@Configuration`, listada en
  `META-INF/spring/...ManagementContextConfiguration.imports`). Compose no publica el 8081 y el healthcheck del
  backend lo consulta ahí. Las pruebas ponen `management.server.port=0` en
  `src/test/resources/config/application.properties` para que los contextos no choquen. Por privacidad, los loggers
  `org.apache.coyote.http11.Http11Processor` y `org.apache.tomcat.util.http.parser.Cookie` están en `ERROR` en
  `application.yaml`: sin INFO ni DEBUG, que escriben la cabecera recibida, y con sus errores propios
  (`ConnectorLogPrivacyTest`).
- **Contenedores (005, US7, `compose.yaml`)**: cada servicio con memoria, procesador y procesos acotados, sin
  capacidades, con `no-new-privileges`, sistema de archivos en solo lectura salvo `/tmp` y una comprobación de
  salud. La del frontend pide `/api/%ZZ` y exige 404, que solo da la guarda de peticiones, así que `healthy`
  significa que la guarda actúa. Otro despliegue aplica límites equivalentes, ajustados a su carga, con los
  mismos privilegios mínimos y la misma comprobación (`README.md`, "Antes de publicar").
- **Datos ausentes**: el backend los omite (Jackson `non_null`, nunca `null`); el frontend los
  muestra como "-". Observaciones de más de 2 h se marcan como desactualizadas.
- **Condición (003, `docs/adr/0003-presentacion-de-la-condicion.md`)**: el dominio clasifica el
  código WMO de Open-Meteo en 8 categorías (`WeatherCondition`); `condition` e `isDay` son
  opcionales en `CurrentWeather`. En el frontend, `WeatherScene` presenta cada variante.
  `src/lib/weather-presentation.ts` es la fuente única de las paletas y de los colores de los
  temas, y su prueba verifica el contraste WCAG AA y que coinciden con `globals.css`.
- **Pronóstico diario (004, `docs/adr/0004-pronostico-diario.md`)**: `GET /api/v1/daily-forecast`
  (proxy `/api/daily-forecast`) hace una sola llamada a Open-Meteo con `timezone=auto`, así que las
  fechas y el amanecer/atardecer llegan en hora local de la ciudad (excepción a la zona del
  dispositivo, solo para el pronóstico). Se pide siempre con las coordenadas de la ciudad, nunca con
  la ubicación del usuario, en paralelo con el clima actual y con estado propio en `page.tsx`: si
  falla uno, el otro se sigue mostrando. Un `00:00` de amanecer/atardecer significa que el sol no
  sale o no se pone y se omite; una hora ilegible es un dato ausente y una fecha ilegible da 502. El
  UV se redondea en el dominio; su nivel y los colores de la OMS están en
  `src/lib/weather-presentation.ts`.
- **Contenido acotado (005, `docs/adr/0006-guarda-de-peticiones-del-frontend.md`)**: `POST /api/v1/nearest-city`
  es la única operación que acepta contenido: JSON de 1024 bytes como máximo (415 si no es
  `application/json`, 413 si lo pasa; orden 415 → 413 → 400, y un rechazo no llama a proveedores ni
  consume cupo). En el backend, `RequestLimits` (interceptor para el tamaño declarado y
  `RequestBodyAdvice` para la lectura acotada) y `ContentRejection`, que entrega el 413/415 antes de
  volver al contenedor para no esperar un contenido que no llega. En el frontend, la ruta `nearest-city`
  y `src/lib/api-responses.ts` (`rejection`); el 413 y el 415 cierran la conexión tras un margen de
  50 ms (ver el README del frontend: el margen deja que el cliente reciba el cuerpo completo). El contenido enviado a
  rutas que no lo aceptan, y toda ruta, método o consulta no previstos (FR-023 a FR-028, FR-079 a FR-081),
  tienen su propia sección en los README: en el backend `RequestGuardFilter`, `QueryParameters` y
  `ApiErrorController`; en el frontend la guarda `src/lib/request-guard.ts` (instrumentation, canal
  `http.server.request.start`) y la ruta `src/app/api/[[...path]]`. De `/_next/` solo se publica `/_next/static/`: lo demás (también `/_next/image`, con GET y HEAD) y todo camino con segmentos `.` o `..` van a la ruta 404 sin llegar a Next.js, porque el sistema de archivos en solo lectura impide su caché en disco.

## Pruebas

- Backend (005): las pruebas de topes y pausas arrancan la aplicación completa con un `HttpServer`
  local que cuenta las llamadas (`test/support/SimulatedProviders`) y un reloj que avanza
  (`MutableClock`); los topes y las pausas viven en beans que comparten los contextos de
  prueba, así que cada clase usa ciudades propias o avanza su reloj más de 24 h.
- Backend: Open-Meteo y GeoNames se simulan con `MockRestServiceServer` y respuestas reales
  capturadas en `backend/src/test/resources/{openmeteo,geonames}/`. Las pruebas de contrato (`*ContractTest`) validan las
  respuestas contra `contract/openapi.yaml` con `openapi-request-validator-mockmvc`.
- Frontend E2E: Playwright a 320 × 640 contra el build standalone (`node .next/standalone/server.js`,
  no `next start`) y un backend simulado (`tests/e2e/mock-backend.mts`, puerto 4010). Sus
  respuestas usan `satisfies` con los tipos del contrato, así que `tsc` falla si se desvían. La
  geolocalización se simula con `context.setGeolocation` o sustituyendo `navigator.geolocation`.
- 005: los specs E2E nuevos importan `test` y `expect` de `tests/e2e/policy.ts`, no de `@playwright/test`,
  para que se aplique el detector de avisos de la política del navegador.
- 005: la búsqueda espera 300 ms tras el último cambio del texto, así que las pruebas que escriben
  3 o más caracteres y esperan una búsqueda dejan pasar unos 350 ms (`SEARCH_WAIT_MS`).
- 004: `tests/unit/app/page.test.tsx` prueba la página completa con `fetch` simulado por URL;
  `forecast.spec.ts` y `forecast-errors.spec.ts` usan las ciudades del backend simulado (Córdoba,
  Tokio, Longyearbyen y Trelew; Paraná, Resistencia y Formosa para los fallos).

## Avisos

- **Next.js 16 difiere de lo conocido** (ver `frontend/AGENTS.md`): consultar
  `frontend/node_modules/next/dist/docs/` antes de escribir código de Next. `next dev` reescribe
  ese bloque de `AGENTS.md`.
- **Spring Boot 4 es modular**: `RestClient` requiere `spring-boot-starter-restclient`. Los
  READMEs de cada componente tienen una sección "Verificado durante la implementación" con otras
  particularidades de versiones.
- TypeScript `strict` es obligatorio; prohibido desactivarlo o evadir el sistema de tipos.
- **Fuentes locales**: la tipografía se carga con `next/font/local` desde `frontend/src/app/fonts/`.
  `next/font/google` descarga al compilar y el build de las E2E no puede usar la red.
- **Servidor reutilizado en las E2E**: fuera de CI, Playwright reutiliza cualquier servidor en el
  puerto 3100. Si las E2E no reflejan los cambios, comprobar que no queda un `server.js` a mano.
- **Construcción reproducible (005)**: las imágenes de los Dockerfile van como `etiqueta@sha256:<índice>`, la
  distribución de Maven se verifica con `distributionSha256Sum` y las versiones de las dependencias de plugins se
  fijan en `backend/pom.xml`; `BuildFilesTest` lo comprueba sin red. Al cambiar el índice de Node o Next.js hay que
  ejecutar el paso 6 de `specs/005-security-hardening/quickstart.md` (necesita Docker). Cómo renovar cada cosa, en los
  README de los componentes; las condiciones de despliegue, en el `README.md` de la raíz.
