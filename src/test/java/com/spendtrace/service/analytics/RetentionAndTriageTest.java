package com.spendtrace.service.analytics;

import com.spendtrace.dto.QuickTriageRequest;
import com.spendtrace.dto.StatementResponse;
import com.spendtrace.dto.UnmappedMerchantGroupDto;
import com.spendtrace.dto.analytics.HistoryTimelineDto;
import com.spendtrace.entity.Category;
import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.User;
import com.spendtrace.repository.MonthlyBehavioralSummaryRepository;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "spring.ai.openai.api-key=disabled")
class RetentionAndTriageTest {

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private HistoryRetentionService historyRetentionService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private StatementRepository statementRepository;

    @Autowired
    private MonthlyBehavioralSummaryRepository summaryRepository;

    @Autowired
    private FinancialRagService financialRagService;

    @Test
    @DisplayName("Quick-Triage & Delete Statement: Batch-tags unmapped shopkeepers, learns rule, and deletes statement cleanly")
    void testQuickTriageAndStatementDelete() {
        User user = userRepository.save(User.builder()
                .fullName("Triage User")
                .email("triage_test@example.com")
                .password("hashed")
                .build());

        String today = LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        String csv = "Date,Description,Debit,Credit\n"
                + today + ",UPI-RAMESH KUMAR-123,50.00,\n"
                + today + ",UPI-RAMESH KUMAR-456,75.00,\n"
                + today + ",SWIGGY ORDER #11,250.00,\n";

        MockMultipartFile file = new MockMultipartFile("file", "triage.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        StatementResponse stmt = transactionService.ingestStatement(file, user.getId(), null);

        List<UnmappedMerchantGroupDto> unmapped = transactionService.getUnmappedMerchantGroups(user.getId(), null, null, stmt.getId());
        assertEquals(1, unmapped.size());
        assertEquals(2, unmapped.get(0).getOccurrenceCount());
        assertEquals(new BigDecimal("125.00"), unmapped.get(0).getTotalAmount());

        int updated = transactionService.quickTriageMerchant(user.getId(), QuickTriageRequest.builder()
                .rawDescription(unmapped.get(0).getSampleRawDescription())
                .cleanMerchant("Ramesh Tea Stall")
                .category(Category.DINING)
                .build());
        assertEquals(2, updated);

        List<UnmappedMerchantGroupDto> afterTriage = transactionService.getUnmappedMerchantGroups(user.getId(), null, null, stmt.getId());
        assertTrue(afterTriage.isEmpty());

        transactionService.deleteStatement(stmt.getId(), user.getId());
        assertTrue(statementRepository.findByUserId(user.getId()).isEmpty());
        assertTrue(transactionRepository.findByUserId(user.getId()).isEmpty());
    }

    @Test
    @DisplayName("History Retention: Rolls up >180 day transactions into monthly summaries and purges granular rows")
    void testMonthlySummaryRollupAndArchive() {
        User user = userRepository.save(User.builder()
                .fullName("Retention User")
                .email("retention_test@example.com")
                .password("hashed")
                .build());

        LocalDate oldDate = LocalDate.now().minusDays(240);
        LocalDate recentDate = LocalDate.now().minusDays(5);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd-MM-yyyy");

        String csv = "Date,Description,Debit,Credit\n"
                + oldDate.format(fmt) + ",OLD SALARY,,60000.00\n"
                + oldDate.format(fmt) + ",SWIGGY OLD ORDER,800.00,\n"
                + recentDate.format(fmt) + ",RECENT UBER TRIP,320.00,\n";

        MockMultipartFile file = new MockMultipartFile("file", "history.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        transactionService.ingestStatement(file, user.getId(), null);

        assertEquals(3, transactionRepository.countByUserId(user.getId()));

        int archived = historyRetentionService.archiveOlderTransactions(user.getId(), 180);
        assertEquals(2, archived);

        // Only the recent transaction remains granular; old rows purged into archived monthly summary
        List<Transaction> remaining = transactionRepository.findByUserId(user.getId());
        assertEquals(1, remaining.size());
        assertEquals("Uber", remaining.get(0).getCleanMerchant());
        assertEquals(1, summaryRepository.countByUserIdAndGranularArchivedTrue(user.getId()));

        HistoryTimelineDto timeline = historyRetentionService.getHistoryTimeline(user.getId());
        assertEquals(2, timeline.getMonths().size());
        assertTrue(timeline.getMonths().stream().anyMatch(m -> m.isGranularArchived() && m.getTotalSpending().compareTo(new BigDecimal("800.00")) == 0));
    }

    @Test
    @DisplayName("FinancialRagService: Isolates individual statement RAG unless includeHistory=true, and loads cumulative RAG for Chapter II")
    void testDualScopeRagRetrieval() {
        User user = userRepository.save(User.builder()
                .fullName("RAG User")
                .email("rag_test@example.com")
                .password("hashed")
                .build());

        String octCsv = "Date,Description,Debit,Credit\n"
                + "05-10-2026,EMPLOYER SALARY,,80000.00\n"
                + "10-10-2026,AMAZON SHOPPING,3000.00,\n";
        String novCsv = "Date,Description,Debit,Credit\n"
                + "12-11-2026,SWIGGY DINING,450.00,\n";

        StatementResponse s1 = transactionService.ingestStatement(
                new MockMultipartFile("file", "oct.csv", "text/csv", octCsv.getBytes(StandardCharsets.UTF_8)),
                user.getId(), null
        );
        StatementResponse s2 = transactionService.ingestStatement(
                new MockMultipartFile("file", "nov.csv", "text/csv", novCsv.getBytes(StandardCharsets.UTF_8)),
                user.getId(), null
        );

        // 1. Individual statement ONLY: strictly isolated to s2 (Swiggy), no Oct Amazon/Salary or cumulative baseline
        FinancialRagService.RagContextResult isolated = financialRagService.retrieveContext(
                user.getId(), "Where did I spend?", null, null, s2.getId(), false
        );
        assertEquals("CURRENT_STATEMENT_ONLY", isolated.getRagMode());
        assertTrue(isolated.getCurrentScopeContext().contains("Swiggy"));
        assertFalse(isolated.getCurrentScopeContext().contains("Amazon"));
        assertTrue(isolated.getHistoricalBaselineContext().isBlank());

        // 2. Individual statement + Include Older History: includes s2 primary AND cumulative/monthly baseline
        FinancialRagService.RagContextResult withHistory = financialRagService.retrieveContext(
                user.getId(), "Compare with older history", null, null, s2.getId(), true
        );
        assertEquals("STATEMENT_PLUS_HISTORY_COMPARISON", withHistory.getRagMode());
        assertTrue(withHistory.getCurrentScopeContext().contains("Swiggy"));
        assertTrue(withHistory.getHistoricalBaselineContext().contains("Cumulative Financial Baseline"));
        assertTrue(withHistory.getHistoricalBaselineContext().contains("2026-10"));

        // 3. Chapter II Cumulative Chat: full history pre-loaded
        FinancialRagService.RagContextResult cumulative = financialRagService.retrieveContext(
                user.getId(), "What is my spending nature?", null, null, null, false
        );
        assertEquals("CUMULATIVE_HISTORY_RAG", cumulative.getRagMode());
        assertTrue(cumulative.getCurrentScopeContext().contains("Cumulative Financial Baseline"));
        assertTrue(cumulative.getCurrentScopeContext().contains("2026-10"));
    }

    @Test
    @DisplayName("MerchantRule scoping: User A's Quick Triage rule does not affect User B")
    void testMerchantRuleScopedPerUser() {
        User userA = userRepository.save(User.builder()
                .fullName("User A")
                .email("user_a_rule_scope@example.com")
                .password("hashed")
                .build());
        User userB = userRepository.save(User.builder()
                .fullName("User B")
                .email("user_b_rule_scope@example.com")
                .password("hashed")
                .build());

        String csvA1 = "Date,Description,Debit,Credit\n"
                + "10-11-2026,UPI-LOCAL TEA STALL-111,60.00,\n";
        StatementResponse stmtA1 = transactionService.ingestStatement(
                new MockMultipartFile("file", "a1.csv", "text/csv", csvA1.getBytes(StandardCharsets.UTF_8)),
                userA.getId(), null
        );
        transactionService.quickTriageMerchant(userA.getId(), QuickTriageRequest.builder()
                .rawDescription("UPI-LOCAL TEA STALL-111")
                .cleanMerchant("A's Chai Corner")
                .category(Category.DINING)
                .statementId(stmtA1.getId())
                .build());

        // User B uploads the same raw merchant pattern — must NOT inherit User A's rule
        String csvB = "Date,Description,Debit,Credit\n"
                + "11-11-2026,UPI-LOCAL TEA STALL-222,80.00,\n";
        StatementResponse stmtB = transactionService.ingestStatement(
                new MockMultipartFile("file", "b.csv", "text/csv", csvB.getBytes(StandardCharsets.UTF_8)),
                userB.getId(), null
        );
        List<Transaction> userBTxns = transactionRepository.findByUserIdAndStatementId(userB.getId(), stmtB.getId());
        assertEquals(1, userBTxns.size());
        assertEquals(Category.OTHER, userBTxns.get(0).getCategory());
        assertNotEquals("A's Chai Corner", userBTxns.get(0).getCleanMerchant());

        // User A uploads another statement with the same pattern — SHOULD reuse User A's rule
        String csvA2 = "Date,Description,Debit,Credit\n"
                + "12-11-2026,UPI-LOCAL TEA STALL-333,70.00,\n";
        StatementResponse stmtA2 = transactionService.ingestStatement(
                new MockMultipartFile("file", "a2.csv", "text/csv", csvA2.getBytes(StandardCharsets.UTF_8)),
                userA.getId(), null
        );
        List<Transaction> userA2Txns = transactionRepository.findByUserIdAndStatementId(userA.getId(), stmtA2.getId());
        assertEquals(1, userA2Txns.size());
        assertEquals(Category.DINING, userA2Txns.get(0).getCategory());
        assertEquals("A's Chai Corner", userA2Txns.get(0).getCleanMerchant());
    }
}
