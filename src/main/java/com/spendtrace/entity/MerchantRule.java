package com.spendtrace.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "merchant_rules")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MerchantRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, name = "raw_pattern")
    private String rawPattern;

    @Column(nullable = false, name = "clean_merchant")
    private String cleanMerchant;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Category category;

    @Column(name = "is_ai_generated")
    private boolean isAiGenerated;
}