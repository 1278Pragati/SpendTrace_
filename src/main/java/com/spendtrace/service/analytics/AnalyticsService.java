package com.spendtrace.service.analytics;

import com.spendtrace.dto.CategorySummaryDto;
import com.spendtrace.dto.MonthlyCashflowDto;
import com.spendtrace.entity.Category;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import com.spendtrace.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final TransactionRepository transactionRepository;
    private final SubscriptionDetectorService subscriptionDetectorService;

    public List<CategorySummaryDto> getCategoryBreakdown(Long userId) {
        List<Transaction> userTransactions = transactionRepository.findByUserId(userId);

        BigDecimal totalDebit = userTransactions.stream()
                .filter(t -> t.getType() == TransactionType.DEBIT)
                .map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalDebit.compareTo(BigDecimal.ZERO) == 0) {
            return Collections.emptyList();
        }

        Map<Category, BigDecimal> grouped = userTransactions.stream()
                .filter(t -> t.getType() == TransactionType.DEBIT)
                .collect(Collectors.groupingBy(
                        Transaction::getCategory,
                        Collectors.reducing(BigDecimal.ZERO, Transaction::getAmount, BigDecimal::add)
                ));

        List<CategorySummaryDto> result = new ArrayList<>();
        for (Map.Entry<Category, BigDecimal> entry : grouped.entrySet()) {
            double pct = entry.getValue()
                    .divide(totalDebit, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .doubleValue();

            result.add(new CategorySummaryDto(entry.getKey(), entry.getValue(), pct));
        }

        result.sort((a, b) -> b.getTotalAmount().compareTo(a.getTotalAmount()));
        return result;
    }

    public MonthlyCashflowDto getMonthlyCashflow(Long userId, int month, int year) {
        List<Transaction> userTransactions = transactionRepository.findByUserId(userId);

        BigDecimal income = BigDecimal.ZERO;
        BigDecimal expense = BigDecimal.ZERO;

        for (Transaction t : userTransactions) {
            if (t.getTransactionDate().getMonthValue() == month && t.getTransactionDate().getYear() == year) {
                if (t.getType() == TransactionType.CREDIT) {
                    income = income.add(t.getAmount());
                } else if (t.getType() == TransactionType.DEBIT) {
                    expense = expense.add(t.getAmount());
                }
            }
        }

        BigDecimal netSavings = income.subtract(expense);
        return new MonthlyCashflowDto(month, year, income, expense, netSavings);
    }

    public List<SubscriptionDetectorService.SubscriptionInsight> getSubscriptions(Long userId) {
        return subscriptionDetectorService.detectSubscriptions(userId);
    }

    public List<SubscriptionDetectorService.SubscriptionInsight> getSubscriptions(Long userId, Long statementId) {
        return subscriptionDetectorService.detectSubscriptions(userId, statementId);
    }
}