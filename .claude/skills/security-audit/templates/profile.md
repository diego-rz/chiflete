# Perfil de seguridad: <proyecto>

> Archivo versionado y **público**. Describe el contexto, nunca vulnerabilidades ni el estado de las
> mitigaciones (eso va en `security/private/`). Lo redacta `security-threat-modeler`, lo guarda
> `security-lead` y lo aprueba el responsable del proyecto.

- **Última revisión**: AAAA-MM-DD
- **Nivel objetivo**: OWASP ASVS 5.0 nivel <1|2|3> — <motivo>

## Descripción y exposición

<Qué hace el sistema, quién lo usa (anónimos, cuentas), qué está expuesto a internet.>

## Componentes

| Componente | Tecnología | Expuesto a internet | Notas |
|---|---|---|---|

## Flujos de datos y fronteras de confianza

```mermaid
flowchart LR
  %% actores externos, componentes, proveedores; marcar las fronteras con subgraph
```

## Activos

| Activo | Por qué importa |
|---|---|

## Datos

| Dato | Origen | Dónde se procesa | ¿Se registra o persiste? |
|---|---|---|---|

## Proveedores externos

| Proveedor | Para qué | Credencial | Límites o costo |
|---|---|---|---|

## Despliegue

- **Plataforma**: <proveedor de nube o "por definir">
- **CI/CD**: <...>
- **IaC en el repositorio**: <rutas o "no hay">
- **Borde (TLS, WAF, límite de frecuencia)**: <... o "por definir">

## Entorno para pruebas dinámicas

Cómo levantar un entorno local **sin tráfico a terceros reales**:

```bash
# comandos
```

- **URL pública local**: <...>
- **Servicios internos alcanzables desde la red de Docker**: <nombre:puerto>
- **Red de Docker**: <nombre>
- **Contrato de la API**: <ruta>
- **Cómo se desactivan o simulan los proveedores externos**: <...>
- **Cómo se detiene**: <...>

## Alcance

- **Dentro**: <...>
- **Fuera**: <...>

## Supuestos

<Lo que se da por cierto sin poder verificarlo en el repositorio.>
