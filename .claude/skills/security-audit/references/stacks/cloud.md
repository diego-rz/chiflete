# Despliegue en la nube (genérico)

Si el repositorio tiene IaC (Terraform, Pulumi, CloudFormation, Bicep, manifiestos de Kubernetes,
configuración de una PaaS), audítala con estos puntos; si no la tiene, conviértelos en **requisitos
de despliegue pendientes** en el informe.

- **Borde**: TLS terminado con certificados gestionados; HSTS; redirección de HTTP a HTTPS; WAF o
  protección anti-DDoS y límite de frecuencia por cliente; tamaño máximo de petición; tiempos máximos.
- **Exposición**: solo el componente público tiene ingreso desde internet; servicios internos en red
  privada; sin IPs públicas ni puertos de administración abiertos; consolas y paneles con MFA.
- **Secretos**: gestor de secretos de la plataforma, inyectados en tiempo de ejecución, con rotación;
  nunca en la definición del servicio en texto plano ni en variables de CI impresas.
- **Identidad**: cuentas de servicio con mínimo privilegio; CI con identidad federada (OIDC) en lugar
  de claves de larga duración.
- **Imágenes**: registro privado, escaneo en el registro, despliegue por digest; solo imágenes
  construidas por el CI.
- **Escalado y costos**: máximo de instancias, límites de recursos, alertas de presupuesto.
- **Observabilidad**: logs centralizados sin datos personales, alertas por picos de errores 4xx/5xx
  y de respuestas de límite; retención acotada. Ojo: los balanceadores y CDN registran IPs por
  defecto; si la política de privacidad lo prohíbe, desactivarlo o anonimizar.
- **Recuperación**: despliegues reproducibles, posibilidad de volver a la versión anterior.
