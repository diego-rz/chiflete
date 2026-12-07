#!/usr/bin/env python3
"""Hook PreToolUse (Bash) de los agentes security-*.

Bloquea los comandos que contradicen las reglas de no daño del skill security-audit: modificar el
repositorio o su historial, leer secretos, publicar información, instalar paquetes y hacer
peticiones de red a destinos que no sean locales.

Es una barrera de defensa en profundidad basada en patrones, no un sandbox: el agente tiene además
instrucciones explícitas. Devuelve 2 con el motivo en stderr para bloquear (Claude Code lo muestra
al agente como motivo del rechazo) y 0 para dejar seguir el flujo normal de permisos.
"""
import json
import re
import shlex
import sys

# Archivos de entorno de ejemplo que sí pueden leerse.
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
    "rm": "borrar archivos", "rmdir": "borrar directorios", "mv": "mover archivos",
    "shred": "borrar archivos", "truncate": "modificar archivos", "dd": "escribir archivos",
    "chmod": "cambiar permisos", "chown": "cambiar propietarios", "ln": "crear enlaces",
    "sudo": "elevar privilegios", "su": "elevar privilegios",
    "apt": "instalar paquetes", "apt-get": "instalar paquetes", "brew": "instalar paquetes",
    "pip": "instalar paquetes", "pip3": "instalar paquetes", "pipx": "instalar paquetes",
    "npx": "descargar y ejecutar paquetes", "pnpx": "descargar y ejecutar paquetes",
    "bunx": "descargar y ejecutar paquetes", "printenv": "mostrar variables de entorno",
    "nc": "conexiones de red arbitrarias", "ncat": "conexiones de red arbitrarias",
    "socat": "conexiones de red arbitrarias", "ssh": "conexiones remotas", "scp": "copias remotas",
    "rsync": "copias de archivos", "ftp": "conexiones remotas", "telnet": "conexiones remotas",
}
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
ALLOWED_REDIRECT_PREFIXES = ("/dev/null", "/dev/stdout", "/dev/stderr", "/tmp/",
                             "security/private/", "./security/private/")


def deny(reason: str) -> None:
    print(f"Bloqueado por el harness de seguridad: {reason}. "
          "Los agentes security-* no modifican el proyecto, no leen secretos ni salen a la red "
          "fuera del entorno local (skill security-audit, reglas de no daño).", file=sys.stderr)
    sys.exit(2)


def split_segments(command: str) -> list[str]:
    """Separa el comando en subcomandos por ;, &&, ||, | y saltos de línea, y abre $(...) y `...`."""
    inner = re.findall(r"\$\(([^()]*)\)|`([^`]*)`", command)
    parts = [command] + [a or b for a, b in inner]
    segments = []
    for part in parts:
        segments.extend(s.strip() for s in re.split(r"\|\||&&|[;|\n&]", part) if s.strip())
    return segments


def tokens_of(segment: str) -> list[str]:
    try:
        return shlex.split(segment, comments=True)
    except ValueError:
        return segment.split()


def strip_prefixes(tokens: list[str]) -> list[str]:
    """Quita asignaciones VAR=valor y envoltorios como env, time, nice, xargs, bash -c."""
    i = 0
    while i < len(tokens):
        t = tokens[i]
        if re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", t) or t in {"env", "time", "nice", "nohup",
                                                             "command", "builtin", "exec"}:
            i += 1
            continue
        if t == "xargs":
            i += 1
            while i < len(tokens) and tokens[i].startswith("-"):
                i += 1
            continue
        break
    return tokens[i:]


def check_env_files(command: str) -> None:
    # Las URLs no cuentan: pedir /.env a un servidor local es una prueba legítima de exposición.
    without_urls = re.sub(r"[a-zA-Z][a-zA-Z0-9+.-]*://\S+", " ", command)
    for match in re.finditer(r"(?<![\w.-])\.env(?:\.[\w.-]+)?(?![\w-])", without_urls):
        if match.group(0) not in ENV_EXAMPLES:
            deny(f"el comando menciona {match.group(0)}, que puede contener secretos")
    if re.search(r"/proc/[^/\s]+/environ", command):
        deny("leer variables de entorno de un proceso")


def check_redirections(command: str) -> None:
    for match in re.finditer(r"(?<![0-9&<>])(?:[0-9]?>{1,2}|&>{1,2})\s*([^\s;&|)]+)", command):
        target = match.group(1)
        if target.startswith("&"):
            continue
        if not target.startswith(ALLOWED_REDIRECT_PREFIXES) and "/security/private/" not in target:
            deny(f"escribir en {target} (solo se permite /tmp, /dev/null o security/private/)")


def host_of(url: str) -> str:
    m = re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*://(\[[^\]]+\]|[^/:?#@]+@)?(\[[^\]]+\]|[^/:?#]+)", url)
    return m.group(2).lower() if m else ""


