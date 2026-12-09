package com.spendtrace.repository;

import com.spendtrace.entity.RagDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface RagDocumentRepository extends JpaRepository<RagDocument, Long> {
    List<RagDocument> findByUserId(Long userId);
    List<RagDocument> findByUserIdAndStatementId(Long userId, Long statementId);
    List<RagDocument> findByUserIdAndDocTypeIn(Long userId, List<RagDocument.DocType> docTypes);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RagDocument r WHERE r.user.id = :userId AND r.statementId = :statementId")
    void deleteByUserIdAndStatementId(@Param("userId") Long userId, @Param("statementId") Long statementId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RagDocument r WHERE r.user.id = :userId AND r.docType IN :docTypes")
    void deleteByUserIdAndDocTypeIn(@Param("userId") Long userId, @Param("docTypes") List<RagDocument.DocType> docTypes);
}
