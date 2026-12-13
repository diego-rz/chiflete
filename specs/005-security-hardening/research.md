# Research: Endurecimiento del servicio

**Feature**: 005 | **Date**: 2026-12-12 | **Plan**: [plan.md](./plan.md)

Los puntos marcados **Probado** se comprobaron con un prototipo en un directorio temporal, fuera del
repositorio y sin llamar a los proveedores. Los marcados **Pendiente** indican la tarea que los
comprueba.

## R1. Topes: ventana deslizante exacta en la capa de aplicación

**Decisión**: una clase `ProviderGate` (`application.service`, Java puro) lleva, por proveedor, el consumo
**en curso** (reservado y sin terminar) y, por período, una cola de consumos **terminados** `(instante del
final, cantidad)` con su suma. Admite una petición si, en todos los períodos de todos los proveedores que
necesita, `en curso + terminados dentro del período + cantidad ≤ tope`. Todo ocurre bajo un único cerrojo y
sin E/S dentro: o se reserva el consumo completo o nada (FR-001, FR-002, FR-007, SC-001).

- **Un consumo en curso no caduca; su período empieza cuando termina la llamada.** Entre la reserva y la
  llamada puede pasar tiempo: `nearest-city` llama a Open-Meteo después de GeoNames. Así el tope se cumple
  tanto si el proveedor cuenta la llamada al empezar, al terminar o en cualquier momento intermedio.
  *Demostración*: de las llamadas contadas en un mismo período `P`, sea `j` la última que se reservó, en
  `r_j`. Cualquier otra, `i`, se reservó antes y se contó en `c_i`, con `c_j − c_i < P`. Como
  `r_j ≤ c_j < c_i + P ≤ fin_i + P`, al reservar `j` la llamada `i` estaba en curso o dentro del período, y
  se sumó. Por tanto, entre todas no pasan del tope.
- **Siempre se cierra**: `acquire` devuelve una reserva `AutoCloseable` que se usa con `try-with-resources`.
  Cada llamada termina la suya en un `finally`, con éxito, fallo, tiempo agotado o `Error`, y `close()`
  termina las que no llegaron a llamar. Terminar dos veces no tiene efecto. Las llamadas tienen plazo
  máximo, así que ningún consumo queda retenido.
- **Consumo**: Open-Meteo, 1 por llamada. GeoNames, 3 por llamada. `nearest-city` reserva 3 + 1 de una
  vez. No se devuelve consumo: si GeoNames falla, el 1 de Open-Meteo queda contado desde el cierre. El error
  es siempre del lado prudente.
- **Sin credencial de GeoNames** no se reserva nada: se responde 502 antes (`NearbyPlaceFinder.isConfigured()`).
- **Memoria**: la cola mayor tiene como máximo 8 000 elementos.
- **Reloj**: el `Clock` que ya se inyecta. Si retrocede, la ventana se alarga, que es el lado seguro.
  **Límites conocidos**: un salto del reloj hacia delante vacía la ventana antes de tiempo, y una llamada
  que el servicio da por agotada podría contarse más tarde en el proveedor. Los absorbe, en parte, el margen
  del 20 % entre el tope y el cupo.

**Probado** con un prototipo y una simulación por eventos: una tanda de 266 identificaciones con GeoNames a
2 s y llamadas directas hasta llenar el tope, seguida de demanda continua al cumplirse los 60 s. Además, 300
secuencias aleatorias de 15 minutos con ráfagas, demoras de hasta 4 s, fallos y tiempos agotados.

| La ventana empieza | Máximo de llamadas en 60 s, contadas al inicio / al final / en medio | Aleatorias |
|---|---|---|
| en la reserva (descartado) | 746 / 960 / 937 | 483 / 484 / 483 |
| al terminar la llamada (elegido) | **480 / 480 / 480** | 480 / 480 / 480 |

Con 40 000 tareas en hilos virtuales reales, incluidas excepciones, `Error` e interrupciones, el consumo en
curso terminó en 0.

**Por qué**: el requisito dice "en ningún período", no "por minuto de reloj".

