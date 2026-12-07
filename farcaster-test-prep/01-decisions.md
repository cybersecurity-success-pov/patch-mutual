# 01 — Decisions: Farcaster DAST testing prep

**Project:** patch-mutual (AltoroJ) · **Branch:** `add-api-service` · **Date:** 2026-11-24

This records the decisions behind preparing a Snyk API & Web (SAW / Probely) DAST scan of the new
`TransactionSearchAPI`, run through the on-prem **Farcaster** scanning agent because the target
(`http://altoro:8080`) is not internet-reachable. Four buckets: what is **decided**, what was
**re-verified today**, what is **open and needs you**, and what is still only a **hypothesis**.

```mermaid
flowchart TD
  D[Decided<br/>settled, sourced] --> READY{Local side ready}
  V[Re-verified 2026-11-24] --> READY
  READY -->|yes| OPEN[Open — needs you]
  OPEN --> SCAN[Scan can start]
  H[Hypotheses<br/>not yet facts] -.informs.-> OPEN
```

---

## 1. Decided (settled; source in brackets)

| # | Decision | Why | Source |
|---|----------|-----|--------|
| D1 | Reach the internal target with the **Farcaster scanning agent**, as compose service `farcaster` (profile `scan`) | Only supported route for a non-internet target | `saw-dast-report/03` §7.2 F1; `docker-compose.yml` |
| D2 | **Postman collection**, not OpenAPI | OpenAPI agent targets need SAW support intervention for dynamic auth; Postman doesn't | `saw-dast-report/03` §7.2 F4 |
| D3 | **Upload** the collection file, not fetch by URL | SAW can't fetch collections from non-public URLs for agent targets | `saw-dast-report/03` §7.2 F3; `run.sh saw-collection` |
| D4 | Create the target with **"Add anyway"** (skip reachability) | "domain could not be resolved" is expected for agent targets | `saw-dast-report/03` §7.2 F2 |
| D5 | **Host-built WAR**, not a build inside the container | Gradle in a container hits Zscaler TLS interception against Maven Central | `saw-dast-report/03` §5 |
| D6 | **TestNG 7.5.1**, not JUnit, for unit tests | Every JUnit release is EPL-1.0 (fails the license policy); TestNG is Apache-2.0 | `api-test-environment/05` |
| D7 | BOLA setup: **USER1 = jsmith** (owns 800002/800003), **USER2 = jdoe** | API normal/full profile needs a second user; USER1 owns varied private resources | `saw-dast-report/03` §7.2 F8 |
| D8 | Scan profile order: **API normal → API full** | Order is from §8; running normal first as a faster validation pass before the longer full scan is my reasoning, not stated in the sources. BOLA works under either profile (F8) | `saw-dast-report/03` §8, F8 |
| D9 | Domain verification via **`.txt` file** served by `run.sh saw-verify` | `altoro` has no public DNS, so DNS/meta-tag methods don't apply | `saw-dast-report/03` §7.2 F7 |
| D10 | **Do not fix** the 4% login-token defect as part of this prep | POV-target policy: keep patch-mutual vulnerable; not remediate unasked | memory `appsec-pov-role`; `05` |

### 1a. Decided — API & environment (the system under test)

These were settled when the API was built; they define what SAW will scan and why the new code is the "clean control path" in the POV.

| # | Decision | Why | Source |
|---|----------|-----|--------|
| A1 | Two endpoints under `/api`, both **require the Bearer token** (`ApiAuthFilter`); documented 400/401/404/500 status codes | consistent auth + predictable surface for the scanner | `transaction-search-api/04` |
| A2 | Search uses a **`PreparedStatement`**, LIKE wildcards escaped with `ESCAPE '!'`, results **scoped to the caller's accounts** | SQLi (CWE-89) + IDOR/BOLA controls — SAW should find none on these | `transaction-search-api/02`, `04` |
| A3 | Download uses a **strict filename allow-list regex + canonical-path containment + ownership check**; other users' statements return **404** (no existence leak) | path traversal (CWE-22) + BOLA controls | `transaction-search-api/04` |
| A4 | Notes rendered with **CommonMark 0.21.0**, `escapeHtml(true)` + `sanitizeUrls(true)` | stored-XSS (CWE-79) control | `transaction-search-api/03`, `04` |
| A5 | New `DESCRIPTION`/`NOTES` columns are **nullable**; search is capped by `transactions.search.maxResults` (clamped 1–1000) | keeps existing `transferFunds` INSERTs working; bounds result size | `transaction-search-api/01` |
| A6 | Test environment runs the app as `altoro` (Tomcat 9), **fresh re-seeded Derby DB per container**, no named volumes | reproducible scan target; `down`/rebuild resets demo data **and** wipes the verification `.txt` | `docker-compose-user-guide/01` §6 |

---

## 2. Re-verified today (2026-11-24)

The previous report is dated 2026-11-12; these were re-checked this session because the SAW side could
have changed.

