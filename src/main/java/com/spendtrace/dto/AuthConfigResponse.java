package com.spendtrace.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AuthConfigResponse {
    private String googleClientId;
    private boolean demoModeEnabled;
}
