package com.spendtrace.service.analytics;

import com.spendtrace.entity.Transaction;
import com.spendtrace.repository.TransactionRepository;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SubscriptionDetectorService {

    private final TransactionRepository transactionRepository;

    @Getter
    @AllArgsConstructor
    public static class SubscriptionInsight {
        private final String merchant;
        private final BigDecimal averageAmount;
        private final String cadence; // "MONTHLY" or "YEARLY"
        private final int totalOccurrences;
    }

    public List<SubscriptionInsight> detectSubscriptions(Long userId) {
        return detectSubscriptions(userId, null);
    }

    public List<SubscriptionInsight> detectSubscriptions(Long userId, Long statementId) {
        List<Transaction> userTransactions = statementId != null
                ? transactionRepository.findByUserIdAndStatementId(userId, statementId)
                : transactionRepository.findByUserId(userId);

        // Group transactions by clean merchant name
        Map<String, List<Transaction>> groupedByMerchant = userTransactions.stream()
                .filter(t -> t.getCleanMerchant() != null && !t.getCleanMerchant().isBlank())
                .collect(Collectors.groupingBy(Transaction::getCleanMerchant));

        List<SubscriptionInsight> detectedSubscriptions = new ArrayList<>();

        for (Map.Entry<String, List<Transaction>> entry : groupedByMerchant.entrySet()) {
            String merchant = entry.getKey();
            List<Transaction> merchantTxns = entry.getValue();

            // Needs at least 2 transactions to determine a recurring pattern
            if (merchantTxns.size() < 2) continue;

            // Sort by date ascending
            merchantTxns.sort(Comparator.comparing(Transaction::getTransactionDate));

            if (isMonthlySubscription(merchantTxns)) {
                BigDecimal avgAmount = calculateAverageAmount(merchantTxns);
                detectedSubscriptions.add(new SubscriptionInsight(merchant, avgAmount, "MONTHLY", merchantTxns.size()));
            } else if (isYearlySubscription(merchantTxns)) {
                BigDecimal avgAmount = calculateAverageAmount(merchantTxns);
                detectedSubscriptions.add(new SubscriptionInsight(merchant, avgAmount, "YEARLY", merchantTxns.size()));
            }
        }

        return detectedSubscriptions;
    }

    private boolean isMonthlySubscription(List<Transaction> txns) {
        for (int i = 0; i < txns.size() - 1; i++) {
            long daysBetween = ChronoUnit.DAYS.between(
                    txns.get(i).getTransactionDate().toLocalDate(),
                    txns.get(i + 1).getTransactionDate().toLocalDate()
            );
            // Check if gap is roughly 1 month (27 to 33 days)
            if (daysBetween < 27 || daysBetween > 33) {
                return false;
            }
        }
        return true;
    }

    private boolean isYearlySubscription(List<Transaction> txns) {
        for (int i = 0; i < txns.size() - 1; i++) {
            long daysBetween = ChronoUnit.DAYS.between(
                    txns.get(i).getTransactionDate().toLocalDate(),
                    txns.get(i + 1).getTransactionDate().toLocalDate()
            );
            // Check if gap is roughly 1 year (350 to 380 days)
            if (daysBetween < 350 || daysBetween > 380) {
                return false;
            }
        }
        return true;
    }

    private BigDecimal calculateAverageAmount(List<Transaction> txns) {
        BigDecimal total = txns.stream()
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(txns.size()), 2, BigDecimal.ROUND_HALF_UP);
    }
}