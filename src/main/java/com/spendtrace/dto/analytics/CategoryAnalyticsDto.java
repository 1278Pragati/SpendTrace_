package com.spendtrace.dto.analytics;

import com.spendtrace.entity.Category;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class CategoryAnalyticsDto {
    private Category category;
    private BigDecimal totalAmount;
    private double percentageShare;
    private long transactionCount;
    private BigDecimal avgTransactionAmount;
    private BigDecimal highestTransactionAmount;
    private double monthlyFrequency; // transactions per month
    private double monthOverMonthChangePercent;
    private double shareChangePercent;
}