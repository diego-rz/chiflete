# Research: Interfaz visual que refleja el tiempo

**Feature**: 003-weather-visual-ui | **Date**: 2026-11-30 | **Plan**: [plan.md](./plan.md)

Cada sección resuelve una incógnita del contexto técnico con el formato Decisión / Justificación /
Alternativas.

## R1. Origen de la condición y del día/noche

**Decisión**: añadir `weather_code` e `is_day` al parámetro `current` de la misma llamada a
Open-Meteo `/v1/forecast` que ya hace `OpenMeteoWeatherProvider` (FR-001). No hay llamadas,
proveedores ni credenciales nuevas.

Verificado el 2026-11-30 contra el servicio real (coordenadas de ciudades, nunca del usuario):

```text
GET https://api.open-meteo.com/v1/forecast?latitude=-31.4135&longitude=-64.18105
    &current=temperature_2m,precipitation,wind_speed_10m,wind_direction_10m,relative_humidity_2m,
             pressure_msl,visibility,weather_code,is_day&timeformat=unixtime&timezone=GMT
→ "current_units": {…, "weather_code": "wmo code", "is_day": ""}
  "current": {"time": 1796064300, …, "weather_code": 51, "is_day": 1}

GET …/v1/forecast?latitude=35.6895&longitude=139.69171&current=weather_code,is_day&…   (Tokio)
→ "current": {"time": 1796064300, "interval": 900, "weather_code": 0, "is_day": 0}
```

- `weather_code` es un entero WMO 4677 (subconjunto que usa Open-Meteo, R3).
- `is_day` es `1` (de día) o `0` (de noche) para las coordenadas consultadas, calculado por el
  proveedor con la posición del sol en el instante `time`. Cumple el supuesto del spec: el
  día/noche es el de la ciudad, no el del dispositivo.
- Al implementar se capturan como fixtures `forecast-cordoba-condition.json` (día) y
  `forecast-tokyo-night.json` (noche) y se documentan en `backend/src/test/resources/openmeteo/README.md`.

**Justificación**: el spec exige la misma consulta y el mismo proveedor; Open-Meteo ya ofrece
ambos datos en el bloque `current`.

**Alternativas**:
- Calcular día/noche con `sunrise`/`sunset` del bloque `daily`: más campos, cálculo propio y
  problemas en latitudes polares; `is_day` ya lo resuelve.
- Calcular día/noche en el navegador con la hora del dispositivo: daría la noche de Buenos Aires
  para Tokio (contradice el supuesto del spec y el caso límite "puesta o salida del sol").

## R2. Dónde se clasifica la condición

**Decisión**: el backend clasifica el código WMO en el **dominio** (`WeatherCondition`, enum de
8 categorías) y el contrato expone la categoría (`condition`, enum `WeatherCondition`) y
`isDay` (boolean). Un código no reconocido o ausente se omite (FR-002, FR-004). `isDay` se omite
si el proveedor no lo informa o no es `0`/`1`.

**Justificación**:
- El contrato queda independiente del vocabulario del proveedor: si mañana se cambia de
  proveedor, la interfaz no cambia.
- El frontend recibe un tipo cerrado generado del contrato (`"CLEAR" | … | "THUNDERSTORM"`), lo
  que permite un `Record<WeatherCondition, …>` exhaustivo: `tsc` falla si falta la presentación
  de una categoría (SC-002).
- La regla "código desconocido = no informado" vive en un solo lugar, probado sin red.

**Alternativas**:
- Exponer el código WMO crudo: obliga al frontend a conocer el proveedor y a repetir la regla de
  desconocidos; la presentación no sería exhaustiva por tipos (un `number` admite cualquier
  valor).
- Clasificar en el adaptador `adapter.out.openmeteo`: la categoría es un concepto del dominio
  (FR-003), no de Open-Meteo; el adaptador solo entrega el código. Además el dominio queda
  cubierto por `HexagonalArchitectureTest`.

## R3. Reparto de los códigos WMO en las 8 categorías

**Decisión**:

