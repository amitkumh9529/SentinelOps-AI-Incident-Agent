package io.sentinelops.agent.evidence;

import java.time.Instant;

/**
 * Immutable record of a PromQL or LogQL query executed by the telemetry tools.
 */
public record QueryRecord(
        String source,
        String query,
        String summary,
        Instant from,
        Instant to
) {
    public String window() {
        if (from == null || to == null) return "instant";
        return from + " ~ " + to;
    }
}
