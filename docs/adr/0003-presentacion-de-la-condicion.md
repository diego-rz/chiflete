# ADR 0003: Presentación visual de la condición meteorológica

- **Estado**: Aceptado
- **Fecha**: 2026-11-30
- **Funcionalidad**: [003 Interfaz visual que refleja el tiempo](../../specs/003-weather-visual-ui/spec.md)
- **Fuentes**: [plan.md](../../specs/003-weather-visual-ui/plan.md) y
  [research.md](../../specs/003-weather-visual-ui/research.md) (R1–R14)
- **Relacionado**: [ADR 0001](./0001-arquitectura-inicial.md) (arquitectura inicial)

## Contexto

La funcionalidad 003 rediseña la interfaz para que el usuario entienda el tiempo de un vistazo:
cada observación se muestra con un icono, un nombre, un fondo y una ilustración propios de su
condición meteorológica, con variante de día y de noche (FR-005).

- Hasta ahora el sistema no informaba la condición ni si era de día o de noche. Ambos datos deben
  venir del mismo proveedor y de la misma consulta que el resto del clima actual (FR-001).
- Toda condición del proveedor se clasifica en exactamente una de 8 categorías, y una condición
  no reconocida cuenta como no informada (FR-003, FR-004).
- Iconos, ilustraciones y tipografías tienen que ser propios o de licencia libre registrada en el
  repositorio (FR-027). Además, ningún recurso visual se carga desde terceros en el navegador del
  usuario, para no exponer su IP (FR-028, Principio IV).
- El contraste debe cumplir WCAG 2.2 AA sobre todos los fondos posibles (FR-022), y las
  animaciones deben desactivarse con `prefers-reduced-motion` (FR-023).
- Las pruebas no usan la red (Principio II), y eso incluye el build que ejecutan las E2E.

## Decisión

1. **Datos**: `OpenMeteoWeatherProvider` añade `weather_code` e `is_day` al parámetro `current`
   de la consulta `/v1/forecast` que ya hacía. No hay llamadas, proveedores ni credenciales
   nuevas.
2. **Clasificación en el dominio**: el adaptador entrega el código WMO crudo y el enum de
   dominio `WeatherCondition.fromWmoCode` lo clasifica en `CLEAR`, `PARTLY_CLOUDY`, `CLOUDY`,
   `FOG`, `DRIZZLE`, `RAIN`, `SNOW` o `THUNDERSTORM` (reparto en research R3). Un código
   desconocido o ausente queda vacío.
3. **Contrato 1.2.0**: `CurrentWeather` gana dos campos opcionales, `condition` (enum
   `WeatherCondition`) e `isDay` (boolean), que se omiten cuando no se conocen. Es un cambio
   compatible.
4. **Paleta como fuente única**: `frontend/src/lib/weather-presentation.ts` define los colores de
   las 16 escenas (8 categorías × día/noche), las 2 neutrales (tema claro y oscuro) y su versión
   atenuada para datos desactualizados. La escena los aplica como variables CSS, y una prueba
   unitaria verifica el contraste de todos ellos.
5. **Recursos visuales propios**: iconos e ilustraciones son componentes SVG escritos en el
   proyecto. Se animan con `@keyframes` de CSS bajo la variante `motion-safe:`, y una regla
   global anula toda animación y transición con `prefers-reduced-motion: reduce`.
6. **Tipografía local**: Bricolage Grotesque (SIL OFL 1.1), con los archivos `woff2` versionados
   en `frontend/src/app/fonts/` y cargados con `next/font/local`.

## Diagramas C4

Los diagramas de contexto y de contenedores del [ADR 0001](./0001-arquitectura-inicial.md) y
del [ADR 0002](./0002-geocodificacion-inversa-geonames.md) no cambian: no hay sistemas externos,
contenedores ni llamadas nuevas.

### Componentes del frontend

