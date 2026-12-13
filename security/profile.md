# Perfil de seguridad: Chiflete

> Archivo versionado y **público**. Describe el contexto, nunca vulnerabilidades ni el estado de las
> mitigaciones (eso va en `security/private/`). Lo mantiene `security-threat-modeler` y lo aprueba
> el responsable del proyecto.

- **Última revisión**: 2026-12-13 (primera versión del 2026-12-07; actualizada con la plataforma y
  los planes de proveedores indicados por el responsable y, el 2026-12-13, con los topes de uso, el acceso de
  operación, la guarda de peticiones y los límites de los contenedores de la funcionalidad 005)
- **Nivel objetivo**: OWASP ASVS 5.0 nivel 2 (propuesto, pendiente de confirmar por el responsable)
  — aplicación pública y anónima expuesta a internet que consume proveedores con cupo y una
  credencial. Los capítulos de autenticación, sesiones y control de acceso por usuario no aplican:
  no hay cuentas.

## Descripción y exposición

Chiflete es una aplicación web pública, mobile-first y en español que busca ciudades por nombre (o
usa la ubicación del usuario, solo si la pide) y muestra su clima actual y un pronóstico diario de
7 días. La usan personas **anónimas**: no hay registro, cuentas, cookies de sesión ni persistencia.

Solo el frontend (Next.js) está pensado para quedar expuesto a internet: sirve la página y unos
Route Handlers `/api/*` que reenvían al backend. El backend (Spring Boot) vive en una red interna y
es el único que habla con los proveedores externos (Open-Meteo y GeoNames). Detalle en
`docs/adr/0001-arquitectura-inicial.md` a `0006-guarda-de-peticiones-del-frontend.md`.

## Componentes

| Componente | Tecnología | Expuesto a internet | Notas |
|---|---|---|---|
| Navegador | React 19 (cliente) | Es el cliente | Habla solo con el frontend. Pide la geolocalización al navegador solo al pulsar "Usar mi ubicación" y la reduce a 2 decimales antes de enviarla. |
| Frontend | Next.js 16 (servidor standalone, Node 24), imagen `node:24-alpine` | Sí (puerto 3000) | Página única, estáticos de `/_next/*` y Route Handlers `GET /api/cities`, `GET /api/current-weather`, `GET /api/daily-forecast`, `POST /api/nearest-city`. Llama al backend con un tope de 5 s (`src/lib/backend-client.ts`). Una guarda de peticiones (`instrumentation.ts`, ADR 0006) pone las cabeceras de protección del navegador en toda respuesta y responde 404 o 405 a lo no previsto. |
| Backend | Java 25, Spring Boot 4.1 (MVC, virtual threads), imagen `eclipse-temurin:25-jre` | No (solo red interna) | API `/api/v1/*` según `contract/openapi.yaml` en el puerto 8080; `health` y `metrics` de Actuator en otro puerto (8081, acceso de operación), que tampoco se publica. Sin base de datos; guarda en memoria, por ciudad y durante 5 minutos, el clima y el pronóstico, y cuenta en memoria su consumo de cada proveedor para no superar el tope propio (ADR 0005). |
| Open-Meteo Geocoding API | Tercero | — | Búsqueda de ciudades por nombre (`/v1/search`) y por id (`/v1/get`). |
| Open-Meteo Forecast API | Tercero | — | Clima actual y pronóstico diario (`/v1/forecast`). |
| GeoNames (API web) | Tercero | — | Localidad más cercana a una ubicación (`findNearbyPlaceNameJSON`). Requiere usuario. |
| GitHub Actions | CI | — | `.github/workflows/security.yml` (gitleaks, osv-scanner, trivy, CodeQL); Dependabot en `.github/dependabot.yml`. No hay workflow de build ni de despliegue. |

## Flujos de datos y fronteras de confianza

