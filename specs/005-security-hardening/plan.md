# Implementation Plan: Endurecimiento del servicio

**Branch**: `005-security-hardening` | **Date**: 2026-12-12 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/005-security-hardening/spec.md`

## Summary

El backend limita su consumo de cada proveedor con ventanas deslizantes en memoria, hace una pausa cuando
el proveedor informa cupo agotado y reutiliza 5 minutos el clima y el pronóstico de cada ciudad. Lo que no
puede atender responde `503 SERVICE_BUSY` (contrato 1.4.0) y la pantalla lo explica con un mensaje propio.

Los dos componentes acotan el contenido que aceptan y responden de forma uniforme a las peticiones no
previstas. El frontend envía al navegador las políticas de protección, y la salud y las métricas pasan a un
puerto interno. La construcción queda fijada por contenido y el entorno local, con límites.

No hay dependencias de ejecución, capas ni contenedores nuevos. Detalle en [research.md](./research.md).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 5.9.x en modo `strict`, Node 24 (frontend). Sin cambios.

**Primary Dependencies**: las de 001 a 004 (Spring Boot 4.1.2, Next.js 16.4.5). **Sin dependencias nuevas**
de ejecución ni de pruebas. En el `pom.xml` solo se fijan versiones de dependencias de plugins (R13).

**Storage**: sin persistencia. Estado en memoria del backend: consumo, pausas y hasta 2 000 respuestas.

**Testing**: JUnit 5, MockMvc con validación del contrato y servidor HTTP real en un puerto aleatorio para
lo que MockMvc no recorre (contenedor, filtros, acceso de operación); Vitest; Playwright contra el build
standalone, con Node 24 en el `PATH`. Reloj inyectado y proveedores simulados, sin red.

**Target Platform**: contenedores Linux, una sola instancia de backend.

**Project Type**: aplicación web (frontend + backend).

**Performance Goals**: rechazo por saturación en menos de 500 ms (SC-003); una llamada al proveedor por
ciudad y tipo de dato cada 5 minutos en consultas sucesivas (SC-011).

**Constraints**:
- El consumo nunca pasa del tope en ningún período, también con peticiones simultáneas y llamadas lentas
  (SC-001, demostración en R1).
- Contenido de 1024 bytes como máximo, en una sola operación, con memoria constante (SC-005).
- Los topes, la pausa y las respuestas guardadas no dependen de Spring (`HexagonalArchitectureTest`).
- La aplicación no lee la dirección IP del cliente (FR-076).
- 001 a 004 solo cambian en lo que declara SC-010.

**Scale/Scope**: 4 endpoints existentes, 1 código de error nuevo, 1 mensaje nuevo, 1 puerto de salida.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| # | Principio / gate | Cómo lo cumple el plan | Pre | Post |
|---|------------------|------------------------|-----|------|
| I | Contrato primero | 1.4.0 es lo primero que se integra (T001): `SERVICE_BUSY`, 503, 413, 415, formato de coordenadas y antigüedad de los datos. Es compatible: con él, el código actual compila y pasa sus 206 pruebas. Ningún tipo a mano | ✅ | ✅ |
| II | Test-first | Cada historia empieza por sus pruebas de aceptación y de contrato, que deben fallar. Toda la batería va en `make test`, sin red y con reloj controlado. Lo que exige construir contenedores está en `quickstart.md` y declarado en `tasks.md` | ✅ | ✅ |
| III | Documentación | [ADR 0005](../../docs/adr/0005-uso-acotado-de-proveedores.md) y [ADR 0006](../../docs/adr/0006-guarda-de-peticiones-del-frontend.md), con C4. Cada historia actualiza los README, ADR y `CLAUDE.md` que le tocan. README nuevo en la raíz con las condiciones previas a publicar | ✅ | ✅ |
| IV | Privacidad | Clave de las respuestas guardadas: solo coordenadas de ciudad. Excepciones sin mensaje ni causa. El texto del proveedor no se registra. Pruebas de privacidad ampliadas a los casos nuevos (FR-053, FR-076) | ✅ | ✅ |
| V | Observabilidad | **Se registra**: `SERVICE_BUSY` con proveedor y motivo, `saved`, `CANCELLED`. **Se mide**: `chiflete.requests.busy` y `chiflete.responses`. Salud y métricas, en el 8081 | ✅ | ✅ |
| VI | Simplicidad | Sin dependencias ni capas. Lo nuevo se justifica abajo | ✅ | ✅ |
| VII | Mobile-first | El mensaje nuevo usa los componentes de error actuales y se comprueba con `expectMobileFriendly` a 320 px en cada lugar donde aparece | ✅ | ✅ |
| VIII | i18n | Un solo texto nuevo, `error.busy`, en `es.json` | ✅ | ✅ |
| IX | Sistema de medida | No hay magnitudes nuevas en el contrato | ✅ | ✅ |

**Justificación de lo nuevo (Principio VI)**:

| Elemento | Problema que resuelve | Por qué no basta lo más simple |
|----------|-----------------------|--------------------------------|
| `ProviderGate` y `ProviderLimits` | Topes exactos, pausa y reserva conjunta de dos proveedores (FR-001 a FR-008) | Un contador por minuto admite el doble a caballo de dos ventanas; una librería no reserva dos proveedores a la vez (R1) |
| `ProviderQuotaExhaustedException` y `ProviderBusyException` | Separar "el proveedor lo dice" de "no te atiendo" sin filtrar mensajes | `ProviderUnavailableException` significa 502 y no distingue proveedor ni motivo (R3) |
| `RecentResponses` y `CityCoordinates` | Reutilizar respuestas con plazo y máximo (US8) | Spring Cache añade dos dependencias y descarta por uso (R5) |
| Puerto `UsageMetrics` y su adaptador | FR-055 y FR-073 desde la capa de aplicación | Los temporizadores HTTP no distinguen proveedor, motivo ni origen del dato |
| `RequestGuardFilter`, interceptor, `RequestBodyAdvice` y `ApiErrorController` | 413 sin leer, orden de rechazos y cuerpo uniforme (FR-020 a FR-030, FR-079 a FR-081) | `@ExceptionHandler` solo ve lo que llega a Spring MVC, y después de leer el contenido (R8, R9) |
| Configuración del contexto de gestión | El mismo filtro en el acceso de operación | Es otro contexto web: no hereda los filtros (R11) |
| `instrumentation*.ts` y `request-guard.ts` | Cabeceras y 405/404 en todas las respuestas (FR-027, FR-038) | `headers()` y `proxy.ts` no alcanzan a todas (R6) |
| Ruta `api/[[...path]]` | 404 con el cuerpo del contrato | Sin ella responde la página 404 en HTML |
| `api-error.ts` (ayudante de `fetch` del navegador) | Distinguir la saturación en los 4 lugares con una regla | Repetir la lectura del código en 4 sitios |
| `README.md` en la raíz | Destino del enlace de `SECURITY.md` (FR-049) y lugar de las condiciones previas (FR-077, FR-082) | Ningún README de componente describe el despliegue completo |

## Decisiones de diseño que conviene revisar al aprobar

1. **OPTIONS** se responde con el `Allow` real en las rutas de la API, como parte del protocolo; en la página da
   405 (tabla de R6).
2. **`nearest-city` no devuelve consumo** si falla el primer proveedor: se cuenta de más, nunca de menos (R1).
3. **"Demasiadas peticiones simultáneas" de Open-Meteo** no es cupo agotado: sigue siendo 502 (R2).
4. **Única relajación de la política de recursos**: scripts en línea, que Next.js necesita para la página
   estática (R7, FR-039).
5. **Guarda sobre un canal experimental de Node** (R6). La salud del contenedor comprueba que actúa, y el paso 6
   de `quickstart.md` se repite al renovar la imagen o actualizar Next.js. Las E2E solas no lo cubren: usan el Node del equipo.

## Project Structure

### Documentation (this feature)

```text
specs/005-security-hardening/
├── plan.md · research.md · data-model.md · quickstart.md · tasks.md
├── contracts/openapi.yaml      # 1.4.0; se copia a contract/openapi.yaml al implementar
└── checklists/
```

### Source Code (repository root)

Solo archivos nuevos (➕) o modificados (✏️):

```text
README.md                                       ➕ qué es, cómo levantarlo, condiciones previas a publicar
CLAUDE.md · security/profile.md                 ✏️
compose.yaml                                    ✏️ límites, privilegios, salud, topes
contract/openapi.yaml                           ✏️ 1.4.0
.github/dependabot.yml                          ✏️ cooldown
docs/adr/                                       ➕ 0005, 0006; ✏️ 0001, 0002

