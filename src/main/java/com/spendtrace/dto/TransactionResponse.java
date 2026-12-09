package com.spendtrace.dto;

import com.spendtrace.entity.Category;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransactionResponse {
    private Long id;
    private LocalDateTime transactionDate;
    private String rawDescription;
    private String cleanMerchant;
    private BigDecimal amount;
    private TransactionType type;
    private Category category;

    public static TransactionResponse fromEntity(Transaction t) {
        return TransactionResponse.builder()
                .id(t.getId())
                .transactionDate(t.getTransactionDate())
                .rawDescription(t.getRawDescription())
                .cleanMerchant(t.getCleanMerchant() != null ? t.getCleanMerchant() : t.getRawDescription())
                .amount(t.getAmount())
                .type(t.getType())
                .category(t.getCategory())
                .build();
    }
}
