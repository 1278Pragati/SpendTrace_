package com.spendtrace.repository;

import com.spendtrace.entity.MonthlyBehavioralSummary;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MonthlyBehavioralSummaryRepository extends JpaRepository<MonthlyBehavioralSummary, Long> {
    Optional<MonthlyBehavioralSummary> findByUserIdAndSummaryYearAndSummaryMonth(Long userId, int summaryYear, int summaryMonth);
    List<MonthlyBehavioralSummary> findByUserIdOrderBySummaryYearDescSummaryMonthDesc(Long userId);
    long countByUserIdAndGranularArchivedTrue(Long userId);
}
