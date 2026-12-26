package com.clouddeploy.controller;

import com.clouddeploy.service.ai.AIProvider;
import com.clouddeploy.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
@RequiredArgsConstructor
public class HealthController {

    private final StorageService storageService;
    private final AIProvider aiProvider;

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> healthCheck() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "UP");
        response.put("service", "Nexora AI API");
        response.put("mode", "local");
        response.put("storage", storageService.isConfigured() ? "LOCAL_DISK_READY" : "STORAGE_UNAVAILABLE");
        response.put("aiProvider", aiProvider.getProviderName());
        response.put("aiConfigured", aiProvider.isConfigured());
        response.put("uptimeSeconds", ManagementFactory.getRuntimeMXBean().getUptime() / 1000L);
        return ResponseEntity.ok(response);
    }
}
