package com.spendtrace.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AiClientConfigTest {

    private ObjectMapper objectMapper;
    private RestClient restClient;
    private MockRestServiceServer mockServer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        AiClientConfig config = new AiClientConfig();
        RestClient.Builder builder = RestClient.builder();
        config.geminiOpenAiCompatCustomizer(objectMapper).customize(builder);
        mockServer = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
    }

    @Test
    @DisplayName("Gemini path rewrite: Strips /v1/ after /openai/ and supplies zeroed usage when omitted")
    void testGeminiPathRewriteAndDefaultUsage() throws Exception {
        mockServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"abc\",\"choices\":[]}", MediaType.APPLICATION_JSON));

        String responseBody = restClient.post()
                .uri("https://generativelanguage.googleapis.com/v1beta/openai/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"model\":\"gemini-2.5-flash\",\"messages\":[]}")
                .retrieve()
                .body(String.class);

        mockServer.verify();
        JsonNode json = objectMapper.readTree(responseBody);
        assertTrue(json.has("usage"));
        assertEquals(0, json.get("usage").get("prompt_tokens").asInt());
        assertEquals(0, json.get("usage").get("completion_tokens").asInt());
        assertEquals(0, json.get("usage").get("total_tokens").asInt());
    }

    @Test
    @DisplayName("Gemini 503 failover: Retries with fallback model and succeeds")
    void testGeminiFailoverOn503() {
        mockServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("gemini-2.5-flash")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        mockServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("gemini-3-flash-preview")))
                .andRespond(withSuccess("{\"id\":\"ok\",\"choices\":[],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":2,\"total_tokens\":3}}", MediaType.APPLICATION_JSON));

        String responseBody = restClient.post()
                .uri("https://generativelanguage.googleapis.com/v1beta/openai/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"model\":\"gemini-2.5-flash\",\"messages\":[]}")
                .retrieve()
                .body(String.class);

        mockServer.verify();
        assertNotNull(responseBody);
        assertTrue(responseBody.contains("\"id\":\"ok\""));
    }

    @Test
    @DisplayName("Gemini 429 failover: Retries with fallback model when rate-limited")
    void testGeminiFailoverOn429() {
        mockServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("gemini-3-flash-preview")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        mockServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("gemini-3.5-flash")))
                .andRespond(withSuccess("{\"id\":\"fallback-ok\",\"choices\":[]}", MediaType.APPLICATION_JSON));

        String responseBody = restClient.post()
                .uri("https://generativelanguage.googleapis.com/v1beta/openai/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"model\":\"gemini-3-flash-preview\",\"messages\":[]}")
                .retrieve()
                .body(String.class);

        mockServer.verify();
        assertNotNull(responseBody);
        assertTrue(responseBody.contains("fallback-ok"));
    }

    @Test
    @DisplayName("Non-Gemini URL and 400 error: Leaves path untouched and does not fail over on 400")
    void testNonGeminiUntouchedAndNoFailoverOn400() {
        mockServer.expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"openai-ok\"}", MediaType.APPLICATION_JSON));

        String ok = restClient.post()
                .uri("https://api.openai.com/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"model\":\"gpt-4o-mini\"}")
                .retrieve()
                .body(String.class);

        mockServer.verify();
        assertEquals("{\"id\":\"openai-ok\"}", ok);

        mockServer.reset();
        mockServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThrows(HttpClientErrorException.BadRequest.class, () ->
                restClient.post()
                        .uri("https://generativelanguage.googleapis.com/v1beta/openai/v1/chat/completions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"model\":\"gemini-2.5-flash\"}")
                        .retrieve()
                        .body(String.class)
        );
        mockServer.verify();
    }
}
