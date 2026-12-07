# Research: Pronóstico de los próximos días

**Feature**: 004-daily-forecast | **Date**: 2026-12-04 | **Plan**: [plan.md](./plan.md)

Cada sección resuelve una incógnita del contexto técnico con el formato Decisión / Justificación /
Alternativas. Todas las consultas al proveedor se hicieron con coordenadas de ciudades, nunca del
usuario.

## R1. Origen del pronóstico diario

**Decisión**: una llamada propia a Open-Meteo `/v1/forecast` con el bloque `daily`, distinta de
la del clima actual:

```text
GET https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}
    &daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,
           wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset
    &timezone=auto&forecast_days=7
```

Verificado el 2026-12-04 contra el servicio real (Córdoba, Argentina):

```text
"timezone": "America/Argentina/Cordoba", "utc_offset_seconds": -10800,
"daily_units": {"time": "iso8601", "weather_code": "wmo code", "temperature_2m_max": "°C",
  "temperature_2m_min": "°C", "precipitation_probability_max": "%", "wind_speed_10m_max": "km/h",
  "wind_direction_10m_dominant": "°", "uv_index_max": "", "sunrise": "iso8601", "sunset": "iso8601"},
"daily": {"time": ["2026-12-04", …, "2026-12-10"], "weather_code": [3,3,51,53,55,55,3],
  "temperature_2m_max": [24.8,…], "temperature_2m_min": [14.8,…],
  "precipitation_probability_max": [0,11,20,41,76,69,38], "wind_speed_10m_max": [18.0,…],
  "wind_direction_10m_dominant": [32,…], "uv_index_max": [8.90,9.35,…],
  "sunrise": ["2026-12-04T06:04",…], "sunset": ["2026-12-04T20:09",…]}
```

- Las unidades por defecto ya son métricas (°C, km/h, %), como en 001. No se pasa ningún
  parámetro de unidades.
- `forecast_days=7` devuelve exactamente 7 días, empezando por la fecha local de la ciudad
  (FR-001, FR-006).
- `weather_code` diario es, según la documentación del proveedor, "la condición meteorológica
  más severa del día". Es la "condición más significativa del día según el proveedor" de FR-002.
  No hace falta ningún dato por horas (FR-008).
- `temperature_2m_max/min` cubren el día local completo, incluidas las horas ya pasadas (FR-007).
- `wind_speed_10m_max` es viento sostenido, sin ráfagas (las ráfagas son `wind_gusts_10m_max`,
  que no se pide). Es coherente con 001 FR-012.
- `uv_index_max` es un decimal adimensional (`""` en `daily_units`).
- Un error de parámetros responde `400` con `{"error":true,"reason":"…"}`, igual que el clima
  actual. `ProviderCalls` ya lo traduce a `PROVIDER_UNAVAILABLE`.

**Justificación**: FR-003 exige el mismo proveedor y FR-019 exige que el clima actual y el
pronóstico fallen por separado. Con dos llamadas, una no puede tumbar a la otra.

**Alternativas**:
- Añadir `daily=…` a la llamada actual del clima: una sola petición, pero un fallo o una
  demora tumbaría las dos cosas a la vez (contradice FR-019, FR-020 y FR-022). Además, la
  llamada actual usa `timezone=GMT`, y el pronóstico necesita la zona de la ciudad (R2).
- Un único endpoint del backend que devuelva las dos cosas: mismo problema de independencia, y
  obligaría a cambiar `GET /api/v1/current-weather`, que usan 001, 002 y 003.

## R2. Calendario y hora local de la ciudad (FR-006, FR-006a, SC-010)

**Decisión**: pedir `timezone=auto` con el formato por defecto (`iso8601`). El proveedor
devuelve:

- `daily.time`: fechas locales de la ciudad (`"2026-12-05"`);
- `sunrise`/`sunset`: fecha y hora locales de la ciudad, sin desplazamiento
  (`"2026-12-05T06:35"`).

El contrato transporta la fecha como `format: date` y el amanecer y el atardecer como `"HH:mm"`
en hora local de la ciudad. El frontend los muestra tal cual, sin convertirlos nunca a la zona
del dispositivo.

