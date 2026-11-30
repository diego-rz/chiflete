# Quickstart: Clima en mi ubicación

**Feature**: [spec.md](./spec.md) | **Plan**: [plan.md](./plan.md) |
**Contrato**: [contracts/openapi.yaml](./contracts/openapi.yaml)

Guía para validar la funcionalidad de punta a punta. Requisitos previos, arranque y pruebas son
los de la [quickstart de 001](../001-city-current-weather/quickstart.md); aquí solo lo nuevo.

## 1. Cuenta de GeoNames

1. Crear una cuenta gratuita en <https://www.geonames.org/login> y confirmar el correo.
2. En la página de la cuenta, habilitar los servicios web gratuitos ("enable"); sin esto
   GeoNames responde con el error `10`.
3. Crear un `.env` en la raíz del repositorio (ignorado por git) con:

   ```bash
   GEONAMES_USERNAME=<tu usuario>
   ```

   Para `./mvnw spring-boot:run`, exportar la misma variable. No usar la cuenta `demo`.

Sin la variable, la aplicación arranca, la búsqueda y el clima de 001 funcionan y "Usar mi
ubicación" muestra "Error interno"; el backend registra una advertencia al arrancar.

## 2. Levantar y probar

```bash
make test        # backend y frontend, sin red ni cuenta: GeoNames y Open-Meteo simulados
make up          # http://localhost:3000
```

- La geolocalización del navegador solo funciona en contexto seguro: `http://localhost:3000` lo
  es; una IP de la red local por HTTP (p. ej. `http://192.168.1.10:3000` desde el móvil) **no**,
  y ahí el botón no aparece (FR-003).

## 3. Simular una ubicación

En Chrome/Edge: DevTools → menú ⋮ → *More tools* → *Sensors* → *Location*. Ubicaciones útiles:

| Caso | Latitud | Longitud | Resultado esperado |
|------|---------|----------|--------------------|
| Centro de Córdoba | -31.4167 | -64.1833 | "Córdoba, Provincia de Córdoba, Argentina", a menos de 1 km o 1 km |
| Mar abierto (Atlántico Sur) | -45.0 | -50.0 | Mensaje de "no se encontró ninguna ciudad": no hay localidades a menos de 300 km (FR-011b) |
| Mar, a ~130 km de la costa bonaerense | -38.0 | -55.8 | "Villa Gesell", a unos 132 km |
| *Location unavailable* (opción de Sensors) | — | — | Mensaje de ubicación no disponible (FR-013) |

## 4. Escenarios de validación manual (320 px)

Con DevTools en modo dispositivo a 320 × 640:

1. Abrir la aplicación: aparece "Usar mi ubicación" junto al cuadro de búsqueda y el navegador
   **no** pide permiso (FR-002, SC-006).
2. Pulsar el botón: el navegador pide permiso; mientras no se responde, no pasa nada más.
3. Conceder con la ubicación de Córdoba: se ve la indicación de carga y luego, sin lista
   intermedia, el clima de Córdoba con la distancia (US1, FR-011a).
4. Pulsar "Actualizar": cambia la hora de observación y la ciudad sigue siendo la misma; en
   *Network* no hay una nueva petición a `/api/nearest-city` (FR-010).
5. Buscar "rosario" y elegirlo: el clima cambia y la distancia desaparece.
6. Pulsar el botón y, durante la carga, escribir en el cuadro de búsqueda: el resultado de la
   ubicación no aparece (FR-006).
7. Bloquear el permiso del sitio (icono del candado → Ubicación → Bloquear) y pulsar el botón: se
   ve el mensaje de permiso denegado; escribir en el cuadro de búsqueda lo borra (FR-012, FR-017).
8. En ningún paso hay scroll horizontal y el botón mide al menos 44 × 44 px (FR-024).

## 5. Fallos de los proveedores

Apuntar el backend a una URL inaccesible de cada proveedor, o usar una credencial inválida:

```bash
GEONAMES_URL=http://127.0.0.1:9 ./mvnw spring-boot:run              # GeoNames caído
OPEN_METEO_GEOCODING_URL=http://127.0.0.1:9 ./mvnw spring-boot:run  # Open-Meteo caído
GEONAMES_USERNAME=usuario-inexistente ./mvnw spring-boot:run        # credencial inválida (error 10)
```

En los tres casos, "Usar mi ubicación" muestra "Error interno" sin datos de clima; al volver a
pulsar con el proveedor restablecido se ve el resultado normal (FR-014, FR-016). En el log, la
línea `NEAREST_CITY` del tercer caso lleva `providerStatus=10` y no incluye el usuario.

## 6. Privacidad y observabilidad

```bash
docker compose logs backend frontend | grep -i nearest
```

- Hay una línea por petición con `operation=NEAREST_CITY`, `outcome` y `durationMs`.
- **No** aparecen las coordenadas usadas (`-31.42`, `-64.18`, ni con más decimales), ni el id
  de la ciudad, ni la distancia, ni el valor de `GEONAMES_USERNAME` (FR-020, FR-021).
- En DevTools → *Application*, `localStorage`, `sessionStorage` y cookies del sitio están vacíos
  tras el recorrido (FR-019).
- En *Network*, la petición a `/api/nearest-city` es un `POST` y su URL no contiene coordenadas
  (research R4).

Métricas del endpoint (desde dentro de la red de compose):

```bash
docker compose exec frontend wget -qO- \
  'http://backend:8080/actuator/metrics/http.server.requests?tag=uri:/api/v1/nearest-city'
```

## 7. Contrato

- `contract/openapi.yaml` pasa a la versión 1.1.0 con `POST /api/v1/nearest-city`, los esquemas
  `UserLocation` y `NearestCity` y el código `NO_CITY_FOUND`. Se copia desde
  [contracts/openapi.yaml](./contracts/openapi.yaml) en la primera tarea de implementación y se
  regeneran los artefactos con `make generate`.
- `NearestCityContractTest` valida cada respuesta del endpoint contra el documento.
