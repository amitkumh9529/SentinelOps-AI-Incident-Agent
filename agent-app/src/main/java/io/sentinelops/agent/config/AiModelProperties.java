package io.sentinelops.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Binds the {@code app.ai.*} configuration block so operators can declare
 * selectable model aliases without modifying code.
 */
@ConfigurationProperties(prefix = "app.ai")
public record AiModelProperties(List<Model> models) {

    /**
     * One selectable model alias.
     *
     * @param name  the alias exposed to callers (webhook {@code model} field)
     * @param model the concrete provider model identifier (e.g. {@code qwen/qwen3.8-27b})
     */
    public record Model(String name, String model) {
    }
}
