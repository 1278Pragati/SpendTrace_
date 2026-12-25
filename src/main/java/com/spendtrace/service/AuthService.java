package com.spendtrace.service;

import com.spendtrace.config.DemoDataRunner;
import com.spendtrace.dto.AuthConfigResponse;
import com.spendtrace.dto.AuthResponse;
import com.spendtrace.entity.User;
import com.spendtrace.repository.UserRepository;
import com.spendtrace.security.JwtUtils;
import com.spendtrace.service.GoogleTokenVerifierService.GoogleUserInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final JwtUtils jwtUtils;
    private final GoogleTokenVerifierService googleTokenVerifierService;

    @Value("${demo.mode:false}")
    private boolean demoModeEnabled;

    public AuthConfigResponse getAuthConfig() {
        return new AuthConfigResponse(googleTokenVerifierService.getClientId(), demoModeEnabled);
    }

    @Transactional
    public AuthResponse authenticateWithGoogle(String idToken) {
        GoogleUserInfo info = googleTokenVerifierService.verify(idToken);

        User user = userRepository.findByGoogleSub(info.sub())
                .map(existing -> syncGoogleProfile(existing, info))
                .orElseGet(() -> linkOrCreateGoogleUser(info));

        return issueSession(user);
    }

    public AuthResponse loginDemo() {
        if (!demoModeEnabled) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Demo mode is disabled on this server.");
        }

        User demoUser = userRepository.findByEmail(DemoDataRunner.DEMO_EMAIL)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Demo account is not ready yet. Please try again."
                ));

        return issueSession(demoUser);
    }

    private User linkOrCreateGoogleUser(GoogleUserInfo info) {
        return userRepository.findByEmail(info.email())
                .map(existing -> {
                    existing.setGoogleSub(info.sub());
                    if (existing.getFullName() == null || existing.getFullName().isBlank()) {
                        existing.setFullName(info.fullName());
                    }
                    if (info.avatarUrl() != null) {
                        existing.setAvatarUrl(info.avatarUrl());
                    }
                    return userRepository.save(existing);
                })
                .orElseGet(() -> {
                    User created = User.builder()
                            .fullName(info.fullName())
                            .email(info.email())
                            .googleSub(info.sub())
                            .avatarUrl(info.avatarUrl())
                            .build();
                    return userRepository.save(created);
                });
    }

    private User syncGoogleProfile(User user, GoogleUserInfo info) {
        boolean changed = false;

        if (!Objects.equals(user.getEmail(), info.email()) && !userRepository.existsByEmail(info.email())) {
            user.setEmail(info.email());
            changed = true;
        }
        if (info.fullName() != null && !Objects.equals(user.getFullName(), info.fullName())) {
            user.setFullName(info.fullName());
            changed = true;
        }
        if (info.avatarUrl() != null && !Objects.equals(user.getAvatarUrl(), info.avatarUrl())) {
            user.setAvatarUrl(info.avatarUrl());
            changed = true;
        }

        return changed ? userRepository.save(user) : user;
    }

    private AuthResponse issueSession(User user) {
        String token = jwtUtils.generateToken(user.getEmail(), user.getId());
        return new AuthResponse(token, user.getEmail(), user.getId(), user.getFullName(), user.getAvatarUrl());
    }
}
