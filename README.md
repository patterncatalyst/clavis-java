# clavis-java

The connected, low-side build repo: a Quarkus service built on UBI 10 OpenJDK 25.

clavis is a reference build for a FIPS OpenShift vulnerability-remediation supply chain. A CVE found in a running image is remediated in a connected (low-side) Java build, carried across an air gap to a Python build on the high side, and delivered to OpenShift through a signed, scanned, GitOps-driven pipeline. The loop closes when the fixed image is running and the scanner confirms it.

This repo is the Java side of clavis. It builds and publishes images where network access is available, and its artifacts are the ones that cross the air gap.

The full build plan is in [`clavis-gitops/_plans/r00-plan.md`](https://github.com/patterncatalyst/clavis-gitops/blob/main/_plans/r00-plan.md).

## What is here

| Path | Purpose |
|---|---|
| `src/`, `pom.xml` | Quarkus 3.40 service: `GET /crypto-selftest` (SHA-256, SecureRandom, active providers) and `GET /tls-selftest` (outbound TLS 1.3 handshake: protocol, cipher suite, named group). OpenTelemetry and Micrometer over OTLP. |
| `Containerfile` | Multi-stage UBI 10 / OpenJDK 25 build, every image by digest, no bundled crypto, ML-KEM hybrid groups excluded from `jdk.tls.namedGroups`. |
| `jbang/` | Single-file JBang run-path for `/crypto-selftest`. |
| `observability/`, `docs/OBSERVABILITY.md` | Local Grafana LGTM stack with podman compose. |
| `shipwright/` | Buildah ClusterBuildStrategy, Build, BuildRun template. |
| `tekton/` | Build, SBOM, scan-gate pipeline; see `tekton/README.md`. |
| `deploy/` | Kustomize base (image by digest) for Argo CD. |

Run locally: `mvn verify`, then `podman build -f Containerfile -t clavis-java:dev .`. FIPS-mode behaviour needs a FIPS host and is not verified by this repo's local checks.

## Pinned versions

[`docs/SURVEY.md`](docs/SURVEY.md) records the tool, operator, and base-image pins this build uses.

## License

Code is licensed under the Apache License 2.0; see [LICENSE](LICENSE).
Written content is licensed under CC BY 4.0; see [LICENSE-docs.md](LICENSE-docs.md).
