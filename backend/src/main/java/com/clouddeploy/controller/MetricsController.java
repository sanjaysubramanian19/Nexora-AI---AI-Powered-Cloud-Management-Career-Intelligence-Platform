package com.clouddeploy.controller;

import com.clouddeploy.dto.LocalMetricsResponse;
import com.clouddeploy.service.LocalMetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/metrics")
@RequiredArgsConstructor
public class MetricsController {

    private final LocalMetricsService localMetricsService;

    @GetMapping
    public ResponseEntity<LocalMetricsResponse> getLocalMetrics(Authentication authentication) {
        return ResponseEntity.ok(localMetricsService.collectMetrics(authentication.getName()));
    }
}