Verificado el 2026-12-04 a las 18:53 UTC, cuando en el dispositivo (Argentina) era el día 4:

| Ciudad | `timezone` | Primer `daily.time` | Primer `sunrise` / `sunset` |
|--------|------------|---------------------|-----------------------------|
| Córdoba (AR) | `America/Argentina/Cordoba` | `2026-12-04` | `06:04` / `20:09` |
| Tokio | `Asia/Tokyo` | `2026-12-05` | `06:35` / `16:27` |
| McMurdo | `Antarctica/McMurdo` | `2026-12-05` | (sol de medianoche, R3) |

Tokio y McMurdo ya estaban en el día 5: "Hoy" es la fecha local de la ciudad (SC-010). El
proveedor aplica a cada día la hora local que rige ese día, incluido el horario de verano (caso
límite "Cambio de horario de verano").

**Justificación**: es lo que el usuario eligió (Clarifications, sesión 2026-12-04). El
proveedor ya hace el cálculo, así que no hay ninguna conversión propia de zonas horarias.

**Alternativas**:
- `timeformat=unixtime` y el nombre IANA de la zona en el contrato, con el formato hecho en el
  navegador (`Intl.DateTimeFormat({ timeZone })`): da la misma información, pero suma una
  dependencia de las bases de zonas del navegador y una conversión que el proveedor ya hizo.
  También haría falta un campo nuevo (`timeZone`) que ningún requisito pide.
- `timezone=GMT`, como el clima actual: los días se cortarían a la medianoche UTC y la máxima y
  la mínima no corresponderían al día de la ciudad (contradice FR-006).
- Usar la zona del dispositivo: lo descartó la respuesta del usuario. M4 del revisor exige que no
  se use ni siquiera en el flujo por ubicación.

## R3. Días sin amanecer o sin atardecer (FR-002a, caso límite)

**Decisión**: el proveedor no omite el dato. Lo marca con la medianoche, y el dominio trata como
"no ocurre" (dato vacío, que se muestra como "-") todo `sunrise` o `sunset` cuya hora local sea
exactamente `00:00`.

Verificado el 2026-12-04:

| Ciudad | Situación | `sunrise` | `sunset` |
|--------|-----------|-----------|----------|
| Longyearbyen (78,22; 15,65) | noche polar | `2026-12-04T00:00` | `2026-12-04T00:00` |
| Tromsø (69,65; 18,96) | noche polar | `2026-12-04T00:00` | `2026-12-04T00:00` |
| McMurdo (−77,85; 166,67) | sol de medianoche | `2026-12-05T00:00` | `2026-12-06T00:00` (día siguiente) |

En los dos casos los valores son medianoches: la del mismo día en la noche polar, y la del día
y la del siguiente en el sol de medianoche. Un amanecer o atardecer real exactamente a las 00:00
solo ocurre en los días de transición cerca de los círculos polares. Se acepta mostrar "-" en
ese caso extremo; queda documentado en el ADR.

**Justificación**: FR-002a permite esta derivación de presentación. La regla es local (no
depende de la latitud ni del calendario) y se prueba con fixtures reales.

**Limitaciones conocidas** (se documentan en el ADR 0004):
- El proveedor usa el `00:00` como marca de "no ocurre". Un amanecer o atardecer real
  exactamente a las 00:00 no se puede distinguir de esa marca y se muestra como "-".
- El contrato transporta `HH:mm` sin fecha. Un atardecer después de medianoche (p. ej.
  `D+1 T00:10`, en días de transición cerca de los círculos polares) se muestra como "00:10" en
  el día D.

**Alternativas**:
- Mirar el par amanecer/atardecer (`sunrise == sunset` para la noche polar, `sunset` del día
  siguiente para el sol de medianoche): no resuelve la ambigüedad del `00:00` y fallaría en los
  días de transición, en los que solo uno de los dos eventos ocurre.
- Pedir además `daylight_duration` (0 o 86 400 s en esos días): un dato más que tampoco
  distingue los días de transición, en los que la duración no es 0 ni 86 400 s pero uno de los
  eventos sigue marcado con `00:00`.
