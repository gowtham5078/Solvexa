# Solvexa Observability, Metrics & Alerting

## 1. Endpoints & Telemetry Access Control
- **`GET /api/v1/health`:** Reports live PostgreSQL (`SELECT 1`), Redis (`PING`), and Kafka enabled/disabled status.
- **`GET /actuator/health`:** Spring Boot Actuator liveness/readiness probe.
- **`GET /actuator/prometheus`:** Restricted to authenticated `ROLE_ADMIN` (`SecurityConfig`), or dedicated constant-time scrape token authentication via `MetricsScrapeTokenFilter` (`X-Metrics-Token` or `Authorization: Bearer ${PROMETHEUS_SCRAPE_TOKEN}` scoped exclusively to `/actuator/prometheus`).

## 2. Custom Domain Metrics (`VeriLedgerMetrics`)
- `veriledger.zk.proof.generation` (Timer): Groth16 witness + proof generation latency & solvent/non-solvent outcome counts.
- `veriledger.zk.proof.verifications` (Counter): Breakdown by `VERIFIED_SOLVENT`, `VERIFIED_NOT_SOLVENT`, `INVALID_PROOF`, `MISSING_ATTESTATION`, `STALE_SNAPSHOT`.
- `veriledger.snapshots.duration` (Timer): Watermark lock + reconciliation snapshot runtime.
- `veriledger.outbox.*`, Kafka DLT counters, and HTTP `http.server.requests` histograms.

## 3. Dashboards & Alert Rules
- `monitoring/prometheus.yml`: Scrapes `backend:8080/actuator/prometheus` every `15s` using `${PROMETHEUS_SCRAPE_TOKEN}` (`--enable-feature=expand-env`) and evaluates `monitoring/alerts.yml`.
- `monitoring/grafana/provisioning/` & `monitoring/grafana/dashboards/`: Pre-provisioned Solvexa operational dashboard (`http://localhost:3000`).
- **Correlation:** `RequestCorrelationFilter` binds/propagates `X-Request-Id` into SLF4J MDC and CORS response headers across distributed traces.
