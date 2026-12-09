# AltoroJ API Test Environment

Run every command from this directory (`patch-mutual/api-test-environment`).  
Compose project name: `altoro-api-test` | Docker network: `altoro-api-test-net`.

`./run.sh` is the single entry point. When `~/.certs/CombinedCA.pem` exists (or `CORP_CA_BUNDLE` points to a file), it automatically merges `docker-compose.yml` with `docker-compose.corp-ca.yml`.

## Architecture

```mermaid
flowchart LR
    Host["Host CLI<br/>(./run.sh)"]

    subgraph Net["Docker Network: altoro-api-test-net"]
        Altoro["altoro<br/>Tomcat 9 + AltoroJ<br/>:8080 (always)"]
        Smoke["api-tests<br/>Python 3.12 stdlib<br/>(profile: test)"]
        Agent["farcaster<br/>Snyk API &amp; Web Agent<br/>(profile: scan)"]
    end

    CA["Corporate CA Bundle<br/>(~/.certs/CombinedCA.pem)"]
    SAW["Snyk API &amp; Web<br/>(Probely Hub)"]
    Results["results/<br/>unit XML, saw-upload,<br/>farcaster-scan.log"]

    Host -->|http://localhost:8080| Altoro
    Host -->|writes artifacts| Results
    Smoke -->|http://altoro:8080| Altoro
    Agent -->|http://altoro:8080| Altoro
    CA -.->|ro mount via corp-ca override| Agent
    Agent <-->|TCP/443 udp2tcp| SAW
```

## Tools & Directory Overview

| Path | Tool / Purpose |
|---|---|
| `run.sh` | Main CLI runner for builds, unit/functional tests, SAW scanning agent, Postman export, domain verification, status, logs, and teardown. |
| `docker-compose.yml` | Defines `altoro` (always), `api-tests` (`test` profile), and `farcaster` (`scan` profile) on `altoro-api-test-net`. |
| `docker-compose.corp-ca.yml` | Optional override auto-loaded by `run.sh` to mount `CORP_CA_BUNDLE` into `farcaster` for TLS-intercepting proxies (e.g., Zscaler). |
| `docker/Dockerfile.app` | Builds the `altoro-mutual:api-test` Tomcat 9 image with `altoromutual.war` (fresh embedded Derby DB per container). |
| `smoke/api_smoke_test.py` | Zero-dependency Python 3.12 functional checks for `/api/transactions/search` and `/api/statements/download`. |
| `postman/AltoroJ-TransactionSearch.postman_collection.json` | Source Postman collection for Transaction Search API endpoints (used by `./run.sh saw-collection`). |
| `postman/altoro-localhost.postman_environment.json` | Postman environment targeting `http://localhost:8080` from the host. |
| `postman/altoro-docker.postman_environment.json` | Postman environment targeting `http://altoro:8080` inside `altoro-api-test-net`. |
| `.env.example` | Template for `.env` (credentials, host port, and Farcaster agent settings). |
| `results/` | Git-ignored output directory for JUnit XML (`results/unit/`), SAW Postman uploads (`results/saw-upload/`), and detached scan logs (`results/farcaster-scan.log`). |

### Compose Services

| Service | Profile | What it is |
|---|---|---|
| `altoro` | always | Tomcat 9 + AltoroJ on port `8080` |
| `api-tests` | `test` | One-shot Python functional checks, then exits |
| `farcaster` | `scan` | Snyk API & Web scanning agent (`restart: unless-stopped`) |

A plain `docker compose up` starts only `altoro`. The agent starts only when the `scan` profile is named; `./run.sh` adds that profile automatically.

## Command Workflow

```mermaid
flowchart TD
    Env[".env configured"] --> Unit["./run.sh unit<br/>Gradle build + JUnit + copy WAR"]
    Unit --> Func["./run.sh functional<br/>start altoro + run api-tests"]
    Env --> Test["./run.sh test (default)<br/>runs unit → functional"]

    Env --> ScanFG["./run.sh scan<br/>start altoro + farcaster<br/>follow logs in foreground"]
    Env --> ScanBG["./run.sh scan -d / --detach<br/>run in background + print PID<br/>log → results/farcaster-scan.log"]

    Env --> SawCol["./run.sh saw-collection<br/>inject creds → results/saw-upload/"]
    ScanFG --> SawVer["./run.sh saw-verify &lt;file.txt&gt;<br/>copy into Tomcat ROOT + HTTP check"]
    ScanBG --> SawVer

    ScanFG --> Down["./run.sh down<br/>remove containers &amp; network"]
    ScanBG --> Down
```