- Enviar fecha y hora completas en el contrato: resolvería el atardecer después de medianoche,
  pero obligaría al frontend a comparar fechas para un caso extremo; se deja como limitación.
- Mostrar "00:00": engañoso; el caso límite del spec pide "-".

## R4. Índice UV: redondeo, nivel y dónde se clasifica (FR-012, FR-012b)

**Decisión**:
- **Backend (dominio)**: redondea `uv_index_max` al entero más cercano, con las mitades hacia
  arriba (`(int) Math.floor(uv + 0.5)`). El contrato expone `uvIndex` como entero ≥ 0.
- **Frontend**: `uvLevelOf(uvIndex)` en `src/lib/weather-presentation.ts` clasifica en los 5
  niveles de la OMS (0–2 bajo, 3–5 moderado, 6–7 alto, 8–10 muy alto, 11 o más extremo). Los
  colores de la etiqueta están en el mismo módulo, que es la fuente única de colores (003, R6).

**Justificación**:
- El redondeo en el dominio garantiza que el número del contrato es el que se muestra, y que el
  nivel sale de ese mismo entero (caso límite "UV en el límite entre niveles").
- La escala de la OMS no depende del proveedor; a diferencia del código WMO de 003, no hay
  vocabulario del proveedor que aislar. El nivel solo existe para la presentación (nombre en el
  catálogo y color), así que se resuelve junto a sus colores y su prueba de contraste. Un enum
  `UvLevel` en el contrato sería redundante con el entero.

**Alternativas**:
- Enum `uvLevel` en el contrato y clasificación en el dominio: dos campos que deben coincidir y
  una prueba de coherencia más, sin beneficio para el usuario.
- Enviar el decimal y redondear en el navegador: el redondeo de JS (`Math.round`) y el de Java
  coinciden para valores positivos, pero se pierde la garantía de que el contrato y la pantalla
  muestran el mismo número.

## R5. Colores de la etiqueta UV (FR-012b, SC-009)

**Decisión**: una etiqueta pequeña (`UvBadge`) con relleno del color de la OMS, texto del nivel
en un color de contraste por nivel y borde del color de tinta del tema (`--ink`).

Referencia: guía de la OMS "Global Solar UV Index: A Practical Guide" (2002), tabla 4 y
anexo D (verde, amarillo, naranja, rojo y violeta).

**Verificado el 2026-12-04 (T004)**: los valores de partida de este plan (`#289500`, `#f7e400`,
`#f85900`, `#d8001d`, `#6b49c8`, los de uso habitual de la escala) **no coinciden** con la guía.
La guía define cada color por su referencia Pantone (tabla 4: PMS 375, 102, 151, 032 y 265) y
los dibuja en el PDF publicado por la OMS (IRIS, handle `10665/42459`, archivo
`9241590076.pdf`) en un único espacio `CalRGB` con `WhitePoint [0.9505 1 1.089]` (D65),
`Gamma [2.22221 2.22221 2.22221]` y la matriz de sRGB. Los mismos cinco colores básicos aparecen
en la tabla 4 (página 11) y en la escala graduada del anexo D (página 22, en los valores 1, 3, 6,
8 y 10). Con el blanco D65, la matriz de sRGB y una gamma de ≈ 2,2, los componentes se leen como
sRGB codificado, que es lo habitual. La conversión exacta (gamma pura 2,22221 → curva por tramos
de sRGB) da `#51b82d`, `#f8f100`, `#efa100`, `#df0024` y `#c678aa`: como mucho 5 unidades por
canal y 1,0° de matiz OKLCH de diferencia, con los mismos colores de texto y contrastes ≥ 5,04.
Se usan los valores leídos como sRGB, confirmados por el usuario el 2026-12-04:

