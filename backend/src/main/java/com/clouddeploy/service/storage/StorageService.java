package com.clouddeploy.service.storage;

import org.springframework.core.io.Resource;

import java.io.InputStream;
import java.time.Duration;

public interface StorageService {

    String uploadFile(String key, InputStream inputStream, long contentLength, String contentType);

    Resource loadFileAsResource(String key);

    void deleteFile(String key);

    String generatePresignedUrl(String key, Duration expiration);

    boolean fileExists(String key);

    boolean isConfigured();
}
