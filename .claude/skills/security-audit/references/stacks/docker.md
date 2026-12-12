# Docker y Compose (basado en CIS Docker Benchmark)

## Dockerfile
- Imagen base mínima (distroless, `-alpine`, `-jre` en lugar de `-jdk`) y fijada por versión; mejor
  por digest (`@sha256:`) con actualización automática (Dependabot/Renovate).
- `USER` no root con UID numérico; archivos de la app sin permisos de escritura para ese usuario.
- Multi-stage: herramientas de build, código fuente y dependencias de desarrollo fuera de la imagen final.
- Sin secretos en `ARG`, `ENV`, capas ni contexto de build (`.dockerignore` que excluya `.env`, `.git`,
  credenciales). Para secretos de build, `RUN --mount=type=secret`.
- `HEALTHCHECK` definido (aquí o en el orquestador).
- Sin `ADD` de URLs remotas; sin `curl | sh`.

## Ejecución (compose, orquestador)
- Solo se publican los puertos necesarios; servicios internos sin `ports:`.
- `read_only: true` con `tmpfs` donde haga falta; `cap_drop: [ALL]`; `security_opt:
  [no-new-privileges:true]`; sin `privileged` ni montaje del socket de Docker.
- Límites de memoria, CPU y PIDs.
- Variables de entorno con secretos: que no se impriman en logs ni en `docker inspect` accesible a
  terceros; en la nube, preferir el gestor de secretos.
- Red: servicios internos en una red sin salida a internet si no la necesitan; el que llama a
  proveedores necesita salida, limitarla si la plataforma lo permite.

## Comandos útiles (solo lectura)
- `docker compose config` para ver la configuración efectiva (puede incluir valores del `.env`: no
  muestres esa salida, resume solo la estructura).
- `scan.sh image <imagen>` tras `docker compose build`.
