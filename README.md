# Payroll Management System Platform

A cloud-native, microservices-based **payroll platform** built with Java 21, Spring Boot 3.4, Spring Cloud 2024.0, Spring AI and a React UI. Microsoft Azure is the primary cloud and **AWS is the disaster-recovery (DR) site**.

> **Payroll rules disclaimer.** The salary and tax rules (India-style: PF, ESI, professional tax, old and new income-tax regimes, gratuity accrual) are a good starting model, not legal advice. Statutory rates and slabs change every year. A payroll or tax specialist must validate and own them before production use.

> **Build status.** The pure-Java engine tests (26) pass and the React UI builds. The Spring modules have not been compiled or started, so run `mvn clean verify` first.

---

## Contents

1. [What it does](#1-what-it-does)
2. [Using the UI](#2-using-the-ui)
3. [Architecture](#3-architecture)
4. [API reference](#4-api-reference)
5. [Security and roles](#5-security-and-roles)
6. [Configuration](#6-configuration)
7. [Repository layout](#7-repository-layout)
8. [Not implemented, and known limitations](#8-not-implemented-and-known-limitations)
9. [Upgrading from the first release](#9-upgrading-from-the-first-release)

**Testing without Docker (STS + Postman + SQLite dummy data):** see [docs/LOCAL-TESTING.md](docs/LOCAL-TESTING.md).

---

## 1. What it does

| Area | Features |
|---|---|
| **Pay calculation** | Salary structures (DEFAULT, EXECUTIVE, CONSULTANT); proration by paid days (joiners, leavers, loss of pay); overtime at 2x hourly basic; PF with cap; ESI; state professional tax (TS, KA, MH, default 200); gratuity accrual; bonus, arrears, reimbursements, recoveries. |
| **Income tax (TDS)** | Projects the full financial year from year-to-date figures and spreads the remaining tax over the remaining months. Old and new regime, new-regime marginal relief and surcharge, investment declarations (80C, 80D, home-loan interest, NPS, HRA/rent). Regime simulator compares both. |
| **Payroll run** | Dry-run preview; synchronous or background run; DRAFT payslips, then **approval** (maker-checker), then **lock**. A partial unique index stops a second live payslip for the same employee and period. Revise (new revision, old kept) or reverse a payslip. Full and final settlement. |
| **Events** | Payslip events go through a **transactional outbox** to Kafka (at-least-once). See [docs/events.md](docs/events.md). |
| **Employees** | Search, paging, CSV import and export, status (active, on notice, exited), effective-dated salary history, **maker-checker** for pay and bank changes, **bank account numbers encrypted** (AES-256-GCM, key versions, rotation), personal-data export and anonymisation, pay benchmarks by designation (groups under 3 hidden). |
| **Ledger** | Adjustments (reimbursement, bonus, arrears, recovery), loans and advances with EMI, attendance (loss-of-pay days, overtime hours, CSV import), leave requests and decisions. |
| **Payments and reports** | NEFT bank file (CSV-injection safe), payment status and reconciliation, payroll register, PF ECR, TDS report, GL journal, cost-centre cost, liabilities, variance versus last period, risk flags. |
| **Notifications** | E-mail (SMTP) and HMAC-signed webhooks on approval, revision and reversal. |
| **Assistant** | Explains a payslip and compares months, answers policy questions from your policy files, and reviews variance flags for admins. **Works with no AI key** (`rules` mode: calculated answers). With `llm` mode it uses Azure OpenAI, with a what-if tool that calls the payroll calculator so the model never does tax arithmetic. Names, e-mail and bank data never reach the model. |
| **Operations** | Audit log (payroll and employee), data-retention anonymisation, Prometheus metrics, OpenAPI docs, AI rate limiting at the gateway. |
| **UI** | React app with one screen per task, role-aware menu, light and dark themes. See [section 2](#2-using-the-ui). |

---

## 2. Using the UI

The React app in `payroll-ui/` calls the Spring Cloud Gateway directly from the browser. There is no proxy: access is controlled by the gateway's CORS list (`PORTAL_ORIGIN`). Set the gateway address with `VITE_API_URL` (see `payroll-ui/.env.example`).

Sign-in uses the demo users of the backend `dev` profile. Microsoft Entra ID sign-in is not built into this UI yet.

| Screen | Who | What you can do |
|---|---|---|
| Payslips | Everyone | View and download payslips; Payroll can recalculate and reverse. |
| Employees | HR, Payroll | Search, export CSV; HR can add. |
| Payroll runs | Payroll | Preview, run, approve, lock. |
| Claims and loans | Everyone (approve: Payroll) | Request reimbursements, loans and advances. |
| Attendance and leave | Everyone (approve and record: HR, Payroll) | Leave, unpaid days, overtime. |
| Tax | Everyone | Compare regimes, declarations including previous-employer pay, year to date. |
| Reports | Payroll | Register, PF ECR, TDS, GL journal, bank file, month-on-month changes. |
| Assistant | Everyone | Ask about a payslip or a policy. |
| Audit log | HR, Payroll | Who did what. |

---

## 3. Architecture

### 3.1 Services

| Module | Port | Role |
|---|---|---|
| `api-gateway` | 8080 | Single entry. Routes `/api/employees/**`, `/api/payroll/**`, `/api/ai/**`; validates JWTs; CORS; AI rate limit (429 over the limit); `/dev/token` in the dev profile only. |
| `employee-service` | 8081 | Employee master data (MongoDB), maker-checker, encrypted bank details, audit. |
| `payroll-service` | 8082 | Calculation, runs, payslips, ledger, tax, reports (PostgreSQL, Redis, Kafka outbox). |
| `notification-service` | 8083 | Consumes payslip events: e-mail and signed webhooks. |
| `ai-service` | 8084 | Assistant (rules mode or Azure OpenAI), policy search. |
| `config-server` | 8888 | Central configuration (optional; Docker compose turns it off). |
| `payroll-ui` | 3000 (5173 in dev) | React UI served by nginx, which proxies `/api` to the gateway. |

### 3.2 Payroll run

1. **Run** creates DRAFT payslips (employees see nothing yet, no events are sent). A dry run shows the same result without saving.
2. **Review** variance and risk flags, fix attendance or adjustments, revise individual payslips.
3. **Approve** (a different person when maker-checker is on): payslips become APPROVED, visible to employees, and `payslip.approved` events are written to the outbox.
4. **Pay**: download the bank file, then record the bank's results.
5. **Lock** the period. A locked period changes only by reversal.

### 3.3 Design points
- The payroll maths is in plain Java classes (`payroll-service/.../engine`) with no Spring dependency, so it is fast to test and easy to review.
- The outbox and the payslip change share a database transaction, so a payslip never exists without its event, or the reverse. The relay uses `FOR UPDATE SKIP LOCKED`, so several instances can run safely.
- Each payslip commits on its own, so one bad record cannot roll back a run.

### 3.4 High-Level Architecture

```mermaid
flowchart TB
    subgraph Users
        EMP[Employee / HR / Finance]
    end

    EMP -->|HTTPS| FD[Azure Front Door + WAF]
    EMP -. login .-> ENTRA[Microsoft Entra ID<br/>OAuth2 / OIDC]
    FD --> PORTAL[Payroll Portal<br/>HTML + CSS]
    FD --> GW

    subgraph AZURE["Azure - Primary Region"]
        subgraph AKS["AKS cluster (Spring Cloud Kubernetes)"]
            GW[API Gateway<br/>Spring Cloud Gateway<br/>JWT validation]
            CFG[Config Server<br/>Spring Cloud Config]
            EMPS[Employee Service<br/>Spring Boot REST]
            PAYS[Payroll Service<br/>Spring Boot REST + Feign]
            NOTS[Notification Service<br/>Spring Cloud Stream consumer]
            AIS[AI Service<br/>Spring AI]
        end

        VAULT[(HashiCorp Vault)]
        PG[(Azure PostgreSQL<br/>Flexible Server)]
        MONGO[(Cosmos DB<br/>MongoDB API)]
        REDIS[(Azure Cache<br/>for Redis)]
        EH{{Azure Event Hubs<br/>Kafka endpoint<br/>Cloud Bus + Stream}}
        AOAI[Azure OpenAI]
        MON[Azure Monitor /<br/>App Insights]
    end

    GW -->|/api/employees| EMPS
    GW -->|/api/payroll| PAYS
    GW -->|/api/ai| AIS
    GW -. verifies JWT .-> ENTRA

    PAYS -->|OpenFeign| EMPS
    AIS -->|OpenFeign| PAYS
    AIS --> AOAI

    EMPS --> MONGO
    PAYS --> PG
    PAYS --> REDIS
    PAYS -->|payroll.payslip.generated| EH
    EH --> NOTS

    CFG -->|busrefresh| EH
    EH -->|refresh events| GW & EMPS & PAYS & NOTS & AIS
    GW & EMPS & PAYS & AIS & NOTS -->|config| CFG
    EMPS & PAYS & AIS -->|secrets| VAULT
    AKS --> MON

    subgraph AWS["AWS - Disaster Recovery Region (warm standby)"]
        EKS[EKS cluster<br/>same images from ECR<br/>minimum replicas]
        RDS[(RDS PostgreSQL<br/>replica)]
        DOC[(DocumentDB / Atlas<br/>replica)]
        ELC[(ElastiCache Redis)]
        MSK{{Amazon MSK}}
        S3[(S3 backups)]
        R53[Route 53 failover]
    end

    PG ==>|logical replication / DMS| RDS
    MONGO ==>|change streams| DOC
    EH ==>|MirrorMaker 2| MSK
    PG -.->|nightly backup| S3
    FD -. failover .-> R53
    R53 --> EKS
    EKS --> RDS & DOC & ELC & MSK
```

### 3.5 Live Configuration Refresh (Spring Cloud Bus)

```mermaid
flowchart LR
    DEV[Developer commits<br/>config] --> CFG[Config Server]
    CI[CI/CD or operator] -->|POST /actuator/busrefresh| CFG
    CFG -->|RefreshRemoteApplicationEvent| BUS{{Kafka topic<br/>springCloudBus}}
    BUS --> S1[api-gateway]
    BUS --> S2[employee-service]
    BUS --> S3[payroll-service]
    BUS --> S4[notification-service]
    BUS --> S5[ai-service]
```

### 3.6 Disaster Recovery Strategy (Azure to AWS)

| Item | Approach | Target |
|---|---|---|
| Pattern | **Warm standby**: AWS EKS running at minimum replicas with identical container images (mirrored to ECR) | |
| RPO | PostgreSQL logical replication or AWS DMS, and MongoDB change-stream replication, running continuously | About 5 minutes |
| RTO | Scale up EKS, promote the RDS and DocumentDB replicas, switch DNS (Route 53 / Front Door) | About 30 to 60 minutes |
| Redis | Not replicated; rebuilt on demand from PostgreSQL | |
| Messaging | MirrorMaker 2 from Event Hubs to MSK; consumers are idempotent (unique payslip constraint) | |
| Configuration and secrets | Configuration source is cloud-neutral; Vault DR replication with AWS KMS auto-unseal | |
| Drills | A failover test every quarter; maintained runbook and fail-back procedure | |

**Failover runbook (summary)**
1. Declare the disaster and freeze payroll runs.
2. Promote the RDS PostgreSQL and DocumentDB replicas to primary.
3. Scale the EKS deployments to production replica counts, point `KAFKA_BOOTSTRAP_SERVERS` at MSK through the Config Server and call `/actuator/busrefresh`.
4. Switch DNS to the AWS endpoint (Route 53 failover record).
5. Validate with smoke tests (`/actuator/health`, retrieval of a known payslip) and re-open payroll runs.
6. Fail back after Azure has recovered by reversing the replication.

---

---

## 4. API reference

Interactive docs: payroll-service `/swagger-ui.html` and employee-service `/swagger-ui.html` (public in dev; in production set `app.docs-public` deliberately). Paths below are through the gateway.

**Employees** (`/api/employees`)
`GET /search?q&department&status&page&size` · `GET /me` · `GET /{code}` · `POST /` · `PUT /{code}` · `DELETE /{code}` (exit) · `POST /{code}/reactivate` · `POST /{code}/status` · `POST /import` (CSV body) · `GET /export` · `GET /bank-details` (payroll admin) · `GET /benchmarks` · `GET /audit` · `POST /{code}/change-requests` · `GET /change-requests` · `POST /change-requests/{id}/decision` · `GET /{code}/personal-data` · `POST /{code}/anonymise` · `POST /crypto/rotate`

**Payroll** (`/api/payroll`)
`POST /run?period&dryRun&async` · `GET /runs` · `GET /runs/{id}` · `POST /runs/{id}/approve` · `POST /runs/{id}/lock` · `GET /periods/{period}` (paged) · `GET /payslips/{code}` · `GET /payslips/{code}/{period}[/pdf|/revisions]` · `POST /payslips/{code}/{period}/revise|reverse` · `POST /fnf`
Periods: `GET /periods/{period}/variance|risk-flags|bank-file|reconciliation|reports/register|pf-ecr|tds|gl-journal|cost-centres|liabilities` and `POST /periods/{period}/payments`
Ledger: `/adjustments`, `/loans`, `/leave` (each with `GET`, `POST`, `POST /{id}/decision`), `PUT|GET /attendance/{period}`, `POST /attendance/{period}/import`
Tax: `POST /tax/simulate` · `GET|PUT /tax/declarations/{code}/{fy}` · `GET /tax/summary/{code}/{fy}` · `GET /tax/form16/{code}/{fy}`
Admin: `GET /audit` · `POST /retention/anonymise` · `GET /features` · `GET /structures` · `/actuator/prometheus`

**Assistant** (`/api/ai`): `POST /ask` · `POST /policy` · `POST /admin/ask`

### Changes from the first release that affect API clients
- `POST /run` returns a run summary object (not a list) and takes `dryRun` and `async`.
- `GET /periods/{period}` is paged (`content`, `page`, `size`, `totalElements`, `totalPages`).
- Payslips are DRAFT until the run is approved; employees see APPROVED payslips only. Events are sent at approval, not at run time.
- Bank account numbers are write-only on the employee API. Payroll admins fetch them through `/bank-details` for the bank file.
- Changing CTC or a bank account returns **409** when maker-checker is on; submit a change request instead (the UI does this for you).

---

## 5. Security and roles

- **Authentication:** Microsoft Entra ID (OAuth2 JWT) in production. Dev profile: gateway-issued HS256 tokens.
- **Defence in depth:** the gateway rejects anonymous traffic, and every service validates the JWT again and enforces roles and ownership.
- **Employees** can read only their own payslips, leave, loans and declarations (the `employee_code` claim).
- **Maker-checker:** pay and bank changes (employee-service) and run approval (payroll-service) need a second person.
- **Data protection:** bank accounts encrypted at rest with key versions and rotation; names, e-mail and bank data are never sent to the language model; CSV exports are protected against formula injection; the audit log records the actor for every sensitive action; the Feign client relays the caller's JWT so the downstream service applies the caller's rights.
- **Not done:** service-to-service identity (client credentials), API keys, per-tenant isolation.

| Capability | EMPLOYEE | HR_ADMIN | PAYROLL_ADMIN |
|---|---|---|---|
| Own payslips, tax, leave, loan, adjustment requests | yes | yes | yes |
| Employee master data, change requests, import | no | yes | read |
| Run, approve, lock, revise, reverse payroll | no | no | yes |
| Approve adjustments and loans | no | no | yes |
| Approve leave, enter attendance | no | yes | yes |
| Variance, bank file, payments, reports | no | no | yes |
| Audit log | no | employees | payroll and employees |
| Bank account numbers (bank file only) | no | no | yes |

---

## 6. Configuration

| Setting | Where | Default | Meaning |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | all | none | `dev` enables demo tokens and seed data. |
| `EMPLOYEE_FIELD_KEY` | employee-service | none (required outside dev) | Base64 32-byte AES key for bank accounts. |
| `EMPLOYEE_FIELD_KEY_VERSION` | employee-service | `v1` | Active key version; add `employee.crypto.keys.v2` then rotate. |
| `payroll.maker-checker` / `employee.maker-checker` | yml | `true` (false in dev) | Second approver required. |
| `payroll.approval-required` | payroll-service | `true` | Payslips visible only after approval. |
| `payroll.features.*` | payroll-service | all on | Switch loans, adjustments, leave, attendance, reports, tax declarations off. |
| `PAYROLL_COMPANY`, `PAYROLL_DEBIT_ACCOUNT` | payroll-service | sample | Used in reports and the bank file. |
| `PAYROLL_AI_MODE` | ai-service | `llm` (`rules` in dev) | `rules` needs no AI key. |
| `AZURE_OPENAI_*` | ai-service | none | Needed for `llm` mode. |
| `payroll.ai.policy-location` | ai-service | `classpath:policies/` | Folder of `*.md` policy files. **The shipped file is a sample; replace it.** |
| `AI_RATE_LIMIT_PER_MINUTE` | gateway | `20` | Per user; 0 disables. |
| `PORTAL_ORIGIN` | gateway | localhost origins | Browser origins allowed by CORS. |
| `MAIL_ENABLED`, `SPRING_MAIL_HOST` | notification-service | off | E-mail. Compose includes Mailpit (inbox on :8025). |
| `KAFKA_BOOTSTRAP_SERVERS` | all | `localhost:9092` | Compose uses `kafka:19092` inside the network. |
| `VITE_API_URL` | UI build | `http://localhost:8080` | Gateway address the browser calls. |

---

## 7. Repository layout

```
pom.xml                    parent build
api-gateway/               routes, security, CORS, rate limit, dev tokens
employee-service/          employees, maker-checker, encryption, audit
payroll-service/           engine/ (pure Java), service/, api/, ledger/, db/migration (V1, V2)
notification-service/      e-mail and webhooks
ai-service/                assistant, policies/ (sample)
config-server/             optional central config
payroll-ui/                React (Vite) app, Dockerfile, nginx template
docker-compose.yml         infrastructure + profiles: backend, ui
scripts/                   dev-backend.sh, smoke-test.sh
k8s/                       payroll-service example, HPA/PDB, payroll-ui
docs/events.md             event contract
.github/workflows/ci.yml   Maven and UI builds
```

---

## 8. Not implemented, and known limitations

Discussed during planning but **not built**:
- Multi-tenancy; multi-currency; multi-country rules.
- HRMS connectors (Workday, SAP and similar); API keys for integrations.
- Dead-letter replay tool (the DLQ is kept; replay is manual).
- Testcontainers integration tests; Terraform; OpenTelemetry tracing.
- Leave balances and accrual, holiday calendars, per-user notification preferences.
- Service-to-service client-credentials identity.

**Partial or simplified:**
- Reversal restores loans and adjustments only for payslips created after migration `V3`.
- A notice-period shortfall larger than the final pay is not carried forward.
- The UI has no Entra ID sign-in, and no screens for bank results, change requests, CSV import or settlements (use the API).
- Revising an earlier month does not re-project TDS for later months.
- The AI rate limiter is per gateway instance (in memory).
- The sample policy file is illustrative. Tax and statutory rules need specialist sign-off.
- Spring modules were not compiled here (see the note at the top).
- The `spring-cloud-azure` BOM in the root pom is unused by the code; if Spring AI reports a version conflict at start-up, remove it.

---

## 9. Upgrading from the first release

Flyway migration `V2__payroll_extensions.sql` drops the old unique index on (employee, period), adds payslip columns and creates the run, audit, outbox, adjustment, loan, attendance, leave and declaration tables. Back up PostgreSQL first. Existing payslips keep their data and become revision 1. Existing employees receive a status on first start (`StatusBackfill`). Employee-service needs `EMPLOYEE_FIELD_KEY` before it starts. This release does not migrate bank account numbers stored in the old plain-text field: re-enter them (or import them by CSV) so they are stored encrypted.

Migration `V3__ledger_use_and_prior_employer.sql` adds the reversal ledger and previous-employer fields. PF now uses a ₹25,000 wage ceiling from September 2026 (split within that month) and is calculated on basic plus special allowance; have a payroll specialist confirm both, and check payslips already issued since 17 September 2026.
