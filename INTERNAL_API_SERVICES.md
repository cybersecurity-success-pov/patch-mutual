# Patch Mutual — Internal API Services Summary

This document captures the codebase findings, implementation steps taken, architecture diagrams, and specifications for the 10 new internal API services added to `patch-mutual/`.

---

## 1. Codebase Findings

Inspecting `patch-mutual/` revealed the following architecture and constraints:

| Aspect | Finding |
| --- | --- |
| **Application** | Patch Mutual (AltoroJ / AltoroMutual) — Java web application packaged as `altoromutual.war` via Gradle |
| **Java Compatibility** | `sourceCompatibility = "1.7"` and `targetCompatibility = "1.7"` for `src/` (main); Java 8 for `test/java/` (TestNG 7.5.1) |
| **REST Framework** | Jersey 2.27 (`org.glassfish.jersey.servlet.ServletContainer`) configured in `WebContent/WEB-INF/web.xml` |
| **API Registration** | `AltoroAPI` (`@ApplicationPath("api")`) automatically scans `com.ibm.security.appscan.altoromutual.api` and registers `ApiAuthFilter` |
| **Authentication** | `ApiAuthFilter` enforces `Authorization: Bearer <token>` on all endpoints unless annotated with `@PermitAll` |
| **JSON Library** | `org.apache.wink.json4j.JSONObject` and `JSONArray` |
| **User & Account Resolution** | `OperationsUtil.getUser(request)` resolves the authenticated `User`, whose accounts are loaded via `DBUtil` (embedded Apache Derby) |
| **Existing API Resources** | `LoginAPI`, `LogoutAPI`, `AccountAPI`, `TransferAPI`, `FeedbackAPI`, `AdminAPI`, `TransactionSearchAPI` |

---

## 2. Steps Taken

1. **Explored the repository** — Inspected `build.gradle`, `WebContent/WEB-INF/web.xml`, `AltoroAPI.java`, `ApiAuthFilter.java`, `AccountAPI.java`, `TransactionSearchAPI.java`, `Account.java`, `User.java`, and `TransactionSearchAPITest.java`.
2. **Verified baseline build** — Ran `./gradlew test` to confirm the existing build and TestNG suite passed cleanly.
3. **Created shared internal API support** — Added `InternalApiSupport.java` containing the Patch Mutual reference fund catalog (`PMGX`, `PMIX`, `PMBF`, `PMBL`, `PMMM`), authenticated user/account resolution, account-ownership checks, and standardized JSON response/error builders.
4. **Implemented 10 internal API services** — Added 10 Java 7-compatible JAX-RS resource classes under `src/com/ibm/security/appscan/altoromutual/api/` mounted under `/api/internal/*`.
5. **Added unit tests** — Created `test/java/com/ibm/security/appscan/altoromutual/api/InternalServicesAPITest.java` covering all 10 services, including happy paths, input validation, and caller-scoped authorization checks.
6. **Verified with Gradle** — Ran `./gradlew test`; all 43 tests (33 existing + 10 new) passed with `BUILD SUCCESSFUL`.

```mermaid
flowchart LR
    A[1. Inspect Codebase] --> B[2. Baseline ./gradlew test]
    B --> C[3. Add InternalApiSupport]
    C --> D[4. Implement 10 Internal APIs]
    D --> E[5. Add InternalServicesAPITest]
    E --> F[6. Verify ./gradlew test<br/>43/43 Passed]
```

---

## 3. Architecture & Request Flow

```mermaid
flowchart TB
    Client[API Client<br/>Bearer Token] --> Filter[ApiAuthFilter<br/>Validates Bearer Token]
    Filter --> Router[AltoroAPI<br/>@ApplicationPath 'api']

    subgraph InternalServices["10 New Internal API Services (/api/internal/*)"]
        S1[FundCatalogAPI<br/>/internal/funds]
        S2[NavPricingAPI<br/>/internal/nav]
        S3[PortfolioSummaryAPI<br/>/internal/portfolio]
        S4[FundOrderAPI<br/>/internal/orders]
        S5[DividendScheduleAPI<br/>/internal/dividends]
        S6[WatchlistAPI<br/>/internal/watchlist]
        S7[RiskProfileAPI<br/>/internal/risk-profile]
        S8[AutoInvestAPI<br/>/internal/auto-invest]
        S9[TaxDocumentAPI<br/>/internal/tax-documents]
        S10[AdvisorNoteAPI<br/>/internal/advisor-notes]
    end

    Router --> S1 & S2 & S3 & S4 & S5 & S6 & S7 & S8 & S9 & S10

    S1 & S2 & S4 & S6 & S8 --> Support[InternalApiSupport<br/>Fund Catalog & Helpers]
    S3 & S4 & S6 & S7 & S8 & S9 & S10 --> Ops[OperationsUtil & DBUtil<br/>User & Account Ownership]
```

### Account-Scoped Write Flow (e.g., `FundOrderAPI` / `AutoInvestAPI`)

```mermaid
sequenceDiagram
    participant C as Client
    participant F as ApiAuthFilter
    participant API as FundOrderAPI / AutoInvestAPI
    participant S as InternalApiSupport
    participant DB as OperationsUtil / DBUtil

    C->>F: POST /api/internal/orders (Bearer token + JSON)
    F->>DB: Validate credentials
    alt Invalid Token
        F-->>C: 401 Unauthorized
    else Valid Token
        F->>API: Forward request
        API->>S: resolveUser(request)
        S->>DB: OperationsUtil.getUser(request)
        API->>S: ownsAccount(user, accountId)
        alt Account not owned by caller
            API-->>C: 403 Forbidden
        else Valid ticker, amount & ownership
            API-->>C: 201 Created (Order / Plan JSON)
        end
    end
```

