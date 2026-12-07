# patch-mutual (AltoroJ) — Consolidated Documentation

**Project:** patch-mutual (AltoroJ) · **Branch:** `add-api-service` · **Merged:** 2026-11-24

This single document merges every markdown file from the four working directories into one
place. Source files are preserved as-is under their own sub-headings (headings demoted, diagrams
and tables kept); overlap between them — the login-token defect, the architecture diagram, the
SAW runbook — is intentional and left in, so each source still reads whole. Each section names
its source path.

**Merged sources (18 files):**

```mermaid
mindmap
  root((patch-mutual docs))
    A. Feature: TransactionSearchAPI
      00 plan
      01 schema and config
      02 DBUtil search
      03 markdown renderer
      04 API
      05 verification
    B. Test environment
      00 plan
      01 unit tests
      02 postman collection
      03 docker compose
      04 SAW DAST scan
      05 results
    C. Docker Compose user guide
      00 plan
      01 user guide
    D. SAW DAST report
      00 plan
      01 alphapatch findings
      02 implementation status
      03 implementation report
```

## Table of contents

- [Part A — Feature: TransactionSearchAPI](#part-a--feature-transactionsearchapi) (`transaction-search-api/`)
- [Part B — API test environment](#part-b--api-test-environment) (`api-test-environment/`)
- [Part C — Docker Compose user guide](#part-c--docker-compose-user-guide) (`docker-compose-user-guide/`)
- [Part D — SAW DAST report](#part-d--saw-dast-report) (`saw-dast-report/`)
- [Part E — Current status & decisions (this session)](#part-e--current-status--decisions-this-session)

> The fullest single narrative is **Part D §3** (`saw-dast-report/03-implementation-report.md`); the
> operational how-to is **Part C** (`docker-compose-user-guide/01`). Parts A and B are the
> feature- and test-level detail behind them.

---

# Part A — Feature: TransactionSearchAPI

*Source directory: `transaction-search-api/`*

## A.0 — Plan

*`transaction-search-api/00-plan.md`*

```mermaid
flowchart LR
  T1[T1 Schema & config] --> T2[T2 DBUtil search + model]
  T1 --> T3[T3 commonmark + MarkdownUtil]
  T2 --> T4[T4 TransactionSearchAPI]
  T3 --> T4
  T4 --> T5[T5 Build & smoke checks]
```

Dependency: `T1 → (T2 ‖ T3) → T4 → T5`

| ID | Task | Tier | Output | Acceptance | Depends |
|----|------|------|--------|------------|---------|
| T1 | Schema & config spec | Sonnet → done inline | 01-schema-and-config.md | nullable columns, seed data, 3 settings, app.properties < 99 lines | — |
| T2 | DBUtil search + Transaction model | Sonnet → done inline | 02-dbutil-search.md | parameterized query, caller-scoped, 5-arg constructor kept | T1 |
| T3 | Markdown library + renderer | Haiku → done inline | 03-markdown-renderer.md | one dependency line, HTML escaped, URLs sanitized | T1 |
| T4 | TransactionSearchAPI | Sonnet → done inline | 04-transaction-search-api.md | both routes under /api, auth required, documented status codes | T2, T3 |
| T5 | Build & smoke verification | Haiku → done inline | 05-verification.md | `./gradlew clean build` succeeds; smoke checks pass | T4 |

All tasks were done inline by the orchestrator: the full codebase context was already loaded and the change is small, so a handoff would only have lost detail.

## A.1 — Schema & configuration

*`transaction-search-api/01-schema-and-config.md`*

```mermaid
erDiagram
  ACCOUNTS ||--o{ TRANSACTIONS : "ACCOUNT_ID = ACCOUNTID"
  TRANSACTIONS {
    INTEGER TRANSACTION_ID PK
    BIGINT ACCOUNTID
    TIMESTAMP DATE
    VARCHAR TYPE
    DOUBLE AMOUNT
    VARCHAR DESCRIPTION "NEW 255, nullable, searched"
    VARCHAR NOTES "NEW 1000, nullable, Markdown"
  }
```

- New columns are **nullable**, so the existing `transferFunds` INSERTs still work. Transfers made at runtime have a NULL description and do not appear in search results.
- Seed data (`DBUtil.initDB`): every row starts with `DESCRIPTION = TYPE` and a generic note. Rows of ±1100, ±400 and ±10 get specific descriptions (rent, transfers, BeanBox subscription) with Markdown notes.

**app.properties (new keys)**

| Key | Value | Meaning |
|---|---|---|
| `statements.directory` | `/WEB-INF/statements` | Webapp-relative folder for statement files |
| `transactions.search.maxResults` | `100` | Row cap for search, clamped to 1–1000 |
| `transactions.notes.renderMarkdown` | `true` | Adds `notesHtml` to search results |

The file is now 81 lines; `ServletUtil.initializeAppProperties` reads only the first 99.

**Statement files** — Named `<accountId>-<yyyy>-<mm>.<csv|pdf|txt>`. Samples: `800002-2019-03.csv`, `800003-2019-03.csv` (jsmith's accounts).

## A.2 — DBUtil.searchTransactions

*`transaction-search-api/02-dbutil-search.md`*

`Transaction[] searchTransactions(String query, Account[] accounts, int maxRows)`

```mermaid
sequenceDiagram
  participant API as TransactionSearchAPI
  participant DB as DBUtil
  participant D as Derby
  API->>DB: searchTransactions(q, callerAccounts, maxRows)
  DB->>DB: escape ! % _ in q, wrap in %...%
  DB->>D: PreparedStatement: ACCOUNTID IN (?,..) AND LOWER(DESCRIPTION) LIKE ? ESCAPE '!'
  D-->>DB: rows (DATE DESC, setMaxRows)
  DB-->>API: Transaction[] (with description, notes)
```

- Every value is a bound parameter. LIKE wildcards in `q` are escaped, so it is matched literally and case-insensitively.
- Results are limited to the caller's own accounts.
- `Transaction` gained `description` and `notes` plus a 7-arg constructor. The 5-arg constructor delegates to it, so existing callers are unchanged.

## A.3 — Markdown renderer

*`transaction-search-api/03-markdown-renderer.md`*

Library: `org.commonmark:commonmark:0.21.0`. It has no transitive dependencies, its class files target Java 7 (major 51), and it was already in the local Gradle cache.

```mermaid
flowchart LR
  N[NOTES column - Markdown] --> P[CommonMark Parser]
  P --> R["HtmlRenderer<br/>escapeHtml=true<br/>sanitizeUrls=true"]
  R --> H[notesHtml in JSON]
```

`util/MarkdownUtil.toHtml(String)` returns `""` for null or empty input. Raw HTML in notes is escaped, and link URLs outside http/https/mailto/data are dropped, so `javascript:` links render as `href=""`.

## A.4 — TransactionSearchAPI

*`transaction-search-api/04-transaction-search-api.md`*

`api/TransactionSearchAPI.java`, `@Path("/")` under `@ApplicationPath("api")`. Both endpoints need the Bearer token (`ApiAuthFilter`).

```mermaid
flowchart TD
  A[GET /api/statements/download?file=] --> B{name matches<br/>acct-yyyy-mm.csv/pdf/txt?}
  B -- no --> E400[400]
  B -- yes --> C{account owned<br/>by caller?}
  C -- no --> E404[404]
  C -- yes --> D{canonical path inside<br/>statements dir & exists?}
  D -- no --> E404
  D -- yes --> OK[200 file + Content-Disposition]
```

**GET /api/transactions/search?q=**

| Case | Status |
|---|---|
| `q` missing/blank or > 100 chars | 400 |
| user not resolvable | 401 |
| success | 200 |
| DB error | 500 (generic message) |

```json
{"query":"rent","count":1,"transactions":[{"id":2313,"accountId":"800003","date":"2018-03-19 11:33","type":"Withdrawal","amount":-1100.0,"description":"Rent payment - Riverside Apartments","notes":"## Rent\n...","notesHtml":"<h2>Rent</h2>\n..."}]}
```

**GET /api/statements/download?file=** — Returns the file as `text/csv`, `application/pdf` or `text/plain`, with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`. A statement for someone else's account returns 404, so the response does not reveal whether it exists.

## A.5 — Verification

*`transaction-search-api/05-verification.md`*

```mermaid
flowchart LR
  B[gradlew clean build<br/>JDK 11] --> S[Smoke: Markdown + Derby query]
  S --> R[Re-init Derby DB]
  R --> C[curl checks on running app]
```

Done:
- `./gradlew clean build` succeeded (JDK 11.0.31-tem, Gradle 6.5).
- Markdown: `<script>` was escaped and a `javascript:` link became `href=""`.
- Derby query in memory: `rent` and `RENT` each returned 1 row; `%` and `' OR 1=1 --` returned 0 rows.

To do on a running app:
1. An existing `altoro` Derby DB lacks the new columns. Start once with `database.reinitializeOnStart=true` in app.properties (this resets the demo data), or delete the Derby `altoro` folder.
2. Get a token from `POST /api/login` as jsmith, then:
   - `GET /api/transactions/search?q=rent` → 200, 1 result
   - `GET /api/transactions/search` → 400
   - `GET /api/statements/download?file=800002-2019-03.csv` → 200 CSV
   - `GET /api/statements/download?file=800005-2019-03.csv` (jdoe's account) → 404
   - `GET /api/statements/download?file=../web.xml` → 400

---

# Part B — API test environment

*Source directory: `api-test-environment/`*

## B.0 — Plan

*`api-test-environment/00-plan.md`*

```mermaid
flowchart LR
  T1[T1 TestNG unit tests] --> T3[T3 Compose env + functional checks]
  T2[T2 Postman collection<br/>auth folder] --> T4[T4 SAW DAST via Farcaster]
  T3 --> T4
  T3 --> T5[T5 Run & report]
  T4 --> T5
```

Dependency: `(T1 ‖ T2) → T3 → T4 → T5`

| ID | Task | Tier | Output | Acceptance | Status |
|----|------|------|--------|------------|--------|
| T1 | Unit tests (TestNG) | Sonnet → inline | `test/java/**`, build.gradle `test` | 33 tests pass under `./gradlew build` | done, 33/33 |
| T2 | Postman collection | Haiku → inline | `postman/*.json` | Authentication folder sets `bearerToken`; collection v2.1 | done |
| T3 | Compose env + functional checks | Sonnet → inline | `docker-compose*.yml`, `docker/`, `smoke/`, `run.sh` | app healthy; 13/13 checks pass on a fresh container | done, 5 runs green |
| T4 | SAW scan through scanning agent | Opus → inline | Farcaster service (profile `scan`), SAW target | agent connected; target created from Postman; authenticated scan runs | blocked: needs agent token |
| T5 | Run & report | Haiku → inline | `05-results.md` | results recorded with evidence | done (local), pending (DAST) |

## B.1 — Unit tests (TestNG 7.5.1)

*`api-test-environment/01-unit-tests.md`*

Tests live in `test/java` (the `src` root is the main source set) and run with `useTestNG()`. Only the test sources compile at Java 8 (TestNG 7.5.x needs it); the app stays at 1.7. TestNG is Apache-2.0 and 7.5.1 includes the CVE-2022-4065 fix. It was chosen over JUnit, whose EPL-1.0 license your Snyk license policy flags. The Gradle `test` task sets `user.home=build/test-home` and deletes it first, so Derby and Log4AltoroJ start fresh on every run.

```mermaid
classDiagram
  class TestSupport { bearer(user, pass); request(auth, webRoot); setProperties(k, v...) }
  class MarkdownUtilTest { 8 tests }
  class DBUtilSearchTest { 8 tests, embedded Derby }
  class TransactionSearchAPITest { 17 tests }
  TestSupport <.. DBUtilSearchTest
  TestSupport <.. TransactionSearchAPITest
```

| Class | Covers |
|---|---|
| MarkdownUtilTest | null/empty input, CommonMark output, raw/inline HTML escaped, `javascript:` dropped, https kept, soft breaks |
| DBUtilSearchTest | case-insensitive match, description/notes mapping, account scoping (jsmith 0 / jdoe 6 "beanbox"), `% _ !` literal, SQL metacharacters literal, maxRows, newest-first order, empty inputs |
| TransactionSearchAPITest | 400 for missing/blank/overlong `q`, JSON shape plus `notesHtml`, trimming, scoping, maxResults setting (valid and invalid), renderMarkdown=false; download 200 with headers, 400 for missing/traversal/bad names, 404 for other users' and missing files, 500 when the folder is missing, custom `statements.directory` |

The fakes use `java.lang.reflect.Proxy` for `HttpServletRequest`/`ServletContext`, so no mocking library is needed. Result: **33/33 passed**.

## B.2 — Postman collection

*`api-test-environment/02-postman-collection.md`*

Files: `postman/AltoroJ-TransactionSearch.postman_collection.json` (v2.1), plus environments `altoro-docker` (`http://altoro:8080`, as reached through the scanning agent) and `altoro-localhost`.

```mermaid
sequenceDiagram
  participant S as SAW scanner / Postman
  participant A as AltoroJ /api
  S->>A: POST /login {username, password}
  A-->>S: {"Authorization": "<token>"}
  Note over S: test script: pm.environment.set("bearerToken", Authorization)
  S->>A: GET /transactions/search?q=rent  (Authorization: Bearer {{bearerToken}})
  S->>A: GET /statements/download?file=800002-2019-03.csv
```

- **Authentication** folder: `Login` (its test script stores `bearerToken` in the environment and collection variables) and `Check session`. This follows the SAW guide "How to set target authentication: Postman" (top-level auth folder plus a test script).
- **Transaction Search**: q=rent, q=Riverside (Markdown check), q=transfer.
- **Statements**: 800002-2019-03.csv, 800003-2019-03.csv.
- Collection variables: `baseUrl`, `username`, `password`, `bearerToken`.

SAW target auth settings: Postman target authentication, variable `bearerToken`, placed in the header field `Authorization` with value prefix `Bearer ` (trailing space).

## B.3 — Docker Compose environment

*`api-test-environment/03-docker-compose.md`*

```mermaid
flowchart LR
  subgraph host[macOS host]
    G[./gradlew build<br/>JDK 11] --> W[altoromutual.war]
  end
  subgraph net[altoro-api-test-net]
    APP[altoro<br/>tomcat:9-jdk8 :8080]
    T[api-tests<br/>python:3.12-slim<br/>profile: test]
    F[farcaster<br/>probely/farcaster-onprem-agent:v3<br/>profile: scan]
  end
  W --> APP
  T -->|http://altoro:8080| APP
  F -->|http://altoro:8080| APP
  F <-->|WireGuard tunnel| SAW[(Snyk API & Web)]
  host -->|localhost:8080| APP
```

| Service | Image | Notes |
|---|---|---|
| altoro | built from `docker/Dockerfile.app` | Host-built WAR deployed as ROOT. The healthcheck uses bash `/dev/tcp` against `/index.jsp`. Each container gets a fresh Derby DB. |
| api-tests | python:3.12-slim | 13 stdlib checks in `smoke/api_smoke_test.py` |
| farcaster | probely/farcaster-onprem-agent:v3 | Reads `FARCASTER_AGENT_TOKEN` from `.env`. NET_ADMIN gives kernel WireGuard mode, otherwise it falls back to userspace. |

`docker-compose.corp-ca.yml` is added automatically when `~/.certs/CombinedCA.pem` exists (Zscaler). It mounts the bundle and sets `SSL_CERT_FILE`/`CURL_CA_BUNDLE` for the agent.

The WAR is built on the host, not in Docker, because Gradle inside a container would hit the Zscaler TLS interception when it fetches from Maven Central.

**Commands** — First `cp .env.example .env` and fill in the seeded demo users (`ALTORO_USER1_*` owns 800002/800003, `ALTORO_USER2_*` owns 800004/800005). The checks read credentials only from the environment.

```bash
./run.sh test        # gradle build + unit tests, start app, run functional checks
./run.sh functional  # functional checks only (app must be built)
./run.sh scan        # start scanning agent (needs .env)
./run.sh status | logs [svc] | down
```

## B.4 — Snyk API & Web scan through the scanning agent

*`api-test-environment/04-saw-dast-scan.md`*

```mermaid
sequenceDiagram
  participant U as You (SAW console)
  participant C as run.sh scan
  participant F as farcaster container
  participant P as SAW cloud
  participant A as altoro:8080
  U->>P: Settings > Scanning Agents > Add Agent (copy token)
  U->>C: FARCASTER_AGENT_TOKEN in .env
  C->>F: compose --profile scan up
  F->>P: connect (UDP, falls back to TCP)
  Note over P: target from Postman collection<br/>target_url http://altoro:8080, agent attached
  P->>F: scan traffic through the tunnel
  F->>A: HTTP requests (authenticated with bearerToken)
```

Steps:
1. Create the agent token in the SAW console (there is no MCP/API tool for this, and the account currently has 0 agents).
2. `cp .env.example .env`, set the token, then `./run.sh scan` and wait for the agent's "connected" log line.
3. Create the API target from `postman/AltoroJ-TransactionSearch.postman_collection.json` with `target_url=http://altoro:8080` (the reachability check is skipped because the host is internal).
4. Attach the scanning agent to the target, then configure Postman authentication (`bearerToken` in the `Authorization` header, prefix `Bearer `).
5. Start the scan and review the findings.

Risk: a pre-existing AltoroJ bug rejects about 4% of login tokens (see B.5). If SAW's login gets one of these, that scan session runs unauthenticated; rerun the scan or fix the filter.

## B.5 — Results

*`api-test-environment/05-results.md`*

```mermaid
pie title Local test results
  "Unit passed (33)" : 33
  "Functional passed (13)" : 13
```

| Suite | Result | Evidence |
|---|---|---|
| TestNG | 33/33 passed | `build/reports/tests/test/index.html`, `results/unit/*.xml` |
| Functional (compose) | 13/13 passed ×5 runs (fresh container) | `./run.sh functional` output |
| SAW DAST | not started | blocked on scanning agent token |

**Pre-existing defect found (not in the new code)** — `ApiAuthFilter` validates the decoded token with `accessToken.matches(".*:.*")`. `LoginAPI` appends `makeRandomString()`, 7 random bytes decoded as UTF-8, and when those bytes contain CR/LF/NEL, `.` fails to match. **12 of 300 logins (4%) produced tokens that the existing `GET /api/login` rejected, and all 12 contained a line terminator.** The functional checks work around this by re-logging in until `GET /api/login` accepts the token. A fix (e.g. `Pattern.DOTALL`, or an alphanumeric random suffix) is pending your decision because the app is a POV target.

**Security-hook follow-ups (2026-11-12)**
- **Hardcoded test passwords** (`smoke/api_smoke_test.py`): fixed. Credentials now come from `ALTORO_USER{1,2}_{USERNAME,PASSWORD}` (git-ignored `.env` through compose) and the script exits if they're missing. Rerun: 13/13 passed.
- **`junit:junit:4.13.2` EPL-1.0 license policy**: resolved by replacing JUnit with `org.testng:testng:7.5.1` (Apache-2.0; transitive deps jcommander 1.78, jsr305 3.0.1, webjars jquery 3.5.1). Upgrading couldn't fix it because every JUnit release is EPL. All 33 tests were ported (assertion argument order changed) and pass. No test framework is in the WAR.

---

# Part C — Docker Compose user guide

*Source directory: `docker-compose-user-guide/`*

## C.0 — Plan

*`docker-compose-user-guide/00-plan.md`*

```mermaid
flowchart LR
  T1[T1 Verify commands on live env] --> T2[T2 Write user guide]
  T2 --> T3[T3 Command spot-check]
```

Dependency: `T1 → T2 → T3`

| ID | Task | Tier | Output | Acceptance | Status |
|----|------|------|--------|------------|--------|
| T1 | Exercise stop/start/restart/run on the running stack | Haiku → inline | command transcript | every documented command exits 0 | done |
| T2 | Write the guide | Sonnet → inline | 01-docker-compose-user-guide.md | includes start and stop commands, lifecycle, tests, agent, troubleshooting, mermaid | done |
| T3 | Spot-check the `down`/`up` and profile-stop commands | Haiku → inline | command transcript | app healthy and checks 13/13 after a fresh `up` | done |

## C.1 — User guide

*`docker-compose-user-guide/01-docker-compose-user-guide.md`* — the full operational how-to (start/stop/lifecycle/tests/agent/troubleshooting). Reproduced below.

> Run every `docker compose` command **from inside `api-test-environment/`**. Compose then picks up `docker-compose.yml` and `.env` automatically. Compose project name: `altoro-api-test`; network: `altoro-api-test-net`.

### C.1.1 — What's in the environment

```mermaid
flowchart LR
  subgraph host["Your Mac"]
    B["./run.sh unit<br/>(Gradle + JDK 11)"] --> W["docker/app/altoromutual.war"]
    E[".env<br/>(git-ignored)"]
    P["localhost:8080"]
  end
  subgraph net["Docker network: altoro-api-test-net"]
    A["altoro<br/>Tomcat 9 + AltoroJ<br/>always on"]
    T["api-tests<br/>Python checks<br/>profile: test"]
    F["farcaster<br/>SAW scanning agent<br/>profile: scan"]
  end
  W -->|image build| A
  E -.->|credentials| T
  E -.->|agent token| F
  P --> A
  T -->|http://altoro:8080| A
  F -->|http://altoro:8080| A
  F <-->|tunnel| SAW[("Snyk API & Web")]
```

| Service | Image | Profile | Purpose |
|---|---|---|---|
| `altoro` | `altoro-mutual:api-test` (built from `docker/Dockerfile.app`) | *(default)* | The app on port 8080, with a healthcheck on `/index.jsp` |
| `api-tests` | `python:3.12-slim` | `test` | 13 functional API checks (`smoke/api_smoke_test.py`), runs once and exits |
| `farcaster` | `probely/farcaster-onprem-agent:v3` | `scan` | Snyk API & Web scanning agent, so SAW can reach `http://altoro:8080` |

Profile services start only when you name the profile (`--profile test` / `--profile scan`). A plain `docker compose up` starts only `altoro`.

### C.1.2 — Prerequisites (one-time)

| Requirement | Check |
|---|---|
| Docker Desktop with Compose v2 | `docker compose version` |
| JDK 8–14 for the Gradle 6.5 build (JDK 11 recommended) | `export JAVA_HOME=$HOME/.sdkman/candidates/java/11.0.31-tem` (`run.sh` sets this automatically if it's missing) |
| Free host port 8080 (or set `ALTORO_HOST_PORT` in `.env`) | `lsof -i :8080` |
| Images available locally: `tomcat:9-jdk8`, `python:3.12-slim`, `probely/farcaster-onprem-agent:v3` | `docker images` |

Create `.env`:

```bash
cp .env.example .env
chmod 600 .env
```

Fill in `ALTORO_HOST_PORT`, the two seeded demo users (USER1 owns 800002/800003, USER2 owns 800004/800005), and — only for scanning — `FARCASTER_AGENT_TOKEN` (SAW console › Settings › Scanning Agents › Add Agent). Passwords come from the `PEOPLE` seed in `DBUtil.initDB`.

Build the WAR before the first `up` and after any code change:

```bash
./run.sh unit        # gradle clean build + 33 unit tests, then copies the WAR to docker/app/
```

### C.1.3 — Start and stop: command reference

```mermaid
stateDiagram-v2
  [*] --> NotCreated
  NotCreated --> Running: docker compose up -d --build --wait altoro
  Running --> Stopped: docker compose stop
  Stopped --> Running: docker compose start --wait
  Running --> Running: docker compose restart altoro
  Running --> NotCreated: docker compose down
  Stopped --> NotCreated: docker compose down
  note right of Stopped
    Container and Derby data kept
  end note
  note right of NotCreated
    Containers removed, next up = fresh DB
  end note
```

**Start**

| Goal | Command |
|---|---|
| First start / after a code change | `docker compose up -d --build --wait altoro` |
| Start again after `stop` (reuses container + data) | `docker compose start --wait` |
| Start the scanning agent too | see C.1.5 |

**Stop**

| Goal | Command | Effect |
|---|---|---|
| Pause everything, keep containers and data | `docker compose --profile test --profile scan stop` | containers `exited`; data kept |
| Stop only the app | `docker compose stop altoro` | |
| Stop only the scanning agent | `docker compose --profile scan stop farcaster` | |
| Tear down (remove containers + network) | `docker compose --profile test --profile scan down --remove-orphans` | next `up` = fresh re-seeded DB |
| Tear down + delete the built image | `… down --remove-orphans --rmi local` | next `up --build` rebuilds it |

> Without the profile flags, `stop`/`down` only affect `altoro`. Add `--profile test --profile scan` to include the agent and leftover test containers.

**Restart / status**

```bash
docker compose restart altoro                       # restart Tomcat in place (data kept)
docker compose ps -a                                # state + health
docker compose --profile test --profile scan ps -a  # include profile services
docker compose logs -f altoro                       # follow app logs
docker compose exec altoro bash                     # shell inside the app container
```

`run.sh` shortcuts: `./run.sh test | functional | scan | status | logs [svc] | down`. `run.sh` also adds `docker-compose.corp-ca.yml` automatically when `~/.certs/CombinedCA.pem` exists.

### C.1.4 — Running the tests

```bash
./run.sh unit                                    # 33 TestNG unit tests (host)
open ../build/reports/tests/test/index.html
docker compose --profile test run --rm api-tests # 13 functional checks (app must be running) → OK
```

Exit code `0` = all passed; `1` = a check failed; a `Set ALTORO_USER1_USERNAME…` message = `.env` credentials missing.

Manual calls:

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/login -H 'Content-Type: application/json' \
  -d "{\"username\":\"$ALTORO_USER1_USERNAME\",\"password\":\"$ALTORO_USER1_PASSWORD\"}" \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["Authorization"])')
curl -s -H "Authorization: Bearer $TOKEN" "localhost:8080/api/transactions/search?q=rent"
curl -s -OJ -H "Authorization: Bearer $TOKEN" "localhost:8080/api/statements/download?file=800002-2019-03.csv"
```

### C.1.5 — Scanning agent (Snyk API & Web DAST)

```bash
# 1. put the token in .env:  FARCASTER_AGENT_TOKEN=<token>
# 2. start the app + agent (with corporate CA overlay)
export CORP_CA_BUNDLE=$HOME/.certs/CombinedCA.pem
docker compose -f docker-compose.yml -f docker-compose.corp-ca.yml up -d --wait altoro
docker compose -f docker-compose.yml -f docker-compose.corp-ca.yml --profile scan up -d farcaster
docker compose --profile scan logs -f farcaster        # wait for the "connected" message
# stop / start only the agent
docker compose --profile scan stop farcaster
docker compose --profile scan start farcaster
```

> Without Zscaler, drop the two `-f` flags and `CORP_CA_BUNDLE`. `./run.sh scan` does all of this for you (and exports `CORP_CA_BUNDLE` itself — running the raw `docker compose -f … corp-ca.yml` without exporting it fails with "empty section between colons").

SAW-side helpers:

```bash
./run.sh saw-collection              # upload-ready Postman collection → results/saw-upload/ (mode 600)
./run.sh saw-verify <file>.txt       # serve the SAW domain-verification file at http://altoro:8080/<file>.txt
```

The verification file lives in the container. It survives `stop`/`start` and `restart`, but is **lost on `down` or a rebuild**, so run `saw-verify` again afterwards. The full SAW runbook is in Part D §3 (§8).

### C.1.6 — Data and lifecycle behaviour

| Action | Container | Derby DB (`/home/tomcat/altoro`) | `saw-verify` file | Image |
|---|---|---|---|---|
| `stop` → `start` | kept | **kept** | kept | kept |
| `restart` | kept | **kept** | kept | kept |
| `down` → `up` | recreated | **fresh seed** | lost | kept |
| code change → `./run.sh unit` + `up --build` | recreated | **fresh seed** | lost | rebuilt |

No named volumes are used, so `down` always returns the demo data to its seeded state.

### C.1.7 — Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `COPY app/altoromutual.war: not found` on `up --build` | WAR not built yet | `./run.sh unit` |
| `Bind for 0.0.0.0:8080 failed: port is already allocated` | port in use | set `ALTORO_HOST_PORT=8081` in `.env`, then `up` |
| `up --wait` times out / container `unhealthy` | Tomcat or app failed to deploy | `docker compose logs altoro` |
| Gradle: `Unsupported class file major version` | JDK too new for Gradle 6.5 | `export JAVA_HOME=$HOME/.sdkman/candidates/java/11.0.31-tem` |
| Gradle: `PKIX path building failed` | Zscaler TLS interception | `gradlew` adds `~/.certs/ZscalerRootCA.jks` automatically; check the file exists |
| Occasional `401 loggedIn=false` right after a successful login | existing AltoroJ token bug (~4% of tokens contain CR/LF) | log in again (the checks already retry) |
| Search returns `500` | DB created before the new columns existed | `docker compose down` then `up` (fresh DB) |
| Agent logs show TLS or connection errors | corporate proxy | use the corp-CA overlay; check `CORP_CA_BUNDLE` includes public roots |
| `farcaster` exits immediately | empty or invalid `FARCASTER_AGENT_TOKEN` | fix `.env`, then `docker compose --profile scan up -d farcaster` |

---

# Part D — SAW DAST report

*Source directory: `saw-dast-report/`*

## D.0 — Plan

*`saw-dast-report/00-plan.md`*

```mermaid
flowchart LR
  T1[T1 AlphaPatch research] --> T2[T2 SAW target via MCP]
  T1 --> T3[T3 Local SAW helpers]
  T2 --> T4[T4 Detailed report]
  T3 --> T4
```

Dependency: `T1 → (T2 ‖ T3) → T4`

| ID | Task | Tier | Output | Acceptance | Status |
|----|------|------|--------|------------|--------|
| T1 | Collect SAW guidance from AlphaPatch | Sonnet → inline | 01-alphapatch-findings.md | each claim cites a source URL | done (10 findings) |
| T2 | Create/configure SAW target via MCP | Sonnet → inline | 02-saw-implementation-status.md | target ID returned | **blocked: 403, 0 agents** |
| T3 | `saw-collection`, `saw-verify` helpers | Haiku → inline | run.sh | both helpers run successfully | done |
| T4 | In-detail report with diagrams | Opus → inline | 03-implementation-report.md | covers every deliverable plus a status table | done |

## D.1 — AlphaPatch findings

*`saw-dast-report/01-alphapatch-findings.md`*

```mermaid
mindmap
  root((SAW on altoro:8080))
    Reachability
      Farcaster agent only option
      Add anyway on unresolved domain
    Target definition
      Postman upload, not URL
      OpenAPI needs support for agent auth
    Verification
      txt file or meta tag
      DNS impossible for altoro
      Authorized to Scan form via ask-dast
    Auth
      Auth folder + bearerToken script
      Postman env values
      Second user for BOLA
    Scan
      API normal then API full
      CLI for CI
```

Sources: help.probely.com articles 4615595, 6503388, 13185407, 8178059, 3285602, 3289281, 11406368, 9980964, 1994962; Confluence FBK "Farcaster Scanning Agent Issues" (4340613217), "BOLA – How It Works" (3311764008), "Snyk API & Web Resources 2026" (4245815336); Slack #C06AQ4X07HA (domain verification removal process); Highspot SE training ("API https://juiceshop.local:3000 — agent based internal example").

See D.3 §7.2 for the full table and what each finding means here.

## D.2 — Implementation status

*`saw-dast-report/02-saw-implementation-status.md`*

```mermaid
flowchart TD
  A[list_scanning_agents] -->|count 0| X1[no agent]
  B[list_targets altoro] -->|count 0| X2[no target]
  C[create_api_target_from_postman] -->|403 Forbidden| X3[MCP key read-only]
  D[list_teams] -->|count 0| X3
  X1 & X3 --> BLOCK[DAST not performed]
```

Implemented locally instead:
- `./run.sh saw-collection` writes an upload-ready collection (credentials from `.env`, mode 600, git-ignored). Tested.
- `./run.sh saw-verify <file.txt>` serves the SAW verification file from the app root. Tested: a test file was served with 200, then removed.
- The Farcaster compose service and the CA override were prepared earlier (config validated, not started).

Unblock by either (a) doing the target steps in the SAW UI using the runbook in D.3 §8, or (b) giving the SAW MCP a key with target-write permission, after which the target can be created and configured, the scan started and findings read through the MCP.

## D.3 — Implementation & test report

*`saw-dast-report/03-implementation-report.md`* — the fullest single narrative (executive summary, architecture, security posture, testing, the Docker environment, SAW research, the completion runbook, open items, file index). Reproduced below.

**Scope:** new REST endpoints, Markdown rendering, unit and functional tests, a Docker test environment, and Snyk API & Web (DAST) preparation. (Report date in source: 2026-11-12.)

### D.3.1 — Executive summary

| Area | Status | Evidence |
|---|---|---|
| `GET /api/transactions/search?q=` | ✅ Implemented (parameterized SQL, caller-scoped) | `TransactionSearchAPI.java`, `DBUtil.searchTransactions` |
| `GET /api/statements/download?file=` | ✅ Implemented (allow-listed names, ownership check, canonical-path check) | `TransactionSearchAPI.java` |
| Markdown notes | ✅ CommonMark 0.21.0, HTML escaped, URLs sanitized | `MarkdownUtil.java` |
| Schema and configuration | ✅ `DESCRIPTION`, `NOTES` columns, seed data, 3 app properties | `DBUtil.initDB`, `app.properties` |
| Unit tests | ✅ **33/33 passed** (TestNG 7.5.1) | `build/test-results/test/*.xml` |
| Functional API tests (Docker) | ✅ **13/13 passed**, 5+ consecutive runs on fresh containers | `./run.sh functional` |
| Postman collection | ✅ v2.1, Authentication folder sets `bearerToken` | `api-test-environment/postman/` |
| Farcaster scanning agent (Docker) | ⚙️ Configured, **never started** (no agent token at the time of the report) | `docker-compose.yml` profile `scan` |
| **Snyk API & Web DAST on the new API** | ❌ **Not performed** | see §7 / D.3.7 |

> **Answer to the key question:** No. Snyk API & Web has **not** run a DAST scan on the new API. Three blockers were confirmed:
> 1. The SAW account has **0 scanning agents** (`probely_list_scanning_agents` → `count: 0`), so Farcaster has never connected.
> 2. The API key behind the SAW MCP is **read-only**: `probely_create_api_target_from_postman` returned **403 Forbidden**, and `probely_list_teams` returns 0 teams.
> 3. The internal host `altoro` needs **domain verification** before anything beyond a Lightning scan, and Lightning is web-only.
>
> Everything on the local side (collection, agent container, verification helper) is built and tested, so the scan can start as soon as those three items are resolved (§8 / D.3.8).

### D.3.2 — Architecture

```mermaid
flowchart LR
  subgraph Client
    U[API client / SAW scanner]
  end
  subgraph Tomcat["Tomcat 9 · AltoroJ (ROOT)"]
    F[ApiAuthFilter<br/>Bearer token]
    L[LoginAPI<br/>POST /api/login]
    T[TransactionSearchAPI]
    M[MarkdownUtil<br/>CommonMark]
    D[DBUtil.searchTransactions<br/>PreparedStatement]
    S[(WEB-INF/statements<br/>*.csv)]
  end
  DB[(Derby<br/>TRANSACTIONS)]
  U -->|login| L
  U -->|Authorization: Bearer| F --> T
  T -->|search q| D --> DB
  T -->|notes| M
  T -->|download file| S
```

Request flows and the download decision logic are detailed in A.2/A.4 above; the report's sequence and decision diagrams carry the same logic (validate `q` 1..100 chars; bound LIKE params with `ESCAPE '!'`; filename allow-list regex `^\d+-\d{4}-(0[1-9]|1[0-2])\.(csv|pdf|txt)$`; account-ownership check; canonical-path containment; 404 with no existence leak).

### D.3.3 — Security posture of the new code

| Threat | Control | Verified by |
|---|---|---|
| SQL injection via `q` (CWE-89) | `PreparedStatement`; LIKE wildcards escaped with `ESCAPE '!'` | unit + functional: `' OR '1'='1` → 0 rows |
| Path traversal via `file` (CWE-22) | strict filename regex + canonical-path containment | unit + functional: `../`, `..\`, `%252F`, NUL → 400 |
| IDOR / BOLA | search limited to caller's accounts; download checks account ownership | jdoe → jsmith statement = 404 |
| Stored XSS via notes (CWE-79) | CommonMark `escapeHtml` + `sanitizeUrls` | `<script>`, `<img onerror>`, `javascript:` neutralized |
| Error detail leakage | generic 500 messages | code review |
| Content sniffing | `X-Content-Type-Options: nosniff` | functional test |

> The AltoroJ POV project is intentionally vulnerable elsewhere. The new endpoints are hardened, so SAW should report **no** injection, traversal or XSS findings on them — a "clean" control path in a POV demo. (This is a prediction, not a scan result; see Part E.)

### D.3.4 — Testing

```mermaid
flowchart TB
  subgraph L1["Unit · TestNG 7.5.1 · 33 tests"]
    U1[MarkdownUtilTest · 8]
    U2[DBUtilSearchTest · 8 · embedded Derby]
    U3[TransactionSearchAPITest · 17 · Proxy fakes]
  end
  subgraph L2["Functional · Docker · 13 checks"]
    F1[TransactionSearchTests · 7]
    F2[StatementDownloadTests · 6]
  end
  subgraph L3["DAST · Snyk API & Web"]
    D1[Postman target via Farcaster<br/>NOT RUN]
  end
  L1 --> L2 --> L3
```

Unit: `tests=33 failures=0 errors=0 skipped=0`. Functional: stdlib-only Python in `python:3.12-slim` against `http://altoro:8080`, credentials from `.env`, **13/13 OK**, ≥5 consecutive green runs including fresh containers.

**Defect discovered in the existing code** (not in the new code):

```mermaid
flowchart LR
  A["LoginAPI: token = b64(b64(user):b64(pass):makeRandomString())"] --> B["7 random bytes → UTF-8 string<br/>may contain CR / LF / NEL"]
  B --> C["ApiAuthFilter: accessToken.matches('.*:.*')"]
  C -->|"'.' does not match line terminators"| D["401 for a valid login"]
```

12 of 300 logins (4%) produced tokens the existing `GET /api/login` rejected; all 12 contained a line terminator. Mitigation in tests: re-login until accepted. Product fix not applied (POV-target policy); it's a one-line change (`Pattern.DOTALL` or an alphanumeric random suffix). DAST impact: if SAW's login draws a bad token, that scan session runs unauthenticated.

### D.3.5 — Docker Compose test environment

(See Parts B.3 and C.1 for the full environment. Key design notes:)
- **Host-built WAR** — Gradle in a container would hit Zscaler TLS interception against Maven Central.
- **CA override** — `docker-compose.corp-ca.yml` is added automatically when `~/.certs/CombinedCA.pem` (191 certs) exists; it sets `SSL_CERT_FILE`/`CURL_CA_BUNDLE` for the agent.
- **Agent run mode** — the Farcaster v3 entrypoint tries kernel WireGuard (NET_ADMIN) and falls back to userspace, so no `/dev/net/tun` device is needed.

### D.3.6 — Security-hook remediation log

```mermaid
timeline
  title Stop-hook findings on new code
  Hardcoded test passwords (low) : creds moved to env vars / .env : Postman password blanked : functional 13/13
  junit 4.13.2 EPL-1.0 license (medium) : no non-EPL JUnit exists : migrated to TestNG 7.5.1 (Apache-2.0, CVE-2022-4065 fixed) : unit 33/33
```

### D.3.7 — SAW readiness state & findings

```mermaid
stateDiagram-v2
  [*] --> LocalReady: compose env, collection, helpers ✅
  LocalReady --> AgentConnected: agent token from SAW console ❌ (0 agents)
  AgentConnected --> TargetCreated: write-capable SAW key or UI ❌ (MCP key 403)
  TargetCreated --> DomainVerified: .txt via saw-verify, or verification removal ❌
  DomainVerified --> AuthConfigured: Postman auth bearerToken + 2nd user (BOLA)
  AuthConfigured --> Scanning: API normal / API full
  Scanning --> Findings
  Findings --> [*]
```

**Findings from AlphaPatch that change how this is done (§7.2):**

| # | Finding | Source | Impact here |
|---|---|---|---|
| 1 | The Scanning Agent (Farcaster) is SAW's mechanism for non-internet targets: Docker, Compose, Kubernetes, or a userspace `farcasterd` binary for CI | help.probely.com 4615595, 6503388 | The only supported route; implemented as compose service `farcaster` |
| 2 | "Cannot add the target… domain could not be resolved" is **expected** for agent-based Web/Postman targets; choose **Add anyway** | Confluence FBK "Farcaster Scanning Agent Issues" | Create the target with the reachability check skipped |
| 3 | Non-public URLs can't be used to fetch Postman/OpenAPI for agent targets; **upload the file directly** | same | `./run.sh saw-collection` produces the upload file |
| 4 | OpenAPI agent targets need **support intervention** for dynamic auth | same | Use Postman (this setup) rather than OpenAPI |
| 5 | Postman auth: top-level auth folder, test script `pm.environment.set("bearerToken", …)`, then env values, then Postman target authentication | help.probely.com 13185407, 8178059 | Collection already follows this |
| 6 | Until the domain is verified, only Lightning scans run (web targets only) | help.probely.com 3285602 | Verification is mandatory for an API scan |
| 7 | Verification methods: .txt file, meta tag, DNS TXT/CNAME, or the "Probely Authorized to Scan" form, then a removal request in #ask-dast | help.probely.com 3289281; Slack #C06AQ4X07HA | `altoro` has no DNS → use `saw-verify` (.txt) or request removal |
| 8 | BOLA testing: configure a second user and use the **API normal** or **API full** profile; the first user should own varied private resources | help.probely.com 11406368; FBK "BOLA – How It Works" | USER1 = jsmith (owns 800002/800003), USER2 = jdoe |
| 9 | CLI available (`probely targets add / start-scan`, `scans get`, `findings get`) for CI | help.probely.com 9980964 | A CI follow-up option |
| 10 | Evo COS "Customer Gateway" is for AI pentesting, not SAW DAST | updates.snyk.io | Not applicable |

**Attempted through the SAW MCP:** `probely_list_scanning_agents` → count 0; `probely_list_targets` ("altoro") → count 0; `probely_create_api_target_from_postman` → **403 Forbidden**; `probely_list_teams` → count 0. (Re-verified 2026-11-24, same result — see Part E.)

### D.3.8 — Runbook to complete the DAST scan

```mermaid
sequenceDiagram
  autonumber
  participant You as You (SAW console)
  participant R as run.sh
  participant F as farcaster
  participant SAW as Snyk API & Web
  participant A as altoro:8080
  You->>SAW: Settings › Scanning Agents › Add Agent (copy token)
  You->>R: FARCASTER_AGENT_TOKEN=… in .env
  R->>F: ./run.sh scan
  F->>SAW: connect (agent status: Connected)
  You->>R: ./run.sh saw-collection
  You->>SAW: Add API target › Postman › upload file › URL http://altoro:8080 › Add anyway
  You->>SAW: assign scanning agent
  SAW-->>You: verification file (.txt)
  You->>R: ./run.sh saw-verify <file>.txt
  SAW->>F: verify through tunnel
  F->>A: GET /<file>.txt
  You->>SAW: Postman auth: variable bearerToken → header Authorization, prefix "Bearer "
  You->>SAW: 2nd user (jdoe) · profile API normal
  You->>SAW: Start scan
  SAW->>F: scan traffic
  F->>A: requests
```

1. **Agent:** create it in the SAW console, put the token in `api-test-environment/.env`, run `./run.sh scan`, wait for "connected".
2. **Target:** `./run.sh saw-collection`, then SAW: Add target › API › Postman Collection › upload `results/saw-upload/AltoroJ-TransactionSearch.saw.postman_collection.json`, URL `http://altoro:8080`, **Add anyway**, then assign the agent. *Or* grant the MCP key target-write and it can be created via `probely_create_api_target_from_postman` + `probely_update_target(scanning_agent_id=…)`.
3. **Domain:** verification, then `./run.sh saw-verify <file>.txt` (rerun after any rebuild). If agent-side verification fails, use the "Probely Authorized to Scan" form and ask in #ask-dast.
4. **Auth:** Postman target authentication: variable `bearerToken`, header `Authorization`, prefix `Bearer `. Add jdoe as the second user for BOLA.
5. **Scan:** profile **API normal** first, then **API full**. Track with `probely_get_scan`, pull results with `probely_list_findings`.

### D.3.9 — Open items & risks

| Item | Owner | Note |
|---|---|---|
| Agent token | You | console-only; no MCP tool |
| SAW key permissions | You / SAW admin | MCP key currently read-only (403) |
| Domain verification for `altoro` | You / #ask-dast | .txt via `saw-verify`; agent-side verification not yet observed |
| Agent connectivity through Zscaler | Unverified | CA override prepared; UDP may fall back to TCP (slower) |
| Login token defect (4%) | You (decision) | can cause unauthenticated scan sessions |
| TestNG's transitive `webjars:jquery:3.5.1` | Unverified | not yet scanned by Snyk |
| Nothing committed | You | all changes are uncommitted on `add-api-service` |

---

# Part E — Current status & decisions (this session)

This consolidation was produced on **2026-11-24**. The companion files in this directory carry the
live status and the decisions behind the Farcaster testing prep:

- **`00-plan.md`** — the plan and delegation table for this session's prep work.
- **`01-decisions.md`** — four buckets (decided · re-verified today · open/needs-you · hypotheses), the sequencing cautions, and the single next action.

### Re-verified on the merge date (2026-11-24)

| Check | Result |
|---|---|
| App container `altoro` | **healthy** on `http://localhost:8080` |
| Functional checks | **13/13 OK** (fresh container) |
| Farcaster image `probely/farcaster-onprem-agent:v3` | **pulls OK** behind Zscaler (previously unverified) |
| `scan` + corp-CA compose config | **OK** (with `CORP_CA_BUNDLE` exported) |
| SAW scanning agents / targets / teams | **0 / 0 / 0** — unchanged from the Nov-12 report |
| `.env` `FARCASTER_AGENT_TOKEN` | **empty** |
| Upload collection | refreshed, mode 600, confirmed git-ignored |

### The one blocker and the single next action

The Farcaster **agent token is console-only** and the SAW MCP key cannot create agents or targets, so
the DAST scan cannot start from here. **Next action:** create the Farcaster agent in the SAW console,
put the token in `api-test-environment/.env`, run `./run.sh scan` — then the runbook in **D.3.8** (or the
MCP path, if the key is granted target-write) completes the scan. See `01-decisions.md` O1/O2 for the
read-only-vs-wrong-tenant test to run the moment the agent is created.

---

## Appendix — merge manifest

| # | Merged section | Source file |
|---|---|---|
| A.0–A.5 | Feature: TransactionSearchAPI | `transaction-search-api/00..05` |
| B.0–B.5 | API test environment | `api-test-environment/00..05` |
| C.0–C.1 | Docker Compose user guide | `docker-compose-user-guide/00..01` |
| D.0–D.3 | SAW DAST report | `saw-dast-report/00..03` |
| E | Current status & decisions | `farcaster-test-prep/00-plan.md`, `01-decisions.md` (this session) |

*No source `.md` files were modified or deleted by this merge; this file is a read-only consolidation.*
