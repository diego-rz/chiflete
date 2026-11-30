# Fixtures de GeoNames

Respuestas reales de `GET https://secure.geonames.org/findNearbyPlaceNameJSON` capturadas el
2026-11-22 con la cuenta del proyecto (research R2 de la funcionalidad 002). El `username` no
forma parte de ningún cuerpo de respuesta y nunca se guarda aquí.

| Archivo | Parámetros | Estado HTTP |
|---------|------------|-------------|
| `nearby-cordoba.json` | `lat=-31.42&lng=-64.18&maxRows=1&cities=cities1000&radius=300` | 200 |
| `nearby-empty.json` | `lat=-45&lng=-50&maxRows=1&cities=cities1000&radius=300` (mar abierto) | 200 |
| `error-radius.json` | `radius=1000` (`status.value` 24) | 200 |
| `error-invalid-user.json` | un usuario inexistente (`status.value` 10) | 401 |
| `error-daily-limit.json` | cuerpo observado con la cuenta `demo` agotada (`status.value` 18) | 200 |
