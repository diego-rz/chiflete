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
| `error-hourly-limit.json` | **derivado** de `error-daily-limit.json` (`status.value` 19) | 200 |
| `error-weekly-limit.json` | **derivado** de `error-daily-limit.json` (`status.value` 20) | 200 |

Añadidos el 2026-12-13 para la funcionalidad 005 (research R2). `error-hourly-limit.json` y
`error-weekly-limit.json` son **derivados**: no se obtuvieron llamando al proveedor ni agotando su
cupo, sino a partir del cuerpo de `error-daily-limit.json`. De él se cambiaron el código de
`status.value` (19, cupo por hora; 20, cupo por semana, según R2), el período que nombra `message` y la
cifra del cupo (en la de hora, 1 000, el cupo por hora de la especificación; en la semanal se omite,
porque el proveedor no publica la cifra), y se suprimieron las dos frases finales del mensaje. El texto de `message`
es ilustrativo: solo `status.value` es significativo para las pruebas. Llevan el nombre de cuenta `demo`
y ningún usuario real. Como en `error-daily-limit.json`, se simula la respuesta con HTTP 200, y cada
prueba puede elegir otro estado.
