package com.spendtrace.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.support.HttpRequestWrapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;

@Configuration
public class AiClientConfig {

    private static final List<String> GEMINI_CHAT_FALLBACK_MODELS = List.of(
            "gemini-3-flash-preview",
            "gemini-3.5-flash",
            "gemini-flash-lite-latest"
    );

    /**
     * Rewrites Spring AI's OpenAI '/v1/...' path when targeting Google Gemini's OpenAI-compatible
     * endpoint (.../v1beta/openai), fails over across healthy Gemini Flash models on transient
     * 503/429 spikes, and supplies default zeroed 'usage' stats when Gemini omits them.
     */
    @Bean
    public RestClientCustomizer geminiOpenAiCompatCustomizer(ObjectMapper objectMapper) {
        return builder -> builder.requestInterceptor((request, body, execution) -> {
            String rawUri = request.getURI().toString();
            boolean isGeminiOpenAi = rawUri.contains("generativelanguage.googleapis.com");
            HttpRequest effectiveRequest = request;
            if (isGeminiOpenAi && rawUri.contains("/openai/v1/")) {
                URI rewritten = URI.create(rawUri.replace("/openai/v1/", "/openai/"));
                effectiveRequest = new HttpRequestWrapper(request) {
                    @Override
                    public URI getURI() {
                        return rewritten;
                    }
                };
            }

            ClientHttpResponse response = execution.execute(effectiveRequest, body);
            if (isGeminiOpenAi
                    && effectiveRequest.getURI().toString().contains("/chat/completions")
                    && (response.getStatusCode().value() == 503 || response.getStatusCode().value() == 429)) {
                ClientHttpResponse fallback = tryFallbackChatModels(objectMapper, effectiveRequest, body, execution, response);
                if (fallback != null) {
                    response = fallback;
                }
            }

            if (!isGeminiOpenAi || !response.getStatusCode().is2xxSuccessful()) {
                return response;
            }

            byte[] rawBytes = response.getBody().readAllBytes();
            byte[] finalBytes = ensureUsageField(objectMapper, rawBytes);
            HttpHeaders headers = new HttpHeaders();
            headers.putAll(response.getHeaders());
            headers.setContentLength(finalBytes.length);

            final ClientHttpResponse targetResponse = response;
            return new ClientHttpResponse() {
                @Override
                public HttpStatusCode getStatusCode() throws IOException {
                    return targetResponse.getStatusCode();
                }

                @Override
                public String getStatusText() throws IOException {
                    return targetResponse.getStatusText();
                }

                @Override
                public void close() {
                    targetResponse.close();
                }

                @Override
                public InputStream getBody() {
                    return new ByteArrayInputStream(finalBytes);
                }

                @Override
                public HttpHeaders getHeaders() {
                    return headers;
                }
            };
        });
    }

    private ClientHttpResponse tryFallbackChatModels(
            ObjectMapper objectMapper,
            HttpRequest baseRequest,
            byte[] body,
            org.springframework.http.client.ClientHttpRequestExecution execution,
            ClientHttpResponse originalFailure
    ) {
        try {
            JsonNode root = objectMapper.readTree(body);
            if (!(root instanceof ObjectNode reqObj) || !reqObj.has("model")) {
                return null;
            }
            String primaryModel = reqObj.get("model").asText("");
            for (String candidate : GEMINI_CHAT_FALLBACK_MODELS) {
                if (candidate.equalsIgnoreCase(primaryModel)) {
                    continue;
                }
                ObjectNode cloned = reqObj.deepCopy();
                cloned.put("model", candidate);
                byte[] nextBody = objectMapper.writeValueAsBytes(cloned);
                HttpRequest nextReq = new HttpRequestWrapper(baseRequest) {
                    @Override
                    public HttpHeaders getHeaders() {
                        HttpHeaders updated = new HttpHeaders();
                        updated.putAll(baseRequest.getHeaders());
                        updated.setContentLength(nextBody.length);
                        return updated;
                    }
                };
                ClientHttpResponse attempt = execution.execute(nextReq, nextBody);
                if (attempt.getStatusCode().is2xxSuccessful()) {
                    originalFailure.close();
                    return attempt;
                }
                int code = attempt.getStatusCode().value();
                attempt.close();
                if (code != 503 && code != 429) {
                    break;
                }
            }
        } catch (Exception ignored) {
            // Fall back to original error response
        }
        return null;
    }

    private byte[] ensureUsageField(ObjectMapper objectMapper, byte[] rawBytes) {
        try {
            JsonNode tree = objectMapper.readTree(rawBytes);
            if (tree instanceof ObjectNode obj && (!obj.has("usage") || obj.get("usage").isNull())) {
                ObjectNode usage = objectMapper.createObjectNode();
                usage.put("prompt_tokens", 0);
                usage.put("completion_tokens", 0);
                usage.put("total_tokens", 0);
                obj.set("usage", usage);
                return objectMapper.writeValueAsBytes(obj);
            }
        } catch (Exception ignored) {
            // Non-JSON payloads pass through untouched
        }
        return rawBytes;
    }
}
