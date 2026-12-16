#!/usr/bin/env python3
"""Hooks del harness SDD. Se registran en settings.json y solo actúan sobre los agentes sdd-*.

  PreToolUse   Write/Edit/Bash     permisos de escritura y de git por rol
               Agent/SendMessage   aprobaciones y máximo de rondas antes de delegar
               SubagentHandback    formato del veredicto (otra vía de entrega del informe)
  PostToolUse  AskUserQuestion     registra la aprobación que dio el usuario
               Write/Edit          protege las pruebas que escribe sdd-test-designer
  SubagentStop                     formato del veredicto y su registro

Salir con 2 bloquea y muestra el motivo al agente. Ante un error interno también se bloquea.
Es defensa en profundidad, no un sandbox: un intérprete (python, node) puede escribir igualmente.
"""
import json
import os
import re
import shlex
import sys
from pathlib import Path

sys.dont_write_bytecode = True  # un __pycache__ cambiaría la huella del árbol
import sdd_state as st
from sdd_common import config, feature_dir, matches, root

READ_ONLY = {"sdd-lead", "sdd-spec-reviewer", "sdd-code-reviewer", "sdd-specialist-reviewer",
             "sdd-verifier", "sdd-integrator"}
REVIEWERS = {"sdd-spec-reviewer", "sdd-code-reviewer", "sdd-specialist-reviewer", "sdd-verifier"}
# Aprobación necesaria antes de delegar en cada agente.
NEEDS = {"sdd-architect": "spec", "sdd-test-designer": "plan", "sdd-implementer": "plan",
         "sdd-integrator": "pr"}
# A quién frena cada revisor cuando se agotan las rondas.
AUTHORS = {"sdd-analyst": {"sdd-spec-reviewer"}, "sdd-architect": {"sdd-spec-reviewer"},
           "sdd-implementer": REVIEWERS - {"sdd-spec-reviewer"}}
HEADERS = {"sdd spec": "spec", "sdd plan": "plan", "sdd pr": "pr", "sdd rondas": "rondas"}
VERDICT = re.compile(r"^[\s*`#>]*VEREDICTO:?[\s*`]*(APROBADO|CAMBIOS REQUERIDOS|BLOQUEADO)\b", re.M)

GIT_READ = {"status", "diff", "log", "show", "ls-files", "ls-tree", "rev-parse", "rev-list",
            "grep", "blame", "check-ignore", "shortlog", "describe", "cat-file", "merge-base"}
GH_READ = {("pr", "view"), ("pr", "list"), ("pr", "diff"), ("pr", "checks"), ("pr", "status"),
           ("run", "view"), ("run", "list"), ("run", "watch"), ("issue", "view"), ("issue", "list"),
           ("repo", "view"), ("auth", "status")}
GH_PUBLISH = {("pr", "create"), ("pr", "edit")}


class Deny(Exception):
    pass


def role_of(agent_type: str | None) -> str:
    """«plugin:sdd-x» (cuando se distribuya como plugin) y «sdd-x» son el mismo rol."""
    return (agent_type or "").rsplit(":", 1)[-1]


# --- Escritura --------------------------------------------------------------------------------

