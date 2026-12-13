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

## Reglas del proyecto

La [constitución](.specify/memory/constitution.md) prevalece sobre cualquier otra convención. Las funcionalidades se
desarrollan con Spec Kit y quedan en [`specs/`](specs/); ver también [`CLAUDE.md`](CLAUDE.md).
