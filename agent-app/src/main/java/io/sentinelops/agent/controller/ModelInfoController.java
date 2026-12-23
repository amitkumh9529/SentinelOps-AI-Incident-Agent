package io.sentinelops.agent.controller;

import io.sentinelops.agent.config.AiModelRegistry;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Model discovery endpoint exposing configured model aliases for webhook callers.
 */
@RestController
@RequestMapping("/api/models")
public class ModelInfoController {

    private final AiModelRegistry modelRegistry;

    public ModelInfoController(AiModelRegistry modelRegistry) {
        this.modelRegistry = modelRegistry;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> listModels() {
        return ResponseEntity.ok(Map.of(
                "default", modelRegistry.defaultName(),
                "models", modelRegistry.list()
        ));
    }
}
