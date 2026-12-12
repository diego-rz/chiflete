# OWASP API Security Top 10 (2023)

| ID | Riesgo | Qué buscar |
|---|---|---|
| API1 | Autorización a nivel de objeto rota | IDs en la ruta o el cuerpo que permiten acceder a objetos de otros |
| API2 | Autenticación rota | Endpoints sensibles sin autenticación, tokens débiles o sin expiración |
| API3 | Autorización a nivel de propiedad rota | Respuestas con más campos de los necesarios; asignación masiva |
| API4 | Consumo de recursos sin restricción | Sin límite de frecuencia, tamaño, paginación o tiempo; operaciones caras o con costo de terceros expuestas a anónimos |
| API5 | Autorización a nivel de función rota | Endpoints de administración o internos alcanzables |
| API6 | Acceso sin restricción a flujos de negocio sensibles | Flujos automatizables a escala sin control (scraping, consumo de cuota) |
| API7 | SSRF | El usuario influye en el destino, la ruta o los parámetros de una petición saliente |
| API8 | Configuración de seguridad incorrecta | Cabeceras, CORS, TLS, errores detallados, métodos innecesarios, versiones expuestas |
| API9 | Inventario inadecuado | Endpoints no documentados en el contrato, versiones antiguas activas, entornos de prueba expuestos |
| API10 | Consumo inseguro de APIs de terceros | Confiar en respuestas de terceros sin validar; sin tiempos máximos; seguir redirecciones; TLS sin verificar |

Para API9, compara las rutas que el código expone (controladores, route handlers, actuator, archivos
estáticos) con las del contrato: toda ruta no documentada es un hallazgo o debe justificarse.
