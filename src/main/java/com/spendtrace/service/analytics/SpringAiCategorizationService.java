package com.spendtrace.service.analytics;

import com.spendtrace.entity.Category;
import com.spendtrace.service.privacy.PrivacySanitizerService;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class SpringAiCategorizationService {

    private final ChatClient chatClient;
    private final boolean aiEnabled;
    private final PrivacySanitizerService privacySanitizer;

    public SpringAiCategorizationService(ObjectProvider<ChatClient.Builder> chatClientBuilderProvider,
                                        PrivacySanitizerService privacySanitizer,
                                        @Value("${spring.ai.openai.api-key:}") String apiKey) {
        this.privacySanitizer = privacySanitizer;
        if (apiKey == null || apiKey.isBlank() || "disabled".equalsIgnoreCase(apiKey) || "replace_with_your_openai_key".equalsIgnoreCase(apiKey)) {
            log.warn("AI features disabled: no OPENAI_API_KEY configured");
            this.aiEnabled = false;
            this.chatClient = null;
        } else {
            ChatClient.Builder builder = chatClientBuilderProvider.getIfAvailable();
            this.chatClient = builder != null ? builder.build() : null;
            this.aiEnabled = this.chatClient != null;
        }
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class AiCategorizationResponse {
        private String cleanMerchant;
        private Category category;
    }

    public AiCategorizationResponse processWithAi(String rawDescription) {
        if (!aiEnabled || chatClient == null) {
            AiCategorizationResponse fallback = new AiCategorizationResponse();
            fallback.setCleanMerchant("Unknown Merchant");
            fallback.setCategory(Category.OTHER);
            return fallback;
        }

        String sanitizedText = sanitizeInput(rawDescription);

        String prompt = """
                You are a financial transaction classification engine.
                Analyze the following raw bank transaction description line: "%s"
                
                Extract:
                1. A clean, human-readable merchant name (e.g., "SWIGGY BANGALORE IN" -> "Swiggy").
                2. Select the single best matching Category enum from this list:
                   [DINING, UTILITIES, GROCERIES, SUBSCRIPTION, ENTERTAINMENT, TRAVEL, SHOPPING, INCOME, TRANSFER, OTHER]
                """.formatted(sanitizedText);

        try {
            return chatClient.prompt()
                    .user(prompt)
                    .call()
                    .entity(AiCategorizationResponse.class);
        } catch (Exception e) {
            // Fallback if LLM API fails or times out
            AiCategorizationResponse fallback = new AiCategorizationResponse();
            fallback.setCleanMerchant("Unknown Merchant");
            fallback.setCategory(Category.OTHER);
            return fallback;
        }
    }

    private String sanitizeInput(String input) {
        return privacySanitizer.sanitizeDescription(input);
    }
}