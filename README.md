# Chiflete

Aplicación web pública y mobile-first que busca ciudades, o usa la ubicación del usuario, y muestra su
clima actual y el pronóstico de los próximos días. Los datos vienen de [Open-Meteo](https://open-meteo.com/)
y, para identificar la ciudad más cercana a una ubicación, de [GeoNames](https://www.geonames.org/). No guarda
nada: ni búsquedas, ni ubicaciones, ni direcciones IP.

## Componentes

| Componente | Qué hace | Documentación |
|------------|----------|---------------|
| Frontend (Next.js) | Pantalla y rutas `/api/*`; es lo único con lo que habla el navegador | [`frontend/README.md`](frontend/README.md) |
| Backend (Spring Boot) | API `/api/v1/*` en la red interna; consulta a los proveedores | [`backend/README.md`](backend/README.md) |
| Contrato | Fuente única de la API entre frontend y backend | [`contract/openapi.yaml`](contract/openapi.yaml) |
| Decisiones de arquitectura | ADR con diagramas C4 | [`docs/adr/`](docs/adr/) |

Los ADR:
[0001 arquitectura inicial](docs/adr/0001-arquitectura-inicial.md),
[0002 geocodificación inversa](docs/adr/0002-geocodificacion-inversa-geonames.md),
[0003 presentación de la condición](docs/adr/0003-presentacion-de-la-condicion.md),
[0004 pronóstico diario](docs/adr/0004-pronostico-diario.md),
[0005 uso acotado de proveedores](docs/adr/0005-uso-acotado-de-proveedores.md) y
[0006 guarda de peticiones del frontend](docs/adr/0006-guarda-de-peticiones-del-frontend.md).

Para reportar una vulnerabilidad, ver la [política de seguridad](SECURITY.md).

## Levantarlo

Requisitos: Docker con Compose. Solo se publica el frontend; el backend queda en la red interna.

```bash
make up          # docker compose up --build → http://localhost:3000
make down
```

La búsqueda de ciudades no necesita configuración. Para "clima en mi ubicación" hace falta una cuenta de
GeoNames: su nombre de usuario se escribe en un archivo `.env` en la raíz como `GEONAMES_USERNAME` (el archivo
está ignorado por git). Es la única credencial del proyecto y no debe versionarse. Sin ella, el resto funciona y esa
operación responde con un error de proveedor.

Para desarrollar sin Docker, ver "Construir y ejecutar" en el README de cada componente.

### Límites y salud de los contenedores (005, US7)

`compose.yaml` acota cada servicio con valores literales (no dependen del `.env`), según
[research R15](specs/005-security-hardening/research.md):

| Servicio | Memoria | Procesador | Procesos | Temporales |
|----------|---------|------------|----------|------------|
| `backend` | 768 MB | 1 | 256 | `/tmp` (tmpfs, 64 MB) |
| `frontend` | 512 MB | 1 | 128 | `/tmp` (tmpfs, 64 MB) |

Ambos corren sin capacidades (`cap_drop: [ALL]`), sin poder ganar privilegios (`no-new-privileges`) y con el sistema de
archivos en solo lectura: `/tmp` es lo único escribible. No se monta ningún volumen.

La salud se consulta dentro de cada contenedor, sin publicar nada y sin herramientas añadidas a las imágenes:

- **backend**: `GET /actuator/health` en el 8081 (el acceso de operación), con `bash` y `/dev/tcp`.
- **frontend**: pide `/api/%ZZ`, un camino con codificación no válida, y exige `404`. Con la versión fijada de Next.js,
  ese `404` solo lo responde la guarda de peticiones, así que el contenedor está `healthy` únicamente si el servidor atiende
  **y** la guarda actúa; si esta dejara de recibir las peticiones, pasa a `unhealthy`. El `frontend` espera a que el
  backend esté `healthy`.

`docker compose ps` muestra el estado. **En cualquier otro despliegue (orquestador, otro `compose`, plataforma gestionada)
hay que aplicar límites equivalentes, ajustados a su carga, con los mismos privilegios mínimos y esta misma comprobación
de salud**, en particular la del frontend: una que solo mirara el puerto daría por buena una guarda inactiva. Se verifica con el paso 7 de
[`quickstart.md`](specs/005-security-hardening/quickstart.md#7-entorno-local-us7), que necesita Docker y que ningún flujo
automático ejecuta; las pruebas de `LocalEnvironmentTest` comprueban que `compose.yaml` los declara.

## Probarlo

```bash
make test        # backend (JUnit) y frontend (tsc, Vitest y Playwright); no usa la red
make generate    # regenera los artefactos derivados del contrato
```

Requisitos: JDK 25 y Node.js 24. La primera vez, `npx playwright install chromium` en `frontend/`.

La construcción de las imágenes se verifica además con el paso 6 de
[`specs/005-security-hardening/quickstart.md`](specs/005-security-hardening/quickstart.md), que necesita Docker
y que ningún flujo automático ejecuta.

## Antes de publicar

Estas son condiciones de despliegue: la aplicación no las aplica por sí misma, porque no maneja direcciones IP
ni termina conexiones. Deben cumplirse todas antes de exponer el servicio en internet.

1. **Límite de frecuencia por cliente en el borde** del despliegue (proxy inverso, balanceador o CDN), que es
   quien conoce el origen real de cada petición. Debe ser **más estricto en la operación de ubicación**
   (`POST /api/nearest-city`), la más costosa para los proveedores.
2. **Solo el frontend accesible desde internet.** El backend y su acceso de operación (salud y métricas) no se
   publican.
3. **Red interna mínima**: solo las comunicaciones necesarias (del frontend al backend, y del backend a Open-Meteo
   y GeoNames).
4. **HTTPS en todo el acceso público**, con una política que haga que el navegador recuerde usarlo.
5. **Límites de tamaño y de tiempo de las peticiones en el borde**, además de los que aplica la aplicación.
6. **Credencial suministrada por un gestor de secretos** (`GEONAMES_USERNAME`), no escrita en archivos del repositorio
   ni de la imagen.
7. **Registros de acceso sin IP, texto buscado ni ubicación.** El borde y cualquier proxy deben configurarse para no
   registrarlos.
8. **Alertas** por saturación del servicio y por fallos de los proveedores (las métricas están en el acceso de
   operación del backend; ver su README).
9. **Límites equivalentes a los de `compose.yaml`, ajustados a la carga de cada despliegue, con los mismos privilegios
   mínimos y la misma comprobación de salud**, ligada a la guarda de peticiones (ver "Límites y salud de los
   contenedores"), si el despliegue no usa ese archivo. Los valores numéricos del archivo son los del entorno local.

## Depende de la plataforma del repositorio

Lo que el repositorio no puede garantizar con archivos versionados y se configura en la plataforma que lo aloja
(en GitHub: **Settings → Advanced Security**). Debe estar activado:

- **Alertas de dependencias** (Dependabot alerts).
- **Actualizaciones de seguridad** (Dependabot security updates): `.github/dependabot.yml` espera 7 días desde la
  publicación de cada versión (`cooldown`), y las que corrigen un aviso de seguridad no esperan, porque las abre esta
  opción aparte (FR-048).
- **Canal privado de reporte** (Private vulnerability reporting): es el destino de [`SECURITY.md`](SECURITY.md)
  (FR-049).

Pendiente tras integrar en la rama principal (no se puede comprobar antes): que Dependabot proponga los índices
nuevos de una etiqueta de imagen sin cambios. Las imágenes de los `Dockerfile` van como `etiqueta@sha256:<índice>`, y
hay que ver que, cuando se republique el índice de una etiqueta fija, aparezca la propuesta de actualización de
`backend/` y `frontend/` (FR-045).

## Reglas del proyecto

La [constitución](.specify/memory/constitution.md) prevalece sobre cualquier otra convención. Las funcionalidades se
desarrollan con Spec Kit y quedan en [`specs/`](specs/); ver también [`CLAUDE.md`](CLAUDE.md).