def check_write(base: Path, role: str, path: str, cwd: str) -> None:
    full = Path(os.path.realpath(os.path.join(cwd, os.path.expanduser(path))))
    try:
        rel = full.relative_to(base).as_posix()
    except ValueError:
        # Fuera del proyecto: solo temporales.
        if full.as_posix().startswith(("/tmp/", "/dev/", "/private/tmp/", "/var/folders/")):
            return
        raise Deny(f"escribir fuera del proyecto ({path})")
    cfg = config(base)
    paths, specs = cfg.get("paths", {}), cfg.get("specs_dir", "specs")
    constitution = cfg.get("constitution", ".specify/memory/constitution.md")
    if matches(rel, paths.get("generated", [])):
        raise Deny(f"{rel} es un archivo generado: se cambia su origen y se regenera")
    if role in READ_ONLY:
        raise Deny(f"{role} no modifica archivos del proyecto ({rel}); usa /tmp para temporales")
    if role == "sdd-analyst":
        allowed = [f"{specs}/**", ".specify/feature.json", constitution]
    elif role == "sdd-architect":
        allowed = [f"{specs}/**", f"{paths.get('adr', 'docs/adr')}/**"]
    elif role == "sdd-test-designer":
        allowed = [*paths.get("tests", []), f"{specs}/*/tasks.md"]
    else:
        if matches(rel, [".sdd/**", ".claude/**", ".specify/**", constitution, ".git/**"]):
            raise Deny(f"{rel} pertenece al harness o a la constitución")
        if matches(rel, [f"{specs}/**"]) and not rel.endswith("/tasks.md"):
            raise Deny(f"{rel} ya está aprobado: si hay que cambiarlo, detente e infórmalo")
        feature = feature_dir(base)
        if feature and rel in st.load(base, feature)["locked_tests"]:
            raise Deny(f"{rel} es una prueba de aceptación protegida: si crees que está mal, "
                       "detente y explícalo; la corrige sdd-test-designer")
        return
    if not matches(rel, allowed):
        raise Deny(f"{role} no puede escribir en {rel} (solo en {', '.join(allowed)})")


# --- Bash -------------------------------------------------------------------------------------

SEPARATOR = re.compile(r"[;&|()\n]+")


def drop_heredocs(cmd: str) -> str:
    """Quita el cuerpo de los heredocs: es dato, no comandos."""
    out, lines = [], iter(cmd.split("\n"))
    for line in lines:
        out.append(line)
        for m in re.finditer(r"(?<!<)<<(-?)\s*(['\"]?)([\w.]+)\2", line):
            for body in lines:
                if (body.lstrip("\t") if m.group(1) else body) == m.group(3):
                    break
    return "\n".join(out)


def substitutions(text: str) -> list[str]:
    """Contenido de $(...) y `...`, salvo dentro de comillas simples."""
    text = re.sub(r"\"[^\"]*\"|'[^']*'", lambda m: m[0] if m[0][0] == '"' else "''", text)
    found, i = re.findall(r"`([^`]*)`", text), 0
    while (i := text.find("$(", i)) != -1:
        depth, j = 1, i + 2
        while j < len(text) and depth:
            depth += {"(": 1, ")": -1}.get(text[j], 0)
            j += 1
        found.append(text[i + 2:j - 1])
        i += 2
    return found


def simple_commands(cmd: str):
    """(palabras, destinos de redirección) de cada comando simple."""
    text = drop_heredocs(cmd).replace("\\\n", " ")
    lexer = shlex.shlex(text, posix=True, punctuation_chars=";&|()<>\n")
    lexer.whitespace, lexer.whitespace_split, lexer.commenters = " \t\r", True, ""
    try:
        tokens = list(lexer)
    except ValueError:
        raise Deny("no se pudo analizar el comando; divídelo en comandos más simples")
    words, targets, k = [], [], 0
    while k < len(tokens):
        t = tokens[k]
        if re.fullmatch(r"[<>&|]*[<>][<>&|]*", t):
            if words and words[-1].isdigit():
                words.pop()
            k += 1
            target = tokens[k] if k < len(tokens) else ""
            if ">" in t and not (t.endswith("&") and re.fullmatch(r"\d+|-", target)):
                targets.append(target)
        elif SEPARATOR.fullmatch(t):
            yield words, targets
            words, targets = [], []
        else:
            words.append(t)
        k += 1
    yield words, targets


def written_paths(words: list[str]) -> list[str]:
    cmd, args = words[0].rsplit("/", 1)[-1], words[1:]
    plain = [a for a in args if not a.startswith("-")]
    if cmd in {"rm", "rmdir", "mv", "touch", "mkdir", "truncate", "tee", "shred", "unlink"}:
        return plain
    if cmd in {"cp", "ln", "install", "rsync"}:
        return plain[-1:]
    if cmd in {"sed", "perl"} and any(re.match(r"--in-place|-[a-zA-Z]*i", a) for a in args):
        return plain if any(a in {"-e", "-f"} for a in args) else plain[1:]
    if cmd == "dd":
        return [a[3:] for a in args if a.startswith("of=")]
    return []


