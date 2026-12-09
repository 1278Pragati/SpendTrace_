package com.spendtrace.service.parser;

import com.opencsv.CSVReader;
import com.spendtrace.dto.RawTransactionDto;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class CsvParserService implements StatementParser {

    private static final Pattern FOOTER_SKIP_PATTERN = Pattern.compile(
            "^(opening balance|closing balance|total|grand total|statement summary)\\b",
            Pattern.CASE_INSENSITIVE
    );

    @Override
    public boolean supports(String fileExtension) {
        return "csv".equalsIgnoreCase(fileExtension);
    }

    @Override
    public List<RawTransactionDto> parse(MultipartFile file) {
        List<RawTransactionDto> rawTransactions = new ArrayList<>();

        try (Reader reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8);
             CSVReader csvReader = new CSVReader(reader)) {

            List<String[]> allRows = csvReader.readAll();
            if (allRows == null || allRows.isEmpty()) {
                return rawTransactions;
            }

            // Scan up to first 30 rows to locate the real header row (skips bank account preamble lines)
            int headerRowIdx = findHeaderRowIndex(allRows);
            if (headerRowIdx == -1) {
                if (hasOnlyEmptyRows(allRows)) {
                    return rawTransactions;
                }
                throw new IllegalArgumentException("Could not detect statement header columns (Date, Description, Amount/Debit/Credit) in CSV.");
            }

            String[] header = normalizeRow(allRows.get(headerRowIdx));

            int dateIdx = findColumnIndex(header,
                    List.of("transaction date", "txn date", "trans date", "posting date", "post date", "date", "value dt", "value date"),
                    List.of());
            int descIdx = findColumnIndex(header,
                    List.of("description", "narration", "particulars", "transaction remarks", "remarks", "details", "memo", "payee", "merchant", "title"),
                    List.of());
            int debitIdx = findColumnIndex(header,
                    List.of("withdrawal amt", "withdrawal", "debit amount", "dr amount", "debit", "paid out"),
                    List.of("debit/credit"));
            int creditIdx = findColumnIndex(header,
                    List.of("deposit amt", "deposit", "credit amount", "cr amount", "credit", "paid in"),
                    List.of("debit/credit"));
            int amountIdx = findColumnIndex(header,
                    List.of("transaction amount", "txn amount", "amount", "amt"),
                    List.of("balance", "withdrawal", "deposit", "debit", "credit"));
            int typeIdx = findColumnIndex(header,
                    List.of("dr/cr", "dr / cr", "cr/dr", "debit/credit", "txn type", "transaction type", "type"),
                    List.of());

            for (int r = headerRowIdx + 1; r < allRows.size(); r++) {
                String[] row = allRows.get(r);
                if (row == null || row.length == 0 || isRowEmpty(row)) {
                    continue;
                }

                String dateStr = getCell(row, dateIdx);
                String descStr = getCell(row, descIdx);

                // Skip bank summary/footer rows that lack a date and match summary labels
                if (dateStr.isBlank() && FOOTER_SKIP_PATTERN.matcher(descStr).find()) {
                    continue;
                }

                ParsedAmount parsed = extractAmountAndType(row, debitIdx, creditIdx, amountIdx, typeIdx, descStr);
                if (parsed == null) {
                    continue;
                }

                rawTransactions.add(RawTransactionDto.builder()
                        .rawDate(dateStr)
                        .description(descStr)
                        .amount(parsed.amount())
                        .transactionType(parsed.type())
                        .build());
            }

        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse CSV statement: " + e.getMessage(), e);
        }

        return rawTransactions;
    }

    private int findHeaderRowIndex(List<String[]> rows) {
        int limit = Math.min(rows.size(), 30);
        for (int i = 0; i < limit; i++) {
            String[] row = normalizeRow(rows.get(i));
            if (row.length < 2) continue;

            int dateIdx = findColumnIndex(row,
                    List.of("transaction date", "txn date", "trans date", "posting date", "post date", "date", "value dt", "value date"),
                    List.of());
            int descIdx = findColumnIndex(row,
                    List.of("description", "narration", "particulars", "transaction remarks", "remarks", "details", "memo", "payee", "merchant", "title"),
                    List.of());
            int debitIdx = findColumnIndex(row,
                    List.of("withdrawal amt", "withdrawal", "debit amount", "dr amount", "debit", "paid out"),
                    List.of("debit/credit"));
            int creditIdx = findColumnIndex(row,
                    List.of("deposit amt", "deposit", "credit amount", "cr amount", "credit", "paid in"),
                    List.of("debit/credit"));
            int amountIdx = findColumnIndex(row,
                    List.of("transaction amount", "txn amount", "amount", "amt"),
                    List.of("balance", "withdrawal", "deposit", "debit", "credit"));

            boolean hasMoneyCol = amountIdx != -1 || debitIdx != -1 || creditIdx != -1;
            if (dateIdx != -1 && (hasMoneyCol || descIdx != -1)) {
                return i;
            }
        }
        return -1;
    }

    private ParsedAmount extractAmountAndType(
            String[] row,
            int debitIdx,
            int creditIdx,
            int amountIdx,
            int typeIdx,
            String descStr
    ) {
        // Case 1: Separate Debit & Credit columns (handle 0.00 placeholder in the unused column)
        if (debitIdx != -1 || creditIdx != -1) {
            BigDecimal debitVal = debitIdx != -1 ? parseSignedAmount(getCell(row, debitIdx)).abs() : BigDecimal.ZERO;
            BigDecimal creditVal = creditIdx != -1 ? parseSignedAmount(getCell(row, creditIdx)).abs() : BigDecimal.ZERO;

            if (debitVal.compareTo(BigDecimal.ZERO) > 0) {
                return new ParsedAmount(debitVal, "DEBIT");
            }
            if (creditVal.compareTo(BigDecimal.ZERO) > 0) {
                return new ParsedAmount(creditVal, "CREDIT");
            }
            if (amountIdx == -1) {
                // Skip rows with no monetary amount in either column when description is empty
                return descStr.isBlank() ? null : new ParsedAmount(BigDecimal.ZERO, "DEBIT");
            }
        }

        // Case 2: Single Amount column (optionally paired with Dr/Cr or Type column)
        if (amountIdx != -1) {
            String rawAmt = getCell(row, amountIdx);
            BigDecimal signedVal = parseSignedAmount(rawAmt);
            BigDecimal absVal = signedVal.abs();

            String explicitType = resolveExplicitType(getCell(row, typeIdx), rawAmt);
            if (explicitType != null) {
                return new ParsedAmount(absVal, explicitType);
            }
            String inferredType = signedVal.compareTo(BigDecimal.ZERO) < 0 ? "DEBIT" : "CREDIT";
            return new ParsedAmount(absVal, inferredType);
        }

        return new ParsedAmount(BigDecimal.ZERO, "DEBIT");
    }

    private String resolveExplicitType(String typeCell, String rawAmtCell) {
        String combined = (typeCell + " " + rawAmtCell).trim().toUpperCase(Locale.ENGLISH);
        if (combined.matches(".*\\b(DR|DEBIT|WITHDRAWAL|PAID OUT|EXPENSE)\\b.*")) {
            return "DEBIT";
        }
        if (combined.matches(".*\\b(CR|CREDIT|DEPOSIT|PAID IN|INCOME)\\b.*")) {
            return "CREDIT";
        }
        return null;
    }

    private int findColumnIndex(String[] headers, List<String> keywords, List<String> exclusions) {
        for (String keyword : keywords) {
            for (int i = 0; i < headers.length; i++) {
                String colName = headers[i];
                if (colName.isEmpty()) continue;
                boolean excluded = exclusions.stream().anyMatch(colName::contains);
                if (!excluded && colName.contains(keyword)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private String[] normalizeRow(String[] row) {
        String[] normalized = new String[row.length];
        for (int i = 0; i < row.length; i++) {
            String val = row[i] == null ? "" : row[i].replace("\uFEFF", "").trim().toLowerCase(Locale.ENGLISH);
            normalized[i] = val;
        }
        return normalized;
    }

    private String getCell(String[] row, int idx) {
        if (idx < 0 || idx >= row.length || row[idx] == null) {
            return "";
        }
        return row[idx].replace("\uFEFF", "").trim();
    }

    private BigDecimal parseSignedAmount(String str) {
        if (str == null || str.isBlank()) {
            return BigDecimal.ZERO;
        }
        String trimmed = str.trim();
        boolean accountingNegative = trimmed.startsWith("(") && trimmed.endsWith(")");
        String sanitized = trimmed.replaceAll("[^0-9.-]", "");
        if (sanitized.isEmpty() || "-".equals(sanitized) || ".".equals(sanitized) || "-.".equals(sanitized)) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(sanitized);
            return accountingNegative ? value.abs().negate() : value;
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private boolean isRowEmpty(String[] row) {
        for (String cell : row) {
            if (cell != null && !cell.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private boolean hasOnlyEmptyRows(List<String[]> rows) {
        for (String[] row : rows) {
            if (row != null && !isRowEmpty(row)) {
                return false;
            }
        }
        return true;
    }

    private record ParsedAmount(BigDecimal amount, String type) {}
}
