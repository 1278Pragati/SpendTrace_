package com.spendtrace.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "monthly_behavioral_summaries", indexes = {
        @Index(name = "idx_monthly_summary_user_ym", columnList = "user_id, summary_year, summary_month", unique = true)
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MonthlyBehavioralSummary {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "summary_year", nullable = false)
    private int summaryYear;

    @Column(name = "summary_month", nullable = false)
    private int summaryMonth;

    @Column(name = "transaction_count", nullable = false)
    private long transactionCount;

    @Column(name = "total_income", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalIncome;

    @Column(name = "total_spending", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalSpending;

    @Column(name = "net_cash_flow", nullable = false, precision = 14, scale = 2)
    private BigDecimal netCashFlow;

    @Column(name = "savings_rate", nullable = false)
    private double savingsRate;

    @Column(name = "weekend_spending", nullable = false, precision = 14, scale = 2)
    private BigDecimal weekendSpending;

    @Column(name = "essential_spending", nullable = false, precision = 14, scale = 2)
    private BigDecimal essentialSpending;

    @Column(name = "discretionary_spending", nullable = false, precision = 14, scale = 2)
    private BigDecimal discretionarySpending;

    @Column(name = "micro_spend_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal microSpendTotal;

    @Column(name = "persona_archetype", length = 100)
    private String personaArchetype;

    @Column(name = "top_category", length = 50)
    private String topCategory;

    @Column(name = "category_totals_json", columnDefinition = "TEXT")
    private String categoryTotalsJson;

    @Column(name = "top_merchants_json", columnDefinition = "TEXT")
    private String topMerchantsJson;

    @Column(name = "granular_archived", nullable = false)
    private boolean granularArchived;

    @Column(name = "archived_at")
    private LocalDateTime archivedAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
