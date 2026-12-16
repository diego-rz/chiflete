---
name: sdd-status
description: Muestra en qué punto está una funcionalidad del flujo SDD - fase, aprobaciones, rondas, veredictos, tareas y cobertura de requisitos. Úsalo cuando el usuario pregunte por el estado o el avance de una funcionalidad.
argument-hint: "[número o nombre de la funcionalidad]"
---

# Estado del flujo SDD

Los scripts están en `scripts/` del skill `sdd-workflow`, hermano de este
(`${CLAUDE_SKILL_DIR}/../sdd-workflow/scripts`). Desde la raíz del proyecto, con `python3`:

1. `sdd_state.py status $ARGUMENTS`
2. `sdd_trace.py $ARGUMENTS`, si existe `tasks.md`.

Resume en pocas líneas: fase actual, aprobaciones pendientes o caducadas, requisitos sin cubrir y el
siguiente paso. Solo informas: no cambies nada ni apruebes en nombre del usuario.

Las funcionalidades anteriores al harness no tienen estado registrado y sus pruebas pueden no citar los
requisitos: dilo, no lo presentes como falta de pruebas.
