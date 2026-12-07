# 00 — Plan: Farcaster DAST testing prep

**Project:** patch-mutual (AltoroJ) · **Branch:** `add-api-service` · **Date:** 2026-11-24
**Goal:** get everything that does *not* need the SAW console ready so a Snyk API & Web (SAW/Probely) scan can start through the **Farcaster** scanning agent the moment the agent token exists, and record every decision.

```mermaid
flowchart LR
  T1[T1 Re-verify live state<br/>SAW + local] --> T4[T4 Decisions doc]
  T2[T2 Bring up app<br/>+ functional baseline] --> T3[T3 Farcaster readiness<br/>image pull + compose config]
  T2 --> T4
  T3 --> T4
  T1 --> T5[T5 Handoff: console steps<br/>token + target]
  T3 --> T5
```

Dependency: `(T1 ‖ (T2 → T3)) → (T4 ‖ T5)` — T3 pulls the image, which needs the daemon T2 starts, so T2 precedes T3 (matches the diagram).

| ID | Task | Tier | Output | Acceptance | Status |
|----|------|------|--------|------------|--------|
| T1 | Re-verify SAW account + local state (report is 12 days old) | Sonnet → inline | `01-decisions.md` §2 | agents/targets/teams counts + `.env`/Docker state captured | ✅ done |
| T2 | Start Docker, build+run app, functional baseline | Sonnet → inline | running `altoro` container | app healthy; 13/13 functional on fresh container | ✅ done |
| T3 | Farcaster readiness: pull agent image, validate `scan`+corp-CA compose | Sonnet → inline | pulled image, config OK | `docker pull` succeeds behind Zscaler; `compose … --profile scan config` OK | ✅ done |
| T4 | Decisions summary (cross-cutting synthesis → Opus) | Opus → inline | `01-decisions.md` | four buckets, each item sourced, mermaid, no secrets | ✅ done |
| T5 | Console handoff runbook | Sonnet → inline | `01-decisions.md` §"Next action" + saw-dast-report §8 | exact ordered steps the user runs in the SAW console | ✅ done |
| T6 | Merge all 18 project markdown files into one doc | Sonnet → inline | `02-consolidated-documentation.md` | every source file present, headings/diagrams preserved, TOC + merge manifest, no secrets | ✅ done |

All tasks done inline by the orchestrator: full context was already loaded and the actions are small/sequential, so a handoff would only lose detail.

## What preparing means here

The hard blocker is unchanged: the Farcaster **agent token is console-only**, and the SAW MCP key cannot create agents or targets (see `01-decisions.md`). So "prepare" = finish every step that doesn't need that token, then hand off. Every transition past `LocalReady` in the readiness view below needs the user.

```mermaid
stateDiagram-v2
  [*] --> LocalReady
  LocalReady --> AgentConnected: agent token (SAW console) ❌
  AgentConnected --> TargetCreated: write-capable key or UI ❌
  TargetCreated --> DomainVerified: .txt via saw-verify ❌
  DomainVerified --> AuthConfigured: Postman bearerToken + 2nd user
  AuthConfigured --> Scanning: API normal → API full
  Scanning --> Findings
  note right of LocalReady
    Done 2026-11-24:
    app healthy, functional 13/13,
    farcaster:v3 pulled, scan compose OK,
    upload collection refreshed
  end note
```
