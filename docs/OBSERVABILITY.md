# Local observability

`observability/compose.yaml` runs the `grafana/otel-lgtm` all-in-one image (Grafana, Loki, Tempo, Mimir/Prometheus and an OpenTelemetry Collector) pinned by digest. The service exports traces, metrics and logs over OTLP HTTP.

## Run it

```bash
podman build -f Containerfile -t clavis-java:dev .
podman compose -f observability/compose.yaml --profile app up -d
```

Without `--profile app` only LGTM starts, which suits running the service from `mvn quarkus:dev` on the host (it exports to `http://localhost:4318` by default).

| URL | What |
|---|---|
| http://localhost:3000 | Grafana (anonymous admin, local only) |
| http://localhost:4318 | OTLP HTTP intake |
| http://localhost:8080 | the service |

## Generate telemetry

```bash
curl -s localhost:8080/crypto-selftest
curl -s localhost:8080/tls-selftest
```

## See it

- **Traces**: Grafana, Explore, datasource Tempo, search `service.name = clavis-java`. Each request is a `GET /crypto-selftest` or `GET /tls-selftest` span.
- **Metrics**: Explore, datasource Prometheus, query `http_server_active_requests` or `jvm_memory_used_bytes`. The Micrometer registry is bridged to OpenTelemetry, and metrics export on a 60 second interval, so allow about a minute after the first request.
- **Logs**: Explore, datasource Loki, `{service_name="clavis-java"}`.

The Tempo, Loki and Prometheus datasources are provisioned from `observability/grafana/provisioning/datasources/datasources.yaml`, including trace-to-logs and metric exemplar links.

## Pointing at another collector

The endpoint comes from `OTEL_EXPORTER_OTLP_ENDPOINT` (default `http://localhost:4318`). In compose the app uses the service name `http://lgtm:4318`. In the cluster, `deploy/deployment.yaml` points at an in-cluster collector Service. `OTEL_SDK_DISABLED=true` turns export off.

Stop: `podman compose -f observability/compose.yaml --profile app down`.
