#!/usr/bin/env python3
"""Hook PreToolUse (Bash) de los agentes security-*.

Bloquea los comandos que contradicen las reglas de no daño del skill security-audit: modificar el
repositorio o su historial, leer secretos, publicar información, instalar paquetes y hacer
peticiones de red a destinos que no sean locales. Escribir, mover o borrar se permite solo en /tmp
y en security/private/.

Analiza el comando con un lector propio que respeta comillas, escapes, heredocs, sustituciones
($(...) y `...`) y descriptores (2>&1), para no confundir un patrón de grep con una redirección o
una tubería.

Es una barrera de defensa en profundidad, no un sandbox: un intérprete (python3, node) puede hacer
cualquier cosa, y el agente tiene además instrucciones explícitas. Devuelve 2 con el motivo en
stderr para bloquear (Claude Code lo muestra al agente como motivo del rechazo) y 0 para dejar
seguir el flujo normal de permisos.
"""
import json
import os
import re
import sys

# --- Lector -----------------------------------------------------------------------------------

# Operadores de mayor a menor longitud, para reconocer siempre el más largo.
OPERATORS = ["&>>", "<<<", "<<-", "&&", "||", "|&", ">>", ">&", "&>", "<<", "<&", ">|",
             "|", ";", "&", ">", "<", "(", ")", "\n"]
SEPARATORS = {"&&", "||", "|", "|&", ";", "&", "\n", "(", ")"}
OUTPUT_REDIRECTIONS = {">", ">>", "&>", "&>>", ">|"}
INPUT_REDIRECTIONS = {"<", "<<<", "<&"}
HEREDOCS = {"<<", "<<-"}


SUBSTITUTIONS: list[str] = []  # textos de todas las sustituciones vistas, por identificador


class Lexed:
    def __init__(self):
        self.tokens = []          # ("w", palabra) | ("op", operador)
        self.substitutions = []   # textos de $(...) y `...`, que se analizan aparte

    def substitution(self, text: str) -> str:
        """Registra la sustitución y devuelve el marcador que la representa dentro de la palabra."""
        self.substitutions.append(text)
        SUBSTITUTIONS.append(text)
        return f"$(…{len(SUBSTITUTIONS) - 1}…)"


def _read_balanced(cmd: str, i: int) -> tuple[str, int]:
    """Lee desde justo después de '$(' hasta el ')' que lo cierra. Devuelve (texto, índice)."""
    depth, start, quote = 1, i, None
    while i < len(cmd):
        c = cmd[i]
        if quote:
            if c == "\\" and quote == '"':
                i += 2
                continue
            if c == quote:
                quote = None
        elif c in "'\"":
            quote = c
        elif c == "\\":
            i += 2
            continue
        elif c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return cmd[start:i], i + 1
        i += 1
    return cmd[start:], i


