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
├── adapter/in/web/         Controlador, traducción de errores (ApiExceptionHandler, ApiErrorController), filtro de entrada con un modo por acceso (RequestGuardFilter, ContentlessRequest), límite del contenido y comprobación de parámetros (RequestLimits, QueryParameters)
├── adapter/out/            ProviderCalls: traduce los fallos de cualquier proveedor
├── adapter/out/openmeteo/  Clientes de Open-Meteo (búsqueda, consulta por id, clima)
├── adapter/out/geonames/   Cliente de GeoNames (localidad más cercana)
├── adapter/out/metrics/    MicrometerUsageMetrics: métrica de saturación (chiflete.requests.busy)
└── config/                 Beans (reloj, clientes y sus tiempos, topes de uso) y lo propio del acceso de operación (ManagementWebConfig)
```

## Construir y ejecutar

Requisitos: JDK 25 (`JAVA_HOME` apuntando a él). Maven no hace falta: se usa el wrapper.

```bash
./mvnw spring-boot:run          # API en http://localhost:8080; salud y métricas en http://localhost:8081
./mvnw -DskipTests package      # target/chiflete-backend-0.0.1-SNAPSHOT.jar
```

Con Docker, desde la raíz del repositorio (el contexto de build es la raíz, para incluir
`contract/`):

```bash
docker compose up --build       # el backend queda solo en la red interna de compose (ni el 8080 ni el 8081 se publican)
```

En compose (005, US7) el contenedor tiene 768 MB de memoria, 1 procesador y 256 procesos como máximo, sin capacidades, sin
poder ganar privilegios y con el sistema de archivos en solo lectura: solo `/tmp` es escribible (tmpfs), donde Tomcat deja sus
temporales. Con ese tope la JVM usa por defecto una cuarta parte como memoria de montículo (unos 192 MB); en reposo el proceso
ocupa unos 150 MB y tras 400 consultas de ciudades distintas, unos 175 MB. Las respuestas guardadas (máximo 1 000 por tipo, ver
"Respuestas guardadas") son pequeñas y no obligan a subir el límite. Si se sube la carga o el número de entradas, revisar el
límite de memoria de `compose.yaml` antes que el montículo.

La salud se comprueba dentro del contenedor, con `bash` y `/dev/tcp` (la imagen JRE no trae `curl` ni `wget`), contra
`GET /actuator/health` en el 8081, el acceso de operación que no se publica. En otro despliegue, usar la misma comprobación y
la misma restricción de red.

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
| `MANAGEMENT_PORT` (`management.server.port`) | `8081` | Puerto del acceso de operación (salud y métricas), distinto del de la API. No se publica. Debe ser distinto del de la API: si coinciden, el backend no arranca (`OperationsPortCheck`). Ver [Acceso de operación](#acceso-de-operación-005) |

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
| Parámetros inválidos (texto de menos de 3 o más de 100 caracteres, `offset` fuera de 0 a 99, `offset + limit > 100`, coordenadas ausentes, con otro formato o fuera de rango, consulta con codificación no válida, cuerpo JSON ausente, ilegible o con otra forma): ver "Peticiones no previstas" | `400 {"code":"INVALID_REQUEST"}` |
| Ruta que no se publica, con cualquier método | `404 {"code":"INVALID_REQUEST"}` |
| Método que la ruta no admite | `405 {"code":"INVALID_REQUEST"}` con `Allow` |
| Formato de respuesta que no se ofrece (`Accept`) | `406`, sin cuerpo |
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

## Respuestas guardadas (005, US8)

El clima actual y el pronóstico de una ciudad se guardan en memoria y se reutilizan durante 5 minutos, para
que las consultas repetidas no gasten cupo ([ADR 0005](../docs/adr/0005-uso-acotado-de-proveedores.md),
FR-013 y FR-060 a FR-075). No hay base de datos ni disco: al reiniciar se pierde todo.

- **Qué se guarda**: la `WeatherObservation` del proveedor y el `ObservedForecast` (días y zona horaria),
  cada uno en su `RecentResponses` (`application.service`, beans de `config/RecentResponsesConfig`). La
  búsqueda y la identificación por ubicación (`nearest-city`) no se guardan, ni el texto buscado, ni la
  ubicación del usuario, ni los fallos, tiempos agotados o rechazos.
- **Clave**: el tipo de dato y las coordenadas de la ciudad (`CityCoordinates`) por su valor numérico
  exacto: `1`, `1.0` y `%2B1` son la misma coordenada, `-0` y `0` también, y una diferencia mínima es otra
  ciudad.
- **Vigencia**: `0 ≤ ahora − obtenida < 5 min`, contada desde que respondió el proveedor. Servir no la
  prolonga y una edad negativa (reloj que retrocede) cuenta como vencida. Máximo 1 000 por tipo; al
  llegar a él se descarta la obtenida hace más tiempo, no la de último uso. Dos consultas simultáneas de
  una ciudad sin respuesta guardada llaman las dos al proveedor.
- **Orden en los casos de uso**: validar → guardada → topes → proveedor → guardar. Lo guardado se sirve
  aunque el proveedor esté al tope, en pausa o caído, y no consume cupo. Con el clima guardado y el
  pronóstico no, el primero responde `200` y el segundo, `503`.
- **Clima**: se guarda la observación, no el resultado: la marca de desactualizado (más de 2 h) se calcula
  en cada petición y `observedAt` es siempre la hora de la observación.
- **Pronóstico**: Open-Meteo entrega la zona de la ciudad en `timezone` (con `timezone=auto`). Se guarda solo
  si esa zona es legible y `days[0]` es la fecha actual en ella; deja de servirse al empezar otro día en la
  ciudad, aunque no hayan pasado 5 minutos. La fecha se calcula con `clock.instant().atZone(zona)`. Sin zona,
  o con una ilegible, el pronóstico se entrega con `200` pero no se guarda.
- **Cabeceras**: toda respuesta de la API lleva `Cache-Control: no-store` (`RequestGuardFilter`, una sola
  vez, también en los rechazos que decide el propio filtro o que entrega la aplicación), para que el plazo
  de 5 minutos sea el único. No la llevan los rechazos del propio conector del contenedor (una ruta con la
  codificación rota, la barra codificada (`%2F`), caracteres no válidos en la ruta o la consulta, petición sin `Host` o con cabeceras
  desmesuradas, versión de protocolo no admitida, `CONNECT` y `OPTIONS *`): se resuelven antes de que
  exista la aplicación, así que ningún filtro los alcanza. Son respuestas de error mínimas, sin datos de la
  petición ni de ninguna ciudad, y no pasan por ninguna caché de la aplicación. La salud y las métricas,
  del acceso de operación, tampoco la llevan.
- **Observabilidad**: la línea de cada éxito de `CURRENT_WEATHER` y `DAILY_FORECAST` lleva `saved`
  (`true` o `false`) y las mismas claves en los dos casos. `chiflete.responses` cuenta las peticiones
  atendidas con éxito por `data` (`current_weather`, `daily_forecast`) y `source` (`saved`, `provider`);
  las cuatro combinaciones existen desde el arranque con 0 y un fallo no cuenta. Ni el registro ni la métrica
  llevan coordenadas ni nombres de ciudad.
- **Pruebas**: `RecentResponsesTest`, `CityCoordinatesTest` y `ObservedForecastTest` (unitarias, con
  `MutableClock`); `SavedResponsesAcceptanceTest`, `SavedResponsesObservabilityTest` y `NoStoreContractTest`
  (aplicación completa). Los topes y las respuestas guardadas viven en beans que comparten los contextos de
  prueba: cada clase usa ciudades propias o avanza su reloj más de 24 h.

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
- **Alcance**: el 413 por tamaño declarado se decide solo en `POST /api/v1/nearest-city`. El contenido
  enviado a las demás rutas y operaciones no se lee (FR-081): ver "Peticiones no previstas".
- **Pruebas**: `BoundedContentContractTest` (servidor HTTP real y sockets en bruto con `support/RawHttp`:
  límite exacto, tamaño declarado sin enviar, 300 MB por partes y declarados, tipos, orden, un rechazo no
  consume y gana al 503) y `RequestLimitsTest` (la lectura acotada y el interceptor).

## Peticiones no previstas (005)

Una petición incorrecta recibe un error del cliente conforme al contrato, nunca un 5xx, sin llamar a
ningún proveedor ni consumir cupo (FR-023 a FR-030, FR-079 a FR-081; [ADR 0006](../docs/adr/0006-guarda-de-peticiones-del-frontend.md),
research R9). Cuando hay varios motivos prevalece el primero de este orden (FR-080), que es el orden en que
se decide:

| Orden | Motivo | Respuesta | Quién lo decide |
|-------|--------|-----------|-----------------|
| 1 | Ruta que no se publica (con cualquier método, también OPTIONS y TRACE, y sea cual sea el `Accept`) | `404 {"code":"INVALID_REQUEST"}` | `RequestGuardFilter` |
| 2 | Método que la ruta publicada no admite | `405 {"code":"INVALID_REQUEST"}` con `Allow` | `RequestGuardFilter` |
| 3 | Tipo del contenido (solo `nearest-city`) | `415` | Spring, al elegir la operación (`consumes`) |
| 4 | Formato de respuesta que no se ofrece | `406`, sin cuerpo | Spring, al elegir la operación (`produces`) |
| 5 | Contenido de más de 1024 bytes (solo `nearest-city`) | `413` | `RequestLimits` (tamaño declarado o lectura acotada) |
| 6 | Parámetros, codificación o forma del contenido | `400 {"code":"INVALID_REQUEST"}` | `RequestLimits`, `QueryParameters` y el dominio |
| 7 | Saturación | `503 {"code":"SERVICE_BUSY"}` | `ProviderGate` (los servicios), solo para una petición válida |

- **Rutas y métodos publicados**: `RequestGuardFilter` toma las rutas de las constantes `PATH_*` que genera
  el contrato, y las compara tal como llegan, sin normalizar: una variante (barra final, `;x=1`, codificada)
  no es la ruta publicada. Un camino con parámetros de ruta (`;`), una barra o un punto codificados (`%2f`, `%2e`) o
  un segmento `.` o `..` es `404` en los dos accesos antes de comparar, también bajo `/actuator/health` y
  `/actuator/metrics` en el de operación. HEAD acompaña a GET; OPTIONS lo responde Spring MVC con `200` y el `Allow`
  real (`GET,HEAD,OPTIONS`, o `POST,OPTIONS` en `nearest-city`); cualquier otro método registrado
  (`PUT`, `PATCH`, `DELETE`, `TRACE`, `PROPFIND`…) es `405`, también el que Tomcat acepta sin que Spring
  lo conozca. Salud y métricas ya no se sirven en este acceso: son `404` como cualquier otra ruta que no es
  de la API (ver [Acceso de operación](#acceso-de-operación-005)).
- **TRACE**: el conector lo admite (`config/WebConfig`, `setAllowTrace(true)`) para que lo responda el
  filtro. Con el valor por omisión, el contenedor lo rechazaría antes de saber si la ruta existe; y si
  llegara al servlet, este repetiría las cabeceras de la petición en la respuesta.
- **Cuerpo de los errores**: `{"code":"INVALID_REQUEST"}` con `application/json` fijado, aunque se pida
  otro formato. El `406` y la respuesta a HEAD no llevan cuerpo. `ApiErrorController` da el mismo cuerpo a los
  errores del cliente que el contenedor resuelve sin pasar por Spring MVC (los 5xx, ninguno); no se publica
  como ruta. Una ruta con la codificación rota (`/api/v1/%ZZ`) la rechaza el propio contenedor con su
  página de error mínima, sin el camino ni el motivo y sin registro.
- **Alcance del filtro**: decide estado y cuerpo de cada respuesta y entrega o no entrega la petición a
  Spring; fija `Cache-Control: no-store` en toda respuesta del acceso de la API (005, FR-071; ver "Respuestas
  guardadas"), y ninguna cabecera de protección (esas son del frontend). Salud y métricas no la llevan. La petición global
  `OPTIONS *` no llega al filtro: la responde el propio contenedor con `200` y la lista de métodos que
  conoce, sin cuerpo, y el backend solo se alcanza por la red interna.
- **Parámetros** (`QueryParameters`, aplicado por `RequestLimits` como interceptor en las operaciones de
  lectura): la consulta se decodifica a mano **antes** de que Spring o Tomcat la lean. Es lo que permite
  rechazar formas que la conversión de Spring admite (`+1`, un valor vacío que toma el valor por omisión),
  y evita que Tomcat registre el parámetro mal codificado con su valor. Coordenadas: `[+-]?\d+(\.\d+)?` sobre
  el valor ya decodificado (en una URL el `+` sin codificar es un espacio, así que `+1.5` se rechaza y
  `%2B1.5` se acepta); `offset` y `limit`: solo dígitos; el rango lo decide el dominio. Una coordenada
  ausente es `400` de Spring. La codificación (UTF-8 válido, `%` con dos dígitos hexadecimales ASCII) se
  comprueba en las cuatro operaciones y en todos los parámetros, usados o no.
- **`nearest-city`**: su consulta no se usa, pero su codificación también se comprueba, y **después** de la
  lectura acotada del contenido (`RequestBodyAdvice.afterBodyRead`), para que un contenido de más de 1024
  bytes por partes con una consulta mal codificada sea `413` y no `400`.
- **Contenido que la ruta no acepta** (FR-081, SC-005): ninguna ruta lo interpreta. El filtro de entrada
  va por delante del de formularios de Spring (que leería el contenido de PUT, PATCH y DELETE), y un
  rechazo entrega la respuesta antes de volver al contenedor (`ContentRejection`), con `Connection: close`
  si la petición traía contenido. Tomcat descarta lo que el cliente ofrezca sin acumularlo. Salud y métricas
  tampoco lo aceptan: su acceso lo oculta ([Acceso de operación](#acceso-de-operación-005)).
- **Dominio**: `CitySearchQuery` acota la posición de inicio (`0 ≤ offset ≤ 99`) antes de sumarla a la cantidad
  (`offset + limit`). `offset=99&limit=1` es válido.
- **Configuración** (`application.yaml`): las propiedades de error son `spring.web.error.*` (Spring Boot 4;
  `include-path: never`); sin recursos estáticos (`spring.web.resources.add-mappings: false`); un texto no
  vale como número en el contenido de la ubicación (`spring.jackson.mapper.allow-coercion-of-scalars: false`);
  y se silencia el aviso de ruta no encontrada del servlet (`PageNotFound`), que repite la ruta pedida.
- **Pruebas**: `UnexpectedRequestsContractTest` (servidor HTTP real y sockets, una tabla de unos 560
  casos: valores, métodos, rutas, formatos, codificaciones, combinaciones, contenido sin leer; tras cada
  fila comprueba que el registro no tiene errores ni lo que envió el cliente), más `RequestGuardFilterTest`,
  `QueryParametersTest`, `ApiExceptionHandlerTest`, `ApiErrorControllerTest`, `ApiErrorPageTest` y
  `CitySearchQueryTest`.

## Acceso de operación (005)

La salud y las métricas se sirven por un puerto distinto del de la API (FR-040, [ADR 0005](../docs/adr/0005-uso-acotado-de-proveedores.md),
research R11), para poder enrutar la API sin información operativa.

| Acceso | Puerto | Publica | Todo lo demás |
|--------|--------|---------|---------------|
| API | `8080` | `/api/v1/*` del contrato | `404` (también `/actuator/*`, FR-041) |
| Operación | `8081` (`MANAGEMENT_PORT`) | `GET`, `HEAD` y `OPTIONS` sobre `/actuator/health` y `/actuator/metrics`, con lo que cuelga de ellas | `404`; otro método sobre esas rutas, `405` con `Allow` (FR-027, FR-042) |

```bash
curl http://localhost:8081/actuator/health                      # {"groups":["liveness","readiness"],"status":"UP"}
curl http://localhost:8081/actuator/metrics/chiflete.requests.busy
```

- **No se publica**: `compose.yaml` solo publica el 3000. En local se llega al 8081 desde dentro de la red de
  compose (`docker compose exec backend ...`) o, con `./mvnw spring-boot:run`, desde la propia máquina (FR-043).
  El `healthcheck` del backend consulta `/actuator/health` en el 8081.
- **Salud sin detalles** (FR-042): solo `status` y la lista de grupos; `management.endpoint.health.show-details` y
  `show-components` quedan en `never`, así que pedir detalles (`?details=true`) no cambia nada. Los grupos
  `liveness` y `readiness` responden `{"status":"UP"}`. Sin índice de Actuator
  (`management.endpoints.web.discovery.enabled: false`): `/actuator` es `404`.
- **Es otro contexto web** (Spring Boot lo crea para `management.server.port`): no le llegan los filtros ni el
  conector de la aplicación. `config/ManagementWebConfig` repite allí lo que `WebConfig` hace para la API: registra
  `RequestGuardFilter.forOperations()` y admite TRACE en el conector, para que lo responda el filtro. Se
  enlaza con `META-INF/spring/org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration.imports`
  y la clase no lleva `@Configuration`: con la anotación, el escaneo de la aplicación la registraría también en
  el contexto de la API.
- **`RequestGuardFilter` en este acceso** (`forOperations()`): solo publica esas rutas con GET, HEAD y OPTIONS;
  el resto, incluidos `/actuator`, `/error`, la API y TRACE sobre rutas no publicadas, es `404` con el cuerpo del
  contrato, y cualquier otro método sobre salud o métricas, `405`. Con contenido declarado o enviado por
  partes, la petición sigue su curso **sin él** (`ContentlessRequest`: flujo vacío, sin tipo ni tamaño de
  contenido) y la respuesta, completa y con su tamaño, se entrega antes de volver al contenedor con
  `Connection: close` (FR-081). Así, ni Actuator ni el límite de `nearest-city` leen un contenido que la
  operación no acepta, ni el contenedor espera uno que no llega.
- **Errores del cliente** (FR-030): una consulta mal formada a las métricas (`?tag=x` sin `nombre:valor`, o una
  codificación rota como `?tag=%ZZ`) es un `400 {"code":"INVALID_REQUEST"}` sin la ruta, la etiqueta ni el valor,
  y no se registra como error. Los `@ControllerAdvice` de la aplicación también valen en este contexto, así
  que `ApiExceptionHandler` traduce una `ResponseStatusException` o `ErrorResponseException` 4xx (la de Actuator)
  y el `InvalidParameterException` de Tomcat; una de estado 5xx sigue siendo un error propio (`ERROR`,
  sin detalles). Una etiqueta bien formada que no corresponde a ninguna medida es `404`, como antes.
- **Puertos distintos**: si `MANAGEMENT_PORT` coincide con el puerto de la API, Spring Boot serviría todo en un
  solo contexto y los dos modos del filtro se apilarían (todo respondería `404`). `OperationsPortCheck` lo
  impide al arrancar, con un mensaje que no repite el valor, como un tope de uso no válido. El puerto `0`
  (aleatorio, el de las pruebas) no se compara.
- **Pruebas**: el puerto por omisión no sirve para las pruebas, porque varios contextos conviven en una misma
  ejecución: `src/test/resources/config/application.properties` fija `management.server.port=0` (puerto libre)
  sin sustituir `application.yaml`. `OperationsAccessTest` abre los dos puertos y comprueba lo anterior con
  sockets; `OperationsClientErrorsTest`, las consultas mal formadas en los dos accesos y su registro;
  `OperationsPortCheckTest`, los puertos iguales; `LocalEnvironmentTest` lee `compose.yaml` y
  `application.yaml`; `RequestGuardFilterTest`, los dos modos del filtro.

## Observabilidad

- Logs estructurados ECS en la salida estándar (`logging.structured.format.console=ecs`). Cada
  petición deja una línea con `operation` (`SEARCH`, `CURRENT_WEATHER`, `NEAREST_CITY` o
  `DAILY_FORECAST`),
  `outcome` (`SUCCESS`, `NO_RESULTS`, `NO_CITY`, `PROVIDER_ERROR`, `TIMEOUT` o `SERVICE_BUSY`), `durationMs`, y
  `offset` o `latitude`/`longitude` (de la ciudad, nunca del usuario). En `NEAREST_CITY` solo se
  añade `providerStatus` si GeoNames devolvió un código de error: ni la ubicación del usuario, ni
  la ciudad, ni la distancia, ni la credencial. `DAILY_FORECAST` registra las coordenadas de la
  ciudad y, si tiene éxito, `days` (cuántos días se devolvieron). Los éxitos de `CURRENT_WEATHER` y
  `DAILY_FORECAST` añaden `saved` (si se atendieron con una respuesta guardada). Con `SERVICE_BUSY` se añaden
  `provider` (`OPEN_METEO` o `GEONAMES`) y `reason` (`LIMIT_REACHED` o `QUOTA_EXHAUSTED`), con nivel
  `WARN` como los demás resultados que no son un éxito. Lo verifican `SearchPrivacyTest`,
  `LocationPrivacyTest`, `ForecastPrivacyTest`, `MetricsTest` y `BusyObservabilityTest`.
- `chiflete.requests.busy`: contador de peticiones válidas rechazadas por saturación, con las etiquetas
  `provider` (`open_meteo`, `geonames`) y `reason` (`limit_reached`, `quota_exhausted`). Las cuatro
  combinaciones existen desde el arranque con 0. Una ubicación con los dos proveedores saturados
  cuenta un solo rechazo, el de GeoNames. Ninguna etiqueta lleva datos de la petición.
- `chiflete.responses`: contador de peticiones de clima y pronóstico atendidas con éxito, con las etiquetas
  `data` (`current_weather`, `daily_forecast`) y `source` (`saved`, `provider`), con valor 0 desde el
  arranque. Ver "Respuestas guardadas".
- Actuator expone solo `health` y `metrics` (`/actuator/metrics/http.server.requests`,
  `/actuator/metrics/http.client.requests`), por el acceso de operación, no por el de la API.
- Los errores HTTP solo llevan `{"code": ...}`; nunca trazas, rutas ni mensajes.

## Construcción reproducible (005)

Los archivos de construcción fijan por contenido todo lo que descargan (`BuildFilesTest` los lee sin red ni Docker).

**Imágenes base** (`Dockerfile`): `eclipse-temurin:25-jdk` para compilar y `eclipse-temurin:25-jre` para ejecutar, cada una con
su etiqueta y el índice multiplataforma (`etiqueta@sha256:<64 hexadecimales>`). La imagen final es un JRE, sin
compilador ni Maven. Para renovar un índice:

```bash
docker buildx imagetools inspect eclipse-temurin:25-jdk    # el índice es la línea "Digest:"
docker buildx imagetools inspect eclipse-temurin:25-jre
```

Se reemplazan etiqueta e índice juntos en la misma línea `FROM`. Dependabot (ecosistema `docker`, con 7 días de espera)
propone ambos cambios. Después de aceptar un índice nuevo, ejecutar el paso 6 de
[`quickstart.md`](../specs/005-security-hardening/quickstart.md#6-construcción-us6): los comandos de la imagen del backend
(que `javac`, `mvn` y `npm` no estén) y la construcción completa.

**Distribución de Maven**: `.mvn/wrapper/maven-wrapper.properties` lleva `distributionSha256Sum`, la SHA-256 del `.zip`. Sin
`unzip`, el wrapper descarga el `.tar.gz`, que tiene otra suma; la imagen de compilación no trae `unzip`, así que el
`Dockerfile` sustituye la suma por la del `.tar.gz` antes de la primera llamada a `./mvnw`. Dos consecuencias: las dos sumas se
renuevan juntas, y en un equipo sin `unzip` el wrapper se detiene con un error de validación (instalar `unzip`). Para
renovarlas al cambiar `distributionUrl`:

```bash
base=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/<versión>/apache-maven-<versión>-bin
for ext in zip tar.gz; do
  curl -fsSLO $base.$ext && curl -fsSL $base.$ext.sha512 && echo   # Maven Central solo publica la SHA-512
  sha512sum apache-maven-<versión>-bin.$ext                       # debe coincidir con la publicada
  sha256sum apache-maven-<versión>-bin.$ext                       # esta es la que se escribe
done
```

El `.zip` va en `maven-wrapper.properties` y el `.tar.gz` en el `RUN sed` del `Dockerfile`. Una propuesta de Dependabot sobre
el wrapper de Maven (la versión de `distributionUrl`) obliga a actualizar también la suma del `.tar.gz` del `RUN sed` y a
construir la imagen (`docker compose build backend`): sin eso, la construcción de la imagen falla con la suma anterior. Para comprobar que la validación
detiene la construcción, en una copia temporal de `backend/` cambiar un dígito de la suma y ejecutar
`MAVEN_USER_HOME=$(mktemp -d) ./mvnw -v`: debe terminar con un error de validación.

**Versiones de dependencias de plugins**: `pom.xml` fija, en el bloque `<dependencies>` de cada plugin, las versiones de
las bibliotecas que el plugin trae por su cuenta, incluidas las de los plugins que solo descarga `dependency:go-offline`
(`maven-site-plugin`, `maven-install-plugin`, `maven-deploy-plugin`). Actualizar solo el plugin no las cambia. Para
renovarlas o añadir una:

1. Subir la versión en el `pom.xml` (la más reciente que haga pasar la batería).
2. `./mvnw clean verify` y `./mvnw dependency:go-offline` deben terminar en verde.
3. El código generado debe quedar idéntico salvo la fecha de `@Generated`: copiar `target/generated-sources` antes y
   después y comparar.
4. Si una versión nueva del plugin ya trae esa versión o una más reciente, quitar la entrada.

## Verificado durante la implementación

Resultado de los puntos "pendientes de verificar" del plan (2026-11-09):

| Punto | Resultado |
|-------|-----------|
| Starter web en Boot 4 | `spring-boot-starter-webmvc` (Spring Initializr). La versión del parent es `4.1.2`; Initializr la escribe como `4.1.2.RELEASE`, que no existe en Maven Central. |
| `RestClient` y `spring.http.clients.*` | En Boot 4 están en un módulo aparte: hace falta `spring-boot-starter-restclient`. |
| openapi-generator 7.26.0 con Boot 4.1.2 y Jackson 3 | Compila con `useSpringBoot4` y `useJackson3`. Los modelos usan `@NotNull` de `jakarta.validation` aun con `useBeanValidation=false`, así que se añade solo `jakarta.validation-api` (sin validador). Usan `org.springframework.lang.Nullable`, obsoleto en Spring 7: solo produce un aviso de compilación. |
| `server.error.include-path` | Por defecto `always` en Boot 4.1.2; se fija en `never` (Principio IV). Desde Boot 4 la propiedad es `spring.web.error.include-path` (005). |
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

Resultado de los puntos verificados en la fase de peticiones no previstas de 005 (2026-12-13):

| Punto | Resultado |
|-------|-----------|
| Propiedades de error en Boot 4.1.2 | `server.error.*` figura como retirada (`replacement: spring.web.error.*`): las propiedades vigentes son `spring.web.error.*`. |
| Clases de Boot 4 | `org.springframework.boot.webmvc.error.ErrorController`, `org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory` y `org.springframework.boot.web.servlet.FilterRegistrationBean`. `BasicErrorController` se retira solo al haber otro `ErrorController`. |
| TRACE | Con el conector por omisión, Tomcat lo rechaza con 405 antes del filtro (también en una ruta que no existe, donde debe ser 404). Con `setAllowTrace(true)` llega al filtro, que lo responde. |
| Métodos desconocidos (`PROPFIND`, `LOCK`…) | Tomcat los entrega al servlet y Spring no los resuelve como 405 por sí solo: los responde el filtro. |
| Filtro de formularios | `OrderedFormContentFilter` (orden -9900) lee el contenido de PUT, PATCH y DELETE; el filtro de entrada se registra en `HIGHEST_PRECEDENCE + 10` y responde antes. |
| Parámetros mal codificados | Tomcat los ignora y registra el valor; por eso se decodifica la consulta en crudo, antes de que nadie pida un parámetro. |
| Conversión de Spring | Admite `+1` y `1e1` como entero o decimal, y un valor vacío toma el valor por omisión: por eso la forma se comprueba en crudo. |
| Coerción de números | `MapperFeature.ALLOW_COERCION_OF_SCALARS` existe en Jackson 3.1.7 y desactivada rechaza `"-31.42"` como número. |
| `OPTIONS` en rutas publicadas | Spring MVC responde `200` con el `Allow` real; los interceptores también se ejecutan para él, así que la comprobación de parámetros solo se aplica a GET y HEAD. |
| `OPTIONS *` | La responde el contenedor con `200` y `Allow: GET, HEAD, POST, PUT, DELETE, OPTIONS, TRACE`, antes del filtro (comprobado contra el jar, 2026-12-13). |

Resultado de los puntos verificados en la fase del acceso de operación de 005 (2026-12-13):

| Punto | Resultado |
|-------|-----------|
| Contexto de gestión | Con `management.server.port` distinto del de la API, Spring Boot crea un contexto hijo con su propio servidor. Los filtros y el conector de la aplicación no le llegan; los `@ControllerAdvice` y el `RequestBodyAdvice` de la aplicación sí le valen. |
| Contenido declarado en un GET de salud o métricas | Ni el `RequestBodyAdvice` de `RequestLimits` ni la lectura del primer byte de las operaciones de Actuator (`OperationHandler.handle(HttpServletRequest, @RequestBody(required=false) Map<String,String>)`, con `EmptyBodyCheckingHttpInputMessage`; causa **probable**, no comprobada línea a línea) deben ver el contenido de esa petición, y Tomcat descarta el contenido no leído antes de dar la respuesta por entregada. Con `ContentlessRequest` y la respuesta entregada entera, el GET responde `200` sin esperar, con JSON de 300 MB declarados o con un formulario (comprobado). |
| Respuesta con tamaño | La respuesta se entrega entera, con `Content-Length`, mediante `ContentCachingResponseWrapper` y `flushBuffer`: por partes, el cierre dependería del contenido que no llega y las pruebas que leen la respuesta completa lo esperarían. |
| `/error` en el acceso de operación | El filtro lo responde `404`. |
| Consulta mal formada a las métricas | `?tag=x` (sin `nombre:valor`) lanza una `ResponseStatusException` 400 de Actuator y `?tag=%ZZ`, un `InvalidParameterException` de Tomcat al leer los parámetros. `ApiExceptionHandler` los trata como errores del cliente: `400` sin registro de error (`OperationsClientErrorsTest`). Una etiqueta bien formada sin medidas es `404`. |
| Clase de configuración de gestión | Con la lista `ManagementContextConfiguration.imports` basta una clase sin `@Configuration` con métodos `@Bean`. |

Resultado de los puntos verificados en la fase de construcción de 005 (2026-12-13):

| Punto | Resultado |
|-------|-----------|
| Índices de las imágenes | Consultados el 2026-12-13 con `docker buildx imagetools inspect`: `eclipse-temurin:25-jdk` `sha256:a3004be8...` y `eclipse-temurin:25-jre` `sha256:daac5882...` (índices multiplataforma). La imagen final trae Java 25.0.5.1 y no trae `javac`, `mvn`, `npm` ni un compilador de C. |
| Suma de Maven 3.10.3 | La SHA-256 del `.zip` es `2de8fb0e...` y la del `.tar.gz`, `b1700e1b...`; ambas descargas coinciden con la SHA-512 que publica Maven Central. En `eclipse-temurin:25-jdk` no hay `unzip`, `curl` ni `wget`: el wrapper descarga el `.tar.gz` con Java y compara con la suma del `.zip`, así que la imagen resuelve la distribución en el `Dockerfile` (ver arriba). |
| Validación detiene la construcción | En una copia temporal de `backend/`, con un dígito cambiado, `./mvnw -v` termina con `Failed to validate Maven distribution SHA-256` y salida 1; con la suma correcta, con 0. |
| `maven-site-plugin` | Sin `<version>`, Maven advierte que falta; se fija en 3.22.0, la que resuelve hoy el ciclo de vida de Maven 3.10.3 (comprobado con `dependency:resolve-plugins`). |
| Código generado | Con las versiones fijadas, `./mvnw clean verify` y `dependency:go-offline` terminan en verde y `target/generated-sources` es idéntico al anterior salvo la fecha de `@Generated`. |

Resultado de los puntos verificados en el cierre de 005 (2026-12-13), con Docker y los pasos 2 a 7 de `quickstart.md`:

| Punto | Resultado |
|-------|-----------|
| Registro del conector ante cabeceras mal formadas | Por privacidad, la cabecera recibida no se registra. El procesador HTTP de Tomcat (`org.apache.coyote.http11.Http11Processor`) escribe en INFO la línea de cabecera que no pudo analizar, con su traza, la primera vez que lo hace cada instancia del procesador, y en DEBUG las siguientes; el analizador de cookies (`org.apache.tomcat.util.http.parser.Cookie`) escribe en INFO, y luego en DEBUG, la cabecera `Cookie` recibida con una cookie no válida. Ambos loggers están en `ERROR` en `application.yaml`: sin INFO ni DEBUG y con los errores propios del conector (un 500, un fallo al terminar la respuesta, una cabecera de respuesta no válida). `ConnectorLogPrivacyTest` envía 30 peticiones mal formadas, con un marcador cada una, a los dos accesos, y comprueba que ninguna línea lo contiene; además exige que esos dos loggers no tengan INFO ni DEBUG, porque la primera línea INFO es única por instancia y la salida sola no lo detectaría. Repetido con `org.apache` en DEBUG, tampoco aparece ningún marcador. |
| Topes con proveedores simulados en la imagen | Con `OPEN_METEO_LIMIT_PER_MINUTE=10` y `GEONAMES_LIMIT_PER_HOUR=6`: 20 ubicaciones distintas, 2 identificaciones (6 créditos) y 18 respuestas `503`; 60 ciudades distintas, 8 llamadas más y 52 `503`. Ningún rechazo por saturación tardó más de 60 ms. 100 consultas de clima y 100 de pronóstico de una ciudad llamaron una vez al proveedor por tipo. |
| Contenido declarado enorme en la imagen | 745 peticiones de 300 MB declarados a `nearest-city` desde 4 clientes en 10 s: todas `413`, y la memoria del backend y del frontend no cambió (158 MiB y de 71 a 80 MiB). |
| Proveedores reales con topes bajos | El recorrido de 001 a 004 en los dos temas hizo 8 llamadas a Open-Meteo (4 búsquedas, 2 `/v1/get`, 1 clima y 1 pronóstico) y 2 identificaciones a GeoNames (6 créditos), según `http.client.requests`; el resto se atendió con respuestas guardadas. Con los topes en 20, 30 y 30 para Open-Meteo y 12 y 12 créditos para GeoNames no había forma de pasarse. La etiqueta `uri` de GeoNames conserva la plantilla (`username={username}`), no el valor. |
| No verificable en un tiempo razonable | El cambio de día en la ciudad, las 2 h de desactualizado y las 10 000 ciudades con 1 000 guardadas se comprueban con `SavedResponsesAcceptanceTest`, `ObservedForecastTest` y `RecentResponsesTest`, con reloj simulado. |
