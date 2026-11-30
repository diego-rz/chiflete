# Research: Clima en mi ubicación

**Feature**: [spec.md](./spec.md) | **Plan**: [plan.md](./plan.md)

Decisiones de la fase 0. Todo lo que la funcionalidad 001 ya resolvió (stack, contrato generado,
i18n, docker-compose) se reutiliza sin cambios; ver
[research de 001](../001-city-current-weather/research.md). Las llamadas reales a proveedores se
hicieron el 2026-11-22 sin ningún dato de usuario (solo ids de ciudad y coordenadas públicas de
prueba).

## R1. Cómo encontrar la ciudad más cercana a unas coordenadas

- **Decision**: el backend llama a la API web gratuita de GeoNames
  `GET https://secure.geonames.org/findNearbyPlaceNameJSON?lat={lat}&lng={lng}&maxRows=1&username={username}`
  con la ubicación ya redondeada, toma el `geonameId` de la localidad más cercana y la completa
  con Open-Meteo `GET /v1/get?id={id}&language=es&format=json`, para mostrarla con los mismos
  nombre, provincia y país que la búsqueda de 001 (FR-007).
  Revisado el 2026-11-22 a pedido del responsable del proyecto: la primera versión de este plan
  usaba un índice local de GeoNames (`cities1000`) dentro del backend; se descartó para no
  versionar ni mantener ese listado.
