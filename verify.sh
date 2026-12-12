#!/usr/bin/env bash
# Needs Java 17, Maven and Docker. Writes all output to verification.log.
set -euo pipefail
exec > >(tee verification.log) 2>&1
vol="waitlist-verify-$$"
cid=""
trap '[ -n "$cid" ] && docker rm -f "$cid" >/dev/null 2>&1; docker volume rm -f "$vol" >/dev/null 2>&1 || true' EXIT

echo "== build, tests, coverage"
mvn --batch-mode --no-transfer-progress clean verify
echo "== jar starts"
printf 'help\nquit\n' | WAITLIST_METRICS_PORT=0 java -jar target/*-all.jar
echo "== container keeps state across restarts"
docker build -t waitlist .
printf 'register a CS101\nenroll a\nquit\n' | docker run -i --rm -v "$vol:/data" waitlist
out=$(printf 'show\nquit\n' | docker run -i --rm -v "$vol:/data" waitlist)
grep -F 'enrolled=[a]' <<<"$out"
echo "== container metrics are reachable with the token and refused without it"
token="verify-token-0123456789"
cid=$(docker run -d -i --rm -v "$vol:/data" -e WAITLIST_METRICS_HOST=0.0.0.0 \
  -e WAITLIST_METRICS_TOKEN="$token" -p 127.0.0.1:19464:9464 waitlist)
for _ in $(seq 1 30); do
  curl -fs -H "Authorization: Bearer $token" http://127.0.0.1:19464/metrics >/dev/null && break
  sleep 1
done
curl -fs -H "Authorization: Bearer $token" http://127.0.0.1:19464/metrics | grep -q waitlist_
test "$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:19464/metrics)" = 401
echo "ALL CHECKS PASSED"
