# Next.js

Las versiones recientes cambian a menudo; antes de afirmar algo, contrástalo con la documentación
incluida en `node_modules/next/dist/docs/` si existe.

- **Cabeceras de seguridad**: `headers()` en `next.config.*`, middleware/proxy o el borde. CSP (con
  nonce si hay scripts en línea), HSTS, `X-Content-Type-Options`, `Referrer-Policy`,
  `Permissions-Policy`, `frame-ancestors`. Quitar `X-Powered-By` (`poweredByHeader: false`).
- **Route Handlers / API routes**: validación de la entrada antes de reenviarla; el destino del
  reenvío fijo (sin SSRF); límites de tamaño del cuerpo; métodos permitidos; respuestas de error
  sin detalles.
- **Middleware/proxy**: no usarlo como único control de autorización (hubo vulnerabilidades de
  omisión del middleware); comprobar la versión contra avisos de seguridad.
- **Server Actions**: si existen, son endpoints públicos; validar y limitar cada una.
- **Variables de entorno**: nada secreto con prefijo `NEXT_PUBLIC_`; revisar que el bundle del cliente
  (`.next/static`) no contenga secretos ni URLs internas.
- **Imágenes**: `images.remotePatterns` acotado; el optimizador de imágenes puede usarse para SSRF o
  consumo de recursos si acepta cualquier host.
- **Renderizado**: `dangerouslySetInnerHTML` con datos de terceros; datos de proveedores renderizados
  sin escapar en atributos `href`/`src` (esquemas `javascript:`).
- **Salida standalone**: el servidor escucha en `HOSTNAME`; detrás de un proxy, cuidado con confiar en
  `X-Forwarded-*`.
- **Caché**: respuestas con datos dependientes de la ubicación o de la entrada del usuario no deben
  quedar en cachés compartidas.