| Nivel (rangos de FR-012) | Pantone (tabla 4) | Color en el PDF (`CalRGB`) | Referencia sRGB |
|--------------------------|-------------------|----------------------------|-----------------|
| Bajo (0–2) | PMS 375 | 0,325 0,718 0,196 | `#53b732` |
| Moderado (3–5) | PMS 102 | 0,973 0,945 0 | `#f8f100` |
| Alto (6–7) | PMS 151 | 0,937 0,627 0 | `#efa000` |
| Muy alto (8–10) | PMS 032 | 0,871 0 0,161 | `#de0029` |
| Extremo (11+) | PMS 265 | 0,773 0,471 0,663 | `#c578a9` |

La tabla 4 de la guía escribe los rangos como 1–2, 3–5, 6–7, 8–10 y 11+ (sin el 0); aquí se usan
los de FR-012, en los que 0 es "Bajo".

Tabla recalculada con esas referencias (contraste WCAG 2.x; matiz OKLCH):

| Nivel | Referencia OMS | Relleno | Matiz OKLCH (ref. = relleno) | Texto | Contraste texto/relleno |
|-------|----------------|---------|------------------------------|-------|-------------------------|
| Bajo (0–2) | `#53b732` | `#53b732` | 139,2° | `#0f2433` | 6,20 |
| Moderado (3–5) | `#f8f100` | `#f8f100` | 107,6° | `#0f2433` | 13,31 |
| Alto (6–7) | `#efa000` | `#efa000` | 73,8° | `#0f2433` | 7,34 |
| Muy alto (8–10) | `#de0029` | `#de0029` | 24,1° | `#ffffff` | 5,07 |
| Extremo (11+) | `#c578a9` | `#c578a9` | 342,0° | `#0f2433` | 5,02 |

- Ningún relleno se ajusta: con los valores de la guía, todos los textos superan 4,5:1 y el matiz
  del relleno es el de la referencia (desviación 0°).
- El texto del nivel "Extremo" pasa a ser oscuro: el blanco da 3,17:1 sobre `#c578a9`. En
  "Muy alto" el texto oscuro daría 3,13:1, así que sigue siendo blanco.
- El violeta de la guía (`#c578a9`) es un malva más claro y rosado que el habitual `#6b49c8`;
  es el color que la OMS publica para "Purple" en su propio documento.
- Valores anteriores, descartados: `#289500`/`#33a300`, `#f7e400`, `#f85900`, `#d8001d` y
  `#6b49c8` (texto blanco).
- **Borde**: `--ink` del tema (`#0f2433` claro, `#e3eaef` oscuro). Frente a las superficies
  sobre las que se dibuja (R6), el contraste está entre 13,3 y 15,1 en el tema claro y entre
  12,5 y 14,2 en el oscuro, muy por encima de 3:1.
- El relleno y el texto no dependen del tema, igual que las paletas de condición de 003.

**Justificación**: es la opción elegida por el usuario: superficie propia con borde y colores de
la OMS sin ajustar. La tabla demuestra que es viable. `weather-presentation.test.ts`
verifica la tolerancia de matiz, el contraste del texto y el del borde con los valores reales del
módulo.

**Alternativas**:
- Colores de la OMS sin superficie propia (texto coloreado o punto de color sobre el fondo): el
  amarillo da 1,19:1 sobre blanco y el naranja 2,05:1 sobre `--surface` claro. Haría falta
  oscurecer o aclarar mucho, y el color dejaría de reconocerse.
- Variantes del relleno por tema: duplica la tabla sin necesidad, porque el borde ya resuelve el
  contraste con la superficie.

## R6. Dónde se dibuja la sección del pronóstico (FR-009, FR-012b, FR-024, FR-025)

**Decisión**: la sección va **fuera de la escena de la condición**, justo debajo, dentro de
`<main>` y sobre el fondo del tema. Es una tarjeta con `--surface`, borde `--border` y la misma
tipografía, radios y espaciado que la lista de resultados y los mensajes de 003. Los iconos de
condición son los de 003 (`ConditionIcon`, variante de día) en `currentColor`.

Las superficies sobre las que se dibuja efectivamente cualquier elemento del pronóstico son
cuatro: `--background` y `--surface`, en tema claro y en tema oscuro. Son las que enumera este
plan para FR-012b y FR-025.