---

## 4. Internal API Services Reference

All 10 services live in `src/com/ibm/security/appscan/altoromutual/api/`, extend `AltoroAPI`, return `application/json`, and require a valid `Authorization: Bearer <token>` header.

### 1. `FundCatalogAPI` — `/api/internal/funds`
- **`GET /api/internal/funds?category=<optional>`** — Lists Patch Mutual's mutual funds (`PMGX`, `PMIX`, `PMBF`, `PMBL`, `PMMM`) with ticker, name, category, NAV, daily change, expense ratio, YTD return, risk rating, and minimum investment. Supports case-insensitive `category` filtering.
- **`GET /api/internal/funds/{ticker}`** — Returns full details for a single fund ticker (`404` if unknown).

### 2. `NavPricingAPI` — `/api/internal/nav`
- **`GET /api/internal/nav/{ticker}`** — Returns latest Net Asset Value (NAV), previous NAV, daily change, percent change, and valuation date (`404` if unknown).
- **`GET /api/internal/nav/{ticker}/history?days=7`** — Returns recent historical NAV points (`days` defaults to `7`, must be `1..30`; returns `400` if out of range).

### 3. `PortfolioSummaryAPI` — `/api/internal/portfolio`
- **`GET /api/internal/portfolio/summary`** — Aggregates the authenticated caller's accounts from `OperationsUtil.getUser(request)`, returning `username`, `accountCount`, `totalCashBalance`, and per-account balances.

### 4. `FundOrderAPI` — `/api/internal/orders`
- **`GET /api/internal/orders`** — Lists mutual fund orders submitted by the authenticated caller.
- **`POST /api/internal/orders`** — Submits a `BUY` or `SELL` order.
  - Payload: `{"accountId": "800002", "ticker": "PMGX", "side": "BUY", "amount": 1000}`
  - Validates ticker, `side` (`BUY`|`SELL`), positive `amount`, and caller ownership of `accountId` (`403` if not owned). Returns `201 Created` with estimated shares based on current NAV.

### 5. `DividendScheduleAPI` — `/api/internal/dividends`
- **`GET /api/internal/dividends?ticker=<optional>`** — Returns upcoming dividend and capital-gains distribution schedules (`ticker`, `exDate`, `payDate`, `amountPerShare`, `type`), optionally filtered by fund ticker.

### 6. `WatchlistAPI` — `/api/internal/watchlist`
- **`GET /api/internal/watchlist`** — Lists the caller's watched funds with current fund metadata.
- **`POST /api/internal/watchlist`** — Adds a valid fund ticker (`{"ticker": "PMBL"}`) to the caller's watchlist (`201 Created`).
- **`DELETE /api/internal/watchlist/{ticker}`** — Removes a ticker from the caller's watchlist (`200 OK` or `404 Not Found`).

### 7. `RiskProfileAPI` — `/api/internal/risk-profile`
- **`GET /api/internal/risk-profile`** — Returns the caller's investor risk tolerance (default: `BALANCED`) and recommended target asset allocation (`equityPercent`, `fixedIncomePercent`, `moneyMarketPercent`).
- **`POST /api/internal/risk-profile`** — Updates `riskTolerance` (`CONSERVATIVE`, `MODERATE`, `BALANCED`, `GROWTH`, `AGGRESSIVE`) and returns the recalculated target allocation (`400` on invalid value).

### 8. `AutoInvestAPI` — `/api/internal/auto-invest`
- **`GET /api/internal/auto-invest`** — Lists the caller's active systematic investment plans (SIPs).
- **`POST /api/internal/auto-invest`** — Creates a recurring investment plan.
  - Payload: `{"accountId": "800002", "ticker": "PMIX", "amount": 250, "frequency": "MONTHLY"}`
  - Validates ticker, `frequency` (`WEEKLY`|`BIWEEKLY`|`MONTHLY`), positive `amount`, and caller account ownership (`403` if not owned). Returns `201 Created`.

### 9. `TaxDocumentAPI` — `/api/internal/tax-documents`
- **`GET /api/internal/tax-documents?year=<optional>`** — Lists available tax document metadata (`1099-DIV`, `1099-B` for tax years `2025` and `2024`) scoped to the caller's accounts, with optional `year` filtering.

### 10. `AdvisorNoteAPI` — `/api/internal/advisor-notes`
- **`GET /api/internal/advisor-notes`** — Lists portfolio advisor notes scoped to the authenticated caller.
- **`POST /api/internal/advisor-notes`** — Adds a new advisor note (`{"subject": "...", "note": "..."}`), validating both fields are non-empty (`400` if missing, `201 Created` on success).

---

## 5. Files Added

- `src/com/ibm/security/appscan/altoromutual/api/InternalApiSupport.java`
- `src/com/ibm/security/appscan/altoromutual/api/FundCatalogAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/NavPricingAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/PortfolioSummaryAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/FundOrderAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/DividendScheduleAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/WatchlistAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/RiskProfileAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/AutoInvestAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/TaxDocumentAPI.java`
- `src/com/ibm/security/appscan/altoromutual/api/AdvisorNoteAPI.java`
- `test/java/com/ibm/security/appscan/altoromutual/api/InternalServicesAPITest.java`
