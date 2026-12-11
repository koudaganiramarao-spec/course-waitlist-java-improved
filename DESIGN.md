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

`WaitlistObservability` owns a Prometheus meter registry per course offering. Public mutation methods are timed and counted with bounded tags. Enrolled, waitlisted, and capacity gauges are updated while the course lock is held. A generated correlation ID is placed in SLF4J MDC for each operation and cleared in a `finally` block. `MetricsHttpServer` exposes `/metrics` and `/health` using the JDK HTTP server; the CLI binds to loopback by default. The endpoint is unauthenticated and should not be exposed directly to an untrusted network.
