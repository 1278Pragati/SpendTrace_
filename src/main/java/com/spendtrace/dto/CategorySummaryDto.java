package com.spendtrace.dto;

import com.spendtrace.entity.Category;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@AllArgsConstructor
public class CategorySummaryDto {
    private Category category;
    private BigDecimal totalAmount;
    private double percentage;
}