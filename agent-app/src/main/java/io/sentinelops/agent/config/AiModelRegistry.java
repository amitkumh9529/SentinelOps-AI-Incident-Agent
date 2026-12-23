package io.sentinelops.agent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry mapping model aliases (supplied via webhook {@code model} or
 * {@code GET /api/models}) to pre-configured Spring AI {@link ChatClient} instances.
 * <p>
 * Unknown or missing aliases gracefully fall back to the default configured model.
 */
@Component
public class AiModelRegistry {

    private static final Logger log = LoggerFactory.getLogger(AiModelRegistry.class);

    private final Map<String, ChatClient> clients = new LinkedHashMap<>();
    private final String defaultName;

    public AiModelRegistry(
            ChatClient.Builder defaultChatClientBuilder,
            AiModelProperties props,
            @Value("${spring.ai.openai.chat.options.model:qwen/qwen3.8-27b}") String defaultModel) {
        this.defaultName = defaultModel;

        clients.put(defaultName, defaultChatClientBuilder.build());
        log.info("Model registry initialized with default model: {}", defaultName);

        if (props != null && props.models() != null) {
            for (AiModelProperties.Model alias : props.models()) {
                if (alias.name() == null || alias.name().isBlank() || alias.model() == null) {
                    log.warn("Model registry: skipping invalid alias entry {}", alias);
                    continue;
                }
                if (clients.containsKey(alias.name())) {
                    log.debug("Model registry: alias '{}' already registered, skipping", alias.name());
                    continue;
                }
                OpenAiChatOptions options = OpenAiChatOptions.builder()
                        .withModel(alias.model())
                        .withTemperature(0.1)
                        .withMaxTokens(800)
                        .build();
                clients.put(alias.name(), defaultChatClientBuilder.clone().defaultOptions(options).build());
                log.info("Model registry: registered alias '{}' -> {}", alias.name(), alias.model());
            }
        }
    }

    /**
     * Returns the {@link ChatClient} for the requested alias, falling back to
     * the default model when null, blank, or unrecognized.
     */
    public ChatClient clientFor(String alias) {
        return clients.get(resolveName(alias));
    }

    /**
     * Resolves a requested alias to a registered model name.
     */
    public String resolveName(String alias) {
        if (alias != null && clients.containsKey(alias)) {
            return alias;
        }
        return defaultName;
    }

    /**
     * Lists all registered model aliases in registration order (default first).
     */
    public List<String> list() {
        return List.copyOf(clients.keySet());
    }

    /**
     * Returns the default model alias.
     */
    public String defaultName() {
        return defaultName;
    }
}
