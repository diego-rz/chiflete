"""Pruebas del harness SDD:  python3 -B -m unittest discover .claude/skills/sdd-workflow/tests"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent.parent / "scripts"
CONFIG = """
autonomy = "standard"
main_branch = "main"
max_review_rounds = 2
[paths]
generated = ["gen/**"]
tests = ["tests/**"]
"""
OK, REJECT = "VEREDICTO: APROBADO\n", "VEREDICTO: CAMBIOS REQUERIDOS\nB1. x\n"


class Harness(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(dir=Path.home() if sys.platform == "darwin" else None)
        self.addCleanup(tmp.cleanup)
        self.base = Path(tmp.name).resolve()
        self.put(".sdd/config.toml", CONFIG)
        self.put(".specify/feature.json", '{"feature_directory": "specs/001-x"}')
        self.put("specs/001-x/spec.md", "- **FR-001**: a\n- **FR-002**: b\n- **SC-001**: c\n")
        self.put("specs/001-x/plan.md", "plan\n")
        self.put("specs/001-x/tasks.md", "## Fase 1\n\n- [ ] T001 hacer FR-001 a FR-002\n")
        self.put("src/a.txt", "a\n")
        for args in (["init", "-q", "-b", "main"], ["config", "user.email", "t@example.com"],
                     ["config", "user.name", "t"], ["add", "-A"], ["commit", "-qm", "x"],
                     ["switch", "-qc", "001-x"]):
            subprocess.run(["git", *args], cwd=self.base, check=True)

    def put(self, rel, text):
        path = self.base / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    def script(self, name, *args, stdin=None):
        return subprocess.run([sys.executable, "-B", SCRIPTS / name, *args], cwd=self.base,
                              input=stdin, capture_output=True, text=True,
                              env={**os.environ, "CLAUDE_PROJECT_DIR": str(self.base)})

    def hook(self, role, event="PreToolUse", tool=None, ti=None, **extra):
        data = {"hook_event_name": event, "agent_type": role, "tool_name": tool,
                "tool_input": ti or {}, "cwd": str(self.base), "agent_id": f"id-{role}", **extra}
        return self.script("sdd_hooks.py", stdin=json.dumps(data))

    def allowed(self, r):
        self.assertEqual(r.returncode, 0, r.stderr)

    def denied(self, r, text=""):
        self.assertEqual(r.returncode, 2, "debía bloquearse")
        self.assertNotIn("error interno", r.stderr)
        self.assertIn(text, r.stderr)

    def bash(self, role, cmd):
        return self.hook(role, tool="Bash", ti={"command": cmd})

    def write(self, role, rel):
        return self.hook(role, tool="Write", ti={"file_path": str(self.base / rel)})

    def launch(self, target):
        return self.hook("sdd-lead", tool="Agent", ti={"subagent_type": target, "prompt": "x"})

    def stop(self, role, message=""):
        return self.hook(role, "SubagentStop", last_assistant_message=message)

    def answer(self, header, label, role="sdd-lead"):
        self.allowed(self.hook(role, "PostToolUse", "AskUserQuestion", tool_response={
            "questions": [{"header": header, "question": "¿Ok?"}], "answers": {"¿Ok?": label}}))

    def test_otros_agentes_no_se_tocan(self):
        for role in ("implementer", "security-lead", None):
            self.allowed(self.bash(role, "git push --force"))

    def test_escritura_por_rol(self):
        self.allowed(self.write("sdd-analyst", "specs/001-x/spec.md"))
        self.denied(self.write("sdd-analyst", "src/a.txt"))
        self.allowed(self.write("sdd-architect", "docs/adr/0001.md"))
        self.allowed(self.write("sdd-test-designer", "tests/a_test.py"))
        self.denied(self.write("sdd-test-designer", "src/a.txt"))
        self.allowed(self.write("sdd-implementer", "src/a.txt"))
        self.allowed(self.write("sdd-implementer", "specs/001-x/tasks.md"))
        for rel in ("specs/001-x/spec.md", "gen/a.ts", ".sdd/state/001-x.json",
                    ".claude/settings.json", "/etc/fuera.txt"):
            self.denied(self.write("sdd-implementer", rel))
        self.denied(self.write("plugin:sdd-code-reviewer", "src/a.txt"))

    def test_escritura_por_bash(self):
        r = "sdd-code-reviewer"
        for cmd in ("echo x > src/a.txt", "cd src && rm a.txt", "sed -i s/a/b/ src/a.txt",
                    "bash -c 'rm src/a.txt'", "echo \"$(rm src/a.txt)\"", "cat x | tee src/b",
                    "echo x > $F"):
            self.denied(self.bash(r, cmd))
        for cmd in ("grep -rn 'a > b; rm x' src 2>&1 | head", "make test > /tmp/log 2>/dev/null",
                    "cat <<'E'\nrm src/a.txt\nE", "git diff main...HEAD"):
            self.allowed(self.bash(r, cmd))
        self.denied(self.bash("sdd-implementer", "echo x > gen/a.ts"))

    def test_git_prohibido(self):
        for cmd in ("git push", "git -C . push origin 001-x", "git reset --hard", "git rebase main",
                    "git merge main", "git checkout -- .", "git stash", "git branch -D x",
                    "true && git push", "x=$(git push)", "gh pr merge 1", "gh api -X POST x"):
            for role in ("sdd-implementer", "sdd-integrator", "sdd-lead"):
                with self.subTest(cmd=cmd, role=role):
                    self.denied(self.bash(role, cmd))
        self.allowed(self.bash("sdd-implementer", "git add src && git status"))

    def test_aprobaciones_antes_de_delegar(self):
        self.allowed(self.launch("sdd-analyst"))
        self.denied(self.launch("sdd-architect"), "SDD spec")
        self.answer("SDD spec", "Pedir cambios")
        self.denied(self.launch("sdd-architect"))
        self.answer("SDD spec", "Aprobar", role="sdd-analyst")
        self.denied(self.launch("sdd-architect"))
        self.answer("SDD spec", "Aprobar la especificación")
        self.allowed(self.launch("sdd-architect"))
        self.denied(self.launch("sdd-implementer"), "SDD plan")
        self.answer("SDD plan", "Aprobar")
        self.allowed(self.launch("sdd-implementer"))
        # Marcar tareas no caduca la aprobación; cambiar el plan, sí.
        self.put("specs/001-x/tasks.md", "## Fase 1\n\n- [X] T001 hacer FR-001 a FR-002\n")
        self.allowed(self.launch("sdd-implementer"))
        self.put("specs/001-x/plan.md", "otro\n")
        self.denied(self.launch("sdd-implementer"), "cambió")

    def test_reanudar_tambien_exige_aprobacion(self):
        self.allowed(self.stop("sdd-implementer", "listo"))
        self.denied(self.hook("sdd-lead", tool="SendMessage", ti={"to": "id-sdd-implementer"}))

    def test_modo_autonomo_no_libera_la_publicacion(self):
        self.put(".sdd/config.toml", CONFIG.replace("standard", "autonomous"))
        self.allowed(self.launch("sdd-implementer"))
        self.denied(self.launch("sdd-integrator"), "SDD PR")

    def test_solo_el_usuario_aprueba(self):
        s = ".claude/skills/sdd-workflow/scripts/sdd_state.py"
        self.denied(self.bash("sdd-lead", f"python3 {s} approve plan"))
        self.allowed(self.bash("sdd-lead", f"python3 {s} status"))
        self.denied(self.bash("sdd-lead", "npm test"))
        self.denied(self.bash("sdd-implementer", f"python3 {s} unlock tests/a --reason x"))
        self.assertEqual(self.script("sdd_state.py", "approve", "spec").returncode, 0)
        self.allowed(self.launch("sdd-architect"))

    def test_veredicto_obligatorio(self):
        self.denied(self.stop("sdd-code-reviewer", "todo bien"), "veredicto")
        self.denied(self.stop("sdd-verifier", OK + REJECT))
        self.allowed(self.stop("sdd-code-reviewer", "**" + OK.strip() + "**"))
        self.allowed(self.stop("sdd-implementer", "sin veredicto"))

    def test_veredicto_por_handback(self):
        r = "sdd-code-reviewer"
        self.denied(self.hook(r, tool="SubagentHandback", ti={"message": "bien"}))
        self.allowed(self.hook(r, tool="SubagentHandback", ti={"message": REJECT}))
        self.allowed(self.stop(r, "Informe entregado."))
        self.denied(self.stop(r, "otra vuelta sin veredicto"))

    def test_maximo_de_rondas(self):
        self.answer("SDD plan", "Aprobar")
        for _ in range(2):
            self.allowed(self.stop("sdd-code-reviewer", REJECT))
            self.allowed(self.launch("sdd-implementer"))
        self.allowed(self.stop("sdd-code-reviewer", REJECT))
        self.denied(self.launch("sdd-implementer"), "SDD rondas")
        self.answer("SDD rondas", "Continuar con otro enfoque")
        self.allowed(self.launch("sdd-implementer"))

    def test_commit_solo_de_lo_revisado(self):
        r, commit = "sdd-implementer", "git commit -F - <<'E'\nfeat: git push x (001)\nE"
        self.put("src/b.txt", "b\n")
        self.denied(self.bash(r, commit), "no aprobó")
        self.allowed(self.stop("sdd-code-reviewer", OK))
        self.allowed(self.bash(r, commit))
        self.denied(self.bash(r, "git add -A && git commit -m x"), "aparte")
        self.denied(self.bash(r, "git commit --no-verify -m x"))
        self.denied(self.bash(r, "git commit -am x"))
        self.put("src/b.txt", "c\n")
        self.denied(self.bash(r, commit), "cambió")
        self.put("src/b.txt", "b\n")
        subprocess.run(["git", "switch", "-q", "main"], cwd=self.base, check=True)
        self.denied(self.bash(r, commit), "principal")

    def test_commit_de_artefactos(self):
        r, commit = "sdd-architect", "git commit -m 'docs: plan (001)'"
        self.put("specs/001-x/plan.md", "nuevo\n")
        subprocess.run(["git", "add", "specs"], cwd=self.base, check=True)
        self.denied(self.bash(r, commit), "SDD plan")
        self.answer("SDD plan", "Aprobar")
        self.allowed(self.bash(r, commit))
        self.put("src/b.txt", "b\n")
        subprocess.run(["git", "add", "src"], cwd=self.base, check=True)
        self.denied(self.bash(r, commit), "src/b.txt")

    def test_pruebas_protegidas(self):
        self.put("tests/a.py", "1\n")
        self.allowed(self.hook("sdd-test-designer", "PostToolUse", "Write",
                               {"file_path": str(self.base / "tests/a.py")}))
        self.denied(self.write("sdd-implementer", "tests/a.py"), "protegida")
        self.denied(self.bash("sdd-implementer", "sed -i s/1/2/ tests/a.py"), "protegida")
        self.allowed(self.write("sdd-implementer", "tests/b.py"))
        self.put("tests/a.py", "2\n")
        self.assertEqual(self.script("sdd_state.py", "check-tests").returncode, 1)
        self.denied(self.stop("sdd-code-reviewer", OK), "tests/a.py")
        self.allowed(self.stop("sdd-test-designer", "listo"))
        self.allowed(self.stop("sdd-code-reviewer", OK))

    def test_publicar(self):
        push = "git push -u origin 001-x"
        self.denied(self.bash("sdd-integrator", push), "SDD PR")
        self.answer("SDD PR", "Aprobar push y PR")
        self.allowed(self.bash("sdd-integrator", push))
        self.allowed(self.bash("sdd-integrator", "gh pr create --title x --body-file /tmp/b.md"))
        self.denied(self.bash("sdd-integrator", "git push -u origin main"))
        self.denied(self.bash("sdd-integrator", "git push -f origin 001-x"))
        subprocess.run(["git", "commit", "-q", "--allow-empty", "-m", "y"], cwd=self.base, check=True)
        self.denied(self.bash("sdd-integrator", push), "cambió")

    def test_trazabilidad(self):
        def trace(stage):
            return self.script("sdd_trace.py", "001", "--stage", stage)
        self.assertEqual(trace("tasks").returncode, 0)
        self.assertIn("FR-001, FR-002", trace("tests").stderr)
        self.put("tests/a.py", "# (001, FR-001)\n# (002, FR-002)\n")
        self.assertIn("sin cubrir: FR-002\n", trace("tests").stderr)
        self.put("specs/001-x/tasks.md",
                 "- [ ] T001 FR-001 a FR-002\n\nSin prueba automática: FR-002 (revisión manual)\n")
        self.assertEqual(trace("tests").returncode, 0)

    def test_los_scripts_no_dejan_pycache(self):
        scripts = self.base / "harness"
        shutil.copytree(SCRIPTS, scripts, ignore=shutil.ignore_patterns("__pycache__"))
        for name in ("sdd_state.py", "sdd_trace.py", "sdd_hooks.py"):
            args = ["status"] if name == "sdd_state.py" else []
            r = subprocess.run([sys.executable, scripts / name, *args], cwd=self.base, input="{}",
                               capture_output=True, text=True,
                               env={**os.environ, "CLAUDE_PROJECT_DIR": str(self.base)})
            self.assertEqual(r.returncode, 0, r.stderr)
        self.assertFalse((scripts / "__pycache__").exists())

    def test_status(self):
        r = self.script("sdd_state.py", "status", "001")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("[0/1] Fase 1", r.stdout)
        self.assertIn("spec=pendiente", r.stdout)


if __name__ == "__main__":
    unittest.main()
