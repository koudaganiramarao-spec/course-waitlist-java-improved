# Security notes

- `/metrics` needs `Authorization: Bearer TOKEN` when `WAITLIST_METRICS_TOKEN` is set. A token is required for non-loopback hosts. Traffic is plain HTTP, so use a TLS proxy off-host.
- `/health` is unauthenticated and shows seat and waitlist counts.
- The journal and its `.bak` hold learner IDs unencrypted. Permissions are owner-only on POSIX systems.
- The CLI has no user authentication: anyone who can run it can change enrollments.

## Restore
Stop the process, keep a copy of the damaged journal, copy `.bak` over the journal and restart. The backup is taken at startup, so changes made since then are lost.