def check_git(base: Path, role: str, args: list[str]) -> str:
    while args and args[0].startswith("-"):
        args = args[2:] if args[0] in {"-C", "-c"} else args[1:]
    sub, rest = (args[0], args[1:]) if args else ("", [])
    if sub in GIT_READ:
        if any(a.startswith("--output") for a in rest):
            raise Deny(f"git {sub} --output escribe archivos")
        return sub
    if sub == "branch" and all(a in {"--show-current", "-a", "-r", "-v", "-vv", "--list", "--all"}
                               for a in rest):
        return sub
    if sub == "switch" and role == "sdd-analyst" and len(rest) >= 2 and rest[0] in {"-c", "--create"}:
        return sub
    committers = {"sdd-implementer", "sdd-architect"}
    if sub == "add" and role in committers:
        return sub
    if sub == "commit" and role in committers:
        check_commit(base, role, rest)
        return sub
    if sub == "push" and role == "sdd-integrator":
        check_push(base, rest)
        return sub
    raise Deny(f"«git {sub}» no está permitido para {role}")


def check_commit(base: Path, role: str, rest: list[str]) -> None:
    valued = {"-m", "--message", "-F", "--file"}
    k = 0
    while k < len(rest):
        if rest[k] in valued:
            k += 2
        elif rest[k].startswith(("--message=", "--file=")) or rest[k] in {"-q", "--quiet"}:
            k += 1
        else:
            raise Deny(f"git commit con «{rest[k]}»; prepara los archivos con git add y usa solo "
                       "-m o -F")
    if st.git(base, "branch", "--show-current") == config(base).get("main_branch", "main"):
        raise Deny("commit directo en la rama principal")
    feature = feature_dir(base)
    if not feature:
        raise Deny("no hay funcionalidad activa")
    if role == "sdd-architect":
        require_gate(base, feature, "plan", "hacer el commit de los artefactos")
        for rel in st.git(base, "diff", "--cached", "--name-only").splitlines():
            specs = config(base).get("specs_dir", "specs")
            if not rel.startswith((f"{specs}/", ".specify/")):
                check_write(base, role, rel, str(base))
        return
    review = st.load(base, feature)["reviews"].get("sdd-code-reviewer")
    if not review or review["verdict"] != "APROBADO":
        raise Deny("sdd-code-reviewer todavía no aprobó esta fase")
    if review["tree"] != st.tree(base):
        raise Deny("el código cambió después de la aprobación de sdd-code-reviewer: hay que volver "
                   "a revisarlo")


def check_push(base: Path, rest: list[str]) -> None:
    feature = feature_dir(base)
    if not feature:
        raise Deny("no hay funcionalidad activa")
    branch = st.git(base, "branch", "--show-current")
    flags = {a for a in rest if a.startswith("-")}
    plain = [a for a in rest if not a.startswith("-")]
    if flags - {"-u", "--set-upstream"} or plain != ["origin", branch]:
        raise Deny(f"solo se permite «git push -u origin {branch}»")
    if branch == config(base).get("main_branch", "main"):
        raise Deny("push a la rama principal")
    require_gate(base, feature, "pr", "publicar", always=True)


