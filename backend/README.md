# Chiflete — Backend

API REST que busca ciudades, identifica la más cercana a la ubicación del usuario y devuelve su
clima actual, consultando [Open-Meteo](https://open-meteo.com/) (Geocoding API y Forecast API) y
la API web de [GeoNames](https://www.geonames.org/) (geocodificación inversa). No guarda ningún
dato.

- **Stack**: Java 25, Spring Boot 4.1.2 (MVC sobre virtual threads, `RestClient`), Maven.
- **Contrato**: [`../contract/openapi.yaml`](../contract/openapi.yaml), fuente única. Las
  interfaces y modelos de `ar.chiflete.weather.adapter.in.web.{api,model}` se generan en cada
  build con `openapi-generator-maven-plugin` 7.26.0 (en `target/generated-sources`; no se editan).
- **Arquitectura**: hexagonal en paquetes, protegida por `HexagonalArchitectureTest`. Ver
  [ADR 0001](../docs/adr/0001-arquitectura-inicial.md) y
  [ADR 0002](../docs/adr/0002-geocodificacion-inversa-geonames.md) (GeoNames) y
  [ADR 0003](../docs/adr/0003-presentacion-de-la-condicion.md) (condición meteorológica).
- **Condición y día/noche (003)**: la consulta de clima pide además `weather_code` e `is_day`. El
  adaptador los entrega sin clasificar. `WeatherCondition.fromWmoCode` (dominio) agrupa los
  códigos WMO en 8 categorías (reparto en
  [research R3](../specs/003-weather-visual-ui/research.md)). Un código desconocido o ausente, o
  un `is_day` distinto de 0/1, se omite de la respuesta (`condition` e `isDay` son opcionales en
  el contrato 1.2.0).

```text
ar.chiflete.weather
├── domain/                 Modelo y reglas puras (sin Spring ni Jackson)
├── application/            Casos de uso y puertos (sin Spring ni Jackson)
├── adapter/in/web/         Controlador y traducción de errores (ApiExceptionHandler)
├── adapter/out/            ProviderCalls: traduce los fallos de cualquier proveedor
├── adapter/out/openmeteo/  Clientes de Open-Meteo (búsqueda, consulta por id, clima)
├── adapter/out/geonames/   Cliente de GeoNames (localidad más cercana)
└── config/                 Beans (reloj, clientes y sus tiempos)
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
| `OPEN_METEO_FORECAST_URL` (`chiflete.open-meteo.forecast-url`) | `https://api.open-meteo.com` | Clima actual |
| `spring.http.clients.connect-timeout` / `read-timeout` | `1s` / `3s` | Búsqueda y clima: una llamada al proveedor por petición, por debajo del límite de 5 s del frontend |
| `GEONAMES_URL` (`chiflete.geonames.url`) | `https://secure.geonames.org` | Localidad más cercana (`findNearbyPlaceNameJSON`) |
| `GEONAMES_USERNAME` (`chiflete.geonames.username`) | vacío | Credencial de GeoNames. Vacía: el backend arranca, avisa en el log y `nearest-city` responde `502` |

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

El servicio gratuito permite **1 000 peticiones por hora y 10 000 por día** para toda la
aplicación, sin garantía de disponibilidad. No se debe usar la cuenta `demo`.

Open-Meteo no requiere clave para uso no comercial.

## Errores

| Situación | Respuesta |
|-----------|-----------|
| Parámetros inválidos (texto de menos de 3 o más de 100 caracteres, `offset + limit > 100`, coordenadas fuera de rango, cuerpo JSON ausente o ilegible) | `400 {"code":"INVALID_REQUEST"}` |
| `nearest-city`: ninguna localidad de 1 000 habitantes o más a 300 km o menos, u Open-Meteo no conoce su id | `404 {"code":"NO_CITY_FOUND"}` |
| Open-Meteo o GeoNames responden con error, son inaccesibles o devuelven algo ilegible; credencial de GeoNames ausente | `502 {"code":"PROVIDER_UNAVAILABLE"}` |
| Un proveedor no responde a tiempo (búsqueda y clima: 1 s de conexión, 3 s de tope; `nearest-city`: 1,5 s de conexión, 2 s de tope por llamada) | `504 {"code":"PROVIDER_TIMEOUT"}` |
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
| `18` / `19` / `20` | Cupo diario / por hora / semanal agotado | 200 | `502`, `providerStatus` en el log |
| `24` | Radio mayor que el máximo gratuito (300 km) | 200 | `502`, `providerStatus=24` en el log |
| Otro | Error del servicio | variable | `502`, `providerStatus` en el log |

## Observabilidad

- Logs estructurados ECS en la salida estándar (`logging.structured.format.console=ecs`). Cada
  petición deja una línea con `operation` (`SEARCH`, `CURRENT_WEATHER` o `NEAREST_CITY`),
  `outcome` (`SUCCESS`, `NO_RESULTS`, `NO_CITY`, `PROVIDER_ERROR` o `TIMEOUT`), `durationMs`, y
  `offset` o `latitude`/`longitude` (de la ciudad, nunca del usuario). En `NEAREST_CITY` solo se
  añade `providerStatus` si GeoNames devolvió un código de error: ni la ubicación del usuario, ni
  la ciudad, ni la distancia, ni la credencial. Lo verifican `SearchPrivacyTest`,
  `LocationPrivacyTest` y `MetricsTest`.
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
