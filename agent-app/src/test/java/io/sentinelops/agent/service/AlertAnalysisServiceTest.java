package io.sentinelops.agent.service;

import io.sentinelops.agent.config.AiModelRegistry;
import io.sentinelops.agent.evidence.QueryRecord;
import io.sentinelops.agent.model.Incident;
import io.sentinelops.agent.rag.RunbookRetrievalService;
import io.sentinelops.agent.repository.IncidentRepository;
import io.sentinelops.agent.tool.LokiToolService;
import io.sentinelops.agent.tool.PrometheusToolService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AlertAnalysisService} covering graceful degradation,
 * JSON parsing boundaries, context truncation, executable citation resolution,
 * and the heap confidence guardrail.
 */
@ExtendWith(MockitoExtension.class)
class AlertAnalysisServiceTest {

    @Mock
    private IncidentRepository repository;

    @Mock
    private PrometheusToolService prometheusTool;

    @Mock
    private LokiToolService lokiTool;

    @Mock
    private RunbookRetrievalService runbookRetrieval;

    @Mock
    private AiModelRegistry modelRegistry;

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    @Mock
    private ChatResponse chatResponse;

    @Mock
    private Generation generation;

    @Mock
    private AssistantMessage assistantMessage;

    private AlertAnalysisService alertAnalysisService;

    @BeforeEach
    void setUp() {
        when(modelRegistry.resolveName(any())).thenReturn("qwen/qwen3.8-27b");
        when(modelRegistry.clientFor(any())).thenReturn(chatClient);
        alertAnalysisService = new AlertAnalysisService(
                repository, prometheusTool, lokiTool, runbookRetrieval, modelRegistry);
    }

    private Incident buildIncident() {
        Incident incident = new Incident();
        incident.setAlertname("HighErrorRate");
        incident.setSeverity("critical");
        incident.setService("demo-app");
        incident.setCategory("error-rate");
        incident.setDescription("Error rate above 50% for 5 minutes");
        incident.setReceivedAt(LocalDateTime.now());
        incident.setStatus(Incident.AnalysisStatus.PENDING);
        return incident;
    }

    private void mockToolsReturn(String metrics, String logs, String runbooks) {
        when(prometheusTool.getServiceOverview(anyString())).thenReturn(metrics);
        when(lokiTool.searchLogsBetween(anyString(), anyString(), any(), any(), anyInt(), any()))
                .thenReturn(logs);
        when(runbookRetrieval.retrieve(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(runbooks);
    }

    private void mockChatClientChain(RuntimeException failure) {
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenThrow(failure);
    }

    private void mockChatClientSuccess(String llmJson) {
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callResponseSpec);
        when(callResponseSpec.chatResponse()).thenReturn(chatResponse);
        when(chatResponse.getResult()).thenReturn(generation);
        when(generation.getOutput()).thenReturn(assistantMessage);
        when(assistantMessage.getContent()).thenReturn(llmJson);
    }

    @Test
    void llmFailure_shouldMarkIncidentAsFailed_gracefulDegradation() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.NullPointerException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        mockChatClientChain(new RuntimeException("Simulated LLM outage: 429 insufficient_quota"));
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.FAILED);
        assertThat(result.getErrorMessage()).contains("Simulated LLM outage");
        assertThat(result.getRootCauseHypothesis()).isEqualTo("Analysis failed - manual review required");
        assertThat(result.getConfidence()).isEqualTo(0.0);
        assertThat(result.getRelatedMetrics()).isNotBlank();
        assertThat(result.getRelatedLogs()).isNotBlank();
        assertThat(result.getMatchedRunbooks()).isNotBlank();

