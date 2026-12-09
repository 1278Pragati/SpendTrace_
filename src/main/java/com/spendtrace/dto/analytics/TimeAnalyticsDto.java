package com.spendtrace.dto.analytics;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.Map;

@Getter
@Builder
public class TimeAnalyticsDto {
    // ALWAYS AVAILABLE (Date-based)
    private BigDecimal weekdaySpending;
    private BigDecimal weekendSpending;
    private double weekdayPercentage;
    private double weekendPercentage;
    private Map<String, BigDecimal> dayOfWeekSpending; // "MONDAY" -> 800.00

    // CONDITIONAL (Only if bank statement provides exact HH:MM:SS timestamps)
    private boolean hasTimestampData;
    private Map<String, BigDecimal> timeOfDaySpending; // MORNING, AFTERNOON, EVENING, NIGHT
    private double lateNightSpendPercentage;
}