## One-Time Setup

1. Install Docker with Compose v2, and JDK 8–14 for the Gradle 6.5 build (`run.sh` auto-detects `JAVA_HOME` or falls back to SDKMAN Java 11).
2. Copy the env template and fill in credentials. Do not commit `.env`.

```bash
cp .env.example .env
chmod 600 .env
```

Set `ALTORO_USER1_PASSWORD` and `ALTORO_USER2_PASSWORD` (seeded users `jsmith` and `jdoe`). For scanning, set `FARCASTER_AGENT_TOKEN` from Snyk API & Web: **Settings > Scanning Agents > Add Agent**.

On this Zscaler host, the agent connected with:

```bash
FARCASTER_TRANSPORT=tcp
FARCASTER_DEBUG_LEVEL=1
```

`auto` tries UDP/443 first. UDP/443 to the hub is blocked here. `tcp` is the `udp2tcp` fallback that reached `Running...`. `ws` timed out because the hub on TCP/443 does not speak WebSocket TLS.

## Start

```bash
./run.sh unit              # Gradle build + unit tests, copies the WAR
./run.sh test              # unit, then start altoro, then the functional checks (default)
./run.sh functional        # start altoro and run the checks (WAR already built)
./run.sh scan              # start altoro + Farcaster agent, follow logs in foreground
./run.sh scan -d           # same as scan, but runs in background and prints PID
./run.sh scan --detach     # long-form flag for background scan mode
```

### Foreground vs. Detach Mode for `scan`

- **Foreground (`./run.sh scan`)**: starts `altoro` and `farcaster`, then runs `logs -f farcaster`. `Ctrl-C` stops following logs without stopping the containers. A healthy kernel-mode line is `Running...`.
- **Detach (`./run.sh scan -d` / `--detach`)**: validates `.env`, launches startup and log streaming in a background subshell, writes output to `results/farcaster-scan.log`, and immediately prints the background process ID (`PID`).

With the corporate CA bundle present, `./run.sh scan` expands to:

```bash
docker compose --project-directory . \
  -f docker-compose.yml -f docker-compose.corp-ca.yml \
  --profile scan up -d --wait altoro

docker compose --project-directory . \
  -f docker-compose.yml -f docker-compose.corp-ca.yml \
  --profile scan up -d farcaster
```

The agent reaches the app as `http://altoro:8080` on `altoro-api-test-net`. From the host, the app is `http://localhost:8080` (or `ALTORO_HOST_PORT`).

### SAW Upload & Verification Helpers

```bash
./run.sh saw-collection           # Postman collection → results/saw-upload/ (mode 600)
./run.sh saw-verify <file>.txt    # serve that file at http://altoro:8080/<file>.txt
```

The verification file lives inside the `altoro` container. It is kept across `stop` and `start`, and lost on `down` or a rebuild.

## Stop

Stop the whole environment, including the agent:

```bash
./run.sh down
```

This removes the containers and the network without deleting `.env` or the built image. The next start gets a fresh seeded Derby database. With the CA bundle present, the same command is:

```bash
docker compose --project-directory . \
  -f docker-compose.yml -f docker-compose.corp-ca.yml \
  --profile scan --profile test down --remove-orphans
```

Stop only the scanning agent and leave the app running:

```bash
docker compose --project-directory . \
  -f docker-compose.yml -f docker-compose.corp-ca.yml \
  --profile scan stop farcaster
```

Start that same container again, keeping its filesystem:

```bash
docker compose --project-directory . \
  -f docker-compose.yml -f docker-compose.corp-ca.yml \
  --profile scan start farcaster
```

`farcaster` is on the `scan` profile and has `restart: unless-stopped`. A `docker compose stop` or `down` that omits `--profile scan` leaves the agent running, and Docker will bring an unstopped agent back after a daemon restart.

| Goal | Command | What remains |
|---|---|---|
| Stop everything, keep containers and the database | `docker compose --project-directory . -f docker-compose.yml -f docker-compose.corp-ca.yml --profile test --profile scan stop` | containers exited, Derby data kept |
| Stop only the app | `docker compose --project-directory . -f docker-compose.yml stop altoro` | agent still up if it was started |
| Stop only the agent | `--profile scan stop farcaster` (full command above) | app still up |
| Remove containers and the network | `./run.sh down` | next start reseeds the database |

Omit `-f docker-compose.corp-ca.yml` when `~/.certs/CombinedCA.pem` is not in use.

## Status and Logs

```bash
./run.sh status
./run.sh logs farcaster
./run.sh logs altoro
```
