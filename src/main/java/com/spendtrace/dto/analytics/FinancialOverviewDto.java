package com.spendtrace.dto.analytics;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class FinancialOverviewDto {
    private BigDecimal totalIncome;
    private BigDecimal totalSpending;
    private BigDecimal netCashFlow;
    private double savingsRate;
    private BigDecimal avgDailySpending;
    private BigDecimal projectedMonthlySpend;
    private BigDecimal avgTransactionValue;
    private double largestTransactionImpactPercent;

    private long totalTransactions;
    private long expenseTransactions;
    private long incomeTransactions;
    private long transferTransactions;

    private LargestTransactionDto largestTransaction;

    @Getter
    @Builder
    public static class LargestTransactionDto {
        private BigDecimal amount;
        private String merchant;
        private String date;
        private String category;
    }
}
