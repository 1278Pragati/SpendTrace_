package com.spendtrace.service.privacy;

import com.spendtrace.entity.Statement;
import com.spendtrace.entity.Transaction;
import com.spendtrace.repository.StatementRepository;
import com.spendtrace.repository.TransactionRepository;
import com.spendtrace.service.TransactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataHygieneRunner implements ApplicationRunner {

    private final TransactionRepository transactionRepository;
    private final StatementRepository statementRepository;
    private final PrivacySanitizerService privacySanitizer;
    private final TransactionService transactionService;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<Transaction> legacyTxns = transactionRepository.findByFingerprintIsNull();
        // Also normalize any pre-existing garbled OCR punctuation descriptions (e.g. "| %", "} %", "=")
        List<Transaction> allTxns = transactionRepository.findAll();
        List<Transaction> garbledToFix = new ArrayList<>();
        for (Transaction t : allTxns) {
            String desc = t.getRawDescription();
            if (desc == null || !desc.matches(".*[A-Za-z]{2,}.*")) {
                t.setRawDescription("Unlabeled Bank Entry");
                if (t.getCleanMerchant() == null || !t.getCleanMerchant().matches(".*[A-Za-z]{2,}.*")) {
                    t.setCleanMerchant("Unknown Merchant");
                }
                garbledToFix.add(t);
            }
        }
        if (!garbledToFix.isEmpty()) {
            transactionRepository.saveAll(garbledToFix);
            log.info("Normalized {} garbled symbol-only transaction descriptions.", garbledToFix.size());
        }

        if (legacyTxns.isEmpty()) {
            return;
        }

        // Scrub statement filenames of any embedded account/phone numbers
        List<Statement> allStatements = statementRepository.findAll();
        for (Statement s : allStatements) {
            String cleanName = privacySanitizer.sanitizeFilename(s.getFileName());
            if (!cleanName.equals(s.getFileName())) {
                s.setFileName(cleanName);
                statementRepository.save(s);
            }
        }

        // Sort statements oldest first so original upload is kept and duplicates are removed
        allStatements.sort(Comparator.comparing(
                Statement::getUploadedAt,
                Comparator.nullsLast(Comparator.naturalOrder())
        ).thenComparing(Statement::getId));

        Map<Long, Set<String>> seenByUser = new HashMap<>();
        int scrubbedCount = 0;
        int removedDupTxns = 0;
        int removedDupStatements = 0;

        for (Statement stmt : allStatements) {
            Long userId = stmt.getUser().getId();
            Set<String> userSeen = seenByUser.computeIfAbsent(userId, k -> new HashSet<>(
                    transactionRepository.findFingerprintsByUserId(userId)
            ));

            List<Transaction> stmtTxns = transactionRepository.findByUserIdAndStatementId(userId, stmt.getId());
            if (stmtTxns.isEmpty()) continue;

            stmtTxns.sort(Comparator.comparing(Transaction::getTransactionDate).thenComparing(Transaction::getId));
            Map<String, Integer> perStmtDayOcc = new HashMap<>();
            List<Transaction> duplicatesInStmt = new ArrayList<>();
            List<Transaction> updatedInStmt = new ArrayList<>();

            for (Transaction t : stmtTxns) {
                String cleanDesc = privacySanitizer.sanitizeDescription(t.getRawDescription());
                if (!cleanDesc.equals(t.getRawDescription())) {
                    t.setRawDescription(cleanDesc);
                    scrubbedCount++;
                }

                if (t.getFingerprint() == null) {
                    String baseKey = transactionService.buildFingerprintBaseKey(
                            t.getTransactionDate(), t.getAmount(), t.getType(), cleanDesc
                    );
                    int occ = perStmtDayOcc.merge(baseKey, 1, Integer::sum) - 1;
                    String fp = privacySanitizer.sha256Hex(baseKey + "|" + occ);

                    if (userSeen.contains(fp)) {
                        duplicatesInStmt.add(t);
                        continue;
                    }
                    userSeen.add(fp);
                    t.setFingerprint(fp);
                }
                updatedInStmt.add(t);
            }

            if (!updatedInStmt.isEmpty()) {
                transactionRepository.saveAll(updatedInStmt);
            }
            if (!duplicatesInStmt.isEmpty()) {
                transactionRepository.deleteAll(duplicatesInStmt);
                removedDupTxns += duplicatesInStmt.size();
            }
            if (updatedInStmt.isEmpty() && !duplicatesInStmt.isEmpty()) {
                statementRepository.delete(stmt);
                removedDupStatements++;
            }
        }

        log.info("Privacy & deduplication hygiene complete: scrubbed {} descriptions, removed {} duplicate transactions and {} duplicate statements.",
                scrubbedCount, removedDupTxns, removedDupStatements);
    }
}
