# ADR 0002: Geocodificación inversa con la API web de GeoNames

- **Estado**: Aceptado
- **Fecha**: 2026-11-22
- **Funcionalidad**: [002 Clima en mi ubicación](../../specs/002-user-location/spec.md)
- **Fuentes**: [plan.md](../../specs/002-user-location/plan.md) y
  [research.md](../../specs/002-user-location/research.md) (R1–R5)
- **Relacionado**: [ADR 0001](./0001-arquitectura-inicial.md) (arquitectura inicial)
- **Ampliado por**: [ADR 0005](./0005-uso-acotado-de-proveedores.md) (tope propio sobre el cupo de
  GeoNames, pausa si el proveedor lo da por agotado y respuesta `SERVICE_BUSY`, funcionalidad 005)

## Contexto

La funcionalidad 002 permite ver el clima de la ciudad más cercana al usuario sin escribir: el
navegador entrega su ubicación, solo cuando el usuario pulsa "Usar mi ubicación", y Chiflete debe
identificar la ciudad. Hace falta **geocodificación inversa** (coordenadas → localidad), y
Open-Meteo, el proveedor de 001, no la ofrece: solo busca por nombre o por id.

La ciudad identificada debe ser la misma que devolvería la búsqueda de 001 (mismo nombre en
español, provincia y país), y la constitución exige que no se exponga ni almacene ningún dato que
identifique al usuario (Principio IV) ni aparezca en logs o métricas (Principio V).

## Decisión

1. **API web gratuita de GeoNames**: el backend llama a
   `findNearbyPlaceNameJSON?lat&lng&maxRows=1&cities=cities1000&radius=300&username` y toma el
   `geonameId` de la localidad más cercana. `cities1000` evita barrios (`PPLX`) y caseríos;
   300 km es el radio máximo del servicio gratuito.
2. **Open-Meteo completa la ciudad**: `GET /v1/get?id={geonameId}&language=es`. Los ids de
   Open-Meteo son los de GeoNames, así que la ciudad sale con los mismos datos que en la búsqueda.
3. **La ubicación se reduce a ~1 km dos veces**: el navegador la redondea a 2 decimales antes de
   enviarla y el dominio del backend (`UserLocation`) vuelve a hacerlo antes de usarla.
4. **La ubicación viaja en el cuerpo de un `POST /api/v1/nearest-city`**, no en la URL, para que
   no quede en logs de acceso. Nunca se registra, se mide ni se guarda.
5. **Credencial por entorno**: GeoNames exige un `username` en cada petición. Se suministra con
   `GEONAMES_USERNAME` en tiempo de ejecución; sin ella el backend arranca y el endpoint responde
   `502`.
6. **Dos llamadas en serie con tiempos propios**: 1,5 s de conexión (incluye el TLS) y 2 s de
   tope por llamada (en el cliente del JDK, la lectura cuenta toda la petición): como mucho 4 s,
   por debajo de los 5 s del frontend. La búsqueda y el clima de 001 conservan una sola llamada
   con 1 s + 3 s.
7. **Hexagonal**: nuevo puerto de salida `NearbyPlaceFinder` implementado en
   `adapter.out.geonames`; `CityCatalog` gana `findById`.

### Privacidad (Principio IV)

Esta es la decisión de privacidad más sensible del proyecto: la ubicación del usuario sale del
sistema hacia un tercero. Se considera compatible con el Principio IV porque lo que recibe
GeoNames no identifica a nadie ni permite vincularlo a un usuario:

- Llega redondeada a 2 decimales (~1 km), una precisión que no ubica un domicilio.
- Llega desde la IP del backend, nunca la del usuario; el navegador no habla con GeoNames.
- No va acompañada de ningún identificador, cookie ni dato de sesión: Chiflete no los tiene.
- Chiflete no la guarda ni la registra en ningún punto (verificado por `LocationPrivacyTest`).

## Diagramas C4

### Contexto

