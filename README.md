# clavis-java

The connected, low-side build repo: a Quarkus service built on UBI 10 OpenJDK 25.

clavis is a reference build for a FIPS OpenShift vulnerability-remediation supply chain. A CVE found in a running image is remediated in a connected (low-side) Java build, carried across an air gap to a Python build on the high side, and delivered to OpenShift through a signed, scanned, GitOps-driven pipeline. The loop closes when the fixed image is running and the scanner confirms it.

This repo is the Java side of clavis. It builds and publishes images where network access is available, and its artifacts are the ones that cross the air gap.

The full build plan is in [`clavis-gitops/_plans/r00-plan.md`](https://github.com/patterncatalyst/clavis-gitops/blob/main/_plans/r00-plan.md).

## Pinned versions

[`docs/SURVEY.md`](docs/SURVEY.md) records the tool, operator, and base-image pins this build uses.

## License

Code is licensed under the Apache License 2.0; see [LICENSE](LICENSE).
Written content is licensed under CC BY 4.0; see [LICENSE-docs.md](LICENSE-docs.md).
