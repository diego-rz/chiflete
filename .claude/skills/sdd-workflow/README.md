# Harness SDD

Agentes, skills y hooks para desarrollo guiado por especificaciones con
[Spec Kit](https://github.com/github/spec-kit). Es genérico: lo propio de cada proyecto está en
`.sdd/config.toml`.

## Uso

```bash
claude --agent sdd-lead     # desarrollar una funcionalidad o retomar la activa
```

| Comando | Para qué |
|---|---|
| `/sdd-onboard` | Preparar un proyecto (perfil, constitución, comprobación de comandos) |
| `/sdd-status [NNN]` | Ver fase, aprobaciones, rondas y trazabilidad |
| `/sdd-adr <decisión>` | Registrar una decisión de arquitectura |
| `/sdd-retro [NNN]` | Proponer mejoras al terminar |

## Agentes

| Agente | Hace | Escribe en | Modelo |
|---|---|---|---|
| `sdd-lead` | Dirige, pregunta y pide aprobaciones | nada | opus |
| `sdd-analyst` | Especificación y aclaraciones | `specs/`, constitución | opus |
| `sdd-architect` | Plan, diseño, ADR y tareas | `specs/`, ADR | opus |
| `sdd-spec-reviewer` | Revisa los artefactos | nada | opus |
| `sdd-test-designer` | Pruebas de aceptación antes del código | pruebas | sonnet |
| `sdd-implementer` | Código de una fase y su commit | código | sonnet |
| `sdd-code-reviewer` | Revisa; su aprobación habilita el commit | nada | opus |
| `sdd-specialist-reviewer` | Una especialidad, en el cierre | nada | opus |
| `sdd-verifier` | Comprueba con la aplicación en marcha | nada | sonnet |
| `sdd-integrator` | Push y pull request, si el usuario lo aprueba | nada | sonnet |

El flujo, la autonomía y el formato de los informes están en [`SKILL.md`](SKILL.md).

## Garantías

`scripts/sdd_hooks.py` se registra en `.claude/settings.json` y solo actúa sobre agentes `sdd-*`: las
sesiones normales y los demás agentes no cambian. Impone los permisos por rol, las aprobaciones, el máximo
de rondas, el formato de los veredictos y que solo se confirme lo revisado.

- **Las aprobaciones son del usuario.** Un hook las toma de la respuesta a `AskUserQuestion`. Para
  aprobar a mano, desde el prompt de Claude Code:
  `! python3 .claude/skills/sdd-workflow/scripts/sdd_state.py approve plan`
- **Estado** en `.sdd/state/`, ignorado por git y local a cada copia del repositorio.
- **Límites.** Es defensa en profundidad, no un sandbox: un intérprete (`python`, `node`) puede escribir
  donde quiera. Las pruebas protegidas tienen además una comprobación de huella al aprobar.

## Desarrollo

```bash
python3 -B -m unittest discover .claude/skills/sdd-workflow/tests
```

Requiere Python 3.11 o superior (`tomllib`) en Linux o macOS, sin dependencias.

Comprobado con Claude Code 2.1.346:

- Los hooks de `settings.json` se ejecutan dentro de los subagentes y reciben `agent_type`; `SendMessage`
  también pasa por `PreToolUse`.
- `skills:` no se precargó en un agente principal (`--agent`): por eso `sdd-lead` carga `sdd-workflow` él
  mismo.
- `isolation: worktree` parte de la rama por defecto, no de la actual. Por eso no hay historias en
  paralelo.

Pendiente de comprobar:

- El registro de la aprobación desde una respuesta real a `AskUserQuestion` (necesita una sesión
  interactiva; solo está probado con datos simulados). Si no se registrara, la delegación queda
  bloqueada y se puede aprobar a mano.
- Las fases de especificación y plan, `sdd-verifier`, los especialistas y `sdd-integrator` con agentes
  reales.

## Portarlo a otro proyecto

Copiar `.claude/agents/sdd-*.md` y `.claude/skills/sdd-*/`, añadir el bloque `hooks` de
`.claude/settings.json` y ejecutar `/sdd-onboard`. Como plugin, los hooks irían en `hooks/hooks.json` con
`${CLAUDE_PLUGIN_ROOT}`; los scripts ya aceptan nombres con prefijo (`plugin:sdd-implementer`).
