package com.spendtrace.controller;

import com.spendtrace.dto.CategorySummaryDto;
import com.spendtrace.dto.MonthlyCashflowDto;
import com.spendtrace.dto.analytics.*;
import com.spendtrace.service.analytics.AnalyticsService;
import com.spendtrace.service.analytics.HistoryRetentionService;
import com.spendtrace.service.analytics.SpendTraceAnalyticsEngine;
import com.spendtrace.service.analytics.SubscriptionDetectorService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final SpendTraceAnalyticsEngine analyticsEngine;
    private final AnalyticsService analyticsService;
    private final HistoryRetentionService historyRetentionService;

    // 1. Financial Overview (supports date range, full cumulative history, or single statementId)
    @GetMapping("/overview")
    public ResponseEntity<FinancialOverviewDto> getOverview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsEngine.calculateOverview(userId, startDate, endDate, statementId));
    }

    // 2. Category Analytics
    @GetMapping("/categories")
    public ResponseEntity<List<CategoryAnalyticsDto>> getCategoryAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsEngine.calculateCategoryAnalytics(userId, startDate, endDate, statementId));
    }

    // 3. Merchant Analytics & Concentration
    @GetMapping("/merchants")
    public ResponseEntity<List<MerchantAnalyticsDto>> getMerchantAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsEngine.calculateMerchantAnalytics(userId, startDate, endDate, limit, statementId));
    }

    // 4. Time & Weekday vs Weekend
    @GetMapping("/time-analysis")
    public ResponseEntity<TimeAnalyticsDto> getTimeAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsEngine.calculateTimeAnalytics(userId, startDate, endDate, statementId));
    }

    // 5. SpendTrace Profile & Derived Behavioral Indices
    @GetMapping("/profile")
    public ResponseEntity<SpendDnaProfileDto> getSpendDnaProfile(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsEngine.calculateSpendDnaProfile(userId, startDate, endDate, statementId));
    }

    // 6. Detected Subscriptions Endpoint
    @GetMapping("/subscriptions")
    public ResponseEntity<List<SubscriptionDetectorService.SubscriptionInsight>> getSubscriptions(
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsService.getSubscriptions(userId, statementId));
    }

    // 7. Overall Category Summary Breakdown
    @GetMapping("/category-breakdown")
    public ResponseEntity<List<CategorySummaryDto>> getCategoryBreakdown(
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsService.getCategoryBreakdown(userId));
    }

    // 8. Monthly Cashflow Summary
    @GetMapping("/monthly-cashflow")
    public ResponseEntity<MonthlyCashflowDto> getMonthlyCashflow(
            @RequestParam int month,
            @RequestParam int year,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(analyticsService.getMonthlyCashflow(userId, month, year));
    }

    // 9. Historical Monthly Behavioral Timeline & Retention Policy Status
    @GetMapping("/history-timeline")
    public ResponseEntity<HistoryTimelineDto> getHistoryTimeline(Authentication authentication) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(historyRetentionService.getHistoryTimeline(userId));
    }

    // 10. Trigger Rollup & Archive of Transactions Older Than Retention Cutoff
    @PostMapping("/retention/archive")
    public ResponseEntity<Map<String, Integer>> archiveOldTransactions(
            @RequestParam(defaultValue = "180") int retentionDays,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        int archivedCount = historyRetentionService.archiveOlderTransactions(userId, retentionDays);
        return ResponseEntity.ok(Map.of("archivedTransactions", archivedCount, "retentionDays", retentionDays));
    }
}
