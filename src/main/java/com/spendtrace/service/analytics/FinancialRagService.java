package com.spendtrace.service.analytics;

import com.spendtrace.dto.analytics.*;
import com.spendtrace.entity.*;
import com.spendtrace.repository.*;
import jakarta.annotation.PostConstruct;
import lombok.Builder;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Unified Metadata-Filtered Vector RAG Store backed by PostgreSQL + pgvector (HNSW cosine index).
 * Keeps ONE vector store while enforcing strict metadata isolation:
 *  - Individual statement chat (`statementId != null, includeHistory = false`): filters strictly to `statement_id`.
 *  - Individual + comparison (`statementId != null, includeHistory = true`): retrieves current `statement_id` vectors + historical baseline vectors.
 *  - Chapter II cumulative chat (`statementId == null`): retrieves across cumulative baseline, monthly summaries, and statement chunks.
 */
@Slf4j
@Service
public class FinancialRagService {

    private static final Pattern VECTOR_TYPE_PATTERN = Pattern.compile("^vector\\((\\d+)\\)$", Pattern.CASE_INSENSITIVE);

    private final RagDocumentRepository ragRepository;
    private final StatementRepository statementRepository;
    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;
    private final SpendTraceAnalyticsEngine analyticsEngine;
    private final HistoryRetentionService historyRetentionService;
    private final JdbcTemplate jdbcTemplate;
    private final EmbeddingModel embeddingModel;
    private final boolean embeddingEnabled;
    private final int vectorDimensions;
    private final ConcurrentHashMap<Long, Long> userDataVersions = new ConcurrentHashMap<>();

    public long getUserDataVersion(Long userId) {
        return userId == null ? 0L : userDataVersions.getOrDefault(userId, 0L);
    }

    public void bumpUserDataVersion(Long userId) {
        if (userId != null) {
            userDataVersions.merge(userId, 1L, Long::sum);
        }
    }

    public FinancialRagService(
            RagDocumentRepository ragRepository,
            StatementRepository statementRepository,
            TransactionRepository transactionRepository,
            UserRepository userRepository,
            SpendTraceAnalyticsEngine analyticsEngine,
            HistoryRetentionService historyRetentionService,
            JdbcTemplate jdbcTemplate,
            ObjectProvider<EmbeddingModel> embeddingModelProvider,
            @Value("${spring.ai.openai.api-key:}") String apiKey,
            @Value("${spring.ai.openai.embedding.dimensions:1536}") int vectorDimensions
    ) {
        if (vectorDimensions <= 0) {
            throw new IllegalArgumentException("AI_EMBEDDING_DIMENSIONS must be positive, got: " + vectorDimensions);
        }
        this.ragRepository = ragRepository;
        this.statementRepository = statementRepository;
        this.transactionRepository = transactionRepository;
        this.userRepository = userRepository;
        this.analyticsEngine = analyticsEngine;
        this.historyRetentionService = historyRetentionService;
        this.jdbcTemplate = jdbcTemplate;
        this.vectorDimensions = vectorDimensions;

        if (apiKey == null || apiKey.isBlank() || "disabled".equalsIgnoreCase(apiKey) || "replace_with_your_openai_key".equalsIgnoreCase(apiKey)) {
            this.embeddingEnabled = false;
            this.embeddingModel = null;
        } else {
            this.embeddingModel = embeddingModelProvider.getIfAvailable();
            this.embeddingEnabled = this.embeddingModel != null;
        }
    }

    @PostConstruct
    public void ensurePgVectorSchema() {
        try {
            jdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS vector");
            jdbcTemplate.execute("ALTER TABLE rag_documents ADD COLUMN IF NOT EXISTS embedding vector(" + vectorDimensions + ")");
            verifyEmbeddingColumnDimensions();
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_rag_embedding_hnsw ON rag_documents USING hnsw (embedding vector_cosine_ops)");
            log.info("pgvector HNSW schema verified on rag_documents (vector({})).", vectorDimensions);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Could not initialize pgvector HNSW column/index: {}", e.getMessage());
        }
    }