**Alternativas**:
- *Contar desde la reserva*: más simple, pero supera el tope cuando la llamada llega después (tabla anterior).
- *Contador por ventana fija*: más simple, pero admite hasta el doble del tope a caballo de dos ventanas.
- *Token bucket*: admite la ráfaga inicial más la recarga, así que tampoco cumple "en ningún período".
- *Librería (Bucket4j, Resilience4j)*: dependencia nueva para unas 60 líneas, y ninguna ofrece la
  reserva atómica de varios proveedores con consumos distintos.

## R2. Cómo informan los proveedores de que su cupo está agotado

**Open-Meteo** (verificado en su código publicado, no provocando el límite): HTTP 429 con
`{"error":true,"reason":"…"}`.

| Motivo | Cabecera `X-RateLimit-Window` | Tratamiento |
|---|---|---|
| "Minutely API request limit exceeded…" | 60 | Pausa de 60 s |
| "Hourly…" o "Daily API request limit exceeded…" | 3600 u 86400 | Pausa de 15 min |
| "Too many concurrent requests" | ausente | No es cupo agotado: fallo del proveedor (502), sin pausa |
| Otro 429 | — | Pausa de 15 min ("cualquier otro caso", FR-005) |

Se lee primero la cabecera y, si falta, el comienzo de `reason`. El texto del proveedor nunca se registra
ni se devuelve.

**GeoNames** (documentación de sus códigos): `status.value` 18 (diario), 19 (por hora) y 20 (semanal)
significan cupo agotado, siempre con pausa de 15 min. Los demás códigos no cambian.

Cupos confirmados el 2026-12-12: los de "Assumptions" de la spec.

**Pausa**: si ya hay una, se conserva el final más lejano. La petición que recibe el aviso también
responde 503: es una petición válida no atendida por cupo agotado (FR-009).

**Alternativa descartada**: usar `Retry-After`. FR-005 fija las duraciones.

## R3. Frontera entre capas

**Decisión**:
- Los adaptadores señalan el cupo agotado con `ProviderQuotaExhaustedException(perMinute)` (puerto de
  salida, sin mensaje ni causa, como las existentes).
- `Reservation.call(proveedor, llamada)` (R1) vuelve a mirar la pausa justo antes de llamar, la inicia si
  recibe el aviso y lanza `ProviderBusyException(proveedor, motivo)`.
- `ApiExceptionHandler` la traduce a `503 {"code":"SERVICE_BUSY"}`.
- Las métricas salen por un puerto, `UsageMetrics`, con un adaptador de Micrometer.

Orden en cada servicio: validar → respuesta guardada → topes → proveedor. Así una petición inválida no
consume (FR-026, FR-080) y una respuesta guardada se sirve aunque haya saturación (FR-065).

**Alternativa descartada**: un interceptor del cliente HTTP. Contaría llamadas, pero no podría rechazar
`nearest-city` antes de la primera (FR-007) y pondría la regla en un adaptador.

## R4. Configuración de los topes

`chiflete.limits.open-meteo.{per-minute,per-hour,per-day}` y `chiflete.limits.geonames.{per-hour,per-day}`,
con variables `OPEN_METEO_LIMIT_PER_MINUTE`, `_PER_HOUR`, `_PER_DAY`, `GEONAMES_LIMIT_PER_HOUR` y
`_PER_DAY`. Se enlazan con `@ConfigurationProperties` a un record cuyo constructor exige enteros
positivos y nombra la propiedad en el mensaje. Spring detiene el arranque y lo informa (FR-003, FR-004).

**Alternativa descartada**: `spring-boot-starter-validation`, una dependencia para una comparación.

**Pendiente** (T010): que el mensaje de arranque nombre la propiedad también con un valor no numérico.

## R5. Respuestas guardadas

**Decisión**: una clase propia `RecentResponses<V>` (`application.service`) sobre un `LinkedHashMap` en
orden de inserción, con cerrojo y sin E/S dentro. Máximo 1 000 por tipo, 5 minutos desde que respondió el
proveedor; servir no prolonga (FR-061, FR-064).

- **Clave**: record `CityCoordinates(double, double)` que normaliza `-0.0` a `0.0` (FR-060).
- **Clima**: se guarda la `WeatherObservation` del proveedor, no el resultado, para recalcular `stale` en
  cada petición (FR-067, FR-068).
