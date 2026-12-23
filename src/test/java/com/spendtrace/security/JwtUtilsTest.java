package com.spendtrace.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtUtilsTest {

    private static final String TEST_SECRET = "0123456789abcdef0123456789abcdef-spendtrace-test";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secretKey", TEST_SECRET);
        jwtUtils.init();
    }

    @Test
    @DisplayName("Valid token: Validates cleanly and extracts email and userId")
    void testValidToken() {
        String token = jwtUtils.generateToken("user@spendtrace.app", 42L);

        assertTrue(jwtUtils.validateToken(token));
        assertEquals("user@spendtrace.app", jwtUtils.extractEmail(token));
        assertEquals(42L, jwtUtils.extractUserId(token));
    }

    @Test
    @DisplayName("Expired token: Fails validation and returns null claims")
    void testExpiredToken() {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String expired = Jwts.builder()
                .subject("user@spendtrace.app")
                .claim("userId", 42L)
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(key)
                .compact();

        assertFalse(jwtUtils.validateToken(expired));
        assertNull(jwtUtils.parseClaimsOrNull(expired));
    }

    @Test
    @DisplayName("Tampered token: Fails validation when signature or payload is altered")
    void testTamperedToken() {
        String token = jwtUtils.generateToken("user@spendtrace.app", 42L);
        String[] parts = token.split("\\.");
        assertEquals(3, parts.length);

        char lastChar = parts[2].charAt(parts[2].length() - 1);
        char replacement = lastChar == 'A' ? 'B' : 'A';
        String tampered = parts[0] + "." + parts[1] + "." + parts[2].substring(0, parts[2].length() - 1) + replacement;

        assertFalse(jwtUtils.validateToken(tampered));
        assertNull(jwtUtils.parseClaimsOrNull(tampered));
    }

    @Test
    @DisplayName("init: Rejects blank or short JWT secrets")
    void testRejectsInvalidSecret() {
        JwtUtils blank = new JwtUtils();
        ReflectionTestUtils.setField(blank, "secretKey", "");
        assertThrows(IllegalStateException.class, blank::init);

        JwtUtils tooShort = new JwtUtils();
        ReflectionTestUtils.setField(tooShort, "secretKey", "short-secret");
        assertThrows(IllegalStateException.class, tooShort::init);
    }
}
