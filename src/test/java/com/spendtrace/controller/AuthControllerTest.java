package com.spendtrace.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.spendtrace.config.DemoDataRunner;
import com.spendtrace.dto.GoogleAuthRequest;
import com.spendtrace.entity.User;
import com.spendtrace.repository.UserRepository;
import com.spendtrace.service.AuthService;
import com.spendtrace.service.GoogleTokenVerifierService;
import com.spendtrace.service.GoogleTokenVerifierService.GoogleUserInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "spring.ai.openai.api-key=disabled",
        "google.oauth.client-id=test-client-id.apps.googleusercontent.com",
        "demo.mode=false"
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthService authService;

    @MockBean
    private GoogleTokenVerifierService googleTokenVerifierService;

    private GoogleAuthRequest googleRequest(String idToken) {
        GoogleAuthRequest req = new GoogleAuthRequest();
        req.setIdToken(idToken);
        return req;
    }

    @Test
    @DisplayName("config: Exposes Google client ID and demo mode flag")
    void testGetAuthConfig() throws Exception {
        when(googleTokenVerifierService.getClientId()).thenReturn("test-client-id.apps.googleusercontent.com");

        mockMvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.googleClientId").value("test-client-id.apps.googleusercontent.com"))
                .andExpect(jsonPath("$.demoModeEnabled").value(false));
    }

    @Test
    @DisplayName("google: Creates a new passwordless user and returns a JWT")
    void testGoogleSignInCreatesNewUser() throws Exception {
        when(googleTokenVerifierService.verify("valid-google-token"))
                .thenReturn(new GoogleUserInfo(
                        "google-sub-123",
                        "alice_oauth_test@example.com",
                        "Alice OAuth",
                        "https://example.com/alice.png"
                ));

        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(googleRequest("valid-google-token"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token", notNullValue()))
                .andExpect(jsonPath("$.email").value("alice_oauth_test@example.com"))
                .andExpect(jsonPath("$.userId", notNullValue()))
                .andExpect(jsonPath("$.fullName").value("Alice OAuth"))
                .andExpect(jsonPath("$.avatarUrl").value("https://example.com/alice.png"));

        User saved = userRepository.findByGoogleSub("google-sub-123").orElseThrow();
        assertThat(saved.getPassword()).isNull();
        assertThat(saved.getEmail()).isEqualTo("alice_oauth_test@example.com");
    }

    @Test
    @DisplayName("google: Links an existing email user on first Google sign-in without duplicating")
    void testGoogleSignInLinksExistingUserAndSyncsProfile() throws Exception {
        User existing = userRepository.save(User.builder()
                .fullName("Bob Legacy")
                .email("bob_link_test@example.com")
                .password("legacy-bcrypt-hash")
                .build());

        when(googleTokenVerifierService.verify("bob-token-1"))
                .thenReturn(new GoogleUserInfo(
                        "google-sub-bob",
                        "bob_link_test@example.com",
                        "Bob Legacy",
                        "https://example.com/bob1.png"
                ));

        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(googleRequest("bob-token-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(existing.getId()))
                .andExpect(jsonPath("$.avatarUrl").value("https://example.com/bob1.png"));

        when(googleTokenVerifierService.verify("bob-token-2"))
                .thenReturn(new GoogleUserInfo(
                        "google-sub-bob",
                        "bob_link_test@example.com",
                        "Bob Updated",
                        "https://example.com/bob2.png"
                ));

        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(googleRequest("bob-token-2"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(existing.getId()))
                .andExpect(jsonPath("$.fullName").value("Bob Updated"))
                .andExpect(jsonPath("$.avatarUrl").value("https://example.com/bob2.png"));

        User linked = userRepository.findByGoogleSub("google-sub-bob").orElseThrow();
        assertThat(linked.getId()).isEqualTo(existing.getId());
        assertThat(linked.getFullName()).isEqualTo("Bob Updated");
    }

    @Test
    @DisplayName("google: Rejects blank and invalid tokens")
    void testGoogleSignInRejectsInvalidToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(googleRequest(""))))
                .andExpect(status().isBadRequest());

        when(googleTokenVerifierService.verify("bad-token"))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired Google sign-in token."));

        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(googleRequest("bad-token"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message", containsString("Invalid or expired Google sign-in token")));
    }

    @Test
    @DisplayName("demo: Forbidden when disabled and issues JWT when enabled")
    void testDemoLoginRespectsFlag() throws Exception {
        mockMvc.perform(post("/api/v1/auth/demo"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("disabled")));

        userRepository.findByEmail(DemoDataRunner.DEMO_EMAIL).orElseGet(() ->
                userRepository.save(User.builder()
                        .fullName(DemoDataRunner.DEMO_FULL_NAME)
                        .email(DemoDataRunner.DEMO_EMAIL)
                        .build()));

        ReflectionTestUtils.setField(authService, "demoModeEnabled", true);
        try {
            mockMvc.perform(post("/api/v1/auth/demo"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.token", notNullValue()))
                    .andExpect(jsonPath("$.email").value(DemoDataRunner.DEMO_EMAIL))
                    .andExpect(jsonPath("$.userId", notNullValue()));
        } finally {
            ReflectionTestUtils.setField(authService, "demoModeEnabled", false);
        }
    }
}
