#!/usr/bin/env bash
# Static checks on the Containerfile and (optionally) a built image.
# A lint for the repository's own Containerfile, read line by line: line
# continuations or an escape directive can hide an instruction from it, so it
# is not a gate against a hostile Containerfile. The air-gapped Python lane
# enforces its bases in the build itself (buildah with an empty store).
# Usage: scripts/verify-image.sh [image]
#   CONTAINERFILE  file to check, absolute or relative to the repo root (default:
#                  Containerfile); scripts/test-verify-image.sh uses it
set -euo pipefail
cd "$(dirname "$0")/.."
cf=${CONTAINERFILE:-Containerfile}
[[ -f "$cf" ]] || { echo "FAIL: no $cf" >&2; exit 1; }

fail() { echo "FAIL: $*" >&2; exit 1; }

# Containerfile: every FROM is a registry.access.redhat.com UBI image by digest.
# A tag before the digest (name:1.24@sha256:...) is allowed as a readable hint;
# the digest is required and is what the registry resolves. Instructions are
# case-insensitive, so any line starting with "from" must be in this form.
# Every --from= (COPY) or from= (RUN --mount) must name a stage defined above
# it, so no image is pulled outside a checked FROM.
ubi_from='^FROM registry\.access\.redhat\.com/ubi10/[a-z0-9.-]+(:[A-Za-z0-9._-]+)?@sha256:[0-9a-f]{64}( AS ([a-z]+))?$'
any_from='^[[:space:]]*[Ff][Rr][Oo][Mm][[:space:]]'
from_ref='(^|[[:space:],=])-{0,2}[Ff][Rr][Oo][Mm]=([^,[:space:]]+)'
stages=" " nfrom=0
while IFS= read -r line || [[ -n "$line" ]]; do
  if [[ "$line" =~ $any_from ]]; then
    [[ "$line" =~ $ubi_from ]] || fail "FROM not UBI10-by-digest: $line"
    nfrom=$((nfrom + 1))
    [[ -z "${BASH_REMATCH[3]}" ]] || stages+="${BASH_REMATCH[3]} "
    continue
  fi
  rest=$line
  while [[ "$rest" =~ $from_ref ]]; do
    [[ "$stages" == *" ${BASH_REMATCH[2]} "* ]] || fail "copies from ${BASH_REMATCH[2]}, not a stage defined above: $line"
    rest=${rest#*"${BASH_REMATCH[0]}"}
  done
done <"$cf"
[[ $nfrom -ge 2 ]] || fail "Containerfile is not multi-stage"

# namedGroups pin is present, and no ML-KEM hybrid is in it.
ng="$(grep -E '^ENV JAVA_TOOL_OPTIONS=.*jdk\.tls\.namedGroups=' "$cf")" || fail "jdk.tls.namedGroups not set"
[[ "$ng" != *MLKEM* ]] || fail "namedGroups list contains an ML-KEM group"
grep -q 'RedHatFIPSFilter' "$cf" || fail "explanatory comment missing"
grep -q 'MANDREL-414' "$cf" || fail "MANDREL-414 note missing"

if [[ $# -ge 1 ]]; then
  env_line="$(podman inspect "$1" --format '{{range .Config.Env}}{{println .}}{{end}}' | grep '^JAVA_TOOL_OPTIONS=')"
  [[ "$env_line" == *jdk.tls.namedGroups=* && "$env_line" != *MLKEM* ]] || fail "image env lacks the namedGroups pin"
  echo "image env: $env_line"
fi
echo "OK"