```mermaid
flowchart LR
  subgraph internet["Internet (no confiable)"]
    user["Navegador anónimo"]
  end
  subgraph borde["Borde (CDN/WAF sin decidir)"]
    edge["Ingress de Kubernetes<br/>terminación HTTPS"]
  end
  subgraph interna["Red interna (Kubernetes: red del clúster; en local: red de Docker de compose)"]
    fe["Frontend Next.js :3000<br/>página + /api/*"]
    be["Backend Spring Boot<br/>:8080 /api/v1/*<br/>:8081 /actuator/{health,metrics}"]
  end
  subgraph terceros["Proveedores externos"]
    omg["Open-Meteo Geocoding<br/>/v1/search, /v1/get"]
    omf["Open-Meteo Forecast<br/>/v1/forecast"]
    gn["GeoNames<br/>findNearbyPlaceNameJSON"]
  end
  subgraph ci["CI / cadena de suministro"]
    gha["GitHub Actions"]
    reg["Registros: Docker Hub, npm, Maven Central"]
  end

  user -- "HTTPS: texto buscado y coordenadas de la ciudad (query string);<br/>ubicación redondeada (cuerpo JSON de POST)" --> edge
  edge --> fe
  fe -- "HTTP interno, tope 5 s, BACKEND_URL" --> be
  be -- "HTTPS: texto buscado / id de ciudad" --> omg
  be -- "HTTPS: coordenadas de la ciudad" --> omf
  be -- "HTTPS: ubicación redondeada a ~1 km + usuario de GeoNames" --> gn
  reg -. "imágenes base y dependencias en el build" .-> fe
  reg -. "imágenes base y dependencias en el build" .-> be
  gha -. "análisis del repositorio" .-> reg
```

Fronteras que cruzan los datos:

1. **Internet → frontend**: todo lo que envía el navegador es no confiable (parámetros de query,
   cuerpo JSON, cabeceras).
2. **Frontend → backend**: los Route Handlers reconstruyen la petición (rutas fijas, parámetros
   codificados) y la envían por la red interna.
3. **Backend → proveedores**: salen datos del usuario (texto buscado, ubicación redondeada) y la
   credencial de GeoNames; entran datos de terceros que se muestran en la interfaz.
4. **Registros → imágenes**: dependencias e imágenes base de terceros entran en el build.

## Activos

| Activo | Por qué importa |
|---|---|
| Disponibilidad del servicio | Es una aplicación pública; sin proveedores no hay datos que mostrar. |
| Cupo de GeoNames (cuenta gratuita, compartido por toda la aplicación) | Si se agota, "Usar mi ubicación" deja de funcionar para todos hasta que se renueve (ADR 0002). |
| Uso de Open-Meteo (sin clave, uso no comercial) | Todas las funcionalidades dependen de él; su uso está sujeto a sus condiciones y límites. |
| Credencial `GEONAMES_USERNAME` | Única credencial del proyecto; quien la tenga consume el cupo de la aplicación. |
| Ubicación del usuario | Dato personal; solo sale redondeada a ~1 km y solo hacia GeoNames (ADR 0002). |
| Texto buscado | Puede revelar intereses del usuario; no debe quedar en logs ni métricas (constitución, Principio IV). |
| Integridad de lo que se muestra | Datos meteorológicos de terceros mostrados como propios. |
| Cadena de suministro (dependencias, imágenes base, acciones de CI) | Un componente comprometido llega al build y al despliegue. |
| Costos de infraestructura (cuando exista el despliegue) | CPU, egreso y volumen de logs crecen con el tráfico anónimo. |

## Datos

