# Course Waitlist — Java implementation

Java 17 / Maven implementation of a bounded course-registration feature. Scope is one course offering: learner registration, enrollment, dropping, and FIFO waitlist promotion.

## Build and test

Requires JDK 17+ and Maven 3.8+. Run:

```bash
mvn clean verify
```

Run this to verify the full suite and the coverage gate. CI runs the same command.

## Run the CLI

```bash
mvn compile exec:java
```

Example commands:

```text
register alice CS101
register bob CS101
register carol CS101
enroll alice
enroll bob
enroll carol
drop alice
show
quit
```

The CLI starts with capacity 2 and prerequisite `CS101`, set by the `CAPACITY` and `PREREQUISITE` constants in `WaitlistCli`. The journal header is built from the same constants. If you change them, move or archive any existing journal, because it will be rejected.

## Rules and invariants

- A learner must be registered and have completed every prerequisite.
- An ineligible new enrollment request is rejected and is not queued.
- A learner may be enrolled or waitlisted, never both; duplicate requests do not duplicate records.
- Dropping an enrolled learner opens a seat and promotes the earliest eligible waitlisted learner.
- Ineligible waitlisted learners are skipped but retained in their original FIFO position. Updating their academic record triggers another promotion attempt.
- An academic-record update that would make an already-enrolled learner ineligible is rejected atomically; the current enrollment remains valid.
- Existing eligible waitlisted learners are promoted before a new enrollment request is admitted.
- Every state-changing operation is guarded by one `ReentrantLock`; snapshots are immutable copies.

## Design notes and limitations

`CourseOffering` owns all business state and rules. `WaitlistCli` is only an input/output adapter. `LinkedHashSet` provides uniqueness and insertion order; a `HashMap` stores academic records. All compound check-and-update operations occur under one lock.

State is held in memory and, when `WAITLIST_JOURNAL` is set, rebuilt at startup from an append-only command journal (see Operations). Without it, state is lost on exit. The lock and the journal file lock do not coordinate multiple application instances. A production multi-instance service needs transactional persistence, uniqueness constraints, and row/queue locking. Authentication, authorization, audit history, notifications, and waitlist expiry are out of scope. The in-memory model is a prototype, not a production persistence layer. Promotion is O(n) in waitlist size.


## Quality gates and automation

- **Unit and edge-case tests:** `CourseOfferingTest` covers invalid/null inputs, duplicate requests, prerequisite matching, record updates, immutable snapshots, and waitlist behavior.
- **Integration test:** `CourseOfferingIntegrationTest` exercises the complete registration → enrollment → waitlist → drop → FIFO promotion flow through the public API.
- **Concurrency stress test:** repeated high-contention enrollment runs assert capacity, uniqueness, and enrolled/waitlisted disjointness. This is an in-process stress test, not a formal proof of thread safety or a multi-node test.
- **Coverage:** `mvn clean verify` generates `target/site/jacoco/index.html` and fails if bundle line coverage is below 80%.
- **Static analysis:** SonarQube Cloud configuration is in `pom.xml`. Set the `SONAR_ORGANIZATION` repository variable. Configure a project and add the `SONAR_TOKEN` secret in GitHub repository settings to enable the CI analysis job. A token and server are required; no analysis result is claimed until it runs.
- **CI/CD:** `.github/workflows/ci.yml` runs Java 17 build, tests, and coverage on pushes and pull requests. It publishes test and coverage reports as workflow artifacts. The workflow validates code; deployment is intentionally not configured because no deployment target or credentials were provided.

### Local quality commands

```bash
mvn clean verify
mvn org.sonarsource.scanner.maven:sonar-maven-plugin:5.1.0.4751:sonar -Dsonar.token=YOUR_TOKEN
```

Do not commit the Sonar token. Store it as a GitHub Actions secret named `SONAR_TOKEN`.


## Observability

The Java implementation now exposes application logs, metrics, and health information:

- **Logging:** SLF4J + Logback. Each mutating operation gets a generated correlation ID in the logging MDC. Logs avoid learner identifiers and use bounded operation/status fields.
- **Metrics:** Micrometer with the Prometheus registry. It records operation totals by operation/status, operation errors, operation duration (including histogram buckets), enrolled/waitlisted gauges, and configured capacity.
- **HTTP endpoints:** the CLI starts a small JDK HTTP server at `127.0.0.1:9464` by default. `GET /metrics` returns Prometheus exposition text; `GET /health` returns a readiness JSON document (seat counts are shown only to callers with the token when one is set). The CLI also supports the `metrics` command.
- **Configuration:** set `WAITLIST_METRICS_HOST` and `WAITLIST_METRICS_PORT` to change the bind address and port. Keep the endpoint on loopback unless you set `WAITLIST_METRICS_TOKEN` (at least 16 characters, required for any non-loopback host); `/metrics` then needs an `Authorization: Bearer <token>` header. The token is the only authentication; put the endpoint behind a restricted network as well.
- **Dashboards and alerts:** `observability/prometheus.yml`, `observability/alerts.yml`, and `observability/grafana-dashboard.json` provide starter configurations.

Start the application with `mvn compile exec:java`, then check `http://127.0.0.1:9464/health` and `http://127.0.0.1:9464/metrics`. For Prometheus, load `observability/prometheus.yml`; import the Grafana dashboard JSON after configuring a Prometheus data source.

- **Logs:** one JSON object per line on stderr (`time`, `level`, `logger`, `thread`, `correlationId`, `message`, and `exception` when there is one), written by `JsonLogLayout`.
- **Health:** `/health` also reports `journal` as `UP`, `DOWN` (journal closed, unwritable or disk nearly full, which makes the service `DOWN` with HTTP 503) or `NONE` when no journal is configured.
- **Journal metrics:** `waitlist_journal_entries` (size), `waitlist_journal_replay_seconds` (last startup replay time) and `waitlist_journal_write_failures_total`. Replaying the journal at startup is not counted in the operation counters.
- **Retries:** `.mvn/maven.config` makes every Maven run (local, CI, CodeQL, release, Docker) retry rate-limited downloads.

Metrics are intentionally low-cardinality: learner IDs and correlation IDs are not metric labels. Correlation IDs are log context only. This is an in-process single-course demonstration, not a replacement for centralized logs, distributed tracing, authentication, or durable audit events in a multi-instance production service.
## Code comments

The Java sources include focused Javadoc and inline comments for public APIs, concurrency boundaries, FIFO promotion rules, prerequisite invariants, immutable snapshots, and observability metric-cardinality decisions. Comments explain intent and invariants rather than restating each line of code.

## Operations

Set `WAITLIST_JOURNAL=waitlist.journal` to keep state across restarts (an exclusive lock rejects a second process).

See [SLO.md](SLO.md) for proposed objectives and [RUNBOOK.md](RUNBOOK.md) for alert response.

## Build and run

    mvn clean verify
    java -jar target/*-all.jar

Container (journal kept in a named volume):

    docker build -t waitlist .
    docker run -it --rm -v waitlist-data:/data waitlist

By default the metrics endpoint is reachable only inside the container. To scrape it from the host, bind it beyond loopback, which requires a token of at least 16 characters, and publish the port on the host's loopback only:

    docker run -it --rm -v waitlist-data:/data \
      -e WAITLIST_METRICS_HOST=0.0.0.0 -e WAITLIST_METRICS_TOKEN=change-me-to-16-plus-chars \
      -p 127.0.0.1:9464:9464 waitlist

Without a token the server refuses to start (a warning is logged) but the CLI still works.

Pushing a `v*` tag publishes the jar and its checksum as a GitHub release and pushes the container image to GitHub Container Registry (`ghcr.io/<owner>/<repo>:<tag>` and `:latest`). That registry push is the project's deployment step; running the image somewhere is left to the user because no target or credentials exist. CI also builds the image and runs `verify.sh` on every push.

Run `./verify.sh` to check the build, jar and container in one step.
