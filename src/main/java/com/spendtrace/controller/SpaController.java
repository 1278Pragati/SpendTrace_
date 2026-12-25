package com.spendtrace.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Map;

@Controller
public class SpaController {

    @GetMapping("/api/v1/health")
    @ResponseBody
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    @GetMapping({"/login", "/dashboard"})
    public String forwardSpaRoutes() {
        return "forward:/index.html";
    }

    @GetMapping("/register")
    public String redirectRegister() {
        return "redirect:/login";
    }
}