- **Pronóstico**: se guardan los días y la zona de la ciudad, que el proveedor ya devuelve en `timezone`.
  Solo se sirve si el primer día es la fecha actual en esa zona (FR-066). Si la zona falta o es ilegible,
  la respuesta se entrega, pero no se guarda.
- No se guardan fallos ni pronósticos vacíos (FR-063).
- Una edad negativa (reloj que retrocede) se trata como vencida.
- Dos consultas simultáneas sin respuesta guardada llaman las dos (Edge Cases): no se agrupan.

**Alternativas**:
- *Spring Cache + Caffeine*: dos dependencias, descarte por uso y no por antigüedad, y anotaciones en una
  capa que no conoce Spring.
- *Caché HTTP en Next.js*: duplicaría el plazo, fuera del control del backend, y contradice FR-071.

## R6. Métodos, rutas y cabeceras en el frontend

**Problema**: FR-027 y FR-038 piden una respuesta uniforme para cualquier método y ruta, y hay respuestas
que Next.js genera sin pasar por los Route Handlers ni por `headers()` (redirecciones de normalización,
rutas de página, errores propios).

**Decisión**. **Probado** en el build standalone con Node 24.24.0:

1. `src/instrumentation.ts`, la convención oficial de arranque, carga solo en Node
   `src/instrumentation-node.ts`, que se suscribe al canal `http.server.request.start` de
   `node:diagnostics_channel`. El canal entrega petición y respuesta antes de que Next.js las procese.
2. `src/lib/request-guard.ts` hace cuatro cosas con ellas:
   - pone las cabeceras de protección en la respuesta;
   - cambia un método no admitido por uno que Next.js ya rechaza con 405. En las páginas se admiten GET y
     HEAD; en `/api/*`, los siete que un Route Handler puede atender;
   - dirige a la ruta 404 de la API los caminos de `/api/` con codificación no válida o con barra final;
   - marca en una cabecera interna las consultas de `/api/` con codificación no válida, porque Next.js
     las normaliza antes del Route Handler. La cabecera se borra siempre antes, así que el cliente no
     puede fijarla.
3. `src/app/api/[[...path]]/route.ts` responde 404 con el cuerpo del contrato, y cada ruta exporta los
   métodos que no admite como 405 con el mismo cuerpo.

4. Cada ruta exporta también su propio `OPTIONS`, porque la respuesta automática de Next.js anunciaría los
   métodos que solo se exportan para rechazarlos.

La guarda nunca lanza: un error propio se registra en una línea sin datos de la petición, y la petición sigue.

Respuestas (HEAD acompaña siempre a GET):

| Destino | Métodos admitidos | OPTIONS | Resto de métodos registrados |
|---|---|---|---|
| Página y recursos del frontend | GET, HEAD | 405 | 405 |
| `/api/*` del frontend con GET | GET, HEAD, OPTIONS | 204, `Allow: GET, HEAD, OPTIONS` | 405 con el mismo `Allow` |
| `/api/nearest-city` | POST, OPTIONS | 204, `Allow: OPTIONS, POST` | 405 con el mismo `Allow` |
| Backend, rutas publicadas de los dos accesos | los del contrato o GET, HEAD; y OPTIONS | 200 con `Allow` | 405 |
| Ruta no publicada | ninguno | 404 | 404 |

Resultados: los de la tabla, también en la imagen construida; 5 de 5 cabeceras en 308 y 404, ninguna
cabecera de producto y ningún registro de error. La barra final en `/api/` da 404.

**Riesgo**: Node documenta los canales HTTP integrados como experimentales. Si uno dejara de emitir, el
servidor arrancaría sin avisar. Las E2E no bastan para detectarlo: usan el Node de quien las ejecuta, no el
de la imagen, y ningún flujo automático ejecuta las pruebas en las propuestas de actualización. Por eso:
- la comprobación de salud del contenedor pide `/api/%ZZ` y exige 404, una respuesta que solo da la guarda
  y que no llega al backend. **Probado**: el contenedor queda `healthy` con la guarda y `unhealthy` sin ella;