def check_network(tokens: list[str]) -> None:
    for t in tokens[1:]:
        if re.match(r"^[a-zA-Z]+://", t):
            host = host_of(t)
        elif re.match(r"^[\w.-]+\.[a-zA-Z]{2,}(:\d+)?(/|$)", t):
            host = t.split("/")[0].split(":")[0].lower()
        else:
            continue
        # Un nombre sin puntos es un servicio de la red de Docker local.
        if host in LOCAL_HOSTS or re.fullmatch(r"[a-z0-9_-]+", host):
            continue
        deny(f"petición de red a {host}; solo se permiten destinos locales")


def check_segment(segment: str) -> None:
    raw = tokens_of(segment)
    if raw and raw[0] in {"env", "set", "export", "declare", "typeset"} and \
            all(a.startswith("-") for a in raw[1:]):
        deny("mostrar variables de entorno")
    tokens = strip_prefixes(raw)
    if not tokens:
        return
    cmd = tokens[0].rsplit("/", 1)[-1]
    args = tokens[1:]

    if cmd in {"bash", "sh", "zsh", "dash"} and "-c" in args:
        idx = args.index("-c")
        if idx + 1 < len(args):
            check_command(args[idx + 1])
        return
    if cmd in BLOCKED_COMMANDS:
        deny(f"«{cmd}» ({BLOCKED_COMMANDS[cmd]})")
    if cmd in {"sed", "perl", "ruby"} and any(a == "-i" or a.startswith("-i") or a == "--in-place"
                                              for a in args):
        deny("editar archivos en el lugar")
    if cmd == "tee" and any(not a.startswith("-") and not a.startswith(ALLOWED_REDIRECT_PREFIXES)
                            and "/security/private/" not in a for a in args):
        deny("escribir archivos con tee fuera de security/private/")
    if cmd in {"cp", "install", "touch", "mkdir"}:
        dests = [a for a in args if not a.startswith("-")]
        if dests and not all(d.startswith(ALLOWED_REDIRECT_PREFIXES) or "/security/private/" in d
                             for d in dests[-1:]):
            deny(f"«{cmd}» fuera de /tmp o security/private/")
    if cmd in PACKAGE_MANAGER_WRITES and args and args[0] in PACKAGE_MANAGER_WRITES[cmd]:
        deny(f"«{cmd} {args[0]}» modifica dependencias o ejecuta paquetes")
    if cmd == "npm" and args[:2] == ["audit", "fix"]:
        deny("«npm audit fix» modifica dependencias")

    if cmd == "git":
        sub_args = [a for a in args]
        while sub_args and sub_args[0].startswith("-"):
            # git -C <dir> / -c clave=valor
            if sub_args[0] in {"-C", "-c"} and len(sub_args) > 1:
                sub_args = sub_args[2:]
            else:
                sub_args = sub_args[1:]
        sub = sub_args[0] if sub_args else ""
        if sub not in GIT_READ_ONLY:
            deny(f"«git {sub}» (solo se permiten comandos de lectura de git)")
        rest = sub_args[1:]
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
            method_flags = {"-X", "--method"}
            for i, a in enumerate(args):
                if a in method_flags and i + 1 < len(args) and args[i + 1].upper() != "GET":
                    deny("gh api con un método distinto de GET")
                if a.startswith(("-X", "--method=")) and a not in method_flags \
                        and not a.upper().endswith("GET"):
                    deny("gh api con un método distinto de GET")
                if a in {"-f", "-F", "--field", "--raw-field", "--input"} or \
                        a.startswith(("--field=", "--raw-field=", "--input=")):
                    deny("gh api con cuerpo (envía datos)")

    if cmd in {"docker", "podman"}:
        words = [a for a in args if not a.startswith("-")]
        if any(w in DOCKER_BLOCKED for w in words[:3]):
            deny("comando de Docker que borra, publica o entra en contenedores")
        if "compose" in words[:1] and "down" in words and any(a in {"-v", "--volumes", "--rmi"}
                                                             for a in args):
            deny("«docker compose down» que borra volúmenes o imágenes")
        if "compose" in words[:1] and "config" in words and not any(
                a in {"--services", "--volumes", "--networks", "--images", "-q", "--quiet"}
                for a in args):
            deny("«docker compose config» muestra los valores de las variables de entorno "
                 "(usa --services, --networks o --quiet)")
        if "inspect" in words[:2] and ("Env" in segment or not any(
                a.startswith(("-f", "--format")) for a in args)):
            deny("«docker inspect» puede mostrar variables de entorno; usa --format sin .Config.Env")

    if cmd in NETWORK_CLIENTS:
        check_network(tokens)


def check_command(command: str) -> None:
    check_env_files(command)
    check_redirections(command)
    for segment in split_segments(command):
        check_segment(segment)


def main() -> None:
    try:
        data = json.load(sys.stdin)
    except json.JSONDecodeError:
        deny("no se pudo leer la entrada del hook")
    if data.get("tool_name") != "Bash":
        sys.exit(0)
    command = (data.get("tool_input") or {}).get("command", "")
    check_command(command)
    sys.exit(0)


if __name__ == "__main__":
    main()