backend/
├── Dockerfile · pom.xml · README.md            ✏️
├── .mvn/wrapper/maven-wrapper.properties       ✏️ distributionSha256Sum
└── src/
    ├── main/java/ar/chiflete/weather/
    │   ├── domain/                             ➕ CityCoordinates, ObservedForecast; ✏️ CitySearchQuery
    │   ├── application/port/out/               ➕ Provider, BusyReason, UsageMetrics, ProviderBusyException,
    │   │                                          ProviderQuotaExhaustedException; ✏️ DailyForecastProvider,
    │   │                                          NearbyPlaceFinder
    │   ├── application/service/                ➕ ProviderLimits, ProviderGate, RecentResponses
    │   │                                       ✏️ los 4 servicios, OperationLog
    │   ├── adapter/in/web/                     ➕ RequestGuardFilter, RequestLimits (interceptor y advice),
    │   │                                          ApiErrorController; ✏️ ApiExceptionHandler
    │   ├── adapter/out/                        ➕ metrics/MicrometerUsageMetrics
    │   │                                       ✏️ ProviderCalls, openmeteo/*, geonames/*
    │   └── config/                             ➕ LimitsProperties, LimitsConfig, WebConfig, ManagementWebConfig
    │                                           ✏️ OpenMeteoConfig, GeoNamesConfig
    ├── main/resources/                         ✏️ application.yaml; ➕ META-INF/spring/…ManagementContextConfiguration.imports
    └── test/java/ar/chiflete/weather/          ➕ y ✏️ pruebas (ver tasks.md)

frontend/
├── Dockerfile · next.config.ts · README.md     ✏️
└── src/
    ├── instrumentation.ts · instrumentation-node.ts        ➕
    ├── app/api/[[...path]]/route.ts            ➕
    ├── app/api/*/route.ts · app/page.tsx · app/globals.css ✏️
    ├── components/                             ✏️ CitySearch, CityResultList, LoadMoreButton, ErrorMessage,
    │                                              CurrentWeatherCard, DailyForecast, WeatherScene
    ├── lib/                                    ➕ request-guard, security-headers, api-responses (servidor),
    │                                              api-error (navegador); ✏️ backend-client, use-latest-request
    └── i18n/messages/es.json                   ✏️ error.busy
