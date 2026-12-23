#!/usr/bin/env bash
# Regression cases for verify-image.sh: each case edits a copy of the real
# Containerfile and states whether the check must pass or fail.
# Usage: scripts/test-verify-image.sh
set -euo pipefail
cd "$(dirname "$0")/.."

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# The first FROM, as name:tag@digest, so the cases follow a Renovate bump.
first=$(grep -m1 -oE 'ubi10/[a-z0-9.-]+:[A-Za-z0-9._-]+@sha256:[0-9a-f]{64}' Containerfile) ||
  { echo "first FROM has no name:tag@digest" >&2; exit 1; }
name=${first%%:*}; name=${name#ubi10/}
tag=${first#*:}; tag=${tag%%@*}
digest=${first#*@}
failures=0

# check <name> <pass|fail> <sed expression applied to a copy of the Containerfile>
check() {
  sed -e "$3" Containerfile >"$tmp/Containerfile"
  verdict "$1" "$2"
}
# check_add <name> <pass|fail> <before|after> <line>: a copy with one line added
# at the top or the end (printf, so leading blanks survive on any sed)
check_add() {
  if [[ $3 == before ]]; then
    { printf '%s\n' "$4"; cat Containerfile; } >"$tmp/Containerfile"
  else
    { cat Containerfile; printf '%s\n' "$4"; } >"$tmp/Containerfile"
  fi
  verdict "$1" "$2"
}
verdict() {
  local name=$1 want=$2 got
  if CONTAINERFILE="$tmp/Containerfile" scripts/verify-image.sh >/dev/null 2>&1; then got=pass; else got=fail; fi
  if [[ "$got" == "$want" ]]; then
    printf 'ok    %-34s %s\n' "$name" "$got"
  else
    printf 'FAIL  %-34s want %s, got %s\n' "$name" "$want" "$got"
    failures=$((failures + 1))
  fi
}

check "current Containerfile"            pass 's/^//'
check "digest without a tag hint"        pass "1,/^FROM /s|$name:$tag@|$name@|"
check "tag only, no digest"              fail "1,/^FROM /s|$name:$tag@$digest|$name:$tag|"
check "non-UBI registry"                 fail "1,/^FROM /s|registry.access.redhat.com/ubi10/|docker.io/library/|"
check "UBI 9 instead of UBI 10"          fail "1,/^FROM /s|/ubi10/|/ubi9/|"
check "short digest"                     fail "1,/^FROM /s|$digest|${digest:0:15}|"
check "single stage"                     fail '/^FROM .*runtime/d'
check_add "lowercase from, outside registry"   fail after  'from docker.io/library/busybox AS extra'
check_add "indented FROM, outside registry"    fail after  '  FROM docker.io/library/busybox'
check "COPY --from an outside image"           fail "1,/--from=build/s|--from=build|--from=docker.io/library/busybox|"
check "copy --FROM, any case"                  fail "1,/--from=build/s|COPY --from=build|copy --FROM=elsewhere|"
check_add "COPY --from a stage not yet defined" fail before 'COPY --from=build /a /b'
check_add "RUN --mount from an outside image"  fail after  'RUN --mount=type=bind,from=docker.io/library/busybox,target=/x true'
check_add "RUN --mount=from= an outside image" fail after  'RUN --mount=from=docker.io/library/busybox,target=/x true'
check_add "RUN --mount from a defined stage"   pass after  'RUN --mount=type=bind,from=build,target=/x true'
check "ML-KEM in namedGroups"            fail 's|namedGroups=secp256r1|namedGroups=X25519MLKEM768,secp256r1|'
check "namedGroups not set"              fail '/^ENV JAVA_TOOL_OPTIONS=/d'

if [[ "$failures" -ne 0 ]]; then
  echo "$failures case(s) failed" >&2
  exit 1
fi
echo "all cases passed"
