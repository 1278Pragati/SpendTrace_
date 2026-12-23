package com.spendtrace.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "merchant_rules", indexes = {
        @Index(name = "idx_merchant_rules_user_pattern", columnList = "user_id, raw_pattern")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MerchantRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, name = "raw_pattern")
    private String rawPattern;

    @Column(nullable = false, name = "clean_merchant")
    private String cleanMerchant;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Category category;

    @Column(name = "is_ai_generated")
    private boolean isAiGenerated;

    /**
     * Null for system/AI-generated rules shared across users; set for user-taught Quick Triage rules.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = true)
    private User user;
}