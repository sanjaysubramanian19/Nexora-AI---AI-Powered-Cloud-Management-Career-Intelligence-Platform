package com.clouddeploy.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class LocalMetricsResponse {
    private String source;
    private String timestamp;
    private long uptimeSeconds;
    private String databaseStatus;
    private MemoryMetrics memory;
    private DiskMetrics disk;
    private RuntimeMetrics runtime;
    private StorageMetrics storage;
    private AIMetrics ai;
    private AppCounts counts;

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class MemoryMetrics {
        private long usedBytes;
        private long totalBytes;
        private long maxBytes;
        private double usedPercent;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class DiskMetrics {
        private long totalBytes;
        private long usableBytes;
        private long usedBytes;
        private double usedPercent;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class RuntimeMetrics {
        private int availableProcessors;
        private Double systemLoadAverage;
        private int activeThreads;
        private String javaVersion;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class StorageMetrics {
        private String backend;
        private boolean configured;
        private long usedBytes;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class AIMetrics {
        private String provider;
        private String model;
        private boolean configured;
        private boolean freeTierOnly;
        private boolean requiresInternet;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class AppCounts {
        private long applications;
        private long deployments;
        private long resumes;
    }
}
