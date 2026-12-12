# GitHub Actions y repositorio en GitHub

- Acciones de terceros fijadas por SHA de commit completo (con la versión en un comentario).
- `permissions:` mínimos a nivel de workflow (`contents: read`) y ampliados solo por job.
- Sin `pull_request_target` que haga checkout del código del PR; sin interpolar
  `${{ github.event.* }}` (títulos, ramas, cuerpos) directamente en `run:` (inyección de comandos):
  pasarlo por variables de entorno.
- Secretos solo en los jobs que los usan; nunca impresos; sin secretos en workflows de PRs de forks.
- En repositorios públicos los logs de Actions son públicos: no imprimir información sensible.
- `GITHUB_TOKEN` sin permisos de escritura por defecto (configuración del repositorio).
- Dependabot (o Renovate) para dependencias, imágenes y acciones.
- Configuración del repositorio que conviene verificar (no está en el código, pregúntalo o márcalo
  como pendiente): protección de la rama principal (revisión obligatoria, checks requeridos, sin
  push forzado), secret scanning y push protection, Dependabot alerts, reporte privado de
  vulnerabilidades, 2FA de los colaboradores.
