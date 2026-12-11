#!/usr/bin/env bash
# Needs Java 17, Maven and Docker. Writes all output to verification.log.
set -euo pipefail
exec > >(tee verification.log) 2>&1
vol="waitlist-verify-$$"
trap 'docker volume rm -f "$vol" >/dev/null 2>&1 || true' EXIT

echo "== build, tests, coverage"
mvn --batch-mode --no-transfer-progress clean verify
echo "== jar starts"
printf 'help\nquit\n' | WAITLIST_METRICS_PORT=0 java -jar target/*-all.jar
echo "== container keeps state across restarts"
docker build -t waitlist .
printf 'register a CS101\nenroll a\nquit\n' | docker run -i --rm -v "$vol:/data" waitlist
out=$(printf 'show\nquit\n' | docker run -i --rm -v "$vol:/data" waitlist)
grep -F 'enrolled=[a]' <<<"$out"
echo "ALL CHECKS PASSED"