| Dato | Origen | Dónde se procesa | ¿Se registra o persiste? |
|---|---|---|---|
| Texto buscado (3-100 caracteres) | Usuario (query string de `GET /api/cities`) | Frontend → backend → Open-Meteo `/v1/search` | No se persiste. Por diseño no se registra en logs ni métricas de la aplicación (se registra solo `offset`). |
| Ubicación del usuario (2 decimales, ~1 km) | Geolocalización del navegador, solo tras pulsar el botón | Cuerpo de `POST /api/nearest-city` → backend (se vuelve a redondear) → GeoNames | No se persiste ni se registra en la aplicación (ADR 0002). |
| Coordenadas de la ciudad elegida | Respuestas de búsqueda o de nearest-city | Query string de clima y pronóstico → Open-Meteo `/v1/forecast` | El backend las registra como contexto operativo (no identifican al usuario; Principio V). |
| Dirección IP y cabeceras del cliente | Conexión del navegador | Borde y servidor Node | La aplicación no las registra. El procesador HTTP y el analizador de cookies del conector del backend no escriben en INFO ni DEBUG la cabecera recibida (`ConnectorLogPrivacyTest`). El borde o la plataforma (por definir) podrían hacerlo. |
| `GEONAMES_USERNAME` | Variable de entorno en tiempo de ejecución (en local, `.env` de la raíz, ignorado por git) | Backend, en la URL de la llamada a GeoNames | Nunca en el repositorio, logs, métricas ni respuestas (constitución, Principio IV). |
| Datos meteorológicos y nombres de ciudades | Open-Meteo / GeoNames | Backend (dominio) → frontend → interfaz | No se persisten. El clima y el pronóstico de cada ciudad consultada se guardan en memoria del backend hasta 5 minutos (máximo 1 000 por tipo), sin relación con ninguna persona ni petición, y se pierden al reiniciar. |
| Logs operativos | Frontend y backend | Salida estándar (JSON; ECS en el backend) | `operation`, `outcome`, `durationMs`, estado, `offset` o coordenadas de la ciudad, `providerStatus` de GeoNames, `provider` y `reason` si el servicio está saturado y, en los éxitos de clima y pronóstico, `saved` (si se atendió con una respuesta guardada). Los loggers del conector que reciben la cabecera de una petición mal formada no escriben en INFO ni DEBUG. |
| Métricas | Actuator | `/actuator/metrics` del backend (acceso de operación, 8081) | `http.server.requests` y `http.client.requests` con plantillas de URI (sin valores); `chiflete.requests.busy` (`provider`, `reason`) y `chiflete.responses` (`data`: `current_weather` o `daily_forecast`; `source`: `saved` o `provider`), solo contadores con esas etiquetas fijas, sin coordenadas ni nombres de ciudad. |

## Proveedores externos

| Proveedor | Para qué | Credencial | Límites o costo |
|---|---|---|---|
| Open-Meteo Geocoding API (`https://geocoding-api.open-meteo.com`) | Buscar ciudades (`/v1/search`) y completar la ciudad por id (`/v1/get`) | Ninguna | **Plan gratuito, uso no comercial** (decisión del responsable, 2026-12-07): sin clave ni acuerdo de servicio; los límites se aplican a la IP de salida del backend. Un uso comercial requeriría plan de pago y clave (ADR 0001). Licencia CC BY 4.0 con atribución. Cupo del plan gratuito (consultado el 2026-12-12): 600 llamadas por minuto, 5 000 por hora y 10 000 por día; el backend se limita al 80 % (ADR 0005). |
| Open-Meteo Forecast API (`https://api.open-meteo.com`) | Clima actual y pronóstico diario (`/v1/forecast`) | Ninguna | Igual que la fila anterior. |
| GeoNames (`https://secure.geonames.org`) | Localidad más cercana a la ubicación (`findNearbyPlaceNameJSON`) | `GEONAMES_USERNAME` (en la query string, por HTTPS) | **Cuenta gratuita** (decisión del responsable, 2026-12-07): 1 000 créditos por hora y 10 000 por día para toda la aplicación, a 3 créditos por identificación, sin garantía de disponibilidad (ADR 0002 y 0005). El backend se limita al 80 % de ese cupo. |

Con ambos proveedores en planes gratuitos, no hay cupo adicional que contratar ante un pico: el
cupo disponible es el de la tabla, compartido por todos los usuarios de la aplicación.