```mermaid
C4Context
  title Chiflete — Contexto (con 002)
  Person(user, "Usuario", "Persona anónima en un navegador móvil o de escritorio")
  System(chiflete, "Chiflete", "Busca ciudades o usa la ubicación del usuario y muestra el clima actual")
  System_Ext(openmeteo, "Open-Meteo", "Geocoding API (búsqueda y por id) y Forecast API")
  System_Ext(geonames, "GeoNames", "findNearbyPlaceName: localidad más cercana a un punto")
  Rel(user, chiflete, "Busca una ciudad o comparte su ubicación", "HTTPS")
  Rel(chiflete, openmeteo, "Consulta ciudades y clima actual", "HTTPS/JSON")
  Rel(chiflete, geonames, "Ubicación redondeada a ~1 km, sin identificadores", "HTTPS/JSON")
```

### Contenedores

```mermaid
C4Container
  title Chiflete — Contenedores (con 002)
  Person(user, "Usuario")
  System_Boundary(chiflete, "Chiflete") {
    Container(frontend, "Frontend", "Next.js 16, React 19", "Pantalla única y Route Handlers /api/*. Pide la ubicación al navegador solo al pulsar el botón")
    Container(backend, "Backend", "Java 25, Spring Boot 4.1", "API REST /api/v1/*. Solo en la red interna")
  }
  System_Ext(openmeteo, "Open-Meteo")
  System_Ext(geonames, "GeoNames")
  Rel(user, frontend, "Usa", "HTTPS")
  Rel(frontend, backend, "Llama según contract/openapi.yaml", "HTTP/JSON, límite 5 s")
  Rel(backend, openmeteo, "Consulta", "HTTPS/JSON")
  Rel(backend, geonames, "findNearbyPlaceName", "HTTPS/JSON, 2 s por llamada")
```

### Componentes del backend

```mermaid
C4Component
  title Backend — Componentes (hexagonal, con 002)
  Container_Boundary(backend, "Backend") {
    Component(web, "adapter.in.web", "Spring MVC", "Implementa las interfaces generadas, incluida findNearestCity; mapea errores (NO_CITY_FOUND → 404)")
    Component(app, "application", "Java", "Casos de uso SearchCities, GetCurrentWeather y FindNearestCity; puertos CityCatalog (search, findById), WeatherProvider y NearbyPlaceFinder")
    Component(domain, "domain", "Java", "City, CurrentWeather, UserLocation (redondeo), Distance (haversine), NearestCity")
    Component(om, "adapter.out.openmeteo", "RestClient", "Implementa CityCatalog y WeatherProvider")
    Component(gn, "adapter.out.geonames", "RestClient", "Implementa NearbyPlaceFinder; interpreta el objeto status de GeoNames")
  }
  System_Ext(openmeteo, "Open-Meteo")
  System_Ext(geonames, "GeoNames")
  Rel(web, app, "Invoca puertos de entrada")
  Rel(app, domain, "Usa")
  Rel(om, app, "Implementa puertos de salida")
  Rel(gn, app, "Implementa NearbyPlaceFinder")
  Rel(om, openmeteo, "HTTPS/JSON")
  Rel(gn, geonames, "HTTPS/JSON")
```

## Alternativas consideradas

- **Índice local de GeoNames (`cities1000`) en el backend**: la ubicación no saldría del sistema
  y no habría cupos ni credenciales, pero obliga a versionar ~1,8 MB de datos y un script de
  actualización. Descartada por el responsable del proyecto para no mantener ese listado.
- **Nominatim (OpenStreetMap)**: máximo absoluto de 1 petición por segundo para toda la
  aplicación, con bloqueo de IP si se supera; nombres e ids que no coinciden con los de 001.
- **Photon (komoot)**: sin clave ni límites publicados ("uso razonable"); datos de OpenStreetMap
  que no coinciden con los de 001.
- **BigDataCloud (cliente)**: sus condiciones exigen que el navegador lo llame directamente, lo
  que rompe la regla del ADR 0001 (el navegador solo habla con Next.js) y le entrega la IP del
  usuario. Su versión de servidor exige clave.
