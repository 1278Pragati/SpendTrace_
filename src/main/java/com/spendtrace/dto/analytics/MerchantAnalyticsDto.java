package com.spendtrace.dto.analytics;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class MerchantAnalyticsDto {
    private String merchantName;
    private BigDecimal totalSpent;
    private long transactionCount;
    private BigDecimal avgSpent;
    private double categoryConcentrationShare; // e.g., Swiggy accounts for 70% of Food
}