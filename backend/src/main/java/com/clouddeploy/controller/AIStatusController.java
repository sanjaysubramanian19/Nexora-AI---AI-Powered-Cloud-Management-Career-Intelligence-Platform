package com.clouddeploy.controller;

import com.clouddeploy.service.ai.AIProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Exposes non-sensitive status metadata about the configured AI provider.
 * Never exposes API keys or secrets.
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AIStatusController {

    private final AIProvider aiProvider;

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getAIStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("configured", aiProvider.isConfigured());
        status.put("provider", aiProvider.getProviderName());
        status.put("model", aiProvider.getModelName());
        status.put("freeTierOnly", true);
        status.put("requiresInternet", "gemini".equalsIgnoreCase(aiProvider.getProviderName()));
        return ResponseEntity.ok(status);
    }
}
