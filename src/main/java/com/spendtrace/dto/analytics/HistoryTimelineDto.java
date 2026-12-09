package com.spendtrace.dto.analytics;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HistoryTimelineDto {
    private int hotRetentionDays;
    private LocalDate archiveCutoffDate;
    private long activeGranularTransactions;
    private long archivedMonthsCount;
    private LocalDate oldestActiveTransactionDate;
    private List<MonthlySummaryItemDto> months;

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MonthlySummaryItemDto {
        private int year;
        private int month;
        private String label; // e.g. "2026-11"
        private long transactionCount;
        private BigDecimal totalIncome;
        private BigDecimal totalSpending;
        private BigDecimal netCashFlow;
        private double savingsRate;
        private double weekendSharePercent;
        private double essentialSharePercent;
        private BigDecimal microSpendTotal;
        private String personaArchetype;
        private String topCategory;
        private Map<String, BigDecimal> categoryTotals;
        private boolean granularArchived;
    }
}
