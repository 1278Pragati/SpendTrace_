package com.spendtrace.controller;

import com.spendtrace.dto.AuthConfigResponse;
import com.spendtrace.dto.AuthResponse;
import com.spendtrace.dto.GoogleAuthRequest;
import com.spendtrace.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @GetMapping("/config")
    public ResponseEntity<AuthConfigResponse> getConfig() {
        return ResponseEntity.ok(authService.getAuthConfig());
    }

    @PostMapping("/google")
    public ResponseEntity<AuthResponse> authenticateWithGoogle(@Valid @RequestBody GoogleAuthRequest request) {
        return ResponseEntity.ok(authService.authenticateWithGoogle(request.getIdToken()));
    }

    @PostMapping("/demo")
    public ResponseEntity<AuthResponse> loginDemo() {
        return ResponseEntity.ok(authService.loginDemo());
    }
}
