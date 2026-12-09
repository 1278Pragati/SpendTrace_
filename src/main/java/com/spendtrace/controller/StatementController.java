package com.spendtrace.controller;

import com.spendtrace.dto.StatementResponse;
import com.spendtrace.entity.Statement;
import com.spendtrace.service.TransactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/v1/statements")
@RequiredArgsConstructor
public class StatementController {

    private final TransactionService transactionService;

    @GetMapping
    public ResponseEntity<List<StatementResponse>> listStatements(Authentication authentication) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(transactionService.getUserStatements(userId));
    }

    @PostMapping("/upload")
    public ResponseEntity<StatementResponse> uploadStatement(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "password", required = false) String password,
            Authentication authentication
    ) {
        // Extract userId stored in SecurityContext during JWT filter validation
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(transactionService.ingestStatement(file, userId, password));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteStatement(
            @PathVariable Long id,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        transactionService.deleteStatement(id, userId);
        return ResponseEntity.noContent().build();
    }
}