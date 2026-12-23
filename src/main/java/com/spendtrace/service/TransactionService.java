package com.spendtrace.service;

import com.spendtrace.dto.QuickTriageRequest;
import com.spendtrace.dto.RawTransactionDto;
import com.spendtrace.dto.StatementResponse;
import com.spendtrace.dto.UnmappedMerchantGroupDto;
import com.spendtrace.entity.Category;
import com.spendtrace.entity.Statement;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import com.spendtrace.entity.User;
import com.spendtrace.repository.StatementRepository;
import com.spendtrace.repository.TransactionRepository;
import com.spendtrace.repository.UserRepository;
import com.spendtrace.service.analytics.FinancialRagService;
import com.spendtrace.service.analytics.HistoryRetentionService;
import com.spendtrace.service.analytics.LocalRuleEngineService;
import com.spendtrace.service.analytics.MerchantNormalizationService;
import com.spendtrace.service.parser.StatementParser;
import com.spendtrace.service.parser.StatementParserFactory;
import com.spendtrace.service.privacy.PrivacySanitizerService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class TransactionService {

    private static final Pattern SUMMARY_NOISE_PATTERN = Pattern.compile(
            "^(opening balance|closing balance|brought forward|carried forward|total debit|total credit|statement summary)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final StatementParserFactory parserFactory;
    private final MerchantNormalizationService normalizationService;
    private final PrivacySanitizerService privacySanitizer;
    private final HistoryRetentionService historyRetentionService;
    private final FinancialRagService financialRagService;
    private final StatementRepository statementRepository;
    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;

    @Transactional
    public Statement processAndSaveStatement(MultipartFile file, Long userId) {
        return processAndSaveStatement(file, userId, null);
    }

    @Transactional
    public Statement processAndSaveStatement(MultipartFile file, Long userId, String password) {
        StatementResponse response = ingestStatement(file, userId, password);
        return statementRepository.findByIdAndUserId(response.getId(), userId)
                .orElseThrow(() -> new IllegalStateException("Statement missing after ingest"));
    }

    @Transactional
    public StatementResponse ingestStatement(MultipartFile file, Long userId, String password) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded statement file cannot be empty.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));

        byte[] fileBytes;
        try {
            fileBytes = file.getBytes();
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to read uploaded file bytes.");
        }

        // 1. Deduplicate exact same file re-uploads via SHA-256 hash
        String fileHash = privacySanitizer.sha256Hex(fileBytes);
        Optional<Statement> existingSameFile = statementRepository.findFirstByUserIdAndFileHash(userId, fileHash);
        if (existingSameFile.isPresent()) {
            Statement existing = existingSameFile.get();
            List<Transaction> existingTxns = transactionRepository.findByUserIdAndStatementId(userId, existing.getId());
            return StatementResponse.fromEntityWithTransactions(
                    existing, existingTxns, true, 0, existingTxns.size()
            );
        }

        // 2. Parse file into raw DTOs (transiently in memory; raw file is never persisted)
        StatementParser parser = parserFactory.getParser(file.getOriginalFilename());
        List<RawTransactionDto> rawDtos = parser.parse(file, password);
        if (rawDtos.isEmpty()) {
            throw new IllegalArgumentException(
                    "No transactions could be extracted from the uploaded file. Ensure it is a readable CSV or bank PDF statement."
            );
        }

        // 3. Parse dates, filter out zero/summary anomalies, skip unparseable dates, and arrange chronologically
        List<PreparedRow> prepared = new ArrayList<>();
        List<StatementResponse.SkippedRowDto> skippedRows = new ArrayList<>();
        for (int i = 0; i < rawDtos.size(); i++) {
            RawTransactionDto dto = rawDtos.get(i);
            if (dto.getAmount() == null || dto.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            String sanitizedDesc = privacySanitizer.sanitizeDescription(dto.getDescription());
            if (SUMMARY_NOISE_PATTERN.matcher(sanitizedDesc).find()) {
                continue;
            }
            LocalDateTime parsedDate = parseDateString(dto.getRawDate());
            if (parsedDate == null) {
                String rawDate = dto.getRawDate() == null ? "" : dto.getRawDate().trim();
                String reason = rawDate.isEmpty()
                        ? "Missing transaction date"
                        : "Unparseable transaction date: " + rawDate;
                skippedRows.add(StatementResponse.SkippedRowDto.builder()
                        .rowNumber(i + 1)
                        .rawDate(rawDate)
                        .description(sanitizedDesc)
                        .reason(reason)
                        .build());
                continue;
            }
            TransactionType txnType = "CREDIT".equalsIgnoreCase(dto.getTransactionType())
                    ? TransactionType.CREDIT
                    : TransactionType.DEBIT;
            BigDecimal normalizedAmount = dto.getAmount().abs().setScale(2, RoundingMode.HALF_UP);
            prepared.add(new PreparedRow(i, parsedDate, sanitizedDesc, normalizedAmount, txnType));
        }

        if (prepared.isEmpty()) {
            String message = skippedRows.isEmpty()
                    ? "No valid positive transactions were found in the uploaded statement."
                    : "No valid positive transactions with parseable dates were found in the uploaded statement ("
                            + skippedRows.size() + " row(s) skipped).";
            throw new IllegalArgumentException(message);
        }

        prepared.sort(Comparator.comparing(PreparedRow::date).thenComparingInt(PreparedRow::sourceIndex));

        // 4. Deduplicate overlapping transactions against user's existing ledger
        Set<String> existingFingerprints = new HashSet<>(transactionRepository.findFingerprintsByUserId(userId));
        Map<String, Integer> dayOccurrenceTracker = new HashMap<>();

        List<PreparedRow> newRows = new ArrayList<>();
        int skippedDuplicates = 0;

        for (PreparedRow row : prepared) {
            String baseKey = buildFingerprintBaseKey(row.date(), row.amount(), row.type(), row.sanitizedDesc());
            int occurrence = dayOccurrenceTracker.merge(baseKey, 1, Integer::sum) - 1;
            String fingerprint = privacySanitizer.sha256Hex(baseKey + "|" + occurrence);

            if (existingFingerprints.contains(fingerprint)) {
                skippedDuplicates++;
                continue;
            }
            existingFingerprints.add(fingerprint);
            newRows.add(row.withFingerprint(fingerprint));
        }

        if (newRows.isEmpty()) {
            throw new IllegalArgumentException(
                    "DUPLICATE_TRANSACTIONS: All " + skippedDuplicates + " transactions in this file already exist in your ledger. No duplicate entries were created."
            );
        }

        // 5. Save Statement metadata (filename scrubbed of any embedded account/phone numbers)
        String cleanFileName = privacySanitizer.sanitizeFilename(file.getOriginalFilename());
        Statement statement = Statement.builder()
                .fileName(cleanFileName)
                .fileType(getFileExtension(file.getOriginalFilename()))
                .fileHash(fileHash)
                .user(user)
                .build();
        Statement savedStatement = statementRepository.save(statement);

        // 6. Normalize & persist only PII-sanitized structural transaction data
        List<Transaction> transactionsToSave = new ArrayList<>(newRows.size());
        for (PreparedRow row : newRows) {
            LocalRuleEngineService.NormalizationResult result =
                    normalizationService.normalizeAndCategorize(row.sanitizedDesc(), userId);

            Transaction transaction = Transaction.builder()
                    .rawDescription(row.sanitizedDesc())
                    .cleanMerchant(result.getCleanMerchant())
                    .amount(row.amount())
                    .type(row.type())
                    .category(result.getCategory())
                    .transactionDate(row.date())
                    .fingerprint(row.fingerprint())
                    .user(user)
                    .statement(savedStatement)
                    .build();
            transactionsToSave.add(transaction);
        }

        List<Transaction> savedTxns = transactionRepository.saveAll(transactionsToSave);
        historyRetentionService.syncActiveMonthlySummaries(userId);
        financialRagService.indexStatement(userId, savedStatement.getId());
        financialRagService.syncCumulativeAndHistoryDocs(userId);
        return StatementResponse.fromEntityWithTransactions(
                savedStatement, savedTxns, false, savedTxns.size(), skippedDuplicates, skippedRows
        );
    }

    @Transactional
    public void deleteStatement(Long statementId, Long userId) {
        Statement statement = statementRepository.findByIdAndUserId(statementId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Statement not found with id: " + statementId));
        transactionRepository.deleteByUserIdAndStatementId(userId, statementId);
        statementRepository.delete(statement);
        historyRetentionService.syncActiveMonthlySummaries(userId);
        financialRagService.deleteStatementDocs(userId, statementId);
    }

    @Transactional(readOnly = true)
    public List<UnmappedMerchantGroupDto> getUnmappedMerchantGroups(
            Long userId,
            LocalDate startDate,
            LocalDate endDate,
            Long statementId
    ) {
        List<Transaction> candidates;
        if (statementId != null) {
            candidates = transactionRepository.findByUserIdAndStatementId(userId, statementId).stream()
                    .filter(t -> t.getCategory() == Category.OTHER)
                    .toList();
        } else {
            candidates = transactionRepository.findByUserIdAndCategory(userId, Category.OTHER).stream()
                    .filter(t -> startDate == null || !t.getTransactionDate().toLocalDate().isBefore(startDate))
                    .filter(t -> endDate == null || !t.getTransactionDate().toLocalDate().isAfter(endDate))
                    .toList();
        }

        Map<String, List<Transaction>> grouped = new LinkedHashMap<>();
        for (Transaction t : candidates) {
            String pattern = normalizationService.extractCoreKeyword(t.getRawDescription());
            boolean hasWords = pattern.matches(".*[A-Z]{2,}.*");
            String key = hasWords ? pattern : "UNLABELED_BANK_ENTRY";
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
        }

        List<UnmappedMerchantGroupDto> result = new ArrayList<>();
        for (Map.Entry<String, List<Transaction>> entry : grouped.entrySet()) {
            List<Transaction> txns = entry.getValue();
            BigDecimal total = txns.stream().map(Transaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            String latest = txns.stream()
                    .map(t -> t.getTransactionDate().toLocalDate())
                    .max(LocalDate::compareTo)
                    .map(LocalDate::toString)
                    .orElse("");
            String sample = txns.get(0).getRawDescription();
            String suggested = "UNLABELED_BANK_ENTRY".equals(entry.getKey())
                    ? "Unlabeled Bank Entry"
                    : normalizationService.toTitleCase(entry.getKey());
            result.add(UnmappedMerchantGroupDto.builder()
                    .sampleRawDescription(sample)
                    .suggestedName(suggested)
                    .occurrenceCount(txns.size())
                    .totalAmount(total)
                    .latestDate(latest)
                    .build());
        }

        result.sort((a, b) -> b.getTotalAmount().compareTo(a.getTotalAmount()));
        return result;
    }

    @Transactional
    public int quickTriageMerchant(Long userId, QuickTriageRequest request) {
        String targetPattern = normalizationService.extractCoreKeyword(request.getRawDescription());
        boolean isUnlabeled = !targetPattern.matches(".*[A-Z]{2,}.*")
                || "UNLABELED BANK ENTRY".equals(targetPattern);

        String resolvedName = (request.getCleanMerchant() != null && !request.getCleanMerchant().isBlank())
                ? request.getCleanMerchant().trim()
                : (isUnlabeled ? "Custom Categorized Entry" : normalizationService.toTitleCase(targetPattern));

        List<Transaction> userOthers = (isUnlabeled && request.getStatementId() != null)
                ? transactionRepository.findByUserIdAndStatementId(userId, request.getStatementId()).stream()
                        .filter(t -> t.getCategory() == Category.OTHER).toList()
                : transactionRepository.findByUserIdAndCategory(userId, Category.OTHER);

        List<Transaction> updated = new ArrayList<>();
        Set<Long> touchedStatementIds = new HashSet<>();
        for (Transaction t : userOthers) {
            String rowPattern = normalizationService.extractCoreKeyword(t.getRawDescription());
            boolean rowIsUnlabeled = !rowPattern.matches(".*[A-Z]{2,}.*")
                    || "UNLABELED BANK ENTRY".equals(rowPattern);

            boolean matches = isUnlabeled
                    ? rowIsUnlabeled
                    : ((!targetPattern.isBlank() && targetPattern.equals(rowPattern))
                            || t.getRawDescription().equalsIgnoreCase(request.getRawDescription()));
            if (matches) {
                t.setCategory(request.getCategory());
                t.setCleanMerchant(resolvedName);
                updated.add(t);
                if (t.getStatement() != null) {
                    touchedStatementIds.add(t.getStatement().getId());
                }
            }
        }

        if (!updated.isEmpty()) {
            transactionRepository.saveAll(updated);
            historyRetentionService.syncActiveMonthlySummaries(userId);
            // Invalidate stale RAG docs in ~2ms so quick-triage returns immediately;
            // ensureRagPopulated rebuilds them lazily on the next AI query.
            financialRagService.invalidateDocsForStatements(userId, touchedStatementIds);
        }
        if (!isUnlabeled) {
            normalizationService.learnRule(request.getRawDescription(), resolvedName, request.getCategory(), userId);
        }
        return updated.size();
    }

    public String computeTransactionFingerprint(
            LocalDateTime date,
            BigDecimal amount,
            TransactionType type,
            String sanitizedDescription,
            int occurrenceIndex
    ) {
        String baseKey = buildFingerprintBaseKey(date, amount, type, sanitizedDescription);
        return privacySanitizer.sha256Hex(baseKey + "|" + occurrenceIndex);
    }

    public String buildFingerprintBaseKey(
            LocalDateTime date,
            BigDecimal amount,
            TransactionType type,
            String sanitizedDescription
    ) {
        String datePart = date != null ? date.toLocalDate().toString() : "unknown";
        String amtPart = amount != null ? amount.abs().setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00";
        String typePart = type != null ? type.name() : "DEBIT";
        String descPart = sanitizedDescription == null ? ""
                : sanitizedDescription.toUpperCase(Locale.ENGLISH).replaceAll("[^A-Z0-9]", "");
        return datePart + "|" + amtPart + "|" + typePart + "|" + descPart;
    }

    @Transactional(readOnly = true)
    public List<StatementResponse> getUserStatements(Long userId) {
        List<Statement> statements = statementRepository.findByUserIdOrderByUploadedAtDesc(userId);
        return statements.stream()
                .map(s -> StatementResponse.fromEntityWithTransactions(
                        s, transactionRepository.findByUserIdAndStatementId(userId, s.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public StatementResponse getStatementSummary(Long statementId, Long userId) {
        Statement statement = statementRepository.findByIdAndUserId(statementId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Statement not found with id: " + statementId));
        List<Transaction> txns = transactionRepository.findByUserIdAndStatementId(userId, statementId);
        return StatementResponse.fromEntityWithTransactions(statement, txns);
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<com.spendtrace.dto.TransactionResponse> getUserTransactions(
            Long userId,
            LocalDate startDate,
            LocalDate endDate,
            Long statementId,
            com.spendtrace.entity.Category category,
            String search,
            org.springframework.data.domain.Pageable pageable
    ) {
        LocalDateTime start = startDate != null ? startDate.atStartOfDay() : null;
        LocalDateTime end = endDate != null ? endDate.atTime(23, 59, 59, 999999999) : null;
        String searchPattern = (search != null && !search.isBlank()) ? "%" + search.trim().toLowerCase() + "%" : null;

        Specification<Transaction> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("user").get("id"), userId));
            if (statementId != null) {
                predicates.add(cb.equal(root.get("statement").get("id"), statementId));
            }
            if (start != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("transactionDate"), start));
            }
            if (end != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("transactionDate"), end));
            }
            if (category != null) {
                predicates.add(cb.equal(root.get("category"), category));
            }
            if (searchPattern != null) {
                Predicate rawMatch = cb.like(cb.lower(root.get("rawDescription")), searchPattern);
                Predicate cleanMatch = cb.like(cb.lower(root.get("cleanMerchant")), searchPattern);
                predicates.add(cb.or(rawMatch, cleanMatch));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        org.springframework.data.domain.Page<Transaction> page = transactionRepository.findAll(spec, pageable);
        return page.map(com.spendtrace.dto.TransactionResponse::fromEntity);
    }

    @Transactional
    public com.spendtrace.dto.TransactionResponse updateTransactionCategory(Long transactionId, com.spendtrace.entity.Category newCategory, Long userId) {
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("Transaction not found with id: " + transactionId));

        if (!transaction.getUser().getId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized to modify transaction with id: " + transactionId);
        }

        transaction.setCategory(newCategory);
        Transaction updated = transactionRepository.save(transaction);
        String kw = normalizationService.extractCoreKeyword(transaction.getRawDescription());
        if (kw.matches(".*[A-Z]{2,}.*") && !"UNLABELED BANK ENTRY".equals(kw)) {
            normalizationService.learnRule(transaction.getRawDescription(), transaction.getCleanMerchant(), newCategory, userId);
        }
        historyRetentionService.syncActiveMonthlySummaries(userId);
        List<Long> touched = transaction.getStatement() != null
                ? List.of(transaction.getStatement().getId())
                : List.of();
        financialRagService.invalidateDocsForStatements(userId, touched);
        return com.spendtrace.dto.TransactionResponse.fromEntity(updated);
    }

    private static final List<DateTimeFormatter> SUPPORTED_DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd-MM-yy"),
            DateTimeFormatter.ofPattern("d-M-yy"),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-yy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd MMM yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd MMM yy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d, yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d yyyy").toFormatter(Locale.ENGLISH)
    );

    private LocalDateTime parseDateString(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) return null;
        String trimmed = dateStr.trim().replaceAll("\\s+", " ");
        try {
            return LocalDateTime.parse(trimmed);
        } catch (Exception ignored) {}

        String normalized = trimmed.replace("/", "-").replace(".", "-");
        for (DateTimeFormatter formatter : SUPPORTED_DATE_FORMATS) {
            for (String candidate : List.of(trimmed, normalized)) {
                try {
                    return LocalDate.parse(candidate, formatter).atStartOfDay();
                } catch (Exception ignored) {}
            }
        }
        return null;
    }

    private String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) return "UNKNOWN";
        return filename.substring(filename.lastIndexOf(".") + 1).toUpperCase();
    }

    private record PreparedRow(
            int sourceIndex,
            LocalDateTime date,
            String sanitizedDesc,
            BigDecimal amount,
            TransactionType type,
            String fingerprint
    ) {
        PreparedRow(int sourceIndex, LocalDateTime date, String sanitizedDesc, BigDecimal amount, TransactionType type) {
            this(sourceIndex, date, sanitizedDesc, amount, type, null);
        }

        PreparedRow withFingerprint(String fp) {
            return new PreparedRow(sourceIndex, date, sanitizedDesc, amount, type, fp);
        }
    }
}