- **Geoapify, LocationIQ, OpenCage**: clave obligatoria y cupos diarios bajos; datos que no
  coinciden con los de 001.
- **Pedir la ubicación al abrir la aplicación**: descartado en el spec (más rechazos del permiso,
  que además queda bloqueado en el navegador).

## Consecuencias

- **Cupo compartido, medido en créditos** (FR-058 de 005): el servicio gratuito de GeoNames da 1 000
  créditos por hora y 10 000 por día para toda la aplicación, y cada identificación de ciudad
  (`findNearbyPlaceName`) cuesta 3. Equivalen a **333 identificaciones por hora y 3 333 por día**. Desde
  005 el backend se limita al 80 % del cupo: **800 créditos por hora (266 identificaciones) y 8 000 por
  día (2 666)**, configurables. Si GeoNames informa el cupo agotado (códigos 18, 19 o 20 de `status`),
  el backend deja de llamarlo 15 minutos y "Usar mi ubicación" responde `503 SERVICE_BUSY`, igual que
  cuando alcanza su propio tope ([ADR 0005](./0005-uso-acotado-de-proveedores.md)). El log registra
  `SERVICE_BUSY` con el proveedor y el motivo; la credencial inválida (10) sigue registrando
  `providerStatus`.
- **Sin garantía de disponibilidad** en el servicio gratuito; un uso intensivo requerirá el
  servicio premium o volver a evaluar el índice local.
- **Alcance**: solo localidades de 1 000 habitantes o más (o capitales) a 300 km como máximo;
  más allá se informa que no se encontró ninguna ciudad (FR-007, FR-011).
- **Primera credencial del proyecto**: `GEONAMES_USERNAME` nunca se versiona ni se registra; en
  local va en un `.env` ignorado por git.
- **Primera excepción a "una sola llamada al proveedor por petición"** del ADR 0001: solo en
  `nearest-city`, con tiempos ajustados para no superar los 5 s.
- Los errores de GeoNames llegan a veces con HTTP 200 y un objeto `status`; el adaptador lo
  comprueba en toda respuesta.
- La atribución "Ubicaciones: GeoNames" ya está en el pie de la aplicación desde 001.

## Aprendido durante la implementación

- **Tiempos del cliente del JDK**: el de conexión incluye el TLS (600 ms agota el tiempo contra
  Open-Meteo aunque el TCP ya terminó) y el de lectura es el tope de toda la petición, conexión
  incluida. Con 1 s de lectura, `/v1/get` en una conexión nueva agotaba el tiempo y el endpoint
  respondía `504` con los dos proveedores funcionando; solo apareció al recorrer la quickstart
  con los proveedores reales. Se usan 1,5 s de conexión y 2 s de tope por llamada (4 s en
  total).
- **Tiempos por cliente** en Boot 4.1: `ClientHttpRequestFactoryBuilder.detect()` con
  `HttpClientSettings.withTimeouts(...)` sobre un clon del `RestClient.Builder` autoconfigurado,
  que conserva las métricas.
- **Errores de GeoNames con HTTP 200**: el adaptador lee el cuerpo con `exchange(...)` en lugar de
  `retrieve()`, que lanzaría antes de poder leer el `status` de una respuesta 401. Los códigos 18, 19 y
  20 se traducen a `ProviderQuotaExhaustedException` (005); el 10 y el 24 siguen siendo `502`.
- **JSON mal formado**: sin manejarlo explícitamente, Spring lo trataba como error no previsto;
  ahora es `400` y su mensaje, que puede contener la ubicación, no se registra.
- **`maximumAge: 0` en el navegador**: con un minuto de caché, reintentar o moverse devolvía la
  posición anterior.
- **Comprobado en pruebas**: ni la ubicación (con 2 o 5 decimales) ni el usuario de GeoNames
  aparecen en logs ni en etiquetas de métricas (`LocationPrivacyTest`, `MetricsTest`).
