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

## /health reports journal DOWN
The journal is closed, not writable, or its disk has under 1 MiB free. Check `df -h` and the journal's permissions first; free space or fix permissions and `/health` recovers without a restart. Logs are JSON lines, so search for `"level":"ERROR"` and the `correlationId` of the failing operation.

## Journal write failure
If the log shows `Change was NOT saved; stopping`, the service stopped on purpose so it would not accept changes that a restart would lose. It appears to monitoring as `CourseWaitlistScrapeMissing`. Check disk space (`df -h`) and permissions on the journal's folder, fix them, and start again. The last change shown as accepted before the stop is the last one saved. The counter `waitlist_journal_write_failures_total` records the failure but cannot be scraped once the process has stopped.

## CourseWaitlistJournalLarge
The journal is the only saved copy of state and only grows; there is no compaction command yet, so never delete or shorten it by hand. Until compaction exists: keep a dated copy of the file and its `.bak` files, check disk space, and plan a maintenance window to add one. Each startup copies the whole file to `.bak`, so expect slower restarts and more disk use as it grows.

## CourseWaitlistJournalReplaySlow
Startup replay took over 30 seconds. Check `waitlist_journal_entries` and disk speed. If the journal is very large, follow the steps above.

## Restore drill (do once, then every quarter)
1. Copy the journal and its `.bak` files to a spare folder; never practise on the live files.
2. Start the service on the copy and run `register a CS101`, `enroll a`, then `quit`.
3. Damage one line in the copy with a text editor and start again: it must refuse and mention the checksum.
4. Copy `journal.bak` over the damaged file, start again, and confirm `show` lists `a`.
5. Write the date and result in the table below.

| Date | Who | Result |
|---|---|---|
| (not yet done) | | |

## Journal fails its checksum at startup
The service refuses to start rather than load bad state. Keep a copy of the journal, copy `journal.bak` over it, start again, and check `show`. If that fails, use `journal.bak.1`. Practise this restore once on a spare copy.

## Escalation
Critical: on-call engineer, then the service owner if not mitigated in 30 minutes. Warning: ticket queue. Fill in real names before use.

## Release and rollback
Tag each release after CI passes and keep the previous jar. Back up the journal before upgrading. To roll back, stop the process, start the previous jar with the same journal, and check `/health` and `show`. A release that changes the journal format or enrollment rules needs a migration plan first.
