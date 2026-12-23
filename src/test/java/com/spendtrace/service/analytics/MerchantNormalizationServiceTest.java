package com.spendtrace.service.analytics;

import com.spendtrace.entity.Category;
import com.spendtrace.repository.MerchantRuleRepository;
import com.spendtrace.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MerchantNormalizationServiceTest {

    private LocalRuleEngineService localRuleEngine;

    @Mock
    private SpringAiCategorizationService aiService;

    @Mock
    private MerchantRuleRepository ruleRepository;

    @Mock
    private UserRepository userRepository;

    private MerchantNormalizationService normalizationService;

    @BeforeEach
    void setUp() {
        localRuleEngine = new LocalRuleEngineService();
        normalizationService = new MerchantNormalizationService(localRuleEngine, aiService, ruleRepository, userRepository);
    }

    @Test
    @DisplayName("Local Rule Engine: Correctly categorizes known merchant strings")
    void testKnownMerchantRules() {
        // DINING
        LocalRuleEngineService.NormalizationResult swiggy = normalizationService.normalizeAndCategorize("UPI-SWIGGY-BANGALORE-12345");
        assertEquals("Swiggy", swiggy.getCleanMerchant());
        assertEquals(Category.DINING, swiggy.getCategory());

        // SUBSCRIPTION
        LocalRuleEngineService.NormalizationResult netflix = normalizationService.normalizeAndCategorize("NETFLIX.COM RECURRING CHARGE");
        assertEquals("Netflix", netflix.getCleanMerchant());
        assertEquals(Category.SUBSCRIPTION, netflix.getCategory());

        // SHOPPING
        LocalRuleEngineService.NormalizationResult amazon = normalizationService.normalizeAndCategorize("AMAZON PAY INDIA ONLINE");
        assertEquals("Amazon", amazon.getCleanMerchant());
        assertEquals(Category.SHOPPING, amazon.getCategory());

        // TRAVEL
        LocalRuleEngineService.NormalizationResult uber = normalizationService.normalizeAndCategorize("POS UBER TRIP RIDE 987");
        assertEquals("Uber", uber.getCleanMerchant());
        assertEquals(Category.TRAVEL, uber.getCategory());

        // GROCERIES
        LocalRuleEngineService.NormalizationResult blinkit = normalizationService.normalizeAndCategorize("BLINKIT INSTANT GROCERIES");
        assertEquals("Blinkit", blinkit.getCleanMerchant());
        assertEquals(Category.GROCERIES, blinkit.getCategory());

        // UTILITIES
        LocalRuleEngineService.NormalizationResult bescom = normalizationService.normalizeAndCategorize("BESCOM ELECTRICITY BILL");
        assertEquals("BESCOM Electricity", bescom.getCleanMerchant());
        assertEquals(Category.UTILITIES, bescom.getCategory());
    }

    @Test
    @DisplayName("Unrecognized Merchant: Falls back gracefully without throwing exceptions")
    void testUnrecognizedMerchantFallback() {
        when(ruleRepository.findByRawPatternAndUserIsNull(anyString())).thenReturn(Optional.empty());

        SpringAiCategorizationService.AiCategorizationResponse aiFallback = new SpringAiCategorizationService.AiCategorizationResponse();
        aiFallback.setCleanMerchant("Unknown Merchant");
        aiFallback.setCategory(Category.OTHER);
        when(aiService.processWithAi(anyString())).thenReturn(aiFallback);

        LocalRuleEngineService.NormalizationResult result = normalizationService.normalizeAndCategorize("SOME UNRECOGNIZED LOCAL CORNER SHOP 999");

        assertNotNull(result);
        assertEquals("Unknown Merchant", result.getCleanMerchant());
        assertEquals(Category.OTHER, result.getCategory());
        verify(ruleRepository, never()).save(any());
    }

    @Test
    @DisplayName("Local Rule Engine: Does not false-match 'VI' substring inside unrelated words")
    void testNoFalsePositiveViMatch() {
        when(ruleRepository.findByRawPatternAndUserIsNull(anyString())).thenReturn(Optional.empty());
        SpringAiCategorizationService.AiCategorizationResponse aiFallback = new SpringAiCategorizationService.AiCategorizationResponse();
        aiFallback.setCleanMerchant("Unknown Merchant");
        aiFallback.setCategory(Category.OTHER);
        when(aiService.processWithAi(anyString())).thenReturn(aiFallback);

        LocalRuleEngineService.NormalizationResult result = normalizationService.normalizeAndCategorize("CIVIC SERVICE FEE 100");
        assertEquals("Unknown Merchant", result.getCleanMerchant());
        assertEquals(Category.OTHER, result.getCategory());
    }

    @Test
    @DisplayName("Null or Blank Description: Safely returns Unknown Merchant / OTHER")
    void testNullOrBlankDescription() {
        LocalRuleEngineService.NormalizationResult nullResult = normalizationService.normalizeAndCategorize(null);
        assertEquals("Unknown Merchant", nullResult.getCleanMerchant());
        assertEquals(Category.OTHER, nullResult.getCategory());

        LocalRuleEngineService.NormalizationResult blankResult = normalizationService.normalizeAndCategorize("   ");
        assertEquals("Unknown Merchant", blankResult.getCleanMerchant());
        assertEquals(Category.OTHER, blankResult.getCategory());
    }
}
