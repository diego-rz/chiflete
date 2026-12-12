"""Funciones compartidas por los scripts y hooks del harness SDD. Solo biblioteca estándar."""
import hashlib
import json
import os
import re
import sys
import tomllib
from pathlib import Path

CONFIG = ".sdd/config.toml"


def root(data: dict | None = None) -> Path:
    """Raíz del proyecto: CLAUDE_PROJECT_DIR o el primer directorio superior con .sdd o .git."""
    if os.environ.get("CLAUDE_PROJECT_DIR"):
        return Path(os.environ["CLAUDE_PROJECT_DIR"]).resolve()
    start = Path((data or {}).get("cwd") or os.getcwd()).resolve()
    for p in (start, *start.parents):
        if (p / CONFIG).is_file() or (p / ".git").exists():
            return p
    return start


def config(base: Path) -> dict:
    path = base / CONFIG
    if not path.is_file():
        return {}
    with path.open("rb") as f:
        return tomllib.load(f)


def glob_regex(pattern: str) -> re.Pattern:
    """Glob con «**» (cualquier profundidad, también ninguna) y «*» (sin cruzar «/»)."""
    out, i = "", 0
    while i < len(pattern):
        if pattern.startswith("**/", i):
            out, i = out + "(?:.*/)?", i + 3
        elif pattern.startswith("**", i):
            out, i = out + ".*", i + 2
        elif pattern[i] == "*":
            out, i = out + "[^/]*", i + 1
        elif pattern[i] == "?":
            out, i = out + "[^/]", i + 1
        else:
            out, i = out + re.escape(pattern[i]), i + 1
    return re.compile(out)


def matches(rel: str, patterns) -> bool:
    return any(glob_regex(p).fullmatch(rel) for p in patterns)


def feature_dir(base: Path, name: str | None = None) -> Path | None:
    """Carpeta de la funcionalidad indicada (nombre o número) o de la activa en Spec Kit."""
    specs = base / config(base).get("specs_dir", "specs")
    if name:
        found = [specs / name] if (specs / name).is_dir() else sorted(specs.glob(f"{name}-*"))
        return found[0] if len(found) == 1 else None
    try:
        active = json.loads((base / ".specify/feature.json").read_text())["feature_directory"]
    except (OSError, ValueError, KeyError):
        return None
    path = Path(active)
    path = path if path.is_absolute() else base / path
    return path if path.is_dir() else None


def digest(feature: Path, gate: str) -> str:
    """Huella de lo que se aprueba. Marcar tareas como hechas no la cambia."""
    names = {"spec": ["spec.md"], "plan": ["spec.md", "plan.md", "tasks.md"]}.get(gate, [])
    h = hashlib.sha256()
    for n in names:
        f = feature / n
        text = f.read_text(encoding="utf-8") if f.is_file() else "(no existe)"
        if n == "tasks.md":
            text = re.sub(r"^(\s*- )\[[xX]\]", r"\1[ ]", text, flags=re.M)
        h.update(f"{n}\0{text}\0".encode())
    return h.hexdigest()


def fail(message: str, code: int = 1):
    print(message, file=sys.stderr)
    sys.exit(code)
