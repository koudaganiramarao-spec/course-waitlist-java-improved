# AI Usage Disclosure

## 1. Overview
AI tools were used as engineering assistants during the development and review of this Java 17 course waitlist application. Their suggestions were treated as proposals and checked against tests and CI results. The author is responsible for the submitted repository.

## 2. AI Tools Used

| Tool | Purpose |
|---|---|
| ChatGPT | Java implementation assistance, design discussion, testing suggestions, documentation and code review |
| Claude | Repository review, then implementation of improvements: command journal, metrics token authentication, burn-rate alerts, Docker and release setup, clearer CLI messages, runbook and SLO documents, and `CliSessionTest.java` |

## 3. Review Findings Fixed With Claude

| Finding | Fix |
|---|---|
| Alert rules were never loaded | Added `rule_files` to `prometheus.yml` |
| Maven ignored `sonar-project.properties` | Moved settings to `pom.xml` |
| Invalid metrics port crashed the CLI | Handled the error |
| Locale-dependent lowercasing | Used `Locale.ROOT` |
| One status covered two different failures | Added `UPDATE_CONFLICTS_WITH_ENROLLMENT` |
| State lost on restart | Added an optional journal with backup |
| Journal failed on a half-written character and allowed two writers | Fixed both, with tests |
| Metrics endpoint unprotected | Added token authentication |
| CI coverage was 78%, minimum 80% | Added a CLI session test |
| Docker metrics endpoint unreachable from the host, with no instructions | Documented the host, token and port settings; `verify.sh` now checks it |
| Journal could not detect silent corruption | Added a CRC-32 per entry, and two rotating backups |
| `/health` showed seat counts to anyone; short tokens allowed | Counts need the token; tokens must be 16+ characters; failed attempts are logged |

## 3a. Later Improvements With Claude (second review round)

| Finding | Fix |
|---|---|
| Maven Central returned HTTP 429 and failed the build | Added `.mvn/maven.config` so every Maven run (CI, CodeQL, release, Docker, local) retries rate-limited downloads. An earlier attempt used settings the Maven version ignores; it was corrected |
| No metrics for the journal | Added journal size, replay time and write-failure metrics |
| Replaying the journal inflated operation counters | Operation metrics are suppressed during replay, with a test |
| Unlimited token guessing on `/metrics` | Failed attempts are throttled (429 after 20 a minute); valid tokens are never blocked; tested |
| Unresolvable metrics host crashed the CLI | Rejected with a clear message and the CLI continues without metrics; tested |
| Capacity and prerequisite typed in two places | One set of constants shared by the offering, banner and journal header |
| No alerts for journal growth or slow replay | Added two alerts with promtool tests, plus runbook sections and a restore-drill checklist |
| Logs were plain text | Added `JsonLogLayout` (one JSON object per line, no new dependency) with tests |
| `/health` ignored the journal | Health now reports the journal as UP, DOWN or NONE and turns the service DOWN (503) if it cannot be written; tested |
| No tracing | Deliberately not added: a single process with no outgoing calls gains little, and a tracing SDK is a heavy dependency; the correlation ID in each log line covers it |
| Docker image never built in CI | Added a `docker-smoke` job that runs `verify.sh` (jar start, restart persistence, token-protected metrics) |
| No deployment step | Release tags now also push the image to GitHub Container Registry |
| Floating Docker tags | Base images pinned to exact Java 17 versions and updated by hand (Dependabot would propose Java 24 and 27, so it ignores them); digest pinning and commit-SHA pinning of Actions not done |
| Coverage counted lines only | Added a branch-coverage rule at 50% as a first, unmeasured floor |
| Stale README and design text | Updated to describe the journal and the token |

After these changes, Java CI #28 and CodeQL #28 passed on GitHub.

## 4. Verification History
- The first CI builds failed the coverage gate (78% against an 80% minimum).
- After the CLI session test was added, Java CI run #10 passed.
- CodeQL passed, and code scanning showed 0 open alerts.
- Test suites were also run locally with the metrics class stubbed, because the Maven libraries were not reachable there.

## 5. Not Yet Verified
The restore drill in `RUNBOOK.md` has not been practised, and the escalation contacts there are still placeholders. Docker container, `verify.sh`, the new checksum and rotating-backup behaviour outside unit tests, the release workflow, SonarQube analysis, live alert delivery, and the `/metrics` token with a real Prometheus. Green CI does not prove these.

## 6. Limitations
In-memory state with an optional single-process journal, no distributed locking, no user authentication, no tracing, and illustrative SLO targets that need real workload data.

## 7. Transparency
A prompt-by-prompt history was not kept. Section 2 lists what each tool was used for, as far as it is known.
