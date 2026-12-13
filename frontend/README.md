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
- La geolocalización se simula con `context.grantPermissions(["geolocation"])` y
  `context.setGeolocation(...)`; los errores, sustituyendo `navigator.geolocation` con
  `addInitScript` (`tests/e2e/location*.spec.ts`).

## Configuración

| Variable | Uso |
|----------|-----|
| `BACKEND_URL` | URL del backend, leída en tiempo de ejecución (en compose: `http://backend:8080`) |
| `PORT`, `HOSTNAME` | Puerto y dirección del servidor standalone (en la imagen: `3000`, `0.0.0.0`) |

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

**Deuda técnica** (revisión de la fase 2 de 004): `/api/current-weather` y `/api/daily-forecast`
envían `latitude=0` o `longitude=0` al backend cuando falta el parámetro (`Number(null)` es 0), en
lugar de responder `400`. Es deuda compartida de las dos rutas; no se cambió en 004.

**Mejora posible** (revisión de la fase 5 de 004): al pulsar "Reintentar" (y "Actualizar" de 001 y
003) el botón se desmonta mientras carga y el foco del teclado vuelve al `<body>`. Ni la spec ni
el plan lo piden; una mejora transversal sería devolver el foco al encabezado "Próximos días"
(con `tabIndex={-1}`) o al primer elemento enfocable de la sección cuando termine la carga.