        verify(prometheusTool).getServiceOverview("demo-app");
        verify(lokiTool, atLeast(1)).searchLogsBetween(eq("demo-app"), anyString(), any(), any(), anyInt(), any());
        verify(runbookRetrieval).retrieve("HighErrorRate", "demo-app", "error-rate", "Error rate above 50% for 5 minutes");
        verify(chatClient, times(1)).prompt();
        verify(repository, times(2)).save(any(Incident.class));
    }

    @Test
    void llmSuccess_shouldParseStructuredOutput_andCompleteIncident() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.RuntimeException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        mockChatClientSuccess("""
                {
                  "root_cause_hypothesis": "Orders API throwing RuntimeException due to DB connection pool exhaustion",
                  "analysis_detail": "Error rate spiked to 92% after connection pool max reached",
                  "suggested_actions": [
                    "Restart DB connection pool",
                    "Increase max pool size",
                    "Add retry with exponential backoff"
                  ],
                  "confidence": 0.85,
                  "evidence_strength": "strong"
                }
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
        assertThat(result.getRootCauseHypothesis())
                .isEqualTo("Orders API throwing RuntimeException due to DB connection pool exhaustion");
        assertThat(result.getConfidence()).isEqualTo(0.85);
        assertThat(result.getAnalysisDetail()).contains("92%");
        assertThat(result.getSuggestedActions())
                .contains("- Restart DB connection pool")
                .contains("- Increase max pool size");
        assertThat(result.getErrorMessage()).isNull();
        assertThat(result.getModelUsed()).isEqualTo("qwen/qwen3.8-27b");

        verify(prometheusTool).getServiceOverview("demo-app");
        verify(lokiTool, atLeast(1)).searchLogsBetween(eq("demo-app"), anyString(), any(), any(), anyInt(), any());
        verify(runbookRetrieval).retrieve("HighErrorRate", "demo-app", "error-rate", "Error rate above 50% for 5 minutes");
        verify(chatClient, times(1)).prompt();
        verify(callResponseSpec, times(1)).chatResponse();
        verify(repository, times(2)).save(any(Incident.class));
    }

    @Test
    void llmReturnsInvalidJson_shouldFallbackToRawOutput() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.RuntimeException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        mockChatClientSuccess("Sorry, I cannot analyze this alert right now.");
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
        assertThat(result.getRootCauseHypothesis())
                .isEqualTo("Failed to parse structured output - see analysis_detail");
        assertThat(result.getAnalysisDetail()).isEqualTo("Sorry, I cannot analyze this alert right now.");
        assertThat(result.getConfidence()).isEqualTo(0.3);
        assertThat(result.getRelatedMetrics()).isNotBlank();
        assertThat(result.getRelatedLogs()).isNotBlank();
    }

    @Test
    void llmReturnsJsonWrappedInMarkdown_shouldCleanAndParseSuccessfully() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.RuntimeException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        mockChatClientSuccess("""
                ```json
                {
                  "root_cause_hypothesis": "DB connection pool exhausted",
                  "analysis_detail": "Pool size too small for traffic spike",
                  "suggested_actions": ["Increase pool size", "Add autoscaling"],
                  "confidence": 0.9,
                  "evidence_strength": "strong"
                }
                ```
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
        assertThat(result.getRootCauseHypothesis()).isEqualTo("DB connection pool exhausted");
        assertThat(result.getConfidence()).isEqualTo(0.9);
        assertThat(result.getSuggestedActions())
                .contains("- Increase pool size")
                .contains("- Add autoscaling");
        assertThat(result.getErrorMessage()).isNull();
    }

    @Test
    void oversizedContext_shouldBeTruncated_withMarker() {
        String longLogs = "ERROR java.lang.RuntimeException at OrdersController\n".repeat(400);
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                longLogs,
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        mockChatClientSuccess("""
                {"root_cause_hypothesis": "DB pool exhausted", "analysis_detail": "x",
                 "suggested_actions": ["Fix"], "confidence": 0.7, "evidence_strength": "strong"}
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getRelatedLogs()).endsWith("[truncated]");
        assertThat(result.getRelatedLogs()).hasSize(2015);
        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
    }

    @Test
    void llmCitationByIndex_shouldResolveToExecutableEvidence() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.RuntimeException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        QueryRecord promRecord = new QueryRecord(
                "PROMETHEUS",
                "rate(http_server_requests_seconds_count{job='demo-app'}[5m])",
                "1 series", null, null);
        QueryRecord lokiRecord = new QueryRecord(
                "LOKI",
                "{service=\"demo-app\"} |= `ERROR` != `RuntimeException`",
                "3 matching log lines",
                Instant.now().minus(2, ChronoUnit.MINUTES), Instant.now());
        when(prometheusTool.getLastQueryRecords()).thenReturn(List.of(promRecord));
        when(lokiTool.getLastQueryRecord()).thenReturn(lokiRecord);

        mockChatClientSuccess("""
                {
                  "root_cause_hypothesis": "Error rate spiked [E1] while logs show DB timeouts [E2]",
                  "analysis_detail": "Metric [E1] confirms 5xx spike; logs [E2] show connection timeout",
                  "suggested_actions": ["Restart pool"],
                  "confidence": 0.85,
                  "evidence_strength": "strong"
                }
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getEvidenceCitations()).contains("\"index\":1");
        assertThat(result.getEvidenceCitations()).contains("\"index\":2");
        assertThat(result.getEvidenceCitations()).contains("rate(http_server_requests_seconds_count");
        assertThat(result.getEvidenceCitations()).contains("{service=\\\"demo-app\\\"} |= `ERROR`");
        assertThat(result.getEvidenceCitations()).contains("explore");
        assertThat(result.getEvidenceCitations()).contains("\"resolved\":true");
        assertThat(result.getEvidenceCitations()).contains("1 series");
        assertThat(result.getEvidenceCitations()).contains("3 matching log lines");
        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
    }

    @Test
    void llmFabricatedCitationIndex_shouldNotResolveToAnyQuery() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.RuntimeException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        when(prometheusTool.getLastQueryRecords()).thenReturn(List.of());
        when(lokiTool.getLastQueryRecord()).thenReturn(null);

        mockChatClientSuccess("""
                {
                  "root_cause_hypothesis": "Memory leak detected per [E99]",
                  "analysis_detail": "JVM heap grew according to [E99]",
                  "suggested_actions": ["Fix"],
                  "confidence": 0.9,
                  "evidence_strength": "strong"
                }
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getEvidenceCitations()).contains("\"index\":99");
        assertThat(result.getEvidenceCitations()).contains("\"resolved\":false");
        assertThat(result.getEvidenceCitations()).doesNotContain("\"query\"");
        assertThat(result.getEvidenceCitations()).doesNotContain("explore");
    }

    @Test
    void heapAboveThresholdButLowConfidence_guardrailRaisesToFloor() {
        Incident memory = buildIncident();
        memory.setAlertname("HighMemoryUsage");
        memory.setCategory("resource-memory");
        mockToolsReturn(
                "jvm_memory_used_bytes{area=\"heap\"} / jvm_memory_max_bytes{area=\"heap\"} 0.987",
                "(no OutOfMemory line yet)",
                "## High Memory Usage Runbook\n1. Take a heap dump"
        );
        mockChatClientSuccess("""
                {
                  "root_cause_hypothesis": "JVM heap exhaustion from a memory leak",
                  "analysis_detail": "Heap is [metric: jvm_memory_used_bytes{job='demo-app',area='heap'} / jvm_memory_max_bytes{job='demo-app',area='heap'} = 0.9868892513975805], above the alert threshold.",
                  "suggested_actions": ["Take a heap dump", "Roll back the latest deploy"],
                  "confidence": 0.4,
                  "evidence_strength": "strong"
                }
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(memory);

        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
        assertThat(result.getConfidence()).isEqualTo(0.7);
    }

    @Test
    void heapBelowThresholdLowConfidence_guardrailLeavesScoreUntouched() {
        Incident memory = buildIncident();
        memory.setAlertname("HighMemoryUsage");
        memory.setCategory("resource-memory");
        mockToolsReturn(
                "jvm_memory_used_bytes{area=\"heap\"} / jvm_memory_max_bytes{area=\"heap\"} 0.62",
                "(no fault-class logs)",
                "## High Memory Usage Runbook"
        );
        mockChatClientSuccess("""
                {
                  "root_cause_hypothesis": "Heap elevated but not yet conclusive",
                  "analysis_detail": "Heap is [metric: heap utilization = 0.62], below the alert threshold; evidence is weak.",
                  "suggested_actions": ["Keep watching"],
                  "confidence": 0.4,
                  "evidence_strength": "weak"
                }
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(memory);

        assertThat(result.getConfidence()).isEqualTo(0.4);
    }

    @Test
    void llmReturnsThinkingBlockAroundJson_shouldStripAndParseSuccessfully() {
        mockToolsReturn(
                "http_server_requests_seconds_count 12345",
                "ERROR java.lang.RuntimeException at OrdersController",
                "## High Error Rate Runbook\n1. Check DB connection pool"
        );
        mockChatClientSuccess("""
                <think>
                Checking error rate ratio and SQLTransientConnectionException logs.
                </think>
                ```json
                {
                  "root_cause_hypothesis": "DB connection pool exhausted",
                  "analysis_detail": "Pool exhausted under concurrent order traffic",
                  "suggested_actions": ["Increase pool size"],
                  "confidence": 0.85,
                  "evidence_strength": "strong"
                }
                ```
                """);
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));

        Incident result = alertAnalysisService.createAndAnalyze(buildIncident());

        assertThat(result.getStatus()).isEqualTo(Incident.AnalysisStatus.COMPLETED);
        assertThat(result.getRootCauseHypothesis()).isEqualTo("DB connection pool exhausted");
        assertThat(result.getConfidence()).isEqualTo(0.85);
    }
}