```

**Structure Decision**: la de 001 a 004. Las reglas de uso (topes, pausa, respuestas guardadas) viven en
`application`; todo lo que depende de HTTP, en `adapter.in.web`, y su registro, en `config`.

## Diseño por capas (resumen)

- **Backend, por petición**: `RequestGuardFilter` (ruta publicada, contenido no aceptado, `no-store`) →
  Spring elige la operación (404, 405, 415, 406) → interceptor: 413 por tamaño declarado y, en las operaciones
  sin contenido, codificación y formato de los parámetros (400) → en `nearest-city`, lectura acotada (413) y
  solo después codificación de la consulta y forma del contenido (400) → servicio: validar → respuesta
  guardada → `ProviderGate.acquire` → `Reservation.call` → adaptador → cierre de la reserva.
- **Frontend, por petición**: guarda (cabeceras, método y camino; marca la consulta mal codificada) → Route
  Handler: tipo (415) → tamaño declarado y lectura acotada (413) → marca de consulta y forma del contenido
  (400) → `callBackend` con la señal del cliente y 5 s.
- **Pantalla**: `fetch` → `ApiError` → `failureKind` → el mismo componente de error con otro texto.
- **Independencia de las historias**: US1 entrega la protección completa. US8 se apoya en el orden de los
  servicios de US1, pero ninguna historia anterior la necesita. US3 amplía las piezas que crea US2, y US4, la
  guarda que crea US3; por eso se implementan en ese orden.

## Riesgos

| Riesgo | Mitigación |
|--------|------------|
| El canal de Node cambia con una imagen nueva | La salud del contenedor depende de la guarda; el paso 6 de `quickstart.md` es obligatorio al renovar el índice o actualizar Next.js; `headers()` mantiene las cabeceras de la página y la API. Ningún flujo automático ejecuta hoy las pruebas en las propuestas |
| La espera de 300 ms altera pruebas existentes de búsqueda | Son las que SC-010 permite cambiar; solo se adapta el tiempo, no lo que afirman |
| El proveedor cuenta la llamada más tarde que nosotros | El tope es el 80 % del cupo |
| La batería exige Node 24: con otra versión hay pruebas que no arrancan | Comprobar `node -v` antes de `make test`; anotado en `quickstart.md` y en el README del frontend |

## Pendiente de verificar durante la implementación

| Punto | Tarea |
|-------|-------|
| El mensaje de arranque nombra la propiedad con un valor no numérico (R4) | T010 |
| Recorrido completo con los límites del entorno local y proveedores reales (R15) | T064 |
| Dependabot actualiza el índice de una etiqueta sin cambios (R14) | T070, tras integrar |
