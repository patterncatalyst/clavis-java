# clavis-java

The connected, low-side build repository: a Quarkus service built on UBI 10 with the Red Hat build of OpenJDK 25.

Part of [clavis](https://github.com/patterncatalyst/clavis); the hands-on site is at https://patterncatalyst.github.io/clavis/.

clavis is a reference build for a FIPS OpenShift vulnerability-remediation supply chain. A CVE found in a running image is remediated in a connected (low-side) Java build, carried across an air gap to a Python build on the high side, and delivered to OpenShift through a signed, scanned, GitOps-driven pipeline. The loop closes when the fixed image is running and the scanner confirms it.

This repo is the Java side of clavis. It builds and publishes images where network access is available, and its artifacts are the ones that cross the air gap.

The build plans are in [`clavis-gitops/_plans/`](https://github.com/patterncatalyst/clavis-gitops/tree/main/_plans).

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

Run locally: `mvn verify`, then `podman build -f Containerfile -t clavis-java:dev .`.

## Status

The pipeline ran on OpenShift Local 4.22.14: the Shipwright build, the SPDX SBOM pushed beside the image, the RHACS scan gate (passing this image and failing an old UBI image with fixable CVEs), and Tekton Chains signing of the gated digest. The site's modules 6 to 9 quote the pipeline output, and module 10 the signed-only admission that follows. FIPS-mode behaviour, including the TLS 1.3 handshake with the `jdk.tls.namedGroups` fix, needs a FIPS host and is not verified here.

## Policy gate

CI runs the platform policy from [clavis-gitops](https://github.com/patterncatalyst/clavis-gitops/tree/main/policy) at a pinned commit over every manifest and Containerfile here; the `policy-ok` check must pass before a merge. `.policy-ignore` lists the paths it skips (the local compose stack). To run it by hand with clavis-gitops checked out beside this repository (needs conftest, opa, yq and kubectl; `../clavis-gitops/policy/install-tools.sh ~/.local/bin` installs the first two):

```bash
../clavis-gitops/policy/check-repo.sh .
```

## Pinned versions

[`docs/SURVEY.md`](docs/SURVEY.md) records the tool, operator, and base-image pins this build uses.

## License

Code is licensed under the Apache License 2.0; see [LICENSE](LICENSE).
Written content is licensed under CC BY 4.0; see [LICENSE-docs.md](LICENSE-docs.md).
