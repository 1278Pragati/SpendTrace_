package com.spendtrace.service.analytics;

import com.spendtrace.entity.Category;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class LocalRuleEngineService {

    @Getter
    @AllArgsConstructor
    public static class NormalizationResult {
        private final String cleanMerchant;
        private final Category category;
    }

    private static final Pattern CLEANUP_PATTERN = Pattern.compile(
            "(?i)\\b(pos|txn|upi|netbank|ach|neft|rtgs|imps|paytm|gpay|phonepe|vpa|ref|no|id|date|val|dr|cr)\\b|\\d+|[@#*\\-/]"
    );

    private static final Map<String, NormalizationResult> MERCHANT_RULES = new HashMap<>();

    static {
        // DINING
        MERCHANT_RULES.put("SWIGGY", new NormalizationResult("Swiggy", Category.DINING));
        MERCHANT_RULES.put("ZOMATO", new NormalizationResult("Zomato", Category.DINING));
        MERCHANT_RULES.put("STARBUCKS", new NormalizationResult("Starbucks", Category.DINING));
        MERCHANT_RULES.put("MCDONALDS", new NormalizationResult("McDonald's", Category.DINING));
        MERCHANT_RULES.put("DOMINOS", new NormalizationResult("Domino's", Category.DINING));

        // GROCERIES
        MERCHANT_RULES.put("BLINKIT", new NormalizationResult("Blinkit", Category.GROCERIES));
        MERCHANT_RULES.put("ZEPTO", new NormalizationResult("Zepto", Category.GROCERIES));
        MERCHANT_RULES.put("BIGBASKET", new NormalizationResult("BigBasket", Category.GROCERIES));
        MERCHANT_RULES.put("INSTAMART", new NormalizationResult("Swiggy Instamart", Category.GROCERIES));
        MERCHANT_RULES.put("RELIANCE FRESH", new NormalizationResult("Reliance Fresh", Category.GROCERIES));

        // SHOPPING
        MERCHANT_RULES.put("AMAZON", new NormalizationResult("Amazon", Category.SHOPPING));
        MERCHANT_RULES.put("AMZN", new NormalizationResult("Amazon", Category.SHOPPING));
        MERCHANT_RULES.put("FLIPKART", new NormalizationResult("Flipkart", Category.SHOPPING));
        MERCHANT_RULES.put("MYNTRA", new NormalizationResult("Myntra", Category.SHOPPING));
        MERCHANT_RULES.put("WALMART", new NormalizationResult("Walmart", Category.SHOPPING));
        MERCHANT_RULES.put("DECATHLON", new NormalizationResult("Decathlon", Category.SHOPPING));

        // UTILITIES & TELECOM
        MERCHANT_RULES.put("BESCOM", new NormalizationResult("BESCOM Electricity", Category.UTILITIES));
        MERCHANT_RULES.put("BWSSB", new NormalizationResult("BWSSB Water", Category.UTILITIES));
        MERCHANT_RULES.put("AIRTEL", new NormalizationResult("Airtel", Category.UTILITIES));
        MERCHANT_RULES.put("JIO", new NormalizationResult("Jio", Category.UTILITIES));
        MERCHANT_RULES.put("VODAFONE", new NormalizationResult("Vodafone Idea", Category.UTILITIES));

        // TRAVEL & COMMUTE
        MERCHANT_RULES.put("UBER", new NormalizationResult("Uber", Category.TRAVEL));
        MERCHANT_RULES.put("OLA", new NormalizationResult("Ola", Category.TRAVEL));
        MERCHANT_RULES.put("RAPIDO", new NormalizationResult("Rapido", Category.TRAVEL));
        MERCHANT_RULES.put("IRCTC", new NormalizationResult("IRCTC Trains", Category.TRAVEL));
        MERCHANT_RULES.put("HPCL", new NormalizationResult("HP Petrol Pump", Category.TRAVEL));
        MERCHANT_RULES.put("BPCL", new NormalizationResult("Bharat Petroleum", Category.TRAVEL));
        MERCHANT_RULES.put("SHELL", new NormalizationResult("Shell Fuel", Category.TRAVEL));

        // SUBSCRIPTION & ENTERTAINMENT
        MERCHANT_RULES.put("NETFLIX", new NormalizationResult("Netflix", Category.SUBSCRIPTION));
        MERCHANT_RULES.put("SPOTIFY", new NormalizationResult("Spotify", Category.SUBSCRIPTION));
        MERCHANT_RULES.put("YOUTUBE", new NormalizationResult("YouTube Premium", Category.SUBSCRIPTION));
        MERCHANT_RULES.put("PRIME", new NormalizationResult("Amazon Prime", Category.SUBSCRIPTION));
        MERCHANT_RULES.put("HOTSTAR", new NormalizationResult("Disney+ Hotstar", Category.SUBSCRIPTION));
    }

    public Optional<NormalizationResult> processLocally(String rawDescription) {
        if (rawDescription == null || rawDescription.isBlank()) {
            return Optional.empty();
        }

        String upper = rawDescription.toUpperCase();

        // Check specific subscription/sub-brand rules before generic brand keywords (e.g. Amazon Prime vs Amazon)
        if (upper.contains("PRIME")) {
            return Optional.of(MERCHANT_RULES.get("PRIME"));
        }
        if (upper.contains("INSTAMART")) {
            return Optional.of(MERCHANT_RULES.get("INSTAMART"));
        }

        for (Map.Entry<String, NormalizationResult> entry : MERCHANT_RULES.entrySet()) {
            if (upper.contains(entry.getKey())) {
                return Optional.of(entry.getValue());
            }
        }

        // Keyword fallbacks
        if (upper.contains("ELECTRICITY") || upper.contains("WATER BILL") || upper.contains("POWER")) {
            return Optional.of(new NormalizationResult(cleanFallbackMerchant(rawDescription), Category.UTILITIES));
        }
        if (upper.contains("GROCER")) {
            return Optional.of(new NormalizationResult(cleanFallbackMerchant(rawDescription), Category.GROCERIES));
        }
        if (upper.contains("PETROL") || upper.contains("FUEL")) {
            return Optional.of(new NormalizationResult(cleanFallbackMerchant(rawDescription), Category.TRAVEL));
        }
        if (upper.contains("WALLET TRANSFER") || upper.contains("NEFT") || upper.contains("IMPS")) {
            return Optional.of(new NormalizationResult(cleanFallbackMerchant(rawDescription), Category.TRANSFER));
        }
        if (upper.contains("SALARY") || upper.contains("PAYROLL") || upper.contains("FREELANCE")) {
            String name = upper.contains("FREELANCE") ? "Freelance Income" : "Employer Salary";
            return Optional.of(new NormalizationResult(name, Category.INCOME));
        }

        return Optional.empty();
    }

    private String cleanFallbackMerchant(String raw) {
        Matcher matcher = CLEANUP_PATTERN.matcher(raw);
        String cleaned = matcher.replaceAll(" ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return "Unknown Merchant";

        String[] words = cleaned.toLowerCase().split(" ");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(" ");
            }
        }
        return sb.toString().trim();
    }
}