def check_bash(base: Path, role: str, command: str, cwd: str) -> None:
    subs, wrote = set(), False
    for words, targets in simple_commands(command):
        while words and (re.match(r"[A-Za-z_]\w*=", words[0]) or words[0] in
                         {"do", "then", "else", "if", "while", "until", "!", "{", "time", "env",
                          "command", "exec", "nohup", "xargs", "sudo"}):
            words = words[1:]
        if words:
            name = words[0].rsplit("/", 1)[-1]
            if name == "cd" and len(words) > 1:
                cwd = os.path.join(cwd, os.path.expanduser(words[1]))
                continue
            if name in {"bash", "sh", "zsh"} and "-c" in words[:-1]:
                check_bash(base, role, words[words.index("-c") + 1], cwd)
            if name == "eval":
                check_bash(base, role, " ".join(words[1:]), cwd)
            if name == "git":
                subs.add(check_git(base, role, words[1:]))
            elif name == "gh":
                pair = tuple(words[1:3])
                if pair in GH_PUBLISH and role == "sdd-integrator":
                    feature = feature_dir(base)
                    if not feature:
                        raise Deny("no hay funcionalidad activa")
                    require_gate(base, feature, "pr", "publicar", always=True)
                elif pair not in GH_READ:
                    raise Deny(f"«gh {' '.join(pair)}» no está permitido para {role}")
            if "approve" in words and any(w.endswith("sdd_state.py") for w in words):
                raise Deny("solo el usuario aprueba; pregúntale con AskUserQuestion")
            if "unlock" in words and any(w.endswith("sdd_state.py") for w in words) \
                    and role != "sdd-lead":
                raise Deny("solo sdd-lead libera pruebas protegidas")
            if role == "sdd-lead" and name != "git" and not (
                    name == "python3" and len(words) > 1 and
                    words[1].endswith(("/sdd_state.py", "/sdd_trace.py"))):
                raise Deny("sdd-lead solo usa Bash para sdd_state.py, sdd_trace.py y git de lectura; "
                           "lo demás se delega")
            targets = targets + written_paths(words)
        for t in targets:
            if t.startswith("/dev/"):
                continue
            wrote = True
            if "$" in t or "`" in t:
                if role in READ_ONLY:
                    raise Deny(f"no se puede comprobar el destino {t}; usa una ruta literal")
                continue
            check_write(base, role, t, cwd)
    if "commit" in subs and (subs - {"commit"} - GIT_READ or wrote):
        raise Deny("haz el commit en una llamada aparte, sin git add ni escrituras en el mismo "
                   "comando")
    for text in substitutions(drop_heredocs(command)):
        check_bash(base, role, text, cwd)


# --- Delegación, aprobaciones y veredictos ----------------------------------------------------

def require_gate(base: Path, feature: Path, gate: str, action: str, always: bool = False) -> None:
    if not always and config(base).get("autonomy", "standard") == "autonomous":
        return
    status = st.gate_status(base, feature, gate)
    if status != "aprobado":
        why = "cambió después de aprobarse" if status == "caducado" else "no está aprobado"
        raise Deny(f"no se puede {action}: «{gate}» de {feature.name} {why}. Pide la aprobación con "
                   f"AskUserQuestion, header «SDD {'PR' if gate == 'pr' else gate}» y una opción "
                   "que empiece por «Aprobar»")


def check_delegation(base: Path, target: str) -> None:
    if target not in NEEDS and target not in AUTHORS:
        return
    feature = feature_dir(base)
    if not feature:
        if target in NEEDS:
            raise Deny("no hay funcionalidad activa: empieza por la especificación")
        return
    if target in NEEDS:
        require_gate(base, feature, NEEDS[target], f"delegar en {target}",
                     always=target == "sdd-integrator")
    limit = config(base).get("max_review_rounds", 2)
    rounds = st.load(base, feature)["rounds"]
    over = [r for r in AUTHORS.get(target, ()) if rounds.get(r, 0) > limit]
    if over:
        raise Deny(f"{', '.join(sorted(over))} sigue rechazando tras {limit} rondas de corrección. "
                   "Presenta los hallazgos al usuario con AskUserQuestion, header «SDD rondas» y "
                   "una opción que empiece por «Continuar»")


def check_verdict(base: Path, role: str, message: str, agent_id: str) -> None:
    """Exige un único veredicto y lo registra."""
    verdicts = set(VERDICT.findall(message))
    if len(verdicts) != 1:
        raise Deny("el informe debe contener exactamente un veredicto, en su propia línea: "
                   "«VEREDICTO: APROBADO», «VEREDICTO: CAMBIOS REQUERIDOS» o «VEREDICTO: BLOQUEADO»")
    verdict = verdicts.pop()
    feature = feature_dir(base)
    if not feature:
        return
    if verdict == "APROBADO" and role == "sdd-code-reviewer":
        changed = st.changed_tests(base, feature)
        if changed:
            raise Deny("no se puede aprobar: cambiaron pruebas protegidas: " + ", ".join(changed))
    with st.edit(base, feature) as state:
        state["reviews"][role] = {"verdict": verdict, "tree": st.tree(base)}
        if verdict == "APROBADO":
            state["rounds"].pop(role, None)
        elif verdict == "CAMBIOS REQUERIDOS":
            state["rounds"][role] = state["rounds"].get(role, 0) + 1
        st.log(state, "veredicto", reviewer=role, verdict=verdict)


