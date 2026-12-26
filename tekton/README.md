# Tekton pipeline

`pipeline.yaml` (`clavis-java-build`) drives a Shipwright build and gates the result. It has run on OpenShift Local 4.22.14; see Status.

## Flow

```
create-buildrun -> await-buildrun -> syft-sbom -> scan-gate -> emit-image
```

| Task | What it does |
|---|---|
| `clavis-create-buildrun` | Creates a Shipwright `BuildRun` with an inline build spec pinned to the commit under build, output `<repo>:<sha>`. Returns `BUILDRUN_NAME`. |
| `clavis-await-buildrun` | Polls the BuildRun's `Succeeded` condition. On `True` it reads the digest from `.status.output.digest` and the repository from `.status.buildSpec.output.image` (the inline spec's resolved output), and emits `BUILT_REPO` / `BUILT_SHA`. It fails explicitly on `False`, on a timeout, on any status value it does not recognise, on a BuildRun still condition-less after the grace period, and on a digest that is not `sha256:<64 hex>` (Shipwright status-shape skew). |
| `clavis-syft-sbom` | Runs Syft against `repo@digest` (SPDX JSON into the `sbom` workspace), then pushes it with `oras` to the image's repository under the tag `sha256-<hex>.sbom`, derived from the digest (the cosign tag convention; the OpenShift registry has no referrers API). |
| `clavis-scan-gate` | `roxctl image check` against `repo@digest`. It evaluates all policies and fails the task when one whose enforcement includes "fail the build" is violated. Which policies enforce is Central-side policy-as-code in clavis-gitops; the fixable-CVE policy is set to fail the build there. `roxctl image check` has no flag to name policies. |
| `clavis-emit-image` | Re-publishes `IMAGE_URL` / `IMAGE_DIGEST`. |

The image is addressed by digest from the moment the BuildRun finishes. The Build's output reference carries a tag only because the registry assigns the digest on push.

## Why a separate emit task

Tekton Chains type-hints signable images by matching result names with `strings.HasSuffix(name, "IMAGE_URL")` and `strings.HasSuffix(name, "IMAGE_DIGEST")`. A name like `BUILT_IMAGE_URL` still ends in `IMAGE_URL`, so it would match and Chains would sign the await task's image before the scan gate. The await task therefore names its results `BUILT_REPO` / `BUILT_SHA`, which do not match the suffix. Only `emit-image`, which runs after the scan gate, produces `IMAGE_URL` / `IMAGE_DIGEST`. This pipeline never signs an image that fails the gate. Chains would still sign the same image if another run on the cluster named it, so a verifier checks the signed provenance as well (clavis-gitops `infrastructure/verify-signing.sh`). The pipeline exposes the same two names as pipeline results. Chains itself is configured later, in clavis-gitops.

## The gate depends on Central enforcement

`roxctl image check` exits 0 when no enforced build-stage policy exists, so the gate fails OPEN if Central is unconfigured. Enforcement is configured in clavis-gitops; treat an enforced build-stage policy set to "fail the build" (the fixable-CVE policy) as a hard dependency of signing. An in-pipeline preflight that asserts such a policy exists is tracked for a later iteration (it needs a live cluster to test).

## Prerequisites on the cluster

- Shipwright Builds operator (v0.20.0 conventions) and OpenShift Pipelines.
- Namespace `clavis` with the `pipeline` ServiceAccount (`tekton/rbac.yaml` lets it manage BuildRuns).
- `shipwright/clusterbuildstrategy-buildah.yaml` applied (cluster-scoped).
- Secret `stackrox-roxctl-token` (key `token`) holding a Central API token with image-check permission, and ConfigMap `stackrox-central-ca` (key `ca.pem`) holding Central's CA. clavis-gitops `stackrox/bootstrap.sh` creates both; never commit the token. The scan task mounts the ConfigMap, so without it the TaskRun waits in `ContainerCreating` until it times out.
- Secret `clavis-registry-auth` (keys `.dockerconfigjson` and `config.json`) for the `dockerconfig` workspace, created by clavis-gitops `infrastructure/registry-auth.sh`.
- The buildah step runs as UID 0 with `SETFCAP` and the vfs storage driver. Binding the `pipeline` ServiceAccount to an SCC that permits this is a cluster step.

## Running it

Apply the strategy, then the pipeline through clavis-gitops `tools/with-tool-images.sh`, which adds the digests of the Syft and ORAS images your cluster built (`tools/build-tools.sh` there):

```bash
oc apply -k shipwright/
../clavis-gitops/tools/with-tool-images.sh tekton/ | oc apply -f -
```

A PipelineRun binds two workspaces. For registry credentials, project the pull/push Secret so it contains `config.json`:

```yaml
workspaces:
  - name: sbom
    volumeClaimTemplate:
      spec: {accessModes: [ReadWriteOnce], resources: {requests: {storage: 100Mi}}}
  - name: dockerconfig
    secret:
      secretName: <dockerconfigjson secret>
      items:
        - {key: .dockerconfigjson, path: config.json}
```

Params: `git-revision` (commit SHA) and `central-endpoint`, which clavis-gitops admission requires to be the in-cluster service `central.stackrox.svc:443`. The scan task verifies Central's certificate against ConfigMap `stackrox-central-ca` (key `ca.pem`); clavis-gitops `stackrox/bootstrap.sh` creates it, with the `stackrox-roxctl-token` Secret.

## Status

Run on OpenShift Local 4.22.14 (the clavis site's modules 6 to 9 quote the output): the buildah step under `pipelines-scc`, the push to the internal registry, the SBOM push, the scan gate passing the built image and failing an old UBI image with fixable CVEs, and Tekton Chains signing the gated digest, checked with clavis-gitops `infrastructure/verify-signing.sh`. Locally, the YAML parses, the Shipwright resources validate against the v0.20.0 CRD schemas, and the await task's branch logic is exercised against a stubbed `oc`.
