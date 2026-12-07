# Validación manual: Pronóstico de los próximos días

**Feature**: [spec.md](../spec.md) | **Guía**: [quickstart.md](../quickstart.md) §2, §3 y §4

Resultados de las comprobaciones que no se pueden automatizar (T049 y T050). **Sin datos
personales** (Principio IV): ni nombres, ni correos, ni ubicaciones de los participantes.

## Recorrido manual con `make up` (quickstart §2, T049)

Pendiente. Requiere los proveedores reales (red) y una persona que recorra los pasos.

| # | Paso | Resultado | Fecha |
|---|------|-----------|-------|
| 1 | Córdoba: "Próximos días" con 7 filas | Pendiente | |
| 2 | Desplegar una fila: viento, UV, amanecer/atardecer con "hora local de la ciudad" | Pendiente | |
| 3 | Desplegar otra sin plegar la anterior | Pendiente | |
| 4 | Tokio por la tarde o noche de Argentina: "Hoy" es la fecha de Tokio | Pendiente | |
| 5 | Longyearbyen en diciembre: amanecer y atardecer "-", UV 0 "Bajo" | Pendiente | |
| 6 | "Actualizar": se recargan los dos y las filas vuelven plegadas | Pendiente | |
| 7 | "Usar mi ubicación" | Pendiente | |
| 8 | Denegar la ubicación con una ciudad en pantalla | Pendiente | |
| 9 | Teclado (Tab, Enter, Espacio) con foco visible | Pendiente | |
| 10 | Lector de pantalla: botón con el resumen y "contraído"/"expandido" | Pendiente | |
| 11 | Modo oscuro: la sección sigue el tema; las etiquetas UV conservan color y borde | Pendiente | |

Los errores de la quickstart §2 (Paraná, Resistencia, Formosa, Trelew) están cubiertos de forma
automática por `forecast-errors.spec.ts` y `forecast.spec.ts` contra el backend simulado.

## SC-001: tiempo hasta ver el pronóstico (quickstart §4, T050)

Pendiente. `make up`, DevTools en *Network → Fast 4G*, caché desactivada; desde el clic en el
resultado hasta que aparece la lista de 7 días. Ninguna medición debe pasar de 3 s.

| # | Ciudad | Tiempo (s) |
|---|--------|------------|
| 1 | | |
| 2 | | |
| 3 | | |
| 4 | | |
| 5 | | |
| 6 | | |
| 7 | | |
| 8 | | |
| 9 | | |
| 10 | | |

Resultado: Pendiente.

## SC-003: prueba con usuarios (quickstart §3, T050)

Pendiente. Al menos 10 personas, backend simulado (Córdoba), pronóstico plegado. Preguntas: qué
día tendrá la máxima más alta y si lloverá mañana. Éxito si al menos el 90 % responde bien las
dos en 10 s o menos.

| Participante | Máxima correcta | Lluvia correcta | Tiempo (s) |
|--------------|-----------------|-----------------|------------|
| P1 | | | |
| P2 | | | |
| P3 | | | |
| P4 | | | |
| P5 | | | |
| P6 | | | |
| P7 | | | |
| P8 | | | |
| P9 | | | |
| P10 | | | |

Resultado: Pendiente.
