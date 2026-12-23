package io.sentinelops.agent.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * Persisted alert incident containing raw alert metadata, collected telemetry
 * snapshots, structured LLM diagnosis, and resolved executable citations.
 */
@Entity
@Table(name = "incidents")
public class Incident {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String alertname;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String severity;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String service;

    @Column(columnDefinition = "TEXT")
    private String category;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String labelsJson;

    @Column(nullable = false)
    private LocalDateTime receivedAt;

    private LocalDateTime analyzedAt;

    private LocalDateTime resolvedAt;

    @Column(columnDefinition = "TEXT")
    private String rootCauseHypothesis;

    @Column(columnDefinition = "TEXT")
    private String analysisDetail;

    @Column(columnDefinition = "TEXT")
    private String suggestedActions;

    private Double confidence;

    @Column(columnDefinition = "TEXT")
    private String relatedMetrics;

    @Column(columnDefinition = "TEXT")
    private String relatedLogs;

    @Column(columnDefinition = "TEXT")
    private String matchedRunbooks;

    @Column(columnDefinition = "TEXT")
    private String contextSnapshot;

    @Column(columnDefinition = "TEXT")
    private String competingSignals;

    @Column(columnDefinition = "TEXT")
    private String evidenceAlignment;

    @Column(columnDefinition = "TEXT")
    private String evidenceCitations;

    @Enumerated(EnumType.STRING)
    private AnalysisStatus status;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    private String model;
    private String modelUsed;
    private Integer promptTokens;
    private Integer completionTokens;
    private Long analysisDurationMs;

    public enum AnalysisStatus {
        PENDING, ANALYZING, COMPLETED, FAILED
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getAlertname() { return alertname; }
    public void setAlertname(String alertname) { this.alertname = alertname; }

    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    public String getService() { return service; }
    public void setService(String service) { this.service = service; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getLabelsJson() { return labelsJson; }
    public void setLabelsJson(String labelsJson) { this.labelsJson = labelsJson; }

    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }

    public LocalDateTime getAnalyzedAt() { return analyzedAt; }
    public void setAnalyzedAt(LocalDateTime analyzedAt) { this.analyzedAt = analyzedAt; }

    public LocalDateTime getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(LocalDateTime resolvedAt) { this.resolvedAt = resolvedAt; }

    public String getRootCauseHypothesis() { return rootCauseHypothesis; }
    public void setRootCauseHypothesis(String rootCauseHypothesis) { this.rootCauseHypothesis = rootCauseHypothesis; }

    public String getAnalysisDetail() { return analysisDetail; }
    public void setAnalysisDetail(String analysisDetail) { this.analysisDetail = analysisDetail; }

    public String getSuggestedActions() { return suggestedActions; }
    public void setSuggestedActions(String suggestedActions) { this.suggestedActions = suggestedActions; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public String getRelatedMetrics() { return relatedMetrics; }
    public void setRelatedMetrics(String relatedMetrics) { this.relatedMetrics = relatedMetrics; }

    public String getRelatedLogs() { return relatedLogs; }
    public void setRelatedLogs(String relatedLogs) { this.relatedLogs = relatedLogs; }

    public String getMatchedRunbooks() { return matchedRunbooks; }
    public void setMatchedRunbooks(String matchedRunbooks) { this.matchedRunbooks = matchedRunbooks; }

    public String getContextSnapshot() { return contextSnapshot; }
    public void setContextSnapshot(String contextSnapshot) { this.contextSnapshot = contextSnapshot; }

    public String getCompetingSignals() { return competingSignals; }
    public void setCompetingSignals(String competingSignals) { this.competingSignals = competingSignals; }

    public String getEvidenceAlignment() { return evidenceAlignment; }
    public void setEvidenceAlignment(String evidenceAlignment) { this.evidenceAlignment = evidenceAlignment; }

    public String getEvidenceCitations() { return evidenceCitations; }
    public void setEvidenceCitations(String evidenceCitations) { this.evidenceCitations = evidenceCitations; }

    public AnalysisStatus getStatus() { return status; }
    public void setStatus(AnalysisStatus status) { this.status = status; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public String getModelUsed() { return modelUsed; }
    public void setModelUsed(String modelUsed) { this.modelUsed = modelUsed; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public Integer getPromptTokens() { return promptTokens; }
    public void setPromptTokens(Integer promptTokens) { this.promptTokens = promptTokens; }

    public Integer getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(Integer completionTokens) { this.completionTokens = completionTokens; }

    public Long getAnalysisDurationMs() { return analysisDurationMs; }
    public void setAnalysisDurationMs(Long analysisDurationMs) { this.analysisDurationMs = analysisDurationMs; }
}
