package io.sentinelops.agent.evidence;

/**
 * Executable evidence entry linking an {@code [E{n}]} index to the backend's
 * recorded query and a Grafana Explore deep link.
 * <p>
 * The LLM may only reference indexes; queries and URLs are resolved strictly
 * on the backend so ungrounded citations cannot be fabricated.
 */
public record Evidence(
        int index,
        String source,
        String query,
        String summary,
        String window,
        String url
) {
    public static Evidence of(int index, String source, String query, String summary,
                              String window, String url) {
        return new Evidence(index, source, query, summary, window, url);
    }
}
