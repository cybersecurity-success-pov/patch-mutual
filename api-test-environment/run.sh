#!/usr/bin/env bash
# AltoroJ API test environment runner.
#   ./run.sh unit     - Gradle build + JUnit tests (host, JDK 8-14)
#   ./run.sh test     - unit + start app container + functional API checks (default)
#   ./run.sh scan     - start the Snyk API & Web scanning agent (needs FARCASTER_AGENT_TOKEN in .env)
#   ./run.sh saw-collection        - write upload-ready Postman collection (with .env creds) to results/
#   ./run.sh saw-verify <file.txt> - serve SAW domain-verification file from the app root
#   ./run.sh status   - container status
#   ./run.sh logs [svc]
#   ./run.sh down     - stop and remove containers/network
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "${HERE}/.." && pwd)"
export CORP_CA_BUNDLE="${CORP_CA_BUNDLE:-${HOME}/.certs/CombinedCA.pem}"

compose() {
	local files=(-f "${HERE}/docker-compose.yml")
	if [ -f "${CORP_CA_BUNDLE}" ]; then
		files+=(-f "${HERE}/docker-compose.corp-ca.yml")
	fi
	docker compose --project-directory "${HERE}" "${files[@]}" "$@"
}

ensure_jdk() {
	local ver
	ver="$("${JAVA_HOME:-/nonexistent}/bin/java" -version 2>&1 | awk -F'"' '/version/ {print $2}' || true)"
	case "${ver}" in
		1.8*|9*|10*|11*|12*|13*|14*) return 0 ;;
	esac
	local fallback="${HOME}/.sdkman/candidates/java/11.0.31-tem"
	if [ -x "${fallback}/bin/java" ]; then
		export JAVA_HOME="${fallback}"
		echo "Using JAVA_HOME=${JAVA_HOME} (Gradle 6.5 needs JDK 8-14)"
	else
		echo "Set JAVA_HOME to a JDK 8-14 (Gradle 6.5)" >&2
		exit 1
	fi
}

unit() {
	ensure_jdk
	(cd "${ROOT}" && ./gradlew clean build --console=plain)
	mkdir -p "${HERE}/docker/app" "${HERE}/results"
	cp "${ROOT}/build/libs/altoromutual.war" "${HERE}/docker/app/altoromutual.war"
	rm -rf "${HERE}/results/unit"
	cp -R "${ROOT}/build/test-results/test" "${HERE}/results/unit"
	echo "Unit test reports: ${ROOT}/build/reports/tests/test/index.html"
}

functional() {
	if [ ! -f "${HERE}/.env" ] || ! grep -Eq '^ALTORO_USER1_PASSWORD=.+' "${HERE}/.env" \
		|| ! grep -Eq '^ALTORO_USER2_PASSWORD=.+' "${HERE}/.env"; then
		echo "Set ALTORO_USER1_*/ALTORO_USER2_* credentials in ${HERE}/.env (see .env.example)" >&2
		exit 1
	fi
	compose up -d --build --wait altoro
	echo "App: http://localhost:${ALTORO_HOST_PORT:-8080}/"
	compose --profile test run --rm api-tests
}

scan() {
	if [ ! -f "${HERE}/.env" ] || ! grep -Eq '^FARCASTER_AGENT_TOKEN=.+' "${HERE}/.env"; then
		echo "Put FARCASTER_AGENT_TOKEN=<token> in ${HERE}/.env (see .env.example)" >&2
		exit 1
	fi
	compose --profile scan up -d --wait altoro
	compose --profile scan up -d farcaster
	echo "Waiting for agent to connect (Ctrl-C to stop following logs)..."
	compose logs -f farcaster
}

# Upload-ready Postman collection for an agent-based SAW API target.
# SAW cannot fetch collections from non-public URLs for agent targets, so the file is uploaded directly.
# Credentials come from .env; output goes to git-ignored results/.
saw_collection() {
	[ -f "${HERE}/.env" ] || { echo "Missing ${HERE}/.env (see .env.example)" >&2; exit 1; }
	mkdir -p "${HERE}/results/saw-upload"
	chmod 700 "${HERE}/results/saw-upload"
	python3 -I - "${HERE}" <<'PY'
import json, os, sys
here = sys.argv[1]
env = {}
for line in open(os.path.join(here, ".env")):
    line = line.strip()
    if line and not line.startswith("#") and "=" in line:
        k, v = line.split("=", 1)
        env[k] = v
for key in ("ALTORO_USER1_USERNAME", "ALTORO_USER1_PASSWORD"):
    if not env.get(key):
        sys.exit("Set %s in .env" % key)
src = os.path.join(here, "postman", "AltoroJ-TransactionSearch.postman_collection.json")
out = os.path.join(here, "results", "saw-upload", "AltoroJ-TransactionSearch.saw.postman_collection.json")
c = json.load(open(src))
for v in c["variable"]:
    if v["key"] == "username":
        v["value"] = env["ALTORO_USER1_USERNAME"]
    elif v["key"] == "password":
        v["value"] = env["ALTORO_USER1_PASSWORD"]
fd = os.open(out, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, "w") as f:
    json.dump(c, f, indent=2)
print("Upload this file in SAW (API target > Postman Collection):\n  " + out)
PY
}

# Serve the SAW domain-verification .txt file from the app root (http://altoro:8080/<file>.txt).
# The container is recreated on each build, so rerun after `./run.sh test`.
saw_verify() {
	local file="${1:-}"
	case "${file}" in
		*.txt) ;;
		*) echo "Usage: ./run.sh saw-verify <path/to/verification-file.txt>" >&2; exit 1 ;;
	esac
	[ -f "${file}" ] || { echo "No such file: ${file}" >&2; exit 1; }
	compose cp "${file}" "altoro:/usr/local/tomcat/webapps/ROOT/$(basename "${file}")"
	compose exec -T altoro bash -c "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /$(basename "${file}") HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3 && head -n1 <&3"
}

case "${1:-test}" in
	unit) unit ;;
	test) unit; functional ;;
	functional) functional ;;
	scan) scan ;;
	saw-collection) saw_collection ;;
	saw-verify) shift; saw_verify "${1:-}" ;;
	status) compose --profile scan --profile test ps ;;
	logs) shift; compose logs -f "$@" ;;
	down) compose --profile scan --profile test down --remove-orphans ;;
	*) sed -n '2,9p' "$0"; exit 1 ;;
esac
