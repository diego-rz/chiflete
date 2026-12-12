# Spring Boot

- **Actuator**: qué endpoints están expuestos (`management.endpoints.web.exposure.include`) y en qué
  puerto. `env`, `configprops`, `heapdump`, `threaddump`, `loggers`, `mappings` nunca deben ser
  alcanzables desde internet. Preferir `management.server.port` separado y no publicado.
- **Errores**: `server.error.include-stacktrace`, `include-message`, `include-binding-errors` en
  `never`; manejador global que no devuelve mensajes de excepción.
- **Validación**: parámetros con restricciones (Bean Validation o validación generada desde el
  contrato) y comportamiento ante tipos inválidos (¿400 o 500?).
- **Clientes HTTP salientes** (`RestClient`, `WebClient`, `RestTemplate`): URLs construidas con
  `UriBuilder` y variables codificadas, nunca concatenando entrada; tiempos máximos; sin seguir
  redirecciones hacia otros hosts; TLS verificado.
- **Jackson**: sin default typing polimórfico (`activateDefaultTyping`, `@JsonTypeInfo` con clases
  arbitrarias); límites de tamaño de entrada (`StreamReadConstraints`).
- **Servidor embebido**: límites de tamaño de cabeceras y cuerpo (`server.max-http-request-header-size`,
  `server.tomcat.max-swallow-size`, `max-http-form-post-size`), hilos y conexiones máximas.
- **Spring Security**: si no está, la protección depende de la red; verificarlo en el perfil.
- **Logs**: que ninguna URL saliente con credenciales en parámetros se registre (niveles DEBUG de
  clientes HTTP, `logging.level.org.springframework.web.client`).
- **Perfiles**: que no haya un perfil de desarrollo activable por variable de entorno en producción
  con configuración insegura.
