# Lista de verificación de aplicación (OWASP ASVS 5.0, nivel 2, condensada)

Condensado orientativo por capítulo. Cita el capítulo (p. ej. `ASVS V4`) en los hallazgos; cita el
número exacto de requisito solo si lo verificaste en el estándar. Omite los capítulos que no aplican
(por ejemplo, autenticación en una app sin cuentas) e indícalo en la respuesta.

## V1 Codificación y saneamiento
- Toda salida se codifica para su contexto (HTML, atributo, JS, URL, cabecera, log).
- Nada de concatenar entrada en consultas, comandos, URLs, rutas, plantillas ni expresiones: usar
  APIs parametrizadas (constructores de URI con codificación de parámetros, consultas preparadas).
- Sin deserialización insegura de datos no confiables; parsers XML sin entidades externas.

## V2 Validación y lógica de negocio
- Validación en el servidor de tipo, rango, longitud y formato de cada parámetro, con lista
  permitida; la validación del cliente no cuenta.
- Límites de tamaño de cuerpo, cantidad de elementos, profundidad y longitud de cadenas.
- Controles anti-automatización proporcionales al costo de cada operación (ver `abuse-and-cost.md`).

## V3 Seguridad del frontend web
- Content-Security-Policy restrictiva (sin `unsafe-inline` en scripts si es posible, `frame-ancestors`).
- `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `Referrer-Policy`,
  `Permissions-Policy` (geolocalización, cámara...) acorde a lo que la app usa.
- Cookies con `Secure`, `HttpOnly`, `SameSite` y prefijo `__Host-` cuando existan.
- Sin `dangerouslySetInnerHTML` / `innerHTML` con datos no confiables; enlaces externos con `rel="noopener"`.
- Recursos de terceros con integridad (SRI) o servidos localmente.

## V4 API y servicios web
- Métodos HTTP permitidos explícitos; `Content-Type` verificado; respuestas con `Content-Type` correcto.
- CORS: sin `*` con credenciales; orígenes en lista permitida o sin CORS si no hace falta.
- Endpoints internos (administración, métricas, documentación) no alcanzables desde internet.

## V5 Manejo de archivos
- Si hay subidas o descargas: tamaño, tipo, nombre y ruta controlados; sin path traversal.

## V6-V10 Autenticación, sesión, autorización, tokens, OAuth
- Solo si la app los tiene. Autorización en el servidor en cada petición; sin IDOR.

## V11 Criptografía
- Sin algoritmos propios ni obsoletos; aleatoriedad criptográfica cuando importa.

## V12 Comunicación segura
- TLS en todo tráfico externo, incluido el saliente hacia proveedores; verificación de certificados
  activa; HSTS en el borde.
- Tráfico interno entre servicios en red privada, o cifrado si cruza redes no confiables.

## V13 Configuración
- Secretos solo por configuración en tiempo de ejecución (variables de entorno o gestor de secretos),
  nunca en el repositorio, la imagen, el bundle del cliente ni los logs.
- Modo producción: sin depuración, sin páginas de error detalladas, sin banners de versión.
- Dependencias actualizadas y sin CVE alcanzables; imágenes base mínimas y actualizadas.

## V14 Protección de datos
- Minimización: no recolectar ni retener datos personales innecesarios (IP, ubicación, búsquedas).
- Datos sensibles fuera de URLs (que acaban en logs de proxies) cuando sea posible.
- Cabeceras de caché adecuadas para respuestas con datos del usuario.

## V15 Código y arquitectura seguros
- Componentes con mínimo privilegio; dependencias justificadas; SSRF: los destinos salientes son
  fijos o están en lista permitida y no los controla el usuario.
- Tiempos máximos en toda llamada saliente; manejo de concurrencia sin condiciones de carrera.

## V16 Registro de seguridad y manejo de errores
- Errores genéricos al cliente; detalle solo en logs internos y sin datos sensibles.
- Se registran eventos útiles para detectar abuso (picos de errores, rechazos por límite) sin
  registrar identificadores personales.
