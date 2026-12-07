# Modelo de amenazas con STRIDE

## Procedimiento

1. **Inventario**: componentes (procesos, contenedores, funciones), almacenes de datos, actores
   externos (usuarios anónimos, proveedores de terceros, CI, operadores) y flujos de datos entre ellos.
2. **Fronteras de confianza**: marca dónde un dato cruza de un nivel de confianza a otro (internet →
   borde, borde → red interna, servicio → proveedor externo, CI → registro de imágenes → nube).
3. **Activos**: qué vale la pena proteger (credenciales, cuotas pagas o limitadas, disponibilidad,
   datos personales, integridad de lo que se muestra al usuario, la cadena de suministro).
4. **STRIDE por flujo que cruza una frontera**:

| Letra | Amenaza | Propiedad | Preguntas típicas |
|---|---|---|---|
| S | Suplantación | Autenticación | ¿Quién puede hacerse pasar por un cliente, un servicio interno o un proveedor? ¿Se verifica TLS hacia fuera? |
| T | Manipulación | Integridad | ¿Se puede alterar la petición, la respuesta, la caché, la imagen o la dependencia? |
| R | Repudio | Trazabilidad | ¿Queda registro suficiente para investigar un abuso sin registrar datos personales? |
| I | Divulgación | Confidencialidad | ¿Se filtran secretos, trazas, rutas internas, datos de usuario o versiones? |
| D | Denegación de servicio | Disponibilidad | ¿Un anónimo puede agotar CPU, memoria, conexiones, hilos o la cuota de un proveedor? |
| E | Elevación de privilegios | Autorización | ¿Se puede llegar a endpoints internos (actuator, administración) o salir del contenedor? |

5. **Para cada amenaza**: escenario concreto, probabilidad (alta/media/baja según quién puede hacerlo y
   con qué esfuerzo), impacto, controles existentes con evidencia (archivo:línea) y estado
   (`mitigada`, `parcial`, `sin mitigar`, `a verificar`, `fuera de alcance`).
6. **Superficie de ataque**: lista de puntos de entrada expuestos a internet (rutas, métodos,
   parámetros, cabeceras relevantes) y de salidas hacia terceros. Es la entrada principal de los
   demás auditores.

## Fuentes en el repositorio

`CLAUDE.md`, constitución, ADR y diagramas (C4), contratos (OpenAPI, GraphQL, proto), Dockerfiles,
compose, manifiestos de despliegue e IaC, workflows de CI, configuración de los servidores y
README de cada componente. Lo que no esté en el repositorio (por ejemplo, la infraestructura de la
nube todavía no definida) se registra como **supuesto** o **pendiente**, nunca se inventa.