**Justificación**:
- Cumple "una lista vertical debajo del clima actual, en la misma pantalla" (FR-009).
- El contraste deja de depender de 16 degradados, de su versión atenuada y de los fotogramas de
  las animaciones. Los tokens de tema ya se verifican en `weather-presentation.test.ts`, y las
  pruebas de axe evalúan los colores planos, que no pueden evaluar sobre degradados (003, R6 y
  R10).
- El aviso de desactualización atenúa solo la escena, así que el pronóstico nunca se atenúa
  (caso límite del spec) sin ninguna regla adicional.
- No altera la escena de 003: `errors.spec.ts`, que comprueba que la ficha no contiene "°C" con
  error, sigue siendo válido (hallazgo B1 de la revisión).

**Alternativas**:
- Dentro de la escena, sobre el "suelo": continuidad visual, pero obliga a verificar el contraste
  en 17 presentaciones × atenuadas × degradados × fotogramas, y metería el pronóstico en la
  región de la ficha (rompe las afirmaciones de 001 sobre "ningún dato de clima").
- Una pantalla o ruta propia: fuera de alcance (spec, "Out of Scope").

## R7. Filas desplegables accesibles (FR-011, FR-026, FR-027, FR-029)

**Decisión**: patrón de disclosure de WAI-ARIA. Cada día es un `<li>` con un `<button
aria-expanded aria-controls>` que contiene el resumen (día, icono, máxima, mínima,
probabilidad), seguido de un bloque de detalle con `id` que se oculta con el atributo `hidden`
mientras está plegado. El estado `expanded` vive en el componente de la fila (`useState`), así
que cada fila es independiente y todas empiezan plegadas al montarse.

- **Plegado tras recargar**: la lista se monta con `key={generation}`, un contador que aumenta
  con cada pronóstico recibido. Un pronóstico nuevo ("Actualizar", "Reintentar", otra ciudad)
  crea filas nuevas plegadas (FR-018a).
- **Objetivo táctil**: la fila completa es el botón; mide ≥ 44 px de alto y todo el ancho.
- **Movimiento**: sin animación al desplegar. Así FR-029 se cumple trivialmente y la regla
  global de `prefers-reduced-motion` de 003 sigue cubriendo cualquier transición de color.
- **Nombre accesible**: el contenido del botón. El día lleva su nombre completo en un `sr-only`
  y el abreviado con `aria-hidden`. El icono tiene `aria-label` (catálogo de 003) y la condición,
  su nombre en un `sr-only`.
- **Sin condición** (FR-014, decisión del usuario): icono neutro propio `NoConditionIcon`, un
  círculo discontinuo que no sugiere ningún tiempo (sin sol, luna, nube ni precipitación). Usa la
  retícula de 24 × 24, el trazo de 1,75 y `currentColor` de los iconos de 003, con `aria-label`
  "Condición no informada" del catálogo, y va junto al "-" del nombre. Se dibuja en `--ink`
  sobre `--surface`, así que su contraste es el del texto del tema (≥ 3:1 exigido a un icono
  informativo; da más de 12:1).

**Justificación**: es el patrón estándar para mostrar y ocultar contenido; un botón nativo da el
teclado (Enter/Espacio) y el anuncio del estado sin código adicional.

**Alternativas**:
- `<details>/<summary>`: el anuncio de `summary` varía entre lectores de pantalla, el marcador
  hay que ocultarlo por navegador y es más difícil plegar todo al recargar.
- Un acordeón con una sola fila abierta: lo descarta el caso límite "Varias filas desplegadas".

## R8. Nombres de los días (FR-013)

**Decisión**: "Hoy" para el primer día. Para los demás, nombre del día de la semana del catálogo
más el número de día del mes: "Mié 9" visible y "Miércoles 9" para tecnologías de asistencia. El
día de la semana se calcula a partir de la fecha del contrato (`YYYY-MM-DD`) como fecha de
calendario (`Date.UTC` y `getUTCDay()`), sin ninguna zona horaria.

