#!/usr/bin/env bash
# Ejecuta escáneres de seguridad en contenedores con versión fija y deja la salida en
# security/private/raw/<marca-de-tiempo>/. Genérico: no contiene nada propio de un proyecto.
#
# Uso (desde la raíz del repositorio):
#   scan.sh secrets | deps | sast | config | sbom | static
#   scan.sh image <imagen>
#   scan.sh zap <url> [red-docker]
#   scan.sh api <contrato> <url-base> [red-docker]
#
# Sale con 0 si las herramientas se ejecutaron (haya o no hallazgos) y con otro código si alguna
# no pudo ejecutarse.
set -euo pipefail

# Versiones fijadas. Actualizarlas a propósito, nunca usar "latest".
GITLEAKS_IMAGE="ghcr.io/gitleaks/gitleaks:v8.30.1"
OSV_IMAGE="ghcr.io/google/osv-scanner:v2.7.1"
SEMGREP_IMAGE="docker.io/semgrep/semgrep:1.188.0"
TRIVY_IMAGE="ghcr.io/aquasecurity/trivy:0.77.0"
SYFT_IMAGE="ghcr.io/anchore/syft:v1.57.2"
ZAP_IMAGE="ghcr.io/zaproxy/zaproxy:2.17.1"
SCHEMATHESIS_IMAGE="ghcr.io/schemathesis/schemathesis:4.35.1"

SEMGREP_CONFIGS=(p/default p/owasp-top-ten p/secrets)
SCHEMATHESIS_MAX_EXAMPLES="${SCHEMATHESIS_MAX_EXAMPLES:-25}"
SCHEMATHESIS_RATE_LIMIT="${SCHEMATHESIS_RATE_LIMIT:-10/s}"

die() { echo "scan.sh: $*" >&2; exit 2; }
usage() { sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }

