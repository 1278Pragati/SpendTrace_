package com.spendtrace.service.analytics;

import com.spendtrace.dto.analytics.*;
import com.spendtrace.entity.Category;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import com.spendtrace.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SpendTraceAnalyticsEngine {

    private final TransactionRepository transactionRepository;

    private static final BigDecimal SMALL_PURCHASE_THRESHOLD = new BigDecimal("500.00");

    private static final Set<Category> ESSENTIAL_CATEGORIES = EnumSet.of(
            Category.UTILITIES, Category.GROCERIES
    );

    // ==========================================
    // 1. FINANCIAL OVERVIEW METRICS
    // ==========================================
    public FinancialOverviewDto calculateOverview(Long userId, LocalDate startDate, LocalDate endDate) {
        return calculateOverview(userId, startDate, endDate, null);
    }

    public FinancialOverviewDto calculateOverview(Long userId, LocalDate startDate, LocalDate endDate, Long statementId) {
        List<Transaction> txns = fetchScopedTransactions(userId, startDate, endDate, statementId);

        BigDecimal totalIncome = sumAmount(txns, TransactionType.CREDIT);
        BigDecimal totalSpending = sumAmount(txns, TransactionType.DEBIT);
        BigDecimal netCashFlow = totalIncome.subtract(totalSpending);

        double savingsRate = 0.0;
        if (totalIncome.compareTo(BigDecimal.ZERO) > 0) {
            savingsRate = netCashFlow.divide(totalIncome, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).doubleValue();
        }

        long days = computeSpanDays(txns, startDate, endDate, statementId);
        BigDecimal avgDailySpending = totalSpending.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
        BigDecimal projectedMonthlySpend = avgDailySpending.multiply(BigDecimal.valueOf(30)).setScale(2, RoundingMode.HALF_UP);

        long expenseCount = countType(txns, TransactionType.DEBIT);
        BigDecimal avgTxnValue = expenseCount > 0
                ? totalSpending.divide(BigDecimal.valueOf(expenseCount), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        Optional<Transaction> largestTxnOpt = txns.stream()
                .filter(t -> t.getType() == TransactionType.DEBIT)
                .max(Comparator.comparing(Transaction::getAmount));

        double largestImpactPct = 0.0;
        if (largestTxnOpt.isPresent() && totalSpending.compareTo(BigDecimal.ZERO) > 0) {
            largestImpactPct = largestTxnOpt.get().getAmount()
                    .divide(totalSpending, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).doubleValue();
        }

        FinancialOverviewDto.LargestTransactionDto largestDto = largestTxnOpt
                .map(t -> FinancialOverviewDto.LargestTransactionDto.builder()
                        .amount(t.getAmount())
                        .merchant(t.getCleanMerchant() != null ? t.getCleanMerchant() : t.getRawDescription())
                        .date(t.getTransactionDate().toLocalDate().toString())
                        .category(t.getCategory().name())
                        .build())
                .orElse(null);

        long transferCount = txns.stream()
                .filter(t -> t.getCategory() == Category.TRANSFER)
                .count();

        return FinancialOverviewDto.builder()
                .totalIncome(totalIncome)
                .totalSpending(totalSpending)
                .netCashFlow(netCashFlow)
                .savingsRate(savingsRate)
                .avgDailySpending(avgDailySpending)
                .projectedMonthlySpend(projectedMonthlySpend)
                .avgTransactionValue(avgTxnValue)
                .largestTransactionImpactPercent(largestImpactPct)
                .totalTransactions(txns.size())
                .expenseTransactions(expenseCount)
                .incomeTransactions(countType(txns, TransactionType.CREDIT))
                .transferTransactions(transferCount)
                .largestTransaction(largestDto)
                .build();
    }

    // ==========================================
    // 2. CATEGORY ANALYTICS (WITH PERIOD DELTA)
    // ==========================================
    public List<CategoryAnalyticsDto> calculateCategoryAnalytics(Long userId, LocalDate startDate, LocalDate endDate) {
        return calculateCategoryAnalytics(userId, startDate, endDate, null);
    }

    public List<CategoryAnalyticsDto> calculateCategoryAnalytics(Long userId, LocalDate startDate, LocalDate endDate, Long statementId) {
        List<Transaction> currentTxns = fetchScopedTransactions(userId, startDate, endDate, statementId)
                .stream().filter(t -> t.getType() == TransactionType.DEBIT).toList();

        BigDecimal totalSpending = currentTxns.stream()
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Preceding equal-length window for period-over-period momentum (date-range mode only)
        List<Transaction> prevTxns = List.of();
        if (statementId == null && startDate != null && endDate != null) {
            long spanDays = Math.max(1, ChronoUnit.DAYS.between(startDate, endDate) + 1);
            LocalDate prevEnd = startDate.minusDays(1);
            LocalDate prevStart = prevEnd.minusDays(spanDays - 1);
            prevTxns = fetchScopedTransactions(userId, prevStart, prevEnd, null)
                    .stream().filter(t -> t.getType() == TransactionType.DEBIT).toList();
        }

        BigDecimal prevTotalSpending = prevTxns.stream()
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<Category, BigDecimal> prevCatTotals = prevTxns.stream()
                .collect(Collectors.groupingBy(
                        Transaction::getCategory,
                        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
                ));

        Map<Category, List<Transaction>> grouped = currentTxns.stream()
                .collect(Collectors.groupingBy(Transaction::getCategory));

        List<CategoryAnalyticsDto> dtos = new ArrayList<>();

        for (Map.Entry<Category, List<Transaction>> entry : grouped.entrySet()) {
            Category cat = entry.getKey();
            List<Transaction> list = entry.getValue();

            BigDecimal catTotal = list.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            double percentage = totalSpending.compareTo(BigDecimal.ZERO) > 0
                    ? catTotal.divide(totalSpending, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                    : 0.0;

            BigDecimal prevCatTotal = prevCatTotals.getOrDefault(cat, BigDecimal.ZERO);
            double momChangePct = 0.0;
            if (prevCatTotal.compareTo(BigDecimal.ZERO) > 0) {
                momChangePct = catTotal.subtract(prevCatTotal)
                        .divide(prevCatTotal, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100)).doubleValue();
            }

            double prevShare = prevTotalSpending.compareTo(BigDecimal.ZERO) > 0
                    ? prevCatTotal.divide(prevTotalSpending, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                    : 0.0;
            double shareChange = Math.round((percentage - prevShare) * 10.0) / 10.0;

            BigDecimal highest = list.stream().map(Transaction::getAmount).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            BigDecimal avg = catTotal.divide(BigDecimal.valueOf(list.size()), 2, RoundingMode.HALF_UP);

            dtos.add(CategoryAnalyticsDto.builder()
                    .category(cat)
                    .totalAmount(catTotal)
                    .percentageShare(percentage)
                    .transactionCount(list.size())
                    .avgTransactionAmount(avg)
                    .highestTransactionAmount(highest)
                    .monthlyFrequency(list.size())
                    .monthOverMonthChangePercent(momChangePct)
                    .shareChangePercent(shareChange)
                    .build());
        }

        dtos.sort((a, b) -> b.getTotalAmount().compareTo(a.getTotalAmount()));
        return dtos;
    }

    // ==========================================
    // 3. MERCHANT ANALYTICS & CONCENTRATION
    // ==========================================
    public List<MerchantAnalyticsDto> calculateMerchantAnalytics(Long userId, LocalDate startDate, LocalDate endDate, int limit) {
        return calculateMerchantAnalytics(userId, startDate, endDate, limit, null);
    }

    public List<MerchantAnalyticsDto> calculateMerchantAnalytics(Long userId, LocalDate startDate, LocalDate endDate, int limit, Long statementId) {
        List<Transaction> txns = fetchScopedTransactions(userId, startDate, endDate, statementId)
                .stream().filter(t -> t.getType() == TransactionType.DEBIT).toList();

        Map<Category, BigDecimal> categoryTotals = txns.stream()
                .collect(Collectors.groupingBy(
                        Transaction::getCategory,
                        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
                ));

        Map<String, List<Transaction>> merchantMap = txns.stream()
                .filter(t -> t.getCleanMerchant() != null && !t.getCleanMerchant().isBlank())
                .collect(Collectors.groupingBy(Transaction::getCleanMerchant));

        List<MerchantAnalyticsDto> dtos = new ArrayList<>();

        for (Map.Entry<String, List<Transaction>> entry : merchantMap.entrySet()) {
            String merchant = entry.getKey();
            List<Transaction> mTxns = entry.getValue();

            BigDecimal totalSpent = mTxns.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal avgSpent = totalSpent.divide(BigDecimal.valueOf(mTxns.size()), 2, RoundingMode.HALF_UP);

            Category primaryCategory = mTxns.get(0).getCategory();
            BigDecimal catTotal = categoryTotals.getOrDefault(primaryCategory, BigDecimal.ZERO);

            double concentrationShare = 0.0;
            if (catTotal.compareTo(BigDecimal.ZERO) > 0) {
                concentrationShare = totalSpent.divide(catTotal, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100)).doubleValue();
            }

            dtos.add(MerchantAnalyticsDto.builder()
                    .merchantName(merchant)
                    .totalSpent(totalSpent)
                    .transactionCount(mTxns.size())
                    .avgSpent(avgSpent)
                    .categoryConcentrationShare(concentrationShare)
                    .build());
        }

        dtos.sort((a, b) -> b.getTotalSpent().compareTo(a.getTotalSpent()));
        return dtos.stream().limit(limit).toList();
    }

    // ==========================================
    // 4. TIME & WEEKDAY VS WEEKEND ANALYTICS
    // ==========================================
    public TimeAnalyticsDto calculateTimeAnalytics(Long userId, LocalDate startDate, LocalDate endDate) {
        return calculateTimeAnalytics(userId, startDate, endDate, null);
    }

    public TimeAnalyticsDto calculateTimeAnalytics(Long userId, LocalDate startDate, LocalDate endDate, Long statementId) {
        List<Transaction> txns = fetchScopedTransactions(userId, startDate, endDate, statementId)
                .stream().filter(t -> t.getType() == TransactionType.DEBIT).toList();

        BigDecimal weekdayTotal = BigDecimal.ZERO;
        BigDecimal weekendTotal = BigDecimal.ZERO;
        Map<String, BigDecimal> dayOfWeekMap = new HashMap<>();

        boolean timeDataExists = false;
        Map<String, BigDecimal> timeOfDayMap = new HashMap<>();

        for (Transaction t : txns) {
            DayOfWeek dow = t.getTransactionDate().getDayOfWeek();
            BigDecimal amount = t.getAmount();

            dayOfWeekMap.merge(dow.name(), amount, BigDecimal::add);

            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                weekendTotal = weekendTotal.add(amount);
            } else {
                weekdayTotal = weekdayTotal.add(amount);
            }

            if (t.getTransactionDate().getHour() != 0 || t.getTransactionDate().getMinute() != 0) {
                timeDataExists = true;
                int hour = t.getTransactionDate().getHour();

                String slot = "NIGHT";
                if (hour >= 5 && hour < 12) slot = "MORNING";
                else if (hour >= 12 && hour < 17) slot = "AFTERNOON";
                else if (hour >= 17 && hour < 21) slot = "EVENING";

                timeOfDayMap.merge(slot, amount, BigDecimal::add);
            }
        }

        BigDecimal grandTotal = weekdayTotal.add(weekendTotal);
        double weekdayPct = grandTotal.compareTo(BigDecimal.ZERO) > 0
                ? weekdayTotal.divide(grandTotal, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue()
                : 0.0;
        double weekendPct = grandTotal.compareTo(BigDecimal.ZERO) > 0 ? 100.0 - weekdayPct : 0.0;

        double lateNightPct = 0.0;
        if (timeDataExists && grandTotal.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal nightAmount = timeOfDayMap.getOrDefault("NIGHT", BigDecimal.ZERO);
            lateNightPct = nightAmount.divide(grandTotal, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).doubleValue();
        }

        return TimeAnalyticsDto.builder()
                .weekdaySpending(weekdayTotal)
                .weekendSpending(weekendTotal)
                .weekdayPercentage(weekdayPct)
                .weekendPercentage(weekendPct)
                .dayOfWeekSpending(dayOfWeekMap)
                .hasTimestampData(timeDataExists)
                .timeOfDaySpending(timeDataExists ? timeOfDayMap : Collections.emptyMap())
                .lateNightSpendPercentage(lateNightPct)
                .build();
    }

    // ==========================================
    // 5. SPENDTRACE BEHAVIORAL PROFILE & DEEP INSIGHTS
    // ==========================================
    public SpendDnaProfileDto calculateSpendDnaProfile(Long userId, LocalDate startDate, LocalDate endDate) {
        return calculateSpendDnaProfile(userId, startDate, endDate, null);
    }

    public SpendDnaProfileDto calculateSpendDnaProfile(Long userId, LocalDate startDate, LocalDate endDate, Long statementId) {
        List<Transaction> allScoped = fetchScopedTransactions(userId, startDate, endDate, statementId);
        List<Transaction> txns = allScoped.stream()
                .filter(t -> t.getType() == TransactionType.DEBIT)
                .toList();

        BigDecimal totalSpent = txns.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalSpent.compareTo(BigDecimal.ZERO) == 0) {
            return SpendDnaProfileDto.builder()
                    .detectedBehavioralTraits(List.of())
                    .behavioralInsights(List.of())
                    .essentialSpend(BigDecimal.ZERO)
                    .discretionarySpend(BigDecimal.ZERO)
                    .microSpendTotal(BigDecimal.ZERO)
                    .weekendAvgTransaction(BigDecimal.ZERO)
                    .weekdayAvgTransaction(BigDecimal.ZERO)
                    .peakSpendingDayAmount(BigDecimal.ZERO)
                    .build();
        }

        // Weekend vs Weekday behavior
        List<Transaction> weekendTxns = txns.stream()
                .filter(t -> t.getTransactionDate().getDayOfWeek() == DayOfWeek.SATURDAY
                        || t.getTransactionDate().getDayOfWeek() == DayOfWeek.SUNDAY)
                .toList();
        List<Transaction> weekdayTxns = txns.stream()
                .filter(t -> t.getTransactionDate().getDayOfWeek() != DayOfWeek.SATURDAY
                        && t.getTransactionDate().getDayOfWeek() != DayOfWeek.SUNDAY)
                .toList();

        BigDecimal weekendSpent = weekendTxns.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal weekdaySpent = weekdayTxns.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        double weekendIndex = weekendSpent.divide(totalSpent, 4, RoundingMode.HALF_UP).doubleValue();

        BigDecimal weekendAvg = weekendTxns.isEmpty() ? BigDecimal.ZERO
                : weekendSpent.divide(BigDecimal.valueOf(weekendTxns.size()), 2, RoundingMode.HALF_UP);
        BigDecimal weekdayAvg = weekdayTxns.isEmpty() ? BigDecimal.ZERO
                : weekdaySpent.divide(BigDecimal.valueOf(weekdayTxns.size()), 2, RoundingMode.HALF_UP);

        // Peak spending day of week
        Map<DayOfWeek, BigDecimal> dayTotals = txns.stream()
                .collect(Collectors.groupingBy(
                        t -> t.getTransactionDate().getDayOfWeek(),
                        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
                ));
        Map.Entry<DayOfWeek, BigDecimal> peakDayEntry = dayTotals.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElse(null);

        // Essential vs Discretionary split
        BigDecimal essentialSpent = txns.stream()
                .filter(t -> ESSENTIAL_CATEGORIES.contains(t.getCategory()))
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discretionarySpent = totalSpent.subtract(essentialSpent);
        double discretionaryIndex = discretionarySpent.divide(totalSpent, 4, RoundingMode.HALF_UP).doubleValue();

        // Small / micro purchases (<= ₹500)
        List<Transaction> microTxns = txns.stream()
                .filter(t -> t.getAmount().compareTo(SMALL_PURCHASE_THRESHOLD) <= 0)
                .toList();
        BigDecimal microSpendTotal = microTxns.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        double smallPurchaseIdx = txns.isEmpty() ? 0.0 : (double) microTxns.size() / txns.size();

        // Merchant concentration (top 1 and top 3)
        List<BigDecimal> sortedMerchantTotals = txns.stream()
                .filter(t -> t.getCleanMerchant() != null && !t.getCleanMerchant().isBlank())
                .collect(Collectors.groupingBy(
                        Transaction::getCleanMerchant,
                        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
                ))
                .values().stream()
                .sorted(Comparator.reverseOrder())
                .toList();

        BigDecimal topMerchantSpent = sortedMerchantTotals.isEmpty() ? BigDecimal.ZERO : sortedMerchantTotals.get(0);
        BigDecimal top3Spent = sortedMerchantTotals.stream().limit(3).reduce(BigDecimal.ZERO, BigDecimal::add);

        double merchantLoyaltyIdx = topMerchantSpent.divide(totalSpent, 4, RoundingMode.HALF_UP).doubleValue();
        double top3SharePct = top3Spent.divide(totalSpent, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100)).doubleValue();

        // Recurring subscriptions
        BigDecimal recurringSpent = txns.stream()
                .filter(t -> t.getCategory() == Category.SUBSCRIPTION)
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        double recurringExpenseIdx = recurringSpent.divide(totalSpent, 4, RoundingMode.HALF_UP).doubleValue();

        String volatility = classifyVolatility(txns, totalSpent);

        // Behavioral Traits
        List<String> traits = new ArrayList<>();
        if (weekendIndex > 0.40) traits.add("WEEKEND_INDULGER");
        if (discretionaryIndex > 0.65) traits.add("DISCRETIONARY_SPENDER");
        if (smallPurchaseIdx > 0.45) traits.add("MICRO_TRANSACTOR");
        if (recurringExpenseIdx > 0.15) traits.add("SUBSCRIPTION_HEAVY");
        if (top3SharePct > 55.0) traits.add("CONCENTRATED_HABITS");
        if (discretionaryIndex < 0.45) traits.add("ESSENTIALS_FOCUSED");

        // Persona Archetype + Human Summary
        String personaArchetype;
        String personaSummary;
        if (discretionaryIndex < 0.45) {
            personaArchetype = "Essentials Architect";
            personaSummary = "Most of your spending goes toward core utilities and groceries with disciplined discretionary control.";
        } else if (weekendIndex > 0.42) {
            personaArchetype = "Weekend Explorer";
            personaSummary = "Your spending clusters heavily around weekends, driven by dining, travel, or lifestyle outings.";
        } else if (smallPurchaseIdx > 0.45) {
            personaArchetype = "Micro-Habit Spender";
            personaSummary = "Frequent small-ticket purchases quietly accumulate into a noticeable share of monthly outflow.";
        } else if (top3SharePct > 55.0) {
            personaArchetype = "Loyal Routine Spender";
            personaSummary = "Over half of your expenses flow through just three go-to merchants.";
        } else {
            personaArchetype = "Balanced Lifestyle Spender";
            personaSummary = "Your spending is spread evenly across categories and weekdays without extreme concentration.";
        }

        // Quantified Behavioral Evidence Cards
        List<SpendDnaProfileDto.BehavioralInsightDto> insights = buildBehavioralInsights(
                allScoped, txns, totalSpent, essentialSpent, discretionarySpent,
                weekendAvg, weekdayAvg, weekendIndex,
                microTxns.size(), microSpendTotal,
                peakDayEntry, top3SharePct
        );

        return SpendDnaProfileDto.builder()
                .weekendSpendingIndex(weekendIndex)
                .discretionarySpendingIndex(discretionaryIndex)
                .merchantLoyaltyIndex(merchantLoyaltyIdx)
                .smallPurchaseIndex(smallPurchaseIdx)
                .recurringExpenseIndex(recurringExpenseIdx)
                .volatilityClassification(volatility)
                .detectedBehavioralTraits(traits)
                .personaArchetype(personaArchetype)
                .personaSummary(personaSummary)
                .essentialSpend(essentialSpent)
                .discretionarySpend(discretionarySpent)
                .microSpendTotal(microSpendTotal)
                .microSpendCount(microTxns.size())
                .weekendAvgTransaction(weekendAvg)
                .weekdayAvgTransaction(weekdayAvg)
                .peakSpendingDay(peakDayEntry != null ? peakDayEntry.getKey().name() : null)
                .peakSpendingDayAmount(peakDayEntry != null ? peakDayEntry.getValue() : BigDecimal.ZERO)
                .topThreeMerchantsShare(top3SharePct)
                .behavioralInsights(insights)
                .build();
    }

    private List<SpendDnaProfileDto.BehavioralInsightDto> buildBehavioralInsights(
            List<Transaction> allScoped,
            List<Transaction> debitTxns,
            BigDecimal totalSpent,
            BigDecimal essentialSpent,
            BigDecimal discretionarySpent,
            BigDecimal weekendAvg,
            BigDecimal weekdayAvg,
            double weekendIndex,
            int microCount,
            BigDecimal microTotal,
            Map.Entry<DayOfWeek, BigDecimal> peakDayEntry,
            double top3SharePct
    ) {
        List<SpendDnaProfileDto.BehavioralInsightDto> insights = new ArrayList<>();

        // 1. Weekend vs Weekday ticket-size shift
        if (weekendAvg.compareTo(BigDecimal.ZERO) > 0 && weekdayAvg.compareTo(BigDecimal.ZERO) > 0) {
            double ratio = weekendAvg.doubleValue() / weekdayAvg.doubleValue();
            if (ratio >= 1.25) {
                insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                        .title("Weekend Ticket Surge")
                        .metric(String.format("%.1fx higher", ratio))
                        .detail(String.format("Average weekend purchase (₹%,.0f) beats weekdays (₹%,.0f); %.0f%% of spend happens Sat–Sun.",
                                weekendAvg.doubleValue(), weekdayAvg.doubleValue(), weekendIndex * 100))
                        .tone("WARNING")
                        .build());
            } else {
                insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                        .title("Steady Weekend Discipline")
                        .metric(String.format("%.0f%% on weekends", weekendIndex * 100))
                        .detail(String.format("Weekend ticket size (₹%,.0f) stays close to weekdays (₹%,.0f).",
                                weekendAvg.doubleValue(), weekdayAvg.doubleValue()))
                        .tone("POSITIVE")
                        .build());
            }
        }

        // 2. Micro-spend leak (<= ₹500)
        if (microCount > 0) {
            double microShare = microTotal.divide(totalSpent, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).doubleValue();
            insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                    .title("Micro-Spend Footprint")
                    .metric(String.format("%d small txns", microCount))
                    .detail(String.format("Purchases ≤₹500 totaled ₹%,.0f (%.1f%% of spending) across %d impulse/daily taps.",
                            microTotal.doubleValue(), microShare, microCount))
                    .tone(microShare >= 15.0 ? "WARNING" : "NEUTRAL")
                    .build());
        }

        // 3. Essential vs Lifestyle split
        double essShare = essentialSpent.divide(totalSpent, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100)).doubleValue();
        double discShare = 100.0 - essShare;
        insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                .title("Needs vs. Wants Balance")
                .metric(String.format("%.0f%% / %.0f%%", essShare, discShare))
                .detail(String.format("₹%,.0f on essentials (utilities & groceries) vs ₹%,.0f on lifestyle & other.",
                        essentialSpent.doubleValue(), discretionarySpent.doubleValue()))
                .tone(discShare > 70.0 ? "WARNING" : "POSITIVE")
                .build());

        // 4. Peak Day & Merchant Concentration
        if (peakDayEntry != null) {
            String dayLabel = peakDayEntry.getKey().name().substring(0, 1)
                    + peakDayEntry.getKey().name().substring(1).toLowerCase();
            insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                    .title("Peak Spending Day")
                    .metric(dayLabel)
                    .detail(String.format("Highest outflow happens on %ss (₹%,.0f), while top 3 merchants capture %.0f%% of spend.",
                            dayLabel, peakDayEntry.getValue().doubleValue(), top3SharePct))
                    .tone("NEUTRAL")
                    .build());
        }

        // 5. Unclassified shopkeeper ratio
        long otherCount = debitTxns.stream().filter(t -> t.getCategory() == Category.OTHER).count();
        if (otherCount > 0) {
            insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                    .title("Ambiguous Shopkeeper Spends")
                    .metric(otherCount + " unmapped")
                    .detail("Reclassify 'OTHER' shopkeeper UPI names in the table below — SpendTrace learns the rule for future statements.")
                    .tone("NEUTRAL")
                    .build());
        }

        // 6. Savings buffer if income exists
        BigDecimal totalIncome = sumAmount(allScoped, TransactionType.CREDIT);
        if (totalIncome.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal surplus = totalIncome.subtract(totalSpent);
            double rate = surplus.divide(totalIncome, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).doubleValue();
            insights.add(SpendDnaProfileDto.BehavioralInsightDto.builder()
                    .title("Cashflow Retention")
                    .metric(String.format("%.1f%% saved", rate))
                    .detail(surplus.compareTo(BigDecimal.ZERO) >= 0
                            ? String.format("Net surplus of ₹%,.0f retained after all outflows.", surplus.doubleValue())
                            : String.format("Outflows exceeded income by ₹%,.0f in this window.", surplus.abs().doubleValue()))
                    .tone(rate >= 20.0 ? "POSITIVE" : "WARNING")
                    .build());
        }

        return insights;
    }

    private String classifyVolatility(List<Transaction> txns, BigDecimal totalSpent) {
        if (txns.size() < 2) return "LOW";
        double mean = totalSpent.doubleValue() / txns.size();
        if (mean <= 0) return "LOW";
        double variance = txns.stream()
                .mapToDouble(t -> Math.pow(t.getAmount().doubleValue() - mean, 2))
                .average()
                .orElse(0.0);
        double cv = Math.sqrt(variance) / mean;
        if (cv < 0.5) return "LOW";
        if (cv < 1.2) return "MODERATE";
        return "HIGH";
    }

    private List<Transaction> fetchScopedTransactions(Long userId, LocalDate startDate, LocalDate endDate, Long statementId) {
        if (statementId != null) {
            return transactionRepository.findByUserIdAndStatementId(userId, statementId);
        }
        if (startDate == null || endDate == null) {
            return transactionRepository.findByUserId(userId);
        }
        java.time.LocalDateTime start = startDate.atStartOfDay();
        java.time.LocalDateTime end = endDate.atTime(23, 59, 59, 999999999);
        return transactionRepository.findByUserIdAndTransactionDateBetween(userId, start, end);
    }

    private long computeSpanDays(List<Transaction> txns, LocalDate startDate, LocalDate endDate, Long statementId) {
        if (statementId == null && startDate != null && endDate != null) {
            return Math.max(1, ChronoUnit.DAYS.between(startDate, endDate) + 1);
        }
        LocalDate min = null;
        LocalDate max = null;
        for (Transaction t : txns) {
            if (t.getTransactionDate() != null) {
                LocalDate d = t.getTransactionDate().toLocalDate();
                if (min == null || d.isBefore(min)) min = d;
                if (max == null || d.isAfter(max)) max = d;
            }
        }
        if (min == null || max == null) return 1;
        return Math.max(1, ChronoUnit.DAYS.between(min, max) + 1);
    }

    private BigDecimal sumAmount(List<Transaction> list, TransactionType type) {
        return list.stream()
                .filter(t -> t.getType() == type)
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private long countType(List<Transaction> list, TransactionType type) {
        return list.stream().filter(t -> t.getType() == type).count();
    }
}
