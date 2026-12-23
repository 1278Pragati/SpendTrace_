package com.spendtrace.config;

import com.spendtrace.entity.User;
import com.spendtrace.repository.StatementRepository;
import com.spendtrace.repository.UserRepository;
import com.spendtrace.service.TransactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * Seeds a demo user account and preloads the sample interview statement when DEMO_MODE=true.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "demo.mode", havingValue = "true")
@RequiredArgsConstructor
public class DemoDataRunner implements ApplicationRunner {

    public static final String DEMO_EMAIL = "demo@spendtrace.app";
    public static final String DEMO_PASSWORD = "SpendTraceDemo2026!";
    public static final String DEMO_FULL_NAME = "Demo User";
    private static final String DEMO_CSV_PATH = "demo/interview_demo_statement.csv";
    private static final String DEMO_CSV_NAME = "interview_demo_statement.csv";

    private final UserRepository userRepository;
    private final StatementRepository statementRepository;
    private final PasswordEncoder passwordEncoder;
    private final TransactionService transactionService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            User demoUser = userRepository.findByEmail(DEMO_EMAIL)
                    .orElseGet(() -> {
                        User created = User.builder()
                                .fullName(DEMO_FULL_NAME)
                                .email(DEMO_EMAIL)
                                .password(passwordEncoder.encode(DEMO_PASSWORD))
                                .build();
                        User saved = userRepository.save(created);
                        log.info("Demo mode enabled: created demo user '{}'.", DEMO_EMAIL);
                        return saved;
                    });

            if (!statementRepository.findByUserId(demoUser.getId()).isEmpty()) {
                log.info("Demo user '{}' already has statements loaded; skipping seed.", DEMO_EMAIL);
                return;
            }

            ClassPathResource resource = new ClassPathResource(DEMO_CSV_PATH);
            if (!resource.exists()) {
                log.warn("Demo CSV resource '{}' not found on classpath; skipping preload.", DEMO_CSV_PATH);
                return;
            }

            byte[] csvBytes;
            try (InputStream is = resource.getInputStream()) {
                csvBytes = is.readAllBytes();
            }

            MultipartFile file = new InMemoryMultipartFile("file", DEMO_CSV_NAME, "text/csv", csvBytes);
            transactionService.ingestStatement(file, demoUser.getId(), null);
            log.info("Demo mode enabled: preloaded '{}' for '{}'.", DEMO_CSV_NAME, DEMO_EMAIL);
        } catch (Exception e) {
            log.warn("Demo data initialization skipped due to error: {}", e.getMessage());
        }
    }

    private record InMemoryMultipartFile(
            String name,
            String originalFilename,
            String contentType,
            byte[] content
    ) implements MultipartFile {

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getOriginalFilename() {
            return originalFilename;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public boolean isEmpty() {
            return content == null || content.length == 0;
        }

        @Override
        public long getSize() {
            return content.length;
        }

        @Override
        public byte[] getBytes() {
            return content.clone();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(content);
        }

        @Override
        public void transferTo(File dest) throws IOException {
            Files.write(dest.toPath(), content);
        }
    }
}
