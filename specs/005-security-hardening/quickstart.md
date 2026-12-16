# Quickstart: Endurecimiento del servicio

Guía para comprobar la funcionalidad completa. Contrato: [contracts/openapi.yaml](./contracts/openapi.yaml).
Reglas y valores: [data-model.md](./data-model.md).

## Requisitos

JDK 25, Node 24 en el `PATH` (`node -v`; con otra versión hay pruebas que no arrancan), Docker con Compose y, para "Usar mi ubicación", `GEONAMES_USERNAME` en el `.env` de la
raíz.

## 1. Batería completa (sin red)

```bash
make test
python3 .claude/skills/sdd-workflow/scripts/sdd_trace.py --stage tests
```

**Esperado**: todo en verde y ningún FR sin prueba ni exención.

## 2. Saturación (US1)

Con topes mínimos no se provoca el límite real de ningún proveedor:

```bash
OPEN_METEO_LIMIT_PER_MINUTE=3 docker compose up --build -d
```

1. Buscar "cor" y elegir una ciudad: se usan 3 llamadas (búsqueda, clima y pronóstico).
2. Buscar "ros" antes de un minuto. **Esperado**: "El servicio está saturado. Inténtalo de nuevo más
   tarde." en el lugar de los resultados.
3. Pulsar "Actualizar" en la ciudad elegida. **Esperado**: los mismos datos, sin mensaje (US8).
4. Esperar un minuto y buscar de nuevo. **Esperado**: resultados normales.
5. `docker compose logs backend | grep SERVICE_BUSY`. **Esperado**: proveedor y motivo, sin el texto
   buscado.

Configuración no válida: `OPEN_METEO_LIMIT_PER_MINUTE=0 docker compose up backend`. **Esperado**: no
arranca y el registro nombra la propiedad.

## 3. Contenido y respuestas coherentes (US2, US3)

```bash
B=http://localhost:3000/api
head -c 2000 /dev/zero | curl -si -H 'content-type: application/json' --data-binary @- $B/nearest-city   # 413
curl -si -H 'content-type: text/plain' -d x $B/nearest-city                                              # 415
curl -si -H 'content-type: application/json' -d '[]' $B/nearest-city                                     # 400
curl -si "$B/current-weather?latitude=&longitude=1"                                                      # 400
curl -si "$B/cities?query=cor&offset=100"                                                                # 400
curl -si -X DELETE $B/cities                                                                             # 405
curl -si $B/otra                                                                                         # 404
curl -si -X OPTIONS $B/cities                                                                            # 204, Allow: GET, HEAD, OPTIONS
docker compose logs | grep -cE '"(log\.)?level":"ERROR"'                                               # 0
```

**Esperado**: el estado indicado, `{"code":"INVALID_REQUEST"}` y `Cache-Control: no-store`.

## 4. Protecciones del navegador (US4)

`curl -sI http://localhost:3000/`: las 5 cabeceras de [research.md](./research.md) R7, sin `X-Powered-By`
ni `Server`. Después, recorrer búsqueda, ubicación, clima y pronóstico en tema claro y oscuro con la
consola abierta. **Esperado**: ningún aviso de política.

## 5. Acceso de operación (US5)

```bash
get() { docker compose exec backend bash -c "exec 3<>/dev/tcp/127.0.0.1/$1 && printf 'GET $2 HTTP/1.0\r\n\r\n' >&3 && cat <&3"; }
get 8080 /actuator/health    # 404
get 8081 /actuator/health    # 200, UP
get 8081 /actuator/metrics/chiflete.requests.busy
docker compose ps            # solo publica 3000
```

## 6. Construcción (US6)

```bash
docker compose run --rm --no-deps --entrypoint sh frontend -c 'for c in npm npx corepack yarn pnpm; do command -v $c && exit 1; done; node -v'
docker compose run --rm --no-deps --entrypoint bash backend -c 'for c in javac mvn npm; do command -v $c && exit 1; done; java -version'
```

**Esperado**: ninguno aparece y ambos terminan con 0.

Guarda de peticiones en la imagen, **obligatorio al construirla y cada vez que se renueve el índice de Node o se actualice
Next.js**:

```bash
docker compose up --build -d
docker compose exec -T frontend node - <<'JS'
const http = require("node:http");
const cases = [["PROPFIND", "/api/cities", 405], ["OPTIONS", "/api/cities", 204], ["OPTIONS", "/", 405],
  ["GET", "/api/%ZZ", 404], ["GET", "/api/cities?query=%ZZ", 400], ["GET", "/otra/", 308]];
const check = ([method, path, want]) => new Promise((done) => {
  http.request({ host: "127.0.0.1", port: 3000, method, path }, (res) => {
    res.resume();
    const ok = res.statusCode === want && Boolean(res.headers["content-security-policy"]);
    if (!ok) process.exitCode = 1;
    console.log(ok ? "ok" : "FALLA", method, path, res.statusCode);
    done();
  }).end();
});
(async () => { for (const c of cases) await check(c); })();
JS
```

**Esperado**: todo `ok` y salida 0.

Suma de comprobación: en una copia temporal de `backend/`, cambiar un dígito de `distributionSha256Sum` y
ejecutar `MAVEN_USER_HOME=$(mktemp -d) ./mvnw -v`. **Esperado**: se detiene con un error de validación.

## 7. Entorno local (US7)

```bash
docker compose ps                                          # los dos, healthy; en el frontend indica además que la guarda actúa
docker inspect $(docker compose ps -q) --format \
 '{{.Name}} {{.HostConfig.Memory}} {{.HostConfig.NanoCpus}} {{.HostConfig.PidsLimit}} {{.HostConfig.ReadonlyRootfs}} {{.HostConfig.CapDrop}} {{.HostConfig.SecurityOpt}}'
docker compose down
```

**Esperado**: ningún límite en 0, solo lectura `true`, `[ALL]` y `no-new-privileges`. Repetir con el entorno
en marcha el recorrido del paso 4 y comprobar que no hay errores de escritura en los registros.
