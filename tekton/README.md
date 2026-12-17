# Tekton pipeline

`pipeline.yaml` (`clavis-java-build`) drives a Shipwright build and gates the result. It is authored from repo files and has not yet run on a cluster.

## Flow

```
create-buildrun -> await-buildrun -> syft-sbom -> scan-gate -> emit-image
```

| Task | What it does |
|---|---|
| `clavis-create-buildrun` | Creates a Shipwright `BuildRun` with an inline build spec pinned to the commit under build, output `<repo>:<sha>`. Returns `BUILDRUN_NAME`. |
| `clavis-await-buildrun` | Polls the BuildRun's `Succeeded` condition. On `True` it reads `.status.output.digest` and emits `BUILT_IMAGE_URL` / `BUILT_IMAGE_DIGEST`. It fails explicitly on `False`, on a timeout, on any status value it does not recognise, on a BuildRun still condition-less after the grace period, and on a digest that is not `sha256:<64 hex>` (Shipwright status-shape skew, R-SHP-skew). |
| `clavis-syft-sbom` | Runs Syft against `repo@digest` (SPDX JSON into the `sbom` workspace), then attaches it to the image as an OCI referrer with `oras`. |
| `clavis-scan-gate` | `roxctl image check` against `repo@digest`. A violated build-lifecycle policy that is enforced fails the task. Default policy: `Fixable Severity at least Important`. |
| `clavis-emit-image` | Re-publishes `IMAGE_URL` / `IMAGE_DIGEST`. |

The image is addressed by digest from the moment the BuildRun finishes. The Build's output reference carries a tag only because the registry assigns the digest on push.

## Why a separate emit task

Tekton Chains signs the type-hinted `IMAGE_URL` / `IMAGE_DIGEST` results of any TaskRun. The await task therefore names its results `BUILT_IMAGE_*`, and only `emit-image`, which runs after the scan gate, produces `IMAGE_URL` / `IMAGE_DIGEST`. An image that fails the gate is never signed. The pipeline exposes the same two names as pipeline results. Chains itself is configured later, in clavis-gitops.

## Prerequisites on the cluster

- Shipwright Builds operator (v0.20.0 conventions) and OpenShift Pipelines.
- Namespace `clavis` with the `pipeline` ServiceAccount (`tekton/rbac.yaml` lets it manage BuildRuns).
- `shipwright/clusterbuildstrategy-buildah.yaml` applied (cluster-scoped).
- Secret `stackrox-api-token` (key `token`) holding a Central API token with image-check permission. Create it from your own shell; never commit it.
- The buildah step runs as UID 0 with `SETFCAP` and the vfs storage driver. Binding the `pipeline` ServiceAccount to an SCC that permits this is a cluster step.

## Running it

Apply: `oc apply -k shipwright/ && oc apply -k tekton/`.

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

Params: `git-revision` (commit SHA) and `central-endpoint` (`host:443`). For CRC's self-signed Central route, also set the scan task's `insecure-skip-tls-verify` to `true`.

## Status

Local checks only: YAML parses, the Shipwright resources validate against the v0.20.0 CRD schemas, and the await task's branch logic was exercised against a stubbed `oc`. Not yet verified on a cluster: the buildah step under SCC, the internal-registry push, `oras attach` against the OpenShift registry, the roxctl policy behaviour, and Chains signing.
