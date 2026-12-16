---
name: sdd-retro
description: Retrospectiva de una funcionalidad terminada con el flujo SDD. Analiza rechazos, rondas y correcciones, y propone mejoras concretas a la constitución, CLAUDE.md, el perfil o los agentes. No aplica nada sin aprobación.
argument-hint: "[funcionalidad]"
disable-model-invocation: true
---

# Retrospectiva

1. Reúne evidencia de la funcionalidad `$ARGUMENTS` (o de la activa):
   - `.sdd/state/<funcionalidad>.json`: campo `history` (aprobaciones, veredictos, pruebas liberadas);
   - `git log --stat` de su rama: correcciones posteriores a una aprobación, archivos muy retocados;
   - `spec.md`: aclaraciones que aparecieron tarde;
   - lo que el usuario corrigió, si está en esta conversación.
2. Busca **causas repetidas**, no anécdotas: ¿qué regla, dato o prueba habría evitado el rechazo?
3. Propone como máximo cinco cambios. Para cada uno: evidencia, archivo, diff exacto y qué mejoraría.
   Elige el lugar más eficaz, en este orden: una prueba o un linter, el perfil, la constitución o
   `CLAUDE.md`, el prompt de un agente. Considera también qué regla sobra.
4. Pregunta al usuario cuáles aplicar y aplica solo esos. La constitución se enmienda con
   `speckit-constitution`.

Si no hay nada que mejorar, dilo. No inventes lecciones.
