# AI usage record

## Where AI assistance was used
AI assistance helped translate the Python implementation to Java 17, propose the Maven structure, suggest tests, write documentation and comments, and add observability scaffolding. The tool used for that work was not recorded here.

## Review with Claude (December 2026)
Claude reviewed the repository and then made these changes on request.

| Problem found | Change | How checked |
|---|---|---|
| Alert rules were never loaded | Added `rule_files` | Not run in Prometheus |
| Maven scanner ignores `sonar-project.properties` | Moved settings to `pom.xml` | Not run against SonarQube |
| Invalid metrics port crashed the CLI | Handled the error | CLI run with an invalid port |
| Lowercasing depended on system locale | Used `Locale.ROOT` | Compiled only for the CLI |
| One status covered two different failures | Added `UPDATE_CONFLICTS_WITH_ENROLLMENT` | Domain tests |
| HTTP executor was not shut down | Shut it down on close | Compiled only |

Claude also drafted `SLO.md` and `RUNBOOK.md`. Domain and integration tests ran with the metrics class replaced by a stub. The observability tests, full Maven build and coverage gate were not run.

## Second round with Claude
Claude added a command journal, burn-rate alerts, Alertmanager routing, a postmortem template and release notes. One correction during this work: an earlier Claude edit added a multi-catch that did not compile; compiling exposed it and it was removed. See the checks below.

Checked: 19 tests passed with the metrics class stubbed; a CLI restart restored state from the journal; `promtool` config check and a fast-burn rule test passed; `amtool` accepted the routing config. Not run: full Maven build, coverage gate, observability tests, Sonar, CI, live alert delivery. The slow-burn rule has no unit test.

## Reliability follow-up with Claude
Claude's first journal decoded the file before discarding a partial line, so a split character could block startup, and it allowed two writers. Both were fixed with tests.

## Security and recovery follow-up with Claude
Claude added metrics token authentication, input limits, owner-only journal files, a startup backup, more alert tests, CodeQL and Dependabot. CodeQL and Dependabot have not run.

## Packaging with Claude
Claude added a runnable jar, Dockerfile and release workflow. None of these has been built or run.

## Usability with Claude
Claude added a help command and plain-language result messages.

## Human review
- [ ] Run `mvn clean verify` and record the results here.
- [ ] Review the diff, including the new status (a change in API behavior).
- [ ] Verify `/health`, `/metrics` and alert loading.
- [ ] Add examples of AI suggestions you rejected or corrected.
      
## CI results (11 December 2026)

- The first Java CI builds I opened failed the coverage gate (78%, minimum 80%).
- Claude wrote `CliSessionTest.java`; I uploaded it to the repository.
- Java CI run #10 (commit f3852b7) then passed.
- CodeQL passed on the same commit, and Code scanning showed 0 open alerts.
- Earlier "not run" notes about the build and CodeQL describe the state before this.
- Still not run: the Docker container and `verify.sh`.

