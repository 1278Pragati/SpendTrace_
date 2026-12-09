package com.spendtrace.service.privacy;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Service
public class PrivacySanitizerService {

    // UPI VPAs & email handles (e.g. name@okicici, 9845123456@ybl, user@gmail.com)
    private static final Pattern UPI_OR_EMAIL_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9])[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+(?![A-Za-z0-9])"
    );

    // Indian IFSC codes (4 letters + '0' + 6 alphanumeric chars, e.g. HDFC0001234, SBIN0004567)
    private static final Pattern IFSC_PATTERN = Pattern.compile(
            "(?i)(?<![A-Za-z0-9])[A-Z]{4}0[A-Z0-9]{6}(?![A-Za-z0-9])"
    );

    // Indian PAN numbers (5 letters + 4 digits + 1 letter)
    private static final Pattern PAN_PATTERN = Pattern.compile(
            "(?i)(?<![A-Za-z0-9])[A-Z]{5}[0-9]{4}[A-Z](?![A-Za-z0-9])"
    );

    // Mobile & international phone numbers
    private static final Pattern INDIAN_MOBILE_PATTERN = Pattern.compile(
            "(?<!\\d)(?:\\+?91[-\\s]?|0)?[6-9]\\d{9}(?!\\d)"
    );
    private static final Pattern INTL_PHONE_PATTERN = Pattern.compile(
            "(?<!\\d)\\+\\d{1,3}[-\\s]?\\d{3,5}[-\\s]?\\d{4,6}(?!\\d)"
    );

    // Explicit Account / Card labels + masked account patterns (XXXX1234, ****4821)
    private static final Pattern EXPLICIT_ACCT_LABEL_PATTERN = Pattern.compile(
            "(?i)(?<![A-Za-z0-9])(?:a/c|acct|account|acc|card)\\s*(?:no\\.?|number|#|:)?\\s*[x*\\d-]{4,20}(?![A-Za-z0-9])"
    );
    private static final Pattern MASKED_ACCT_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9])[Xx*]{2,}[-\\s]?\\d{3,6}(?![A-Za-z0-9])"
    );

    // Long numeric strings (6-18 digits: account numbers, UTRs, customer IDs, Aadhar, card numbers)
    private static final Pattern LONG_NUMBER_PATTERN = Pattern.compile(
            "(?<!\\d)\\d{6,18}(?!\\d)"
    );

    public String sanitizeDescription(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Unknown Transaction";
        }
        String sanitized = raw.trim();
        sanitized = UPI_OR_EMAIL_PATTERN.matcher(sanitized).replaceAll("[UPI_ID]");
        sanitized = IFSC_PATTERN.matcher(sanitized).replaceAll("[IFSC]");
        sanitized = PAN_PATTERN.matcher(sanitized).replaceAll("[TAX_ID]");
        sanitized = EXPLICIT_ACCT_LABEL_PATTERN.matcher(sanitized).replaceAll("[ACCT_REF]");
        sanitized = MASKED_ACCT_PATTERN.matcher(sanitized).replaceAll("[ACCT_REF]");
        sanitized = INDIAN_MOBILE_PATTERN.matcher(sanitized).replaceAll("[PHONE]");
        sanitized = INTL_PHONE_PATTERN.matcher(sanitized).replaceAll("[PHONE]");
        sanitized = LONG_NUMBER_PATTERN.matcher(sanitized).replaceAll("[REF_ID]");
        sanitized = sanitized.replaceAll("\\s+", " ").trim();
        return sanitized.isEmpty() ? "Transaction" : sanitized;
    }

    public String sanitizeFilename(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "statement.pdf";
        }
        String sanitized = fileName.trim();
        sanitized = UPI_OR_EMAIL_PATTERN.matcher(sanitized).replaceAll("redacted");
        sanitized = IFSC_PATTERN.matcher(sanitized).replaceAll("IFSC");
        sanitized = LONG_NUMBER_PATTERN.matcher(sanitized).replaceAll("XXXX");
        sanitized = MASKED_ACCT_PATTERN.matcher(sanitized).replaceAll("XXXX");
        return sanitized;
    }

    public String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    public String sha256Hex(String value) {
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }
}
