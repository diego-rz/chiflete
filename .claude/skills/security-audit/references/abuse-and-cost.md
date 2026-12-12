# Abuso, denegación de servicio y costos en apps públicas

Una app pública y anónima no tiene "usuarios maliciosos" que excluir: cualquiera puede usarla a
escala con un script. Revisa:

## Amplificación y cuotas de terceros
- ¿Cada petición anónima dispara llamadas a proveedores con credencial propia, cuota limitada o costo
  por uso? Si sí, un atacante puede agotar la cuota (denegación de servicio para todos) o generar costo.
- Controles esperables, del borde hacia adentro: límite de frecuencia por IP o red en el borde (CDN,
  WAF, balanceador, ingress) sin registrar la IP en la app; límite global de llamadas salientes por
  proveedor; caché de respuestas cuando el dato lo permite; disyuntor (circuit breaker) cuando el
  proveedor responde con error de cuota.
- ¿La credencial del proveedor está acotada (cuota propia, solo los servicios usados, rotable)?

## Recursos del propio servicio
- Tiempos máximos de conexión y lectura en toda llamada saliente, y menor que el tiempo máximo de
  quien llama.
- Límites de tamaño de cuerpo y cabeceras en el servidor (y en el proxy, si lo hay).
- Pools de conexiones e hilos acotados; qué pasa cuando se llenan (rechazo rápido vs. cola infinita).
- Límites de memoria y CPU de los contenedores y política de reinicio.
- Peticiones lentas (slowloris): ¿hay un proxy o borde que las corte?

## Superficie de costos en la nube
- Autoescalado sin máximo = factura sin máximo. Debe haber tope de instancias y alertas de
  presupuesto.
- Egreso de datos, logs y métricas también cuestan: un atacante puede inflar el volumen de logs.

## Cómo probarlo sin dañar
- Demuestra la ausencia del control con una ráfaga corta (p. ej. 30 peticiones) contra el entorno
  local con proveedores simulados. Nunca contra producción ni contra el proveedor real.
- Si el control vive en la infraestructura todavía no definida, regístralo como requisito de
  despliegue pendiente, no como verificado.
