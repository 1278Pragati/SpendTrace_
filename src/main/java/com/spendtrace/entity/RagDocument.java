package com.spendtrace.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "rag_documents", indexes = {
        @Index(name = "idx_rag_user_stmt_type", columnList = "user_id, statement_id, doc_type"),
        @Index(name = "idx_rag_user_type", columnList = "user_id, doc_type")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RagDocument {

    public enum DocType {
        STATEMENT_PROFILE,
        STATEMENT_TRANSACTIONS,
        MONTHLY_SUMMARY,
        CUMULATIVE_PROFILE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "statement_id")
    private Long statementId;

    @Enumerated(EnumType.STRING)
    @Column(name = "doc_type", nullable = false, length = 40)
    private DocType docType;

    @Column(name = "period_key", length = 32)
    private String periodKey;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(columnDefinition = "TEXT")
    private String keywords;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