- **Rationale**:
  - **Open-Meteo no ofrece geocodificación inversa**: su Geocoding API solo busca por nombre
    (`/v1/search`) o por id (`/v1/get`).
  - **Los ids de Open-Meteo son los de GeoNames**: `GET /v1/get?id=3860259&language=es`
    devuelve "Córdoba", `admin1` "Provincia de Córdoba", `country` "Argentina" (verificado), el
    mismo registro que la búsqueda de 001. Un id desconocido devuelve `400`
    `{"reason":"Location ID not found.","error":true}`.
  - **Mismo conjunto de datos**: GeoNames es la fuente de la Geocoding API de Open-Meteo, así que
    el `geonameId` encaja sin buscar de nuevo por nombre (evita elegir mal entre homónimas).
  - **Sin listado que mantener** en el repositorio y con todas las localidades de GeoNames, no
    solo las de 1 000 habitantes o más, por lo que FR-007 no necesita enmienda.
  - **Condiciones** (documentación oficial, [export](https://www.geonames.org/export/)): datos
    gratuitos con licencia CC BY 4.0 (el pie de la aplicación ya atribuye "Ubicaciones:
    GeoNames"); uso comercial permitido; 10 000 créditos por día y 1 000 por hora por aplicación
    (`username`); un crédito por petición en la mayoría de servicios; sin garantía de
    disponibilidad en el servicio gratuito (el SLA es solo de los servicios premium).
- **Costes aceptados**:
  - **La ubicación sale del sistema**: GeoNames recibe la ubicación redondeada a ~1 km, desde la
    IP del backend (nunca la del usuario) y sin ningún identificador. Se justifica en el ADR 0002
    frente al Principio IV.
  - **Una credencial nueva**: el `username` de GeoNames (R4).
  - **Cupo compartido**: más de 1 000 detecciones por hora entre todos los usuarios agotan el
    cupo y se muestra "Error interno" hasta la hora siguiente (FR-014).
  - **Dos llamadas a proveedores por petición**: se ajustan los tiempos de espera (R5).
- **Alternatives considered** (búsqueda del 2026-11-22):
  - **Índice local `cities1000`** (primera versión del plan): la ubicación no sale del sistema y
    no hay cupos ni credenciales, pero obliga a versionar 1,8 MB de datos y un script de
    actualización, y solo considera localidades de 1 000 habitantes o más. Descartado por el
    responsable del proyecto.
  - **Nominatim (OpenStreetMap)**: máximo absoluto de 1 petición por segundo para toda la
    aplicación según su [política de uso](https://operations.osmfoundation.org/policies/nominatim/),
    con bloqueo de IP si se supera; nombres e ids que no coinciden con los de 001.
  - **Photon (komoot)**: sin clave y sin límites publicados ("uso razonable", con riesgo de
    bloqueo); datos de OpenStreetMap que no coinciden con los de 001.
  - **BigDataCloud (cliente)**: sus condiciones prohíben enviar las coordenadas a un servidor
    propio antes de consultarlo; el navegador tendría que llamar a un tercero, lo que rompe el
    ADR 0001 y el Principio IV. Su versión de servidor exige clave.
  - **Geoapify, LocationIQ, OpenCage**: clave obligatoria, cupos de 3 000, 5 000 y 2 500 (solo
    pruebas) peticiones diarias y datos que no coinciden con los de 001.

## R2. Uso de `findNearbyPlaceName`

- **Decision**:
  - Parámetros: `lat`, `lng` (2 decimales), `maxRows=1`, `cities=cities1000`, `radius=300` y
    `username`, todos como variables de plantilla de URI, para que ni la ubicación ni la
    credencial aparezcan en la etiqueta `uri` de `http.client.requests` (mismo mecanismo
    verificado en 001, research R10). Sin `lang`: los nombres se toman de Open-Meteo.
  - **`cities=cities1000`**: sin filtro, en el centro de Buenos Aires (-34.60, -58.38) devuelve
    el barrio "San Nicolas" (`PPLX`, población 0) en lugar de la ciudad; con el filtro devuelve
    "Buenos Aires" (`PPLC`). En Córdoba ambos devuelven la ciudad. Por eso se filtra a localidades
    de 1 000 habitantes o más (o capitales), y FR-007 se enmienda en ese sentido.
  - **`radius=300`**: sin `radius`, el radio por defecto es menor de 90 km (un punto del mar a
    90 km de Santa Clara del Mar no devuelve nada, y uno de la meseta de Chubut a 60 km de Paso de
    Indios sí). 300 km es el máximo del servicio gratuito: con más responde el error `24` "the
    radius is too big for the free service, max=300". Más allá de 300 km no hay ciudad y se
    aplica FR-011b, por lo que FR-011 ("sin límite de distancia") se enmienda a "hasta 300 km".
- **Respuesta** (verificada el 2026-11-22 con la cuenta del proyecto):
  `{"geonames":[{"geonameId":3860259,"name":"Córdoba","adminName1":"Cordoba","countryName":"Argentina","lat":"-31.40648","lng":"-64.18853","distance":"1.70419","fcode":"PPLA",…}]}`.
  `distance` es un texto en km y las coordenadas también son texto. `adminName1` no sigue las
  reglas de nombre de 001 ("Cordoba" frente a "Provincia de Córdoba" de Open-Meteo), lo que
  confirma que los nombres deben venir de `/v1/get`. Sin localidades en el radio (mar abierto,
  Antártida interior) responde `{"geonames":[]}` con `200`, no el error `15`.
- **Errores** (documentación de [excepciones](https://www.geonames.org/export/webservice-exception.html)
  y pruebas reales):
  - Los errores llegan como `{"status": {"message": "...", "value": N}}` y **no siempre con un
    estado HTTP de error**: el cupo diario agotado (`18`) llegó con `200`, y un usuario inexistente
    (`10`) con `401`. El adaptador comprueba `status` en toda respuesta, sea cual sea el estado.
  - Lista `geonames` vacía (lo verificado) o `15` (por si acaso) → no hay ciudad →
    `NO_CITY_FOUND` (FR-011b).
  - Cualquier otro código (`10` credencial, `13` timeout de base de datos, `18`–`20` cupos,
    `22` sobrecarga, …) → `ProviderUnavailableException` (→ "Error interno"). El código numérico
    se registra (no es un dato del usuario) para poder distinguir un cupo agotado de una
    credencial mal configurada; el mensaje no se registra.
- Los errores `24` (radio) y `18` (cupo diario) también llegan con `200`; `10` (usuario
  inválido), con `401`.

## R3. Distancia mostrada

- **Decision**: el dominio calcula la distancia de haversine (radio terrestre medio
  6 371,0088 km) entre la ubicación redondeada y las coordenadas de la ciudad que devuelve
  Open-Meteo, con 1 decimal. No se usa el campo `distance` de GeoNames.
- **Rationale**: la distancia corresponde exactamente a la ciudad mostrada y a sus coordenadas
  (las mismas con las que se pide el clima), no depende del formato del campo de un tercero y se
  prueba sin red.
- **Alternatives considered**: usar `distance` de GeoNames (formato no documentado, y referido a
  sus coordenadas, no a las de la ciudad mostrada).

## R4. Credencial de GeoNames

- **Decision**: `username` de una cuenta gratuita de GeoNames con los servicios web habilitados,
  suministrado en tiempo de ejecución por la variable de entorno `GEONAMES_USERNAME`
  (`chiflete.geonames.username`). En local se pone en un `.env` en la raíz (ya ignorado por
  `.gitignore`: `.env*`) que lee `compose.yaml`. Nunca se versiona, nunca se registra y no aparece
  en métricas ni respuestas.
- **Sin credencial**: el backend arranca igual (la búsqueda y el clima de 001 no la necesitan),
  registra una advertencia al arrancar y el endpoint responde `502`, de modo que la UI muestra
  "Error interno". Las pruebas usan un valor ficticio.
- **Rationale**: Principio IV (secretos solo por configuración externa). Exigirla para arrancar
  impediría usar la aplicación sin cuenta de GeoNames.
- **Alternatives considered**: cuenta `demo` (prohibida en aplicaciones por GeoNames y casi
  siempre agotada); fallar al arrancar sin credencial (bloquea las funcionalidades que no la usan).

## R5. Tiempos de espera con dos llamadas

- **Decision**: las dos llamadas de este endpoint usan clientes propios con **1,5 s de conexión y
  2 s de lectura** cada uno. Con el cliente HTTP del JDK, la "lectura" es el tope de toda la
  petición (conexión y TLS incluidos), así que cada llamada dura como mucho 2 s y las dos, 4 s,
  por debajo del límite de 5 s del frontend (FR-014). La búsqueda y el clima de 001 conservan
  1 s + 3 s. Se aplican por cliente al construir cada `RestClient` (no con la configuración
  global `spring.http.clients.*`).
- **Rationale** (medido el 2026-11-22 desde la máquina de desarrollo, en Argentina):
  - Sin conexión reutilizada: GeoNames, TCP 0,26 s y TLS completo 0,52 s, total 0,77–1,0 s;
    Open-Meteo `/v1/get`, TCP 0,28 s y TLS completo 0,80 s, total 1,07 s. Con la conexión
    reutilizada, `/v1/get` responde en 0,26 s.
  - **El tiempo de conexión del cliente del JDK incluye el TLS** (verificado en T031): contra
    Open-Meteo, 600 ms de conexión agota el tiempo aunque el TCP ya terminó, y 2 s responde.
  - **El tiempo de lectura es el tope de toda la petición** (verificado en T066, recorriendo la
    quickstart con los proveedores reales): Spring lo aplica como `HttpRequest.timeout()`, que en
    el JDK incluye la conexión. Con 1 s, `/v1/get` en una conexión nueva agota el tiempo a los
    1,009 s (TLS 0,8 s + respuesta ~0,27 s) y el endpoint devolvía `504` aunque ambos proveedores
    funcionaban; con 2 s responde en 1,08 s. Las pruebas con proveedores simulados no podían
    detectarlo.
  - Historial: 0,5 s + 1,5 s (plan) fallaría siempre por el TLS; 1 s + 1,5 s y luego 1,5 s + 1 s
    (primeras versiones de la implementación) fallaban en la primera conexión por las dos
    razones anteriores.
  - Con los tiempos de 001 (1 s + 3 s) el peor caso serían 6 s, por encima del límite del
    frontend.
- **Verificado en la implementación**: los tiempos por cliente se fijan con
  `ClientHttpRequestFactoryBuilder.detect().build(HttpClientSettings.defaults().withTimeouts(…))`
  sobre un clon del `RestClient.Builder` autoconfigurado, que conserva las métricas. Queda
  pendiente medir la latencia desde el despliegue real.
- **Alternatives considered**: un presupuesto total compartido que reparte el tiempo restante
  (más lógica de la que el caso justifica); llamar a ambas en paralelo (imposible: la segunda
  necesita el id de la primera).

## R6. Contrato del nuevo endpoint

- **Decision**: `POST /api/v1/nearest-city` con cuerpo JSON `{latitude, longitude}` (esquema
  `UserLocation`). Respuestas: `200` con `NearestCity` (`city` + `distance` en km), `404` con
  `NO_CITY_FOUND`, `400`, `502` y `504` como en 001. Versión del contrato: 1.1.0.
- **Rationale**:
  - **POST para que la ubicación no viaje en la URL**: las URLs con su query string quedan en
    logs de acceso de proxies y servidores intermedios que el proyecto no controla (FR-020). En
    `current-weather` las coordenadas son de la ciudad, no del usuario, por eso allí basta GET.
  - **`404 NO_CITY_FOUND`** distingue "no hay ciudad" (FR-011b, mensaje propio) de los fallos del
    proveedor ("Error interno", FR-014).
  - **La distancia la calcula el backend** (R3); el frontend solo la formatea.
    `x-unit: { METRIC: km }` (Principio IX).
  - La ciudad usa el esquema `City` de 001: la UI reutiliza la tarjeta del clima y "Actualizar"
    (FR-008, FR-010).
- **Alternatives considered**: `GET` con la ubicación en la query; `200` con `city` opcional;
  devolver ciudad y clima juntos (acopla dos recursos y duplica "Actualizar").

## R7. Reducción de precisión

- **Decision**: el navegador redondea latitud y longitud a 2 decimales antes de enviarlas
  (0,01° ≈ 1,1 km en latitud y menos en longitud, FR-018). El backend vuelve a redondear a
  2 decimales en el dominio (`UserLocation`) antes de usarlas o enviarlas a GeoNames.
- **Rationale**: ~1 km basta para elegir la localidad y no ubica un domicilio. Con la ubicación
  saliendo hacia GeoNames, el doble redondeo garantiza que nunca sale con más precisión aunque un
  cliente no la reduzca.
- **Alternatives considered**: 1 decimal (~11 km: elige mal en áreas metropolitanas);
  `multipleOf: 0.01` en el contrato (los validadores fallan con decimales binarios).

## R8. Detección en el navegador

- **Decision**: `navigator.geolocation.getCurrentPosition` con
  `{ enableHighAccuracy: false, timeout: 10000, maximumAge: 0 }`, llamada solo desde el
  manejador del clic de "Usar mi ubicación" (FR-002).
  - **Disponibilidad (FR-003)**: `window.isSecureContext && "geolocation" in navigator`,
    evaluada en el cliente tras hidratar (`useSyncExternalStore` con instantánea de servidor
    `false`): el HTML del servidor no incluye el botón y no hay desajuste de hidratación.
  - **Errores**: `PERMISSION_DENIED` (1) → mensaje de permiso (FR-012); `POSITION_UNAVAILABLE`
    (2) y `TIMEOUT` (3) → ubicación no disponible (FR-013).
  - **Tiempo de espera**: según la especificación W3C de Geolocation, `timeout` no cuenta el
    tiempo de respuesta al permiso; cubre FR-004.
  - **Repeticiones (FR-005)**: el botón queda deshabilitado durante la operación.
  - **Descartar si el usuario actúa (FR-006)**: cada detección lleva un número de generación y su
    resultado se ignora si mientras tanto el usuario escribió o eligió una ciudad.
  - **Sin Permissions API**: no se consulta el permiso al abrir (Clarifications 2026-11-22).
  - **`maximumAge: 0`**: cada pulsación detecta la ubicación de nuevo (Edge Cases, "Usuario en
    movimiento"). Revisado el 2026-11-22 en la implementación: con `maximumAge: 60000` (primera
    versión) el navegador devolvía durante un minuto la posición anterior, de modo que un usuario
    que se había movido, o que reintentaba tras un error, veía la misma ubicación (lo detectó la
    E2E de reintento de US3).
- **Contexto seguro**: solo HTTPS o `localhost`. En local funciona; un despliegue público
  necesita HTTPS (README del frontend). En HTTP plano el botón no se muestra.
- **Alternatives considered**: `watchPosition` (seguimiento continuo, fuera de alcance);
  geolocalización por IP (fuera de alcance y contraria al Principio IV).

## R9. Estado de la pantalla

- **Decision**: `page.tsx` coordina la detección: estados `idle`, `locating`, `resolving`,
  `denied`, `unavailable`, `noCity` y `error`, además del estado del clima de 001. `CitySearch`
  avisa cuando el usuario escribe (prop `onTextChange`) para descartar la detección y borrar sus
  mensajes (FR-006, FR-017). La tarjeta del clima recibe una `distance` opcional (FR-011a). La
  lógica de la geolocalización va en `src/lib/geolocation.ts`, probada sin React.
- **Alternatives considered**: contexto o gestor de estado global (Principio VI).

## R10. Next.js: reenvío de un POST

- **Decision**: `src/app/api/nearest-city/route.ts` con `export async function POST(request)`,
  que tipa el cuerpo con `components["schemas"]["UserLocation"]` y lo reenvía. `callBackend`
  acepta un `init` opcional (`method`, `body`) y la operación `NEAREST_CITY`; su log sigue sin
  URL, query ni cuerpo.
- **Rationale**: los Route Handlers aceptan POST (a confirmar en `node_modules/next/dist/docs/`
  según `frontend/AGENTS.md`). Ampliar `callBackend` reutiliza su timeout y su traducción de
  errores.
- **Alternatives considered**: Server Action (fuera del patrón `/api/*` y de su log común).

## R11. Observabilidad

- **Decision**:
  - Backend: una línea ECS por petición con `operation=NEAREST_CITY`, `outcome` (`SUCCESS`,
    `NO_CITY`, `PROVIDER_ERROR`, `TIMEOUT`), `durationMs` y, si GeoNames devolvió un error,
    `providerStatus` (su código numérico). **Sin** coordenadas del usuario, id de ciudad,
    distancia ni `username` (FR-020, FR-021).
  - Métricas: las de Actuator, `http.server.requests` con `uri=/api/v1/nearest-city` y
    `http.client.requests` con las plantillas de GeoNames y de `/v1/get?id={id}` (FR-022). Sin
    métricas propias.
  - Frontend: la misma línea JSON de `callBackend` con `operation=NEAREST_CITY`.
  - `ApiExceptionHandler` añade `HttpMessageNotReadableException` (JSON mal formado) a las
    respuestas `400`, para que el resolutor por defecto de Spring no registre fragmentos del
    cuerpo.
- **Pruebas de privacidad** (Principio V, SC-005): `LocationPrivacyTest` (`@SpringBootTest` con
  `OutputCaptureExtension`) envía coordenadas reconocibles y una credencial ficticia reconocible,
  y comprueba que ninguna aparece en logs, métricas ni respuestas de error, en ninguna forma (2 y
  5 decimales). En el frontend, una prueba de `callBackend` comprueba que el log no incluye el
  cuerpo, y un E2E que tras el recorrido no hay nada en `localStorage`, `sessionStorage` ni
  cookies (FR-019).

## R12. Pruebas

- **Decision**:
  - Backend: dominio puro (redondeo de `UserLocation`, haversine con pares conocidos); adaptador
    GeoNames con `MockRestServiceServer` (éxito, lista vacía, `18` y `24` con `200`, `10` con
    `401`, tiempo agotado); adaptador Open-Meteo `findById` con respuestas reales capturadas
    (`get-cordoba.json`, `get-not-found.json` con su `400`); servicio con puertos falsos;
    `NearestCityContractTest`; `LocationPrivacyTest`; la prueba de arquitectura existente cubre
    el nuevo adaptador.
  - Las respuestas de GeoNames se capturan de la API real con la cuenta del proyecto (como las de
    R2) y se guardan sin el `username`, que nunca aparece en el cuerpo de la respuesta.
  - Frontend: Vitest para `geolocation.ts` con `navigator.geolocation` simulado (concedido,
    denegado, no disponible, tiempo agotado, sin soporte, contexto inseguro), el Route Handler y
    los componentes. Playwright: recorrido feliz con `context.grantPermissions(["geolocation"])` y
    `context.setGeolocation(...)`; errores con `addInitScript` que sustituye
    `navigator.geolocation`. Todas las especificaciones llaman a `expectMobileFriendly`.
  - El backend simulado de E2E responde `POST /api/v1/nearest-city` según coordenadas fijas:
    Córdoba, un punto a 120 km de la ciudad más cercana, un punto sin ciudad (`404`) y la caída del
    proveedor (`502`).
- **Rationale**: todo determinista y sin red (Principio II).
