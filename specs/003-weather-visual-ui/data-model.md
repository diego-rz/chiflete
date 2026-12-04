# Data Model: Interfaz visual que refleja el tiempo

**Feature**: 003-weather-visual-ui | **Date**: 2026-11-30 | **Plan**: [plan.md](./plan.md)

No hay persistencia (como en 001 y 002). Este documento describe los datos nuevos o ampliados y
cómo viajan del proveedor a la pantalla.

## Backend (dominio)

### WeatherCondition ➕

Enum del dominio con las 8 categorías de FR-003. Sin dependencias de Spring ni Jackson.

| Valor | Códigos WMO |
|-------|-------------|
| `CLEAR` | 0, 1 |
| `PARTLY_CLOUDY` | 2 |
| `CLOUDY` | 3 |
| `FOG` | 45, 48 |
| `DRIZZLE` | 51, 53, 55, 56, 57 |
| `RAIN` | 61, 63, 65, 66, 67, 80, 81, 82 |
| `SNOW` | 71, 73, 75, 77, 85, 86 |
| `THUNDERSTORM` | 95, 96, 99 |

- `static Optional<WeatherCondition> fromWmoCode(Integer code)`: `null` o un código fuera de la
  tabla → `Optional.empty()` (FR-004). Justificación del reparto en research R3.

### WeatherObservation ✏️

Se añaden dos campos, ambos anulables como el resto:

| Campo | Tipo | Origen | Notas |
|-------|------|--------|-------|
| `weatherCode` | `Integer` | `current.weather_code` | Código WMO crudo; la clasificación no es del adaptador |
| `isDay` | `Integer` | `current.is_day` | `1` = día, `0` = noche, tal como lo entrega el proveedor |

### CurrentWeather ✏️

| Campo nuevo | Tipo | Regla |
|-------------|------|-------|
| `condition` | `Optional<WeatherCondition>` | `WeatherCondition.fromWmoCode(observation.weatherCode())` |
| `isDay` | `Optional<Boolean>` | `1` → `true`, `0` → `false`, cualquier otro valor o `null` → vacío |

Los dos son independientes: puede haber `isDay` sin `condition` y al revés. El resto de
`CurrentWeather` (incluido `stale`) no cambia.

## Contrato (`contract/openapi.yaml` 1.1.0 → 1.2.0) ✏️

Ver [contracts/openapi.yaml](./contracts/openapi.yaml).

- Esquema nuevo `WeatherCondition` (enum de las 8 categorías, con el reparto WMO en la
  descripción).
- `CurrentWeather` gana dos propiedades **opcionales**: `condition` (`$ref WeatherCondition`) e
  `isDay` (`boolean`). Se omiten cuando no se conocen (Jackson `non_null`, como el resto).
- Cambio **compatible**: los clientes que no conocen los campos siguen funcionando; por eso es
  una versión menor.

Ejemplo:

```json
{
  "measurementSystem": "METRIC",
  "observedAt": "2026-11-30T21:15:00Z",
  "stale": false,
  "temperature": 18.5,
  "condition": "CLEAR",
  "isDay": false
}
```

## Frontend

### Tipos del contrato (generados, no se escriben a mano)

`components["schemas"]["WeatherCondition"]` y los campos opcionales `condition?` e `isDay?` de
`components["schemas"]["CurrentWeather"]`, generados en `src/lib/api-types.ts`.

### ConditionVariant ➕ (`src/lib/weather-presentation.ts`)

Clave de presentación derivada de la respuesta del clima:

```text
ConditionVariant = { kind: "condition", condition: WeatherCondition, daylight: "day" | "night" }
                 | { kind: "neutral" }
```

| Entrada | Variante |
|---------|----------|
| Pantalla inicial, cargando, error (FR-011, FR-012) | `neutral` |
| `condition` ausente (FR-008) | `neutral` |
| `condition` presente, `isDay: true` | `condition` + `day` |
| `condition` presente, `isDay: false` | `condition` + `night` |
| `condition` presente, `isDay` ausente (FR-009) | `condition` + `day` |

### ScenePalette ➕

Colores de una presentación (research R6):

| Campo | Significado |
|-------|-------------|
| `skyFrom`, `skyTo` | Paradas del degradado del cielo (arriba → horizonte) |
| `ground` | Color uniforme del "suelo" donde van los datos |
| `ink` | Color de todo el texto e iconos informativos de la escena |

- `palettes: Record<WeatherCondition, Record<"day" | "night", ScenePalette>>`: exhaustivo por
  tipos (SC-002).
- `neutralThemes: Record<"light" | "dark", ScenePalette>`: la escena neutral sigue el tema
  (FR-018); sus valores coinciden con las variables de `globals.css` (comprobado por prueba).
- `dim(palette): ScenePalette`: versión atenuada para `stale` (research R9). Desatura al 70 %
  hacia el gris de igual luminancia; `ink` no cambia.

### ConditionPresentation ➕

Lo que la escena necesita para una variante:

| Campo | Contenido |
|-------|-----------|
| `nameKey` | Clave del catálogo con el nombre visible: `condition.CLEAR` … `condition.THUNDERSTORM` |
| `daylightKey` | `daylight.day` ("De día") o `daylight.night` ("De noche"); ausente en neutral |
| `iconLabelKey` | Clave del texto alternativo del icono, p. ej. `conditionIcon.CLEAR.night` ("Luna en un cielo despejado") |
| `Icon`, `Illustration` | Componentes SVG de la variante (research R4) |
| `palette` | `ScenePalette` (o `dim(palette)` si `stale`) |

> **Nota de implementación**: no existe un objeto `ConditionPresentation` en el código. La paleta
> se aplica con `sceneVariables(variant, stale)` de `src/lib/weather-presentation.ts`, que
> devuelve las variables CSS de la escena (sin parámetro de tema: la escena neutral hereda las
> del tema). Las claves `nameKey`, `daylightKey` e `iconLabelKey` se derivan de la variante en
> `WeatherScene.tsx` y `ConditionIcon.tsx`, y los componentes SVG se eligen en
> `components/illustrations/`. Ver la desviación anotada en T027 de `tasks.md`.

En la variante neutral el nombre visible es `weather.missing` ("-") cuando hay datos de clima sin
condición (FR-008); en la pantalla inicial, cargando y con error no se muestra nombre de
condición.

### Estado de la página (`page.tsx`) — sin cambios de forma

`WeatherState` y `LocationState` de 001/002 no cambian. La escena deriva su variante de
`WeatherState`:

```text
idle    → neutral (sin escena de datos; solo cielo neutral)
loading → neutral + indicador de carga en el lugar de los datos
error   → neutral + "Error interno" + Actualizar
loaded  → variante según condition/isDay, atenuada si stale
```

Así, cambiar de ciudad pasa siempre por `loading → neutral`, y nunca se ve la condición de la
ciudad anterior (FR-011, criterio 4 de US1).

## Catálogo de mensajes (`es.json`) ✏️

Claves nuevas (todas en el catálogo, FR-026):

| Grupo | Claves | Ejemplo |
|-------|--------|---------|
| Nombre de condición | `condition.{CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, THUNDERSTORM}` | "Parcialmente nublado" |
| Día/noche | `daylight.day`, `daylight.night` | "De noche" |
| Texto alternativo del icono | `conditionIcon.{categoría}.{day,night}` (16) | "Sol en un cielo despejado" |
| Iconos de interfaz | `icon.search`, `icon.location`, `icon.warning`, `icon.error`, `icon.refresh` (solo si el icono va sin texto al lado) | — |

Los textos existentes no cambian de clave; si cambia su redacción se modifica solo el valor.
