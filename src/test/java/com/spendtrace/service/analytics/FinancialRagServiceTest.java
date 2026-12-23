package com.spendtrace.service.analytics;

import com.spendtrace.repository.RagDocumentRepository;
import com.spendtrace.repository.StatementRepository;
import com.spendtrace.repository.TransactionRepository;
import com.spendtrace.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FinancialRagServiceTest {

    @Mock private RagDocumentRepository ragRepository;
    @Mock private StatementRepository statementRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private UserRepository userRepository;
    @Mock private SpendTraceAnalyticsEngine analyticsEngine;
    @Mock private HistoryRetentionService historyRetentionService;
    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private ObjectProvider<EmbeddingModel> embeddingModelProvider;

    private FinancialRagService createService(int dimensions) {
        return new FinancialRagService(
                ragRepository,
                statementRepository,
                transactionRepository,
                userRepository,
                analyticsEngine,
                historyRetentionService,
                jdbcTemplate,
                embeddingModelProvider,
                "disabled",
                dimensions
        );
    }

    @Test
    @DisplayName("ensurePgVectorSchema: Uses configured vector dimensions when creating column")
    void testUsesConfiguredVectorDimensions() {
        when(jdbcTemplate.query(anyString(), any(ResultSetExtractor.class))).thenReturn("vector(768)");
        FinancialRagService service = createService(768);

        assertDoesNotThrow(service::ensurePgVectorSchema);
        verify(jdbcTemplate).execute("ALTER TABLE rag_documents ADD COLUMN IF NOT EXISTS embedding vector(768)");
        verify(jdbcTemplate).execute("CREATE INDEX IF NOT EXISTS idx_rag_embedding_hnsw ON rag_documents USING hnsw (embedding vector_cosine_ops)");
    }

    @Test
    @DisplayName("ensurePgVectorSchema: Fails fast when DB column dimension does not match AI_EMBEDDING_DIMENSIONS")
    void testFailsFastOnDimensionMismatch() {
        when(jdbcTemplate.query(anyString(), any(ResultSetExtractor.class))).thenReturn("vector(1536)");
        FinancialRagService service = createService(768);

        IllegalStateException ex = assertThrows(IllegalStateException.class, service::ensurePgVectorSchema);
        assertTrue(ex.getMessage().contains("vector(1536)"));
        assertTrue(ex.getMessage().contains("768"));
        verify(jdbcTemplate, never()).execute(contains("CREATE INDEX"));
    }

    @Test
    @DisplayName("Constructor: Rejects non-positive vector dimensions")
    void testRejectsNonPositiveDimensions() {
        assertThrows(IllegalArgumentException.class, () -> createService(0));
        assertThrows(IllegalArgumentException.class, () -> createService(-128));
    }
}
