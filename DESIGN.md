# Design specification

## Boundary

`CourseOffering` implements one offering's learner registration, enrollment, drop, and waitlist promotion. `WaitlistCli` delegates to the service and contains no domain rules.

## State model

- Positive `capacity` and immutable prerequisite set.
- `completedByLearner`: learner ID to immutable completed-course set.
- `enrolled`: insertion-ordered unique learner IDs.
- `waitlist`: insertion-ordered unique learner IDs, oldest first.
- `ReentrantLock`: serializes all state reads/writes involved in a mutation.

## API

`registerLearner(id, completedCourses)`, `enroll(id)`, `drop(id)`, and `snapshot()`. Mutations return immutable `Result(status, promoted)` values. Invalid input is rejected before state changes. Invalid constructor configuration throws `IllegalArgumentException`.

## Policy

Eligibility requires completion of every configured prerequisite. An ineligible new request is rejected. An ineligible learner already on the waitlist is skipped during promotion but retains their original queue position. Academic-record updates trigger a promotion attempt. An update that would invalidate an enrolled learner is rejected without changing the record. Dropping a waitlisted learner removes them; re-enrolling later puts them at the tail.

## Invariants

1. Enrolled count never exceeds capacity.
2. IDs are unique within roster and queue.
3. Roster and queue are disjoint.
4. No seat remains open while an eligible learner is waiting.
5. Promotion preserves relative FIFO order among eligible learners.

## Concurrency and persistence

Each mutation is atomic relative to threads using the same service instance. Concurrent request ordering follows lock acquisition. This is not a distributed lock. A database-backed multi-instance implementation needs a transaction, uniqueness constraints, and suitable locking around offering capacity and queue ordering.

## Tradeoffs

The in-memory store is intentionally minimal and loses state on process exit. Queue promotion is O(n). Authentication, authorization, audit, notifications, and waitlist expiry remain outside the assessment scope. The chosen in-memory policy rejects academic-record changes that would invalidate an existing enrollment.


## Observability

`WaitlistObservability` owns a Prometheus meter registry per course offering. Public mutation methods are timed and counted with bounded tags. Enrolled, waitlisted, and capacity gauges are updated while the course lock is held. A generated correlation ID is placed in SLF4J MDC for each operation and cleared in a `finally` block. `MetricsHttpServer` exposes `/metrics` and `/health` using the JDK HTTP server; the CLI binds to loopback by default. `/metrics` is protected by a bearer token (16+ characters) whenever `WAITLIST_METRICS_TOKEN` is set, and the token is mandatory when binding beyond loopback. Failed attempts are logged and throttled: after 20 failures in a minute, callers without the token get 429, while callers with the token are never blocked. `/health` shows seat counts only to callers with the token. There is no TLS, so keep the endpoint behind a restricted network or a TLS proxy.

Logs are JSON lines (`JsonLogLayout`, no extra dependency). `/health` includes a journal check: the journal must be open, writable and on a disk with free space, otherwise the service reports DOWN with HTTP 503. There is no distributed tracing: this is one process with no outgoing calls, so the per-operation correlation ID in the logs serves that purpose.

Journal metrics (`waitlist_journal_entries`, `waitlist_journal_replay_seconds`, `waitlist_journal_write_failures_total`) are registered by the same class. While the journal is replayed at startup, operation metrics are suppressed so old commands are not counted as new traffic. A failed journal write stops the CLI, so that case is seen by monitoring as a missing scrape.
