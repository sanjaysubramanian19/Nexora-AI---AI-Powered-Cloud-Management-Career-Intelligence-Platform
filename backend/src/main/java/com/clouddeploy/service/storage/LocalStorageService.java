package com.clouddeploy.service.storage;

import com.clouddeploy.exception.FileValidationException;
import com.clouddeploy.exception.ResourceNotFoundException;
import com.clouddeploy.exception.StorageConfigurationException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Persistent local filesystem implementation of {@link StorageService}.
 * Stores application artifacts and uploaded resumes inside a configured directory
 * with strict path traversal protection and HMAC-SHA256 signed download tokens.
 */
@Slf4j
@Service
public class LocalStorageService implements StorageService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    @Value("${storage.local.root-dir:./data/uploads}")
    private String rootDirConfig;

    @Value("${storage.local.token-expiration-minutes:15}")
    private int defaultExpirationMinutes;

    @Value("${storage.local.signing-secret:${jwt.secret:}}")
    private String signingSecret;

    private Path rootDir;

    @PostConstruct
    public void init() {
        initializeRootDirectory();
    }

    private synchronized void initializeRootDirectory() {
        if (rootDirConfig == null || rootDirConfig.trim().isEmpty()) {
            throw new StorageConfigurationException(
                    "Local file storage directory is not configured. Set STORAGE_LOCAL_DIR.");
        }
        try {
            this.rootDir = Paths.get(rootDirConfig).toAbsolutePath().normalize();
            Files.createDirectories(this.rootDir);
            log.info("Initialized local file storage directory at: {}", this.rootDir);
        } catch (IOException e) {
            log.error("Failed to create local file storage directory: {}", rootDirConfig, e);
            throw new StorageConfigurationException(
                    "Unable to initialize local file storage directory '" + rootDirConfig + "': " + e.getMessage());
        }
    }

    private Path getRootDir() {
        if (this.rootDir == null) {
            initializeRootDirectory();
        }
        return this.rootDir;
    }

    @Override
    public boolean isConfigured() {
        try {
            Path dir = getRootDir();
            return Files.exists(dir) && Files.isDirectory(dir) && Files.isWritable(dir);
        } catch (Exception e) {
            log.warn("Local storage health check failed: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public String uploadFile(String key, InputStream inputStream, long contentLength, String contentType) {
        if (inputStream == null) {
            throw new FileValidationException("File input stream cannot be null");
        }
        Path targetPath = resolveSafePath(key);
        try {
            Path parent = targetPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.copy(inputStream, targetPath, StandardCopyOption.REPLACE_EXISTING);
            log.info("Stored file locally: key={} ({} bytes)", key, contentLength);
            return key;
        } catch (IOException e) {
            log.error("Failed to store file locally for key {}: {}", key, e.getMessage(), e);
            throw new RuntimeException("Failed to save file to local storage: " + e.getMessage(), e);
        }
    }

    @Override
    public Resource loadFileAsResource(String key) {
        Path filePath = resolveSafePath(key);
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath) || !Files.isReadable(filePath)) {
            throw new ResourceNotFoundException("Stored file not found in local storage");
        }
        try {
            Resource resource = new UrlResource(filePath.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw new ResourceNotFoundException("Stored file is not readable from local storage");
            }
            return resource;
        } catch (MalformedURLException e) {
            throw new RuntimeException("Failed to build resource URI for stored file: " + e.getMessage(), e);
        }
    }

    @Override
    public void deleteFile(String key) {
        Path targetPath = resolveSafePath(key);
        try {
            boolean deleted = Files.deleteIfExists(targetPath);
            if (deleted) {
                log.info("Deleted file from local storage: key={}", key);
                cleanupEmptyParentDirectories(targetPath.getParent());
            } else {
                log.warn("Requested deletion for missing local file: key={}", key);
            }
        } catch (IOException e) {
            log.error("Failed to delete local file for key {}: {}", key, e.getMessage(), e);
            throw new RuntimeException("Failed to delete file from local storage: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean fileExists(String key) {
        try {
            Path targetPath = resolveSafePath(key);
            return Files.exists(targetPath) && Files.isRegularFile(targetPath);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public String generatePresignedUrl(String key, Duration expiration) {
        resolveSafePath(key);
        Duration effectiveDuration = expiration != null
                ? expiration
                : Duration.ofMinutes(defaultExpirationMinutes);
        long expiresEpoch = Instant.now().plus(effectiveDuration).getEpochSecond();
        String signature = signPayload(key + ":" + expiresEpoch);
        String encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8);
        return "/api/files/download?key=" + encodedKey + "&expires=" + expiresEpoch + "&sig=" + signature;
    }

    /**
     * Builds a signed, time-limited local download URL scoped to a specific file record ID.
     */
    public String generateFileDownloadUrl(Long fileId, String key, Duration expiration) {
        resolveSafePath(key);
        Duration effectiveDuration = expiration != null
                ? expiration
                : Duration.ofMinutes(defaultExpirationMinutes);
        long expiresEpoch = Instant.now().plus(effectiveDuration).getEpochSecond();
        String signature = signPayload(fileId + ":" + key + ":" + expiresEpoch);
        return "/api/files/" + fileId + "/download?expires=" + expiresEpoch + "&sig=" + signature;
    }

    /**
     * Validates a time-limited HMAC-SHA256 signature for a file download request.
     */
    public boolean verifyFileDownloadToken(Long fileId, String key, long expiresEpoch, String providedSignature) {
        if (providedSignature == null || providedSignature.isBlank()) {
            return false;
        }
        if (Instant.now().getEpochSecond() > expiresEpoch) {
            return false;
        }
        try {
            String expected = signPayload(fileId + ":" + key + ":" + expiresEpoch);
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    providedSignature.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            log.warn("Signature verification error for fileId {}: {}", fileId, e.getMessage());
            return false;
        }
    }

    /**
     * Resolves a relative storage key safely inside the configured root directory.
     * Prevents absolute paths, null bytes, and directory traversal attacks.
     */
    public Path resolveSafePath(String key) {
        if (key == null || key.trim().isEmpty()) {
            throw new FileValidationException("Storage key cannot be empty");
        }
        if (key.contains("\0") || key.contains("\\") || key.startsWith("/")) {
            throw new FileValidationException("Storage key contains invalid path characters");
        }
        Path root = getRootDir();
        Path resolved = root.resolve(key).normalize();
        if (!resolved.startsWith(root) || resolved.equals(root)) {
            throw new FileValidationException("Storage key resolves outside the allowed storage directory");
        }
        return resolved;
    }

    /**
     * Returns the configured storage root directory path.
     */
    public Path getStorageRootPath() {
        return getRootDir();
    }

    /**
     * Calculates total bytes currently stored under the root directory.
     */
    public long getUsedStorageBytes() {
        Path root = getRootDir();
        if (!Files.exists(root)) {
            return 0L;
        }
        try (var stream = Files.walk(root)) {
            return stream
                    .filter(Files::isRegularFile)
                    .mapToLong(path -> {
                        try {
                            return Files.size(path);
                        } catch (IOException e) {
                            return 0L;
                        }
                    })
                    .sum();
        } catch (IOException e) {
            log.warn("Unable to calculate local storage usage: {}", e.getMessage());
            return 0L;
        }
    }

    private void cleanupEmptyParentDirectories(Path parent) {
        Path root = getRootDir();
        Path current = parent;
        while (current != null && !current.equals(root) && current.startsWith(root)) {
            try (var entries = Files.list(current)) {
                if (entries.findAny().isPresent()) {
                    break;
                }
                Files.deleteIfExists(current);
                current = current.getParent();
            } catch (IOException e) {
                break;
            }
        }
    }

    private String signPayload(String payload) {
        if (signingSecret == null || signingSecret.isBlank()) {
            throw new StorageConfigurationException(
                    "Storage signing secret is not configured. Set JWT_SECRET or STORAGE_SIGNING_SECRET.");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec secretKey = new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(secretKey);
            byte[] rawHmac = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(rawHmac);
        } catch (Exception e) {
            throw new RuntimeException("Failed to sign local download token: " + e.getMessage(), e);
        }
    }
}
