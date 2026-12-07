# Política de seguridad

## Cómo reportar una vulnerabilidad

No abras un issue público. Usa el reporte privado de GitHub: pestaña **Security** del repositorio →
**Report a vulnerability**.

Incluye, si puedes, el commit afectado, los pasos para reproducirlo y el impacto que esperas.
Responderemos en cuanto podamos, te mantendremos al tanto de la corrección y te daremos crédito si
lo deseas.

## Alcance

- **Dentro**: el código de este repositorio (frontend y backend) y su despliegue público.
- **Fuera**: los servicios de terceros que usa la aplicación (Open-Meteo y GeoNames; repórtalos a
  sus responsables), los ataques de denegación de servicio volumétricos y la ingeniería social.

## Pruebas

No ejecutes pruebas de carga ni escáneres automatizados contra el despliegue público. Para probar,
levanta el proyecto en local siguiendo el [README](README.md).
