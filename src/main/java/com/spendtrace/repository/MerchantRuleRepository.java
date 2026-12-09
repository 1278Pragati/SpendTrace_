package com.spendtrace.repository;

import com.spendtrace.entity.MerchantRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface MerchantRuleRepository extends JpaRepository<MerchantRule, Long> {
    Optional<MerchantRule> findByRawPattern(String rawPattern);
    boolean existsByRawPattern(String rawPattern);
}