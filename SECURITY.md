# Security notes

## Threat model (what this project does and does not defend against)

| Threat | Mitigation | Remaining risk |
|---|---|---|
| Someone reads metrics | `/metrics` needs a bearer token of 16+ characters; compared in constant time; non-loopback binds require it | Plain HTTP: use a TLS proxy off-host |
| Someone learns seat counts | `/health` shows only UP/DOWN without the token | Anyone with the token sees counts |
| Guessing the token | Failed attempts are logged with the caller's address | No rate limiting or lockout |
| Journal tampering or silent corruption | Each entry has a CRC-32; startup fails closed with a restore hint | A CRC detects accidents, not a deliberate attacker |
| Other users reading the journal | Owner-only file permissions (POSIX) | Learner IDs are unencrypted |
| Running as root in a container | Image runs as a non-root user | None known |
| Malicious input | Line length and control-character limits | None known |
| Vulnerable libraries or code | Dependabot, CodeQL | Alerts must be reviewed |
| Anyone running the CLI | None | No user authentication or roles |

## Repository settings to enable
Under Settings, then Code security: Dependabot alerts, secret scanning and push protection.

## Restore
Stop the process and keep a copy of the damaged journal. Copy `journal.bak` (the newest good copy) over the journal; if that is damaged too, use `journal.bak.1`. Restart. Changes after the last startup backup are lost.

## Reporting a problem
Open a private security advisory on GitHub (Security tab, Report a vulnerability).
