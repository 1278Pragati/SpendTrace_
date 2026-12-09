package com.spendtrace.controller;

import com.spendtrace.dto.QuickTriageRequest;
import com.spendtrace.dto.TransactionResponse;
import com.spendtrace.dto.UnmappedMerchantGroupDto;
import com.spendtrace.dto.UpdateCategoryRequest;
import com.spendtrace.entity.Category;
import com.spendtrace.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;

    @GetMapping("/unmapped")
    public ResponseEntity<List<UnmappedMerchantGroupDto>> getUnmappedMerchants(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(transactionService.getUnmappedMerchantGroups(userId, startDate, endDate, statementId));
    }

    @PostMapping("/quick-triage")
    public ResponseEntity<Map<String, Integer>> quickTriage(
            @Valid @RequestBody QuickTriageRequest request,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        int updated = transactionService.quickTriageMerchant(userId, request);
        return ResponseEntity.ok(Map.of("updatedCount", updated));
    }

    @GetMapping
    public ResponseEntity<Page<TransactionResponse>> getTransactions(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            @RequestParam(required = false) Category category,
            @RequestParam(required = false) String search,
            @PageableDefault(size = 10, sort = "transactionDate", direction = Sort.Direction.DESC) Pageable pageable,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        Page<TransactionResponse> page = transactionService.getUserTransactions(
                userId, startDate, endDate, statementId, category, search, pageable
        );
        return ResponseEntity.ok(page);
    }

    @PatchMapping("/{id}/category")
    public ResponseEntity<TransactionResponse> updateCategory(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCategoryRequest request,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        TransactionResponse updated = transactionService.updateTransactionCategory(id, request.getCategory(), userId);
        return ResponseEntity.ok(updated);
    }
}
