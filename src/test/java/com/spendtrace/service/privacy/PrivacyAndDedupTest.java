package com.spendtrace.service.privacy;

import com.spendtrace.dto.StatementResponse;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.User;
import com.spendtrace.repository.StatementRepository;
import com.spendtrace.repository.TransactionRepository;
import com.spendtrace.repository.UserRepository;
import com.spendtrace.service.TransactionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "spring.ai.openai.api-key=disabled")
class PrivacyAndDedupTest {

    @Autowired
    private PrivacySanitizerService privacySanitizer;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StatementRepository statementRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Test
    @DisplayName("PrivacySanitizer: Scrubs account numbers, IFSC codes, phone numbers, PAN, and UPI IDs")
    void testSanitizeSensitiveData() {
        String dirty = "UPI/DR/629183741234/RAMESH KUMAR/HDFC0001234/rameshkumar88@okicici/+91-9845123456/A/C NO 50100234891234";
        String clean = privacySanitizer.sanitizeDescription(dirty);

        assertFalse(clean.contains("HDFC0001234"));
        assertFalse(clean.contains("rameshkumar88@okicici"));
        assertFalse(clean.contains("9845123456"));
        assertFalse(clean.contains("50100234891234"));
        assertFalse(clean.contains("629183741234"));
        assertTrue(clean.contains("RAMESH KUMAR"));

        String dirtyFilename = "HDFC_50100234891234_Nov2026.pdf";
        String cleanFilename = privacySanitizer.sanitizeFilename(dirtyFilename);
        assertFalse(cleanFilename.contains("50100234891234"));
        assertTrue(cleanFilename.endsWith(".pdf"));
    }

    @Test
    @DisplayName("TransactionService: Blocks duplicate file re-uploads, deduplicates overlapping rows, preserves same-day repeats, and scrubs PII")
    void testDeduplicationChronologicalAndZeroPiiStorage() {
        User user = userRepository.save(User.builder()
                .fullName("Dedup Test User")
                .email("dedup_privacy_test@example.com")
                .password("hashed_pw")
                .build());

        // Notice unordered dates + two identical coffees on same day + sensitive PII (IFSC, UPI, phone, account)
        String csv1 = """
                Date,Description,Debit,Credit
                15-11-2026,UPI/DR/987654321012/RAMESH KUMAR/SBIN0004567/ramesh@ybl,150.00,
                10-11-2026,STARBUCKS COFFEE #102,150.00,
                10-11-2026,STARBUCKS COFFEE #102,150.00,
                12-11-2026,NEFT CR-SALARY A/C NO 50100234891234,,75000.00
                """;

        MockMultipartFile file1 = new MockMultipartFile(
                "file", "HDFC_50100234891234_Nov2026.csv", "text/csv", csv1.getBytes(StandardCharsets.UTF_8)
        );

        StatementResponse first = transactionService.ingestStatement(file1, user.getId(), null);
        assertFalse(first.isDuplicateStatement());
        assertEquals(4, first.getImportedCount());
        assertFalse(first.getFileName().contains("50100234891234"));

        // Verify chronological ordering & zero PII stored in DB
        List<Transaction> stored = transactionRepository.findByUserIdAndStatementId(user.getId(), first.getId());
        assertEquals(4, stored.size());
        for (Transaction t : stored) {
            assertFalse(t.getRawDescription().contains("SBIN0004567"));
            assertFalse(t.getRawDescription().contains("ramesh@ybl"));
            assertFalse(t.getRawDescription().contains("50100234891234"));
            assertFalse(t.getRawDescription().contains("987654321012"));
            assertNotNull(t.getFingerprint());
        }
        // Chronological check: 10-11 before 12-11 before 15-11
        assertTrue(stored.get(0).getTransactionDate().toLocalDate().toString().equals("2026-11-10"));
        assertTrue(stored.get(3).getTransactionDate().toLocalDate().toString().equals("2026-11-15"));

        // Re-uploading exact same file must recognize duplicate without inserting new statement or transactions
        StatementResponse second = transactionService.ingestStatement(file1, user.getId(), null);
        assertTrue(second.isDuplicateStatement());
        assertEquals(first.getId(), second.getId());
        assertEquals(0, second.getImportedCount());
        assertEquals(1, statementRepository.findByUserId(user.getId()).size());
        assertEquals(4, transactionRepository.findByUserId(user.getId()).size());

        // Uploading a new overlapping export (with 1 overlapping row + 1 brand new row) imports ONLY the new row
        String csv2 = """
                Date,Description,Debit,Credit
                15-11-2026,UPI/DR/987654321012/RAMESH KUMAR/SBIN0004567/ramesh@ybl,150.00,
                20-11-2026,SWIGGY ORDER #912,420.00,
                """;
        MockMultipartFile file2 = new MockMultipartFile(
                "file", "overlap_export.csv", "text/csv", csv2.getBytes(StandardCharsets.UTF_8)
        );
        StatementResponse third = transactionService.ingestStatement(file2, user.getId(), null);
        assertFalse(third.isDuplicateStatement());
        assertEquals(1, third.getImportedCount());
        assertEquals(1, third.getSkippedDuplicateCount());
        assertEquals(5, transactionRepository.findByUserId(user.getId()).size());
    }

    @Test
    @DisplayName("TransactionService: Skips rows with missing or unparseable dates and reports skippedRows with reasons")
    void testUnparseableDatesSkippedAndReported() {
        User user = userRepository.save(User.builder()
                .fullName("Date Skip User")
                .email("date_skip_test@example.com")
                .password("hashed_pw")
                .build());

        String csv = """
                Date,Description,Debit,Credit
                10-11-2026,SWIGGY ORDER #1,300.00,
                NOT-A-DATE,INVALID DATE ROW,120.00,
                ,MISSING DATE ROW,200.00,
                12-11-2026,UBER TRIP,450.00,
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file", "bad_dates.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)
        );

        StatementResponse response = transactionService.ingestStatement(file, user.getId(), null);
        assertEquals(2, response.getImportedCount());
        assertEquals(2, response.getSkippedRowCount());
        assertEquals(2, response.getSkippedRows().size());

        assertTrue(response.getSkippedRows().get(0).getReason().contains("Unparseable"));
        assertEquals("NOT-A-DATE", response.getSkippedRows().get(0).getRawDate());
        assertTrue(response.getSkippedRows().get(1).getReason().contains("Missing"));

        List<Transaction> stored = transactionRepository.findByUserIdAndStatementId(user.getId(), response.getId());
        assertEquals(2, stored.size());
        assertEquals("2026-11-10", stored.get(0).getTransactionDate().toLocalDate().toString());
        assertEquals("2026-11-12", stored.get(1).getTransactionDate().toLocalDate().toString());

        String allBadCsv = """
                Date,Description,Debit,Credit
                BAD-DATE,BROKEN ROW,100.00,
                """;
        MockMultipartFile allBadFile = new MockMultipartFile(
                "file", "all_bad_dates.csv", "text/csv", allBadCsv.getBytes(StandardCharsets.UTF_8)
        );
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> transactionService.ingestStatement(allBadFile, user.getId(), null)
        );
        assertTrue(ex.getMessage().contains("1 row(s) skipped"));
    }
}
