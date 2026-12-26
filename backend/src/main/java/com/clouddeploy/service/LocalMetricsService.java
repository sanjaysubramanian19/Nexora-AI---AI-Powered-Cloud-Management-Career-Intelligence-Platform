package com.clouddeploy.service;

import com.clouddeploy.dto.LocalMetricsResponse;
import com.clouddeploy.entity.Role;
import com.clouddeploy.entity.User;
import com.clouddeploy.repository.ApplicationRepository;
import com.clouddeploy.repository.DeploymentRepository;
import com.clouddeploy.repository.ResumeRepository;
import com.clouddeploy.repository.UserRepository;
import com.clouddeploy.service.ai.AIProvider;
import com.clouddeploy.service.storage.LocalStorageService;
import com.clouddeploy.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.sql.Connection;
import java.time.Instant;

/**
 * Provides local JVM, disk, storage, database, and application metrics
 * as a zero-cost replacement for AWS CloudWatch.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocalMetricsService {

    private final DataSource dataSource;
    private final StorageService storageService;
    private final AIProvider aiProvider;
    private final UserRepository userRepository;
    private final ApplicationRepository applicationRepository;
    private final DeploymentRepository deploymentRepository;
    private final ResumeRepository resumeRepository;

    public LocalMetricsResponse collectMetrics(String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new UsernameNotFoundException("User not found with email: " + userEmail));

        Runtime runtime = Runtime.getRuntime();
        long maxMemory = runtime.maxMemory();
        long totalMemory = runtime.totalMemory();
        long usedMemory = totalMemory - runtime.freeMemory();
        double memoryPercent = maxMemory > 0 ? round1((usedMemory * 100.0) / maxMemory) : 0.0;

        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        double rawLoad = osBean.getSystemLoadAverage();
        Double systemLoad = rawLoad >= 0 ? round2(rawLoad) : null;

        long uptimeSeconds = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;

        File diskRoot = (storageService instanceof LocalStorageService localStorage)
                ? localStorage.getStorageRootPath().toFile()
                : new File(".");
        long diskTotal = diskRoot.getTotalSpace();
        long diskUsable = diskRoot.getUsableSpace();
        long diskUsed = Math.max(0L, diskTotal - diskUsable);
        double diskPercent = diskTotal > 0 ? round1((diskUsed * 100.0) / diskTotal) : 0.0;

        long storageUsedBytes = (storageService instanceof LocalStorageService localStorage)
                ? localStorage.getUsedStorageBytes()
                : 0L;

        long appCount;
        long depCount;
        long resumeCount;
        if (user.getRole() == Role.ADMIN) {
            appCount = applicationRepository.count();
            depCount = deploymentRepository.count();
            resumeCount = resumeRepository.count();
        } else {
            appCount = applicationRepository.countByOwner(user);
            depCount = deploymentRepository.countByApplicationOwner(user);
            resumeCount = resumeRepository.findByUserOrderByCreatedAtDesc(user).size();
        }

        return LocalMetricsResponse.builder()
                .source("LOCAL_JVM_AND_APP")
                .timestamp(Instant.now().toString())
                .uptimeSeconds(uptimeSeconds)
                .databaseStatus(checkDatabaseStatus())
                .memory(LocalMetricsResponse.MemoryMetrics.builder()
                        .usedBytes(usedMemory)
                        .totalBytes(totalMemory)
                        .maxBytes(maxMemory)
                        .usedPercent(memoryPercent)
                        .build())
                .disk(LocalMetricsResponse.DiskMetrics.builder()
                        .totalBytes(diskTotal)
                        .usableBytes(diskUsable)
                        .usedBytes(diskUsed)
                        .usedPercent(diskPercent)
                        .build())
                .runtime(LocalMetricsResponse.RuntimeMetrics.builder()
                        .availableProcessors(osBean.getAvailableProcessors())
                        .systemLoadAverage(systemLoad)
                        .activeThreads(Thread.activeCount())
                        .javaVersion(System.getProperty("java.version"))
                        .build())
                .storage(LocalMetricsResponse.StorageMetrics.builder()
                        .backend("LOCAL_DISK")
                        .configured(storageService.isConfigured())
                        .usedBytes(storageUsedBytes)
                        .build())
                .ai(LocalMetricsResponse.AIMetrics.builder()
                        .provider(aiProvider.getProviderName())
                        .model(aiProvider.getModelName())
                        .configured(aiProvider.isConfigured())
                        .freeTierOnly(true)
                        .requiresInternet("gemini".equalsIgnoreCase(aiProvider.getProviderName()))
                        .build())
                .counts(LocalMetricsResponse.AppCounts.builder()
                        .applications(appCount)
                        .deployments(depCount)
                        .resumes(resumeCount)
                        .build())
                .build();
    }

    private String checkDatabaseStatus() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(2) ? "UP" : "DOWN";
        } catch (Exception e) {
            log.warn("Database connectivity check failed: {}", e.getMessage());
            return "DOWN";
        }
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
