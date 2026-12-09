package com.spendtrace.service.analytics;

import com.spendtrace.entity.Category;
import com.spendtrace.entity.MerchantRule;
import com.spendtrace.repository.MerchantRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MerchantNormalizationService {

    private final LocalRuleEngineService localRuleEngine;
    private final SpringAiCategorizationService aiService;
    private final MerchantRuleRepository ruleRepository;

    public LocalRuleEngineService.NormalizationResult normalizeAndCategorize(String rawDescription) {
        if (rawDescription == null || rawDescription.isBlank()) {
            return new LocalRuleEngineService.NormalizationResult("Unknown Merchant", Category.OTHER);
        }

        // 1. Check Static Local Rule Engine in memory first (zero DB queries)
        Optional<LocalRuleEngineService.NormalizationResult> localMatch = localRuleEngine.processLocally(rawDescription);
        if (localMatch.isPresent()) {
            return localMatch.get();
        }

        String sanitizedPattern = extractCoreKeyword(rawDescription);

        // 2. Check Database for previously learned/saved rules
        if (!sanitizedPattern.isBlank()) {
            Optional<MerchantRule> existingRule = ruleRepository.findByRawPattern(sanitizedPattern);
            if (existingRule.isPresent()) {
                MerchantRule rule = existingRule.get();
                return new LocalRuleEngineService.NormalizationResult(rule.getCleanMerchant(), rule.getCategory());
            }
        }

        // 3. AI Fallback: Ask OpenAI via Spring AI (or offline fallback)
        log.debug("No local rule found for '{}'. Calling Spring AI fallback...", rawDescription);
        SpringAiCategorizationService.AiCategorizationResponse aiResult = aiService.processWithAi(rawDescription);

        // 4. LEARN & PERSIST only real AI-classified rules (never cache offline/error "Unknown Merchant" fallbacks)
        if (!sanitizedPattern.isBlank()
                && aiResult != null
                && aiResult.getCleanMerchant() != null
                && !aiResult.getCleanMerchant().isBlank()
                && !"Unknown Merchant".equalsIgnoreCase(aiResult.getCleanMerchant())) {
            try {
                if (!ruleRepository.existsByRawPattern(sanitizedPattern)) {
                    MerchantRule learnedRule = MerchantRule.builder()
                            .rawPattern(sanitizedPattern)
                            .cleanMerchant(aiResult.getCleanMerchant())
                            .category(aiResult.getCategory() != null ? aiResult.getCategory() : Category.OTHER)
                            .isAiGenerated(true)
                            .build();
                    ruleRepository.save(learnedRule);
                    log.info("Learned new merchant rule: '{}' -> '{}' ({})", sanitizedPattern, aiResult.getCleanMerchant(), aiResult.getCategory());
                }
            } catch (Exception e) {
                log.warn("Failed to cache learned rule: {}", e.getMessage());
            }
        }

        String cleanMerchant = (aiResult != null && aiResult.getCleanMerchant() != null && !aiResult.getCleanMerchant().isBlank())
                ? aiResult.getCleanMerchant()
                : "Unknown Merchant";
        Category category = (aiResult != null && aiResult.getCategory() != null)
                ? aiResult.getCategory()
                : Category.OTHER;
        return new LocalRuleEngineService.NormalizationResult(cleanMerchant, category);
    }

    public void learnRule(String rawDescription, String cleanMerchant, Category category) {
        if (rawDescription == null || rawDescription.isBlank() || category == null) {
            return;
        }
        String sanitizedPattern = extractCoreKeyword(rawDescription);
        if (sanitizedPattern.isBlank()) {
            return;
        }

        String resolvedMerchant = (cleanMerchant != null && !cleanMerchant.isBlank()
                && !"Unknown Merchant".equalsIgnoreCase(cleanMerchant))
                ? cleanMerchant.trim()
                : toTitleCase(sanitizedPattern);

        MerchantRule rule = ruleRepository.findByRawPattern(sanitizedPattern)
                .orElseGet(() -> MerchantRule.builder()
                        .rawPattern(sanitizedPattern)
                        .build());
        rule.setCleanMerchant(resolvedMerchant);
        rule.setCategory(category);
        rule.setAiGenerated(false);
        ruleRepository.save(rule);
        log.info("User taught merchant rule: '{}' -> '{}' ({})", sanitizedPattern, resolvedMerchant, category);
    }

    public String toTitleCase(String text) {
        if (text == null || text.isBlank()) return "Merchant";
        String[] words = text.toLowerCase().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
            }
        }
        String res = sb.toString().trim();
        return res.isEmpty() ? "Merchant" : res;
    }

    public String extractCoreKeyword(String raw) {
        if (raw == null) return "";
        return raw.toUpperCase()
                .replaceAll("\\[(?:UPI_ID|IFSC|TAX_ID|ACCT_REF|PHONE|REF_ID)\\]", " ")
                .replaceAll("(?i)\\b(pos|txn|upi|netbank|ach|neft|imps|paytm|gpay|phonepe|ref|no|id|dr|cr)\\b", " ")
                .replaceAll("[^A-Z ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }
}