| Categoría | Códigos WMO | Significado según Open-Meteo |
|-----------|-------------|------------------------------|
| `CLEAR` | 0, 1 | Cielo despejado; mayormente despejado |
| `PARTLY_CLOUDY` | 2 | Parcialmente nublado |
| `CLOUDY` | 3 | Cubierto |
| `FOG` | 45, 48 | Niebla; niebla con escarcha |
| `DRIZZLE` | 51, 53, 55, 56, 57 | Llovizna ligera, moderada, densa; llovizna helada |
| `RAIN` | 61, 63, 65, 66, 67, 80, 81, 82 | Lluvia; lluvia helada; chubascos |
| `SNOW` | 71, 73, 75, 77, 85, 86 | Nevada; granos de nieve; chubascos de nieve |
| `THUNDERSTORM` | 95, 96, 99 | Tormenta; tormenta con granizo |

Cualquier otro valor (incluidos los códigos WMO 4–44, 46–47, etc., que Open-Meteo no usa) → sin
condición.

**Justificación**: sigue los supuestos del spec (chubascos → lluvia, helada → su categoría base,
granizo → tormenta). El código 1 ("mayormente despejado") va a `CLEAR` porque visualmente es un
cielo despejado con alguna nube aislada; `PARTLY_CLOUDY` queda para el 2, que el proveedor llama
así literalmente.

**Alternativas**: 1 → `PARTLY_CLOUDY` (descartado: haría "parcialmente nublado" la categoría
más frecuente con cielos casi limpios); categorías separadas para chubascos, aguanieve o granizo
(descartado: fuera de las 8 del spec, FR-003).

## R4. Iconos e ilustraciones

**Decisión**: SVG propios del proyecto escritos como componentes React (JSX en línea), uno por
categoría con variante de día y de noche, más la presentación neutra. Iconos de interfaz
(buscar, ubicación, aviso, error, actualizar) con el mismo trazo. Sin dependencias.

- Iconos: retícula de 24 × 24, trazo de 1,75 px, extremos redondeados; con `role="img"` y
  `aria-label` del catálogo cuando informan algo (FR-021) y `aria-hidden` cuando acompañan un
  texto que ya lo dice.
- Ilustraciones: decorativas (`aria-hidden="true"`), `viewBox` fijo y `preserveAspectRatio` para
  escalar sin desbordar a 320 px. Presupuesto ≤ 3 KB de SVG por variante (≈ 17 variantes).
- Licencia: código del proyecto (FR-027); al no haber recursos de terceros no hace falta
  registrar licencias de ilustraciones.
- Caso límite "recursos visuales que no cargan": al ir en el propio JavaScript de la página,
  iconos e ilustraciones no pueden fallar por separado; si la página carga, están. El único
  recurso aparte es la fuente, que tiene respaldo `system-ui` (`display: "swap"`, R8): si no
  carga, el texto se sigue viendo con la fuente del sistema.

**Justificación**: FR-027 y FR-028 (sin recursos de terceros en el navegador), peso mínimo, sin
peticiones extra (SC-005), animables con CSS (R5) y coloreables con las variables de la
presentación (R6). JSX en línea evita configurar un cargador de SVG en Next 16.

**Alternativas**:
- Meteocons (MIT) o Weather Icons (OFL): licencias válidas, pero no traen ilustraciones de
  escena ni el mismo trazo que los iconos de interfaz; mezclarlos rompe FR-014.
- Lottie: dependencia de ejecución de ~60 KB y animaciones en JSON difíciles de detener con
  `prefers-reduced-motion` de forma fiable.
- Imágenes rasterizadas (PNG/WebP): 17 variantes × densidades, más peso y peticiones, y no
  heredan colores del tema.

## R5. Animación de las ilustraciones

**Decisión**: `@keyframes` en `globals.css`, expuestos como utilidades de Tailwind v4
(`--animate-*` en `@theme`) y aplicados a grupos del SVG con la variante `motion-safe:`. Solo se
animan `transform` y `opacity` (en el compositor, sin desplazar el contenido, FR-013).

