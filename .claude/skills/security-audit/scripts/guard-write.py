#!/usr/bin/env python3
"""Hook PreToolUse (Write, Edit, NotebookEdit) de los agentes security-* que escriben.

Solo permite escribir en security/private/ (fuera de git) y en security/profile.md (el único
archivo versionado del harness, sin vulnerabilidades). Devuelve 2 con el motivo en stderr para
bloquear y 0 para dejar seguir el flujo normal de permisos.
"""
import json
import os
import sys


def deny(reason: str) -> None:
    print(f"Bloqueado por el harness de seguridad: {reason}. Los agentes security-* solo escriben "
          "en security/private/ y en security/profile.md.", file=sys.stderr)
    sys.exit(2)


def main() -> None:
    try:
        data = json.load(sys.stdin)
    except json.JSONDecodeError:
        deny("no se pudo leer la entrada del hook")
    tool_input = data.get("tool_input") or {}
    path = tool_input.get("file_path") or tool_input.get("notebook_path") or ""
    if not path:
        deny("no se indicó la ruta del archivo")
    root = os.environ.get("CLAUDE_PROJECT_DIR") or data.get("cwd") or os.getcwd()
    root = os.path.realpath(root)
    target = os.path.realpath(path if os.path.isabs(path) else os.path.join(root, path))
    private = os.path.join(root, "security", "private")
    profile = os.path.join(root, "security", "profile.md")
    if target == profile or target.startswith(private + os.sep):
        sys.exit(0)
    deny(f"escribir en {os.path.relpath(target, root)}")


if __name__ == "__main__":
    main()
