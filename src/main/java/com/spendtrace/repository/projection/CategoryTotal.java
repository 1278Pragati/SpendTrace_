package com.spendtrace.repository.projection;

import com.spendtrace.entity.Category;

import java.math.BigDecimal;

public interface CategoryTotal {
    Category getCategory();
    BigDecimal getTotal();
    Long getCount();
}
