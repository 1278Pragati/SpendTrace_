package com.spendtrace.dto;

import com.spendtrace.entity.Statement;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class StatementResponse {
    private Long id;
    private String fileName;
    private String fileType;
    private LocalDateTime uploadedAt;
    private long transactionCount;
    private BigDecimal totalSpending;
    private BigDecimal totalIncome;
    private LocalDate periodStart;
    private LocalDate periodEnd;
    private boolean duplicateStatement;
    private int importedCount;
    private int skippedDuplicateCount;
    private int skippedRowCount;
    private List<SkippedRowDto> skippedRows;

    @Getter
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class SkippedRowDto {
        private int rowNumber;
        private String rawDate;
        private String description;
        private String reason;
    }

    public static StatementResponse fromEntity(Statement statement) {
        if (statement == null) {
            return null;
        }
        return StatementResponse.builder()
                .id(statement.getId())
                .fileName(statement.getFileName())
                .fileType(statement.getFileType())
                .uploadedAt(statement.getUploadedAt())
                .skippedRows(List.of())
                .build();
    }

    public static StatementResponse fromEntityWithTransactions(Statement statement, List<Transaction> txns) {
        return fromEntityWithTransactions(statement, txns, false, txns.size(), 0, List.of());
    }

    public static StatementResponse fromEntityWithTransactions(
            Statement statement,
            List<Transaction> txns,
            boolean duplicateStatement,
            int importedCount,
            int skippedDuplicateCount
    ) {
        return fromEntityWithTransactions(statement, txns, duplicateStatement, importedCount, skippedDuplicateCount, List.of());
    }

    public static StatementResponse fromEntityWithTransactions(
            Statement statement,
            List<Transaction> txns,
            boolean duplicateStatement,
            int importedCount,
            int skippedDuplicateCount,
            List<SkippedRowDto> skippedRows
    ) {
        if (statement == null) {
            return null;
        }
        BigDecimal spending = BigDecimal.ZERO;
        BigDecimal income = BigDecimal.ZERO;
        LocalDate minDate = null;
        LocalDate maxDate = null;

        for (Transaction t : txns) {
            if (t.getType() == TransactionType.DEBIT) {
                spending = spending.add(t.getAmount());
            } else if (t.getType() == TransactionType.CREDIT) {
                income = income.add(t.getAmount());
            }
            if (t.getTransactionDate() != null) {
                LocalDate d = t.getTransactionDate().toLocalDate();
                if (minDate == null || d.isBefore(minDate)) minDate = d;
                if (maxDate == null || d.isAfter(maxDate)) maxDate = d;
            }
        }

        List<SkippedRowDto> safeSkippedRows = skippedRows != null ? skippedRows : List.of();
        return StatementResponse.builder()
                .id(statement.getId())
                .fileName(statement.getFileName())
                .fileType(statement.getFileType())
                .uploadedAt(statement.getUploadedAt())
                .transactionCount(txns.size())
                .totalSpending(spending)
                .totalIncome(income)
                .periodStart(minDate)
                .periodEnd(maxDate)
                .duplicateStatement(duplicateStatement)
                .importedCount(importedCount)
                .skippedDuplicateCount(skippedDuplicateCount)
                .skippedRowCount(safeSkippedRows.size())
                .skippedRows(safeSkippedRows)
                .build();
    }
}
