# ADR 0006: Guarda de peticiones y política de recursos del frontend

- **Estado**: Propuesto (se acepta con la aprobación del plan de 005)
- **Fecha**: 2026-12-12
- **Funcionalidad**: [005 Endurecimiento del servicio](../../specs/005-security-hardening/spec.md)
- **Fuentes**: [plan.md](../../specs/005-security-hardening/plan.md) y
  [research.md](../../specs/005-security-hardening/research.md) (R6, R7)
- **Relacionado**: [ADR 0001](./0001-arquitectura-inicial.md) (el navegador solo habla con Next.js) y
  [ADR 0005](./0005-uso-acotado-de-proveedores.md)

## Contexto

Todas las respuestas del frontend deben llevar las protecciones del navegador (FR-031 a FR-038) y toda ruta
o método no previsto debe responder 404 o 405 (FR-027). Next.js genera algunas respuestas sin pasar por los
Route Handlers ni por `headers()`: redirecciones de normalización, errores propios y rutas de página. La
página es estática y debe seguir siéndolo.

## Decisión

1. **Una guarda que actúa antes que Next.js**: `instrumentation.ts` (convención oficial) se suscribe al
   canal `http.server.request.start` de `node:diagnostics_channel`. La guarda pone las cabeceras, lleva los
   métodos no admitidos a uno que Next.js ya rechaza, envía a la ruta 404 los caminos mal codificados de la
   API y marca las consultas mal codificadas. Nunca lanza. No decide nada más: las reglas de cada operación siguen en su
   Route Handler.
2. **Cabeceras en una sola definición** (`security-headers.ts`), que también usa `headers()` de
   `next.config.ts` como respaldo.
3. **Política de recursos limitada al propio origen**, con una única relajación: scripts en línea, que
   Next.js escribe en la página estática con contenido distinto en cada build.
4. `/api/[[...path]]` da el 404 con el cuerpo del contrato, y cada ruta responde OPTIONS con su `Allow` real.

## Diagrama C4 (componentes del frontend)

```mermaid
C4Component
  title Frontend — Recorrido de una petición
  Person(browser, "Navegador")
  Container_Boundary(frontend, "Frontend (servidor Next.js)") {
    Component(guard, "Guarda", "instrumentation, diagnostics_channel", "Cabeceras, método, camino y codificación")
    Component(next, "Next.js", "standalone", "Página estática, recursos y enrutado")
    Component(routes, "Route Handlers /api/*", "TypeScript", "Tipo, tamaño y forma del contenido; 404 y 405 del contrato")
    Component(client, "backend-client", "fetch", "5 s y cancelación si el cliente se va")
  }
  Container_Ext(backend, "Backend")
  Rel(browser, guard, "HTTP")
  Rel(guard, next, "Petición normalizada, respuesta con cabeceras")
  Rel(next, routes, "/api/*")
  Rel(routes, client, "Petición válida")
  Rel(client, backend, "contract/openapi.yaml")
```

## Alternativas consideradas

- **Solo `headers()` y exportar métodos en cada ruta**: lo más simple; deja respuestas sin cubrir.
- **`proxy.ts` (antes middleware)**: probado; tampoco cubre todos los métodos y obliga a pasar por él todos
  los contenidos.
- **Servidor propio**: control total, a cambio de mantener una copia del arranque del modo standalone.
- **Rutas de API con Pages Router**: reescribe las rutas y pruebas de 001 a 004 por un solo requisito.
- **Política con nonce**: elimina la relajación, pero obliga a generar la página en cada petición.
- **Política con hashes o SRI**: sin soporte oficial para scripts en línea o todavía experimental.
- **Cabeceras en el borde**: la spec las pide a la aplicación, y en local no hay borde.

## Consecuencias

- Las respuestas son uniformes sin cambiar las rutas ni la página estática.
- La guarda depende de un canal que Node documenta como experimental, y el servidor arrancaría igual sin él.
  La comprobación de salud del contenedor pide una respuesta que solo da la guarda, y al renovar la imagen de
  Node o actualizar Next.js se repite la comprobación de `quickstart.md`. Las E2E no bastan: usan el Node del equipo, no el de la
  imagen. La página y la API conservarían las cabeceras de `headers()`.
- Un despliegue que no use `compose.yaml` debe aplicar la misma comprobación de salud.
- Un recurso nuevo de otro origen (fuentes, imágenes, analítica) exige cambiar la política a propósito.
- Un `style` escrito en el HTML del servidor incumple la política: los estilos iniciales van en clases.
- **Obligaría a revisarla**: que Next.js ofrezca un punto de entrada estable para todas las peticiones, o
  hashes para la página estática.