| Check | Result | How |
|-------|--------|-----|
| SAW scanning agents | **0** | `probely_list_scanning_agents` → `count: 0` |
| SAW targets (search "altoro") | **0** | `probely_list_targets` → `count: 0` |
| SAW teams | **0** | `probely_list_teams` → `count: 0` |
| SAW key self-identity | **not determinable via MCP** | the MCP has no self-identity call (`get_user` requires a `userId`), so whether the key is read-only or bound to an empty/wrong tenant is unresolved — see O2 |
| `.env` agent token | **empty** | `FARCASTER_AGENT_TOKEN=` |
| Docker daemon | was **down**, started this session | `open -a Docker`, then `docker info` |
| App source vs WAR | **no files newer** than the Nov-12 WAR → no rebuild needed | `find … -newer build/libs/altoromutual.war` |
| App container | **healthy** at `http://localhost:8080` | `./run.sh functional` |
| Functional checks | **13/13 OK** on a fresh container | `./run.sh functional` |
| Farcaster image `v3` | **pulls OK behind Zscaler** (previously unverified) | `docker pull probely/farcaster-onprem-agent:v3` |
| `scan` + corp-CA compose | **config OK** | `docker compose … --profile scan config` (with `CORP_CA_BUNDLE` exported, as `run.sh` does) |
| Upload collection | **refreshed**, mode `600`, git-ignored | `./run.sh saw-collection` |

```mermaid
flowchart LR
  subgraph Local["Local — ready ✅"]
    A[altoro healthy] --- B[functional 13/13]
    B --- C[farcaster:v3 pulled]
    C --- E[scan compose OK]
    E --- F[upload collection refreshed]
  end
  subgraph SAW["SAW cloud — still blocked ❌"]
    G[0 agents] --- H[0 targets]
    H --- I[0 teams / key can't write]
  end
  Local -->|needs token + target| SAW
```

---

## 3. Open — needs you (decisions I can't make or act on)

| # | Open item | Options | Default / recommendation |
|---|-----------|---------|--------------------------|
| O1 | **Agent token** — console-only; no MCP/API tool creates it | SAW console → Settings › Scanning Agents › Add Agent | Create it, paste into `api-test-environment/.env` as `FARCASTER_AGENT_TOKEN=` (do **not** paste it into chat). **Decisive tenant test:** right after you create it, I rerun `probely_list_scanning_agents` — if it still shows 0, the MCP key is bound to a different tenant than your console (→ O2b), not merely read-only |
| O2 | **SAW MCP key — read-only vs. wrong tenant** (unresolved: 0 agents/targets/teams and a prior 403 fit either) | (a) if same tenant but read-only: grant the key target-write, then I create/configure the target via MCP; (b) if a different/empty tenant (per the O1 test): get a key for the tenant your agent lives in, or do the target steps in the SAW UI | Settle it with the O1 test first, then pick (a) or (b) |
| O3 | **4% login-token defect** — `ApiAuthFilter` regex `.*:.*` rejects tokens with CR/LF/NEL; ~4% of logins | leave (POV policy) and re-run if a scan session lands unauthenticated; or one-line fix (`Pattern.DOTALL`) | **leave it** (per D10); check scan auth status afterward |
| O4 | **Domain verification route** for `altoro` | `.txt` via `run.sh saw-verify` (agent-side, not yet observed working); or "Probely Authorized to Scan" form + removal in `#ask-dast` | try `.txt` first; fall back to the form |

---

## 4. Hypotheses — not yet facts

| # | Claim | Status |
|---|-------|--------|
| P1 | SAW will report **no** SQLi / path-traversal / XSS on the new endpoints (they're hardened) | **prediction**, not a scan result — the point of running the DAST is to confirm it |
| P2 | Farcaster connects to SAW cloud through Zscaler (WireGuard UDP, TCP fallback) | **unverified** — image pulls, but the tunnel can't be tested until a real token connects the agent |
| P3 | Agent-side `.txt` domain verification works for an internal host | **unobserved** — only the local serve half (`saw-verify`) is tested |

---

## 5. Sequencing cautions (don't trip over these)

```mermaid
sequenceDiagram
  participant You as You (SAW console)
  participant R as run.sh
  participant F as farcaster
  participant SAW as SAW cloud
  You->>SAW: Add Agent → copy token
  You->>R: token into .env, ./run.sh scan
  R->>F: agent connects
  You->>R: ./run.sh saw-collection
  You->>SAW: Add API target → Postman upload → http://altoro:8080 → Add anyway → assign agent
  SAW-->>You: verification .txt filename (only issued after target exists)
  You->>R: ./run.sh saw-verify <file>.txt
  Note over R,F: do NOT rebuild the container between saw-verify and the scan —<br/>up --build wipes the .txt and the Derby DB
  You->>SAW: Postman auth bearerToken → Authorization: Bearer; add jdoe (BOLA)
  You->>SAW: Start scan (API normal → API full)
```

- The verification `.txt` and the seeded Derby DB live **inside** the `altoro` container; a rebuild (`up --build`) wipes both. Don't rebuild between `saw-verify` and the scan.
- SAW issues the verification filename **only after** the target exists, so that step can't be pre-staged.
- Nothing is committed — all changes stay uncommitted on `add-api-service` by design.
- No secrets in this directory: it is **not** git-ignored (unlike `.env` and `results/`). Token/passwords/collection contents stay out of it.

---

## Next action (single)

**Create the Farcaster agent in the SAW console** (Settings › Scanning Agents › Add Agent), put the token
in `api-test-environment/.env`, and run `./run.sh scan`. Then tell me whether you want the target created
via the SAW MCP (needs a write-capable key — O2a) or in the UI (O2b), and I'll drive the rest.
The full ordered runbook is in `saw-dast-report/03-implementation-report.md` §8.
