package com.spendtrace.repository;

import com.spendtrace.entity.Statement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StatementRepository extends JpaRepository<Statement, Long> {
    List<Statement> findByUserId(Long userId);
    List<Statement> findByUserIdOrderByUploadedAtDesc(Long userId);
    Optional<Statement> findByIdAndUserId(Long id, Long userId);
    Optional<Statement> findFirstByUserIdAndFileHash(Long userId, String fileHash);
}