def record_answers(base: Path, response) -> None:
    if isinstance(response, str):
        try:
            response = json.loads(response)
        except ValueError:
            return
    if not isinstance(response, dict):
        return
    answers = response.get("answers") or {}
    feature = feature_dir(base)
    for q in response.get("questions") or []:
        gate = HEADERS.get(str(q.get("header", "")).strip().lower())
        answer = str(answers.get(q.get("question"), "")).strip().lower()
        if gate and feature and answer.startswith("continuar" if gate == "rondas" else "aprobar"):
            st.approve(base, feature, gate, "AskUserQuestion")


def handle(data: dict) -> None:
    event, tool = data.get("hook_event_name"), data.get("tool_name")
    role = role_of(data.get("agent_type"))
    base, cwd = root(data), data.get("cwd") or os.getcwd()
    ti, agent_id = data.get("tool_input") or {}, data.get("agent_id") or ""

    if event == "PreToolUse":
        if tool in {"Write", "Edit", "NotebookEdit"}:
            check_write(base, role, ti.get("file_path") or ti.get("notebook_path") or "", cwd)
        elif tool == "Bash":
            check_bash(base, role, ti.get("command", ""), cwd)
        elif tool == "Agent":
            check_delegation(base, role_of(ti.get("subagent_type")))
        elif tool == "SendMessage":
            feature = feature_dir(base)
            known = st.load(base, feature)["agents"] if feature else {}
            to = str(ti.get("to", ""))
            check_delegation(base, known.get(to) or role_of(to))
        elif tool == "SubagentHandback" and role in REVIEWERS:
            check_verdict(base, role, str(ti.get("message", "")), agent_id)
            feature = feature_dir(base)
            if feature:
                with st.edit(base, feature) as state:
                    state.setdefault("delivered", []).append(agent_id)
    elif event == "PostToolUse":
        if tool == "AskUserQuestion" and role == "sdd-lead":
            record_answers(base, data.get("tool_response"))
        elif tool in {"Write", "Edit"} and role == "sdd-test-designer":
            feature = feature_dir(base)
            rel = os.path.relpath(os.path.realpath(os.path.join(cwd, ti.get("file_path", ""))), base)
            if feature and matches(rel, config(base).get("paths", {}).get("tests", [])):
                with st.edit(base, feature) as state:
                    state["locked_tests"][rel] = st.file_hash(base / rel)
    elif event == "SubagentStop":
        feature = feature_dir(base)
        delivered = False
        if feature:
            with st.edit(base, feature) as state:
                state["agents"][agent_id] = role
                if agent_id in state.get("delivered", []):
                    state["delivered"].remove(agent_id)
                    delivered = True
                if role == "sdd-test-designer":
                    # Puede haber formateado con Bash: la versión final es la protegida.
                    for f in state["locked_tests"]:
                        state["locked_tests"][f] = st.file_hash(base / f)
        if role in REVIEWERS and not delivered:
            check_verdict(base, role, data.get("last_assistant_message") or "", agent_id)


def main() -> None:
    raw = sys.stdin.read()
    if '"sdd-' not in raw and ":sdd-" not in raw:
        return
    try:
        data = json.loads(raw)
        if role_of(data.get("agent_type")).startswith("sdd-"):
            handle(data)
    except Deny as e:
        print(f"Bloqueado por el harness SDD: {e}.", file=sys.stderr)
        sys.exit(2)
    except Exception as e:  # ante la duda, bloquear
        print(f"Bloqueado por el harness SDD: error interno ({type(e).__name__}: {e}).",
              file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
