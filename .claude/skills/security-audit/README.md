# Harness de auditoría de seguridad

Agentes y skill genéricos para auditar la seguridad de una aplicación expuesta a internet, de forma
independiente del flujo de desarrollo. Nada de este directorio ni de los agentes `security-*` es
propio de un proyecto: lo específico va en `security/profile.md` del proyecto.

## Uso

```bash
claude --agent security-lead
```

y pide una auditoría `completa`, de `cambio` (una rama o PR) o de `vigilancia`. El lead tiene que ser
el agente principal: solo así puede invocar a los demás (`Agent(...)` en su `tools`).

## Componentes

| Ruta | Qué es |
|---|---|
| `.claude/agents/security-lead.md` | Coordinador: habla con el usuario y guarda los archivos de la auditoría; no ejecuta ni edita código |
| `.claude/agents/security-threat-modeler.md` | Perfil, modelo de amenazas STRIDE y superficie de ataque |
| `.claude/agents/security-code-auditor.md` | Revisión de seguridad del código + semgrep |
| `.claude/agents/security-supply-chain-auditor.md` | Dependencias, imágenes, secretos en el historial, CI |
| `.claude/agents/security-infra-auditor.md` | Contenedores, configuración, cabeceras, despliegue |
| `.claude/agents/security-runtime-tester.md` | DAST solo en local: ZAP, schemathesis, pruebas manuales |
| `.claude/agents/security-triager.md` | Verifica, deduplica, puntúa, redacta informe y registro |
| `SKILL.md` | Procedimiento común, precargado en todos los agentes |
| `references/` | Listas de verificación (STRIDE, ASVS L2, API Top 10, abuso, severidad, tecnologías) |
| `templates/` | Perfil, modelo de amenazas, registro, informe y `SECURITY.md` |
| `scripts/scan.sh` | Escáneres en contenedores con versión fija |
| `scripts/guard-bash.py`, `scripts/guard-write.py` | Hooks que hacen cumplir las reglas de no daño |
| `scripts/test_guards.py` | Pruebas de los hooks |

## Requisitos en el proyecto

- `security/private/` en `.gitignore` (el lead y `scan.sh` se niegan a seguir sin eso).
- Docker para los escáneres (sin Docker, los agentes hacen solo revisión manual).
- Python 3 para los hooks.
- Recomendado en `.claude/settings.json`: `permissions.deny` con `Read(**/.env)` y `Read(**/.env.*)`,
  y en `allow` `Bash(.claude/skills/security-audit/scripts/scan.sh:*)` y `Edit(security/private/**)`
  (esta última evita que el lead pida confirmación en cada archivo que guarda).
- Recomendado: un workflow de CI con los mismos escáneres como gate (ver
  `.github/workflows/security.yml` de este proyecto) y Dependabot.

## Quién escribe

Claude Code no deja que los subagentes guarden archivos de informe o de hallazgos: rechaza la
escritura con "Subagents should return findings as text, not write report files", aunque haya una
regla `allow` para la ruta, y lo hace de forma impredecible (en la primera auditoría bloqueó
`findings.md` y dejó pasar el informe). Por eso ningún subagente tiene `Write`/`Edit`:
`security-threat-modeler` y `security-triager` devuelven el contenido completo de cada archivo en
bloques `<<<ARCHIVO ruta>>>` … `<<<FIN ARCHIVO>>>` y `security-lead`, que corre como agente principal,
los guarda tal cual. El costo es que esos archivos pasan por el contexto del lead.

## Barreras

- Solo el lead tiene `Write`/`Edit`, y `guard-write.py` solo le deja escribir en `security/private/`
  y `security/profile.md`. Si los hooks del encabezado no se aplicaran al agente principal, cualquier
  escritura fuera de `security/private/` sigue pidiendo confirmación al usuario.
- `guard-bash.py` bloquea en los subagentes: git que modifica; escribir, mover o borrar fuera de
  `/tmp` y `security/private/`; mencionar archivos `.env`; volcar variables de entorno; instalar
  paquetes; `gh` que publica; Docker que borra o entra en contenedores, y peticiones de red a
  destinos no locales. Analiza el comando respetando comillas, heredocs, sustituciones y
  descriptores, y resuelve `cd` y las variables asignadas en el propio comando. Es defensa en
  profundidad, no un sandbox: un intérprete (`python3`, `node`) puede hacer cualquier cosa.
- Pruebas de los hooks: `python3 .claude/skills/security-audit/scripts/test_guards.py`. Al cambiar
  un hook, conviene además reproducir los comandos Bash de una auditoría real (están en las
  transcripciones de los subagentes) para detectar falsos positivos.
- `scan.sh` solo acepta destinos `localhost` o servicios de una red de Docker local para ZAP y
  schemathesis.
- Los hooks de los agentes solo se ejecutan si la carpeta del proyecto es de confianza en Claude Code.

## Extraerlo a un plugin

1. Mover `agents/security-*.md`, este skill y `scripts/` a un repositorio de plugin
   (`.claude-plugin/plugin.json`, `agents/`, `skills/security-audit/`).
2. **Los agentes de plugin ignoran `hooks`, `mcpServers` y `permissionMode`**: pasar los hooks a
   `hooks/hooks.json` del plugin, con `${CLAUDE_PLUGIN_ROOT}` en las rutas, y hacer que los scripts
   actúen solo cuando `agent_type` de la entrada del hook empiece por el nombre del plugin y
   `security-`.
3. Los nombres pasan a ser `<plugin>:security-lead`, etc.: actualizar la lista `Agent(...)` del lead.
4. Las rutas `references/...`, `templates/...` y `scripts/...` de los prompts son relativas al skill;
   comprobar que sigan resolviéndose.

## Mantenimiento

- Versiones de los escáneres: al principio de `scripts/scan.sh` (y en el workflow de CI). Se
  actualizan a propósito; nunca `latest`.
- Nueva tecnología: añadir `references/stacks/<tecnología>.md`; los agentes cargan los que detectan.
