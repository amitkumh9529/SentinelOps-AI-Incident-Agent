package io.sentinelops.agent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import io.sentinelops.agent.model.Incident;
import io.sentinelops.agent.service.AlertAnalysisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Alert webhook controller.
 * <p>
 * Receives alert payloads from Prometheus Alertmanager and triggers
 * root-cause analysis via {@link AlertAnalysisService}.
 */
@RestController
@RequestMapping("/api/alert")
public class AlertWebhookController {

    private static final Logger log = LoggerFactory.getLogger(AlertWebhookController.class);
    private final AlertAnalysisService analysisService;

    public AlertWebhookController(AlertAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    /**
     * Receives an Alertmanager webhook payload.
     * POST /api/alert/webhook
     */
    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> receiveAlert(@RequestBody JsonNode payload) {
        log.info("Received alert webhook: status={}, alertsCount={}",
                payload.path("status").asText(),
                payload.path("alerts").size());

        List<Map<String, Object>> results = new ArrayList<>();
        String requestedModel = payload.path("model").asText(null);

        for (JsonNode alert : payload.path("alerts")) {
            try {
                Incident incident = parseAlert(alert, requestedModel);
                Incident saved = analysisService.createAndAnalyze(incident);
                Map<String, Object> result = new HashMap<>();
                result.put("id", saved.getId());
                result.put("alertname", saved.getAlertname());
                result.put("status", saved.getStatus());
                result.put("confidence", saved.getConfidence());
                result.put("rootCause", saved.getRootCauseHypothesis());
                results.add(result);
            } catch (Exception e) {
                log.error("Failed to process alert: {}", e.getMessage(), e);
                Map<String, Object> error = new HashMap<>();
                error.put("error", e.getMessage());
                results.add(error);
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("processed", results.size());
        response.put("results", results);
        return ResponseEntity.ok(response);
    }

    private Incident parseAlert(JsonNode alert, String model) {
        Incident incident = new Incident();
        incident.setModel(model);

        JsonNode labels = alert.path("labels");
        incident.setAlertname(labels.path("alertname").asText("unknown"));
        incident.setSeverity(labels.path("severity").asText("warning"));
        incident.setService(labels.path("service").asText("unknown"));
        incident.setCategory(labels.path("category").asText("unknown"));

        JsonNode annotations = alert.path("annotations");
        incident.setDescription(
                annotations.path("summary").asText("") + " | " +
                annotations.path("description").asText("")
        );

        incident.setLabelsJson(labels.toString());
        incident.setReceivedAt(LocalDateTime.now());
        incident.setStatus(Incident.AnalysisStatus.PENDING);

        log.info("Parsed alert: name={}, severity={}, service={}, category={}",
                incident.getAlertname(), incident.getSeverity(),
                incident.getService(), incident.getCategory());

        return incident;
    }

    /**
     * Triggers a manual synthetic alert without going through Alertmanager.
     * POST /api/alert/test
     */
    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> triggerTestAlert(
            @RequestParam(defaultValue = "HighErrorRate") String alertname,
            @RequestParam(defaultValue = "critical") String severity,
            @RequestParam(defaultValue = "demo-app") String service) {

        Incident incident = new Incident();
        incident.setAlertname(alertname);
        incident.setSeverity(severity);
        incident.setService(service);
        incident.setCategory("test");
        incident.setDescription("Manual test alert triggered for " + service);
        incident.setReceivedAt(LocalDateTime.now());
        incident.setStatus(Incident.AnalysisStatus.PENDING);

        Incident saved = analysisService.createAndAnalyze(incident);

        Map<String, Object> response = new HashMap<>();
        response.put("id", saved.getId());
        response.put("status", saved.getStatus());
        response.put("rootCause", saved.getRootCauseHypothesis());
        response.put("confidence", saved.getConfidence());
        return ResponseEntity.ok(response);
    }
}
