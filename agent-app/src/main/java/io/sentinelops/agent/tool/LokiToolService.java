package io.sentinelops.agent.tool;

import io.sentinelops.agent.evidence.QueryRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Loki LogQL query client for retrieving service logs over sliding or
 * alert-anchored correlation windows.
 */
@Service
public class LokiToolService {

    private static final Logger log = LoggerFactory.getLogger(LokiToolService.class);

    @Value("${app.loki.url:http://localhost:3100}")
    private String lokiUrl;

    private final RestTemplate restTemplate = new RestTemplate();

    private volatile QueryRecord lastQueryRecord;

    public QueryRecord getLastQueryRecord() {
        return lastQueryRecord;
    }

    public String searchLogs(String service, String keyword, int minutes, int limit) {
        Instant to = Instant.now();
        Instant from = to.minus(minutes, ChronoUnit.MINUTES);
        return executeQuery(service, keyword, from, to, limit, null,
                "last " + minutes + "min",
                "No logs found for service='" + service + "', keyword='" + keyword + "' in last " + minutes + " minutes.");
    }

    /**
     * Queries logs within a correlation window anchored to the alert timestamp,
     * optionally excluding lines matching {@code excludeKeyword} at the LogQL layer.
     */
    public String searchLogsBetween(String service, String keyword, Instant from, Instant to, int limit, String excludeKeyword) {
        return executeQuery(service, keyword, from, to, limit, excludeKeyword,
                "correlation window: " + from + " ~ " + to,
                "No logs found for service='" + service + "', keyword='" + keyword + "' in correlation window.");
    }

    public String getRecentErrors(String service, int minutes) {
        return searchLogs(service, "ERROR", minutes, 20);
    }

    public String getRecentExceptions(String service, int minutes) {
        return searchLogs(service, "Exception", minutes, 15);
    }

    private String executeQuery(String service, String keyword, Instant from, Instant to,
                                int limit, String excludeKeyword, String windowLabel, String emptyMessage) {
        try {
            StringBuilder logql = new StringBuilder();
            logql.append("{service=\"").append(service).append("\"} |= `").append(keyword).append("`");
            if (excludeKeyword != null && !excludeKeyword.isBlank()) {
                logql.append(" != `").append(excludeKeyword).append("`");
            }

            String start = from.getEpochSecond() + "000000000";
            String end = to.getEpochSecond() + "000000000";

            String url = lokiUrl + "/loki/api/v1/query_range"
                    + "?query={query}"
                    + "&start={start}"
                    + "&end={end}"
                    + "&limit={limit}";

            @SuppressWarnings("unchecked")
            Map<String, Object> response = restTemplate.getForObject(url, Map.class, logql.toString(), start, end, limit);

            if (response == null || !"success".equals(response.get("status"))) {
                return "Loki query failed: " + response;
            }

            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) response.get("data");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> streams = (List<Map<String, Object>>) data.get("result");

            if (streams == null || streams.isEmpty()) {
                return emptyMessage;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("=== Logs for service=").append(service)
                    .append(", keyword=").append(keyword)
                    .append(" (").append(windowLabel).append(") ===\n\n");

            int count = 0;
            for (Map<String, Object> stream : streams) {
                @SuppressWarnings("unchecked")
                List<List<String>> values = (List<List<String>>) stream.get("values");
                if (values != null) {
                    for (List<String> entry : values) {
                        if (count >= limit) break;
                        sb.append(formatTimestamp(entry.get(0))).append(" ").append(entry.get(1)).append("\n");
                        count++;
                    }
                }
            }

            sb.append("\n(Total: ").append(count).append(" log lines)\n");
            log.debug("Loki query for '{}' in '{}' returned {} lines", keyword, service, count);
            this.lastQueryRecord = new QueryRecord(
                    "LOKI", logql.toString(), count + " matching log lines", from, to);
            return sb.toString();

        } catch (Exception e) {
            log.error("Loki search failed: {}", e.getMessage());
            return "Loki search error: " + e.getMessage();
        }
    }

    private String formatTimestamp(String nanoTimestamp) {
        try {
            long epochSecond = Long.parseLong(nanoTimestamp) / 1_000_000_000;
            return Instant.ofEpochSecond(epochSecond).toString();
        } catch (Exception e) {
            return nanoTimestamp;
        }
    }
}
