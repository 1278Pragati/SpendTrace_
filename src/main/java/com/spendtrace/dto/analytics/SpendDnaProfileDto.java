package com.spendtrace.dto.analytics;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Builder
public class SpendDnaProfileDto {
    private double weekendSpendingIndex;      // Weekend / Total
    private double discretionarySpendingIndex;  // Discretionary / Total
    private double merchantLoyaltyIndex;        // Concentration among top merchant
    private double smallPurchaseIndex;          // % of purchases <= threshold
    private double recurringExpenseIndex;       // Recurring / Total
    private String volatilityClassification;    // LOW, MODERATE, HIGH
    private List<String> detectedBehavioralTraits;

    // Deep Behavioral Signals
    private String personaArchetype;
    private String personaSummary;
    private BigDecimal essentialSpend;
    private BigDecimal discretionarySpend;
    private BigDecimal microSpendTotal;
    private long microSpendCount;
    private BigDecimal weekendAvgTransaction;
    private BigDecimal weekdayAvgTransaction;
    private String peakSpendingDay;
    private BigDecimal peakSpendingDayAmount;
    private double topThreeMerchantsShare;
    private List<BehavioralInsightDto> behavioralInsights;

    @Getter
    @Builder
    public static class BehavioralInsightDto {
        private String title;
        private String metric;
        private String detail;
        private String tone; // POSITIVE, WARNING, NEUTRAL
    }
}
