# Chiflete — Backend

API REST que busca ciudades, identifica la más cercana a la ubicación del usuario y devuelve su
clima actual y su pronóstico diario de 7 días, consultando [Open-Meteo](https://open-meteo.com/) (Geocoding API y Forecast API) y
la API web de [GeoNames](https://www.geonames.org/) (geocodificación inversa). No guarda ningún
dato.

- **Stack**: Java 25, Spring Boot 4.1.2 (MVC sobre virtual threads, `RestClient`), Maven.
- **Contrato**: [`../contract/openapi.yaml`](../contract/openapi.yaml), fuente única. Las
  interfaces y modelos de `ar.chiflete.weather.adapter.in.web.{api,model}` se generan en cada
  build con `openapi-generator-maven-plugin` 7.26.0 (en `target/generated-sources`; no se editan).
- **Arquitectura**: hexagonal en paquetes, protegida por `HexagonalArchitectureTest`. Ver
  [ADR 0001](../docs/adr/0001-arquitectura-inicial.md) y
  [ADR 0002](../docs/adr/0002-geocodificacion-inversa-geonames.md) (GeoNames) y
  [ADR 0003](../docs/adr/0003-presentacion-de-la-condicion.md) (condición meteorológica) y
  [ADR 0004](../docs/adr/0004-pronostico-diario.md) (pronóstico diario) y
  [ADR 0005](../docs/adr/0005-uso-acotado-de-proveedores.md) (topes de uso de los proveedores) y
  [ADR 0006](../docs/adr/0006-guarda-de-peticiones-del-frontend.md) (guarda de peticiones; el límite
  del contenido de este componente está en "Contenido acotado").
- **Condición y día/noche (003)**: la consulta de clima pide además `weather_code` e `is_day`. El
  adaptador los entrega sin clasificar. `WeatherCondition.fromWmoCode` (dominio) agrupa los
  códigos WMO en 8 categorías (reparto en
  [research R3](../specs/003-weather-visual-ui/research.md)). Un código desconocido o ausente, o
  un `is_day` distinto de 0/1, se omite de la respuesta (`condition` e `isDay` son opcionales en
  el contrato 1.2.0).

- **Pronóstico diario (004)**: `GET /api/v1/daily-forecast?latitude=&longitude=` (contrato 1.3.0)
  devuelve hasta 7 días (`DailyForecast`, `ForecastDay`). `OpenMeteoDailyForecastProvider` hace
  una sola llamada a `/v1/forecast` con `daily=weather_code,temperature_2m_max,temperature_2m_min,
  precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,
  sunrise,sunset`, `timezone=auto` y `forecast_days=7`. Con `timezone=auto` Open-Meteo entrega las
  fechas y el amanecer/atardecer en la hora local de la ciudad, así que "hoy" y las horas no
  dependen del servidor ni del dispositivo ([research R2](../specs/004-daily-forecast/research.md)).
  Reglas del dominio (`ForecastDay`, `DailyForecast`):
  - **`00:00`**: un amanecer o atardecer a las `00:00` (o del día siguiente) significa que el sol
    no sale o no se pone (noche polar, sol de medianoche) y se omite. Una hora ilegible también se
    trata como ausente; una fecha ilegible es un fallo del proveedor (`502`).
  - **UV**: `uv_index_max` se redondea al entero más cercano con las mitades hacia arriba
    (`(int) Math.floor(uv + 0.5)`); el nivel de la OMS lo calcula el frontend.
  - **Ausentes**: los `null` de los arrays se omiten de la respuesta; el cero no es ausente.
  - **Días**: como mucho 7; sin ningún día, `502 PROVIDER_UNAVAILABLE`.
  Usa el mismo `forecast-url` y los mismos plazos de `spring.http.clients.*` que el clima actual.

```text
ar.chiflete.weather
├── domain/                 Modelo y reglas puras (sin Spring ni Jackson)
├── application/            Casos de uso y puertos (sin Spring ni Jackson); ProviderGate: topes y pausas
├── adapter/in/web/         Controlador, traducción de errores (ApiExceptionHandler) y límite del contenido (RequestLimits)
├── adapter/out/            ProviderCalls: traduce los fallos de cualquier proveedor
├── adapter/out/openmeteo/  Clientes de Open-Meteo (búsqueda, consulta por id, clima)
├── adapter/out/geonames/   Cliente de GeoNames (localidad más cercana)
├── adapter/out/metrics/    MicrometerUsageMetrics: métrica de saturación (chiflete.requests.busy)
└── config/                 Beans (reloj, clientes y sus tiempos, topes de uso)
```

## Construir y ejecutar

Requisitos: JDK 25 (`JAVA_HOME` apuntando a él). Maven no hace falta: se usa el wrapper.

```bash
./mvnw spring-boot:run          # http://localhost:8080
./mvnw -DskipTests package      # target/chiflete-backend-0.0.1-SNAPSHOT.jar
```

Con Docker, desde la raíz del repositorio (el contexto de build es la raíz, para incluir
`contract/`):

```bash
docker compose up --build       # el backend queda solo en la red interna de compose
```

## Pruebas

```bash
./mvnw verify                   # o, desde la raíz, make test
```

Las pruebas no usan la red ni la cuenta de GeoNames: Open-Meteo y GeoNames se simulan con
`MockRestServiceServer` (o el `HttpServer` del JDK en las pruebas de observabilidad) y las
respuestas reales capturadas en [`src/test/resources/openmeteo/`](src/test/resources/openmeteo/README.md)
y [`src/test/resources/geonames/`](src/test/resources/geonames/README.md).

## Configuración

| Variable / propiedad | Por defecto | Uso |
|----------------------|-------------|-----|
| `OPEN_METEO_GEOCODING_URL` (`chiflete.open-meteo.geocoding-url`) | `https://geocoding-api.open-meteo.com` | Búsqueda de ciudades |
| `OPEN_METEO_FORECAST_URL` (`chiflete.open-meteo.forecast-url`) | `https://api.open-meteo.com` | Clima actual y pronóstico diario |
| `spring.http.clients.connect-timeout` / `read-timeout` | `1s` / `3s` | Búsqueda, clima y pronóstico: una llamada al proveedor por petición, por debajo del límite de 5 s del frontend |
| `GEONAMES_URL` (`chiflete.geonames.url`) | `https://secure.geonames.org` | Localidad más cercana (`findNearbyPlaceNameJSON`) |
| `GEONAMES_USERNAME` (`chiflete.geonames.username`) | vacío | Credencial de GeoNames. Vacía: el backend arranca, avisa en el log y `nearest-city` responde `502` |
| `OPEN_METEO_LIMIT_PER_MINUTE` (`chiflete.limits.open-meteo.per-minute`) | `480` | Tope de llamadas a Open-Meteo en cualquier período de 60 s |
| `OPEN_METEO_LIMIT_PER_HOUR` (`chiflete.limits.open-meteo.per-hour`) | `4000` | Tope en cualquier período de 60 minutos |
| `OPEN_METEO_LIMIT_PER_DAY` (`chiflete.limits.open-meteo.per-day`) | `8000` | Tope en cualquier período de 24 horas |
| `GEONAMES_LIMIT_PER_HOUR` (`chiflete.limits.geonames.per-hour`) | `800` | Tope de créditos de GeoNames en cualquier período de 60 minutos (3 créditos por identificación) |
| `GEONAMES_LIMIT_PER_DAY` (`chiflete.limits.geonames.per-day`) | `8000` | Tope de créditos de GeoNames en cualquier período de 24 horas |

Los tiempos de `nearest-city` no salen de `spring.http.clients.*`: sus dos llamadas en serie
(GeoNames y Open-Meteo `/v1/get`) usan clientes propios con **1,5 s de conexión y 2 s de
lectura** cada uno (`GeoNamesConfig`). Con el cliente HTTP del JDK, la lectura es el tope de toda
la petición, conexión y TLS incluidos: cada llamada dura como mucho 2 s y las dos, 4 s.

### Cuenta de GeoNames

`GEONAMES_USERNAME` es la única credencial del proyecto (Principio IV): nunca se versiona ni se
registra. Para obtenerla:

1. Crear una cuenta gratuita en <https://www.geonames.org/login> y confirmar el correo.
2. En la página de la cuenta, habilitar los servicios web gratuitos ("enable"); si no, GeoNames
   responde con el error `10`.
3. En local, ponerla en el `.env` de la raíz (lo lee `docker compose`; está en `.gitignore`), o
   exportarla antes de `./mvnw spring-boot:run` (`set -a; source ../.env; set +a`).

El servicio gratuito mide su cupo en **créditos: 1 000 por hora y 10 000 por día** para toda la
aplicación, sin garantía de disponibilidad, y cada identificación de ciudad cuesta **3 créditos**.
No se debe usar la cuenta `demo`.

| Cupo de GeoNames | Créditos | Identificaciones de ciudad |
|------------------|----------|----------------------------|
| Por hora | 1 000 | 333 |
| Tope propio por hora (80 %) | 800 | 266 |
| Por día | 10 000 | 3 333 |
| Tope propio por día (80 %) | 8 000 | 2 666 |

Cada tope es el 80 % del cupo del proveedor, el margen para que una llamada que el proveedor cuente
más tarde que el servicio no lo supere.

Open-Meteo no requiere clave para uso no comercial.

## Errores

| Situación | Respuesta |
|-----------|-----------|
| Parámetros inválidos (texto de menos de 3 o más de 100 caracteres, `offset + limit > 100`, coordenadas fuera de rango, cuerpo JSON ausente o ilegible) | `400 {"code":"INVALID_REQUEST"}` |
| `nearest-city`: ninguna localidad de 1 000 habitantes o más a 300 km o menos, u Open-Meteo no conoce su id | `404 {"code":"NO_CITY_FOUND"}` |
| Open-Meteo o GeoNames responden con error, son inaccesibles o devuelven algo ilegible; credencial de GeoNames ausente; pronóstico sin ningún día | `502 {"code":"PROVIDER_UNAVAILABLE"}` |
| Un proveedor no responde a tiempo (búsqueda, clima y pronóstico: 1 s de conexión, 3 s de tope; `nearest-city`: 1,5 s de conexión, 2 s de tope por llamada) | `504 {"code":"PROVIDER_TIMEOUT"}` |
| `nearest-city`: contenido de más de 1024 bytes (declarado o leído) | `413 {"code":"INVALID_REQUEST"}` |
| `nearest-city`: contenido que no se declara como `application/json` (o sin tipo) | `415 {"code":"INVALID_REQUEST"}` |
| Petición válida que no se atiende por saturación: tope propio alcanzado o cupo agotado del proveedor (ver "Topes de uso y pausa") | `503 {"code":"SERVICE_BUSY"}` |
| Error no previsto | `500` sin cuerpo |

Las excepciones de puerto no llevan mensaje ni causa, para que ni el motivo del proveedor ni la
URL (que contiene el texto buscado, la ubicación o la credencial) puedan acabar en una respuesta
o en un log.

**Errores de GeoNames**: llegan como `{"status": {"message": ..., "value": N}}` y no siempre con
un estado HTTP de error, así que el adaptador comprueba `status` en toda respuesta:

| Código | Significado | Estado HTTP observado | Resultado |
|--------|-------------|-----------------------|-----------|
| (lista `geonames` vacía) o `15` | Sin localidad en el radio | 200 | `404 NO_CITY_FOUND` |
| `10` | Usuario inválido o servicios web no habilitados | 401 | `502`, `providerStatus=10` en el log |
| `18` / `19` / `20` | Cupo diario / por hora / semanal agotado | 200 | `503 SERVICE_BUSY` y pausa de 15 minutos de GeoNames; el log registra el proveedor y el motivo, no el código |
| `24` | Radio mayor que el máximo gratuito (300 km) | 200 | `502`, `providerStatus=24` en el log |
| Otro | Error del servicio | variable | `502`, `providerStatus` en el log |

## Topes de uso y pausa

El backend no consume de cada proveedor más de lo que su cupo permite ([ADR 0005](../docs/adr/0005-uso-acotado-de-proveedores.md),
FR-001 a FR-009). `ProviderGate` (capa de aplicación, en memoria) lleva, por proveedor, el consumo de
**todas** las operaciones sumadas, con ventanas deslizantes exactas: una petición se admite solo si en
ningún período de los configurados el consumo pasaría del tope.

- **Qué consume**: cada llamada a Open-Meteo, 1; cada identificación de ciudad de GeoNames, 3 créditos.
  `nearest-city` reserva de una vez GeoNames y Open-Meteo: si alguno está saturado, no llama a ninguno.
  Una llamada que falla cuenta igual y no se devuelve consumo; tampoco el de la que no llegó a hacerse
  (por ejemplo, la de Open-Meteo cuando GeoNames no encuentra ninguna localidad).
- **El período de un consumo empieza al terminar la llamada** y, mientras dura, el consumo en curso no
  caduca. Así el tope se cumple tanto si el proveedor cuenta la llamada al empezar como al terminar.
  Toda reserva se cierra, también si la llamada falla.
- **Pausa por cupo agotado**: si el proveedor informa que su cupo está agotado, no se lo llama durante
  **60 segundos** si el aviso es el del cupo por minuto y durante **15 minutos** en cualquier otro caso. Si
  ya había una pausa, se conserva el final más lejano. La petición que recibió el aviso también responde
  `503`. Pasado el tiempo se vuelve a atender sola.

  | Proveedor | Aviso | Pausa |
  |-----------|-------|-------|
  | Open-Meteo | `429` con `X-RateLimit-Window: 60`, o sin cabecera y con un motivo que empieza por "Minutely" | 60 s |
  | Open-Meteo | `429` con otra ventana (3600, 86400), un motivo "Hourly…" o "Daily…", o cualquier otro `429` | 15 min |
  | Open-Meteo | `429` "Too many concurrent requests" (sin cabecera de ventana) | No es cupo agotado: `502`, sin pausa |
  | GeoNames | `status.value` 18, 19 o 20 | 15 min |

  El texto que informa el proveedor nunca se registra ni se devuelve. Los avisos de Open-Meteo están
  verificados en su código publicado y las fixtures de `429` son derivadas, no capturadas: no se
  provocó el límite.
- **Qué operaciones alcanza**: un proveedor saturado no impide las operaciones que no lo usan (con
  GeoNames en pausa, la búsqueda, el clima y el pronóstico siguen funcionando). Orden en cada caso de
  uso: validar → credencial (en `nearest-city`) → topes → proveedor: una petición inválida no consume y
  sin `GEONAMES_USERNAME` `nearest-city` responde `502` sin reservar consumo.
- **Respuesta**: `503 {"code":"SERVICE_BUSY"}` (contrato 1.4.0), sin indicar el proveedor ni el motivo;
  lo ven el registro y la métrica.
- **Configuración**: las cinco variables de la tabla de "Configuración". Un valor que no sea un entero
  positivo, también vacío, impide arrancar y el error nombra la propiedad. Con `docker compose`, una
  variable vacía toma el valor por defecto (`${VAR:-valor}`); al ejecutar el backend directamente, en
  cambio, impide arrancar. Un tope de GeoNames de 1 o 2 arranca, pero no admite ninguna identificación,
  porque cada una cuesta 3 créditos: el mínimo útil es 3. El estado se pierde al reiniciar, y con más de
  una instancia cada una llevaría su propia cuenta (ver el ADR).

## Contenido acotado

`POST /api/v1/nearest-city` es la única operación que acepta contenido, y lo limita a **1024 bytes** y a
**JSON** (005, FR-020 a FR-022; [ADR 0006](../docs/adr/0006-guarda-de-peticiones-del-frontend.md),
research R8). Una petición rechazada no llega al servicio: no llama a ningún proveedor y no consume
cupo (FR-026).

| Situación | Respuesta | Quién la decide |
|-----------|-----------|-----------------|
| Tipo distinto de `application/json` (con o sin juego de caracteres) o ausente | `415 {"code":"INVALID_REQUEST"}` | Spring al elegir la operación (`consumes` del contrato); `ApiExceptionHandler` la escribe |
| Tamaño declarado (`Content-Length`) de más de 1024 bytes | `413 {"code":"INVALID_REQUEST"}`, sin esperar el contenido | `RequestLimits` como `HandlerInterceptor` |
| Sin tamaño declarado (por partes), más de 1024 bytes | `413 {"code":"INVALID_REQUEST"}`, al llegar al byte 1025 | `RequestLimits` como `RequestBodyAdvice`: `BoundedInputStream` |
| Hasta 1024 bytes que no son una ubicación válida | `400 {"code":"INVALID_REQUEST"}` | Como antes |

- **Orden** (FR-080): el tipo (415) se decide antes que el tamaño (413) porque Spring elige la
  operación antes de ejecutar el interceptor, y el 413 antes que el 400 porque la lectura acotada corta
  antes de interpretar el contenido.
- **Memoria constante** (SC-005): `BoundedInputStream` nunca pide al origen más de 1025 bytes, ofrezca lo
  que ofrezca el cliente. El exceso se señala con `ContentTooLargeException`, sin mensaje ni causa (el
  contenido es la ubicación del usuario), que los lectores de JSON envuelven: el manejador la busca en
  la cadena de causas.
- **Rechazo sin esperar** (FR-021): `ContentRejection` escribe el 413 o el 415 con su tamaño y
  `Connection: close` y lo entrega (`flushBuffer`) **antes de volver** al contenedor. Si no, Tomcat
  descarta primero el contenido que no se leyó al terminar la petición, y un cliente que declara un
  tamaño y no lo envía dejaría la respuesta retenida hasta que venza su tiempo de espera. Con el cierre
  de la conexión, Tomcat no sigue recibiendo lo que el cliente ofrezca.
- **Alcance**: el interceptor se registra solo para esa ruta (`config/WebConfig`). El contenido
  enviado a las demás rutas y operaciones (FR-081) queda para una fase posterior de 005.
- **Pruebas**: `BoundedContentContractTest` (servidor HTTP real y sockets en bruto con `support/RawHttp`:
  límite exacto, tamaño declarado sin enviar, 300 MB por partes y declarados, tipos, orden, un rechazo no
  consume y gana al 503) y `RequestLimitsTest` (la lectura acotada y el interceptor).

## Observabilidad

- Logs estructurados ECS en la salida estándar (`logging.structured.format.console=ecs`). Cada
  petición deja una línea con `operation` (`SEARCH`, `CURRENT_WEATHER`, `NEAREST_CITY` o
  `DAILY_FORECAST`),
  `outcome` (`SUCCESS`, `NO_RESULTS`, `NO_CITY`, `PROVIDER_ERROR`, `TIMEOUT` o `SERVICE_BUSY`), `durationMs`, y
  `offset` o `latitude`/`longitude` (de la ciudad, nunca del usuario). En `NEAREST_CITY` solo se
  añade `providerStatus` si GeoNames devolvió un código de error: ni la ubicación del usuario, ni
  la ciudad, ni la distancia, ni la credencial. `DAILY_FORECAST` registra las coordenadas de la
  ciudad y, si tiene éxito, `days` (cuántos días se devolvieron). Con `SERVICE_BUSY` se añaden
  `provider` (`OPEN_METEO` o `GEONAMES`) y `reason` (`LIMIT_REACHED` o `QUOTA_EXHAUSTED`), con nivel
  `WARN` como los demás resultados que no son un éxito. Lo verifican `SearchPrivacyTest`,
  `LocationPrivacyTest`, `ForecastPrivacyTest`, `MetricsTest` y `BusyObservabilityTest`.
- `chiflete.requests.busy`: contador de peticiones válidas rechazadas por saturación, con las etiquetas
  `provider` (`open_meteo`, `geonames`) y `reason` (`limit_reached`, `quota_exhausted`). Las cuatro
  combinaciones existen desde el arranque con 0. Una ubicación con los dos proveedores saturados
  cuenta un solo rechazo, el de GeoNames. Ninguna etiqueta lleva datos de la petición.
- Actuator expone solo `health` y `metrics` (`/actuator/metrics/http.server.requests`,
  `/actuator/metrics/http.client.requests`).
- Los errores HTTP solo llevan `{"code": ...}`; nunca trazas, rutas ni mensajes.

## Verificado durante la implementación

Resultado de los puntos "pendientes de verificar" del plan (2026-11-09):

| Punto | Resultado |
|-------|-----------|
| Starter web en Boot 4 | `spring-boot-starter-webmvc` (Spring Initializr). La versión del parent es `4.1.2`; Initializr la escribe como `4.1.2.RELEASE`, que no existe en Maven Central. |
| `RestClient` y `spring.http.clients.*` | En Boot 4 están en un módulo aparte: hace falta `spring-boot-starter-restclient`. |
| openapi-generator 7.26.0 con Boot 4.1.2 y Jackson 3 | Compila con `useSpringBoot4` y `useJackson3`. Los modelos usan `@NotNull` de `jakarta.validation` aun con `useBeanValidation=false`, así que se añade solo `jakarta.validation-api` (sin validador). Usan `org.springframework.lang.Nullable`, obsoleto en Spring 7: solo produce un aviso de compilación. |
| `server.error.include-path` | Por defecto `always` en Boot 4.1.2; se fija en `never` (Principio IV). |
| Imagen `eclipse-temurin:25-jre` | Existe (Ubuntu 26.04, Java 25.0.5). No trae `curl` ni `wget`: el healthcheck usa `bash` y `/dev/tcp`. |
| Validador de contrato con Spring Framework 7 | `swagger-request-validator-mockmvc` 3.0.0 es una reubicación de `openapi-request-validator-mockmvc` 3.0.0, que se usa directamente (solo en pruebas; trae Jackson 2 y swagger-parser en ámbito de prueba). Funciona con MockMvc de Spring 7 y detecta `null` y propiedades no permitidas. |
| Etiqueta `uri` de `http.client.requests` | Conserva la plantilla (`/v1/search?name={name}&...`), sin el texto buscado (`SearchPrivacyTest`). |
| Pares clave-valor de SLF4J en ECS | El formato ECS de Boot 4.1.2 los incluye como campos (`"operation":"SEARCH"`, `"offset":0`, …). |
| Búsqueda sin tildes ni mayúsculas (SC-004) | Comprobado contra Open-Meteo real: `CORDOBA` y `córdoba` devuelven los mismos 5 identificadores. |

Resultado de los puntos "pendientes de verificar" del plan de 002 (2026-11-22):

| Punto | Resultado |
|-------|-----------|
| Firma generada para un `requestBody` | `ResponseEntity<NearestCity> findNearestCity(@RequestBody UserLocation userLocation)` en `CitiesApi` (la operación tiene la etiqueta `cities`). Los campos llegan como `Double` y pueden ser `null`: el controlador los rechaza con `400`. |
| Tiempos por cliente en Boot 4.1 | `ClientHttpRequestFactoryBuilder.detect().build(HttpClientSettings.defaults().withTimeouts(...))` sobre un clon del `RestClient.Builder` autoconfigurado, que conserva las métricas `http.client.requests`. |
| ¿El tiempo de conexión incluye el TLS? | **Sí** con el cliente del JDK: contra Open-Meteo, 600 ms agota el tiempo aunque el TCP ya terminó, y 2 s responde en 1,13 s. Por eso `nearest-city` usa 1,5 s de conexión (el TLS de Open-Meteo tarda ~0,8 s en la primera conexión). |
| ¿Qué cuenta el tiempo de lectura? | **Toda la petición**, conexión y TLS incluidos: Spring lo aplica como `HttpRequest.timeout()`. Con 1 s, `/v1/get` en una conexión nueva falla a los 1,009 s; con 2 s responde en 1,08 s (0,26 s con la conexión reutilizada). Se detectó al recorrer la quickstart con los proveedores reales: `nearest-city` respondía `504` con ambos funcionando. Se usan 2 s de tope por llamada. Lo mismo vale para los 3 s de 001: son el tope de cada llamada, no un añadido a la conexión. |
| JSON mal formado | Sin manejarlo, `HttpMessageNotReadableException` caía en el manejador genérico (`500`). Ahora responde `400` sin registrar el mensaje, que puede contener la ubicación. |
| Errores de GeoNames | Cupo agotado (`18`) y radio excesivo (`24`) llegan con HTTP 200; usuario inválido (`10`), con 401. El adaptador usa `exchange(...)` para leer el cuerpo con cualquier estado. |
| Open-Meteo `/v1/get` con un id inexistente | `400` con `{"reason":"Location ID not found.","error":true}`; se trata como "ninguna ciudad". |
| Latencia desde el despliegue real | Pendiente: solo se midió desde la máquina de desarrollo (GeoNames ~0,8 s y `/v1/get` ~1,1 s sin conexión reutilizada). |

Resultado de los puntos "pendientes de verificar" del plan de 003 (2026-11-30):

| Punto | Resultado |
|-------|-----------|
| Enum referenciado y booleano opcional en openapi-generator 7.26.0 | Genera `ar.chiflete.weather.adapter.in.web.model.WeatherCondition` (con `fromValue`) y en `CurrentWeather` los setters `setCondition(WeatherCondition)` y `setIsDay(Boolean)`, ambos `@Nullable`. |
| `weather_code` e `is_day` en la misma consulta | Comprobado contra Open-Meteo real: `current_units` los informa como `"wmo code"` y `""`; `is_day` vale 1 o 0 según la posición del sol en la ciudad. |
| Compilación incremental tras cambiar un record | `./mvnw verify` dejó clases desactualizadas (`NoClassDefFoundError: NoCityFoundException` al cargar el contexto web). Con `./mvnw clean verify` pasa. Si aparece un error así sin cambios relacionados, compilar desde limpio. |

Resultado de los puntos "pendientes de verificar" del plan de 004 (2026-12-04 a 2026-12-07):

| Punto | Resultado |
|-------|-----------|
| Firma y tipos generados por openapi-generator 7.26.0 (T001) | `ResponseEntity<DailyForecast> getDailyForecast(Double latitude, Double longitude)` en `WeatherApi`; `ForecastDay.date` es `java.time.LocalDate`. Con `skipDefaultInterface: true` el método es abstracto, así que el controlador necesitó un método provisorio hasta T016. |
| Serialización de `LocalDate` con Jackson 3 (T016) | Se serializa como `"2026-12-04"` (ni array ni número), sin configuración adicional. Lo valida `DailyForecastContractTest` contra el esquema `format: date`. |
| Valores ausentes de Open-Meteo (T002) | El proveedor **no omite el array**: pone `null` en la posición del día sin dato (comprobado con `forecast_days=16` y con `models=ecmwf_ifs025`, que no calcula el UV). El adaptador trata igual un `null` dentro del array y un array que no llega. |
| Amanecer y atardecer en noche polar y sol de medianoche (T002) | Open-Meteo devuelve `"DT00:00"` (y `"(D+1)T00:00"` como atardecer con sol de medianoche); se omiten (research R3). Fixtures reales de Longyearbyen y McMurdo. |
| Hora ilegible (revisión de la fase 2) | Un amanecer o atardecer que no se puede leer se trata como dato ausente, no como fallo del proveedor; una fecha ilegible sí es `502` (research R10). |
| Fecha local de la ciudad (T002) | Con `timezone=auto`, Tokio capturada a las 16:20 de Argentina empieza en `2026-12-05`, el día siguiente al de Argentina (SC-010). |
| `ResponseStatusException` en el método provisorio (T013) | Respondía `500`, no `501`: el manejador genérico `@ExceptionHandler(Exception.class)` de `ApiExceptionHandler` la captura. No afecta a la implementación final. |
| Servidor de lenguaje Java de VS Code | Si la extensión Java de VS Code (redhat.java) está abierta sobre el proyecto, compila en `backend/target/classes` a la vez que Maven y provoca `NoClassDefFoundError` al azar (`SearchCities`, `NoCityFoundException`) incluso tras `./mvnw clean`. `./mvnw clean verify` en un solo paso lo evitó; si persiste, cerrar o pausar la extensión mientras corren las pruebas. |

Resultado de los puntos "pendientes de verificar" del plan de 005, fase de topes y pausa (2026-12-13):

| Punto | Resultado |
|-------|-----------|
| Mensaje de arranque con un valor no válido (R4, T010) | Con `0`, un negativo, un decimal, un texto o un valor vacío en cualquiera de las cinco variables, el contexto no arranca y la cadena de causas nombra la propiedad completa (`LimitsConfigurationTest`). Un valor vacío no se sustituye por el de `application.yaml`: los topes no usan `@DefaultValue`, así que también impide arrancar. |
| 429 de Open-Meteo con `retrieve()` | `RestClientResponseException` conserva las cabeceras y el cuerpo: `getResponseHeaders()` da `X-RateLimit-Window` y `getResponseBodyAs(...)` el motivo. Un cuerpo ilegible equivale a "cualquier otro 429" (pausa de 15 minutos). La traducción descarta la excepción original, así que ni la URL ni el texto del proveedor llegan a la de puerto. |
| Cierre de reservas | Con 5 repeticiones de cada prueba de concurrencia de `ProviderGateTest` (demanda 10 veces el tope con hilos virtuales, éxitos, excepciones, `Error`, avisos de cupo y reservas sin llamar), el consumo en curso termina en 0. |
