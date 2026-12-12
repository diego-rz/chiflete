#!/usr/bin/env python3
"""Estado persistente del flujo SDD: aprobaciones, rondas, veredictos y pruebas protegidas.

Uso:
  sdd_state.py status [funcionalidad] [--json]
  sdd_state.py check-tests [funcionalidad]           falla si cambió una prueba protegida
  sdd_state.py unlock <archivo> --reason "<motivo>"  libera una prueba protegida
  sdd_state.py approve <spec|plan|pr|rondas>         SOLO PARA EL USUARIO, a mano

Se guarda en .sdd/state/<funcionalidad>.json (ignorado por git). Lo escriben los hooks
(sdd_hooks.py): las aprobaciones salen de la respuesta real del usuario, no de lo que diga un agente.
"""
import argparse
import contextlib
import datetime
import fcntl
import hashlib
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True  # un __pycache__ cambiaría la huella del árbol
from sdd_common import config, digest, fail, feature_dir, root

GATES = ("spec", "plan", "pr")


def git(base: Path, *args: str, env: dict | None = None) -> str:
    r = subprocess.run(["git", *args], cwd=base, capture_output=True, text=True,
                       env={**os.environ, **(env or {})})
    if r.returncode:
        raise RuntimeError(f"git {args[0]}: {r.stderr.strip()}")
    return r.stdout.strip()


def tree(base: Path) -> str:
    """Huella de todo el árbol de trabajo (con archivos nuevos, sin ignorados). No toca el índice."""
    with tempfile.TemporaryDirectory() as tmp:
        env = {"GIT_INDEX_FILE": os.path.join(tmp, "index")}
        git(base, "read-tree", "HEAD", env=env)
        git(base, "add", "-A", env=env)
        return git(base, "write-tree", env=env)


