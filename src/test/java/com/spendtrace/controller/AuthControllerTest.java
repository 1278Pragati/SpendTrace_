package com.spendtrace.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.spendtrace.dto.AuthRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "spring.ai.openai.api-key=disabled")
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private AuthRequest authRequest(String fullName, String email, String password) {
        AuthRequest req = new AuthRequest();
        req.setFullName(fullName);
        req.setEmail(email);
        req.setPassword(password);
        return req;
    }

    @Test
    @DisplayName("register & login: Succeeds for a new user and returns a JWT token")
    void testRegisterAndLoginSuccess() throws Exception {
        AuthRequest registerReq = authRequest("Alice Tester", "alice_auth_test@example.com", "StrongPass123!");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token", notNullValue()))
                .andExpect(jsonPath("$.email").value("alice_auth_test@example.com"))
                .andExpect(jsonPath("$.userId", notNullValue()));

        AuthRequest loginReq = authRequest(null, "ALICE_AUTH_TEST@EXAMPLE.COM", "StrongPass123!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token", notNullValue()))
                .andExpect(jsonPath("$.email").value("alice_auth_test@example.com"));
    }

    @Test
    @DisplayName("register: Rejects duplicate email with HTTP 400")
    void testRegisterDuplicateEmail() throws Exception {
        AuthRequest req = authRequest("Bob One", "dup_auth_test@example.com", "StrongPass123!");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("already registered")));
    }

    @Test
    @DisplayName("login: Rejects wrong password and unknown email with HTTP 400")
    void testLoginBadCredentials() throws Exception {
        AuthRequest registerReq = authRequest("Carol Tester", "carol_auth_test@example.com", "CorrectPass123!");
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isOk());

        AuthRequest wrongPassword = authRequest(null, "carol_auth_test@example.com", "WrongPass!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(wrongPassword)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid email or password")));

        AuthRequest unknownUser = authRequest(null, "nobody_auth_test@example.com", "CorrectPass123!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownUser)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid email or password")));
    }
}
