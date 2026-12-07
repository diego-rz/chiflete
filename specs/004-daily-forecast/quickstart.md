# Quickstart: Pronóstico de los próximos días

**Feature**: 004-daily-forecast | **Plan**: [plan.md](./plan.md)

Guía para comprobar de extremo a extremo que la funcionalidad cumple el spec. Los datos están en
[data-model.md](./data-model.md), el contrato en [contracts/openapi.yaml](./contracts/openapi.yaml)
y las decisiones en [research.md](./research.md).

## Requisitos

- JDK 25, Node 24, Docker (para `make up`).
- `.env` en la raíz con `GEONAMES_USERNAME` (solo para probar "Usar mi ubicación" contra el
  servicio real).
- Primera vez en el frontend: `cd frontend && npm ci && npx playwright install chromium`.

## 1. Pruebas automáticas (sin red)

```bash
make generate   # contrato 1.3.0 → interfaces Spring y tipos TS
make test       # backend + frontend
```

Resultado esperado: todo en verde, incluidas:

| Prueba | Qué demuestra |
|--------|---------------|
| `ForecastDayTest`, `DailyForecastTest` | Clasificación de la condición, UV redondeado (2,49 → 2; 2,5 → 3), `00:00` → sin amanecer/atardecer, 0 no es ausente, máximo 7 días (FR-002a, FR-005, FR-015) |
| `OpenMeteoDailyForecastProviderTest` | La consulta pide `daily=…&timezone=auto&forecast_days=7`; lee Córdoba, Tokio (fecha adelantada), noche polar y sol de medianoche (R1 a R3) |
| `GetDailyForecastServiceTest` | Coordenadas fuera de rango, sin días → fallo; línea de log `DAILY_FORECAST` con resultado, coordenadas de la ciudad y duración (FR-020, FR-034) |
| `DailyForecastContractTest` | Respuestas completas, parciales, `400`, `502` (incluido "sin días") y `504` cumplen el contrato (FR-004) |
| `ProviderFailuresTest` | Los fallos de la consulta diaria se traducen a las excepciones de puerto |
| `MetricsTest`, `ForecastPrivacyTest` | Temporizador propio de `/api/v1/daily-forecast`; sin coordenadas en etiquetas; sin ubicación del usuario en logs, métricas ni errores (FR-032, FR-035, SC-011) |
| `HexagonalArchitectureTest` | El dominio y la aplicación nuevos no dependen de Spring ni de Jackson |
| `daily-forecast-route.test.ts` | El proxy reenvía al backend y traduce sus fallos a `502`/`504` |
| `weather-presentation.test.ts` | Niveles UV en los límites; matiz a ±10° de la OMS, texto ≥ 4,5:1 y borde ≥ 3:1 en ambos temas (FR-012b, SC-009) |
| `format.test.ts` | "Hoy", "Mié 9"/"Miércoles 9" sin depender de la zona del dispositivo (FR-013) |
| `DailyForecast.test.tsx`, `ForecastDayRow.test.tsx`, `UvBadge.test.tsx` | Estados, filas plegadas y desplegadas, `aria-expanded`, "-" en ausentes, icono neutro sin condición, error con "Reintentar" |
| `ConditionIcon.test.tsx` | `NoConditionIcon`: trazo de 003, `aria-label` del catálogo, ningún dibujo de tiempo (FR-014) |
| `page.test.tsx` | Carga en paralelo y se muestran por separado aunque uno se demore, "Actualizar" pide los dos, "Reintentar" solo el pronóstico, la ubicación nunca se envía al pronóstico, desaparece con la ficha |
| `no-literals.test.ts` | Ningún texto incrustado en los componentes nuevos (FR-030) |
| `forecast.spec.ts` (E2E) | US1 y US2 de extremo a extremo, ciudad en otra zona horaria, 320 px |
| `forecast-errors.spec.ts` (E2E) | US3: fallo del pronóstico, reintento, fallo del clima con pronóstico, ambos, timeout |
| `accessibility.spec.ts` (E2E) | Sin infracciones A/AA de axe en los estados del pronóstico, en tema claro y oscuro (SC-006) |
| E2E de 001, 002 y 003 | Siguen pasando sin cambiar lo que afirman (SC-008) |

## 2. Probar a mano

```bash
make up    # http://localhost:3000
```

Emular un móvil de 320 px en las herramientas de desarrollo del navegador.

| # | Paso | Resultado esperado |
|---|------|--------------------|
| 1 | Buscar "Córdoba" y elegir la de Argentina | Debajo de la escena, "Próximos días" con 7 filas: "Hoy" y los 6 siguientes, cada una con icono, máxima, mínima y probabilidad |
| 2 | Tocar la fila de un día | Se despliegan viento (km/h y punto cardinal), UV con su etiqueta de color y nivel, amanecer y atardecer con "hora local de la ciudad" |
| 3 | Tocar otra fila | Se despliega sin plegar la anterior |
| 4 | Buscar "Tokio" por la tarde o noche de Argentina | "Hoy" es la fecha de Tokio; amanecer ~06:30 (no convertido a la hora del dispositivo) |
| 5 | Buscar "Longyearbyen" en diciembre | Amanecer y atardecer "-"; UV 0 "Bajo" |
| 6 | Pulsar "Actualizar" | Se recargan el clima y el pronóstico; las filas vuelven plegadas |
| 7 | Pulsar "Usar mi ubicación" | Pronóstico de la ciudad identificada, con la misma presentación |
| 8 | Con una ciudad en pantalla, denegar la ubicación | Desaparecen la ficha y el pronóstico; solo queda el aviso |
| 9 | Recorrer con teclado (Tab, Enter, Espacio) | Las filas se despliegan y se pliegan con foco visible |
| 10 | Con un lector de pantalla | Cada fila se anuncia como botón con día, condición, máxima, mínima y probabilidad, y "contraído"/"expandido" |
| 11 | Cambiar a modo oscuro | La sección sigue el tema; las etiquetas UV conservan su color y su borde se ve |

Para los errores, usar el backend simulado de las E2E, que tiene ciudades con el pronóstico
caído ("Paraná"), con el clima caído ("Resistencia") y con los dos ("Formosa"):

```bash
cd frontend
node tests/e2e/mock-backend.mts 4010 &
BACKEND_URL=http://localhost:4010 npm run dev
```

Resultado esperado: en Paraná se ve el clima actual completo y "No se pudo cargar el pronóstico"
con "Reintentar"; en Resistencia, "Error interno" en la ficha y el pronóstico debajo; en Formosa,
los dos mensajes. En "Trelew", un día sin condición muestra el icono neutro y "-".

## 3. Prueba con usuarios (SC-003)

No automatizable. Con al menos 10 personas y el backend simulado (Córdoba):

1. Mostrar la pantalla con el pronóstico plegado.
2. Preguntar qué día de la semana mostrada tendrá la máxima más alta y si lloverá mañana.
3. Éxito si al menos el 90 % responde bien las dos preguntas en 10 s o menos.

Registrar el resultado en `specs/004-daily-forecast/checklists/` sin datos personales
(Principio IV).

## 4. Tiempo hasta ver el pronóstico (SC-001)

Con `make up`, DevTools en *Network → Fast 4G* y la caché desactivada, elegir 10 ciudades
distintas y medir desde el clic en el resultado hasta que aparece la lista de 7 días. Ninguna
medición debe pasar de 3 s.