- `quickstart.md` (paso 6) comprueba la guarda en la imagen construida, y es obligatorio al crear la imagen,
  al renovar su índice y al actualizar Next.js: si una versión futura respondiera 404 a ese camino por sí
  misma, la comprobación de salud no distinguiría si la guarda actúa;
- `headers()` mantiene las cabeceras en la página y la API, pero no en las redirecciones (R7).

**Alternativas**:
- *`proxy.ts` (antes middleware)*: probado. No atiende todos los métodos, obliga a pasar por él todos los
  contenidos y su uso normal para CSP (nonce) exige renderizado dinámico.
- *Servidor propio en lugar de `server.js`*: el modo standalone no lo admite sin mantener una copia del
  arranque.
- *API con Pages Router*: reescribiría las rutas y pruebas de 001 a 004.
- *Exigirlo al borde*: la spec lo pide a la aplicación.

## R7. Política de recursos y demás cabeceras

**Decisión**: una sola definición, `src/lib/security-headers.ts`, que usan la guarda (R6) y `headers()`:

| Cabecera | Valor | FR |
|---|---|---|
| `Content-Security-Policy` | `default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'` | FR-031, FR-032 |
| `X-Frame-Options` | `DENY` (navegadores sin `frame-ancestors`) | FR-032 |
| `X-Content-Type-Options` | `nosniff` | FR-033 |
| `Referrer-Policy` | `strict-origin-when-cross-origin` | FR-034 |
| `Permissions-Policy` | `geolocation=(self), camera=(), microphone=()` | FR-035, FR-036 |

Además, `poweredByHeader: false` e `images.unoptimized: true`, para no publicar una ruta de imágenes que
no se usa. `/api/*` añade `Cache-Control: no-store` (FR-071).

**Única relajación (FR-039)**: `script-src 'unsafe-inline'`. Next.js escribe en el HTML estático scripts
propios cuyo contenido cambia en cada build.
- *Nonce*: exige generar cada página por petición, y se perdería la página estática.
- *Hashes*: no hay soporte oficial para scripts en línea; habría que reescribir el HTML compilado.
- *SRI*: experimental en Next.js, y no cubre los scripts en línea.

Limita el efecto de la relajación que no se inserta HTML de terceros ni del usuario, que React escapa todo
texto y que `connect-src` queda en el propio origen. En desarrollo se añade `'unsafe-eval'`, que React usa
solo ahí.

`style-src` no necesita relajación: el único estilo escrito en el HTML del servidor, el de la escena
neutra de `WeatherScene`, pasa a una clase de `globals.css` con los mismos valores (`var(--background)`).
Los estilos que React aplica desde JavaScript no están sujetos a la política.

No se incluye `upgrade-insecure-requests`: HTTPS es una condición del borde (FR-082) y rompería el uso
local por HTTP.

**Probado**: la batería E2E completa más dos recorridos, sin avisos de política, y la página no se muestra
en un marco ajeno. La página 404 que Next.js trae por defecto usa estilos en línea y se ve sin ellos: es
legible, queda fuera del recorrido de SC-007 y no se sustituye para no añadir una pantalla.

## R8. Contenido acotado

**Backend**. **Probado** por socket, con contenidos de hasta 300 MB y con la memoria estable:
- Un `HandlerInterceptor`, que se ejecuta tras elegir la operación (404, 405, 415 y 406 ya resueltos),
  rechaza el tamaño declarado mayor de 1024 con 413, sin esperar contenido.
- Un `RequestBodyAdvice` lee como máximo 1025 bytes cuando no se declara el tamaño.
- Un filtro (R9) oculta el contenido a las rutas que no lo aceptan (FR-081).

**Frontend** (`/api/nearest-city`). **Probado**: 415 si el tipo no es `application/json` con parámetros
opcionales; 413 por tamaño declarado o al pasar de 1024 bytes leídos, cancelando la lectura; después, 400.

