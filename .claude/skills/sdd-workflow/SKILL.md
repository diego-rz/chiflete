---
name: sdd-workflow
description: Procedimiento común del harness de desarrollo guiado por especificaciones (agentes sdd-*). Define el perfil del proyecto, las fases, los puntos de aprobación, el formato de los informes, la severidad y las reglas que imponen los hooks. Lo cargan los agentes sdd-*; no lo uses fuera de ese flujo.
user-invocable: false
---

# Flujo SDD: procedimiento común

Genérico: lo propio de cada proyecto está en su perfil (`.sdd/config.toml`), su constitución y su
`CLAUDE.md`. Los artefactos los producen los skills `speckit-*` de GitHub Spec Kit.

## Antes de trabajar (todos los agentes)

1. Lee `.sdd/config.toml`: idioma, comandos, rutas y formato de commit. **Usa esos comandos**, no los
   deduzcas. Si un valor falta o no funciona, dilo en el informe.
2. Lee el `CLAUDE.md` y la constitución. La constitución prevalece sobre cualquier convención, también
   sobre este skill.
3. La funcionalidad activa es la de `.specify/feature.json`. Lee solo los artefactos que tu encargo
   necesita.

Escribe artefactos, informes y mensajes en el idioma de `language`.

## Flujo

```
analyst ⇄ usuario → spec-reviewer → [SDD spec]
→ architect → spec-reviewer → [SDD plan] → commit de artefactos
→ por historia: test-designer → por fase: implementer → code-reviewer → commit
                → verifier
→ cierre: code-reviewer global + especialistas → retro
→ si el usuario lo pide: [SDD PR] → integrator
```

`[SDD x]` es un punto de aprobación del usuario. Según `autonomy`:

| | spec | plan | cada historia y cierre | publicar |
|---|---|---|---|---|
| `supervised` | sí | sí | sí | sí |
| `standard` | sí | sí | no, se informa | sí |
| `autonomous` | no | no | no, se informa | sí |

La aprobación vale para el contenido aprobado: si después cambian `spec.md`, `plan.md` o `tasks.md`
(salvo marcar tareas), caduca. La de publicar vale para un commit.

## Lo que imponen los hooks

`scripts/sdd_hooks.py` bloquea, con el motivo, lo que incumpla esto. Si te bloquea, **no busques otra
vía**: corrige la causa o informa.

- Cada rol escribe solo en lo suyo. Los revisores no escriben en el proyecto (temporales: `/tmp`).
- Los archivos de `paths.generated` no se editan: se regeneran.
- Las pruebas que escribe `sdd-test-designer` quedan protegidas para `sdd-implementer`.
- No se delega sin la aprobación que corresponde, ni tras agotar `max_review_rounds`.
- Solo se hace commit de exactamente lo que aprobó `sdd-code-reviewer`, en una rama que no sea la
  principal, con `git add` y `git commit` en llamadas separadas.
- Solo `sdd-integrator` publica. Nadie hace merge, rebase, reset, amend ni force.

## Scripts

Desde la raíz del proyecto, con `python3 ${CLAUDE_SKILL_DIR}/scripts/<script>`:

| Comando | Para qué |
|---|---|
| `sdd_state.py status` | Fase, aprobaciones, rondas, veredictos y tareas hechas |
| `sdd_state.py check-tests` | Comprueba que las pruebas protegidas no cambiaron |
| `sdd_state.py unlock <archivo> --reason "..."` | Libera una prueba protegida (solo `sdd-lead`) |
| `sdd_trace.py --stage tasks` | Falla si un FR no tiene tarea |
| `sdd_trace.py --stage tests` | Falla si, además, un FR no tiene prueba |

## Trazabilidad

- `spec.md` define los requisitos como `- **FR-001**: ...` y los criterios de éxito como
  `- **SC-001**: ...`. Un ID no se reutiliza ni se renumera.
- Cada tarea de `tasks.md` cita los FR que cubre.
- Cada prueba de aceptación cita en una misma línea funcionalidad y requisito: `(004, FR-014)`.
- Lo que no se puede probar de forma automática se declara en `tasks.md`, con motivo:
  `Sin prueba automática: FR-031 (revisión manual del diseño)`.

## Severidad

- **Bloqueante**: incumple la especificación, el contrato o la constitución; error de lógica o de
  seguridad; prueba, tipos o linter en rojo; tarea marcada sin hacer; requisito sin cobertura;
  ambigüedad que cambia lo que se construiría.
- **Menor**: mejora que no cambia el comportamiento. Nunca impide aprobar.

Un hallazgo se comprueba antes de reportarlo, cita archivo y línea y describe qué falla en concreto.
Las preferencias personales no son hallazgos.

## Formato de los informes

Revisores y verificador. El hook exige la línea del veredicto, una sola vez y con uno de esos valores:

```
VEREDICTO: APROBADO | CAMBIOS REQUERIDOS | BLOQUEADO
ALCANCE: <qué se revisó>
VERIFICACIÓN: <comando → resultado, uno por línea>

BLOQUEANTES:
B1. [archivo:línea] <problema y cuándo ocurre> → <corrección esperada>

MENORES:
M1. [archivo:línea] <problema> → <sugerencia>

PREGUNTAS PARA EL USUARIO: <solo lo que él debe decidir, o "ninguna">
```

`APROBADO` exige cero bloqueantes y verificaciones en verde. `BLOQUEADO`: no se pudo revisar (por
ejemplo, el entorno no arranca); explica el motivo.

Autores (analyst, architect, test-designer, implementer, integrator):

```
ESTADO: COMPLETADO | PREGUNTAS PENDIENTES | BLOQUEADO
RESULTADO: <artefactos, tareas o commits>
VERIFICACIÓN: <comando → resultado, si corresponde>
DECISIONES: <las que tomaste por defecto o te apartan del plan, o "ninguna">
PENDIENTE: <preguntas o bloqueos, o "nada">
```

No afirmes que algo pasa si no lo ejecutaste.

## Preguntas y correcciones

- Los subagentes no hablan con el usuario. Si una decisión es suya, terminan con
  `ESTADO: PREGUNTAS PENDIENTES` y preguntas autocontenidas con opciones y una recomendada;
  `sdd-lead` las hace y reanuda al agente con las respuestas. Lo que tenga una respuesta razonable por
  defecto se decide y se anota en `DECISIONES`.
- El autor corrige cada bloqueante. Si cree que uno es incorrecto, lo argumenta; no lo ignora.