| Categoría | Movimiento | Periodo |
|-----------|------------|---------|
| Despejado | rayos del sol rotan muy lento / estrellas titilan (opacidad 0,6–1) | 60 s / 4–7 s desfasados |
| Parcialmente nublado, nublado | nubes se desplazan unos px en horizontal, ida y vuelta | 18–30 s |
| Niebla | bandas de niebla se desplazan en sentidos opuestos | 24 s |
| Llovizna, lluvia | gotas caen y reaparecen (traslación vertical + opacidad) | 0,9–1,6 s |
| Nieve | copos caen con leve vaivén | 6–9 s |
| Tormenta | lluvia + relámpago que **aparece y se desvanece** una vez cada 6 s | 6 s |

- Relámpago: transición de opacidad de 0 a 0,9 en 300 ms y vuelta, **un** destello cada 6 s
  (WCAG 2.3.1 permite hasta 3 por segundo; quedamos muy por debajo y sin rojo saturado).
- `prefers-reduced-motion: reduce`: además de `motion-safe:`, una regla global en `globals.css`
  anula `animation` y `transition` en todo el documento (FR-023). El fotograma inicial de cada
  grupo es el "fotograma representativo" que pide FR-013: los SVG están dibujados en reposo y la
  animación solo los desplaza.
- Transición entre condiciones: la escena nueva aparece con un fundido de opacidad de 400 ms;
  sin desplazamientos. Con movimiento reducido no hay fundido.

**Justificación**: cero dependencias y cero JavaScript para la animación; `motion-safe:` y la
regla global hacen trivial y comprobable el modo de movimiento reducido
(`getComputedStyle(...).animationName === "none"`).

**Alternativas**: Motion/Framer Motion (dependencia de ~35 KB gzip sin una necesidad que CSS no
cubra); SMIL (`<animate>` dentro del SVG), que no responde a `prefers-reduced-motion` desde CSS.

## R6. Colores, fondo y contraste

**Decisión**: una única fuente de verdad en TypeScript, `src/lib/weather-presentation.ts`, que
para cada combinación (8 categorías × día/noche + neutral claro y oscuro) define el degradado del
cielo (2 paradas), el color del "suelo" y el color de texto. La página los aplica como variables
CSS en línea (`--sky-from`, `--sky-to`, `--ground`, `--ink`) en el contenedor de la escena.

Paleta inicial, verificada con la fórmula de luminancia relativa de WCAG 2.2 sobre cada parada,
el suelo y su versión atenuada (R9); el mínimo de toda la tabla es 4,85:1 (AA texto normal):

| Presentación | Cielo (arriba → abajo) | Suelo | Texto | Contraste mín. |
|--------------|------------------------|-------|-------|----------------|
| Despejado · día | `#4f9fe6` → `#a9d6f5` | `#e8d9a0` | `#0f2433` | 5,58 |
| Despejado · noche | `#0b1a3a` → `#26407a` | `#1b2a3f` | `#f4f8fb` | 9,38 |
| Parc. nublado · día | `#6aa6d8` → `#c3dcef` | `#dcd6b0` | `#0f2433` | 6,05 |
| Parc. nublado · noche | `#152447` → `#3a4d78` | `#1f2b3e` | `#f4f8fb` | 7,82 |
| Nublado · día | `#9aa9b6` → `#cfd6dc` | `#c9c6b6` | `#0f2433` | 6,61 |
| Nublado · noche | `#262e3a` → `#45505f` | `#232a33` | `#f4f8fb` | 7,67 |
| Niebla · día | `#bfc6cb` → `#e4e7e9` | `#d3d2cb` | `#0f2433` | 9,19 |
| Niebla · noche | `#2b313b` → `#4a525d` | `#262b33` | `#f4f8fb` | 7,40 |
| Llovizna · día | `#7f98ad` → `#b9c8d4` | `#b9c3b0` | `#0f2433` | 5,30 |
| Llovizna · noche | `#1d2a3a` → `#3c4c60` | `#1c2530` | `#f4f8fb` | 8,21 |
| Lluvia · día | `#7891a8` → `#b3c3d1` | `#a9b7a3` | `#0f2433` | 4,85 |
| Lluvia · noche | `#141f2e` → `#2f3f55` | `#151d27` | `#f4f8fb` | 10,02 |
| Nieve · día | `#b8cde0` → `#eef3f8` | `#f2f5f8` | `#0f2433` | 9,72 |
| Nieve · noche | `#1e2c45` → `#46597a` | `#34425a` | `#f4f8fb` | 6,62 |
| Tormenta · día | `#3a4560` → `#5e6883` | `#4a535e` | `#f4f8fb` | 5,20 |
| Tormenta · noche | `#120f24` → `#2e2a4a` | `#16141f` | `#f4f8fb` | 12,72 |
| Neutral · tema claro | `#e6ecf0` | `#e6ecf0` | `#0f2433` | 13,32 |
| Neutral · tema oscuro | `#121c26` | `#121c26` | `#e3eaef` | 14,17 |

