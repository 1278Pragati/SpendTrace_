package com.spendtrace.dto.analytics;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiFinancialNarrativeDto {
    private boolean aiPowered;
    private String engineLabel;
    private String ragMode;
    private List<String> retrievedSources;
    private String summaryHeadline;
    private List<String> whatsGoingWell;   // Positives
    private List<String> worthNoticing;    // Warnings / Patterns
    private List<String> biggestPattern;   // Key Outflow Drivers
    private List<String> actionableAdvice; // Smart Recommendations
}
