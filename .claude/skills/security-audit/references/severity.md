# Severidad

Usa la escala cualitativa; si aporta, añade un vector CVSS 4.0 calculado con cuidado (no lo inventes).

| Severidad | Criterio | Ejemplos |
|---|---|---|
| Crítica | Explotable desde internet sin autenticación ni interacción, con impacto alto: ejecución de código, robo de secretos, toma de la infraestructura | RCE, secreto válido en el repositorio público, endpoint de administración expuesto |
| Alta | Explotable desde internet con esfuerzo bajo e impacto relevante sobre confidencialidad, integridad o disponibilidad del servicio entero | Agotar la cuota de un proveedor con un script, SSRF a la red interna, XSS almacenado, CVE alcanzable con exploit público |
| Media | Requiere precondiciones o tiene impacto acotado | XSS reflejado con CSP parcial, filtración de versión que facilita otros ataques, contenedor como root sin otra vulnerabilidad |
| Baja | Endurecimiento: defensa en profundidad sin vía de explotación conocida | Cabecera de seguridad faltante sin impacto directo, imagen base no mínima |
| Informativa | Buenas prácticas u observaciones | Recomendación de monitoreo |

Ajustes:
- Si la parte vulnerable de una dependencia no es alcanzable desde el código, baja al menos un nivel
  y dilo.
- Si el control depende de infraestructura no definida todavía, la severidad es la que tendría si
  se desplegara tal como está el repositorio, y se marca como requisito de despliegue.
- Un secreto que estuvo en el historial de git es crítico aunque se haya borrado después: hay que
  rotarlo.