```mermaid
C4Component
  title Frontend — Componentes de la presentación (003)
  Container_Boundary(frontend, "Frontend (Next.js)") {
    Component(page, "page.tsx", "React, cliente", "Estado de búsqueda, ubicación y clima (sin cambios de 001/002)")
    Component(scene, "WeatherScene", "React", "Cielo, horizonte y suelo; aplica la paleta como variables CSS; neutral al cargar, con error o sin condición")
    Component(presentation, "weather-presentation.ts", "TypeScript", "Variante (condición + día/noche o neutral), paletas, dim() para datos desactualizados")
    Component(icon, "ConditionIcon", "SVG en JSX", "16 iconos con aria-label del catálogo")
    Component(illustrations, "illustrations/*", "SVG en JSX + CSS", "Una escena por categoría y variante, animada con motion-safe")
    Component(card, "CurrentWeatherCard", "React", "Los siete datos de 001 sobre el suelo de la escena")
    Component(route, "Route Handlers /api/*", "Next.js", "Reenvían al backend (sin cambios)")
  }
  Container(backend, "Backend", "Spring Boot", "GET /api/v1/current-weather con condition e isDay")
  Rel(page, scene, "Pasa el estado del clima")
  Rel(scene, presentation, "Resuelve variante y paleta")
  Rel(scene, icon, "Monta")
  Rel(scene, illustrations, "Monta")
  Rel(scene, card, "Contiene")
  Rel(page, route, "fetch /api/current-weather")
  Rel(route, backend, "HTTP/JSON")
```

### Componentes del backend afectados

```mermaid
C4Component
  title Backend — Condición meteorológica (003)
  Container_Boundary(backend, "Backend") {
    Component(web, "adapter.in.web", "Spring MVC", "Mapea condition e isDay al modelo generado; los omite si están vacíos")
    Component(domain, "domain", "Java", "WeatherCondition.fromWmoCode; CurrentWeather.from clasifica y mapea is_day")
    Component(om, "adapter.out.openmeteo", "RestClient", "Pide weather_code e is_day en la misma consulta /v1/forecast")
  }
  System_Ext(openmeteo, "Open-Meteo", "Forecast API")
  Rel(web, domain, "Lee CurrentWeather")
  Rel(om, domain, "Entrega WeatherObservation con el código WMO crudo")
  Rel(om, openmeteo, "HTTPS/JSON, una sola llamada")
```

## Alternativas consideradas

| Alternativa | Por qué se descartó |
|-------------|---------------------|
| Exponer el código WMO crudo en el contrato | Ata el frontend al vocabulario del proveedor, repite la regla de códigos desconocidos y no permite presentaciones exhaustivas por tipos |
| Clasificar en el adaptador de Open-Meteo | La categoría es un concepto del dominio (FR-003), no del proveedor |
| Calcular día/noche en el navegador | Usaría la hora del dispositivo, no la de la ciudad mostrada |
| Meteocons o Weather Icons | Licencias válidas, pero sin ilustraciones de escena ni el mismo trazo que los iconos de interfaz |
| Lottie | Dependencia de ejecución de ~60 KB; animaciones difíciles de detener con `prefers-reduced-motion` |
| Imágenes rasterizadas | Más peso y peticiones; no heredan los colores de la paleta |
| Motion (Framer Motion) | Dependencia sin una necesidad que CSS no cubra |
| `next/font/google` | Descarga la fuente al compilar: el build de las pruebas E2E dejaría de funcionar sin red |
| Paquete `@fontsource-variable/*` como dependencia | Añade un paquete para usar dos archivos |
| Colores solo en CSS | No se pueden recorrer en una prueba sin navegador, y axe no evalúa el contraste sobre degradados |

## Consecuencias

- **Privacidad**: el navegador no pide nada a terceros; fuente, iconos e ilustraciones se sirven
  desde el propio dominio. No se recoge ningún dato nuevo del usuario: las preferencias de tema
  y de movimiento se leen con CSS y no se guardan.
- **Pruebas**: el build no necesita red. El contraste se verifica sobre los valores fuente de la
  paleta, y la accesibilidad general con axe (`@axe-core/playwright`, solo como dependencia de
  pruebas) en todos los estados y en ambos temas.
- **Contrato**: la versión 1.2.0 es compatible; un cliente que ignore `condition` e `isDay` sigue
  funcionando.
- **Mantenimiento**: añadir una categoría exige tocar el enum del contrato, el dominio, la paleta
  y los SVG. Los tipos generados hacen que `tsc` falle si falta alguna presentación.
- **Peso**: la fuente suma unos 60 KB y los SVG van en el JavaScript de la página (presupuestos
  en research R12).
