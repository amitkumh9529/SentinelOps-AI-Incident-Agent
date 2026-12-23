package io.sentinelops.agent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * SentinelOps Incident Diagnosis Agent entry point.
 * <p>
 * Workflow:
 * <ol>
 *   <li>Alertmanager delivers alerts via webhook</li>
 *   <li>Alert context (severity, service, category, description) is extracted</li>
 *   <li>Telemetry &amp; knowledge collectors fetch Prometheus metrics, Loki logs, and matching runbooks</li>
 *   <li>An LLM synthesizes a structured root-cause diagnosis with indexed evidence citations</li>
 *   <li>The incident, context snapshot, and resolved deep-links are persisted to PostgreSQL</li>
 * </ol>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SentinelOpsApplication {

    public static void main(String[] args) {
        SpringApplication.run(SentinelOpsApplication.class, args);
    }
}
