package vn.rikkei.libra.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.libra.common.BusinessException;

/** Thin client for an OpenAI-style /chat/completions API. Never logs the API key. */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    private static final long DEFAULT_RETRY_SECONDS = 1;
    private static final long MAX_RETRY_SECONDS = 3;

    private final ObjectMapper om;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutSeconds;
    private final HttpClient http;

    public LlmClient(ObjectMapper om,
                     @Value("${llm.base-url}") String baseUrl,
                     @Value("${llm.api-key}") String apiKey,
                     @Value("${llm.model}") String model,
                     @Value("${llm.timeout-seconds}") int timeoutSeconds) {
        this.om = om;
        this.baseUrl = baseUrl.replaceAll("/+$", ""); // tolerate a trailing slash
        this.apiKey = apiKey;
        this.model = model;
        this.timeoutSeconds = timeoutSeconds;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(Math.max(1, timeoutSeconds)))
                .build();
    }

    public String getModel() {
        return model;
    }

    /**
     * Sends one system + one user message and returns choices[0].message.content
     * (empty string if the body has no usable content).
     * Any transport problem, timeout or non-2xx status becomes 503 AI_UNAVAILABLE.
     * A 429 is retried once after Retry-After (capped at 3 seconds).
     */
    public String chat(String systemPrompt, String userPrompt) {
        HttpRequest request = buildRequest(systemPrompt, userPrompt);
        HttpResponse<String> res = send(request);
        if (res.statusCode() == 429) {
            pause(retryAfterSeconds(res) * 1000);
            res = send(request);
        }
        if (res.statusCode() / 100 != 2) {
            log.warn("LLM returned HTTP {}", res.statusCode());
            throw unavailable();
        }
        return extractContent(res.body());
    }

    private HttpRequest buildRequest(String systemPrompt, String userPrompt) {
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "temperature", 0.2,
                    "response_format", Map.of("type", "json_object"),
                    "messages", List.of(
                            Map.of("role", "system", "content", systemPrompt),
                            Map.of("role", "user", "content", userPrompt)));
            return HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
                    .build();
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.error("Cannot build LLM request: {}", e.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException e) { // includes connect errors and HttpTimeoutException
            log.warn("LLM call failed: {}", e.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private long retryAfterSeconds(HttpResponse<String> res) {
        long seconds = res.headers().firstValue("Retry-After").map(v -> {
            try {
                return Long.parseLong(v.trim());
            } catch (NumberFormatException e) {
                return DEFAULT_RETRY_SECONDS;
            }
        }).orElse(DEFAULT_RETRY_SECONDS);
        return Math.max(0, Math.min(seconds, MAX_RETRY_SECONDS));
    }

    private void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private String extractContent(String body) {
        try {
            JsonNode content = om.readTree(body).path("choices").path(0).path("message").path("content");
            return content.isTextual() ? content.asText() : "";
        } catch (JsonProcessingException e) {
            return ""; // 200 but not JSON: treated as bad output by the caller
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "AI_UNAVAILABLE", "Dịch vụ AI tạm thời không phản hồi");
    }
}