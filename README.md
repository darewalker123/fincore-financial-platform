# FinCore

FinCore is a Java 17-targeted Spring Boot modular monolith that demonstrates authenticated accounts, atomic INR deposits/withdrawals/transfers, a double-entry journal, transaction idempotency, and CSV reconciliation. It includes a responsive, same-origin web UI with a playful Gen Z voice and a clean, finance-forward visual style.

> **Project status:** This is an educational backend foundation, not a production banking system. `mvn verify` passes, and the application was started against an isolated local PostgreSQL 18 cluster for HTTP smoke checks. The Docker-backed integration tests were skipped because Docker is unavailable here. Read the limitations below before treating untested behavior as verified.

## Stack and structure

- Java 17, Spring Boot 3.5, Spring MVC, Spring Data JPA, Spring Security, Bean Validation
- PostgreSQL with Flyway migrations; JWT (JJWT) and BCrypt
- Springdoc OpenAPI, Apache Commons CSV, JUnit 5 / Mockito, Testcontainers dependencies
- Responsive HTML/CSS/vanilla JavaScript UI served by Spring Boot (no frontend build step or third-party font request)

```text
com.fincore
  account/          account API, entity, repository
  audit/            append-only audit writer
  common/           API errors and exception mapping
  config/           security, OpenAPI, optional privileged-user bootstrap
  ledger/           immutable posted journal entries
  reconciliation/   CSV batches, imported rows, matching results
  resources/static/ responsive FinCore UI (HTML, CSS, JavaScript)
  security/         JWT parser/filter
  transaction/      posting, locking, idempotency, ledger API
  user/             registration, login, profile
```

```mermaid
flowchart LR
 Client --> Security[JWT security]
 Security --> API[Feature APIs]
 API --> Services[Transactional services]
 Services --> JPA[Spring Data JPA]
 Services --> Audit[Audit log]
 JPA --> PG[(PostgreSQL)]
 PG --> Flyway[Flyway schema]
```

## Accounting and posting

Account balances are cached operational balances updated under PostgreSQL pessimistic write locks. Each posted operation creates two equal journal lines in the same database transaction. For transfer, debit the source account and credit the destination. Deposits debit `SYS:SETTLEMENT` and credit the customer account; withdrawals debit the customer account and credit `SYS:SETTLEMENT`. The service checks the debit/credit totals, and deferred PostgreSQL triggers require one debit and one equal credit before commit and require each customer account balance to equal its journal total. A database trigger rejects ledger updates/deletes. Corrections use a new compensating reversal transaction; the original remains unchanged. A reversal can be posted once, requires the affected accounts to be active, and a deposit or transfer reversal requires enough balance to debit the receiving account.

```mermaid
sequenceDiagram
 Client->>API: POST transaction + idempotency key
 API->>DB: Acquire key advisory lock (if key supplied)
 API->>DB: Lock accounts in account-number order
 API->>API: Validate owner, status, currency and funds
 API->>DB: Update balances + transaction + 2 ledger lines + idempotency + audit
 DB-->>Client: Commit, then return transaction
```

The lock and transaction are PostgreSQL-specific. A supplied key is serialized with a PostgreSQL transaction advisory lock. Reusing a key with the same canonical request returns the original transaction; a different request receives 409. Requests without a key can be repeated and will post again.

## Reconciliation

Operations and admin roles can upload a CSV up to 5 MB / 10,000 records with headers:

```csv
transaction_reference,transaction_date,amount,type,description
<internal-transaction-uuid>,2026-12-05,250.00,DEPOSIT,Counter deposit
```

The importer validates all rows before saving a batch, preserves accepted source rows, and creates a result per row. The reference must be the internal transaction UUID. Repeated references within a file are `DUPLICATE`; unknown/non-UUID references are `MISSING_INTERNAL`; amount and date (one-day UTC tolerance) mismatches are classified. A type mismatch is `UNMATCHED`. Reconciliation never changes balances. This initial matcher is intentionally deterministic and does not attempt fuzzy/ambiguous matching or deduplicate across separate batches.

```mermaid
flowchart TD
 CSV[CSV upload] --> Validate[Validate headers and rows]
 Validate --> Batch[Persist batch and source rows]
 Batch --> Match[Reference and field comparison]
 Match --> Results[Persist result statuses]
 Results --> Report[Batch report]
```

## Run locally

### Windows local setup

With Java and PostgreSQL installed, run these in PowerShell from the project folder:

```powershell
.\start-local.ps1
```

This builds the app, creates a separate development cluster in `work/pgdata-local`, starts PostgreSQL bound to loopback on port 55432, and runs FinCore on port 8080. The script creates a fresh JWT secret for that run. Stop both processes with `.\stop-local.ps1`.

### Docker setup

Prerequisites: JDK 17, Maven 3.9+, Docker Compose. Create a local `.env` from `.env.example`, replace every example secret, then run:

```powershell
docker compose up --build
```

This starts PostgreSQL with a persistent volume and the application. Flyway applies `src/main/resources/db/migration`. For a host-run app, start only `db` with `docker compose up -d db`, then set the environment values from `.env.example` and run `mvn spring-boot:run`.

Set `JWT_SECRET` to at least 32 bytes. Optional development bootstrap users are created only when both `FINCORE_ADMIN_EMAIL` and `FINCORE_ADMIN_PASSWORD` (and/or the operations pair) are set. Passwords must be at least 12 characters and are BCrypt-hashed. Do not use these development bootstrap values in a deployed environment.

Swagger UI: [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html). OpenAPI JSON: `/v3/api-docs`. Operations have summaries and request/response schemas, and the specification marks public authentication routes separately from JWT-protected routes; role restrictions are described for account-status and reconciliation operations.