**Frontend, rutas y métodos que no aceptan contenido** (FR-081, SC-005). Ningún código propio lo lee. Node
responde enseguida y, si el cliente sigue enviando por una conexión persistente, recibe y descarta lo demás:
los bytes recibidos dependen del cliente, pero no se interpretan ni se acumulan. **Probado** con Node 24.24.0
en GET y en métodos rechazados, en la página y en la API: primera respuesta en menos de 50 ms, y un pico de
memoria del proceso de 193 MB tanto con 300 MB como con 1,2 GB. Por eso la prueba mide la respuesta
inmediata y que el pico no crece con el tamaño, y no los bytes recibidos. Cerrar la conexión para cortar el
envío se descartó: el cliente podría perder la respuesta, y el requisito no lo pide. El borde limita el
tamaño total (FR-082).

**Alternativas descartadas**: `server.tomcat.max-http-form-post-size` solo limita formularios, y
`max-swallow-size` limita lo que se descarta tras responder, no lo que se acepta.

## R9. Respuestas coherentes en el backend

**Probado** (tabla de unos 120 casos en los dos accesos):

- `ApiExceptionHandler` traduce ruta inexistente, método, tipo, formato pedido y contenido ilegible, con
  `application/json` explícito para que el cuerpo salga aunque se pida otro formato en un 404 o 405. El
  406 no lleva cuerpo.
- `ApiErrorController`, un `ErrorController` propio, da el cuerpo del contrato a los errores que no llegan
  a Spring MVC.
- `RequestGuardFilter` hace cuatro cosas: oculta el contenido a las operaciones que no lo aceptan, pone
  `Cache-Control: no-store`, da 404 antes que 405 en rutas no publicadas y no publica `/error`. Las rutas
  publicadas se toman de las constantes `PATH_*` generadas del contrato.
- El interceptor valida los parámetros en crudo antes de la conversión de Spring, que admite formas que
  FR-023 y FR-024 no admiten: coordenadas `[+-]?\d+(\.\d+)?`, posición de inicio y cantidad solo dígitos,
  y consulta con codificación UTF-8 válida (FR-079). La codificación se mira después del tamaño (FR-080).
- `CitySearchQuery` comprueba `0 ≤ offset ≤ 99` antes de sumar `offset + limit`.
- `spring.jackson.mapper.allow-coercion-of-scalars: false`: un texto no vale como número (FR-025).
- Sin recursos estáticos (`spring.web.resources.add-mappings: false`).
- El aviso de ruta no encontrada del `DispatcherServlet`, que incluye la ruta pedida, se silencia (FR-030,
  FR-053).
- OPTIONS responde 200 con `Allow` en las rutas publicadas: es la respuesta del protocolo, no una
  operación (tabla de R6).
- Se valida el valor ya decodificado: en una URL, el `+` literal es un espacio, así que `+1.5` se rechaza y
  `%2B1.5` se acepta.
- Las propiedades `server.error.*` pasaron a `spring.web.error.*` en Spring Boot 4: se migran para que
  sigan aplicándose, también en el acceso de operación.

**Frontend**: los Route Handlers dejan de convertir los parámetros con `Number()` y los reenvían como
texto. La regla del formato queda en un solo sitio, el backend.

## R10. Cancelación y espera de la búsqueda

- `callBackend` admite la señal de la petición entrante y la combina con `AbortSignal.any`. Si el cliente
  se fue, el resultado es `CANCELLED` con nivel informativo. **Probado** en GET y POST (FR-011, FR-056).
  La señal solo se combina si se pasa, así que las pruebas existentes de `callBackend` no cambian.
- La espera de 300 ms es una pausa cancelable dentro de `useLatestRequest.run`: escribir de nuevo la
  aborta con el mismo mecanismo que ya descarta respuestas antiguas. El estado "cargando" se fija antes de
  la espera (FR-012). No hace falta otro temporizador ni otra librería. "Ver más resultados" no espera.

## R11. Acceso de operación

`management.server.port: ${MANAGEMENT_PORT:8081}`, sin índice (`management.endpoints.web.discovery.enabled:
false`) y con `health` y `metrics` como hasta ahora. **Probado**: 404 en el puerto de la API y el mismo
contenido en el 8081.

Ese acceso es otro contexto web, al que no llegan los filtros de la aplicación. `RequestGuardFilter` se
registra también en él con una configuración de gestión declarada en
`META-INF/spring/org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration.imports`,
el mecanismo de Spring Boot. La clase no lleva `@Configuration`, para que el escaneo de la aplicación no
la registre dos veces.

