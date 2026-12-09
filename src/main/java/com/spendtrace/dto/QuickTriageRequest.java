package com.spendtrace.dto;

import com.spendtrace.entity.Category;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuickTriageRequest {
    @NotBlank(message = "Raw description pattern is required")
    private String rawDescription;

    private String cleanMerchant;

    @NotNull(message = "Category is required")
    private Category category;

    private Long statementId;
}