The customer interface is served at [http://localhost:8080/](http://localhost:8080/). Sign up or sign in there to manage accounts and money moves. The “Money decoded” area is optional; the dashboard and actions stay focused on the product. OPERATIONS and ADMIN users also see the statement matching screen. The interface uses the same backend APIs, does not invent balances, and keeps its session token in `sessionStorage` for the current browser tab.

## API summary

| Method | Endpoint | Access |
|---|---|---|
| POST | `/api/v1/auth/register` | Public; role is always CUSTOMER |
| POST | `/api/v1/auth/login` | Public |
| GET | `/api/v1/auth/me` | Authenticated |
| POST / GET | `/api/v1/accounts` | Authenticated; own accounts |
| PATCH | `/api/v1/accounts/{accountNumber}/status` | OPERATIONS / ADMIN; close only at zero balance |
| GET | `/api/v1/accounts/{accountNumber}` | Authenticated; own account |
| GET | `/api/v1/accounts/{accountNumber}/balance` | Authenticated; own account |
| POST | `/api/v1/transactions/deposit` | Authenticated; own account |
| POST | `/api/v1/transactions/withdraw` | Authenticated; own account |
| POST | `/api/v1/transactions/transfer` | Authenticated; own source and destination |
| POST | `/api/v1/transactions/{id}/reversal` | Authenticated; transaction owner; optional idempotency key |
| GET | `/api/v1/transactions/{id}` | Authenticated; transaction owner |
| GET | `/api/v1/transactions/account/{number}` | Authenticated; own account |
| GET | `/api/v1/transactions/{id}/ledger` | Authenticated; transaction owner |
| POST | `/api/v1/reconciliation/upload` | OPERATIONS / ADMIN |
| GET | `/api/v1/reconciliation/batches[/{id}]` | OPERATIONS / ADMIN |
| GET | `/api/v1/reconciliation/batches/{id}/results` | OPERATIONS / ADMIN |
| GET | `/api/v1/reconciliation/batches/{id}/report` | OPERATIONS / ADMIN |

The account list, per-account transaction history, and reconciliation batch list are paginated. They accept `page` (zero-based, default `0`) and `size` (default `50`, maximum `100`) and return `content`, `page`, `size`, `totalElements`, `totalPages`, and `last`. Results are ordered newest-first with a stable ID tie-breaker.

Send `Authorization: Bearer <accessToken>`. For transaction creation and reversals, optionally send `X-Idempotency-Key: <unique-client-key>`. A repeated reversal request returns the existing reversal instead of posting another one.

Only OPERATIONS and ADMIN users can change an account status. `ACTIVE` and `FROZEN` accounts may transition between those states. An account can be closed only with a zero balance, and `CLOSED` is terminal. Status changes lock the account row and create an audit event, so they serialize with concurrent money moves.

Example request sequence:

```http
POST /api/v1/auth/register
Content-Type: application/json
{"email":"student@example.com","password":"local-demo-pass-123","fullName":"Demo Customer"}

POST /api/v1/auth/login
Content-Type: application/json
{"email":"student@example.com","password":"local-demo-pass-123"}

POST /api/v1/accounts
Authorization: Bearer <accessToken>
Content-Type: application/json
{"accountType":"SAVINGS"}

POST /api/v1/transactions/deposit
Authorization: Bearer <accessToken>
X-Idempotency-Key: deposit-demo-001
Content-Type: application/json
{"accountNumber":"<account-number>","amount":250.00}
```

## Tests and verification

Run `mvn verify` with Java 17 and Docker available. Latest local result: **BUILD SUCCESS** using IntelliJ IDEA's bundled Maven; 21 tests total, 11 passed, 0 failed, and 10 PostgreSQL/Testcontainers integration tests skipped because Docker was unavailable. The passing unit suite covers account status rules, pagination bounds, reversal journal sides, and exception mapping. The skipped integration cases cover authentication token rejection, transaction posting, reversal, concurrency, atomic rollback, database ledger invariants, and reconciliation result matching.

Additional checks against the isolated PostgreSQL 18 cluster verified registration/login, account creation, deposit retry, transfer and reversal balances, balanced journal entries, idempotency collision 409, cross-customer account lookup 404, CSV exact/mismatch/duplicate/missing classifications with audit events, account-status authorization (customer 403, operations allowed), paginated account/history/batch responses, concurrent withdrawals (one success and one insufficient-funds response), rollback after a forced ledger insert failure, and database rejection of unbalanced posts, balance drift, and ledger deletion. The generated OpenAPI auth requirements were inspected, and the UI source passes `node --check`. These checks supplement but do not replace the Docker-backed automated integration tests.

GitHub Actions runs `mvn verify` on Java 17. The workflow file is present but has not been executed here.

## Database notes

Flyway is the schema source of truth and Hibernate runs in `validate` mode. Tables include users, accounts, financial transactions, ledger entries, idempotency records, reconciliation batches, imported rows, results, and audit events. Amount columns are `NUMERIC(19,2)` and account balances have a nonnegative check constraint. The audit writer stores only action identifiers and safe transaction/account metadata, not credentials or tokens. A successful statement upload records both `RECONCILIATION_UPLOADED` and `RECONCILIATION_COMPLETED` against the batch, with record, match, and exception counts. These events commit atomically with the batch and results.

## Limitations and next work

- Docker Compose and the ten Testcontainers integration tests still need to be run in a Docker-enabled environment. This environment has no Docker executable. The local app and manual checks used PostgreSQL 18 directly, not through the container configuration.
- Future hardening: retention controls, rate limiting, production key management/rotation, and a full admin user-management workflow. Development bootstrap seeding is environment-gated.
- A production accounting ledger still needs formal chart-of-accounts semantics and a fuller settlement-account model. The current database invariants protect posted transaction balance and customer-account balance consistency.