[[ $# -gt 0 ]] || usage

ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || die "ejecútalo dentro de un repositorio git"
cd "$ROOT"

command -v docker >/dev/null || die "Docker no está instalado"
docker info >/dev/null 2>&1 || die "el motor de Docker no está disponible"

# La salida contiene vulnerabilidades: nunca debe poder versionarse.
git check-ignore -q security/private/probe \
  || die "security/private/ no está en .gitignore; agrégalo antes de escanear"

STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$ROOT/security/private/raw/$STAMP"
CACHE="$ROOT/security/private/.cache"
mkdir -p "$OUT" "$CACHE"
USER_FLAGS=(--user "$(id -u):$(id -g)")

# Ejecuta un comando y acepta como éxito los códigos indicados (las herramientas usan 1 para
# "hay hallazgos").
run_ok() {
  local ok_codes="$1"; shift
  local code=0
  "$@" || code=$?
  if [[ " $ok_codes " == *" $code "* ]]; then return 0; fi
  echo "scan.sh: falló ($code): $*" >&2
  return "$code"
}

scan_secrets() {
  echo "== gitleaks (historial de git, valores redactados)"
  run_ok "0" docker run --rm "${USER_FLAGS[@]}" \
    -v "$ROOT:/repo:ro" -v "$OUT:/out" \
    -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' \
    "$GITLEAKS_IMAGE" git /repo --redact --no-banner --exit-code 0 \
    --report-format json --report-path /out/gitleaks.json
}

scan_deps() {
  echo "== osv-scanner (dependencias)"
  run_ok "0 1" docker run --rm "${USER_FLAGS[@]}" \
    -v "$ROOT:/repo:ro" -v "$OUT:/out" -e HOME=/tmp \
    "$OSV_IMAGE" scan source --recursive --format json --output-file /out/osv.json /repo
}

scan_sast() {
  echo "== semgrep (análisis estático)"
  local cfg=()
  for c in "${SEMGREP_CONFIGS[@]}"; do cfg+=(--config "$c"); done
  run_ok "0 1" docker run --rm "${USER_FLAGS[@]}" \
    -v "$ROOT:/src:ro" -v "$OUT:/out" -e HOME=/tmp -e SEMGREP_SEND_METRICS=off \
    "$SEMGREP_IMAGE" semgrep scan "${cfg[@]}" --metrics=off --json --output /out/semgrep.json /src
}

scan_config() {
  echo "== trivy config (Dockerfiles, compose, IaC, workflows)"
  run_ok "0" docker run --rm "${USER_FLAGS[@]}" \
    -v "$ROOT:/repo:ro" -v "$OUT:/out" -v "$CACHE:/cache" \
    "$TRIVY_IMAGE" config --cache-dir /cache/trivy --format json --output /out/trivy-config.json /repo
}

scan_sbom() {
  echo "== syft (SBOM CycloneDX)"
  run_ok "0" docker run --rm "${USER_FLAGS[@]}" \
    -v "$ROOT:/repo:ro" -v "$OUT:/out" -e HOME=/tmp \
    "$SYFT_IMAGE" dir:/repo --exclude './**/node_modules/**' --exclude './.git/**' \
    -o cyclonedx-json=/out/sbom.cdx.json
}

scan_image() {
  local image="${1:-}"
  [[ -n "$image" ]] || die "falta la imagen: scan.sh image <imagen>"
  docker image inspect "$image" >/dev/null 2>&1 || die "la imagen $image no existe en local; constrúyela antes"
  echo "== trivy image ($image)"
  local safe="${image//[^A-Za-z0-9._-]/_}"
  # Se exporta la imagen a un archivo para no montar el socket de Docker en el escáner.
  docker save -o "$OUT/$safe.tar" "$image"
  run_ok "0" docker run --rm "${USER_FLAGS[@]}" \
    -v "$OUT:/out" -v "$CACHE:/cache" \
    "$TRIVY_IMAGE" image --cache-dir /cache/trivy --input "/out/$safe.tar" \
    --format json --output "/out/trivy-image-$safe.json"
  rm -f "$OUT/$safe.tar"
}

# Solo se permiten destinos locales: localhost o el nombre de un servicio de la red de Docker
# indicada (sin puntos). Nunca dominios públicos.
check_local_target() {
  local url="$1" network="${2:-}"
  local host
  host="$(sed -E 's#^[a-zA-Z]+://(\[[^]]+\]|[^/:]+).*#\1#' <<<"$url")"
  case "$host" in
    localhost|127.0.0.1|"[::1]") return 0 ;;
  esac
  if [[ -n "$network" && "$host" =~ ^[A-Za-z0-9_-]+$ ]]; then return 0; fi
  die "destino no permitido: $host (solo localhost o un servicio de la red de Docker indicada)"
}

network_flags() {
  local network="${1:-}"
  if [[ -n "$network" ]]; then
    docker network inspect "$network" >/dev/null 2>&1 || die "la red de Docker $network no existe"
    echo "--network=$network"
  else
    echo "--network=host"
  fi
}

scan_zap() {
  local url="${1:-}" network="${2:-}"
  [[ -n "$url" ]] || die "falta la URL: scan.sh zap <url> [red-docker]"
  check_local_target "$url" "$network"
  local net; net="$(network_flags "$network")"
  echo "== ZAP baseline (pasivo) contra $url"
  mkdir -p "$OUT/zap" && chmod a+rwx "$OUT/zap"
  run_ok "0 1 2" docker run --rm "$net" \
    -v "$OUT/zap:/zap/wrk:rw" \
    "$ZAP_IMAGE" zap-baseline.py -t "$url" -J zap.json -r zap.html -I
}

scan_api() {
  local spec="${1:-}" url="${2:-}" network="${3:-}"
  [[ -n "$spec" && -n "$url" ]] || die "uso: scan.sh api <contrato> <url-base> [red-docker]"
  [[ -f "$spec" ]] || die "no existe el contrato $spec"
  check_local_target "$url" "$network"
  local spec_abs spec_dir spec_name
  spec_abs="$(cd "$(dirname "$spec")" && pwd)/$(basename "$spec")"
  spec_dir="$(dirname "$spec_abs")"; spec_name="$(basename "$spec_abs")"
  local net; net="$(network_flags "$network")"
  echo "== schemathesis contra $url (máx. $SCHEMATHESIS_MAX_EXAMPLES ejemplos por operación, $SCHEMATHESIS_RATE_LIMIT)"
  mkdir -p "$OUT/schemathesis"
  run_ok "0 1" docker run --rm "${USER_FLAGS[@]}" "$net" \
    -v "$spec_dir:/spec:ro" -v "$OUT/schemathesis:/out" -e HOME=/tmp \
    "$SCHEMATHESIS_IMAGE" run "/spec/$spec_name" --url "$url" \
    --checks all --max-examples "$SCHEMATHESIS_MAX_EXAMPLES" --rate-limit "$SCHEMATHESIS_RATE_LIMIT" \
    --report junit --report-dir /out
}

cmd="${1:-}"; [[ $# -gt 0 ]] && shift
status=0
case "$cmd" in
  secrets) scan_secrets ;;
  deps)    scan_deps ;;
  sast)    scan_sast ;;
  config)  scan_config ;;
  sbom)    scan_sbom ;;
  image)   scan_image "$@" ;;
  zap)     scan_zap "$@" ;;
  api)     scan_api "$@" ;;
  static)
    for s in scan_secrets scan_deps scan_sast scan_config scan_sbom; do "$s" || status=1; done ;;
  *) usage ;;
esac

echo "Salida en: ${OUT#"$ROOT"/}"
exit "$status"
