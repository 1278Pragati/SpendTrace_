package com.spendtrace.service.analytics;

import com.spendtrace.dto.analytics.*;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpendTraceAnalyticsEngineTest {

    @Mock
    private TransactionRepository transactionRepository;

    private SpendTraceAnalyticsEngine analyticsEngine;

    private List<Transaction> sampleTransactions;

    @BeforeEach
    void setUp() {
        analyticsEngine = new SpendTraceAnalyticsEngine(transactionRepository);

        Transaction t1 = Transaction.builder()
                .id(1L)
                .transactionDate(LocalDateTime.of(2026, 1, 5, 10, 0))
                .rawDescription("EMPLOYER SALARY")
                .cleanMerchant("Employer Salary")
                .amount(new BigDecimal("50000.00"))
                .type(TransactionType.CREDIT)
                .category(Category.INCOME)
                .build();

        Transaction t2 = Transaction.builder()
                .id(2L)
                .transactionDate(LocalDateTime.of(2026, 1, 10, 13, 0))
                .rawDescription("SWIGGY FOOD ORDER")
                .cleanMerchant("Swiggy")
                .amount(new BigDecimal("500.00"))
                .type(TransactionType.DEBIT)
                .category(Category.DINING)
                .build();

        Transaction t3 = Transaction.builder()
                .id(3L)
                .transactionDate(LocalDateTime.of(2026, 1, 15, 18, 0))
                .rawDescription("AMAZON SHOPPING")
                .cleanMerchant("Amazon")
                .amount(new BigDecimal("1500.00"))
                .type(TransactionType.DEBIT)
                .category(Category.SHOPPING)
                .build();

        Transaction t4 = Transaction.builder()
                .id(4L)
                .transactionDate(LocalDateTime.of(2026, 1, 20, 21, 0)) // Saturday
                .rawDescription("UBER TRIP")
                .cleanMerchant("Uber")
                .amount(new BigDecimal("3000.00"))
                .type(TransactionType.DEBIT)
                .category(Category.TRAVEL)
                .build();

        sampleTransactions = List.of(t1, t2, t3, t4);
    }

    @Test
    @DisplayName("calculateOverview: Accurately calculates total income, spending, net cashflow, and largest transaction")
    void testCalculateOverview() {
        when(transactionRepository.findByUserIdAndTransactionDateBetween(eq(1L), any(), any()))
                .thenReturn(sampleTransactions);

        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);

        FinancialOverviewDto overview = analyticsEngine.calculateOverview(1L, start, end);

        assertNotNull(overview);
        assertEquals(new BigDecimal("50000.00"), overview.getTotalIncome());
        assertEquals(new BigDecimal("5000.00"), overview.getTotalSpending());
        assertEquals(new BigDecimal("45000.00"), overview.getNetCashFlow());
        assertEquals(90.0, overview.getSavingsRate());
        assertEquals(4, overview.getTotalTransactions());
        assertEquals(3, overview.getExpenseTransactions());
        assertEquals(1, overview.getIncomeTransactions());

        assertNotNull(overview.getLargestTransaction());
        assertEquals(new BigDecimal("3000.00"), overview.getLargestTransaction().getAmount());
        assertEquals("Uber", overview.getLargestTransaction().getMerchant());
    }

    @Test
    @DisplayName("calculateCategoryAnalytics: Aggregates category totals and calculates exact percentage shares")
    void testCalculateCategoryAnalytics() {
        when(transactionRepository.findByUserIdAndTransactionDateBetween(eq(1L), any(), any()))
                .thenReturn(sampleTransactions);

        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);

        List<CategoryAnalyticsDto> categories = analyticsEngine.calculateCategoryAnalytics(1L, start, end);

        assertNotNull(categories);
        assertEquals(3, categories.size());

        // Sorted descending by totalAmount: TRAVEL (3000), SHOPPING (1500), DINING (500)
        assertEquals(Category.TRAVEL, categories.get(0).getCategory());
        assertEquals(new BigDecimal("3000.00"), categories.get(0).getTotalAmount());
        assertEquals(60.0, categories.get(0).getPercentageShare());

        assertEquals(Category.SHOPPING, categories.get(1).getCategory());
        assertEquals(new BigDecimal("1500.00"), categories.get(1).getTotalAmount());
        assertEquals(30.0, categories.get(1).getPercentageShare());

        assertEquals(Category.DINING, categories.get(2).getCategory());
        assertEquals(new BigDecimal("500.00"), categories.get(2).getTotalAmount());
        assertEquals(10.0, categories.get(2).getPercentageShare());
    }

    @Test
    @DisplayName("calculateMerchantAnalytics: Groups spend by merchant and applies limit threshold")
    void testCalculateMerchantAnalytics() {
        when(transactionRepository.findByUserIdAndTransactionDateBetween(eq(1L), any(), any()))
                .thenReturn(sampleTransactions);

        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);

        List<MerchantAnalyticsDto> merchants = analyticsEngine.calculateMerchantAnalytics(1L, start, end, 2);

        assertNotNull(merchants);
        assertEquals(2, merchants.size());
        assertEquals("Uber", merchants.get(0).getMerchantName());
        assertEquals(new BigDecimal("3000.00"), merchants.get(0).getTotalSpent());

        assertEquals("Amazon", merchants.get(1).getMerchantName());
        assertEquals(new BigDecimal("1500.00"), merchants.get(1).getTotalSpent());
    }

    @Test
    @DisplayName("calculateSpendDnaProfile: Calculates behavioral indices and detects spending traits")
    void testCalculateSpendDnaProfile() {
        when(transactionRepository.findByUserIdAndTransactionDateBetween(eq(1L), any(), any()))
                .thenReturn(sampleTransactions);

        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);

        SpendDnaProfileDto profile = analyticsEngine.calculateSpendDnaProfile(1L, start, end);

        assertNotNull(profile);
        assertTrue(profile.getDiscretionarySpendingIndex() > 0);
        assertTrue(profile.getMerchantLoyaltyIndex() > 0);
        assertNotNull(profile.getVolatilityClassification());
        assertNotNull(profile.getDetectedBehavioralTraits());
    }
}
