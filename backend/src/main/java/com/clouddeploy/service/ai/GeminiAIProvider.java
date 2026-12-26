package com.clouddeploy.service.ai;

import com.clouddeploy.exception.AIConfigurationException;
import com.clouddeploy.exception.AIQuotaExceededException;
import com.clouddeploy.exception.AIServiceException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Google Gemini Developer API (Free Tier eligible) implementation of {@link AIProvider}.
 * <p>
 * Security and cost-safety guarantees:
 * <ul>
 *   <li>Reads API key strictly from {@code GEMINI_API_KEY} (via {@code gemini.api-key}).</li>
 *   <li>Passes API key in the {@code x-goog-api-key} header (never in URLs or logs).</li>
 *   <li>Uses {@code GEMINI_MODEL} (default: {@code gemini-3.5-flash-lite}, free-tier eligible).</li>
 *   <li>Never falls back automatically to paid models or other AI providers.</li>
 * </ul>
 */
@Component("geminiAIProvider")
public class GeminiAIProvider implements AIProvider {

    private static final Logger log = LoggerFactory.getLogger(GeminiAIProvider.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    private static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";

    private final HttpClient httpClient;

    @Value("${gemini.api-key:}")
    private String apiKey;

    @Value("${gemini.model:" + DEFAULT_MODEL + "}")
    private String model;

    @Value("${gemini.base-url:" + DEFAULT_BASE_URL + "}")
    private String baseUrl;

    @Value("${gemini.timeout-seconds:30}")
    private int timeoutSeconds;

    @Autowired
    public GeminiAIProvider() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    public GeminiAIProvider(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * Convenience constructor for deterministic unit testing with mocked/local HTTP servers.
     */
    GeminiAIProvider(HttpClient httpClient, String apiKey, String model, String baseUrl, int timeoutSeconds) {
        this.httpClient = httpClient;
        this.apiKey = apiKey;
        this.model = model;
        this.baseUrl = baseUrl;
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public String generateCompletion(String systemPrompt, String userPrompt) {
        if (!isConfigured()) {
            throw new AIConfigurationException(
                    "Google Gemini API key is not configured. Set GEMINI_API_KEY in your .env file to enable AI features. Core non-AI features remain available.");
        }

        String activeModel = getModelName();
        String normalizedBase = (baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim())
                .replaceAll("/+$", "");
        String endpoint = normalizedBase + "/models/" + activeModel + ":generateContent";

        try {
            Map<String, Object> requestBody = new LinkedHashMap<>();
            if (systemPrompt != null && !systemPrompt.isBlank()) {
                requestBody.put("systemInstruction", Map.of(
                        "parts", List.of(Map.of("text", systemPrompt))
                ));
            }
            requestBody.put("contents", List.of(Map.of(
                    "role", "user",
                    "parts", List.of(Map.of("text", userPrompt != null ? userPrompt : ""))
            )));
            requestBody.put("generationConfig", Map.of(
                    "temperature", 0.2,
                    "responseMimeType", "application/json"
            ));

            String jsonPayload = objectMapper.writeValueAsString(requestBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey.trim())
                    .timeout(Duration.ofSeconds(Math.max(timeoutSeconds, 1)))
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                    .build();

            log.info("Dispatching structured JSON request to Gemini API using model [{}]", activeModel);
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            return handleResponse(response, activeModel);

        } catch (AIConfigurationException | AIQuotaExceededException | AIServiceException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            log.warn("Gemini API request timed out after {} seconds for model [{}]", timeoutSeconds, activeModel);
            throw new AIServiceException(
                    "Google Gemini API request timed out after " + timeoutSeconds
                            + " seconds. Please try again shortly. Core non-AI features remain available.",
                    HttpStatus.GATEWAY_TIMEOUT,
                    e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AIServiceException(
                    "Google Gemini API request was interrupted. Please try again.",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    e);
        } catch (Exception e) {
            log.error("Failed to communicate with Google Gemini API for model [{}]: {}", activeModel, e.getMessage());
            throw new AIServiceException(
                    "Unable to reach Google Gemini API. Verify your internet connection and try again. Core non-AI features remain available.",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    e);
        }
    }

    private String handleResponse(HttpResponse<String> response, String activeModel) {
        int status = response.statusCode();
        String body = response.body() != null ? response.body() : "";

        if (status >= 200 && status < 300) {
            return extractTextFromSuccessResponse(body);
        }

        String apiErrorMessage = extractApiErrorMessage(body);
        String apiErrorStatus = extractApiErrorStatus(body);

        if (status == 429 || "RESOURCE_EXHAUSTED".equalsIgnoreCase(apiErrorStatus)) {
            log.warn("Gemini free-tier quota or rate limit exceeded for model [{}]: {}", activeModel, apiErrorMessage);
            throw new AIQuotaExceededException(
                    "Google Gemini free-tier quota or rate limit has been exceeded. "
                            + "Wait a moment and retry, or wait for your daily quota reset in Google AI Studio. "
                            + "Nexora AI will not switch to paid models automatically; non-AI features remain available.");
        }

        if (status == 401 || status == 403) {
            log.error("Gemini API authentication/authorization failure (HTTP {}) for model [{}]", status, activeModel);
            throw new AIServiceException(
                    "Google Gemini API key was rejected or lacks access to model '" + activeModel
                            + "'. Verify GEMINI_API_KEY in Google AI Studio.",
                    HttpStatus.BAD_GATEWAY);
        }

        if (status == 404) {
            log.error("Gemini model [{}] not found (HTTP 404)", activeModel);
            throw new AIServiceException(
                    "Configured Gemini model '" + activeModel
                            + "' was not found or is unavailable. Check GEMINI_MODEL in your .env file.",
                    HttpStatus.BAD_GATEWAY);
        }

        if (status == 500 || status == 502 || status == 503 || status == 504) {
            log.warn("Gemini API temporarily unavailable (HTTP {}) for model [{}]", status, activeModel);
            throw new AIServiceException(
                    "Google Gemini service is temporarily unavailable (HTTP " + status
                            + "). Please try again later. Core non-AI features remain available.",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }

        log.error("Gemini API returned unexpected status {} for model [{}]: {}", status, activeModel, apiErrorMessage);
        throw new AIServiceException(
                "Google Gemini API returned an error (HTTP " + status + "): "
                        + (apiErrorMessage.isBlank() ? "Unexpected error" : apiErrorMessage),
                HttpStatus.BAD_GATEWAY);
    }

    private String extractTextFromSuccessResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                String blockReason = root.path("promptFeedback").path("blockReason").asText("");
                if (!blockReason.isBlank()) {
                    throw new AIServiceException("Gemini blocked this prompt (reason: " + blockReason + ").");
                }
                throw new AIServiceException("Gemini response did not include any candidate outputs.");
            }

            JsonNode firstCandidate = candidates.get(0);
            String finishReason = firstCandidate.path("finishReason").asText("");
            if ("SAFETY".equalsIgnoreCase(finishReason)) {
                throw new AIServiceException("Gemini withheld the response due to safety filters.");
            }

            JsonNode parts = firstCandidate.path("content").path("parts");
            if (!parts.isArray() || parts.isEmpty()) {
                throw new AIServiceException("Gemini response candidate did not include content parts.");
            }

            StringBuilder combined = new StringBuilder();
            for (JsonNode part : parts) {
                if (part.path("thought").asBoolean(false)) {
                    continue;
                }
                JsonNode textNode = part.path("text");
                if (textNode.isTextual()) {
                    combined.append(textNode.asText());
                }
            }

            String text = combined.toString().trim();
            if (text.isEmpty()) {
                throw new AIServiceException("Gemini returned an empty text response.");
            }
            return text;
        } catch (AIServiceException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to parse Gemini JSON response envelope: {}", e.getMessage());
            throw new AIServiceException("Failed to parse response from Google Gemini API.", HttpStatus.BAD_GATEWAY, e);
        }
    }

    private String extractApiErrorMessage(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            return root.path("error").path("message").asText("");
        } catch (Exception e) {
            return "";
        }
    }

    private String extractApiErrorStatus(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            return root.path("error").path("status").asText("");
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public boolean isConfigured() {
        return apiKey != null && !apiKey.trim().isEmpty();
    }

    @Override
    public String getProviderName() {
        return "gemini";
    }

    @Override
    public String getModelName() {
        return (model != null && !model.trim().isEmpty()) ? model.trim() : DEFAULT_MODEL;
    }
}
