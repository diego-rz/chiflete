# ADR 0005: Uso acotado de los proveedores, respuestas guardadas y acceso de operación

- **Estado**: Propuesto (se acepta con la aprobación del plan de 005)
- **Fecha**: 2026-12-12
- **Funcionalidad**: [005 Endurecimiento del servicio](../../specs/005-security-hardening/spec.md)
- **Fuentes**: [plan.md](../../specs/005-security-hardening/plan.md) y
  [research.md](../../specs/005-security-hardening/research.md) (R1–R5, R11)
- **Relacionado**: cambia la decisión 5 del [ADR 0001](./0001-arquitectura-inicial.md) (caché; sigue sin
  haber persistencia), complementa el [ADR 0002](./0002-geocodificacion-inversa-geonames.md) (cupo de
  GeoNames) y el [ADR 0004](./0004-pronostico-diario.md) (pronóstico). La parte del frontend está en el
  [ADR 0006](./0006-guarda-de-peticiones-del-frontend.md)

## Contexto

Chiflete es público y anónimo y depende de cupos gratuitos que comparten todos sus usuarios: Open-Meteo,
600 llamadas por minuto, 5 000 por hora y 10 000 por día; GeoNames, 1 000 créditos por hora y 10 000 por
día, a 3 por identificación. El servicio debe garantizar que no los supera en ningún período (FR-001,
FR-002), reaccionar si un proveedor los da por agotados (FR-005) y decirlo con claridad (FR-009).

Varias personas consultan la misma ciudad en pocos minutos, y Open-Meteo actualiza el clima actual cada 15
minutos: repetir la llamada gasta cupo sin aportar datos. El usuario aceptó datos de hasta 5 minutos.

Además, la salud y las métricas deben servirse por un acceso distinto del de la API (FR-040).

## Decisión

1. **Topes propios al 80 % del cupo, con ventana deslizante exacta** en la capa de aplicación
   (`ProviderGate`), configurables. Una operación reserva de una vez el consumo de todos los proveedores
   que necesita, o no llama a ninguno. Un consumo cuenta desde la reserva y su período empieza cuando termina
   la llamada; toda reserva se cierra, también si la llamada falla. No se devuelve consumo.
2. **Pausa** de 60 segundos o 15 minutos cuando el proveedor informa cupo agotado. Termina sola.
3. **Respuesta propia**: `503 SERVICE_BUSY`, distinta de los fallos del proveedor. Orden: validar →
   respuesta guardada → topes → proveedor.
4. **Respuestas guardadas** del clima y del pronóstico por ciudad: en memoria, 5 minutos, 1 000 por tipo,
   descarte de la más antigua (`RecentResponses`). Se guardan los datos del proveedor, no el resultado,
   para recalcular la marca de desactualizado. El pronóstico deja de servirse al cambiar el día en la
   ciudad. Nunca se guardan búsquedas, ubicaciones ni fallos. `Cache-Control: no-store` hace que no haya
   otra copia.
5. **Acceso de operación** en un puerto propio, 8081 por defecto, con salud y métricas. No se publica.
6. **El límite por cliente queda fuera de la aplicación**: lo aplica el borde, que conoce el origen real.
   La aplicación no maneja direcciones IP. Es condición obligatoria antes de publicar, como recoge el
   README de la raíz.

## Diagramas C4

### Contenedores

```mermaid
C4Container
  title Chiflete — Contenedores con topes, respuestas guardadas y acceso de operación
  Person(user, "Usuario")
  Person(ops, "Operación")
  System_Ext(edge, "Borde del despliegue", "HTTPS y límite de frecuencia por cliente (condición previa)")
  System_Boundary(chiflete, "Chiflete") {
    Container(frontend, "Frontend", "Next.js 16", "Único accesible desde fuera. Puerto 3000")
    Container(backend, "Backend", "Java 25, Spring Boot 4.1", "API en el 8080; salud y métricas en el 8081. Estado solo en memoria")
  }
  System_Ext(openmeteo, "Open-Meteo", "Tope: 480/min, 4 000/h, 8 000/día")
  System_Ext(geonames, "GeoNames", "Tope: 800 créditos/h, 8 000/día")
  Rel(user, edge, "Usa", "HTTPS")
  Rel(edge, frontend, "Reenvía")
  Rel(frontend, backend, "contract/openapi.yaml", "HTTP/JSON, 8080")
  Rel(ops, backend, "Salud y métricas", "HTTP, 8081, red interna")
  Rel(backend, openmeteo, "Si hay cupo", "HTTPS/JSON")
  Rel(backend, geonames, "Si hay cupo", "HTTPS/JSON")
```

### Componentes del backend

```mermaid
C4Component
  title Backend — Componentes que intervienen en el uso de los proveedores
  Container_Boundary(backend, "Backend") {
    Component(web, "adapter.in.web", "Spring MVC", "Valida y acota la petición; traduce la saturación a 503")
    Component(service, "Casos de uso", "application.service", "Validar, respuesta guardada, topes, proveedor")
    Component(recent, "RecentResponses", "application.service", "Clima y pronóstico por ciudad, 5 min, 1 000 por tipo")
    Component(gate, "ProviderGate", "application.service", "Ventanas deslizantes y pausas")
    Component(out, "adapter.out.openmeteo y geonames", "RestClient", "Llaman y señalan cupo agotado")
    Component(metrics, "adapter.out.metrics", "Micrometer", "Implementa UsageMetrics")
  }
  Rel(web, service, "Puertos de entrada")
  Rel(service, recent, "1. Busca y guarda")
  Rel(service, gate, "2. Reserva y llama")
  Rel(gate, out, "3. Llama, salvo en pausa")
  Rel(service, metrics, "Cuenta rechazos y origen")
```

## Alternativas consideradas

- **Ventana fija o token bucket**: más simples, pero admiten superar el tope en algún período.
- **Bucket4j, Resilience4j, Spring Cache con Caffeine**: dependencias nuevas que no cubren la reserva
  conjunta de dos proveedores ni el descarte por antigüedad.
- **Redis u otro almacén compartido**: permitiría varias instancias, pero añade un contenedor y una
  dependencia de disponibilidad. Hoy hay una sola instancia.
- **Caché en Next.js o en el navegador**: duplica el plazo y queda fuera del control del backend.
- **Límite por cliente en la aplicación**: obliga a manejar IP, que además llegarían reescritas por el borde.
- **Salud y métricas en el puerto de la API con reglas de ruta**: no separa los accesos.

## Consecuencias

- El servicio no agota los cupos, y una ciudad muy consultada gasta como mucho una llamada por tipo cada 5
  minutos, salvo consultas simultáneas, que no se agrupan.
- "Actualizar" puede devolver los mismos datos durante 5 minutos, con su hora de observación.
- Con mucha demanda, parte de las peticiones se rechaza aunque el proveedor aún tenga margen.
- El tope es común a todos; el reparto entre clientes corresponde al borde, condición previa a publicar.
- Al reiniciar se pierden el consumo contado, las pausas y las respuestas guardadas.
- `nearest-city` puede contar de más una llamada a Open-Meteo.
- Un salto del reloj del sistema hacia delante libera consumo antes de tiempo.
- El entorno y las alertas que consultaban `/actuator` en el 8080 pasan al 8081.
- **Obligaría a revisarla**: más de una instancia de backend, un plan de pago o un cambio en los cupos.
