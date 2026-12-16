# Chiflete — Frontend

Pantalla web mobile-first para buscar una ciudad, o usar la ubicación del usuario, y ver su clima
actual y el pronóstico de los próximos 7 días. El navegador solo habla con este servidor Next.js; sus Route Handlers (`/api/*`) llaman al
backend.

- **Stack**: Next.js 16.4 (App Router, `output: "standalone"`), React 19.3, TypeScript 5.9 en modo
  `strict`, Tailwind CSS 4.3.
- **Contrato**: los tipos de `src/lib/api-types.ts` se generan desde
  [`../contract/openapi.yaml`](../contract/openapi.yaml) con `openapi-typescript`. El archivo no se
  versiona ni se edita: se regenera solo antes de `dev`, `build` y `test`.
- **Textos**: todo texto visible sale de [`src/i18n/messages/es.json`](src/i18n/messages/es.json)
  mediante `t(key)` (Principio VIII). Una prueba falla si un componente tiene texto incrustado.
- **Llamadas al backend**: `src/lib/backend-client.ts` lee `BACKEND_URL` en cada petición, corta a
  los 5 s y registra una línea JSON por llamada (`SEARCH`, `CURRENT_WEATHER`, `NEAREST_CITY` o
  `DAILY_FORECAST`),
  sin la URL, la query string, el cuerpo ni IPs. Acepta `POST` con cuerpo JSON para
  `/api/nearest-city`. Su resultado (`outcome`) es `SUCCESS`, `ERROR`, `SERVICE_BUSY`, `CANCELLED`,
  `TIMEOUT` o `UNAVAILABLE` (ver "Servicio saturado, espera y cancelación").

## Pantalla y estados

Componentes en `src/components/`: `CitySearch` (cuadro, búsqueda desde 3 caracteres y tandas de
5), `CityResultList` y `LoadMoreButton`, `CurrentWeatherCard`, `ErrorMessage` y `StaleWarning`.
`src/lib/use-latest-request.ts` descarta las respuestas fuera de orden. Desde 005, `CitySearch` espera
300 ms sin cambios antes de buscar y todos los errores distinguen el servicio saturado (ver la sección
siguiente).

## Servicio saturado, espera y cancelación (005)

Ver [ADR 0005](../docs/adr/0005-uso-acotado-de-proveedores.md) y el
[contrato 1.4.0](../contract/openapi.yaml).

