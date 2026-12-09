package com.spendtrace.dto;

import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RawTransactionDto {

    private String rawDate;        // e.g., "08/08/2026" or "08-Aug-2026"
    private String description;    // e.g., "POS TXN 08/08 AMZN*MKTP US #9842"
    private BigDecimal amount;     // e.g., 45.50
    private String transactionType; // "DEBIT" or "CREDIT"
}