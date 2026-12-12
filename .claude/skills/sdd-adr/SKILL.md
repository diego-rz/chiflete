---
name: sdd-adr
description: Registra una decisión de arquitectura (ADR) con contexto, alternativas, consecuencias y diagrama C4 en Mermaid. Úsalo cuando un plan introduzca una dependencia, un componente, un proveedor o un patrón nuevo, o cambie una decisión anterior.
argument-hint: "<decisión>"
---

# Registrar una decisión de arquitectura

1. Lee los ADR de `paths.adr` (`.sdd/config.toml`). Sigue su numeración, estilo e idioma, y comprueba si
   la decisión reemplaza a otra.
2. Escribe `NNNN-titulo-corto.md` con estas secciones, salvo que los existentes usen otras:
   - **Estado** y fecha. Si reemplaza a otro ADR, enlázalos en ambos sentidos.
   - **Contexto**: el problema y las restricciones, con los requisitos que lo motivan.
   - **Decisión**: qué se hace, en presente.
   - **Alternativas**: las que se evaluaron de verdad y por qué se descartaron, incluida la más simple.
   - **Consecuencias**: también las malas, y qué obligaría a revisar la decisión.
   - **Diagrama** C4 en Mermaid, solo del nivel afectado.
3. Un ADR aceptado no se reescribe: si la decisión cambia, se crea otro que lo reemplaza.

Una decisión fácil de revertir y sin alternativas reales no necesita ADR.
