# SentinelOps Architecture & Design Decisions

This document summarizes the key engineering decisions behind SentinelOps (`io.sentinelops`).

---

## 1. Alert-to-Diagnosis Lifecycle

1. **Scrape & Alert Evaluation**: Prometheus scrapes `demo-app:8080/actuator/prometheus` and `sentinelops-agent:8081/actuator/prometheus` every 15s and evaluates the 5 alert rules in `prometheus/alert_rules.yml`.
2. **Routing & Inhibition**: Alertmanager groups alerts by `["alertname", "service"]`, suppresses `warning` alerts when a matching `critical` alert exists for the same `(service, category)`, and forwards batched payloads to `POST /api/alert/webhook`.
3. **Deterministic Context Collection**: `AlertAnalysisService` persists the initial `Incident` (`ANALYZING`), collects live metrics, logs, and runbooks, snapshots the raw untruncated payload into `context_snapshot`, and builds a backend-tracked Evidence Index.
4. **Structured LLM Reasoning**: `AiModelRegistry` resolves the requested model alias (defaulting to Groq's `qwen/qwen3.8-27b` at `temperature=0.1`, `max-tokens=800`) and invokes Spring AI's `ChatClient` over Groq's OpenAI-compatible endpoint (`https://api.groq.com/openai`) with strict JSON schema and citation rules. Prompt context sections are bounded (`3500` chars metrics, `3500` chars logs, `2500` chars runbooks) so single incidents fit comfortably within Groq's free-tier 8,000 TPM quota while retaining full untruncated payloads in `context_snapshot`.
5. **Post-Processing & Guardrails**: The backend strips optional Markdown fences, resolves `[E{n}]` citation indexes against real executed queries, applies the deterministic heap-confidence floor for `HighMemoryUsage`, and updates PostgreSQL (`COMPLETED` or `FAILED`).

---

## 2. Telemetry Isolation & Grounding Mechanisms

### Alert-Anchored Correlation Windows
Querying Loki over a sliding `[now - N, now]` window mixes logs from previous incidents or post-alert recovery into the diagnosis. `LokiToolService.searchLogsBetween()` anchors every query to `[receivedAt - 2m, receivedAt]`, capturing pre-alert root-cause events cleanly.

### Category-Scoped Log Retrieval
Searching every alert with generic `ERROR` / `Exception` filters pulls stack traces from concurrent faults into unrelated latency or resource investigations. `AlertAnalysisService` scopes Loki query keywords by alert `category`:
- `latency` → `"sleeping"`, `"Latency fault"`
- `resource` → `"OutOfMemory"`, `"memory"`
- `error-rate` → `"ERROR"`, `"Exception"`, `"RuntimeException"`

### Scalar Error-Rate PromQL
Rather than querying unaggregated per-route 5xx rates (`rate(http_server_requests_seconds_count{status=~"5.."}[5m])`), `PrometheusToolService` queries the exact ratio:
```promql
sum(rate(http_server_requests_seconds_count{job='<service>',status=~'5..'}[5m]))
/ sum(rate(http_server_requests_seconds_count{job='<service>'}[5m]))
```
This returns a single scalar aligned with the `HighErrorRate` alert rule so the LLM never attempts manual arithmetic across multiple time series.

### Backend-Resolved Executable Citations (`[E{n}]`)
The LLM never generates PromQL queries or Grafana URLs. `PrometheusToolService` and `LokiToolService` record `QueryRecord` entries for each successful query, and `AlertAnalysisService` numbers them `[E1]..[En]` in the prompt. After inference, `buildEvidenceCitationsJson()` resolves `[E{n}]` references strictly from the backend registry:
- Valid index → `resolved: true` + real query + Grafana Explore deep link
- Fabricated/unknown index → `resolved: false` with no `query` or `url`

### Confidence Calibration & Deterministic Guardrail
- **Incident probability semantics**: Normal metrics (`up=1`, zero error rate) yield `0.3–0.5` confidence regardless of metric precision.
- **Pre-OOM heap guardrail**: Memory leaks breach the `0.85` G1 Old Gen heap threshold before throwing `OutOfMemoryError`. If the LLM cites a `[metric: ...heap... = <value>]` greater than `0.85` on a `HighMemoryUsage` alert yet returns `confidence < 0.7`, `applyHeapConfidenceGuardrail()` raises `confidence` to `0.7`.

---

## 3. Known Limitations & Future Roadmap

- **Webhook Idempotency**: Alertmanager re-deliveries and `resolved` notifications currently create new `Incident` rows; deduplicating by Alertmanager `fingerprint` and ignoring `status=resolved` is a planned improvement.
- **Per-Request Tool Record Scope**: `PrometheusToolService` and `LokiToolService` store recent `QueryRecord` values on singleton fields; returning query records directly from tool methods (or scoping via `ThreadLocal`) will make concurrent webhook analysis fully isolated.
- **Vector RAG & Multi-Step Agent Loop**: `RunbookRetrievalService` currently performs keyword-frequency scoring over local Markdown files; migrating to `pgvector` embeddings and Spring AI `@Tool` multi-round callbacks is planned as the runbook catalog grows.
