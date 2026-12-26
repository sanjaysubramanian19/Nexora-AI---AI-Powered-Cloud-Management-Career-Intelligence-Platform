package com.clouddeploy.service.storage;

import com.clouddeploy.exception.FileValidationException;
import com.clouddeploy.exception.ResourceNotFoundException;
import com.clouddeploy.exception.StorageConfigurationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class LocalStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalStorageService storageService;

    @BeforeEach
    void setUp() {
        storageService = new LocalStorageService();
        ReflectionTestUtils.setField(storageService, "rootDirConfig", tempDir.toString());
        ReflectionTestUtils.setField(storageService, "defaultExpirationMinutes", 15);
        ReflectionTestUtils.setField(storageService, "signingSecret", "test-signing-secret-with-plenty-of-entropy-123456");
        storageService.init();
    }

    @Test
    @DisplayName("Upload, read, measure usage, and delete a local file")
    void uploadReadAndDeleteLifecycle() throws Exception {
        byte[] content = "hello local clouddeploy".getBytes(StandardCharsets.UTF_8);
        String key = "applications/42/files/uuid-readme.txt";

        String returnedKey = storageService.uploadFile(key, new ByteArrayInputStream(content), content.length, "text/plain");
        assertEquals(key, returnedKey);
        assertTrue(storageService.fileExists(key));
        assertEquals(content.length, storageService.getUsedStorageBytes());

        Resource resource = storageService.loadFileAsResource(key);
        assertTrue(resource.exists());
        assertEquals("hello local clouddeploy", new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        storageService.deleteFile(key);
        assertFalse(storageService.fileExists(key));
        assertEquals(0L, storageService.getUsedStorageBytes());
        // Empty parent dirs cleaned up safely without removing root
        assertTrue(Files.exists(tempDir));
        assertFalse(Files.exists(tempDir.resolve("applications/42/files")));
    }

    @Test
    @DisplayName("Deleting a missing file does not throw an exception")
    void deleteMissingFileIsIdempotent() {
        assertDoesNotThrow(() -> storageService.deleteFile("applications/99/files/does-not-exist.txt"));
    }

    @Test
    @DisplayName("Loading a missing file throws ResourceNotFoundException")
    void loadMissingFileThrowsNotFound() {
        assertThrows(ResourceNotFoundException.class,
                () -> storageService.loadFileAsResource("applications/99/files/missing.txt"));
    }

    @Test
    @DisplayName("Path traversal and unsafe keys are rejected")
    void rejectsTraversalAndUnsafeKeys() {
        assertThrows(FileValidationException.class, () -> storageService.resolveSafePath("../secret.txt"));
        assertThrows(FileValidationException.class, () -> storageService.resolveSafePath("applications/../../etc/passwd"));
        assertThrows(FileValidationException.class, () -> storageService.resolveSafePath("/etc/passwd"));
        assertThrows(FileValidationException.class, () -> storageService.resolveSafePath("foo\\bar.txt"));
        assertThrows(FileValidationException.class, () -> storageService.resolveSafePath("file\0.txt"));
        assertThrows(FileValidationException.class, () -> storageService.resolveSafePath("   "));
    }

    @Test
    @DisplayName("Signed download token validates genuine tokens and rejects tampered or expired tokens")
    void signedDownloadTokenValidation() {
        String key = "applications/1/files/report.pdf";
        String url = storageService.generateFileDownloadUrl(7L, key, Duration.ofMinutes(5));

        assertTrue(url.startsWith("/api/files/7/download?expires="));
        String query = url.substring(url.indexOf('?') + 1);
        long expires = 0L;
        String sig = null;
        for (String param : query.split("&")) {
            String[] kv = param.split("=", 2);
            if (kv[0].equals("expires")) expires = Long.parseLong(kv[1]);
            if (kv[0].equals("sig")) sig = kv[1];
        }

        assertNotNull(sig);
        assertTrue(storageService.verifyFileDownloadToken(7L, key, expires, sig));
        assertFalse(storageService.verifyFileDownloadToken(8L, key, expires, sig));
        assertFalse(storageService.verifyFileDownloadToken(7L, "applications/1/files/other.pdf", expires, sig));
        assertFalse(storageService.verifyFileDownloadToken(7L, key, expires, sig + "00"));
        assertFalse(storageService.verifyFileDownloadToken(7L, key, Instant.now().minusSeconds(5).getEpochSecond(), sig));
    }

    @Test
    @DisplayName("Blank storage root configuration fails cleanly")
    void blankRootDirectoryThrowsConfigurationException() {
        LocalStorageService unconfigured = new LocalStorageService();
        ReflectionTestUtils.setField(unconfigured, "rootDirConfig", "   ");
        assertThrows(StorageConfigurationException.class, unconfigured::init);
    }

    @Test
    @DisplayName("isConfigured returns true for writable temp directory")
    void isConfiguredReturnsTrue() {
        assertTrue(storageService.isConfigured());
    }
}
