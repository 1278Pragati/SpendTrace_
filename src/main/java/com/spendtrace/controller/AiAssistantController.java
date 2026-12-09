package com.spendtrace.controller;

import com.spendtrace.dto.analytics.AiFinancialNarrativeDto;
import com.spendtrace.service.analytics.SpendTraceAiAssistantService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiAssistantController {

    private final SpendTraceAiAssistantService aiAssistantService;

    // Endpoint 1: "Your Money Story" AI Narrative
    @GetMapping("/story")
    public ResponseEntity<AiFinancialNarrativeDto> getMoneyStory(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            @RequestParam(defaultValue = "false") boolean includeHistory,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        return ResponseEntity.ok(aiAssistantService.generateMoneyStory(userId, startDate, endDate, statementId, includeHistory));
    }

    // Endpoint 2: Conversational Financial Diary Chatbot (RAG-grounded)
    @PostMapping("/chat")
    public ResponseEntity<Map<String, Object>> chatWithAssistant(
            @RequestBody Map<String, String> request,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long statementId,
            @RequestParam(defaultValue = "false") boolean includeHistory,
            Authentication authentication
    ) {
        Long userId = (Long) authentication.getDetails();
        String question = request.get("question");

        SpendTraceAiAssistantService.ChatAnswerResult result = aiAssistantService.askAssistantDetailed(
                userId, question, startDate, endDate, statementId, includeHistory
        );
        return ResponseEntity.ok(Map.of(
                "question", question,
                "answer", result.answer(),
                "ragMode", result.ragMode(),
                "sources", result.sources()
        ));
    }
}
