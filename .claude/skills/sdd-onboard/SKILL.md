---
name: sdd-onboard
description: Prepara un proyecto, nuevo o existente, para el flujo SDD con los agentes sdd-*. Detecta el stack y genera el perfil .sdd/config.toml, propone la constitución y comprueba los comandos. Úsalo una vez por proyecto o cuando cambien sus comandos o rutas.
disable-model-invocation: true
---

# Preparar un proyecto para SDD

1. **Requisitos.** Comprueba git, Python 3.11 o superior, `.specify/` y los skills `speckit-*`. Si falta
   Spec Kit, indica al usuario cómo instalarlo (`specify init`) y detente. No instales nada por tu cuenta.
2. **Detecta**, leyendo manifiestos, CI, Makefile, README y `CLAUDE.md`: comandos de prueba, linter,
   tipos, generación y arranque; rutas de pruebas, contrato, ADR y código generado; rama principal; idioma
   y formato de commit (`git log`).
3. **Pregunta** solo lo que no puedas deducir, más la autonomía: `supervised`, `standard` (recomendada)
   o `autonomous`.
4. **Escribe `.sdd/config.toml`** a partir de `config.toml` en la carpeta `templates` del skill
   `sdd-workflow`, sin dejar valores de ejemplo. Si ya existe, muestra las diferencias y pide
   confirmación antes de cambiarlo.
5. **Comprueba** cada comando ejecutándolo, menos `run` y `stop`. Informa de los que fallen: un perfil con
   comandos rotos hace fallar a todos los agentes.
6. **Constitución.** Si no hay o es la plantilla, propone principios a partir de lo que el proyecto ya
   cumple y de lo que el usuario quiera exigir, y créala con `speckit-constitution`. No presentes como
   regla algo que el código actual incumple sin señalarlo.
7. **Hooks.** Comprueba que `sdd_hooks.py` esté registrado en `.claude/settings.json` para `PreToolUse`,
   `PostToolUse` y `SubagentStop` (o que lo aporte el plugin). Sin los hooks no hay garantías: si faltan,
   propone el cambio y aplícalo solo si el usuario lo acepta.
8. **`CLAUDE.md`.** Propone una sección breve sobre el flujo y `claude --agent sdd-lead`.

Termina con lo que quedó configurado, lo que falló y el siguiente paso.
