package com.spendtrace.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UnmappedMerchantGroupDto {
    private String sampleRawDescription;
    private String suggestedName;
    private long occurrenceCount;
    private BigDecimal totalAmount;
    private String latestDate;
}
