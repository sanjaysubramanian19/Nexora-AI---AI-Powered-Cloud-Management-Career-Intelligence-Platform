package com.clouddeploy.controller;

import com.clouddeploy.dto.FileAccessUrlResponse;
import com.clouddeploy.dto.FileResponse;
import com.clouddeploy.service.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class FileController {

    private final FileStorageService fileStorageService;

    @PostMapping(value = "/api/applications/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileResponse> uploadFile(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            Authentication authentication
    ) {
        return new ResponseEntity<>(
                fileStorageService.uploadFile(id, file, authentication.getName()),
                HttpStatus.CREATED
        );
    }

    @GetMapping("/api/applications/{id}/files")
    public ResponseEntity<List<FileResponse>> getFilesByApplication(
            @PathVariable Long id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                fileStorageService.getFilesByApplication(id, authentication.getName())
        );
    }

    @DeleteMapping("/api/files/{id}")
    public ResponseEntity<Void> deleteFile(
            @PathVariable Long id,
            Authentication authentication
    ) {
        fileStorageService.deleteFile(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/files/{id}/access-url")
    public ResponseEntity<FileAccessUrlResponse> getFileAccessUrl(
            @PathVariable Long id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                fileStorageService.generatePresignedAccessUrl(id, authentication.getName())
        );
    }

    @GetMapping("/api/files/{id}/download")
    public ResponseEntity<Resource> downloadFile(
            @PathVariable Long id,
            @RequestParam(value = "expires", required = false) Long expires,
            @RequestParam(value = "sig", required = false) String sig,
            Authentication authentication
    ) {
        String userEmail = authentication != null ? authentication.getName() : null;
        if ((expires == null || sig == null || sig.isBlank()) && userEmail == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        FileStorageService.DownloadedFile downloaded = fileStorageService.downloadFile(id, expires, sig, userEmail);
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(downloaded.contentType());
        } catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(downloaded.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(downloaded.resource());
    }
}
