package com.spendtrace.service;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class GoogleTokenVerifierService {

    private static final List<String> ALLOWED_ISSUERS = List.of(
            "accounts.google.com",
            "https://accounts.google.com"
    );

    private final String googleClientId;
    private volatile GoogleIdTokenVerifier verifier;

    public GoogleTokenVerifierService(@Value("${google.oauth.client-id:}") String googleClientId) {
        this.googleClientId = googleClientId == null ? "" : googleClientId.trim();
    }

    public boolean isConfigured() {
        return !googleClientId.isEmpty();
    }

    public String getClientId() {
        return googleClientId;
    }

    public GoogleUserInfo verify(String idTokenString) {
        if (!isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Google Sign-In is not configured on this server."
            );
        }
        if (idTokenString == null || idTokenString.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google ID token is required.");
        }

        GoogleIdToken idToken;
        try {
            idToken = getVerifier().verify(idTokenString.trim());
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            log.warn("Google ID token verification failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired Google sign-in token.");
        }

        if (idToken == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired Google sign-in token.");
        }

        GoogleIdToken.Payload payload = idToken.getPayload();
        String issuer = payload.getIssuer();
        if (issuer == null || !ALLOWED_ISSUERS.contains(issuer)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Google token issuer.");
        }

        String subject = payload.getSubject();
        String email = payload.getEmail();
        Boolean emailVerified = payload.getEmailVerified();

        if (subject == null || subject.isBlank() || email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google token is missing required identity claims.");
        }
        if (!Boolean.TRUE.equals(emailVerified)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google account email is not verified.");
        }

        String normalizedEmail = email.trim().toLowerCase();
        String fullName = extractStringClaim(payload, "name");
        if (fullName == null || fullName.isBlank()) {
            int at = normalizedEmail.indexOf('@');
            fullName = at > 0 ? normalizedEmail.substring(0, at) : normalizedEmail;
        }
        String avatarUrl = extractStringClaim(payload, "picture");

        return new GoogleUserInfo(subject.trim(), normalizedEmail, fullName.trim(), avatarUrl);
    }

    private GoogleIdTokenVerifier getVerifier() {
        GoogleIdTokenVerifier existing = this.verifier;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (this.verifier == null) {
                this.verifier = new GoogleIdTokenVerifier.Builder(
                        new NetHttpTransport(),
                        GsonFactory.getDefaultInstance()
                )
                        .setAudience(Collections.singletonList(googleClientId))
                        .setIssuers(ALLOWED_ISSUERS)
                        .build();
            }
            return this.verifier;
        }
    }

    private String extractStringClaim(GoogleIdToken.Payload payload, String claimName) {
        Object value = payload.get(claimName);
        if (value instanceof String str && !str.isBlank()) {
            return str.trim();
        }
        return null;
    }

    public record GoogleUserInfo(String sub, String email, String fullName, String avatarUrl) {}
}