- **Regla de composición**: ningún texto ni icono informativo se dibuja sobre la ilustración;
  la ilustración ocupa su propia franja del cielo y los textos van sobre zonas de color
  uniforme. Así el contraste no depende del fotograma de la animación (FR-022, "en cualquier
  fotograma").
- **Verificación**: una prueba unitaria (`weather-presentation.test.ts`) recorre todas las
  presentaciones y sus versiones atenuadas y exige ≥ 4,5:1 del texto contra cada parada y el
  suelo, y ≥ 3:1 de los iconos informativos y del anillo de foco (WCAG 1.4.11). La fórmula de
  contraste (≈ 15 líneas) vive en `tests/unit/lib/contrast.ts`; no es código de producción.

**Justificación**: los degradados no se pueden auditar con axe (los marca como "incompletos"),
así que el contraste se prueba sobre los valores fuente. Una sola tabla en TS evita que CSS y
prueba se desincronicen.

**Alternativas**: definir los colores solo en CSS (no se pueden recorrer en una prueba sin un
navegador); medir con capturas de pantalla (frágil y lento).

## R7. Tema claro y oscuro

**Decisión**: variables CSS de superficie, texto, borde, acento, aviso y error definidas en
`globals.css` para `:root` y bajo `@media (prefers-color-scheme: dark)`, expuestas a Tailwind con
`@theme inline` (patrón que ya usa el proyecto). La variante `dark:` de Tailwind v4 usa por
defecto `prefers-color-scheme`, así que un cambio de preferencia con la aplicación abierta se
aplica sin recargar (caso límite del spec). La escena de la condición no usa estas variables
(FR-018): usa las de R6.

Los valores de los temas se duplican en `weather-presentation.ts` (bloque `neutralThemes`) para
la prueba de contraste, y una prueba unitaria compara ambos (lee `globals.css` y busca cada
variable) para que no diverjan.

**Alternativas**: un conmutador de tema manual (fuera del spec, requeriría guardar la preferencia
en el navegador); un único tema (descartado en la aclaración del 2026-11-30).

## R8. Tipografía

**Decisión**: **Bricolage Grotesque** (variable, licencia SIL OFL 1.1) para todo el texto, con
`next/font/local` y los archivos `woff2` del eje de peso (subconjuntos latin y latin-ext,
≈ 41 KB + 19 KB) versionados en `frontend/src/app/fonts/` junto a su `OFL.txt` (FR-027). Se
toman del paquete `@fontsource-variable/bricolage-grotesque` 5.3.0 en el momento de la
implementación (sin añadirlo como dependencia). Respaldo: `system-ui`.

- Escala tipográfica (base 16 px, razón ≈ 1,25): 13 · 16 · 20 · 25 · 31 · 39 px. El nombre de
  la condición usa 39 px a peso 700 con interletrado −0,02 em; la temperatura, 31 px a 600; los
  datos, 16 px a 400 con cifras tabulares (`font-variant-numeric: tabular-nums`).
- Mayúsculas iniciales normales; sin rótulos en versalitas ni etiquetas en mayúsculas.

**Justificación**: una grotesca con carácter (terminaciones irregulares, ligeramente
"artesanal") encaja con un nombre coloquial como *chiflete* sin caer en la serif de editorial ni
en la sans de interfaz por defecto. `next/font/google` se descarta porque **descarga la fuente al
compilar**: el build de las pruebas E2E (`npm run build`) dejaría de funcionar sin red
(Principio II). `next/font/local` sirve la fuente desde el propio dominio y la precarga (FR-028).

**Alternativas**: `next/font/google` (red en el build); dependencia `@fontsource-variable/*`
(añade un paquete para dos archivos); solo `system-ui` (no da identidad visual).

## R9. Datos desactualizados

**Decisión**: con `stale: true`, la escena usa la versión **atenuada** de su presentación:
cada color se mezcla al 70 % con el gris de su misma luminancia (desaturación que conserva la
luminancia y por tanto el contraste) y la ilustración se muestra en escala de grises
(`filter: grayscale(1)`) y sin animación. El aviso "Datos desactualizados" de 001 se mantiene,
ahora con icono de aviso, encima del nombre de la condición. La función `dim()` está en
`weather-presentation.ts` y la usan tanto la escena como la prueba de contraste.

**Justificación**: FR-010 pide una atenuación visible que no se confunda con una observación
actual; quitar color y movimiento es la señal más reconocible de "esto no es en vivo", y
desaturar manteniendo la luminancia no rompe FR-022.

**Alternativas**: bajar la opacidad (reduce el contraste del texto); mezclar con un gris fijo
(probado: 4 combinaciones bajaban de 4,5:1).

## R10. Auditoría automática de accesibilidad (SC-004)

**Decisión**: añadir `@axe-core/playwright` 4.14.x (MPL-2.0) como **devDependency** y un spec
E2E `accessibility.spec.ts` que audita con las etiquetas `wcag2a`, `wcag2aa`, `wcag21a`,
`wcag21aa` y `wcag22aa` cada estado de la aplicación (inicial, buscando, resultados, sin
resultados, mensajes de ubicación, cargando clima, clima con al menos 4 condiciones, datos
desactualizados, error interno), con `colorScheme: "light"` y `"dark"`, y exige cero
infracciones.

**Justificación**: SC-004 pide una auditoría automática; reimplementar las reglas de axe
(roles, nombres accesibles, contraste de colores planos, orden de encabezados…) no es razonable.
Es solo de pruebas: no llega al bundle ni al navegador del usuario.

**Alternativas**: Lighthouse CI (lanza su propio Chrome y es mucho más pesado); pa11y (otro
navegador y otra configuración); solo pruebas manuales (no verificable, Principio II).

## R11. Cómo se prueba la presentación visual

**Decisión**: sin capturas de referencia (`toHaveScreenshot`). Se prueba en el DOM:

- **Unitarias (Vitest + Testing Library)**: la escena expone `data-condition`, `data-daylight` y
  `data-stale`; se comprueba para cada una de las 17 presentaciones el nombre visible, el texto
  de día/noche, el `aria-label` del icono, que la ilustración es `aria-hidden` y que las
  variables CSS corresponden a la tabla de R6. `weather-presentation.test.ts` comprueba que hay
  presentación para todas las combinaciones, que son distintas entre sí (SC-002) y su contraste
  (R6, R7).
- **E2E (Playwright, 320 × 640)**: condición de día y de noche, condición ausente, datos
  desactualizados, cambio de ciudad sin restos de la anterior, `emulateMedia({ reducedMotion:
  "reduce" })` → `animationName === "none"` en todos los elementos animados,
  `colorScheme: "dark"` → superficies del tema oscuro, y `expectMobileFriendly` en cada estado.
- **SC-001** (90 % identifica la condición en ≤ 3 s) se valida con una prueba con usuarios
  descrita en `quickstart.md`; no es automatizable.

**Justificación**: las capturas dependen de la fuente instalada, el sistema y la GPU (WSL frente
a Docker frente a CI) y fallan por diferencias de píxeles irrelevantes. Las aserciones en el DOM
son deterministas.

## R12. Rendimiento (SC-005)

**Decisión**: la presentación no añade peticiones salvo la fuente (precargada por
`next/font/local`). Presupuestos, comprobados en el build:

- Fuente: ≤ 64 KB en total (latin + latin-ext, eje de peso).
- Iconos + ilustraciones en el JS de la página: ≤ 45 KB sin comprimir de SVG (≤ 3 KB por
  variante), ≈ 12 KB gzip.
- Sin JavaScript de animación (R5).

Si el JS de la página crece más de 20 KB gzip respecto de `master`, las ilustraciones se
dividen por condición con `next/dynamic` (pendiente de medir; ver plan).

## R13. Identidad visual

**Concepto**: *el cielo de la ciudad que buscaste*. La escena es un corte de paisaje a sangre
(de borde a borde): arriba el cielo con la ilustración de la condición, una línea de horizonte
baja (lomas suaves, la llanura) y debajo el "suelo", una franja de color uniforme donde se leen
los datos. El elemento memorable es ese **horizonte**: es lo único ilustrado y lo único que se
mueve; todo lo demás (búsqueda, lista, mensajes) es sobrio y usa los colores del tema.

**Por qué no es la plantilla por defecto**: no hay tarjetas redondeadas idénticas con sombra
gris, ni un número gigante con degradado como protagonista: el titular es la **palabra** de la
condición ("Lluvia", "Despejado"), que es lo que el spec pide entender primero. La temperatura
va después, grande pero subordinada. Los fondos no son decoración: cada color es dato.

```text
320 px                                    ≥ 640 px (columna centrada, máx. 36 rem)
┌──────────────────────────────┐         ┌───────────────────────────────────────────┐
│ Chiflete          [◎ Ubicación]│ tema    │ Chiflete                    [◎ Usar mi ub.]│
│ [🔍 Buscar ciudad           ] │         │ [🔍 Buscar ciudad                          ] │
├──────────────────────────────┤         ├───────────────────────────────────────────┤
│        ☾   ·  ✦   ☁          │ cielo   │            ☾        ✦        ☁             │
│      (ilustración)           │         │            (ilustración, más ancha)        │
│ Despejado                    │         │ Despejado                                  │
│ De noche                     │         │ De noche                                   │
│ 18,5 °C                      │         │ 18,5 °C                                    │
│ Córdoba                      │         │ Córdoba · Provincia de Córdoba, Argentina  │
│ Provincia de Córdoba, Arg.   │         │                                            │
│ ⌒⌒⌒⌒⌒ horizonte ⌒⌒⌒⌒⌒⌒⌒      │         │ ⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒ horizonte ⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒⌒   │
│ Viento      12 km/h NE       │ suelo   │ Viento 12 km/h NE   Humedad 54 %  Presión… │
│ Humedad     54 %             │         │ (2 columnas de pares)                      │
│ …                            │         │                                            │
│ Observado 21:15  [↻ Actualizar]│        │ Observado 21:15             [↻ Actualizar] │
├──────────────────────────────┤         ├───────────────────────────────────────────┤
│ Datos: Open-Meteo, GeoNames  │ tema    │ Datos: Open-Meteo, GeoNames                │
└──────────────────────────────┘         └───────────────────────────────────────────┘
```

- La atribución va en el pie, fuera de la escena y sobre el fondo del tema (FR-019).
- Alineación a la izquierda en todo el texto (legibilidad de nombres largos).
- Paleta de tema (superficies y acento) derivada del cielo neutral: tinta `#0f2433`, bruma
  `#e6ecf0`, noche `#121c26`, celeste de acento `#1f6fb2` (tema claro) / `#7ab8ec` (tema
  oscuro), aviso `#8a5a00` / `#f0c36a`, error `#a3221b` / `#ff9b8f`. Valores finales sujetos a
  la prueba de contraste de R7.
- Formas: radios pequeños (6 px) en controles; la escena no tiene radio (va a sangre).

## R14. Observabilidad

**Decisión**: sin cambios. `OperationLog` sigue registrando `CURRENT_WEATHER` con resultado,
duración y coordenadas de la ciudad. La condición y el día/noche **no** se añaden al log: no
ayudan a diagnosticar fallos del servicio y la línea se mantiene estable. Las métricas de
Actuator por ruta y cliente siguen cubriendo la llamada (que no cambia de número ni de destino).
El frontend no añade registros.

**Justificación**: el Principio V exige que el plan declare qué se registra; aquí lo declarado
es que nada cambia. No se registra ningún dato del usuario nuevo (no existe ninguno nuevo).
