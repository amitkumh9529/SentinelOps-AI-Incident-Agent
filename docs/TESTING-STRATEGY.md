# SentinelOps Testing Strategy

> Unit testing architecture for `io.sentinelops.agent.service.AlertAnalysisService` ([AlertAnalysisServiceTest.java](../agent-app/src/test/java/io/sentinelops/agent/service/AlertAnalysisServiceTest.java)).

---

## 1. Testing Philosophy for LLM-Backed Services

| Concern | Traditional Backend | LLM Orchestration Service |
|---|---|---|
| **Determinism** | Deterministic inputs and outputs | LLM responses vary across runs — mock `ChatClient` to test pipeline logic deterministically |
| **External Boundaries** | DB and downstream HTTP APIs | LLM, Prometheus, Loki, Runbook filesystem, and JPA are all mocked for fast (`<2s`), isolated runs |
| **Failure Modes** | Exceptions (timeouts, 5xx) | Both exceptions (e.g., HTTP 429) and malformed/non-JSON completions |
| **State Transitions** | Binary success/fail | `PENDING -> ANALYZING -> COMPLETED / FAILED` with preserved telemetry on failure |

---

## 2. Unit Test Matrix (`AlertAnalysisServiceTest`)

| # | Test Case | Simulated Condition | Key Assertions |
|---|---|---|---|
| 1 | `llmFailure_shouldMarkIncidentAsFailed_gracefulDegradation` | `ChatClient.call()` throws `RuntimeException` | Status `FAILED`, `errorMessage` captured, `confidence == 0.0`, collected metrics/logs/runbooks preserved |
| 2 | `llmSuccess_shouldParseStructuredOutput_andCompleteIncident` | Valid structured JSON response | Status `COMPLETED`, `rootCauseHypothesis`, `confidence == 0.85`, formatted `suggestedActions`, `modelUsed` recorded |
| 3 | `llmReturnsInvalidJson_shouldFallbackToRawOutput` | Plain-text non-JSON response | Status `COMPLETED`, fallback hypothesis, raw output saved in `analysisDetail`, `confidence == 0.3` |
| 4 | `llmReturnsJsonWrappedInMarkdown_shouldCleanAndParseSuccessfully` | JSON wrapped in ` ```json ... ``` ` | Fences stripped, fields parsed accurately, status `COMPLETED` |
| 5 | `llmReturnsThinkingBlockAroundJson_shouldStripAndParseSuccessfully` | JSON preceded by `<think>...</think>` reasoning block | Reasoning tags stripped cleanly before JSON parsing, status `COMPLETED` |
| 6 | `oversizedContext_shouldBeTruncated_withMarker` | 400 log lines exceeding 2000 chars | `relatedLogs` truncated to `2015` chars ending with `[truncated]` |
| 7 | `llmCitationByIndex_shouldResolveToExecutableEvidence` | LLM references `[E1]` and `[E2]` | `evidenceCitations` resolves backend PromQL/LogQL queries, summaries, Grafana Explore URLs, `resolved: true` |
| 8 | `llmFabricatedCitationIndex_shouldNotResolveToAnyQuery` | LLM references nonexistent `[E99]` | Citation records `resolved: false` with no `query` or `url` fields |
| 9 | `heapAboveThresholdButLowConfidence_guardrailRaisesToFloor` | `HighMemoryUsage` cites heap `0.987`, returns confidence `0.4` | Deterministic guardrail raises `confidence` to `0.7` |
| 10 | `heapBelowThresholdLowConfidence_guardrailLeavesScoreUntouched` | `HighMemoryUsage` cites heap `0.62`, returns confidence `0.4` | Guardrail does not modify score (`0.4` preserved) |

---

## 3. Mockito Patterns Used

1. **Manual Construction in `@BeforeEach`**: `AiModelRegistry` resolves the `ChatClient` during `AlertAnalysisService` execution; stubbing `modelRegistry` before constructing `AlertAnalysisService` avoids premature injection ordering issues.
2. **Fluent Chain Stubbing**: Stubs Spring AI's `chatClient.prompt().system(...).user(...).call().chatResponse()` chain cleanly via mock specs.
3. **Contract-Preserving Repository Stub**: `when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0))` mirrors JPA `save()` returning the persisted entity.
4. **Argument Verification**: Uses broad matchers (`anyString()`, `anyInt()`) in `when(...)` and exact service/alert arguments in `verify(...)` to lock call ordering and parameter wiring.

---

## 4. Next Testing Layers

- **HTTP Client Layer**: `MockRestServiceServer` tests for `PrometheusToolService` and `LokiToolService` URL template encoding and error responses.
- **RAG Retrieval**: Temporary filesystem tests for `RunbookRetrievalService` keyword scoring and truncation.
- **Persistence & Webhook Integration**: `@SpringBootTest` + Testcontainers PostgreSQL for end-to-end webhook ingestion and querying.