    private void verifyEmbeddingColumnDimensions() {
        String columnType = jdbcTemplate.query(
                """
                SELECT format_type(a.atttypid, a.atttypmod)
                FROM pg_attribute a
                JOIN pg_class c ON a.attrelid = c.oid
                WHERE c.relname = 'rag_documents'
                  AND a.attname = 'embedding'
                  AND NOT a.attisdropped
                  AND pg_table_is_visible(c.oid)
                LIMIT 1
                """,
                rs -> rs.next() ? rs.getString(1) : null
        );
        if (columnType == null || columnType.isBlank()) {
            return;
        }
        Matcher matcher = VECTOR_TYPE_PATTERN.matcher(columnType.trim());
        if (matcher.matches()) {
            int actualDimensions = Integer.parseInt(matcher.group(1));
            if (actualDimensions != vectorDimensions) {
                throw new IllegalStateException(
                        "pgvector dimension mismatch on rag_documents.embedding: database column is vector("
                                + actualDimensions
                                + ") but AI_EMBEDDING_DIMENSIONS (spring.ai.openai.embedding.dimensions) is configured as "
                                + vectorDimensions
                                + ". Update AI_EMBEDDING_DIMENSIONS or alter the rag_documents.embedding column to match."
                );
            }
        }
    }

    @Getter
    @Builder
    public static class RagContextResult {
        private final String ragMode;
        private final String currentScopeContext;
        private final String historicalBaselineContext;
        private final List<String> retrievedSources;
    }

    @Transactional
    public void indexStatement(Long userId, Long statementId) {
        indexStatement(userId, statementId, true);
    }

    @Transactional
    public void indexStatement(Long userId, Long statementId, boolean computeEmbeddings) {
        User user = userRepository.findById(userId).orElse(null);
        Statement statement = statementRepository.findByIdAndUserId(statementId, userId).orElse(null);
        if (user == null || statement == null) return;

        bumpUserDataVersion(userId);
        ragRepository.deleteByUserIdAndStatementId(userId, statementId);

        FinancialOverviewDto overview = analyticsEngine.calculateOverview(userId, null, null, statementId);
        List<CategoryAnalyticsDto> categories = analyticsEngine.calculateCategoryAnalytics(userId, null, null, statementId);
        List<MerchantAnalyticsDto> merchants = analyticsEngine.calculateMerchantAnalytics(userId, null, null, 8, statementId);
        SpendDnaProfileDto profile = analyticsEngine.calculateSpendDnaProfile(userId, null, null, statementId);
        List<Transaction> txns = transactionRepository.findByUserIdAndStatementId(userId, statementId);

        String profileContent = buildProfileDocumentContent(
                "Statement: " + statement.getFileName(),
                overview, categories, merchants, profile
        );

        String keywords = (statement.getFileName() + " "
                + categories.stream().map(c -> c.getCategory().name()).collect(Collectors.joining(" ")) + " "
                + merchants.stream().map(MerchantAnalyticsDto::getMerchantName).collect(Collectors.joining(" ")))
                .toLowerCase(Locale.ENGLISH);

        RagDocument profileDoc = ragRepository.save(RagDocument.builder()
                .user(user)
                .statementId(statementId)
                .docType(RagDocument.DocType.STATEMENT_PROFILE)
                .periodKey("stmt-" + statementId)
                .title("Statement Profile · " + statement.getFileName())
                .content(profileContent)
                .keywords(keywords)
                .updatedAt(LocalDateTime.now())
                .build());
        if (computeEmbeddings) {
            persistEmbeddingIfEnabled(profileDoc);
        }

        int chunkSize = 25;
        for (int i = 0; i < txns.size(); i += chunkSize) {
            List<Transaction> slice = txns.subList(i, Math.min(i + chunkSize, txns.size()));
            StringBuilder chunkText = new StringBuilder();
            StringBuilder chunkKeywords = new StringBuilder();
            for (Transaction t : slice) {
                chunkText.append(String.format("%s | %s | %s | ₹%s | %s (%s)%n",
                        t.getTransactionDate().toLocalDate(),
                        t.getType(),
                        t.getCleanMerchant(),
                        t.getAmount(),
                        t.getCategory(),
                        t.getRawDescription()));
                chunkKeywords.append(t.getCleanMerchant()).append(' ')
                        .append(t.getCategory()).append(' ')
                        .append(t.getRawDescription()).append(' ');
            }
            RagDocument chunkDoc = ragRepository.save(RagDocument.builder()
                    .user(user)
                    .statementId(statementId)
                    .docType(RagDocument.DocType.STATEMENT_TRANSACTIONS)
                    .periodKey("stmt-" + statementId + "-c" + (i / chunkSize + 1))
                    .title("Statement Ledger Chunk #" + (i / chunkSize + 1) + " · " + statement.getFileName())
                    .content(chunkText.toString())
                    .keywords(chunkKeywords.toString().toLowerCase(Locale.ENGLISH))
                    .updatedAt(LocalDateTime.now())
                    .build());
            if (computeEmbeddings) {
                persistEmbeddingIfEnabled(chunkDoc);
            }
        }
    }

