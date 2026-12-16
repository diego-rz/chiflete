#!/usr/bin/env python3
"""Matriz de trazabilidad requisito → tareas → pruebas de una funcionalidad.

Uso: sdd_trace.py [funcionalidad] [--stage tasks|tests] [--json]

  --stage tasks   falla (1) si algún FR no tiene tarea
  --stage tests   falla (1) si, además, algún FR no tiene una prueba que lo cite
  sin --stage     solo informa

Una prueba cita un requisito nombrando en la misma línea el número de la funcionalidad y el ID, p. ej.
«(004, FR-014)»: los ID se repiten entre funcionalidades. Los FR que no se pueden probar de forma
automática se declaran en tasks.md con su motivo:  «Sin prueba automática: FR-031 (motivo)».
Los criterios de éxito (SC) se informan, pero no bloquean. Sale con 2 si no puede analizar.
"""
import argparse
import json
import re
import subprocess
import sys

sys.dont_write_bytecode = True  # un __pycache__ cambiaría la huella del árbol
from sdd_common import config, fail, feature_dir, matches, root

ID = r"(?:FR|SC)-\d{3}[a-z]?"
DEFINITION = re.compile(rf"^\s*[-*]\s+\*\*({ID})\*\*", re.M)
RANGE = re.compile(rf"({ID})\s*(?:a|al|to|–|—|-|\.\.)\s*({ID})")


def ids_in(text: str, known: list[str]) -> set[str]:
    """IDs citados; «FR-001 a FR-004» incluye todos los definidos entre ambos."""
    found = set(re.findall(rf"\b{ID}(?![\w])", text))
    for a, b in RANGE.findall(text):
        if a in known and b in known and a[:2] == b[:2]:
            found |= set(known[known.index(a):known.index(b) + 1])
    return found & set(known)


def task_blocks(text: str) -> dict[str, str]:
    """Texto de cada tarea, con sus líneas sangradas, por ID."""
    blocks, current = {}, None
    for line in text.splitlines():
        m = re.match(r"^- \[[ xX]\]\s+(T\d+[a-z]?)\b", line)
        if m:
            current = m.group(1)
            blocks[current] = line
        elif line.strip() and not line.startswith((" ", "\t")):
            current = None
        elif current:
            blocks[current] += "\n" + line
    return blocks


def project_files(base) -> list[str]:
    """Archivos versionados y nuevos no ignorados."""
    r = subprocess.run(["git", "ls-files", "-co", "--exclude-standard"], cwd=base,
                       capture_output=True, text=True)
    if r.returncode:
        fail("No se pudieron listar los archivos con git.", 2)
    return r.stdout.splitlines()


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("feature", nargs="?")
    ap.add_argument("--stage", choices=["tasks", "tests"])
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args()
    base = root()
    feature = feature_dir(base, args.feature)
    if not feature or not (feature / "spec.md").is_file():
        fail("No encuentro la funcionalidad o su spec.md.", 2)
    number = re.match(r"\d+", feature.name)
    if not number:
        fail(f"La carpeta {feature.name} no empieza por un número.", 2)

    known = list(dict.fromkeys(DEFINITION.findall((feature / "spec.md").read_text("utf-8"))))
    if not any(i.startswith("FR") for i in known):
        fail("spec.md no define requisitos con el formato «- **FR-001**: ...».", 2)
    tasks_text = (feature / "tasks.md").read_text("utf-8") if (feature / "tasks.md").is_file() else ""
    rows = {i: {"tasks": [], "tests": [], "exempt": False} for i in known}
    for task, text in task_blocks(tasks_text).items():
        for i in ids_in(text, known):
            rows[i]["tasks"].append(task)
    for line in tasks_text.splitlines():
        m = re.match(r"^[\s>*-]*\**Sin prueba automática\**:\**\s*(.+)", line, re.I)
        if m:
            # Sin motivo entre paréntesis no hay exención.
            for i, reason in re.findall(rf"({ID})\s*\(([^)]+)\)", m.group(1)):
                if i in rows and reason.strip():
                    rows[i]["exempt"] = True

    patterns = config(base).get("paths", {}).get("tests", [])
    cite = re.compile(rf"(?<![\w-]){number.group()}(?![\w])")
    for rel in project_files(base):
        if not matches(rel, patterns):
            continue
        try:
            text = (base / rel).read_text("utf-8")
        except (OSError, UnicodeDecodeError):
            continue
        for line in text.splitlines():
            if cite.search(line):
                for i in ids_in(line, known):
                    if rel not in rows[i]["tests"]:
                        rows[i]["tests"].append(rel)

    no_task = [i for i in known if not rows[i]["tasks"]]
    no_test = [i for i in known if not rows[i]["tests"] and not rows[i]["exempt"]]
    if args.json:
        print(json.dumps({"feature": feature.name, "rows": rows, "without_task": no_task,
                          "without_test": no_test}, ensure_ascii=False, indent=2))
    else:
        print(f"# Trazabilidad de {feature.name}\n\n| Requisito | Tareas | Pruebas |\n|---|---|---|")
        for i, r in rows.items():
            tests = ", ".join(r["tests"]) or ("exento" if r["exempt"] else "—")
            print(f"| {i} | {', '.join(r['tasks']) or '—'} | {tests} |")
        print(f"\nSin tarea: {', '.join(no_task) or 'ninguno'}")
        print(f"Sin prueba: {', '.join(no_test) or 'ninguno'}")
    blocking = []
    if args.stage:
        blocking += [i for i in no_task if i.startswith("FR")]
    if args.stage == "tests":
        blocking += [i for i in no_test if i.startswith("FR")]
    if blocking:
        fail("BLOQUEANTE, requisitos sin cubrir: " + ", ".join(dict.fromkeys(blocking)))


if __name__ == "__main__":
    main()