def lex(cmd: str) -> Lexed:
    out = Lexed()
    word: list[str] = []
    in_word = False
    pending_heredocs: list[tuple[str, bool]] = []
    expect_heredoc_delim: bool | None = None  # None: no; True/False: si es <<- (quita tabuladores)
    i = 0

    def end_word():
        nonlocal word, in_word, expect_heredoc_delim
        if in_word:
            text = "".join(word)
            if expect_heredoc_delim is not None:
                pending_heredocs.append((text, expect_heredoc_delim))
                expect_heredoc_delim = None
            out.tokens.append(("w", text))
        word, in_word = [], False

    while i < len(cmd):
        c = cmd[i]
        if c in " \t":
            end_word()
            i += 1
            continue
        if c == "\\":
            if i + 1 < len(cmd) and cmd[i + 1] == "\n":
                i += 2
                continue
            if i + 1 < len(cmd):
                word.append(cmd[i + 1])
            in_word = True
            i += 2
            continue
        if c == "'":
            j = cmd.find("'", i + 1)
            j = len(cmd) if j == -1 else j
            word.append(cmd[i + 1:j])
            in_word = True
            i = j + 1
            continue
        if c == '"':
            i += 1
            while i < len(cmd) and cmd[i] != '"':
                if cmd[i] == "\\" and i + 1 < len(cmd) and cmd[i + 1] in '"\\$`':
                    word.append(cmd[i + 1])
                    i += 2
                    continue
                if cmd.startswith("$(", i):
                    text, i = _read_balanced(cmd, i + 2)
                    word.append(out.substitution(text))
                    continue
                if cmd[i] == "`":
                    j = cmd.find("`", i + 1)
                    j = len(cmd) if j == -1 else j
                    word.append(out.substitution(cmd[i + 1:j]))
                    i = j + 1
                    continue
                word.append(cmd[i])
                i += 1
            in_word = True
            i += 1
            continue
        if cmd.startswith("$(", i):
            text, i = _read_balanced(cmd, i + 2)
            word.append(out.substitution(text))
            in_word = True
            continue
        if c == "`":
            j = cmd.find("`", i + 1)
            j = len(cmd) if j == -1 else j
            word.append(out.substitution(cmd[i + 1:j]))
            in_word = True
            i = j + 1
            continue
        if c == "#" and not in_word:
            j = cmd.find("\n", i)
            i = len(cmd) if j == -1 else j
            continue
        op = next((o for o in OPERATORS if cmd.startswith(o, i)), None)
        if op:
            # "2>" o "2>&1": el número es un descriptor, no un argumento.
            if op[0] in "<>" and in_word and "".join(word).isdigit():
                word, in_word = [], False
            end_word()
            out.tokens.append(("op", op))
            i += len(op)
            if op in HEREDOCS:
                expect_heredoc_delim = op == "<<-"
            if op == "\n" and pending_heredocs:
                # El cuerpo de un heredoc es dato, no comandos: se salta hasta su delimitador.
                for delim, strip_tabs in pending_heredocs:
                    while i < len(cmd):
                        j = cmd.find("\n", i)
                        line = cmd[i:] if j == -1 else cmd[i:j]
                        i = len(cmd) if j == -1 else j + 1
                        if (line.lstrip("\t") if strip_tabs else line) == delim:
                            break
                pending_heredocs = []
            continue
        word.append(c)
        in_word = True
        i += 1
    end_word()
    return out


# --- Reglas -----------------------------------------------------------------------------------

ENV_EXAMPLES = {".env.example", ".env.sample", ".env.template", ".env.dist"}

GIT_READ_ONLY = {
    "status", "diff", "log", "show", "ls-files", "ls-tree", "rev-parse", "rev-list", "grep",
    "blame", "check-ignore", "shortlog", "describe", "cat-file", "merge-base", "remote",
    "ls-remote", "branch", "show-ref", "for-each-ref", "name-rev", "whatchanged", "count-objects",
}
GIT_BRANCH_WRITE_FLAGS = {"-d", "-D", "--delete", "-m", "-M", "--move", "-c", "-C", "--copy",
                          "-f", "--force", "-u", "--set-upstream-to", "--unset-upstream",
                          "--edit-description"}
BLOCKED_COMMANDS = {
    "shred": "borrar archivos", "dd": "escribir archivos", "chown": "cambiar propietarios", "sudo": "elevar privilegios", "su": "elevar privilegios",
    "apt": "instalar paquetes", "apt-get": "instalar paquetes", "brew": "instalar paquetes",
    "pip": "instalar paquetes", "pip3": "instalar paquetes", "pipx": "instalar paquetes",
    "npx": "descargar y ejecutar paquetes", "pnpx": "descargar y ejecutar paquetes",
    "bunx": "descargar y ejecutar paquetes", "printenv": "mostrar variables de entorno",
    "nc": "conexiones de red arbitrarias", "ncat": "conexiones de red arbitrarias",
    "socat": "conexiones de red arbitrarias", "ssh": "conexiones remotas", "scp": "copias remotas",
    "rsync": "copias de archivos", "ftp": "conexiones remotas", "telnet": "conexiones remotas",
}
# Comandos que escriben: se permiten si todas las rutas que tocan están en zona segura.
WRITERS_ALL_PATHS = {"rm", "rmdir", "mv", "touch", "mkdir", "truncate", "tee", "ln"}
WRITERS_LAST_PATH = {"cp", "install"}
PACKAGE_MANAGER_WRITES = {
    "npm": {"install", "i", "ci", "update", "uninstall", "remove", "publish", "link", "exec",
            "init", "dedupe", "prune"},
    "yarn": {"add", "install", "remove", "upgrade", "dlx", "publish"},
    "pnpm": {"add", "install", "i", "remove", "update", "dlx", "publish"},
}
GH_WRITE_WORDS = {"create", "edit", "comment", "close", "reopen", "merge", "delete", "review",
                  "ready", "lock", "unlock", "set", "upload", "dispatch", "rerun", "cancel", "fork",
                  "clone", "sync", "archive", "rename", "transfer", "enable", "disable", "develop",
                  "checkout", "add", "remove", "login", "logout", "run"}
