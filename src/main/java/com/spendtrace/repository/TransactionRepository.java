package com.spendtrace.repository;

import com.spendtrace.entity.Transaction;
import com.spendtrace.entity.TransactionType;
import com.spendtrace.repository.projection.CategoryTotal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

public interface TransactionRepository extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {
    List<Transaction> findByUserId(Long userId);
    List<Transaction> findByStatementId(Long statementId);
    List<Transaction> findByUserIdAndStatementId(Long userId, Long statementId);
    List<Transaction> findByUserIdAndCategory(Long userId, com.spendtrace.entity.Category category);
    List<Transaction> findByUserIdAndTransactionDateBefore(Long userId, LocalDateTime cutoff);
    List<Transaction> findByTransactionDateBefore(LocalDateTime cutoff);
    List<Transaction> findByFingerprintIsNull();
    long countByUserId(Long userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Transaction t WHERE t.user.id = :userId AND t.statement.id = :statementId")
    void deleteByUserIdAndStatementId(@Param("userId") Long userId, @Param("statementId") Long statementId);

    @Query("SELECT t.fingerprint FROM Transaction t WHERE t.user.id = :userId AND t.fingerprint IS NOT NULL")
    Set<String> findFingerprintsByUserId(@Param("userId") Long userId);

    @Query("SELECT t FROM Transaction t WHERE t.user.id = :userId AND t.transactionDate >= :start AND t.transactionDate <= :end")
    List<Transaction> findByUserIdAndTransactionDateBetween(
            @Param("userId") Long userId,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end
    );

    @Query("SELECT t.category AS category, SUM(t.amount) AS total, COUNT(t) AS count " +
           "FROM Transaction t WHERE t.user.id = :userId AND t.type = :type " +
           "AND t.transactionDate >= :start AND t.transactionDate <= :end " +
           "GROUP BY t.category")
    List<CategoryTotal> findCategoryTotals(
            @Param("userId") Long userId,
            @Param("type") TransactionType type,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end
    );
}