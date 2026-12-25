# Simulation operations

## Disposable local deployment

Build the backend from the [setup guide](phone-transfers.md). Docker Desktop must be running with Linux containers. From the repository root run the following in PowerShell.

```powershell
./scripts/container-check.ps1
```

The test creates a fresh Compose project with random local credentials. The database, Spring API, Prometheus and Grafana share a network namespace with only a loopback interface. The API runs as a non-root user in a read-only container. It has no issuer, provider key or host port. PostgreSQL uses temporary storage. The test checks the simulation mode, Grafana health, eight provisioned panels, and a live Prometheus sample. It then removes the disposable deployment. The ordinary local wallet and its database remain separate.

For an interactive lab, leave the desktop dashboard unchanged and import [the operations panels](../../infrastructure/panels/relay.json) into a separate local Grafana installation with a Prometheus datasource named `relay-local` by UID. Use the [scrape configuration](../../infrastructure/prometheus.yml) and bind both tools to 127.0.0.1. The [datasource](../../infrastructure/monitoring/datasources/relay.yaml) and [dashboard provider](../../infrastructure/monitoring/dashboards/relay.yaml) show the file-based setup used by the containers. See [Prometheus configuration](https://prometheus.io/docs/prometheus/latest/configuration/configuration/) and [Grafana provisioning](https://grafana.com/docs/grafana/latest/administration/provisioning/).

## Observe the signed local lab

Append `--relay.metrics=true` to the Java command when starting the signed simulation. The endpoint is off by default. With this flag, local desktop HTTP callers can retrieve aggregate counters without an account. The phone HTTPS connector refuses this endpoint. Do not proxy it or expose the desktop API outside loopback.

```powershell
curl.exe --noproxy "*" -fsS http://127.0.0.1:8080/internal/metrics
node.exe scripts/check-api.mjs
```

The API script verifies the mode, seven critical operation contracts, checkout isolation and anonymous denial on Operations. It writes the generated OpenAPI schema to `backend/target/simulation-openapi.json`. CI exports just this schema. Local logs, credentials, builds and wallet identifiers stay off GitHub.

For a slow sync, use its traceparent response header. The trace ID is the second field separated by hyphens. Look for the same ID at `stage=sync` and `stage=local_delivery` in the local API log. The client may pass a valid version 00 traceparent. Context is for correlation only. The reporting worker records the trace after commit. An exact retry can return an existing journal without creating another delivery. A missing marker on a newly committed transfer is a reporting problem. Never submit a different purchase ID to fix it.

Watch the pending count, oldest pending age and PostgreSQL lock waiters together. A durable outbox record is inserted in the same transaction as the final decision. After a restart the worker retries undispatched records. It processes at most 100 per pass and uses a separate unique reporting receipt. It has no financial posting code. Run the [read-only ledger audit](../research/milestones.md) if delivery remains delayed. Quarantined devices require review and replacement. Acknowledging an alert alone cannot re-enable the affected key.

## Automation

[GitHub Actions](../../.github/workflows/verify.yml) runs a disposable PostgreSQL integration suite, policy checks, OpenAPI export, container deployment and teardown, Android build, dependency audit and web unit tests. Jobs use pinned actions and read-only repository permissions. The hosted Android job has no private issuer and skips the opt-in live-loopback JVM case. The local emulator acceptance test is separate. CI never deploys to a public host or transfers money. Dependency alerts require human review. See [GitHub Actions security guidance](https://docs.github.com/en/actions/reference/security/secure-use).
