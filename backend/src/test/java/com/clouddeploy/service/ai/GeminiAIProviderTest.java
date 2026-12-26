package com.clouddeploy.service.ai;

import com.clouddeploy.exception.AIConfigurationException;
import com.clouddeploy.exception.AIQuotaExceededException;
import com.clouddeploy.exception.AIServiceException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class GeminiAIProviderTest {

    private HttpServer server;
    private String baseUrl;
    private final AtomicInteger responseStatus = new AtomicInteger(200);
    private final AtomicReference<String> responseBody = new AtomicReference<>("{}");
    private final AtomicInteger responseDelayMs = new AtomicInteger(0);
    private final AtomicReference<String> capturedPath = new AtomicReference<>();
    private final AtomicReference<String> capturedQuery = new AtomicReference<>();
    private final AtomicReference<String> capturedApiKeyHeader = new AtomicReference<>();
    private final AtomicReference<String> capturedRequestBody = new AtomicReference<>();

    private HttpClient httpClient;

    @BeforeEach
    void startMockGeminiServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            capturedPath.set(exchange.getRequestURI().getPath());
            capturedQuery.set(exchange.getRequestURI().getQuery());
            capturedApiKeyHeader.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            capturedRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            int delay = responseDelayMs.get();
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            byte[] bytes = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus.get(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
        httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private GeminiAIProvider provider(String apiKey, String model, int timeoutSeconds) {
        return new GeminiAIProvider(httpClient, apiKey, model, baseUrl, timeoutSeconds);
    }

    @Test
    @DisplayName("Valid response returns structured JSON text, uses header auth, and skips thought parts")
    void generateCompletionSuccess() {
        responseStatus.set(200);
        responseBody.set("""
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "thought": true, "text": "internal reasoning" },
                          { "text": "{\\"summary\\":\\"Great Java engineer\\"}" }
                        ]
                      },
                      "finishReason": "STOP"
                    }
                  ]
                }
                """);

        GeminiAIProvider gemini = provider("AIzaSyTestFakeKey1234567890", "gemini-3.5-flash-lite", 5);
        String result = gemini.generateCompletion("Return JSON only", "Analyze resume");

        assertEquals("{\"summary\":\"Great Java engineer\"}", result);
        assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", capturedPath.get());
        assertNull(capturedQuery.get(), "API key must never appear in the request URL query string");
        assertEquals("AIzaSyTestFakeKey1234567890", capturedApiKeyHeader.get());
        assertTrue(capturedRequestBody.get().contains("\"responseMimeType\":\"application/json\""));
        assertTrue(capturedRequestBody.get().contains("\"systemInstruction\""));
        assertEquals("gemini", gemini.getProviderName());
        assertEquals("gemini-3.5-flash-lite", gemini.getModelName());
    }

    @Test
    @DisplayName("Missing API key marks provider unconfigured and throws AIConfigurationException")
    void missingApiKeyThrowsConfigurationException() {
        GeminiAIProvider gemini = provider("   ", "gemini-3.5-flash-lite", 5);
        assertFalse(gemini.isConfigured());
        AIConfigurationException ex = assertThrows(AIConfigurationException.class,
                () -> gemini.generateCompletion("sys", "user"));
        assertTrue(ex.getMessage().contains("GEMINI_API_KEY"));
        assertNull(capturedPath.get(), "No outbound request should be made when API key is absent");
    }

    @Test
    @DisplayName("HTTP 429 quota exhaustion throws AIQuotaExceededException without switching providers")
    void quotaExhaustionThrows429Exception() {
        responseStatus.set(429);
        responseBody.set("""
                {
                  "error": {
                    "code": 429,
                    "message": "Resource has been exhausted (e.g. check quota).",
                    "status": "RESOURCE_EXHAUSTED"
                  }
                }
                """);

        GeminiAIProvider gemini = provider("test-key", "gemini-3.5-flash-lite", 5);
        AIQuotaExceededException ex = assertThrows(AIQuotaExceededException.class,
                () -> gemini.generateCompletion("sys", "user"));
        assertTrue(ex.getMessage().toLowerCase().contains("quota"));
        assertTrue(ex.getMessage().toLowerCase().contains("not switch to paid"));
    }

    @Test
    @DisplayName("HTTP 403 invalid key throws AIServiceException without leaking API key")
    void invalidKeyThrowsWithoutLeakingSecret() {
        String secretKey = "SUPER-SECRET-GEMINI-KEY-DO-NOT-LEAK";
        responseStatus.set(403);
        responseBody.set("{\"error\":{\"code\":403,\"message\":\"API key not valid\"}}");

        GeminiAIProvider gemini = provider(secretKey, "gemini-3.5-flash-lite", 5);
        AIServiceException ex = assertThrows(AIServiceException.class,
                () -> gemini.generateCompletion("sys", "user"));
        assertFalse(ex.getMessage().contains(secretKey));
        assertTrue(ex.getMessage().contains("GEMINI_API_KEY"));
    }

    @Test
    @DisplayName("HTTP 404 model not found mentions GEMINI_MODEL")
    void missingModelThrowsClearError() {
        responseStatus.set(404);
        responseBody.set("{\"error\":{\"code\":404,\"message\":\"Model not found\"}}");

        GeminiAIProvider gemini = provider("test-key", "gemini-bad-model", 5);
        AIServiceException ex = assertThrows(AIServiceException.class,
                () -> gemini.generateCompletion("sys", "user"));
        assertTrue(ex.getMessage().contains("gemini-bad-model"));
        assertTrue(ex.getMessage().contains("GEMINI_MODEL"));
    }

    @Test
    @DisplayName("HTTP 503 unavailable maps to SERVICE_UNAVAILABLE")
    void serviceUnavailableMapsStatus() {
        responseStatus.set(503);
        responseBody.set("{\"error\":{\"code\":503,\"message\":\"Overloaded\"}}");

        GeminiAIProvider gemini = provider("test-key", "gemini-3.5-flash-lite", 5);
        AIServiceException ex = assertThrows(AIServiceException.class,
                () -> gemini.generateCompletion("sys", "user"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    @DisplayName("Timeout maps to GATEWAY_TIMEOUT with clear message")
    void requestTimeoutMapsToGatewayTimeout() {
        responseStatus.set(200);
        responseDelayMs.set(2500);
        responseBody.set("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{}\"}]}}]}");

        GeminiAIProvider gemini = provider("test-key", "gemini-3.5-flash-lite", 1);
        AIServiceException ex = assertThrows(AIServiceException.class,
                () -> gemini.generateCompletion("sys", "user"));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, ex.getStatus());
        assertTrue(ex.getMessage().toLowerCase().contains("timed out"));
    }

    @Test
    @DisplayName("Empty candidates throws AIServiceException")
    void emptyCandidatesThrowsError() {
        responseStatus.set(200);
        responseBody.set("{\"candidates\":[]}");

        GeminiAIProvider gemini = provider("test-key", "gemini-3.5-flash-lite", 5);
        assertThrows(AIServiceException.class, () -> gemini.generateCompletion("sys", "user"));
    }

    @Test
    @DisplayName("SensitiveDataFilterService redacts Google/Gemini API keys")
    void sensitiveDataFilterRedactsGeminiKey() {
        SensitiveDataFilterService filter = new SensitiveDataFilterService();
        String fakeGoogleKey = "AIza" + "0123456789abcdefghijklmnopqrstuvwxyz" .substring(0, 35);
        String sanitized = filter.filterSensitiveData("key=" + fakeGoogleKey + " normal skill Java");
        assertFalse(sanitized.contains(fakeGoogleKey));
        assertTrue(sanitized.contains("[REDACTED_GOOGLE_API_KEY]"));
        assertTrue(sanitized.contains("Java"));
    }
}
