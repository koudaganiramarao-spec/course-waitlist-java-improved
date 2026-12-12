# Proposed service level objectives

These are illustrative targets, not measured results. Revisit them once real traffic exists.

| SLI | Source | Proposed 30-day target |
|---|---|---|
| Availability: successful scrapes / all scrapes | `avg_over_time(up{job="course-waitlist"}[30d])` | 99.5% |
| Correctness: operations without an unexpected exception | `waitlist_operation_errors_total` / `waitlist_operation_duration_seconds_count` | 99.9% |
| Latency: operations under the threshold | `waitlist_operation_duration_seconds_bucket` | 99% under 500 ms |

| Durability: accepted changes saved to the journal | `waitlist_journal_write_failures_total` (the service stops on a failure) | 0 failures |

Error budget for 99.5% availability is about 3.6 hours per 30 days. If the budget is spent, reliability fixes come before features.

Gaps: burn-rate alerts cover only the success SLO. Counters restart from zero with the process, and journal replay adds to them. Scrape success is only a proxy for user-facing availability. The 500 ms threshold is generous for in-memory operations and needs a baseline.