**Justificación**: los nombres salen del catálogo (Principio VIII, FR-030) y no dependen del
idioma del dispositivo. Calcular en UTC una fecha de calendario evita que la zona del dispositivo
la desplace un día. Con número de día, "Vie 11" no se confunde con "Vie 4" (FR-013).

**Alternativas**:
- `Intl.DateTimeFormat` con el idioma del dispositivo: texto fuera del catálogo y en otro idioma
  si el dispositivo no está en español.
- "Mañana" para el segundo día: el spec no lo pide y añade una regla sin valor claro.

## R9. Estado del pronóstico en la página (FR-017 a FR-021, FR-017a)

**Decisión**: un segundo estado en `page.tsx`, paralelo al del clima:

```text
ForecastState = idle | loading(city) | loaded(city, forecast, generation) | error(city)
```

Usa una segunda instancia de `useLatestRequest`, independiente de la del clima:

- **Elegir ciudad o identificarla por ubicación**: `loadWeather(city)` y `loadForecast(city)`
  en paralelo.
- **"Actualizar"**: los dos.
- **"Reintentar"**: solo `loadForecast(city)`.
- **Error de la detección de ubicación**: `cancel()` y `idle` en los dos (FR-017a).
- **Visibilidad**: la sección se pinta solo si el clima no está en `idle`, así que va con la
  ficha (FR-017a).
- **Datos anteriores**: al pasar por `loading` no queda ningún pronóstico anterior (FR-017,
  FR-018a).