    @Transactional
    public void syncCumulativeAndHistoryDocs(Long userId) {
        syncCumulativeAndHistoryDocs(userId, true);
    }

    @Transactional
    public void syncCumulativeAndHistoryDocs(Long userId, boolean computeEmbeddings) {
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) return;

        bumpUserDataVersion(userId);
        ragRepository.deleteByUserIdAndDocTypeIn(userId, List.of(
                RagDocument.DocType.CUMULATIVE_PROFILE,
                RagDocument.DocType.MONTHLY_SUMMARY
        ));

        FinancialOverviewDto overview = analyticsEngine.calculateOverview(userId, null, null, null);
        List<CategoryAnalyticsDto> categories = analyticsEngine.calculateCategoryAnalytics(userId, null, null, null);
        List<MerchantAnalyticsDto> merchants = analyticsEngine.calculateMerchantAnalytics(userId, null, null, 10, null);
        SpendDnaProfileDto profile = analyticsEngine.calculateSpendDnaProfile(userId, null, null, null);
        HistoryTimelineDto timeline = historyRetentionService.getHistoryTimeline(userId);

        String cumulativeContent = buildProfileDocumentContent(
                "Cumulative Financial Baseline (All History + Warm Summaries)",
                overview, categories, merchants, profile
        );

        RagDocument cumulativeDoc = ragRepository.save(RagDocument.builder()
                .user(user)
                .statementId(null)
                .docType(RagDocument.DocType.CUMULATIVE_PROFILE)
                .periodKey("all-history")
                .title("Cumulative Financial Baseline")
                .content(cumulativeContent)
                .keywords("cumulative history overall nature persona savings income spending categories merchants")
                .updatedAt(LocalDateTime.now())
                .build());
        if (computeEmbeddings) {
            persistEmbeddingIfEnabled(cumulativeDoc);
        }

