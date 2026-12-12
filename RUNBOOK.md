# Runbook

Without `WAITLIST_JOURNAL`, restarting loses all state. Capture `show` output and logs before any restart. With it, state is replayed at startup; back up the file before editing it. It contains learner IDs.

## CourseWaitlistScrapeMissing
Check that the process is running, then `curl http://127.0.0.1:9464/health`. Check the startup log for a metrics server warning and verify `WAITLIST_METRICS_HOST` and `WAITLIST_METRICS_PORT` match `observability/prometheus.yml`.

## CourseWaitlistFastBurn
Page. Roll back the latest release if errors began after it, then investigate as below.

## CourseWaitlistSlowBurn
Open a ticket and investigate within one working day.

### Investigating errors
Search logs for `outcome=error`, and use the correlation ID and stack trace to find the failing operation. Business rejections (such as `INELIGIBLE`) are not errors.

## CourseWaitlistHighOperationLatency
Compare latency by operation with waitlist size, since promotion is O(n). Check host CPU and JVM pauses, and take a thread dump (`jstack PID`) to look for lock contention.

## Journal fails its checksum at startup
The service refuses to start rather than load bad state. Keep a copy of the journal, copy `journal.bak` over it, start again, and check `show`. If that fails, use `journal.bak.1`. Practise this restore once on a spare copy.

## Escalation
Critical: on-call engineer, then the service owner if not mitigated in 30 minutes. Warning: ticket queue. Fill in real names before use.

## Release and rollback
Tag each release after CI passes and keep the previous jar. Back up the journal before upgrading. To roll back, stop the process, start the previous jar with the same journal, and check `/health` and `show`. A release that changes the journal format or enrollment rules needs a migration plan first.