**Justificación**: `useLatestRequest` ya resuelve las respuestas fuera de orden ("Cambio de
ciudad durante la carga"). Dos instancias independientes dan FR-019 sin código nuevo.

**Alternativas**:
- Un único estado combinado: acopla los errores y obliga a modelar 4 × 4 combinaciones.
- Una librería de datos (SWR, React Query): dependencia nueva sin necesidad (Principio VI).

## R10. Backend: puertos, caso de uso y regla "sin días" (FR-020)

**Decisión**:
- **Puerto de salida** `DailyForecastProvider.daily(lat, lon) → List<DailyObservation>`,
  implementado por el adaptador nuevo `OpenMeteoDailyForecastProvider`.
- **Caso de uso** `GetDailyForecast` / `GetDailyForecastService`: valida las coordenadas como el
  clima actual, llama una vez al proveedor dentro de `OperationLog` y construye `DailyForecast`.
  Si el proveedor responde sin días, lanza `ProviderUnavailableException` dentro de la llamada
  registrada, así que el log dice `PROVIDER_ERROR` y la API responde `502 PROVIDER_UNAVAILABLE`.
- **Arrays de distinta longitud o con `null`**: el adaptador lee el índice `i` de cada array si
  existe y no es `null`. Si no, ese dato queda vacío para ese día (FR-015). El número de días
  lo marca `daily.time`, que se limita a 7.
- **Valores ilegibles** (decidido en la revisión de la fase 2): un `sunrise` o `sunset` que no es
  una fecha y hora ISO 8601 (p. ej. `"06:04"`) se trata como dato ausente de ese día y se muestra
  "-", sin perder el resto del pronóstico (FR-015). Una fecha de `daily.time` ausente o ilegible
  no permite ubicar el día en el calendario: la respuesta se considera inválida y la API responde
  `502 PROVIDER_UNAVAILABLE`.

**Justificación**: un puerto por capacidad, como `CityCatalog`, `WeatherProvider` y
`NearbyPlaceFinder`. Ampliar `WeatherProvider` obligaría a tocar sus dobles de prueba y
mezclaría dos llamadas con zonas horarias distintas en una misma clase. `HexagonalArchitectureTest`
cubre el paquete nuevo sin cambios.

**Alternativas**:
- Un método más en `WeatherProvider` / `OpenMeteoWeatherProvider`: menos archivos, pero una clase
  con dos consultas y dos formatos de hora distintos (`unixtime`/`GMT` frente a `iso8601`/`auto`).
- Devolver `200` con `days: []` y que el frontend lo trate como error: el contrato permitiría un
  estado que el spec define como fallo. Con `minItems: 1` el contrato lo excluye.

## R11. Tiempos de espera (FR-020)

**Decisión**: sin cambios. La llamada nueva usa el `RestClient.Builder` autoconfigurado
(1 s de conexión + 3 s de lectura, `spring.http.clients.*`) y el frontend corta a 5 s
(`backend-client.ts`). La respuesta pesa unos 1,2 KB, como la del clima actual.

**Alternativas**: tiempos propios, como `nearest-city`: innecesario, porque es una sola llamada.

## R12. Observabilidad (FR-034, FR-035, Principio V)

**Decisión**:
- **Backend**: una línea por petición con `OperationLog`, `operation=DAILY_FORECAST`, `outcome`
  (`SUCCESS`, `PROVIDER_ERROR`, `TIMEOUT`), `durationMs`, `latitude`/`longitude` de la ciudad
  consultada y `days` (número de días recibidos).
- **Métricas**: las automáticas de Spring, sin código nuevo:
  - `http.server.requests` con `uri=/api/v1/daily-forecast`, que da su propio temporizador,
    volumen, latencia y tasa de error por `status`;
  - `http.client.requests` con la plantilla de la URI de la consulta diaria, sin coordenadas
    reales en las etiquetas.
- **Frontend**: `backend-client.ts` registra `operation=DAILY_FORECAST` con su resultado y su
  duración, sin la query string.

**Justificación**: es el mismo patrón que 001 y 002. Las coordenadas de la ciudad son datos
operativos permitidos (Principio V); la ubicación del usuario nunca llega a este endpoint
(FR-032). `MetricsTest` se amplía para verificar el temporizador propio y que ninguna etiqueta
lleva coordenadas.

## R13. Privacidad (FR-032, SC-011)

**Decisión**: tres verificaciones automáticas.
1. **Unidad (frontend)**: la página pide `/api/daily-forecast` con las coordenadas de la ciudad
   identificada, nunca con las del usuario (prueba de página con `fetch` simulado).
2. **E2E**: en `location.spec.ts`, la petición a `/api/daily-forecast` lleva las coordenadas de
   la ciudad del backend simulado y no las que entrega la geolocalización simulada.
3. **Backend**: `ForecastPrivacyTest` hace una petición al pronóstico con las coordenadas de una
   ciudad, más una fallida (`502`) y otra inválida (`400`), y comprueba tres cosas: el cuerpo de
   error es solo `{"code": …}`, ningún log contiene la ubicación de usuario usada en
   `LocationPrivacyTest`, y ninguna etiqueta de métrica contiene coordenadas.

**Justificación**: FR-032 exige verificación automática. La garantía real es que el pronóstico se
pide con la ciudad; las pruebas 1 y 2 lo fijan en el lugar donde podría romperse.

## R14. Fixtures (Principio II)

**Decisión**: capturar respuestas reales en `backend/src/test/resources/openmeteo/` (es la única
tarea con red):

| Archivo | Consulta (R1) | Para qué |
|---------|---------------|----------|
| `daily-cordoba.json` | Córdoba (−31,4135; −64,18105) | Caso normal, 7 días |
| `daily-tokyo.json` | Tokio (35,6895; 139,69171) | Fecha local adelantada (SC-010) |
| `daily-longyearbyen-polar-night.json` | (78,22; 15,65) | `sunrise`/`sunset` = `D T00:00` (R3) |
| `daily-mcmurdo-midnight-sun.json` | (−77,85; 166,67) | `sunrise` = `D T00:00`, `sunset` = `D+1 T00:00` (R3) |
| `daily-partial.json` | Derivada de `daily-cordoba.json`: `null` en varios arrays y sin `uv_index_max` | Datos ausentes (FR-015) |
| `daily-empty.json` | Derivada: `"time": []` | Sin días → 502 (FR-020) |
| `daily-uv-boundaries.json` | Derivada: `uv_index_max` = `[2.49, 2.5, 5.5, 7.5, 10.5, 0, 11.2]` | Redondeo y límites (SC-009) |

Las derivadas se marcan como tales en el README de las fixtures, como en 001 y 003.
