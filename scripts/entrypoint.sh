#!/bin/bash
# Container entrypoint: mint an ephemeral self-signed PKCS12 for the loopback
# HTTPS listener unless the operator mounted real key material, then hand off
# to the UBI run-java launcher. Nothing is written outside /tmp and nothing
# is baked into the image layers.
set -euo pipefail

if [[ -z "${QUARKUS_TLS_KEY_STORE_P12_PATH:-}" ]]; then
  tls_dir="$(mktemp -d /tmp/clavis-tls.XXXXXX)"
  chmod 700 "$tls_dir"
  CLAVIS_TLS_PW="$(head -c 24 /dev/urandom | base64 | tr -d '=+/\n')"
  # -storepass:env keeps the password out of the process table.
  CLAVIS_TLS_PW="$CLAVIS_TLS_PW" keytool -genkeypair -alias clavis \
    -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 30 \
    -dname "CN=localhost" -ext "SAN=dns:localhost,ip:127.0.0.1" \
    -storetype PKCS12 -keystore "$tls_dir/tls.p12" -storepass:env CLAVIS_TLS_PW >/dev/null
  export QUARKUS_TLS_KEY_STORE_P12_PATH="$tls_dir/tls.p12"
  export QUARKUS_TLS_KEY_STORE_P12_PASSWORD="$CLAVIS_TLS_PW"
  # Loopback self-call trusts exactly the cert it just minted.
  export CLAVIS_TLS_TRUST_STORE_PATH="$tls_dir/tls.p12"
  export CLAVIS_TLS_TRUST_STORE_PASSWORD="$CLAVIS_TLS_PW"
  unset CLAVIS_TLS_PW
fi

exec /opt/jboss/container/java/run/run-java.sh "$@"