def file_hash(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest() if path.is_file() else "(no existe)"


def state_path(base: Path, feature: Path) -> Path:
    return base / ".sdd/state" / f"{feature.name}.json"


def load(base: Path, feature: Path) -> dict:
    try:
        state = json.loads(state_path(base, feature).read_text("utf-8"))
    except FileNotFoundError:
        state = {}
    for key, empty in (("approvals", {}), ("rounds", {}), ("reviews", {}), ("locked_tests", {}),
                       ("agents", {}), ("history", [])):
        state.setdefault(key, empty)
    return state


@contextlib.contextmanager
def edit(base: Path, feature: Path):
    """Lee, deja modificar y guarda, con bloqueo: los revisores pueden terminar a la vez."""
    path = state_path(base, feature)
    path.parent.mkdir(parents=True, exist_ok=True)
    (path.parent / ".gitignore").write_text("*\n")  # si no, cambiaría la huella de tree()
    with open(path.with_suffix(".lock"), "w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        state = load(base, feature)
        yield state
        tmp = path.with_suffix(".tmp")
        tmp.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n", "utf-8")
        tmp.replace(path)


def log(state: dict, event: str, **extra) -> None:
    now = datetime.datetime.now().astimezone().isoformat(timespec="seconds")
    state["history"].append({"at": now, "event": event, **extra})


def gate_digest(base: Path, feature: Path, gate: str) -> str:
    # Publicar se aprueba para un commit concreto.
    return git(base, "rev-parse", "HEAD") if gate == "pr" else digest(feature, gate)


def approve(base: Path, feature: Path, gate: str, source: str) -> None:
    with edit(base, feature) as state:
        if gate == "rondas":
            state["rounds"] = {}
        else:
            state["approvals"][gate] = gate_digest(base, feature, gate)
        log(state, "aprobado", gate=gate, source=source)


def gate_status(base: Path, feature: Path, gate: str) -> str:
    saved = load(base, feature)["approvals"].get(gate)
    if not saved:
        return "pendiente"
    return "aprobado" if saved == gate_digest(base, feature, gate) else "caducado"


def changed_tests(base: Path, feature: Path) -> list[str]:
    locked = load(base, feature)["locked_tests"]
    return [f for f, h in locked.items() if file_hash(base / f) != h]


def show(base: Path, feature: Path, as_json: bool) -> None:
    state, cfg = load(base, feature), config(base)
    current = tree(base)
    info = {
        "feature": feature.name,
        "branch": git(base, "branch", "--show-current"),
        "autonomy": cfg.get("autonomy", "standard"),
        "artifacts": [n for n in ("spec.md", "plan.md", "tasks.md") if (feature / n).is_file()],
        "approvals": {g: gate_status(base, feature, g) for g in GATES},
        "rounds": state["rounds"],
        "max_rounds": cfg.get("max_review_rounds", 2),
        "reviews": {r: v["verdict"] + ("" if v["tree"] == current else " (el código cambió después)")
                    for r, v in state["reviews"].items()},
        "locked_tests": sorted(state["locked_tests"]),
        "changed_tests": changed_tests(base, feature),
    }
    tasks = (feature / "tasks.md").read_text("utf-8") if "tasks.md" in info["artifacts"] else ""
    lines, phase, phases = tasks.splitlines(), None, []
    for line in lines:
        if line.startswith("## "):
            phase = [line[3:].strip(), 0, 0]
            phases.append(phase)
        elif phase and line.startswith(("- [ ] T", "- [x] T", "- [X] T")):
            phase[2] += 1
            phase[1] += line[3] != " "
    info["phases"] = [{"name": n, "done": d, "total": t} for n, d, t in phases if t]
    if as_json:
        print(json.dumps(info, ensure_ascii=False, indent=2))
        return
    print(f"Funcionalidad: {info['feature']}   Rama: {info['branch']}   Autonomía: {info['autonomy']}")
    print("Artefactos: " + (", ".join(info["artifacts"]) or "ninguno"))
    print("Aprobaciones: " + ", ".join(f"{g}={s}" for g, s in info["approvals"].items()))
    for p in info["phases"]:
        print(f"  [{p['done']}/{p['total']}] {p['name']}")
    for r, v in info["reviews"].items():
        print(f"Último veredicto de {r}: {v}")
    for r, n in info["rounds"].items():
        print(f"Rechazos seguidos de {r}: {n} (máximo {info['max_rounds']} rondas de corrección)")
    print(f"Pruebas protegidas: {len(info['locked_tests'])}")
    if info["changed_tests"]:
        print("ATENCIÓN, pruebas protegidas modificadas: " + ", ".join(info["changed_tests"]))


def main() -> None:
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("status")
    p.add_argument("feature", nargs="?")
    p.add_argument("--json", action="store_true")
    p = sub.add_parser("check-tests")
    p.add_argument("feature", nargs="?")
    p = sub.add_parser("unlock")
    p.add_argument("file")
    p.add_argument("--reason", required=True)
    p = sub.add_parser("approve")
    p.add_argument("gate", choices=[*GATES, "rondas"])
    args = ap.parse_args()
    base = root()
    feature = feature_dir(base, getattr(args, "feature", None))
    if not feature:
        fail("No hay funcionalidad activa (.specify/feature.json) o no existe la indicada.", 2)
    if args.cmd == "status":
        show(base, feature, args.json)
    elif args.cmd == "check-tests":
        changed = changed_tests(base, feature)
        if changed:
            fail("Pruebas protegidas modificadas: " + ", ".join(changed))
        print("Las pruebas protegidas no cambiaron.")
    elif args.cmd == "unlock":
        with edit(base, feature) as state:
            if args.file not in state["locked_tests"]:
                fail(f"{args.file} no está protegido.")
            del state["locked_tests"][args.file]
            log(state, "prueba liberada", file=args.file, reason=args.reason)
        print(f"Liberado: {args.file}")
    else:
        approve(base, feature, args.gate, "manual")
        print(f"Aprobado: {args.gate} ({feature.name})")


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as e:
        fail(str(e), 2)
