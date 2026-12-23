package com.spendtrace.service.analytics;

import com.spendtrace.entity.Category;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import com.spendtrace.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubscriptionDetectorServiceTest {

    @Mock
    private TransactionRepository transactionRepository;

    private SubscriptionDetectorService detectorService;

    @BeforeEach
    void setUp() {
        detectorService = new SubscriptionDetectorService(transactionRepository, 0.10);
    }

    @Test
    @DisplayName("True positive: Monthly DEBIT transactions with consistent amounts within 10% tolerance are detected")
    void testDetectsTruePositiveMonthlyDebitSubscription() {
        List<Transaction> txns = List.of(
                txn("Netflix", "649.00", TransactionType.DEBIT, LocalDateTime.of(2026, 10, 9, 0, 0)),
                txn("Netflix", "649.00", TransactionType.DEBIT, LocalDateTime.of(2026, 11, 8, 0, 0)),
                txn("Cloud Backup", "100.00", TransactionType.DEBIT, LocalDateTime.of(2026, 10, 1, 0, 0)),
                txn("Cloud Backup", "108.00", TransactionType.DEBIT, LocalDateTime.of(2026, 11, 1, 0, 0))
        );
        when(transactionRepository.findByUserId(1L)).thenReturn(txns);

        List<SubscriptionDetectorService.SubscriptionInsight> result = detectorService.detectSubscriptions(1L);

        assertEquals(2, result.size());
        assertTrue(result.stream().anyMatch(s -> s.getMerchant().equals("Netflix")
                && s.getCadence().equals("MONTHLY")
                && s.getAverageAmount().compareTo(new BigDecimal("649.00")) == 0));
        assertTrue(result.stream().anyMatch(s -> s.getMerchant().equals("Cloud Backup")
                && s.getCadence().equals("MONTHLY")));
    }

    @Test
    @DisplayName("False positive: Monthly DEBIT transactions with widely varying amounts are rejected")
    void testRejectsVaryingAmountsFalsePositive() {
        List<Transaction> txns = List.of(
                txn("Swiggy", "250.00", TransactionType.DEBIT, LocalDateTime.of(2026, 10, 5, 0, 0)),
                txn("Swiggy", "1800.00", TransactionType.DEBIT, LocalDateTime.of(2026, 11, 4, 0, 0))
        );
        when(transactionRepository.findByUserId(1L)).thenReturn(txns);

        List<SubscriptionDetectorService.SubscriptionInsight> result = detectorService.detectSubscriptions(1L);

        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("False positive: Recurring CREDIT deposits (e.g. salary) are excluded")
    void testRejectsRecurringCreditTransactions() {
        List<Transaction> txns = List.of(
                txn("Employer Salary", "75000.00", TransactionType.CREDIT, LocalDateTime.of(2026, 10, 1, 0, 0)),
                txn("Employer Salary", "75000.00", TransactionType.CREDIT, LocalDateTime.of(2026, 11, 1, 0, 0))
        );
        when(transactionRepository.findByUserId(1L)).thenReturn(txns);

        List<SubscriptionDetectorService.SubscriptionInsight> result = detectorService.detectSubscriptions(1L);

        assertTrue(result.isEmpty());
    }

    private Transaction txn(String merchant, String amount, TransactionType type, LocalDateTime date) {
        return Transaction.builder()
                .cleanMerchant(merchant)
                .rawDescription(merchant)
                .amount(new BigDecimal(amount))
                .type(type)
                .category(type == TransactionType.CREDIT ? Category.INCOME : Category.SUBSCRIPTION)
                .transactionDate(date)
                .build();
    }
}