**Alternativa descartada**: reglas de ruta en el mismo puerto. No separa los accesos (FR-040).

## R12. Imágenes base

`etiqueta@sha256` en los dos Dockerfile. La imagen de Node se declara una sola vez (`AS base`) para las dos
etapas. Índices multiplataforma consultados el 2026-12-12, que se vuelven a consultar al implementar:

| Imagen | Índice |
|---|---|
| `node:24-alpine` | `sha256:0b019592717d952c939500c73f855a8441f7b6d0b9ad4b4cdcaf086c7de477c4` |
| `eclipse-temurin:25-jdk` | `sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677` |
| `eclipse-temurin:25-jre` | `sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a` |

**Gestores de paquetes (FR-046)**: la etapa final del frontend borra npm, npx, corepack y yarn antes de
cambiar de usuario. La alternativa de copiar solo `node` sobre `alpine` obliga a instalar `libstdc++` con
`apk`, una descarga sin fijar (SC-008). La imagen JRE no trae compilador.

**Probado** con Docker: las dos imágenes se construyen con estos índices; no contienen gestores de paquetes de
Node ni compiladores, y la aplicación arranca y responde. La del frontend trae Node 24.24.0.

## R13. Herramienta de construcción y sus dependencias

**Suma de comprobación**. **Probado**: `distributionSha256Sum` en `maven-wrapper.properties`. Con el valor
correcto construye y con otro se detiene. Maven Central solo publica la SHA-512 del archivo: se verificó
con ella la descarga y se calculó la SHA-256,
`1f6d9909266510f039f59aa0e13dcd2c66da85f043e56276e41f2918f8bddaff` (Maven 3.10.0).

**Dependencias de los plugins (FR-078)**. Las versiones se fijan solo en `backend/pom.xml`, como
dependencias de cada plugin que las arrastra, con la versión más reciente compatible. **Probado**: la
batería pasa y el código generado es idéntico. Actualizar solo los plugins no equivale, porque sus versiones
nuevas declaran las mismas dependencias. La comprobación del cierre incluye los plugins y la propia
distribución de Maven (T067).

## R14. Propuestas de actualización

`cooldown: { default-days: 7 }` en los cuatro ecosistemas de `dependabot.yml`. Verificado en la
documentación de GitHub: los cuatro admiten `default-days` (Docker y GitHub Actions, solo esa opción) y el
plazo no se aplica a las actualizaciones de seguridad (FR-048). El ecosistema `docker`, ya configurado,
propone las de las imágenes (FR-045). **Pendiente** (T070): que las primeras propuestas actualicen el
índice de una etiqueta sin cambios; solo se ve tras integrar.

## R15. Entorno local

Por servicio en `compose.yaml`: `mem_limit`, `cpus`, `pids_limit`, `cap_drop: [ALL]`,
`security_opt: [no-new-privileges:true]`, `read_only: true` y `tmpfs`.

| Servicio | Memoria | CPU | Procesos | Temporales |
|---|---|---|---|---|
| backend | 768 MB | 1 | 256 | `/tmp` (Tomcat) |
| frontend | 512 MB | 1 | 128 | `/tmp` |

Salud: el backend se consulta en el 8081 con el mecanismo actual (`bash` y `/dev/tcp`); el frontend, con
`node -e` y `fetch`, sin añadir herramientas: pide `/api/%ZZ` y exige 404, con lo que comprueba a la vez el
servidor y la guarda (R6).

**Probado** con Docker y estos valores: los dos contenedores quedan `healthy`, con solo `/tmp` como temporal y
sin errores de escritura. `/app/.next/cache` no hace falta. En reposo ocupan 146 MB y 44 MB. Falta el
recorrido completo con los proveedores reales (T064).

## R16. Pruebas de archivos de construcción y entorno

Se prueban desde JUnit leyendo los archivos del repositorio, como ya hace `HexagonalArchitectureTest` con
el código. El YAML se lee con SnakeYAML, que Spring Boot ya trae. Se evita así otra herramienta y entran en
`make test`. Lo que exige construir imágenes o levantar contenedores se comprueba con
[quickstart.md](./quickstart.md).
