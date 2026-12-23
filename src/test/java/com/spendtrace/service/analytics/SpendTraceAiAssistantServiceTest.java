package com.spendtrace.service.analytics;

import com.spendtrace.dto.analytics.*;
import com.spendtrace.entity.Category;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpendTraceAiAssistantServiceTest {

    @Mock
    private ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;

    @Mock
    private ChatClient.Builder chatClientBuilder;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private ChatClient chatClient;

    @Mock
    private SpendTraceAnalyticsEngine analyticsEngine;

    @Mock
    private HistoryRetentionService historyRetentionService;

    @Mock
    private FinancialRagService financialRagService;

    private SpendTraceAiAssistantService service;

    @BeforeEach
    void setUp() {
        when(chatClientBuilderProvider.getIfAvailable()).thenReturn(chatClientBuilder);
        when(chatClientBuilder.build()).thenReturn(chatClient);

        service = new SpendTraceAiAssistantService(
                chatClientBuilderProvider,
                analyticsEngine,
                historyRetentionService,
                financialRagService,
                "test-api-key"
        );
    }

    private void stubAnalyticsAndRag(boolean forStory) {
        FinancialOverviewDto overview = FinancialOverviewDto.builder()
                .totalIncome(new BigDecimal("50000.00"))
                .totalSpending(new BigDecimal("12000.00"))
                .netCashFlow(new BigDecimal("38000.00"))
                .savingsRate(76.0)
                .avgDailySpending(new BigDecimal("400.00"))
                .projectedMonthlySpend(new BigDecimal("12000.00"))
                .totalTransactions(10)
                .expenseTransactions(8)
                .incomeTransactions(2)
                .build();

        List<CategoryAnalyticsDto> categories = List.of(
                CategoryAnalyticsDto.builder()
                        .category(Category.DINING)
                        .totalAmount(new BigDecimal("4500.00"))
                        .percentageShare(37.5)
                        .build()
        );

        List<MerchantAnalyticsDto> merchants = List.of(
                MerchantAnalyticsDto.builder()
                        .merchantName("Swiggy")
                        .totalSpent(new BigDecimal("2250.45"))
                        .transactionCount(4)
                        .build()
        );

        SpendDnaProfileDto profile = SpendDnaProfileDto.builder()
                .personaArchetype("Balanced Spender")
                .essentialSpend(new BigDecimal("7500.00"))
                .discretionarySpend(new BigDecimal("4500.00"))
                .microSpendTotal(new BigDecimal("900.00"))
                .microSpendCount(3)
                .weekendAvgTransaction(new BigDecimal("800.00"))
                .weekdayAvgTransaction(new BigDecimal("500.00"))
                .peakSpendingDay("SATURDAY")
                .peakSpendingDayAmount(new BigDecimal("3000.00"))
                .build();

        FinancialRagService.RagContextResult rag = FinancialRagService.RagContextResult.builder()
                .ragMode("CURRENT_STATEMENT_ONLY")
                .currentScopeContext("Income: ₹50,000.00 | Spending: ₹12,000.00 | Swiggy: ₹2,250.45")
                .historicalBaselineContext("")
                .retrievedSources(List.of("Statement Profile"))
                .build();

        when(analyticsEngine.calculateOverview(anyLong(), any(), any(), any())).thenReturn(overview);
        when(analyticsEngine.calculateCategoryAnalytics(anyLong(), any(), any(), any())).thenReturn(categories);
        when(analyticsEngine.calculateMerchantAnalytics(anyLong(), any(), any(), anyInt(), any())).thenReturn(merchants);
        when(analyticsEngine.calculateSpendDnaProfile(anyLong(), any(), any(), any())).thenReturn(profile);
        if (forStory) {
            when(financialRagService.retrieveContext(anyLong(), anyString(), any(), any(), any(), anyBoolean(), anyBoolean()))
                    .thenReturn(rag);
        } else {
            when(financialRagService.retrieveContext(anyLong(), anyString(), any(), any(), any(), anyBoolean()))
                    .thenReturn(rag);
        }
    }

    @Test
    @DisplayName("areRupeeAmountsGrounded: Accepts exact/rounded grounded amounts and rejects hallucinated figures")
    void testRupeeGroundingHelper() {
        Set<BigDecimal> grounded = Set.of(new BigDecimal("2250.45"), new BigDecimal("12000.00"));
        assertTrue(service.areRupeeAmountsGrounded("You spent ₹2,250 at Swiggy and Rs. 12,000 overall.", grounded));
        assertTrue(service.areRupeeAmountsGrounded("Your dining trend stayed steady.", grounded));
        assertFalse(service.areRupeeAmountsGrounded("You spent ₹99,999 at Swiggy.", grounded));
        assertFalse(service.areRupeeAmountsGrounded("Total spend was INR 45000.", grounded));
    }

    @Test
    @DisplayName("askAssistantDetailed: Returns LLM answer when rupee amounts are grounded")
    void testChatReturnsGroundedLlmAnswer() {
        stubAnalyticsAndRag(false);
        String groundedAnswer = "Great savings!\n- You spent ₹12,000 total.\n- Swiggy was ₹2,250.";
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn(groundedAnswer);

        SpendTraceAiAssistantService.ChatAnswerResult result =
                service.askAssistantDetailed(1L, "How did I spend?", null, null, 10L, false);

        assertEquals(groundedAnswer, result.answer());
    }

    @Test
    @DisplayName("askAssistantDetailed: Falls back to deterministic template when LLM hallucinates a rupee amount")
    void testChatFallsBackOnHallucinatedAmount() {
        stubAnalyticsAndRag(false);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("You spent ₹88,888 on dining this month!");

        SpendTraceAiAssistantService.ChatAnswerResult result =
                service.askAssistantDetailed(1L, "How did I spend?", null, null, 10L, false);

        assertFalse(result.answer().contains("88,888"));
        assertTrue(result.answer().contains("12,000"));
    }

    @Test
    @DisplayName("generateMoneyStory: Falls back to local behavioral engine when LLM story contains ungrounded rupee figure")
    void testStoryFallsBackOnHallucinatedAmount() {
        stubAnalyticsAndRag(true);
        AiFinancialNarrativeDto hallucinated = AiFinancialNarrativeDto.builder()
                .summaryHeadline("You spent ₹77,777 this period.")
                .whatsGoingWell(List.of("Saved well."))
                .worthNoticing(List.of("High spending."))
                .biggestPattern(List.of("Dining."))
                .actionableAdvice(List.of("Cut back."))
                .build();

        when(chatClient.prompt().user(anyString()).call().entity(AiFinancialNarrativeDto.class))
                .thenReturn(hallucinated);

        AiFinancialNarrativeDto result = service.generateMoneyStory(1L, null, null, 10L, false);

        assertFalse(result.isAiPowered());
        assertEquals("Local Behavioral Engine", result.getEngineLabel());
        assertFalse(result.getSummaryHeadline().contains("77,777"));
    }
}