        for (HistoryTimelineDto.MonthlySummaryItemDto m : timeline.getMonths()) {
            String summaryText = String.format(
                    "Month %s (%s): Transactions=%d, Income=₹%s, Spending=₹%s, Net=₹%s, SavingsRate=%.1f%%, WeekendShare=%.1f%%, EssentialsShare=%.1f%%, MicroSpend=₹%s, TopCategory=%s, Archetype=%s, CategoryTotals=%s",
                    m.getLabel(),
                    m.isGranularArchived() ? "Warm Archived Summary" : "Active Hot Month",
                    m.getTransactionCount(),
                    m.getTotalIncome(),
                    m.getTotalSpending(),
                    m.getNetCashFlow(),
                    m.getSavingsRate(),
                    m.getWeekendSharePercent(),
                    m.getEssentialSharePercent(),
                    m.getMicroSpendTotal(),
                    m.getTopCategory(),
                    m.getPersonaArchetype(),
                    m.getCategoryTotals()
            );
            RagDocument monthDoc = ragRepository.save(RagDocument.builder()
                    .user(user)
                    .statementId(null)
                    .docType(RagDocument.DocType.MONTHLY_SUMMARY)
                    .periodKey(m.getLabel())
                    .title("Monthly Rollup · " + m.getLabel())
                    .content(summaryText)
                    .keywords((m.getLabel() + " " + m.getTopCategory() + " " + m.getPersonaArchetype()).toLowerCase(Locale.ENGLISH))
                    .updatedAt(LocalDateTime.now())
                    .build());
            if (computeEmbeddings) {
                persistEmbeddingIfEnabled(monthDoc);
            }
        }
    }

    @Transactional
    public void deleteStatementDocs(Long userId, Long statementId) {
        // Delete statement chunks + invalidate cumulative/monthly docs via bulk SQL in ~2ms;
        // ensureRagPopulated rebuilds cumulative docs lazily on the next AI query without blocking DELETE.
        bumpUserDataVersion(userId);
        ragRepository.deleteByUserIdAndStatementId(userId, statementId);
        ragRepository.deleteByUserIdAndDocTypeIn(userId, List.of(
                RagDocument.DocType.CUMULATIVE_PROFILE,
                RagDocument.DocType.MONTHLY_SUMMARY
        ));
    }

    @Transactional
    public void invalidateDocsForStatements(Long userId, Collection<Long> statementIds) {
        bumpUserDataVersion(userId);
        if (statementIds != null) {
            for (Long stmtId : statementIds) {
                if (stmtId != null) {
                    ragRepository.deleteByUserIdAndStatementId(userId, stmtId);
                }
            }
        }
        ragRepository.deleteByUserIdAndDocTypeIn(userId, List.of(
                RagDocument.DocType.CUMULATIVE_PROFILE,
                RagDocument.DocType.MONTHLY_SUMMARY
        ));
    }

    @Transactional
    public RagContextResult retrieveContext(
            Long userId,
            String question,
            LocalDate startDate,
            LocalDate endDate,
            Long statementId,
            boolean includeHistory
    ) {
        return retrieveContext(userId, question, startDate, endDate, statementId, includeHistory, true);
    }

    @Transactional
    public RagContextResult retrieveContext(
            Long userId,
            String question,
            LocalDate startDate,
            LocalDate endDate,
            Long statementId,
            boolean includeHistory,
            boolean useEmbeddings
    ) {
        ensureRagPopulated(userId, statementId);

        List<Double> queryEmbedding = useEmbeddings ? embedSafely(question) : null;
        List<String> sources = new ArrayList<>();

        // MODE 1 & 2: Individual Statement Chat (strictly isolated OR + historical baseline)
        if (statementId != null) {
            List<RagDocument> stmtDocs = ragRepository.findByUserIdAndStatementId(userId, statementId);
            StringBuilder currentCtx = new StringBuilder();
            List<RagDocument> txnChunks = new ArrayList<>();

            for (RagDocument doc : stmtDocs) {
                if (doc.getDocType() == RagDocument.DocType.STATEMENT_PROFILE) {
                    currentCtx.append(doc.getContent()).append('\n');
                    sources.add(doc.getTitle());
                } else {
                    txnChunks.add(doc);
                }
            }

            List<RagDocument> topChunks = retrieveStatementChunks(userId, statementId, queryEmbedding, question, txnChunks, 2);
            for (RagDocument chunk : topChunks) {
                currentCtx.append("\n[").append(chunk.getTitle()).append("]\n").append(chunk.getContent());
                sources.add(chunk.getTitle());
            }

            if (!includeHistory) {
                return RagContextResult.builder()
                        .ragMode("CURRENT_STATEMENT_ONLY")
                        .currentScopeContext(currentCtx.toString())
                        .historicalBaselineContext("")
                        .retrievedSources(sources)
                        .build();
            }

            List<RagDocument> historyDocs = ragRepository.findByUserIdAndDocTypeIn(userId, List.of(
                    RagDocument.DocType.CUMULATIVE_PROFILE,
                    RagDocument.DocType.MONTHLY_SUMMARY
            ));
            StringBuilder historyCtx = new StringBuilder();
            for (RagDocument h : historyDocs) {
                if (h.getDocType() == RagDocument.DocType.CUMULATIVE_PROFILE) {
                    historyCtx.append(h.getContent()).append('\n');
                    sources.add(h.getTitle());
                }
            }
            List<RagDocument> monthlyDocs = retrieveHistoryDocs(userId, queryEmbedding, historyDocs, 6);
            for (RagDocument m : monthlyDocs) {
                historyCtx.append(m.getContent()).append('\n');
                sources.add(m.getTitle());
            }

            return RagContextResult.builder()
                    .ragMode("STATEMENT_PLUS_HISTORY_COMPARISON")
                    .currentScopeContext(currentCtx.toString())
                    .historicalBaselineContext(historyCtx.toString())
                    .retrievedSources(sources)
                    .build();
        }

        // MODE 3: Chapter II Cumulative History Chat (all stored history + pgvector semantic chunks)
        List<RagDocument> allUserDocs = ragRepository.findByUserId(userId);
        StringBuilder cumulativeCtx = new StringBuilder();

        for (RagDocument doc : allUserDocs) {
            if (doc.getDocType() == RagDocument.DocType.CUMULATIVE_PROFILE) {
                cumulativeCtx.append(doc.getContent()).append('\n');
                sources.add(doc.getTitle());
            }
        }
        allUserDocs.stream()
                .filter(d -> d.getDocType() == RagDocument.DocType.MONTHLY_SUMMARY)
                .sorted(Comparator.comparing(RagDocument::getPeriodKey).reversed())
                .limit(12)
                .forEach(m -> {
                    cumulativeCtx.append(m.getContent()).append('\n');
                    sources.add(m.getTitle());
                });

        List<RagDocument> stmtChunks = allUserDocs.stream()
                .filter(d -> d.getDocType() == RagDocument.DocType.STATEMENT_TRANSACTIONS)
                .toList();
        for (RagDocument chunk : retrieveGlobalChunks(userId, queryEmbedding, question, stmtChunks, 3)) {
            cumulativeCtx.append("\n[").append(chunk.getTitle()).append("]\n").append(chunk.getContent());
            sources.add(chunk.getTitle());
        }

        return RagContextResult.builder()
                .ragMode("CUMULATIVE_HISTORY_RAG")
                .currentScopeContext(cumulativeCtx.toString())
                .historicalBaselineContext("")
                .retrievedSources(sources)
                .build();
    }

    private List<RagDocument> retrieveStatementChunks(
            Long userId,
            Long statementId,
            List<Double> queryEmbedding,
            String question,
            List<RagDocument> fallbackChunks,
            int topK
    ) {
        if (queryEmbedding != null) {
            try {
                List<Long> ids = jdbcTemplate.queryForList(
                        "SELECT id FROM rag_documents WHERE user_id = ? AND statement_id = ? AND doc_type = 'STATEMENT_TRANSACTIONS' AND embedding IS NOT NULL " +
                                "ORDER BY embedding <=> CAST(? AS vector) LIMIT ?",
                        Long.class,
                        userId, statementId, toVectorLiteral(queryEmbedding), topK
                );
                if (!ids.isEmpty()) {
                    return ragRepository.findAllById(ids);
                }
            } catch (Exception e) {
                log.debug("pgvector statement similarity fallback: {}", e.getMessage());
            }
        }
        return rankByQuestionRelevance(fallbackChunks, question, topK);
    }

    private List<RagDocument> retrieveHistoryDocs(
            Long userId,
            List<Double> queryEmbedding,
            List<RagDocument> allHistoryDocs,
            int topK
    ) {
        if (queryEmbedding != null) {
            try {
                List<Long> ids = jdbcTemplate.queryForList(
                        "SELECT id FROM rag_documents WHERE user_id = ? AND doc_type = 'MONTHLY_SUMMARY' AND embedding IS NOT NULL " +
                                "ORDER BY embedding <=> CAST(? AS vector) LIMIT ?",
                        Long.class,
                        userId, toVectorLiteral(queryEmbedding), topK
                );
                if (!ids.isEmpty()) {
                    return ragRepository.findAllById(ids);
                }
            } catch (Exception e) {
                log.debug("pgvector history similarity fallback: {}", e.getMessage());
            }
        }
        return allHistoryDocs.stream()
                .filter(d -> d.getDocType() == RagDocument.DocType.MONTHLY_SUMMARY)
                .sorted(Comparator.comparing(RagDocument::getPeriodKey).reversed())
                .limit(topK)
                .toList();
    }

    private List<RagDocument> retrieveGlobalChunks(
            Long userId,
            List<Double> queryEmbedding,
            String question,
            List<RagDocument> fallbackChunks,
            int topK
    ) {
        if (queryEmbedding != null) {
            try {
                List<Long> ids = jdbcTemplate.queryForList(
                        "SELECT id FROM rag_documents WHERE user_id = ? AND doc_type = 'STATEMENT_TRANSACTIONS' AND embedding IS NOT NULL " +
                                "ORDER BY embedding <=> CAST(? AS vector) LIMIT ?",
                        Long.class,
                        userId, toVectorLiteral(queryEmbedding), topK
                );
                if (!ids.isEmpty()) {
                    return ragRepository.findAllById(ids);
                }
            } catch (Exception e) {
                log.debug("pgvector cumulative similarity fallback: {}", e.getMessage());
            }
        }
        return rankByQuestionRelevance(fallbackChunks, question, topK);
    }

    private void ensureRagPopulated(Long userId, Long statementId) {
        // Rebuild missing text docs synchronously in fast SQL without blocking the user request on
        // sequential external embedding API calls.
        if (statementId != null && ragRepository.findByUserIdAndStatementId(userId, statementId).isEmpty()) {
            indexStatement(userId, statementId, false);
        }
        List<RagDocument> cumulative = ragRepository.findByUserIdAndDocTypeIn(userId, List.of(
                RagDocument.DocType.CUMULATIVE_PROFILE
        ));
        if (cumulative.isEmpty()) {
            for (Statement s : statementRepository.findByUserIdOrderByUploadedAtDesc(userId)) {
                if (ragRepository.findByUserIdAndStatementId(userId, s.getId()).isEmpty()) {
                    indexStatement(userId, s.getId(), false);
                }
            }
            syncCumulativeAndHistoryDocs(userId, false);
        }
    }

    private void persistEmbeddingIfEnabled(RagDocument doc) {
        if (!embeddingEnabled || doc == null || doc.getId() == null) return;
        List<Double> vec = embedSafely(doc.getContent());
        if (vec == null || vec.size() != vectorDimensions) return;
        try {
            jdbcTemplate.update(
                    "UPDATE rag_documents SET embedding = CAST(? AS vector) WHERE id = ?",
                    toVectorLiteral(vec),
                    doc.getId()
            );
        } catch (Exception e) {
            log.warn("Failed to persist pgvector embedding for rag_document {}: {}", doc.getId(), e.getMessage());
        }
    }

    private List<Double> embedSafely(String text) {
        if (!embeddingEnabled || embeddingModel == null || text == null || text.isBlank()) {
            return null;
        }
        try {
            return embeddingModel.embed(text);
        } catch (Exception e) {
            log.warn("Embedding generation failed ({}); falling back to metadata/keyword retrieval.", e.getMessage());
            return null;
        }
    }

    private String toVectorLiteral(List<Double> vec) {
        StringBuilder sb = new StringBuilder(vec.size() * 10);
        sb.append('[');
        for (int i = 0; i < vec.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(vec.get(i));
        }
        sb.append(']');
        return sb.toString();
    }

    private List<RagDocument> rankByQuestionRelevance(List<RagDocument> docs, String question, int topK) {
        if (docs.isEmpty()) return List.of();
        Set<String> queryTerms = question == null ? Set.of()
                : Arrays.stream(question.toLowerCase(Locale.ENGLISH).split("[^a-z0-9]+"))
                        .filter(t -> t.length() >= 3)
                        .collect(Collectors.toSet());

        return docs.stream()
                .sorted((a, b) -> Integer.compare(score(b, queryTerms), score(a, queryTerms)))
                .limit(topK)
                .toList();
    }

    private int score(RagDocument doc, Set<String> queryTerms) {
        if (queryTerms.isEmpty() || doc.getKeywords() == null) return 0;
        String kw = doc.getKeywords();
        int hits = 0;
        for (String term : queryTerms) {
            if (kw.contains(term)) hits++;
        }
        return hits;
    }

    private String buildProfileDocumentContent(
            String heading,
            FinancialOverviewDto overview,
            List<CategoryAnalyticsDto> categories,
            List<MerchantAnalyticsDto> merchants,
            SpendDnaProfileDto profile
    ) {
        return """
                === %s ===
                Archetype: %s (%s)
                Income: ₹%s | Spending: ₹%s | Net Cashflow: ₹%s | Savings Rate: %.1f%%
                Daily Avg Burn: ₹%s | Projected 30d Spend: ₹%s | Volatility: %s
                Weekend Share: %.1f%% (Weekend Avg: ₹%s vs Weekday Avg: ₹%s) | Peak Day: %s (₹%s)
                Essentials: ₹%s | Discretionary/Lifestyle: ₹%s | Micro-spends (<=₹500): %d txns totaling ₹%s
                Top 3 Merchants Concentration: %.1f%% | Behavioral Traits: %s
                Category Breakdown: %s
                Top Merchants: %s
                """.formatted(
                heading,
                profile.getPersonaArchetype(), profile.getPersonaSummary(),
                overview.getTotalIncome(), overview.getTotalSpending(), overview.getNetCashFlow(), overview.getSavingsRate(),
                overview.getAvgDailySpending(), overview.getProjectedMonthlySpend(), profile.getVolatilityClassification(),
                profile.getWeekendSpendingIndex() * 100, profile.getWeekendAvgTransaction(), profile.getWeekdayAvgTransaction(),
                profile.getPeakSpendingDay(), profile.getPeakSpendingDayAmount(),
                profile.getEssentialSpend(), profile.getDiscretionarySpend(),
                profile.getMicroSpendCount(), profile.getMicroSpendTotal(),
                profile.getTopThreeMerchantsShare(), profile.getDetectedBehavioralTraits(),
                categories.stream().map(c -> c.getCategory() + ": ₹" + c.getTotalAmount() + " (" + String.format("%.1f%%", c.getPercentageShare()) + ")").toList(),
                merchants.stream().map(m -> m.getMerchantName() + ": ₹" + m.getTotalSpent() + " (" + m.getTransactionCount() + " txns)").toList()
        );
    }
}