Tiempos máximos (backend): 1 s de conexión y 3 s de tope por llamada en búsqueda, clima y
pronóstico; 1,5 s de conexión y 2 s de tope por llamada en las dos llamadas en serie de
`nearest-city`. El frontend corta las llamadas al backend a los 5 s. Las URL de los proveedores se
configuran con `OPEN_METEO_GEOCODING_URL`, `OPEN_METEO_FORECAST_URL` y `GEONAMES_URL`.

## Despliegue

- **Plataforma**: **Kubernetes** (decisión del responsable, 2026-12-07). Por definir: proveedor o
  distribución del clúster, Ingress controller, gestión de secretos y registro de imágenes. No hay
  ADR de despliegue todavía (el ADR 0001 lo deja para uno propio) ni manifiestos en el
  repositorio; en él solo existe el entorno local con `compose.yaml`.
- **Topología prevista**: un Deployment por componente; solo el frontend recibe tráfico desde
  internet (a través del Ingress); el backend es un servicio interno del clúster, como en
  `compose.yaml`.
- **CI/CD**: GitHub Actions solo para el gate de seguridad (`.github/workflows/security.yml`, en
  cada PR, en cada push a `master` y a diario) y Dependabot (Maven, npm, Docker y Actions). No hay
  pipeline de build, publicación de imágenes ni despliegue.
- **IaC en el repositorio**: no hay. Contenedores: `backend/Dockerfile`, `frontend/Dockerfile`
  (multi-etapa, usuario no root, imágenes base fijadas por su índice y distribución de Maven verificada por
  su suma) y `compose.yaml` (solo publica el puerto 3000 del frontend; cada servicio con memoria, procesador y
  procesos acotados, sin capacidades, sin poder ganar privilegios, con el sistema de archivos en solo lectura
  y una comprobación de salud). Otro despliegue debe aplicar límites equivalentes, ajustados a su carga, con
  los mismos privilegios mínimos y la misma comprobación de salud.
- **Borde (TLS, WAF, límite de frecuencia)**: por definir; no está decidido si habrá CDN o WAF
  delante del Ingress del clúster. La geolocalización del navegador exige contexto seguro, así que
  el despliegue público necesita HTTPS.

## Entorno para pruebas dinámicas

Las pruebas dinámicas se ejecutan **solo en local** y **sin tráfico a Open-Meteo ni a GeoNames**.
No uses `make up` ni `docker compose up` a secas para probar: leen el `.env` de la raíz (con la
credencial real) y apuntan a los proveedores reales. El repositorio no incluye un simulador de los
proveedores para el backend; hay dos entornos complementarios:

### A. Pila completa con los proveedores inalcanzables (backend real)

Las URL de los proveedores apuntan a un puerto cerrado dentro del contenedor del backend y la
credencial es un valor ficticio; `--env-file /dev/null` evita que compose lea el `.env` de la raíz.

```bash
# Desde la raíz del repositorio
export OPEN_METEO_GEOCODING_URL=http://127.0.0.1:9
export OPEN_METEO_FORECAST_URL=http://127.0.0.1:9
export GEONAMES_URL=http://127.0.0.1:9
export GEONAMES_USERNAME=simulado
docker compose -p chiflete-dinamico --env-file /dev/null up --build -d --wait

# Comprobación: los proveedores fallan en el acto (502) y el log del backend dice PROVIDER_ERROR
curl -s -o /dev/null -w '%{http_code}\n' 'http://localhost:3000/api/cities?query=cordoba'   # 502
docker compose -p chiflete-dinamico logs backend | grep -c PROVIDER_ERROR

# Escáneres del skill contra los servicios de la red de Docker
.claude/skills/security-audit/scripts/scan.sh zap http://frontend:3000 chiflete-dinamico_default
.claude/skills/security-audit/scripts/scan.sh api contract/openapi.yaml http://backend:8080 chiflete-dinamico_default
```

