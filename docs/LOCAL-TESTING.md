# Local testing without Docker (STS + Postman, everything on SQLite)

The `sqlite` profile runs the whole platform with **no PostgreSQL, MongoDB, Redis, Kafka, Config Server or Kubernetes**.
It is for testing only. The normal configuration is unchanged: without the `sqlite` profile the services still use
PostgreSQL, MongoDB, Redis and Kafka exactly as before.

| Normally | With profile `sqlite` |
|---|---|
| employee-service: MongoDB | one SQLite file `employee-service/data/employee-service.sqlite` (documents stored as JSON) |
| payroll-service: PostgreSQL + Flyway | one SQLite file `payroll-service/data/payroll-service.sqlite`, tables from `db/sqlite/schema.sql` |
| payroll-service: Redis cache | in-memory cache |
| Kafka events, Spring Cloud Bus, Config Server, Kubernetes, Vault | switched off (payslip events stay in the `outbox_event` table; notification-service has nothing to consume, so do not start it) |

The dummy data lives in `testdata/dummy-data.db` (SQLite; source `testdata/dummy-data.sql`). The `seed` profile loads it
at start-up: 12 employees (one on notice, one exited), attendance, loans, adjustments, leave and tax declarations.

## 1. Run all services in Spring Tool Suite

1. **File > Import > Maven > Existing Maven Projects**, choose the repository root, tick all modules. Java 21 is required.
2. For each of these four services create a run configuration (right-click the project > **Run As > Spring Boot App**, then **Run > Run Configurations**):
   `employee-service`, `payroll-service`, `ai-service`, `api-gateway`. Skip `notification-service` and `config-server`.
   - **Spring Boot > Profile:** `dev,sqlite,seed` (for `ai-service` and `api-gateway` the profile `dev,sqlite` is enough).
   - No environment variables are needed.
3. Start them in this order and wait for each to finish (the **Boot Dashboard** can do it):
   1. `employee-service` (8081): look for `SQLite seed (...): 12 employees created`
   2. `payroll-service` (8082): look for `SQLite seed (...): 8 attendance, 3 loans, 5 adjustments, 3 leave, 4 declarations`
   3. `ai-service` (8084)
   4. `api-gateway` (8080), the single entry point for Postman

The seed finds `testdata/dummy-data.db` by looking in the project folder and up to three folders above it. If it cannot,
set the VM argument `-Dseed.sqlite.path=C:\full\path\testdata\dummy-data.db`.

**Start again from scratch:** stop the services and delete the `data` folder inside `employee-service` and `payroll-service`.
The seeders never overwrite existing data.

## 2. Test with Postman

1. **Import** `testdata/postman/payroll-platform.postman_collection.json` and `payroll-local.postman_environment.json`; select the environment *Payroll local*.
2. Run folder **0. Get tokens** first. It calls `POST /dev/token` for each demo user and saves the JWTs in variables (`admin` = payroll + HR admin, `payroll`, `hr`, `employee1` = E1001, `employee2` = E1002).
3. Run folders 1 to 6 in order. In folder 4 the payroll run goes top to bottom: dry run, run, approve, lock. Each request has a test that checks the status code. **Run collection** runs everything.
4. The period variable is `2026-12`; attendance for 2026-11 and 2026-12 is seeded.

Manual check: `POST http://localhost:8080/dev/token` with body `{"username":"admin"}`, then
`GET http://localhost:8080/api/employees/search` with header `Authorization: Bearer <access_token>`.

In the dev profile maker-checker is off, so one admin can run, approve and lock. Tokens last 8 hours.

## 3. Using the real databases instead

Without the `sqlite` profile, use profile `dev,seed` and start PostgreSQL (db/user/password `payroll`), MongoDB, Redis
(and optionally Kafka) yourself, with the environment variables `SPRING_CLOUD_CONFIG_ENABLED=false` and
`SPRING_CLOUD_KUBERNETES_ENABLED=false`. The seeders then load the same dummy data into those databases.

## 4. Known limits

- **Not compiled or run by me.** Maven Central was not reachable from my environment, so nothing was built. The README already notes the Spring modules were never compiled; send me the first stack trace you see and I will fix it.
- SQLite is for testing: money columns are stored as SQLite numbers (not exact decimals), writes are serialised, and the employee search runs in memory.
- The SQLite layer is in `employee-service/.../sqlite/` and `payroll-service/.../sqlite/` (a small wrapper that adapts PostgreSQL-style SQL), plus `application-sqlite.yml` in each service.
- Besides the new files, existing code was edited in four places: `EmployeeService` (Mongo template optional), `StatusBackfill` and `CacheConfig` (`@Profile("!sqlite")`), and `OutboxRelay` (switchable by `payroll.outbox.enabled`). Behaviour without the `sqlite` profile is the same.
