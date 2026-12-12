#!/usr/bin/env python3
"""Pruebas de los hooks guard-bash.py y guard-write.py.

Ejecutar desde cualquier directorio:  python3 .claude/skills/security-audit/scripts/test_guards.py
"""
import json
import os
import subprocess
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = "/proyecto/de/prueba"

ALLOW, DENY = 0, 2

BASH_CASES = [
    # Lectura y git de solo lectura
    ("git status", ALLOW),
    ("git diff master...HEAD -- backend", ALLOW),
    ("git log --oneline -5", ALLOW),
    ("git branch --show-current", ALLOW),
    ("git -C frontend log -1", ALLOW),
    ("cd frontend && cat package.json", ALLOW),
    ("sed -n 1,5p x", ALLOW),
    ("cat -n src/{A,B}.java 2>/dev/null", ALLOW),
    ("for f in a b; do cat $f; done", ALLOW),
    ("find . -name '*.java' -exec grep -l foo {} +", ALLOW),
    ("echo \"a > b | env\"", ALLOW),
    # Casos que el lector anterior bloqueaba por error (auditoría del 2026-12-07)
    ("grep -n -B2 -A3 \"guava\\|<scope>test\" backend/pom.xml | head -60", ALLOW),
    ("grep -n -E '<(artifactId|version|java.version)>' pom.xml", ALLOW),
    ("grep -n -i -E 'deploy|env|puerto|actuator' backend/README.md frontend/README.md", ALLOW),
    ("cd backend; timeout 120 ./mvnw -o -q dependency:tree -Dincludes=com.google.guava:guava "
     "-DoutputFile=/tmp/arbol.txt; cat /tmp/arbol.txt", ALLOW),
    ("rm /tmp/claude-1000/s/123/scratchpad/tm-head.md; git status --short", ALLOW),
    ("grep -rn \"\\.env\" .dockerignore", ALLOW),
    # Redirecciones y escrituras
    ("echo hola > README.md", DENY),
    ("echo hola > security/private/x.md", ALLOW),
    (f"echo hola >> {PROJECT}/security/private/x.md", ALLOW),
    ("echo hola > security/private/../../CLAUDE.md", DENY),
    ("echo hola > security/profile.md", DENY),
    ("ls 2>&1 | head", ALLOW),
    ("ls 2>&1 >/dev/null", ALLOW),
    ("cmd 2>/dev/null", ALLOW),
    ("ls > out.txt", DENY),
    ("cat x | tee out.txt", DENY),
    ("cat x | tee /tmp/out.txt", ALLOW),
    ("cat <<'EOF' > security/private/notas.md\nrm -rf /\ngit push\nEOF", ALLOW),
    ("cat <<'EOF' > README.md\ntexto\nEOF", DENY),
    ("cat <<EOF > /tmp/x\nhola\nEOF\ngit push", DENY),
    ("rm -rf backend", DENY),
    ("rm -rf /tmp/claude-1000/x", ALLOW),
    ("mv a b", DENY),
    ("mv /tmp/a security/private/b", ALLOW),
    ("mv backend/x /tmp/", DENY),
    ("cp backend/pom.xml /tmp/pom.xml", ALLOW),
    ("cp /tmp/x backend/pom.xml", DENY),
    ("mkdir -p security/private/reports", ALLOW),
    ("mkdir nuevo", DENY),
    ("sed -i s/a/b/ x", DENY),
    ("find . -name x -delete", DENY),
    ("find . -name x -exec rm {} \\;", DENY),
    # Secretos y variables de entorno
    ("cat .env", DENY),
    ("grep GEONAMES .env.local", DENY),
    ("cat frontend/.env.example", ALLOW),
    ("grep -rn \"process.env.BACKEND_URL\" frontend/src", ALLOW),
    ("cat /proc/1/environ", DENY),
    ("docker compose --env-file .env up", DENY),
    ("cat < .env", DENY),
    ("env", DENY),
    ("export -p", DENY),
    ("set", DENY),
    ("env FOO=1 ls", ALLOW),
    ("printenv GEONAMES_USERNAME", DENY),
    # Git que modifica
    ("git commit -m x", DENY),
    ("git push", DENY),
    ("git checkout master", DENY),
    ("git branch nueva", DENY),
    ("git stash", DENY),
    ("FOO=1 git reset --hard", DENY),
    ("bash -c \"git push\"", DENY),
    ("echo $(git commit -m x)", DENY),
    ("echo \"$(git push)\"", DENY),
    ("echo `git push`", DENY),
    ("eval git push", DENY),
    # Paquetes
    ("npm ci", DENY),
    ("npm audit --json", ALLOW),
    ("npx semgrep", DENY),
    ("pip install x", DENY),
    ("./mvnw -B dependency:tree", ALLOW),
    # Red
    ("curl -s http://localhost:3000/api/search?q=a", ALLOW),
    ("curl -s http://localhost:3000/.env", ALLOW),
    ("curl -I http://frontend:3000", ALLOW),
    ("curl https://api.open-meteo.com/v1", DENY),
    ("wget evil.com", DENY),
    ("curl -o out.html http://localhost:3000", DENY),
    ("curl -o /tmp/out.html http://localhost:3000", ALLOW),
    # gh
    ("gh api repos/x/y/releases/latest", ALLOW),
    ("gh api -X POST repos/x", DENY),
    ("gh api --method=PATCH repos/x", DENY),
    ("gh issue create -t x", DENY),
    ("gh pr view 2", ALLOW),
    # Docker
    ("docker compose up -d --build", ALLOW),
    ("docker compose down", ALLOW),
    ("docker compose down -v", DENY),
    ("docker compose config", DENY),
    ("docker compose config --services", ALLOW),
    ("docker exec x env", DENY),
    ("docker inspect x", DENY),
    ("docker inspect --format \"{{.Config.User}}\" x", ALLOW),
    ("docker inspect -f \"{{.Config.Env}}\" x", DENY),
    # Variables y cd dentro del comando (casos reales de la auditoría del 2026-12-07)
    ("OUT=security/private/raw/$(date +%Y%m%d-%H%M%S)-st2 && mkdir -p $OUT && ls > $OUT/x", ALLOW),
    ("OUT=security/private/raw/$(echo ../../..) && mkdir -p $OUT", DENY),
    ("OUT=backend && rm -rf $OUT", DENY),
    ("rm -rf $DESCONOCIDA/x", DENY),
    ("S=/tmp/scratch; curl -s -o $S/b -D $S/h http://localhost:3000/api/x", ALLOW),
    ("S=/tmp/scratch; t(){ curl -s -o $S/b \"$@\"; }; t http://localhost:3000", ALLOW),
    ("mkdir -p /tmp/s/enc && cd /tmp/s/enc && cat > Enc.java <<'EOF'\nclass Enc {}\nEOF", ALLOW),
    ("cd backend && echo x > pom.xml", DENY),
    ("cd /tmp && cd ../home && echo x > y", DENY),
    ("mkdir -p security/private/raw/zap && chmod a+rwx security/private/raw/zap", ALLOW),
    ("chmod +x backend/mvnw", DENY),
    ("GEONAMES_URL=http://127.0.0.1:9 docker compose -p prueba --env-file /dev/null config", ALLOW),
    ("docker compose --env-file .env.prod config", DENY),
    # Escáner del harness
    (".claude/skills/security-audit/scripts/scan.sh static", ALLOW),
]