DOCKER_BLOCKED = {"rm", "rmi", "prune", "push", "login", "logout", "exec", "cp", "commit", "tag",
                  "kill", "export", "import", "load", "attach"}
NETWORK_CLIENTS = {"curl", "wget", "http", "https", "xh"}
LOCAL_HOSTS = {"localhost", "127.0.0.1", "[::1]", "::1", "0.0.0.0"}
SHELL_KEYWORDS = {"do", "then", "else", "elif", "if", "while", "until", "!", "{", "}", "time",
                  "nohup", "nice", "command", "builtin", "exec"}
SHELLS = {"bash", "sh", "zsh", "dash"}


def deny(reason: str) -> None:
    print(f"Bloqueado por el harness de seguridad: {reason}. "
          "Los agentes security-* no modifican el proyecto, no leen secretos ni salen a la red "
          "fuera del entorno local; solo escriben en /tmp y security/private/ "
          "(skill security-audit, reglas de no daño).", file=sys.stderr)
    sys.exit(2)


def project_dir() -> str:
    return os.path.realpath(os.environ.get("CLAUDE_PROJECT_DIR") or os.getcwd())


# Directorio actual (lo cambia «cd») y variables asignadas dentro del propio comando, para resolver
# rutas como "$OUT/x" o archivos relativos tras «cd /tmp/...». None: directorio desconocido.
STATE: dict = {"cwd": None, "vars": {}}
SAFE_SUBSTITUTION = re.compile(r"\s*date(\s[^;|&<>`$]*)?")


def expand(word: str) -> str:
    """Sustituye $VAR y ${VAR} conocidas; deja las desconocidas tal cual (y la ruta no es segura)."""
    def value(m):
        name = m.group(1) or m.group(2)
        return STATE["vars"].get(name, m.group(0))
    return re.sub(r"\$\{([A-Za-z_][A-Za-z0-9_]*)\}|\$([A-Za-z_][A-Za-z0-9_]*)", value, word)


def is_safe_path(path: str) -> bool:
    """/tmp, /dev/null y similares, o security/private/ del proyecto (relativa o absoluta)."""
    path = expand(path)
    # Una sustitución dentro de una ruta solo se acepta si es «date ...» (no puede producir «..»).
    for ident in re.findall(r"\$\(…(\d+)…\)", path):
        if not SAFE_SUBSTITUTION.fullmatch(SUBSTITUTIONS[int(ident)]):
            return False
    path = re.sub(r"\$\(…\d+…\)", "x", path)
    if path in {"/dev/null", "/dev/stdout", "/dev/stderr"}:
        return True
    if ".." in path.split("/") or "$" in path or "`" in path:
        return False
    if not os.path.isabs(path):
        if STATE["cwd"] is None:
            return False
        path = os.path.join(STATE["cwd"], path)
    norm = os.path.normpath(path)
    if norm == "/tmp" or norm.startswith("/tmp/"):
        return True
    private = os.path.join(project_dir(), "security", "private")
    return norm == private or norm.startswith(private + os.sep)


def check_env_word(word: str) -> None:
    # Las URLs no cuentan: pedir /.env a un servidor local es una prueba legítima de exposición.
    if re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*://", word):
        return
    for part in re.split(r"[=:,]", word):
        name = part.rstrip("/").rsplit("/", 1)[-1]
        if re.fullmatch(r"\.env(\..+)?", name) and name not in ENV_EXAMPLES:
            deny(f"el comando menciona {name}, que puede contener secretos (para buscar texto "
                 "que diga «.env» en otros archivos, usa la herramienta Grep)")
    if re.search(r"/proc/[^/\s]+/environ", word):
        deny("leer variables de entorno de un proceso")


def host_of(url: str) -> str:
    m = re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*://(\[[^\]]+\]|[^/:?#@]+@)?(\[[^\]]+\]|[^/:?#]+)", url)
    return m.group(2).lower() if m else ""


def check_network(args: list[str]) -> None:
    for i, a in enumerate(args):
        if a in {"-o", "--output", "-O", "--output-document"} and i + 1 < len(args):
            if not is_safe_path(args[i + 1]) and args[i + 1] != "-":
                deny(f"guardar la descarga en {args[i + 1]} (solo /tmp o security/private/)")
        if re.match(r"^[a-zA-Z]+://", a):
            host = host_of(a)
        elif re.match(r"^[\w.-]+\.[a-zA-Z]{2,}(:\d+)?(/|$)", a) and (i == 0 or not args[i - 1]
                                                                      .startswith("-")):
            host = a.split("/")[0].split(":")[0].lower()
        else:
            continue
        # Un nombre sin puntos es un servicio de la red de Docker local.
        if host in LOCAL_HOSTS or re.fullmatch(r"[a-z0-9_-]+", host):
            continue
        deny(f"petición de red a {host}; solo se permiten destinos locales")