- **Mensaje**: cuando el backend rechaza una petición válida por saturación (`503
  {"code":"SERVICE_BUSY"}`: tope propio alcanzado o cupo agotado del proveedor), la pantalla muestra
  "El servicio está saturado. Inténtalo de nuevo más tarde." (`error.busy` en `es.json`) en el lugar
  del error de esa operación: la búsqueda, "Ver más resultados" (debajo de la lista, que se
  conserva), la ubicación, la ficha del clima y el pronóstico (donde sustituye a "No se pudo cargar
  el pronóstico"). Es el mismo `ErrorMessage` con `kind="busy"`, así que conserva su `role="alert"`,
  el icono y el ancho de 320 px. Cada lugar conserva su forma de reintentar ("Actualizar" recarga el
  clima y el pronóstico; "Reintentar", solo el pronóstico; el botón de ubicación; la siguiente
  búsqueda). Nada se reintenta solo.
- **Cuándo es "saturado"**: `failureKind` (`src/lib/api-error.ts`) devuelve `"busy"` **solo** con el
  estado 503 y el código `SERVICE_BUSY`. Un 502, un 504, un 503 con otro código o sin cuerpo JSON, un
  502 con ese código y un fallo de red siguen mostrando "Error interno" (o el mensaje propio del
  pronóstico). `fetchJson` es el único `fetch` del navegador hacia el proxy: lanza `ApiError` con el
  estado y el código, nunca con el cuerpo ni la dirección. `useLatestRequest.run` entrega el error
  de la petición más reciente a `onError`, y cada estado con error lleva su `kind`.
- **Espera de 300 ms** (FR-012): `CitySearch` busca cuando pasan 300 ms sin cambios en el texto, con 3
  caracteres o más. Es la pausa de `useLatestRequest.run` (`delayMs`): escribir de nuevo, borrar o
  elegir una ciudad la descarta con el mismo mecanismo que aborta las respuestas antiguas. Desde
  cada cambio la lista anterior deja de mostrarse y aparece "Buscando…", también durante la espera.
  "Ver más resultados" no espera ni borra la lista.
- **Cancelación** (FR-011, FR-056): las cuatro rutas pasan `request.signal` a `callBackend`, que la
  combina con `AbortSignal.timeout(5000)` mediante `AbortSignal.any` (sin señal del cliente usa solo la
  de 5 s). Si el navegador abandona la petición, aborta la llamada al backend, no lanza, registra
  `CANCELLED` con nivel `INFO` (no `WARN`, ni `TIMEOUT` ni `UNAVAILABLE`) y devuelve una respuesta
  vacía de estado 499 que nadie lee.
- **Registro** (FR-054): un 503 con `SERVICE_BUSY` se reenvía igual y se registra con
  `outcome: "SERVICE_BUSY"` y nivel `WARN`. El registro no lleva texto buscado, ubicación ni la URL del
  backend.

## Contenido acotado (005)

`POST /api/nearest-city` es la única operación que acepta contenido: JSON de **1024 bytes** como máximo
(FR-020 a FR-022, FR-026, FR-028; [ADR 0006](../docs/adr/0006-guarda-de-peticiones-del-frontend.md),
research R8). Su ruta decide, en este orden y sin llamar nunca al backend con una petición rechazada:

| Orden | Situación | Respuesta |
|-------|-----------|-----------|
| 1 | `Content-Type` que no es `application/json`, con o sin parámetros (`; charset=utf-8`), o ausente | `415 {"code":"INVALID_REQUEST"}`, sin leer el contenido |
| 2 | `Content-Length` mayor de 1024 | `413 {"code":"INVALID_REQUEST"}`, sin leer ni esperar el contenido |
| 3 | Sin tamaño declarado, más de 1024 bytes al leer | `413 {"code":"INVALID_REQUEST"}`: se deja de leer al llegar el trozo que pasa del límite y no se conserva |
| 4 | Hasta 1024 bytes que no son JSON | `400 {"code":"INVALID_REQUEST"}`, como antes |

- **Una sola definición de la respuesta**: `src/lib/api-responses.ts` (`rejection`) construye el cuerpo del
  tipo `Error` del contrato. También la usan las rutas para el 400 de la consulta mal codificada; los 404 y 405 salen de `notFound` y de
  `readOperationMethods`/`locationOperationMethods`, del mismo archivo (ver "Peticiones no previstas (005)").
- **Memoria constante** (SC-005): `readBounded` (en la ruta) suma los bytes de cada trozo antes de
  guardarlo y deja de leer al pasar el límite, ofrezca lo que ofrezca el cliente.
- **Cierre de la conexión**: el 413 y el 415 llevan `Connection: close`, para que el servidor corte en
  lugar de recibir lo que el cliente siga enviando. Cortar en el mismo instante en que se termina de
  responder hace que un cliente que sigue enviando reciba un reinicio de la conexión que le descarta
  el final de la respuesta, así que el cuerpo se entrega con un margen de `CLOSE_GRACE_MS` (50 ms) antes
  del cierre. Sin margen, entre el 15 y el 40 % de los intentos de 300 MB perdían el cuerpo.
- **Cancelación de la lectura** (413 por lectura): `rejection` la pide (`onDelivered`) en el turno
  siguiente a que Next.js toma el cuerpo JSON, es decir, cuando ya lo escribió en la conexión y 50 ms
  antes del cierre; no en el mismo instante del cierre ni antes de escribir. Cancelar antes de que se
  escriba la respuesta podría dejar al cliente con la cabecera y sin el cuerpo. Medido contra el servidor
  compilado, con clientes que ofrecen 300 MB: 1 600 intentos con 8 clientes simultáneos (413 y 415, con y
  sin tamaño declarado), todos con el estado y el JSON completos, incluido el terminador del cuerpo por
  partes; las E2E de `bounded-content.spec.ts` pasan 360 de 360 tres veces con `--repeat-each=15` y
  120 de 120 con `-g "300 MB" --repeat-each=40`. Una respuesta sin terminador es posible en principio
  (el cliente puede ver el reinicio antes que el final), por eso esas E2E la toleran y exigen el estado y
  el JSON completos.
- **Memoria y bytes aceptados**: Next.js no lee el contenido si la ruta no lo pide, y el servidor
  deja de aceptar al llenarse los búferes del sistema: por conexión se aceptaron unos 6 MiB (5,8 a 7,1 MiB
  en cientos de intentos), tanto con 300 MB como con 1 200 MB ofrecidos. El RSS del servidor pasó de ~100
  MB en reposo a un pico de ~121 MB tras 60 conexiones de 300 MB y de 1 200 MB (el mismo pico), y de
  ~235 MB con 8 clientes simultáneos; no depende de lo ofrecido. El contenido enviado a rutas y métodos que no lo
  aceptan se trata en "Peticiones no previstas (005)"; el límite de tamaño total del borde (FR-082) queda
  para otra fase.
- **Pruebas**: `tests/unit/api/nearest-city-route.test.ts` y `tests/unit/lib/api-responses.test.ts`;
  en E2E, `bounded-content.spec.ts`, con sockets en bruto (`tests/e2e/raw-http.ts`) contra el build y
  el backend simulado, que cuenta lo que recibe.

## Peticiones no previstas (005)

Toda ruta, método, camino o consulta que la API no publica recibe una respuesta coherente: `404`, `405` o
`400` con el cuerpo `{"code":"INVALID_REQUEST"}` del contrato, o ninguno, y sin llamar al backend
(FR-023 a FR-028, FR-079 a FR-081; [ADR 0006](../docs/adr/0006-guarda-de-peticiones-del-frontend.md),
research R6). Orden de decisión (FR-080): 404, 405, 415, 413, 400.

| Petición | Respuesta |
|----------|-----------|
| Ruta de `/api` que no existe, con barra final o con un camino mal codificado | `404` con el cuerpo del contrato |
| Método no admitido en una de las cuatro rutas | `405` con su `Allow` real |
| `OPTIONS` en una ruta publicada | `204` con su `Allow`, sin cuerpo |
| `GET`/`HEAD` con una consulta mal codificada | `400` |
| Método no admitido en la página o en un recurso de `/_next/static` que existe | `405` con `Allow: GET, HEAD` |
| Método no admitido en un recurso de `/_next/` que no existe | `404` (el 404 va antes que el 405) |
| Destino que no es un camino (`*`) | `404`; uno en forma absoluta (`http://host/ruta`) se trata como su camino y consulta |

`Allow` de cada ruta: `cities`, `current-weather` y `daily-forecast` publican `GET, HEAD, OPTIONS`;
`nearest-city`, `OPTIONS, POST`.

- **Guarda** (`src/lib/request-guard.ts`, enganchada en `src/instrumentation.ts` y
  `src/instrumentation-node.ts`): Next.js genera algunas respuestas sin pasar por los Route Handlers
  (redirecciones de normalización, métodos desconocidos, rutas de página y de recursos estáticos). La
  guarda se suscribe al canal `http.server.request.start` de `node:diagnostics_channel`, solo en el
  runtime de Node y una vez por proceso, y cambia la petición antes de que Next.js la procese, de modo que
  lo que Next.js ya sabe hacer dé la respuesta uniforme:
  - método fuera de los admitidos (en la página y en los recursos estáticos, todo salvo `GET` y `HEAD`; en
    `/api/*`, todo salvo los siete que un Route Handler atiende) pasa a `DELETE`, que cada destino
    responde con su `405` o, en una ruta de la API que no se publica, con su `404`. Un `POST` sobre la
    página se reescribe también: Next.js lo trataría como una posible acción de servidor y leería el
    contenido;
  - un recurso de `/_next/static` que existe en el build, con un método no admitido, se dirige además a
    `/`: Next.js responde un `500` con su propia página, así que da el `405` de la página. Todo lo
    demás de `/_next/` (recursos inexistentes, `/_next/image`, `/_next/data`, `/_next/webpack-hmr`...) se dirige
    a la ruta 404 **con cualquier método, GET y HEAD incluidos**, sin llegar a Next.js: solo se publica
    `/_next/static/`. El 404 va antes que el 405. Qué recursos existen se sabe por una lista de los
    archivos de `.next/static` que se recorre una sola vez, la primera vez que hace falta (el directorio de
    trabajo del servidor standalone); la búsqueda es en esa lista, así que lo que envía el cliente
    (`..`, codificaciones) nunca forma una ruta del disco. Si el directorio no se puede leer, nada existe;
  - destino que no empieza por `/` (`*`, que Next.js no sabe interpretar): se dirige a la ruta 404. Un
    destino en forma absoluta (`GET http://host/ruta`), que Next.js redirigiría a la misma URL, se reduce
    a su camino y consulta y sigue las demás reglas;
  - camino con un segmento `.` o `..`, también codificado (`%2e`): se dirige a `/api/not-found`. Next.js lo
    normalizaría y la decisión sobre la ruta y la consulta se tomaría sobre otro camino;
  - camino de la API con barra final o con codificación no válida: se dirige a `/api/not-found`;
  - consulta de la API con codificación no válida: se marca con la cabecera interna `x-chiflete-guard`
    y el Route Handler responde `400`. La guarda borra siempre esa cabecera antes de decidir, así que lo
    que envíe el cliente con ese nombre no tiene efecto.
- **Nunca lanza**: ante una petición sin URL, una cabecera que no se puede escribir o un mensaje
  inesperado, la petición sigue su curso y se escribe una línea JSON (`event: REQUEST_GUARD_FAILED`, solo
  el tipo del error) sin datos de la petición.
- **Ruta 404** (`src/app/api/[[...path]]/route.ts`): `GET` espera `connection()` para ejecutarse en cada
  petición (con `cacheComponents`, un `GET` que no lee la petición se prerrenderiza y el 404 quedaría
  fijado en la compilación); `POST`, `PUT`, `PATCH`, `DELETE` y `OPTIONS` responden también `404`.
- **Métodos de cada ruta**: las cuatro rutas exportan los manejadores que construyen
  `readOperationMethods()` y `locationOperationMethods()` (`src/lib/api-responses.ts`), con una sola
  definición de los `405`, del `Allow` y del `204` de `OPTIONS`.
- **Parámetros como texto**: `cities` reenvía `query`, `offset` (por defecto `"0"`) y `limit=5`;
  `current-weather` y `daily-forecast` reenvían `latitude` y `longitude` tal como llegan
  (`src/lib/forwarded-coordinates.ts`) y no los convierten con `Number()`: uno ausente no se transforma
  en `0` y el formato lo rechaza el backend con `400`.
- **Forma del contenido de `nearest-city`**: tras la lectura acotada, el contenido debe ser UTF-8 válido y
  un objeto JSON con `latitude` y `longitude` numéricos y finitos, en `[-90, 90]` y `[-180, 180]`; si no,
  `400`. Al backend solo se reenvían esos dos campos.
- **Pruebas**: `tests/unit/lib/request-guard.test.ts`, `tests/unit/instrumentation.test.ts`,
  `tests/unit/api/unexpected-requests-routes.test.ts` y `tests/unit/lib/api-responses.test.ts`; en E2E,
  `unexpected-requests.spec.ts` y `unexpected-targets.spec.ts`, con sockets en bruto (`tests/e2e/raw-http.ts`) contra el build, que
  levanta su propio servidor (`tests/e2e/own-server.ts`) para leer lo que escribe en su salida y
  comprobar que no registra errores. Exige el build standalone y `ps`.

## Protecciones del navegador (005)

Toda respuesta que genera la aplicación lleva cinco cabeceras con los valores exactos de
`specs/005-security-hardening/research.md` (R7): la página, los recursos estáticos, la API, los rechazos
(`400`, `404`, `405`, `413`, `415`) y las redirecciones (FR-031 a FR-036, FR-038;
[ADR 0006](../docs/adr/0006-guarda-de-peticiones-del-frontend.md)). Ninguna lleva `X-Powered-By` ni otra
cabecera que identifique el producto (FR-037).

| Cabecera | Valor | Requisito |
|----------|-------|-----------|
| `Content-Security-Policy` | `default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'` | FR-031, FR-032 |
| `X-Frame-Options` | `DENY` (navegadores sin `frame-ancestors`) | FR-032 |
| `X-Content-Type-Options` | `nosniff` | FR-033 |
| `Referrer-Policy` | `strict-origin-when-cross-origin` | FR-034 |
| `Permissions-Policy` | `geolocation=(self), camera=(), microphone=()` | FR-035, FR-036 |

- **Una sola definición**: `src/lib/security-headers.ts` (`securityHeaders()`, `contentSecurityPolicy()`).
  La usan dos mecanismos, y cada cabecera sale una sola vez (los dos fijan el valor, no lo añaden):
  - la guarda de peticiones (`src/lib/request-guard.ts`, ver "Peticiones no previstas (005)") las pone en la
    respuesta que entrega el canal `http.server.request.start`, antes de que Next.js la procese, así que las
    llevan también las que Next.js genera por su cuenta (el `404` y el `405` de texto plano de
    `/_next/static/*`, las redirecciones `308`, el `404` del destino `*`). Un fallo al fijar una cabecera se
    registra sin datos de la petición y no impide las demás;
  - `headers()` de `next.config.ts` (`source: "/:path*"`) las mantiene en la página y la API si el canal de
    Node, que se documenta como experimental, dejara de emitir. No alcanza las redirecciones.
- **`Cache-Control: no-store` en la API (005, US8, FR-071)**: toda respuesta de `/api/*`, correcta o de error
  (el `504` del proxy y los rechazos de la guarda incluidos), lleva `Cache-Control: no-store`, para que el
  único plazo de lo reutilizado sea el de las respuestas guardadas del backend (5 minutos, ADR 0005). Se
  define en `API_CACHE_CONTROL` (`src/lib/security-headers.ts`, aparte de las cinco: las páginas sí se
  pueden guardar) y sale una sola vez por los mismos dos mecanismos: la guarda lo fija en las rutas de
  `/api/` y `headers()` de `next.config.ts` (`source: "/api/:path*"`) lo mantiene si el canal no emitiera.
  Prueba: `browser-protections.spec.ts` (una respuesta de cada clase, con el valor y sin duplicados) y
  `request-guard.test.ts`.
- **`next.config.ts`**: además, `poweredByHeader: false` (sin `X-Powered-By`) e `images.unoptimized: true`
  (no se publica la ruta de optimización de imágenes, que no se usa: `GET` y `HEAD` a `/_next/image` dan 404 desde
  la guarda, sin llegar a Next.js y sin escribir su caché en disco). Las cabeceras `x-nextjs-cache`,
  `x-nextjs-prerender`, `x-nextjs-postponed` y `x-nextjs-stale-time` informan del estado de la caché de la
  plataforma, no identifican el producto, y quedan fuera de FR-037.
- **Única relajación (FR-039)**: `script-src 'unsafe-inline'`. Next.js escribe en el HTML estático scripts
  propios cuyo contenido cambia en cada build; un nonce exigiría generar cada página por petición (se
  perdería la página estática) y los hashes no tienen soporte oficial. `style-src` no se relaja: el HTML
  del servidor no lleva atributos `style`. La escena neutral de `WeatherScene` toma sus valores de la clase
  `.scene-neutral` de `globals.css` (`var(--background)`, los mismos colores de antes), y las escenas con
  condición, la insignia de UV y los retardos de animación fijan sus estilos desde JavaScript (CSSOM), que
  la política no restringe. Cualquier componente nuevo que renderice un `style` en el servidor provocará un
  aviso `securitypolicyviolation`, y los recorridos E2E fallarán.
- **Desarrollo**: `next dev` añade `'unsafe-eval'` a `script-src` (React lo usa solo ahí para reconstruir
  pilas de errores). Lo decide `NODE_ENV === "development"`; el build y las pruebas no lo llevan.
- **Cómo añadir un origen** (una imagen, una API o una tipografía de otro sitio): en `contentSecurityPolicy()`
  añade el origen exacto (`https://cdn.ejemplo.net`, nunca `*` ni un esquema) a la directiva que lo
  necesita (`img-src`, `connect-src`, `font-src`...; si la directiva no existe, se agrega con `'self'` y el
  origen: `img-src 'self' https://cdn.ejemplo.net`). Es un cambio deliberado: el valor exacto está fijado
  en `tests/unit/lib/security-headers.test.ts` y en `tests/e2e/browser-protections.spec.ts`, y en
  `research.md` (R7) y en esta tabla, que deben cambiar en el mismo cambio, con su justificación en el
  plan (FR-039). Un origen que reciba datos de la persona (la ubicación, el texto buscado) contradice
  la privacidad de la funcionalidad y exige una decisión propia.
- **Pruebas**: `tests/unit/lib/security-headers.test.ts` (valores, `'unsafe-eval'` solo en desarrollo,
  `next.config.ts`), `tests/unit/lib/request-guard.test.ts` y `tests/unit/instrumentation.test.ts` (la
  guarda fija las cinco, una vez, y no lanza), y `WeatherScene.test.tsx` (sin `style` en el HTML del
  servidor). En E2E, `browser-protections.spec.ts` (cabeceras exactas por tipo de respuesta, marco ajeno,
  geolocalización, recursos de otro origen) y, en todos los recorridos de 001 a 004, `tests/e2e/policy.ts`
  (los specs lo importan en lugar de `@playwright/test`), que hace fallar la prueba ante cualquier evento
  `securitypolicyviolation`; `policy-journey.spec.ts` recorre la aplicación completa en tema claro y oscuro.

## Presentación del tiempo (003)

Ver [ADR 0003](../docs/adr/0003-presentacion-de-la-condicion.md).

- **Escena**: `WeatherScene` es la `section` del clima. Arriba está el cielo, con la ilustración
  en su propia franja; luego el nombre de la condición (el titular), "De día"/"De noche", el
  icono, la temperatura y la ciudad. Tras el horizonte está el "suelo" con los demás datos de
  `CurrentWeatherCard`. Ningún texto se dibuja sobre la ilustración, así que el contraste no
  depende del fotograma de la animación. Expone `data-condition`, `data-daylight` y `data-stale`.
- **17 presentaciones**: 8 categorías × día/noche (`condition` e `isDay` del contrato) y una
  neutral. La neutral se usa sin ciudad, al cargar, con error y cuando el backend no informa la
  condición (entonces el nombre es "-"). Sin `isDay` se usa la variante de día. Con datos
  desactualizados la paleta se desatura al 70 % (conservando la luminancia) y la ilustración
  queda en grises y sin movimiento.
- **Paleta**: `src/lib/weather-presentation.ts` es la fuente única de los colores de la escena
  (`palettes`, `dim`) y de los temas (`themeTokens`). La escena los aplica como variables CSS
  (`--sky-from`, `--sky-to`, `--ground`, `--ink`). `weather-presentation.test.ts` verifica:
  - contraste ≥ 4,5:1 del texto en todas las paletas, también atenuadas, y en ambos temas;
  - contraste ≥ 3:1 del foco;
  - que `themeTokens` coincide con las variables de `src/app/globals.css`.
- **Temas**: claro y oscuro según `prefers-color-scheme`, con variables CSS en `globals.css`
  expuestas a Tailwind (`bg-surface`, `text-muted`, `text-error`…). Cambian sin recargar. La
  escena con condición no depende del tema; la neutral usa el fondo del tema.
- **Iconos e ilustraciones**: SVG propios en JSX (`ConditionIcon`, `components/illustrations/`,
  `components/icons/`), sin dependencias ni peticiones a terceros. Las ilustraciones son
  decorativas (`aria-hidden`); los iconos de condición llevan `aria-label` del catálogo.
- **Movimiento**: `@keyframes` en `globals.css` (`--animate-*`) aplicados con `motion-safe:` y
  solo sobre `transform` y `opacity`. El relámpago aparece y se desvanece una vez cada 6 s. Con
  `prefers-reduced-motion: reduce`, una regla global anula toda animación y transición.
- **Tipografía**: Bricolage Grotesque, variable, con licencia SIL OFL 1.1
  ([`src/app/fonts/OFL.txt`](src/app/fonts/OFL.txt)). Se carga con `next/font/local`
  (`src/app/fonts.ts`) y se sirve desde la propia aplicación. Hay dos subconjuntos: latin, que
  se precarga, y latin-ext, que solo se descarga si hacen falta sus caracteres.
- **Peso** (medido el 2026-11-30 con `npm run build`): fuentes 60 KB en total; JavaScript
  gzip +4,7 KB respecto de `master` (presupuesto: 20 KB), así que no hace falta dividir las
  ilustraciones con `next/dynamic`.
- **Tiempo hasta ver el clima** (SC-005, 2026-11-30): con red limitada al perfil *Fast 4G* de
  DevTools y caché desactivada, contra el servidor standalone y el backend simulado. En 10
  ciudades, desde el clic en el resultado hasta ver la escena completa, el máximo fue 247 ms. No
  incluye la latencia de Open-Meteo, que desde la máquina de desarrollo ronda 1 s.
- **Ver cada condición sin depender del tiempo real**: con el backend simulado
  (`node tests/e2e/mock-backend.mts 4010` y `BACKEND_URL=http://localhost:4010 npm run dev`):

  | Ciudad | Condición |
  |--------|-----------|
  | Mendoza | despejado de día |
  | Córdoba | despejado de noche |
  | Salta | parcialmente nublado, sin `isDay` |
  | Neuquén | nublado |
  | Lima | niebla |
  | La Plata | llovizna |
  | Rosario | lluvia de noche |
  | Vostok | nieve, desactualizado |
  | Posadas | tormenta de noche |
  | Ushuaia | sin condición |

## Pronóstico de los próximos días (004)

Ver [ADR 0004](../docs/adr/0004-pronostico-diario.md). `GET /api/daily-forecast?latitude=&longitude=`
(`src/app/api/daily-forecast/route.ts`) reenvía a `/api/v1/daily-forecast` con el mismo cliente.

- **Estado independiente**: `page.tsx` guarda el pronóstico en su propio estado (`ForecastState`)
  con una segunda instancia de `useLatestRequest`. Al elegir una ciudad, por búsqueda o por
  ubicación, pide el clima actual y el pronóstico en paralelo, siempre con las coordenadas de la
  ciudad y nunca con las del usuario (FR-032). "Actualizar" pide los dos; el fallo o la demora de
  uno no afecta al otro (FR-019). La sección solo se muestra junto con la ficha (FR-017a).
- **Sección** (`DailyForecast`): una tarjeta debajo de la escena, sobre el fondo del tema, que no
  se atenúa con datos desactualizados. Cargando muestra "Cargando pronóstico…" sin datos
  anteriores; con error, "No se pudo cargar el pronóstico" y "Reintentar", que pide solo el
  pronóstico (FR-020, FR-021). Si falla el clima actual, la ficha muestra "Error interno" y el
  pronóstico se ve debajo (FR-022a).
- **Filas** (`ForecastDayRow`): patrón de disclosure de WAI-ARIA. Toda la fila es un `<button
  aria-expanded aria-controls>` de 44 px o más con el resumen (día, icono de día de 003 o
  `NoConditionIcon` sin condición, máxima, mínima y probabilidad de precipitación). El detalle
  (`hidden` mientras está plegado) muestra el viento máximo con su punto cardinal, el UV y el
  amanecer/atardecer. Sin animación; cada fila es independiente y la lista se monta con
  `key={generation}` para que un pronóstico nuevo llegue plegado (FR-018a).
- **Días**: `forecastDayLabel` (`src/lib/format.ts`) da "Hoy" para el primero y "Mié 9"
  (visible) / "Miércoles 9" (lectores de pantalla) para los demás. Lee la fecha `YYYY-MM-DD` del
  contrato como fecha de calendario en UTC (`Date.UTC`, `getUTCDay`): la zona del dispositivo
  nunca la desplaza.
- **Hora local de la ciudad**: el amanecer y el atardecer llegan como `"HH:mm"` ya en la hora de la
  ciudad y se muestran tal cual, con la indicación "hora local de la ciudad". Si falta, "-".
- **Etiqueta UV** (`UvBadge`): número y nivel en texto ("9 Muy alto") sobre el color del nivel,
  con borde de 1,5 px en `--ink`. `uvLevelOf`, `uvReferenceColors` y `uvBadgeColors` están en
  `src/lib/weather-presentation.ts`, la fuente única de colores. Los colores son los que publica
  la OMS en "Global Solar UV Index: A Practical Guide" (2002), tabla 4 y anexo D, sin ajustar;
  el texto de cada nivel es el que da ≥ 4,5:1 ([research R5](../specs/004-daily-forecast/research.md)).

## Clima en mi ubicación (002)

- `LocateButton` ("Usar mi ubicación") pide la ubicación **solo al pulsarlo**, nunca al abrir la
  página. `src/lib/geolocation.ts` llama a `navigator.geolocation.getCurrentPosition` sin alta
  precisión, con 10 s de espera y `maximumAge: 0` (cada pulsación detecta de nuevo), y redondea a
  2 decimales (~1 km) antes de enviarla.
- La ubicación viaja por `POST /api/nearest-city` en el cuerpo, nunca en la URL, y no se guarda ni
  se registra. La respuesta (ciudad y distancia) se muestra con el mismo flujo de clima de 001;
  `CurrentWeatherCard` añade "A N km de tu ubicación".
- **Solo en contexto seguro**: los navegadores dan la ubicación únicamente en HTTPS o en
  `localhost`. En `http://localhost:3000` funciona; desde el móvil por la IP de la red local
  (`http://192.168.x.x:3000`) el botón **no aparece**. Un despliegue público necesita HTTPS.
- `page.tsx` coordina los estados de la detección; un contador de generación descarta su
  resultado si el usuario escribe o elige una ciudad mientras tanto.

| Situación | Lo que ve el usuario |
|-----------|----------------------|
| Detectando o identificando la ciudad | "Buscando tu ubicación…" y el botón deshabilitado |
| Permiso denegado | "No pudimos usar tu ubicación porque no diste permiso…", sin clima |
| Ubicación no disponible o 10 s sin respuesta | "No pudimos obtener tu ubicación…", sin clima |
| Ninguna ciudad a 300 km o menos (`404`) | "No encontramos ninguna ciudad cerca de tu ubicación…", sin clima |
| Fallo del proveedor o de red | "Error interno", sin clima; se reintenta pulsando de nuevo |
| Navegador sin geolocalización o HTTP plano | El botón no se muestra |

Escribir en el cuadro de búsqueda borra cualquiera de estos mensajes.

| Situación | Lo que ve el usuario |
|-----------|----------------------|
| Búsqueda sin coincidencias | "Sin resultados" |
| Fallo o tiempo agotado al buscar u obtener el clima | "Error interno", sin datos; se reintenta escribiendo de nuevo o con "Actualizar" |
| Fallo al cargar más resultados | Se conservan los mostrados, "Error interno" debajo y el botón disponible |
| Dato no informado por el proveedor | "-" (un 0 se muestra como 0 con su unidad) |
| Observación de más de 2 horas | "Datos desactualizados" junto a los datos y la hora |

Al pie se muestra la atribución que exigen las licencias de Open-Meteo (CC BY 4.0) y GeoNames.
La página no guarda nada en el navegador: ni cookies ni `localStorage`.

## Construir y ejecutar

Requisitos: Node.js 24 LTS.

```bash
npm ci
BACKEND_URL=http://localhost:8080 npm run dev     # http://localhost:3000
npm run build                                     # genera .next/standalone
```

Con Docker, desde la raíz del repositorio (el contexto de build es la raíz, para incluir
`contract/`):

```bash
docker compose up --build                         # http://localhost:3000
```

En compose (005, US7) el contenedor tiene 512 MB de memoria, 1 procesador y 128 procesos como máximo, sin capacidades, sin
poder ganar privilegios y con el sistema de archivos en solo lectura: solo `/tmp` es escribible (tmpfs). El servidor standalone
no necesita ningún otro directorio escribible: la caché de `.next/cache` solo la crearía el optimizador de imágenes,
y su ruta (`/_next/image`) no se publica (`images.unoptimized`; la guarda la responde con 404 sin llegar a Next.js), así
que no hace falta un tmpfs para ella. El de `/tmp` tiene 64 MB. Si Next.js o una dependencia pasara a escribir en otra
ruta, aparecería como error de escritura en los registros y se añadiría ese temporal en `compose.yaml`, no se quitaría el solo
lectura.

La salud del contenedor la comprueba `node -e` con `fetch` (la imagen no trae `curl` ni `wget`): pide
`http://127.0.0.1:3000/api/%ZZ` y exige `404`. Ese camino tiene una codificación no válida, que Next.js no responde bien por sí
solo; con la versión fijada, el `404` con el cuerpo del contrato solo lo da la guarda de peticiones
(`src/instrumentation-node.ts`, ADR 0006). Por eso `healthy` significa servidor y guarda activos, y si Node dejara de emitir el
canal que la alimenta el contenedor pasaría a `unhealthy` (el mismo motivo por el que el paso 6 de
[`quickstart.md`](../specs/005-security-hardening/quickstart.md#6-construcción-us6) se repite al actualizar Next.js). En otro
despliegue, usar esta misma comprobación.

## Pruebas

```bash
npx playwright install chromium   # solo la primera vez
npm test                          # tsc + Vitest + Playwright; o, desde la raíz, make test
```

- `tsc --noEmit`: tipos, incluidas las claves del catálogo y las respuestas simuladas.
- Vitest + React Testing Library (`tests/unit/`).
- Playwright a 320 × 640 (`tests/e2e/`), contra el servidor standalone compilado y un backend
  simulado (`tests/e2e/mock-backend.mts`), sin red. Cada spec comprueba con
  `tests/e2e/mobile.ts` que no hay scroll horizontal y que todo elemento interactivo mide al
  menos 44 × 44 px. Las respuestas simuladas se tipan con los
  tipos del contrato (`satisfies`), así que `tsc` falla si dejan de cumplirlo.
- Accesibilidad (003): `tests/e2e/accessibility.spec.ts` audita con axe
  (`@axe-core/playwright`, solo de pruebas) todos los estados en tema claro y oscuro, con las
  etiquetas `wcag2a`, `wcag2aa`, `wcag21a`, `wcag21aa` y `wcag22aa`, y exige cero infracciones.
  `keyboard.spec.ts` comprueba el orden del tabulador y el foco visible, y `condition.spec.ts`
  el movimiento reducido.
- `tests/e2e/assets.spec.ts` comprueba que la fuente es la local y que ninguna petición sale del
  origen de la aplicación (FR-028).
- Pronóstico (004): `tests/unit/app/page.test.tsx` prueba la página completa con `fetch`
  simulado por URL (peticiones en paralelo, independencia, "Actualizar", "Reintentar", privacidad
  de la ubicación). En E2E, `forecast.spec.ts` (lista, detalle, zonas horarias con
  `timezoneId`, movimiento reducido) y `forecast-errors.spec.ts` (combinaciones de fallos con
  `page.route` y las ciudades del simulador Paraná, Resistencia y Formosa). El simulador tiene
  pronósticos de Córdoba, Tokio, Longyearbyen y Trelew, y uno por defecto que cubre los 5 niveles
  UV.
- Servicio saturado (005): `tests/unit/lib/api-error.test.ts` y `tests/unit/api/cancellation.test.ts`
  (señal, `CANCELLED`, `SERVICE_BUSY`), `tests/unit/components/CitySearch.debounce.test.tsx` (300 ms,
  con temporizadores falsos), `tests/unit/app/page.busy.test.tsx` y `ErrorMessage.test.tsx`; en E2E,
  `service-busy.spec.ts` con las ciudades saturadas del simulador (búsqueda "saturad…", segunda
  tanda de "vill…", Rawson, Puerto Madryn, las ubicaciones 15,5 / 20,5 y 15,6 / 20,6, y las
  respuestas lentas de "lent…" y Zapala). El simulador cuenta lo que recibe y lo que el cliente
  corta (`GET /__stats`). Las pruebas de búsqueda de 001 a 004 esperan 350 ms tras escribir.
- Protecciones del navegador (005): ver "Protecciones del navegador (005)". Los specs E2E importan
  `test` y `expect` de `tests/e2e/policy.ts`, que añade un detector automático de incumplimientos de la
  política de contenido.
- Contenido acotado (005): ver "Contenido acotado (005)". Las E2E con 300 MB generan el contenido en
  flujo, sin reservarlo en memoria.
- La geolocalización se simula con `context.grantPermissions(["geolocation"])` y
  `context.setGeolocation(...)`; los errores, sustituyendo `navigator.geolocation` con
  `addInitScript` (`tests/e2e/location*.spec.ts`).

## Configuración

| Variable | Uso |
|----------|-----|
| `BACKEND_URL` | URL del backend, leída en tiempo de ejecución (en compose: `http://backend:8080`) |
| `PORT`, `HOSTNAME` | Puerto y dirección del servidor standalone (en la imagen: `3000`, `0.0.0.0`) |

## Construcción reproducible (005)

La imagen se construye con `frontend/Dockerfile` desde la raíz del repositorio, con la imagen de Node fijada por etiqueta e
índice (`node:24-alpine@sha256:<64 hexadecimales>`, declarada una sola vez como etapa `base`). La etapa final borra, como
root y antes de `USER node`, npm, npx, corepack y yarn con sus restos (`/usr/local/lib/node_modules/{npm,corepack}` y
`/opt/yarn-v*`, escritos sin llaves `{a,b}`, que el `sh` de Alpine no expande): solo hace falta `node server.js`.

**Renovar el índice de Node**:

```bash
docker buildx imagetools inspect node:24-alpine    # el índice es la línea "Digest:"
```

Se reemplazan etiqueta e índice juntos en la línea `FROM`. Dependabot (ecosistema `docker`, con 7 días de espera) propone el
cambio. Si la nueva imagen añade otra herramienta de paquetes, agregar su ruta al `rm`.

**Requisito para aceptar un índice nuevo de Node o una versión nueva de Next.js**: ejecutar completo el paso 6 de
[`quickstart.md`](../specs/005-security-hardening/quickstart.md#6-construcción-us6), **incluida la guarda de peticiones en
la imagen**. Ningún flujo automático lo ejecuta (necesita Docker), y las pruebas E2E no lo sustituyen: la guarda responde lo que
Next.js no responde bien por sí solo, y solo la imagen construida demuestra que sigue siendo así con la versión nueva. Un cambio que pase `make test`
pero no ese paso no debe aceptarse.

Las versiones de las dependencias de npm las fija `package-lock.json` y se renuevan con Dependabot (ecosistema `npm`, con
7 días de espera). La distribución de Maven y las versiones de los plugins del backend, en su
[README](../backend/README.md#construcción-reproducible-005).

## Verificado durante la implementación

Resultado de los puntos "pendientes de verificar" del plan (2026-11-09):

| Punto | Resultado |
|-------|-----------|
| TypeScript | Se fija 5.9.3. `create-next-app` 16.4.5 instala `^5`; la última publicada es 7.0.2, sin soporte verificado en Next 16. |
| Vitest 5 con Next 16 y React 19.3 | Funciona (Vitest 5.1.0, jsdom 31). Exige `@types/node` ≥ 22 (se usa ^24). La configuración va en `vitest.config.mts`, como recomienda la guía de Next. |
| Plantilla de Next 16.4 | Activa `cacheComponents` y `partialPrefetching`. Se mantienen: los Route Handlers que leen la petición se ejecutan en cada petición. Se quitaron las fuentes de Google (Geist) para que el build no dependa de la red. |
| `next start` con `standalone` | No se debe combinar; las pruebas E2E arrancan `node .next/standalone/server.js`, igual que la imagen Docker. |

Resultado de los puntos "pendientes de verificar" del plan de 002 (2026-11-22):

| Punto | Resultado |
|-------|-----------|
| Route Handler `POST` en Next.js 16 | `export async function POST(request: Request)` con `request.json()`, según `node_modules/next/dist/docs/01-app/03-api-reference/03-file-conventions/route.md`. |
| `grantPermissions` y `setGeolocation` contra el build standalone | Funcionan en Chromium headless a 320 × 640. |
| `maximumAge` | Con `60000` el navegador devolvía la posición anterior durante un minuto: reintentar o moverse no cambiaba la ubicación. Se usa `0`. |
| Sin geolocalización | En Chromium la propiedad vive en `Navigator.prototype`; la E2E la borra de ahí para simular un navegador sin soporte. |
| Nombre de la función del clic | ESLint (`react-hooks/rules-of-hooks`) trata como hook cualquier función que empiece por `use`; el manejador se llama `locateUser`. |

Resultado de los puntos "pendientes de verificar" del plan de 003 (2026-11-30):

| Punto | Resultado |
|-------|-----------|
| `next/font/local` con dos subconjuntos | `src` solo admite `path`, `weight` y `style` por archivo, y `declarations` se aplica a todas las `@font-face`, así que un `unicode-range` por archivo no es posible en una sola llamada. Se usan dos instancias (`--font-latin` y `--font-latin-ext`, la segunda con `preload: false`), combinadas en `--font-sans`. El build no necesita red. |
| `motion-safe:` y `@theme { --animate-*; @keyframes }` con `@tailwindcss/turbopack` | Funcionan: las utilidades `motion-safe:animate-*` se generan desde las clases escritas completas en el código (`illustrations/parts.tsx`). |
| Variables CSS en `style` | `CSSProperties` no admite `--*`: se amplía en `src/types/css-variables.d.ts` en lugar de forzar el tipo. |
| Variable del tema y de la escena con el mismo nombre | `--ink: var(--ink)` es una referencia circular y anula la variable. La escena neutral no la declara y hereda la del tema. |
| axe con degradados | axe no marca infracciones de contraste sobre los degradados de la escena (no los evalúa); ese contraste lo cubre `weather-presentation.test.ts`. |
| `role="alert"` de Next | Next añade `#__next-route-announcer__` con `role="alert"`; las E2E filtran por texto al buscar "Error interno". |
| `preserveAspectRatio` de las ilustraciones | El plan pedía `xMidYMax slice`; con la franja de alto fijo (144 px) recorta por arriba el sol, la luna y las nubes a más de 320 px de ancho (a 576 px solo queda visible el 55 % inferior). Se usa `xMidYMid meet`: a 320 px es idéntico y a más ancho la ilustración se ve entera, centrada sobre el degradado del cielo. |
| Playwright reutiliza un servidor en el puerto 3100 | Fuera de CI, `reuseExistingServer` usa cualquier servidor que ya escuche en el puerto, aunque sea de un build anterior. Si las E2E no reflejan los cambios, comprobar que no queda un `server.js` levantado a mano. |

Resultado de los puntos "pendientes de verificar" del plan de 004 (2026-12-04 a 2026-12-07):

| Punto | Resultado |
|-------|-----------|
| Tipos de `openapi-typescript` (T001) | `components["schemas"]["DailyForecast"]` con `days: ForecastDay[]`; `date` es `string` y los demás campos de `ForecastDay` son opcionales (`?`). |
| Selectores de las E2E de 001 a 003 (T031, T039) | La lista y la sección del pronóstico coincidían con selectores genéricos. Se acotaron sin cambiar lo que afirman: `page.getByRole("list")` a `page.getByTestId("search-results").getByRole("list")` (`search-and-weather.spec.ts`); "Despejado" a la región de la ciudad y el `h2` al nombre de la ciudad (`condition.spec.ts`); y, desde que las filas son botones, el clic en el primer resultado a `getByTestId("search-results")` en `condition`, `search-and-weather`, `location` y `accessibility`. `keyboard.spec.ts` se amplió (FR-027): recorre también los 7 días y, con error, "Reintentar". |
| axe y la etiqueta UV (T045) | Sin infracciones en tema claro y oscuro con las 5 etiquetas desplegadas, cargando, plegado y con error. Tampoco marca el `<dl>` cuyo término "Índice UV" lleva `aria-hidden` (la etiqueta ya lo anuncia en `sr-only`, así no se lee dos veces). La E2E comprueba además el `background-color` de cada nivel en el navegador. |
| `user-event` | No está instalado; en jsdom Enter y Espacio no activan un `<button>`. Las unitarias comprueban que la fila es un botón nativo y el teclado real se prueba en `forecast.spec.ts`. |
| Prop `label` y `no-literals` | `no-literals.test.ts` trata cualquier atributo `label="…"` como texto visible, aunque sea una clave del catálogo: el helper de `ForecastDayRow` usa `term`. |

**Deuda técnica** (revisión de la fase 2 de 004), resuelta en 005: `/api/current-weather` y
`/api/daily-forecast` enviaban `latitude=0` o `longitude=0` cuando faltaba el parámetro; ahora lo
reenvían como texto y el backend responde `400`.

**Mejora posible** (revisión de la fase 5 de 004): al pulsar "Reintentar" (y "Actualizar" de 001 y
003) el botón se desmonta mientras carga y el foco del teclado vuelve al `<body>`. Ni la spec ni
el plan lo piden; una mejora transversal sería devolver el foco al encabezado "Próximos días"
(con `tabIndex={-1}`) o al primer elemento enfocable de la sección cuando termine la carga.

Resultado de los puntos verificados en la fase de peticiones no previstas de 005 (2026-12-13):

| Punto | Resultado |
|-------|-----------|
| Método no admitido sobre la página | Next.js responde `405` con `Allow: GET, HEAD`, salvo un `POST` que parezca una acción de servidor (formulario, `multipart` o cabecera `next-action`): ese lo procesa y lee el contenido. La guarda lo reescribe a `DELETE`. |
| Método no admitido sobre `/_next/static/...` | Next.js renderiza su página `/405` y acaba en `500`. Si el recurso existe, la guarda dirige la petición a `/` con `DELETE` (405 de la página); si no existe, a la ruta 404. |
| Destino `*` o en forma absoluta | Next.js no sabe interpretar `*` y responde con un 500; ante una URL absoluta, redirige a la misma URL. La guarda manda `*` a la ruta 404 y reduce la absoluta a su camino y consulta. Un destino como `host:80` lo corta el analizador de Node con un `400` antes de la aplicación. |
| Método desconocido en un Route Handler | Next.js responde `400` sin pasar por la ruta. La guarda lo reescribe a `DELETE`, que cada ruta exporta. |
| Camino con barra final o mal codificado | Next.js lo redirige (`308`) o responde con su propia página de error. La guarda lo dirige a `/api/not-found`. |
| Consulta con codificación no válida | Next.js la normaliza antes del Route Handler, que ya no puede verla: de ahí la cabecera interna. |
| Peticiones que rechaza el analizador HTTP de Node | Las que Node corta antes de que la aplicación las vea (por ejemplo, `Content-Length` junto con `Transfer-Encoding`, o un destino como `host:80`) salen como `400` sin cuerpo y **sin las cabeceras de protección**: la guarda no llega a ejecutarse. No hay contenido ni dato de la petición en esa respuesta. |
| `GET` y `HEAD` a `/_next/image` y a otras rutas de `/_next/` | Next.js atiende el optimizador de imágenes aunque `images.unoptimized` esté activo, y para ello necesita crear `.next/cache`, que el sistema de archivos en solo lectura de la imagen no permite. La guarda dirige a la ruta 404, con cualquier método, todo `/_next/` que no sea `/_next/static/`. |
| Camino con segmentos de punto | Next.js normaliza el camino después de la guarda, así que la decisión sobre la ruta y la consulta se tomaría sobre otro camino. Un segmento `.` o `..` (también `%2e`) da 404 con `Cache-Control: no-store`. |
| `GET` de la ruta 404 | Con `cacheComponents` se prerrenderiza si no lee la petición; `await connection()` lo evita. En Vitest `connection()` falla fuera de una petición, así que la prueba de ruta sustituye `next/server`. |
| Canal de diagnóstico | `instrumentation.ts` se ejecuta en cada runtime; la suscripción solo se hace en `nodejs` y se protege con un símbolo global para no duplicarla al recargar. |
| `npm run build` | Sin avisos, con `ƒ /api/[[...path]]` en la lista de rutas. |
| `unexpected-requests.spec.ts` | 552 pruebas, y 1 656 con `--repeat-each=3`, todas en verde. |
| `unexpected-targets.spec.ts` | Destinos `*`, URLs absolutas y recursos internos inexistentes o existentes con cada método: 26 pruebas; el servidor propio no registra errores. |

Resultado de los puntos verificados en la fase de construcción de 005 (2026-12-13):

| Punto | Resultado |
|-------|-----------|
| Índice de Node | Consultado el 2026-12-13: `node:24-alpine` `sha256:0b019592...` (Node 24.24.0). La imagen trae `/usr/local/bin/{npm,npx,corepack,yarn,yarnpkg}`, `/usr/local/lib/node_modules/{npm,corepack}` y `/opt/yarn-v1.22.22`. |
| Imagen final | Tras el `rm`, `/usr/local/lib/node_modules` y `/opt` quedan vacíos y `/usr/local/bin` solo tiene `node`, `nodejs` y `docker-entrypoint.sh`; el proceso corre como `node` (uid 1000). |
| Paso 6 de `quickstart.md` | Los comandos de las dos imágenes y la guarda de peticiones en la imagen (seis casos) salen con 0. La guarda necesita unos segundos tras `docker compose up -d` antes de aceptar conexiones. |

Resultado de los puntos verificados en el cierre de 005 (2026-12-13), con Docker y los pasos 2 a 7 de `quickstart.md`:

| Punto | Resultado |
|-------|-----------|
| Recorrido de 001 a 004 en la imagen | Búsqueda, "Ver más resultados", clima, pronóstico y "Usar mi ubicación" en 320 × 640, en tema claro y oscuro, con los proveedores simulados y con los reales: ningún evento `securitypolicyviolation`, ningún aviso en la consola y sin scroll horizontal. Con la búsqueda saturada, la consola del navegador anota el `503` del recurso (el navegador lo hace con cualquier respuesta de error); no es un aviso de política. |
| Saturación en la pantalla | Con `OPEN_METEO_LIMIT_PER_MINUTE=3`, tras elegir una ciudad (3 llamadas), una búsqueda nueva muestra "El servicio está saturado" y "Actualizar" devuelve los mismos datos, sin otra petición al proveedor. Escribir 10 letras con 100 ms entre pulsaciones hizo una sola petición. |
| Cabeceras de la página | `HEAD /` lleva las cinco cabeceras, sin `X-Powered-By` ni `Server`; `x-nextjs-prerender` llega repetida, igual que las demás de estado de caché, y queda fuera de FR-037. |
| Guarda en la imagen | Los seis casos del paso 6 salen `ok`; los dos contenedores quedan `healthy` y sin errores de escritura en los registros. |
