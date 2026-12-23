#!/usr/bin/env bash
# Static checks on the Containerfile and (optionally) a built image.
# Usage: scripts/verify-image.sh [image]
set -euo pipefail
cd "$(dirname "$0")/.."

fail() { echo "FAIL: $*" >&2; exit 1; }

# Containerfile: every FROM is a registry.access.redhat.com UBI image by digest.
# A tag before the digest (name:1.24@sha256:...) is allowed as a readable hint;
# the digest is required and is what the registry resolves.
froms="$(grep -E '^FROM ' Containerfile)"
while IFS= read -r line; do
  [[ "$line" =~ ^FROM\ registry\.access\.redhat\.com/ubi10/[a-z0-9.-]+(:[A-Za-z0-9._-]+)?@sha256:[0-9a-f]{64}(\ AS\ [a-z]+)?$ ]] \
    || fail "FROM not UBI10-by-digest: $line"
done <<<"$froms"
[[ "$(grep -c '^FROM ' Containerfile)" -ge 2 ]] || fail "Containerfile is not multi-stage"

# namedGroups pin is present, and no ML-KEM hybrid is in it.
ng="$(grep -E '^ENV JAVA_TOOL_OPTIONS=.*jdk\.tls\.namedGroups=' Containerfile)" || fail "jdk.tls.namedGroups not set"
[[ "$ng" != *MLKEM* ]] || fail "namedGroups list contains an ML-KEM group"
grep -q 'RedHatFIPSFilter' Containerfile || fail "explanatory comment missing"
grep -q 'MANDREL-414' Containerfile || fail "MANDREL-414 note missing"

if [[ $# -ge 1 ]]; then
  env_line="$(podman inspect "$1" --format '{{range .Config.Env}}{{println .}}{{end}}' | grep '^JAVA_TOOL_OPTIONS=')"
  [[ "$env_line" == *jdk.tls.namedGroups=* && "$env_line" != *MLKEM* ]] || fail "image env lacks the namedGroups pin"
  echo "image env: $env_line"
fi
echo "OK"