def record_assignments(words: list[str]) -> None:
    """Registra VAR=valor (solo las del principio, como hace el shell)."""
    for w in words:
        m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)=(.*)$", w, re.S)
        if not m:
            break
        STATE["vars"][m.group(1)] = expand(m.group(2))


def strip_prefixes(words: list[str]) -> list[str]:
    """Quita palabras clave del shell, asignaciones VAR=valor y envoltorios (env, xargs)."""
    i = 0
    while i < len(words):
        w = words[i]
        if w in SHELL_KEYWORDS or re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", w):
            i += 1
        elif w == "env" and i + 1 < len(words):
            i += 1
            while i < len(words) and words[i].startswith("-"):
                i += 1
        elif w in {"xargs", "timeout"}:
            i += 1
            while i < len(words) and (words[i].startswith("-") or
                                      (w == "timeout" and re.fullmatch(r"[\d.]+[smhd]?", words[i]))):
                i += 1
        else:
            break
    return words[i:]


def check_words(words: list[str]) -> None:
    if not words:
        return
    if words[0] in {"env", "set", "export", "declare", "typeset"} and \
            all(a.startswith("-") for a in words[1:]):
        deny("mostrar variables de entorno")
    record_assignments(words[1:] if words[0] in {"export", "declare", "typeset"} else words)
    words = strip_prefixes(words)
    if not words:
        return
    if words[0] == "cd":
        target = next((a for a in words[1:] if not a.startswith("-")), os.path.expanduser("~"))
        target = expand(target)
        if "$" in target or "`" in target or "…" in target:
            STATE["cwd"] = None
        elif os.path.isabs(target):
            STATE["cwd"] = os.path.normpath(target)
        elif STATE["cwd"] is not None:
            STATE["cwd"] = os.path.normpath(os.path.join(STATE["cwd"], target))
        return
    cmd = words[0].rsplit("/", 1)[-1]
    args = words[1:]
    paths = [a for a in args if not a.startswith("-")]

    if cmd in SHELLS and "-c" in args:
        idx = args.index("-c")
        if idx + 1 < len(args):
            check_command(args[idx + 1])
        return
    if cmd == "eval":
        check_command(" ".join(args))
        return
    if cmd in BLOCKED_COMMANDS:
        deny(f"«{cmd}» ({BLOCKED_COMMANDS[cmd]})")
    if cmd in WRITERS_ALL_PATHS and not all(is_safe_path(p) for p in paths):
        deny(f"«{cmd}» fuera de /tmp o security/private/")
    if cmd in {"chmod", "chown"} and not all(is_safe_path(p) for p in paths[1:]):
        deny(f"«{cmd}» fuera de /tmp o security/private/")
    if cmd in WRITERS_LAST_PATH and paths and not is_safe_path(paths[-1]):
        deny(f"«{cmd}» con destino fuera de /tmp o security/private/")
    if cmd in {"sed", "perl", "ruby"} and any(a == "--in-place" or re.fullmatch(r"-[a-zA-Z]*i.*", a)
                                              for a in args):
        deny("editar archivos en el lugar")
    if cmd == "find":
        if "-delete" in args or "-fprint" in args:
            deny("«find» que borra o escribe archivos")
        for flag in ("-exec", "-execdir", "-ok", "-okdir"):
            if flag in args:
                start = args.index(flag) + 1
                end = next((k for k in range(start, len(args)) if args[k] in {";", "+"}),
                           len(args))
                check_words(args[start:end])
    if cmd in PACKAGE_MANAGER_WRITES and args and args[0] in PACKAGE_MANAGER_WRITES[cmd]:
        deny(f"«{cmd} {args[0]}» modifica dependencias o ejecuta paquetes")
    if cmd == "npm" and args[:2] == ["audit", "fix"]:
        deny("«npm audit fix» modifica dependencias")

    if cmd == "git":
        rest = list(args)
        while rest and rest[0].startswith("-"):
            rest = rest[2:] if rest[0] in {"-C", "-c"} and len(rest) > 1 else rest[1:]
        sub = rest[0] if rest else ""
        rest = rest[1:]
        if sub not in GIT_READ_ONLY:
            deny(f"«git {sub}» (solo se permiten comandos de lectura de git)")
        if sub == "branch" and (any(a in GIT_BRANCH_WRITE_FLAGS for a in rest)
                                or any(not a.startswith("-") for a in rest)):
            deny("«git branch» que crea o modifica ramas")
        if sub == "remote" and any(a in {"add", "remove", "rm", "rename", "set-url", "prune",
                                         "set-head", "set-branches", "update"} for a in rest):
            deny("«git remote» que modifica remotos")
        if sub in {"diff", "log", "show"} and any(a.startswith("--output") for a in rest):
            deny(f"«git {sub} --output» escribe archivos")

    if cmd == "gh":
        if any(a in GH_WRITE_WORDS for a in args[:3]):
            deny("comando de gh que modifica o publica")
        if args and args[0] == "api":
            for k, a in enumerate(args):
                method = None
                if a in {"-X", "--method"} and k + 1 < len(args):
                    method = args[k + 1]
                elif a.startswith("--method="):
                    method = a.split("=", 1)[1]
                elif a.startswith("-X") and len(a) > 2:
                    method = a[2:]
                if method is not None and method.upper() != "GET":
                    deny("gh api con un método distinto de GET")
                if a in {"-f", "-F", "--field", "--raw-field", "--input"} or \
                        a.startswith(("--field=", "--raw-field=", "--input=")):
                    deny("gh api con cuerpo (envía datos)")

    if cmd in {"docker", "podman"}:
        verbs = [a for a in args if not a.startswith("-")]
        if any(v in DOCKER_BLOCKED for v in verbs[:3]):
            deny("comando de Docker que borra, publica o entra en contenedores")
        if verbs[:1] == ["compose"] and "down" in verbs and \
                any(a in {"-v", "--volumes", "--rmi"} for a in args):
            deny("«docker compose down» que borra volúmenes o imágenes")
        env_file_null = any(a == "--env-file" and k + 1 < len(args) and args[k + 1] == "/dev/null"
                            for k, a in enumerate(args)) or "--env-file=/dev/null" in args
        if verbs[:1] == ["compose"] and "config" in verbs and not env_file_null and not any(
                a in {"--services", "--volumes", "--networks", "--images", "-q", "--quiet"}
                for a in args):
            deny("«docker compose config» muestra los valores de las variables de entorno "
                 "(usa --services, --networks, --quiet o --env-file /dev/null con valores simulados)")
        if "inspect" in verbs[:2] and (any("Env" in a for a in args) or not any(
                a.startswith(("-f", "--format")) for a in args)):
            deny("«docker inspect» puede mostrar variables de entorno; usa --format sin .Config.Env")

    if cmd in NETWORK_CLIENTS:
        check_network(args)


