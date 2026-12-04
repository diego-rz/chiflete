# Quickstart: Interfaz visual que refleja el tiempo

**Feature**: 003-weather-visual-ui | **Plan**: [plan.md](./plan.md)

Guía para comprobar de extremo a extremo que la funcionalidad cumple el spec. Los detalles de
datos están en [data-model.md](./data-model.md) y las decisiones en [research.md](./research.md).

## Requisitos

- JDK 25, Node 24, Docker (para `make up`).
- `.env` en la raíz con `GEONAMES_USERNAME` (solo para probar "Usar mi ubicación" contra el
  servicio real).
- Primera vez en el frontend: `cd frontend && npm ci && npx playwright install chromium`.

## 1. Pruebas automáticas (sin red)

```bash
make generate   # contrato 1.2.0 → interfaces Spring y tipos TS
make test       # backend + frontend
```

Resultado esperado: todo en verde, incluidas:

| Prueba | Qué demuestra |
|--------|---------------|
| `WeatherConditionTest` | Cada código WMO de la tabla de R3 va a su categoría; desconocidos y `null` → vacío (FR-003, FR-004) |
| `CurrentWeatherTest` | `isDay` 1/0 → true/false; otros valores → vacío |
| `OpenMeteoWeatherProviderTest` | La consulta pide `weather_code,is_day` y lee las fixtures de día y de noche (FR-001) |
| `CurrentWeatherContractTest` | Respuestas con y sin `condition`/`isDay` cumplen el contrato (FR-002) |
| `weather-presentation.test.ts` | 16 + 2 presentaciones definidas y distintas; contraste ≥ 4,5:1 también atenuado y en ambos temas (SC-002, SC-003) |
| `WeatherScene.test.tsx` | Nombre, día/noche, `aria-label` del icono, ilustración oculta, variante neutral y atenuada |
| `no-literals.test.ts` | Ningún texto incrustado en los componentes nuevos (FR-026) |
| `condition.spec.ts` (E2E) | Día, noche, sin condición, desactualizado, cambio de ciudad sin restos, "Actualizar" con otra condición, nombres largos, animación y movimiento reducido, 320 px |
| `assets.spec.ts` (E2E) | La fuente se sirve desde el propio dominio y ninguna petición sale a terceros (FR-028) |
| `accessibility.spec.ts` (E2E) | Cero infracciones de axe A/AA en todos los estados y en ambos temas (SC-004) |
| E2E de 001 y 002 | Siguen pasando sin cambios de comportamiento (SC-007) |

## 2. Probar a mano

```bash
make up    # http://localhost:3000
```

En las herramientas de desarrollo del navegador, emular un móvil de 320 px de ancho.

| # | Paso | Resultado esperado |
|---|------|--------------------|
| 1 | Abrir la aplicación | Cielo neutral del tema del sistema, búsqueda y "Usar mi ubicación" visibles |
| 2 | Buscar "Córdoba" y elegir la de Argentina | Escena con icono, nombre de la condición, "De día"/"De noche" según la hora en Córdoba, fondo e ilustración animada; los 7 datos debajo |
| 3 | Buscar "Tokio" (o una ciudad con la hora opuesta) | Variante de noche si en Córdoba era de día, o al revés |
| 4 | Pulsar "Actualizar" | Se mantiene o cambia la condición según el proveedor, sin parpadeo de la ciudad anterior |
| 5 | Elegir otra ciudad mientras carga | Durante la carga se ve el cielo neutral; nunca la condición de la anterior |
| 6 | Activar "Reducir movimiento" en el sistema (o emularlo en DevTools: *Rendering → prefers-reduced-motion*) | Las ilustraciones quedan quietas; no hay fundidos |
| 7 | Cambiar el sistema a modo oscuro con la aplicación abierta | Búsqueda, lista y mensajes pasan al tema oscuro sin recargar; la escena del clima no cambia |
| 8 | Recorrer con teclado (Tab) | Foco visible sobre todos los fondos, en orden lógico |
| 9 | Con un lector de pantalla, leer la escena | Se anuncia el nombre de la condición y "De día"/"De noche"; la ilustración no se anuncia |
| 10 | Buscar sin resultados, denegar la ubicación, apagar el backend (`docker compose stop backend`) | Estados vacío, aviso y error distinguibles con icono y texto |
| 11 | Revisar a 320 px todos los estados anteriores | Sin scroll horizontal; botones de al menos 44 × 44 px |

Para ver condiciones concretas sin depender del tiempo real, usar el backend simulado de las
pruebas E2E:

```bash
cd frontend
node tests/e2e/mock-backend.mts 4010 &
BACKEND_URL=http://localhost:4010 npm run dev
```

y buscar las ciudades que el simulador asocia a cada condición (lista en
`tests/e2e/mock-backend.mts`).

## 3. Prueba con usuarios (SC-001)

No automatizable. Con al menos 10 personas y el backend simulado:

1. Mostrar durante 3 s una escena elegida al azar entre las 16 combinaciones (sin datos
   numéricos visibles en la captura o tapándolos).
2. Preguntar qué tiempo hace y si es de día o de noche.
3. Éxito si al menos el 90 % de las respuestas aciertan categoría y día/noche.

Registrar el resultado en `specs/003-weather-visual-ui/checklists/` (sin datos personales de
los participantes, Principio IV).

## 4. Presupuestos (SC-005, research R12)

```bash
cd frontend && npm run build
```

- Fuente: archivos en `.next/static/media/*.woff2` ≤ 64 KB en total.
- JS de la página principal: no más de 20 KB gzip por encima de `master` (comparar la salida
  de `next build`).
- Tiempo hasta ver el clima (SC-005): con `make up`, DevTools en *Network → Fast 4G* y la
  caché desactivada, elegir 10 ciudades distintas y medir desde el clic en el resultado hasta
  que la escena muestra la condición (panel *Performance* o cronómetro de *Network*). Ninguna
  medición debe pasar de 3 s.
