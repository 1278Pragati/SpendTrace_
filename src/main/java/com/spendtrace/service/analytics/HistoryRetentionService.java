package com.spendtrace.service.analytics;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spendtrace.dto.analytics.HistoryTimelineDto;
import com.spendtrace.entity.*;
import com.spendtrace.repository.MonthlyBehavioralSummaryRepository;
import com.spendtrace.repository.TransactionRepository;
import com.spendtrace.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HistoryRetentionService {

    public static final int DEFAULT_HOT_RETENTION_DAYS = 180;
    private static final BigDecimal MICRO_SPEND_THRESHOLD = new BigDecimal("500.00");
    private static final Set<Category> ESSENTIAL_CATEGORIES = EnumSet.of(Category.UTILITIES, Category.GROCERIES);

    private final TransactionRepository transactionRepository;
    private final MonthlyBehavioralSummaryRepository summaryRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    /**
     * Nightly retention job: summarizes and archives granular transactions older than 180 days.
     */
    @Scheduled(cron = "0 0 3 * * ?")
    @Transactional
    public void scheduledRollupAndArchive() {
        List<User> users = userRepository.findAll();
        for (User user : users) {
            try {
                archiveOlderTransactions(user.getId(), DEFAULT_HOT_RETENTION_DAYS);
            } catch (Exception e) {
                log.warn("Retention job failed for user {}: {}", user.getId(), e.getMessage());
            }
        }
    }

    /**
     * Refreshes non-archived monthly behavioral summaries from active granular transactions.
     */
    @Transactional
    public void syncActiveMonthlySummaries(Long userId) {
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) return;

        List<Transaction> activeTxns = transactionRepository.findByUserId(userId);
        Map<YearMonth, List<Transaction>> byMonth = activeTxns.stream()
                .filter(t -> t.getTransactionDate() != null)
                .collect(Collectors.groupingBy(t -> YearMonth.from(t.getTransactionDate())));

        List<MonthlyBehavioralSummary> existing = summaryRepository.findByUserIdOrderBySummaryYearDescSummaryMonthDesc(userId);
        for (MonthlyBehavioralSummary s : existing) {
            if (!s.isGranularArchived() && !byMonth.containsKey(YearMonth.of(s.getSummaryYear(), s.getSummaryMonth()))) {
                summaryRepository.delete(s);
            }
        }

        for (Map.Entry<YearMonth, List<Transaction>> entry : byMonth.entrySet()) {
            upsertSummary(user, entry.getKey(), entry.getValue(), false);
        }
    }

    /**
     * Rolls up granular transactions older than retentionDays into monthly_behavioral_summaries
     * and purges those aged-out granular rows to preserve privacy and keep hot queries fast.
     */
    @Transactional
    public int archiveOlderTransactions(Long userId, int retentionDays) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));

        int effectiveDays = Math.max(30, retentionDays);
        LocalDate cutoffDate = LocalDate.now().minusDays(effectiveDays);
        LocalDateTime cutoffDateTime = cutoffDate.atStartOfDay();

        List<Transaction> oldTxns = transactionRepository.findByUserIdAndTransactionDateBefore(userId, cutoffDateTime);
        if (oldTxns.isEmpty()) {
            return 0;
        }

        Map<YearMonth, List<Transaction>> byMonth = oldTxns.stream()
                .collect(Collectors.groupingBy(t -> YearMonth.from(t.getTransactionDate())));

        for (Map.Entry<YearMonth, List<Transaction>> entry : byMonth.entrySet()) {
            upsertSummary(user, entry.getKey(), entry.getValue(), true);
        }

        transactionRepository.deleteAll(oldTxns);
        log.info("Archived {} transactions older than {} into monthly summaries for user {}",
                oldTxns.size(), cutoffDate, userId);
        return oldTxns.size();
    }

    @Transactional(readOnly = true)
    public HistoryTimelineDto getHistoryTimeline(Long userId) {
        List<Transaction> activeTxns = transactionRepository.findByUserId(userId);
        List<MonthlyBehavioralSummary> persisted = summaryRepository.findByUserIdOrderBySummaryYearDescSummaryMonthDesc(userId);

        Map<YearMonth, MonthlyBehavioralSummary> archivedMap = persisted.stream()
                .filter(MonthlyBehavioralSummary::isGranularArchived)
                .collect(Collectors.toMap(
                        s -> YearMonth.of(s.getSummaryYear(), s.getSummaryMonth()),
                        s -> s,
                        (a, b) -> a
                ));

        Map<YearMonth, List<Transaction>> activeByMonth = activeTxns.stream()
                .filter(t -> t.getTransactionDate() != null)
                .collect(Collectors.groupingBy(t -> YearMonth.from(t.getTransactionDate())));

        Set<YearMonth> allMonths = new TreeSet<>(Comparator.reverseOrder());
        allMonths.addAll(archivedMap.keySet());
        allMonths.addAll(activeByMonth.keySet());

        List<HistoryTimelineDto.MonthlySummaryItemDto> items = new ArrayList<>();
        for (YearMonth ym : allMonths) {
            if (activeByMonth.containsKey(ym)) {
                items.add(buildItemFromTransactions(ym, activeByMonth.get(ym)));
            } else {
                items.add(toDto(archivedMap.get(ym)));
            }
        }

        LocalDate oldestActive = activeTxns.stream()
                .map(Transaction::getTransactionDate)
                .filter(Objects::nonNull)
                .map(LocalDateTime::toLocalDate)
                .min(LocalDate::compareTo)
                .orElse(null);

        return HistoryTimelineDto.builder()
                .hotRetentionDays(DEFAULT_HOT_RETENTION_DAYS)
                .archiveCutoffDate(LocalDate.now().minusDays(DEFAULT_HOT_RETENTION_DAYS))
                .activeGranularTransactions(activeTxns.size())
                .archivedMonthsCount(archivedMap.size())
                .oldestActiveTransactionDate(oldestActive)
                .months(items)
                .build();
    }

    private void upsertSummary(User user, YearMonth ym, List<Transaction> txns, boolean markArchived) {
        MonthlyBehavioralSummary summary = summaryRepository
                .findByUserIdAndSummaryYearAndSummaryMonth(user.getId(), ym.getYear(), ym.getMonthValue())
                .orElseGet(() -> MonthlyBehavioralSummary.builder()
                        .user(user)
                        .summaryYear(ym.getYear())
                        .summaryMonth(ym.getMonthValue())
                        .build());

        HistoryTimelineDto.MonthlySummaryItemDto computed = buildItemFromTransactions(ym, txns);

        // If merging archived batches into an already-archived month, accumulate cleanly
        if (markArchived && summary.isGranularArchived() && summary.getId() != null) {
            BigDecimal newIncome = summary.getTotalIncome().add(computed.getTotalIncome());
            BigDecimal newSpend = summary.getTotalSpending().add(computed.getTotalSpending());
            BigDecimal net = newIncome.subtract(newSpend);
            double rate = newIncome.compareTo(BigDecimal.ZERO) > 0
                    ? net.divide(newIncome, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                    : 0.0;
            summary.setTransactionCount(summary.getTransactionCount() + computed.getTransactionCount());
            summary.setTotalIncome(newIncome);
            summary.setTotalSpending(newSpend);
            summary.setNetCashFlow(net);
            summary.setSavingsRate(rate);
        } else {
            summary.setTransactionCount(computed.getTransactionCount());
            summary.setTotalIncome(computed.getTotalIncome());
            summary.setTotalSpending(computed.getTotalSpending());
            summary.setNetCashFlow(computed.getNetCashFlow());
            summary.setSavingsRate(computed.getSavingsRate());
            summary.setWeekendSpending(txns.stream()
                    .filter(t -> t.getType() == TransactionType.DEBIT)
                    .filter(t -> t.getTransactionDate().getDayOfWeek() == DayOfWeek.SATURDAY
                            || t.getTransactionDate().getDayOfWeek() == DayOfWeek.SUNDAY)
                    .map(Transaction::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            summary.setEssentialSpending(txns.stream()
                    .filter(t -> t.getType() == TransactionType.DEBIT && ESSENTIAL_CATEGORIES.contains(t.getCategory()))
                    .map(Transaction::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            summary.setDiscretionarySpending(computed.getTotalSpending().subtract(summary.getEssentialSpending()));
            summary.setMicroSpendTotal(computed.getMicroSpendTotal());
            summary.setPersonaArchetype(computed.getPersonaArchetype());
            summary.setTopCategory(computed.getTopCategory());
            summary.setCategoryTotalsJson(writeJson(computed.getCategoryTotals()));
            summary.setTopMerchantsJson(writeJson(topMerchantsMap(txns)));
        }

        if (markArchived) {
            summary.setGranularArchived(true);
            summary.setArchivedAt(LocalDateTime.now());
        }
        summary.setUpdatedAt(LocalDateTime.now());
        summaryRepository.save(summary);
    }

    private HistoryTimelineDto.MonthlySummaryItemDto buildItemFromTransactions(YearMonth ym, List<Transaction> txns) {
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal spending = BigDecimal.ZERO;
        BigDecimal weekend = BigDecimal.ZERO;
        BigDecimal essential = BigDecimal.ZERO;
        BigDecimal microTotal = BigDecimal.ZERO;
        int microCount = 0;
        int debitCount = 0;

        Map<String, BigDecimal> catTotals = new LinkedHashMap<>();

        for (Transaction t : txns) {
            if (t.getType() == TransactionType.CREDIT) {
                income = income.add(t.getAmount());
            } else if (t.getType() == TransactionType.DEBIT) {
                debitCount++;
                spending = spending.add(t.getAmount());
                DayOfWeek dow = t.getTransactionDate().getDayOfWeek();
                if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                    weekend = weekend.add(t.getAmount());
                }
                if (ESSENTIAL_CATEGORIES.contains(t.getCategory())) {
                    essential = essential.add(t.getAmount());
                }
                if (t.getAmount().compareTo(MICRO_SPEND_THRESHOLD) <= 0) {
                    microTotal = microTotal.add(t.getAmount());
                    microCount++;
                }
                catTotals.merge(t.getCategory().name(), t.getAmount(), BigDecimal::add);
            }
        }

        BigDecimal net = income.subtract(spending);
        double savingsRate = income.compareTo(BigDecimal.ZERO) > 0
                ? net.divide(income, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                : 0.0;
        double weekendPct = spending.compareTo(BigDecimal.ZERO) > 0
                ? weekend.divide(spending, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                : 0.0;
        double essentialPct = spending.compareTo(BigDecimal.ZERO) > 0
                ? essential.divide(spending, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                : 0.0;

        String topCategory = catTotals.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("NONE");

        double discShare = 100.0 - essentialPct;
        double microRate = debitCount > 0 ? (double) microCount / debitCount : 0.0;
        String archetype = discShare < 45.0 ? "Essentials Architect"
                : weekendPct > 42.0 ? "Weekend Explorer"
                : microRate > 0.45 ? "Micro-Habit Spender"
                : "Balanced Lifestyle Spender";

        return HistoryTimelineDto.MonthlySummaryItemDto.builder()
                .year(ym.getYear())
                .month(ym.getMonthValue())
                .label(ym.toString())
                .transactionCount(txns.size())
                .totalIncome(income)
                .totalSpending(spending)
                .netCashFlow(net)
                .savingsRate(savingsRate)
                .weekendSharePercent(weekendPct)
                .essentialSharePercent(essentialPct)
                .microSpendTotal(microTotal)
                .personaArchetype(archetype)
                .topCategory(topCategory)
                .categoryTotals(catTotals)
                .granularArchived(false)
                .build();
    }

    private HistoryTimelineDto.MonthlySummaryItemDto toDto(MonthlyBehavioralSummary s) {
        double weekendPct = s.getTotalSpending().compareTo(BigDecimal.ZERO) > 0
                ? s.getWeekendSpending().divide(s.getTotalSpending(), 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100)).doubleValue()
                : 0.0;
        double essentialPct = s.getTotalSpending().compareTo(BigDecimal.ZERO) > 0
                ? s.getEssentialSpending().divide(s.getTotalSpending(), 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100)).doubleValue()
                : 0.0;

        return HistoryTimelineDto.MonthlySummaryItemDto.builder()
                .year(s.getSummaryYear())
                .month(s.getSummaryMonth())
                .label(String.format("%04d-%02d", s.getSummaryYear(), s.getSummaryMonth()))
                .transactionCount(s.getTransactionCount())
                .totalIncome(s.getTotalIncome())
                .totalSpending(s.getTotalSpending())
                .netCashFlow(s.getNetCashFlow())
                .savingsRate(s.getSavingsRate())
                .weekendSharePercent(weekendPct)
                .essentialSharePercent(essentialPct)
                .microSpendTotal(s.getMicroSpendTotal())
                .personaArchetype(s.getPersonaArchetype())
                .topCategory(s.getTopCategory())
                .categoryTotals(readCategoryMap(s.getCategoryTotalsJson()))
                .granularArchived(s.isGranularArchived())
                .build();
    }

    private Map<String, BigDecimal> topMerchantsMap(List<Transaction> txns) {
        return txns.stream()
                .filter(t -> t.getType() == TransactionType.DEBIT && t.getCleanMerchant() != null)
                .collect(Collectors.groupingBy(
                        Transaction::getCleanMerchant,
                        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
                ))
                .entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                .limit(5)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Map<String, BigDecimal> readCategoryMap(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }
}