def check_command(command: str) -> None:
    lexed = lex(command)
    words: list[str] = []
    tokens = lexed.tokens
    k = 0
    while k < len(tokens):
        kind, value = tokens[k]
        if kind == "w":
            check_env_word(value)
            words.append(value)
        elif value in SEPARATORS:
            check_words(words)
            words = []
        elif value in OUTPUT_REDIRECTIONS or value == ">&":
            if k + 1 < len(tokens) and tokens[k + 1][0] == "w":
                target = tokens[k + 1][1]
                check_env_word(target)
                is_fd = value == ">&" and re.fullmatch(r"\d+-?|-", target)
                if not is_fd and not is_safe_path(target):
                    deny(f"escribir en {target} (solo se permite /tmp, /dev/null o security/private/)")
                k += 1
        elif value in INPUT_REDIRECTIONS or value in HEREDOCS:
            if k + 1 < len(tokens) and tokens[k + 1][0] == "w":
                check_env_word(tokens[k + 1][1])
                k += 1
        k += 1
    check_words(words)
    for text in lexed.substitutions:
        check_command(text)



def main() -> None:
    try:
        data = json.load(sys.stdin)
    except json.JSONDecodeError:
        deny("no se pudo leer la entrada del hook")
    if data.get("tool_name") != "Bash":
        sys.exit(0)
    command = (data.get("tool_input") or {}).get("command", "")
    cwd = data.get("cwd") or os.environ.get("CLAUDE_PROJECT_DIR")
    STATE["cwd"] = os.path.realpath(cwd) if cwd else None
    check_command(command)
    sys.exit(0)


if __name__ == "__main__":
    main()