Cubre la validación de entradas, los errores, las cabeceras y los endpoints de gestión del backend
real. Toda llamada que llegue a un proveedor termina en `502 PROVIDER_UNAVAILABLE`, así que **no
cubre** el procesamiento de respuestas correctas de los proveedores (eso lo cubren las pruebas del
backend con respuestas capturadas en `backend/src/test/resources/`).

El build de las imágenes descarga imágenes base y dependencias (Docker Hub, Maven Central, npm),
pero en ejecución no hay tráfico hacia los proveedores.

### B. Frontend real con el backend simulado de las E2E

`frontend/tests/e2e/mock-backend.mts` responde como el backend según el contrato, con datos fijos y
sin red (escucha solo en `127.0.0.1`). Sirve para probar la capa Next.js (página, Route Handlers,
cabeceras) con respuestas correctas. No valida entradas como el backend real: no lo uses para
fuzzing de la API.

```bash
cd frontend
npm ci
node tests/e2e/mock-backend.mts 4010 &
npm run build && cp -r .next/static .next/standalone/.next/
BACKEND_URL=http://127.0.0.1:4010 PORT=3100 HOSTNAME=127.0.0.1 node .next/standalone/server.js &

# Desde la raíz del repositorio (red "host" de Docker)
.claude/skills/security-audit/scripts/scan.sh zap http://127.0.0.1:3100
```

- **URL pública local**: A: `http://localhost:3000` (compose publica `3000:3000` en todas las
  interfaces del equipo; úsalo en un equipo de confianza). B: `http://127.0.0.1:3100`.
- **Servicios internos alcanzables desde la red de Docker**: A: `frontend:3000`, `backend:8080` (API) y `backend:8081`
  (acceso de operación: `/actuator/health` y `/actuator/metrics`). B: backend simulado en `127.0.0.1:4010` del
  anfitrión.
- **Red de Docker**: A: `chiflete-dinamico_default`. B: ninguna (procesos del anfitrión; el escáner
  usa `--network=host`).
- **Contrato de la API**: `contract/openapi.yaml` (backend `/api/v1/*`). Los Route Handlers
  `/api/*` del frontend lo reflejan con `limit` fijo en 5.
- **Cómo se desactivan o simulan los proveedores externos**: A: `OPEN_METEO_GEOCODING_URL`,
  `OPEN_METEO_FORECAST_URL` y `GEONAMES_URL` apuntan a `http://127.0.0.1:9` (puerto cerrado dentro
  del contenedor), `GEONAMES_USERNAME=simulado` y `--env-file /dev/null`. B: el frontend no llega
  al backend real; el backend simulado no hace llamadas salientes.
- **Cómo se detiene**: A: `docker compose -p chiflete-dinamico down`. B: detener los dos procesos
  de Node (`kill %1 %2` en la misma terminal).

## Alcance

- **Dentro**: el código del repositorio (frontend, backend y contrato), los Dockerfiles,
  `compose.yaml`, los workflows de GitHub Actions y la configuración de Dependabot, y el entorno
  local descrito arriba.
- **Fuera**: los servicios de Open-Meteo y GeoNames (solo se modela lo que la aplicación les envía
  y recibe), el clúster de Kubernetes y cualquier despliegue público o de preproducción (sin manifiestos en el
  repositorio), los ataques de
  denegación de servicio volumétricos reales y la ingeniería social. Nunca se prueban servicios de
  terceros ni el despliegue público (ver `SECURITY.md`).

## Supuestos

- El despliegue en Kubernetes pondrá delante del frontend un Ingress (y quizá una CDN o WAF, sin
  decidir) que termine TLS; el backend no tendrá entrada desde internet, como en `compose.yaml`.
- La comunicación frontend → backend viaja por la red del clúster (en local, HTTP en la red de
  Docker).
- `GEONAMES_USERNAME` se suministrará en el despliegue como Secret de Kubernetes (o desde un gestor
  de secretos externo), nunca en archivos versionados, manifiestos ni en la imagen.
- Los datos de los proveedores son confiables en contenido pero no en forma: se validan y se
  muestran como texto.
