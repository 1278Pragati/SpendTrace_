package com.spendtrace.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AuthResponse {
    private String token;
    private String email;
    private Long userId;
    private String fullName;
    private String avatarUrl;
}
