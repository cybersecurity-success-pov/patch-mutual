#!/usr/bin/env bash
# AltoroJ API test environment runner.
#   ./run.sh unit     - Gradle build + JUnit tests (host, JDK 8-14)
#   ./run.sh test     - unit + start app container + functional API checks (default)
#   ./run.sh scan [-d|--detach] - start the Snyk API & Web scanning agent (needs FARCASTER_AGENT_TOKEN in .env)
#   ./run.sh saw-collection        - write upload-ready Postman collection (with .env creds) to results/
#   ./run.sh saw-verify <file.txt> - serve SAW domain-verification file from the app root
#   ./run.sh status   - container status
#   ./run.sh logs [svc]
#   ./run.sh stop [svc] - stop detached scan process and docker compose services (keeps containers/DB)
#   ./run.sh down     - stop and remove containers/network
set -euo pipefail

# Resolve script/project directories and default corporate CA bundle path.
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "${HERE}/.." && pwd)"
export CORP_CA_BUNDLE="${CORP_CA_BUNDLE:-${HOME}/.certs/CombinedCA.pem}"

# Wrapper around `docker compose` that automatically includes the corporate CA override if present.
compose() {
	local files=(-f "${HERE}/docker-compose.yml")
	if [ -f "${CORP_CA_BUNDLE}" ]; then
		files+=(-f "${HERE}/docker-compose.corp-ca.yml")
	fi
	docker compose --project-directory "${HERE}" "${files[@]}" "$@"
}

# Ensure JAVA_HOME points to a JDK 8-14 (required by Gradle 6.5), falling back to SDKMAN Java 11 if installed.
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

# Build the WAR and run JUnit tests on the host, then stage the WAR for Docker and archive test results.
unit() {
	ensure_jdk
	(cd "${ROOT}" && ./gradlew clean build --console=plain)
	mkdir -p "${HERE}/docker/app" "${HERE}/results"
	cp "${ROOT}/build/libs/altoromutual.war" "${HERE}/docker/app/altoromutual.war"
	rm -rf "${HERE}/results/unit"
	cp -R "${ROOT}/build/test-results/test" "${HERE}/results/unit"
	echo "Unit test reports: ${ROOT}/build/reports/tests/test/index.html"
}

# Start the AltoroJ app container and run the functional API test suite against it.
functional() {
	# Verify required test-user credentials are configured before starting containers.
	if [ ! -f "${HERE}/.env" ] || ! grep -Eq '^ALTORO_USER1_PASSWORD=.+' "${HERE}/.env" \
		|| ! grep -Eq '^ALTORO_USER2_PASSWORD=.+' "${HERE}/.env"; then
		echo "Set ALTORO_USER1_*/ALTORO_USER2_* credentials in ${HERE}/.env (see .env.example)" >&2
		exit 1
	fi
	compose up -d --build --wait altoro
	echo "App: http://localhost:${ALTORO_HOST_PORT:-8080}/"
	compose --profile test run --rm api-tests
}

# Start the AltoroJ app and Snyk API & Web (Farcaster) scanning agent.
# Supports -d/--detach to run in the background and print the background PID.
scan() {
	# Parse optional flags for the scan subcommand.
	local detach=false
	while [ $# -gt 0 ]; do
		case "$1" in
			-d|--detach) detach=true ;;
			*) echo "Usage: ./run.sh scan [-d|--detach]" >&2; exit 1 ;;
		esac
		shift
	done

	# Ensure the Farcaster agent token is present in .env before launching services.
	if [ ! -f "${HERE}/.env" ] || ! grep -Eq '^FARCASTER_AGENT_TOKEN=.+' "${HERE}/.env"; then
		echo "Put FARCASTER_AGENT_TOKEN=<token> in ${HERE}/.env (see .env.example)" >&2
		exit 1
	fi

	# Detach mode: start containers and stream logs in a background subshell, then record and print the PID.
	if [ "${detach}" = true ]; then
		mkdir -p "${HERE}/results"
		local log_file="${HERE}/results/farcaster-scan.log"
		local pid_file="${HERE}/results/farcaster-scan.pid"
		(
			compose --profile scan up -d --wait altoro
			compose --profile scan up -d farcaster
			compose logs -f farcaster
		) > "${log_file}" 2>&1 &
		local pid=$!
		# Persist the background PID so `./run.sh stop` can terminate the detached scan process.
		echo "${pid}" > "${pid_file}"
		echo "Started scan in background (PID: ${pid})"
		echo "Logs: ${log_file} (or run: ./run.sh logs farcaster)"
		return 0
	fi

	# Foreground mode: start containers and follow Farcaster logs until interrupted.
	compose --profile scan up -d --wait altoro
	compose --profile scan up -d farcaster
	echo "Waiting for agent to connect (Ctrl-C to stop following logs)..."
	compose logs -f farcaster
}

# Stop any detached scan background process and stop Docker Compose services (preserving containers and DB).
stop() {
	# Terminate the detached scan background process if a PID file exists and the process is still running.
	local pid_file="${HERE}/results/farcaster-scan.pid"
	if [ -f "${pid_file}" ]; then
		local pid
		pid="$(cat "${pid_file}")"
		if [ -n "${pid}" ] && kill -0 "${pid}" 2>/dev/null; then
			kill "${pid}" 2>/dev/null || true
			echo "Stopped background scan process (PID: ${pid})"
		fi
		rm -f "${pid_file}"
	fi

	# Stop Docker Compose containers across both scan and test profiles (or specific services if passed).
	compose --profile scan --profile test stop "$@"
}

# Upload-ready Postman collection for an agent-based SAW API target.
# SAW cannot fetch collections from non-public URLs for agent targets, so the file is uploaded directly.
# Credentials come from .env; output goes to git-ignored results/.
saw_collection() {
	[ -f "${HERE}/.env" ] || { echo "Missing ${HERE}/.env (see .env.example)" >&2; exit 1; }
	mkdir -p "${HERE}/results/saw-upload"
	chmod 700 "${HERE}/results/saw-upload"
	# Inject .env credentials into the Postman collection and write with 0600 permissions.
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
	# Validate that a .txt file path was provided and exists on disk.
	local file="${1:-}"
	case "${file}" in
		*.txt) ;;
		*) echo "Usage: ./run.sh saw-verify <path/to/verification-file.txt>" >&2; exit 1 ;;
	esac
	[ -f "${file}" ] || { echo "No such file: ${file}" >&2; exit 1; }
	# Copy the file into Tomcat's ROOT webapp and verify it is served over HTTP.
	compose cp "${file}" "altoro:/usr/local/tomcat/webapps/ROOT/$(basename "${file}")"
	compose exec -T altoro bash -c "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /$(basename "${file}") HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3 && head -n1 <&3"
}

# Main CLI command dispatcher (defaults to `test` when no subcommand is given).
case "${1:-test}" in
	unit) unit ;;
	test) unit; functional ;;
	functional) functional ;;
	scan) shift; scan "$@" ;;
	saw-collection) saw_collection ;;
	saw-verify) shift; saw_verify "${1:-}" ;;
	status) compose --profile scan --profile test ps ;;
	logs) shift; compose logs -f "$@" ;;
	stop) shift; stop "$@" ;;
	down) compose --profile scan --profile test down --remove-orphans ;;
	*) sed -n '2,11p' "$0"; exit 1 ;;
esac
