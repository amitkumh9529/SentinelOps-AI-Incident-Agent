package io.sentinelops.agent.tool;

import io.sentinelops.agent.evidence.QueryRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Prometheus PromQL client used to collect service health, throughput,
 * error ratio, latency, and heap utilization metrics.
 */
@Service
public class PrometheusToolService {

    private static final Logger log = LoggerFactory.getLogger(PrometheusToolService.class);

    @Value("${app.prometheus.url:http://localhost:9090}")
    private String prometheusUrl;

    private final RestTemplate restTemplate = new RestTemplate();

    private volatile List<QueryRecord> lastQueryRecords = new ArrayList<>();

    public List<QueryRecord> getLastQueryRecords() {
        return lastQueryRecords;
    }

    /**
     * Executes an instant PromQL query using URI template binding to preserve
     * special characters such as {@code %}.
     */
    public String query(String query) {
        try {
            String url = prometheusUrl + "/api/v1/query?query={query}";
            @SuppressWarnings("unchecked")
            Map<String, Object> response = restTemplate.getForObject(url, Map.class, query);

            if (response == null || !"success".equals(response.get("status"))) {
                return "Prometheus query failed: " + response;
            }

            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) response.get("data");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> results = (List<Map<String, Object>>) data.get("result");

            if (results.isEmpty()) {
                return "No data returned for query: " + query;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("Prometheus query: ").append(query).append("\n");
            sb.append("Results (").append(results.size()).append("):\n");

            for (Map<String, Object> result : results) {
                @SuppressWarnings("unchecked")
                Map<String, String> metric = (Map<String, String>) result.get("metric");
                @SuppressWarnings("unchecked")
                List<Object> value = (List<Object>) result.get("value");

                sb.append("  metric: ").append(metric).append("\n");
                if (value != null && value.size() >= 2) {
                    sb.append("  value: ").append(value.get(1)).append("\n");
                }
                sb.append("\n");
            }

            log.debug("Prometheus query '{}' returned {} series", query, results.size());
            List<QueryRecord> records = new ArrayList<>(lastQueryRecords);
            records.add(new QueryRecord("PROMETHEUS", query, results.size() + " series", null, null));
            lastQueryRecords = records;
            return sb.toString();

        } catch (Exception e) {
            log.error("Prometheus query failed: {}", e.getMessage());
            return "Prometheus query error: " + e.getMessage();
        }
    }

    /**
     * Collects core golden-signal metrics for the target service.
     */
    public String getServiceOverview(String service) {
        lastQueryRecords = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        sb.append("=== Service Overview: ").append(service).append(" ===\n\n");

        sb.append("[Up/Down]\n").append(query("up{job='" + service + "'}")).append("\n");

        sb.append("[Request Rate]\n").append(query("rate(http_server_requests_seconds_count{job='" + service + "'}[5m])")).append("\n");

        // Exact 5xx/total ratio matching the HighErrorRate alert rule as a single scalar
        sb.append("[Error Rate]\n").append(query(
                "sum(rate(http_server_requests_seconds_count{job='" + service + "',status=~'5..'}[5m])) "
                        + "/ sum(rate(http_server_requests_seconds_count{job='" + service + "'}[5m]))")).append("\n");

        sb.append("[p99 Latency]\n").append(query("histogram_quantile(0.99, rate(http_server_requests_seconds_bucket{job='" + service + "'}[5m]))")).append("\n");

        sb.append("[JVM Heap Usage]\n").append(query("jvm_memory_used_bytes{job='" + service + "',area='heap'} / jvm_memory_max_bytes{job='" + service + "',area='heap'}")).append("\n");

        return sb.toString();
    }
}