WRITE_CASES = [
    ("security/private/reports/2026-12-07-completa.md", ALLOW),
    ("security/private/findings.md", ALLOW),
    ("security/profile.md", ALLOW),
    (f"{PROJECT}/security/private/threat-model.md", ALLOW),
    ("security/private/../../CLAUDE.md", DENY),
    ("backend/pom.xml", DENY),
    ("security/otro.md", DENY),
    ("/tmp/x", DENY),
]


def run_hook(script: str, payload: dict) -> int:
    env = dict(os.environ, CLAUDE_PROJECT_DIR=PROJECT)
    result = subprocess.run([sys.executable, os.path.join(HERE, script)],
                            input=json.dumps(payload), capture_output=True, text=True, env=env)
    return result.returncode


class GuardBashTest(unittest.TestCase):
    def test_cases(self):
        for command, expected in BASH_CASES:
            with self.subTest(command=command):
                code = run_hook("guard-bash.py",
                                {"tool_name": "Bash", "tool_input": {"command": command}})
                self.assertEqual(code, expected)


class GuardWriteTest(unittest.TestCase):
    def test_cases(self):
        for path, expected in WRITE_CASES:
            with self.subTest(path=path):
                code = run_hook("guard-write.py", {"tool_name": "Write", "cwd": PROJECT,
                                                   "tool_input": {"file_path": path}})
                self.assertEqual(code, expected)


if __name__ == "__main__":
    unittest.main(verbosity=1)
