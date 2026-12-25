package com.spendtrace.service.parser;

import com.spendtrace.dto.RawTransactionDto;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class PdfParserService implements StatementParser {

    private static final int MAX_OCR_PAGES = 15;
    private static final int OCR_DPI = 250;

    // Matches transaction dates at the beginning of a line across common Indian & international bank formats
    private static final Pattern DATE_PREFIX_PATTERN = Pattern.compile(
            "^(" +
                    "\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}" +
                    "|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}" +
                    "|\\d{1,2}[-\\s][A-Za-z]{3}[-\\s]\\d{2,4}" +
                    "|[A-Za-z]{3}\\s+\\d{1,2},?\\s+\\d{2,4}" +
                    ")\\b\\s*(.*)$"
    );

    // Optional secondary value-date immediately following the primary transaction date
    private static final Pattern SECONDARY_DATE_PREFIX = Pattern.compile(
            "^(" +
                    "\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}" +
                    "|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}" +
                    "|\\d{1,2}[-\\s][A-Za-z]{3}[-\\s]\\d{2,4}" +
                    ")\\b\\s*(.*)$"
    );

    // Matches monetary amounts (requires decimals, currency symbol, or explicit DR/CR to avoid ref numbers/years)
    private static final Pattern MONEY_TOKEN_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9.])" +
                    "(?:(?:₹|Rs\\.?|INR|\\$|€|£)\\s*)?" +
                    "(\\(?[+-]?(?:\\d{1,3}(?:,\\d{2,3})*|\\d+)\\.\\d{1,2}\\)?" +
                    "|(?<=₹|Rs\\.?|INR|\\$|€|£)\\s*[+-]?(?:\\d{1,3}(?:,\\d{2,3})*|\\d+)" +
                    "|[+-]?(?:\\d{1,3}(?:,\\d{2,3})*|\\d+)(?=\\s*(?:DR|CR)\\b))" +
                    "(?:\\s*(DR|CR))?" +
                    "(?![A-Za-z0-9.])",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern HEADER_OR_FOOTER_LINE = Pattern.compile(
            "^(page\\s+\\d+|statement\\s+(of|period|summary)|account\\s+(no|number|name|holder)|" +
                    "opening\\s+balance|closing\\s+balance|brought\\s+forward|carried\\s+forward|" +
                    "date\\s+.*(particulars|description|narration|debit|credit|amount|balance)|" +
                    "\\*+\\s*this is a computer generated|generated on)",
            Pattern.CASE_INSENSITIVE
    );

    // Matches the start of a new bank transaction narration (e.g. PNB/HDFC/SBI wrapped multi-line UPI rows)
    // so a dateless line belonging to the NEXT row is never glued onto an already-complete previous row.
    private static final Pattern NEW_TXN_NARRATION_PREFIX = Pattern.compile(
            "^(?:" +
                    "UPI/(?:DR|CR|P2M|P2A|REV|RET)\\b" +
                    "|UPI-(?:DR|CR)\\b" +
                    "|(?:NEFT|IMPS|RTGS|NACH|ACH|ECS|POS|ATM|MMT|CHQ|CLG|MB|INB)[/\\s:-]" +
                    "|BY\\s+(?:TRANSFER|CASH|CLG|SALARY|INTEREST)\\b" +
                    "|TO\\s+(?:TRANSFER|CASH|CLG|DEBIT)\\b" +
                    "|FROM\\s*:" +
                    ")",
            Pattern.CASE_INSENSITIVE
    );

    @Override
    public boolean supports(String fileExtension) {
        return "pdf".equalsIgnoreCase(fileExtension);
    }

    @Override
    public List<RawTransactionDto> parse(MultipartFile file) {
        return parse(file, null);
    }

    @Override
    public List<RawTransactionDto> parse(MultipartFile file, String password) {
        String pwd = password == null ? "" : password;

        try (PDDocument document = Loader.loadPDF(file.getBytes(), pwd)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String pdfText = stripper.getText(document);

            List<RawTransactionDto> extracted = extractTransactionsFromText(pdfText);
            if (!extracted.isEmpty()) {
                return extracted;
            }

            // Fallback to OCR for scanned / non-text-based / image-rendered bank PDFs
            log.info("PDF yielded no structured transactions via text layer; running OCR fallback across {} page(s)...",
                    Math.min(document.getNumberOfPages(), MAX_OCR_PAGES));
            String ocrText = extractTextViaOcr(document);
            if (!ocrText.isBlank()) {
                return extractTransactionsFromText(ocrText);
            }
            return List.of();
        } catch (InvalidPasswordException e) {
            throw new IllegalArgumentException(
                    "PDF_PASSWORD_REQUIRED: This PDF is password-protected. Please enter the PDF password (often your customer ID or date of birth) and retry."
            );
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse PDF statement: " + e.getMessage(), e);
        }
    }

    private List<RawTransactionDto> extractTransactionsFromText(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return List.of();
        }
        String[] lines = rawText.split("\\r?\\n");
        List<TransactionBlock> blocks = groupIntoBlocks(lines);
        List<RawTransactionDto> rawTransactions = new ArrayList<>();
        for (TransactionBlock block : blocks) {
            RawTransactionDto dto = parseBlock(block);
            if (dto != null) {
                rawTransactions.add(dto);
            }
        }
        return rawTransactions;
    }

    private String extractTextViaOcr(PDDocument document) {
        String tesseractBin = resolveTesseractBinary();
        if (tesseractBin == null) {
            log.warn("Tesseract binary not found; cannot OCR non-text PDF.");
            return "";
        }

        PDFRenderer renderer = new PDFRenderer(document);
        StringBuilder combined = new StringBuilder();
        int pages = Math.min(document.getNumberOfPages(), MAX_OCR_PAGES);

        for (int page = 0; page < pages; page++) {
            Path tempImage = null;
            try {
                BufferedImage image = renderer.renderImageWithDPI(page, OCR_DPI, ImageType.GRAY);
                tempImage = Files.createTempFile("spendtrace-ocr-", ".png");
                ImageIO.write(image, "png", tempImage.toFile());

                String pageText = runTesseract(tesseractBin, tempImage);
                if (!pageText.isBlank()) {
                    combined.append(pageText).append('\n');
                }
            } catch (Exception e) {
                log.warn("OCR failed on PDF page {}: {}", page + 1, e.getMessage());
            } finally {
                if (tempImage != null) {
                    try {
                        Files.deleteIfExists(tempImage);
                    } catch (IOException ignored) {
                    }
                }
            }
        }

        return combined.toString();
    }

    private String runTesseract(String binary, Path imagePath) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                binary,
                imagePath.toAbsolutePath().toString(),
                "stdout",
                "--psm", "6",
                "-l", "eng"
        );
        pb.redirectErrorStream(false);
        Process process = pb.start();

        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        try (InputStream is = process.getInputStream()) {
            is.transferTo(stdout);
        }

        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("Tesseract OCR timed out on page.");
        }
        if (process.exitValue() != 0) {
            String err = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            throw new IOException("Tesseract exited with code " + process.exitValue() + ": " + err);
        }
        return stdout.toString(StandardCharsets.UTF_8);
    }

    private String resolveTesseractBinary() {
        List<String> candidates = List.of(
                "/opt/homebrew/bin/tesseract",
                "/usr/local/bin/tesseract",
                "/usr/bin/tesseract"
        );
        for (String path : candidates) {
            if (Files.isExecutable(Path.of(path))) {
                return path;
            }
        }
        return "tesseract";
    }

    private List<TransactionBlock> groupIntoBlocks(String[] lines) {
        List<TransactionBlock> blocks = new ArrayList<>();
        TransactionBlock current = null;
        StringBuilder pendingPrefix = new StringBuilder();
        int pendingLines = 0;

        for (String rawLine : lines) {
            String line = normalizeLineArtifacts(rawLine);
            if (line.isEmpty()) {
                continue;
            }

            Matcher dateMatcher = DATE_PREFIX_PATTERN.matcher(line);
            if (dateMatcher.matches()) {
                if (current != null) {
                    blocks.add(current);
                }
                String dateStr = dateMatcher.group(1).trim();
                String rest = dateMatcher.group(2).trim();

                // Strip optional second value-date column right after the main date
                Matcher secondDate = SECONDARY_DATE_PREFIX.matcher(rest);
                if (secondDate.matches()) {
                    rest = secondDate.group(2).trim();
                }

                // Attach buffered narration prefix from above this date row unless this row already starts its own narration
                if (!pendingPrefix.isEmpty() && !NEW_TXN_NARRATION_PREFIX.matcher(rest).find()) {
                    rest = rest.isEmpty()
                            ? pendingPrefix.toString()
                            : pendingPrefix + " " + rest;
                }
                pendingPrefix.setLength(0);
                pendingLines = 0;

                current = new TransactionBlock(dateStr, new StringBuilder(rest), 1);
            } else if (HEADER_OR_FOOTER_LINE.matcher(line).find()) {
                // Skip page headers/footers without attaching them to transactions
                continue;
            } else {
                boolean lineHasAmounts = !extractMoneyTokens(line).isEmpty();
                boolean startsNewNarration = NEW_TXN_NARRATION_PREFIX.matcher(line).find();
                boolean blockHasAmounts = current != null && !extractMoneyTokens(current.body.toString()).isEmpty();

                // In vertically-wrapped bank PDFs (e.g. PNB), the next transaction's UPI/DR/... line
                // often appears right after a completed row with no date or amount on that line.
                // Buffer it as the prefix for the upcoming dated row instead of polluting the previous row.
                if (startsNewNarration && !lineHasAmounts && (current == null || blockHasAmounts)) {
                    if (pendingLines < 2) {
                        if (!pendingPrefix.isEmpty()) {
                            pendingPrefix.append(' ');
                        }
                        pendingPrefix.append(line);
                        pendingLines++;
                    }
                } else if (current != null && pendingLines == 0 && current.lineCount < 3) {
                    if (!blockHasAmounts || !lineHasAmounts) {
                        if (!current.body.isEmpty()) {
                            current.body.append(' ');
                        }
                        current.body.append(line);
                        current.lineCount++;
                    }
                } else if (pendingLines > 0 && pendingLines < 2 && !lineHasAmounts) {
                    pendingPrefix.append(' ').append(line);
                    pendingLines++;
                }
            }
        }

        if (current != null) {
            blocks.add(current);
        }
        return blocks;
    }

    private String normalizeLineArtifacts(String rawLine) {
        String line = rawLine.trim().replaceAll("\\s+", " ");
        // Normalize occasional OCR spaces around decimal dots (e.g., "350 .00" -> "350.00")
        return line.replaceAll("(\\d)\\s+\\.(\\d{2})\\b", "$1.$2");
    }

    private RawTransactionDto parseBlock(TransactionBlock block) {
        String body = block.body.toString().trim();
        if (body.isEmpty()) {
            return null;
        }

        List<MoneyToken> tokens = extractMoneyTokens(body);
        if (tokens.isEmpty()) {
            return null;
        }

        MoneyToken chosenAmountToken;
        String inferredType = null;

        if (tokens.size() >= 3) {
            // Common 3-column table layout: [Debit, Credit, Closing Balance]
            MoneyToken debitCol = tokens.get(tokens.size() - 3);
            MoneyToken creditCol = tokens.get(tokens.size() - 2);
            if (debitCol.absAmount.compareTo(BigDecimal.ZERO) > 0 && creditCol.absAmount.compareTo(BigDecimal.ZERO) == 0) {
                chosenAmountToken = debitCol;
                inferredType = "DEBIT";
            } else if (creditCol.absAmount.compareTo(BigDecimal.ZERO) > 0 && debitCol.absAmount.compareTo(BigDecimal.ZERO) == 0) {
                chosenAmountToken = creditCol;
                inferredType = "CREDIT";
            } else {
                // Fallback: treat second-to-last as transaction amount and last as running balance
                chosenAmountToken = tokens.get(tokens.size() - 2);
            }
        } else if (tokens.size() == 2) {
            // Standard 2-amount layout: [Transaction Amount, Running Balance]
            chosenAmountToken = tokens.get(0);
        } else {
            chosenAmountToken = tokens.get(0);
        }

        if (chosenAmountToken.absAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }

        // Extract candidate text BEFORE trailing money columns and AFTER money columns
        int firstTokenStart = tokens.size() >= 3
                ? tokens.get(tokens.size() - 3).startIndex
                : chosenAmountToken.startIndex;
        int lastTokenEnd = tokens.get(tokens.size() - 1).endIndex;

        String beforeText = cleanDescriptionCandidate(body.substring(0, firstTokenStart));
        String afterText = lastTokenEnd < body.length()
                ? cleanDescriptionCandidate(body.substring(lastTokenEnd))
                : "";

        String description;
        if (hasMeaningfulWords(beforeText) && hasMeaningfulWords(afterText)) {
            description = (beforeText + " " + afterText).trim();
        } else if (hasMeaningfulWords(beforeText)) {
            description = beforeText;
        } else if (hasMeaningfulWords(afterText)) {
            description = afterText;
        } else {
            description = "Unlabeled Bank Entry";
        }

        String type = resolveTransactionType(chosenAmountToken, inferredType, description);

        return RawTransactionDto.builder()
                .rawDate(block.dateStr)
                .description(description)
                .amount(chosenAmountToken.absAmount)
                .transactionType(type)
                .build();
    }

    private List<MoneyToken> extractMoneyTokens(String text) {
        List<MoneyToken> tokens = new ArrayList<>();
        Matcher matcher = MONEY_TOKEN_PATTERN.matcher(text);
        while (matcher.find()) {
            String rawNum = matcher.group(1);
            String indicator = matcher.group(2);
            if (rawNum == null || rawNum.isBlank()) continue;

            boolean accountingNegative = rawNum.startsWith("(") && rawNum.endsWith(")");
            boolean explicitMinus = rawNum.contains("-");
            boolean explicitPlus = rawNum.contains("+");

            String cleaned = rawNum.replaceAll("[^0-9.]", "");
            if (cleaned.isEmpty()) continue;

            try {
                BigDecimal absVal = new BigDecimal(cleaned);
                tokens.add(new MoneyToken(
                        absVal,
                        accountingNegative || explicitMinus,
                        explicitPlus,
                        indicator,
                        matcher.start(),
                        matcher.end()
                ));
            } catch (NumberFormatException ignored) {
            }
        }
        return tokens;
    }

    private String cleanDescriptionCandidate(String raw) {
        if (raw == null) return "";
        String cleaned = raw
                .replaceAll("(?:₹|Rs\\.?|INR|\\$|€|£|¥)", " ")
                .replaceAll("[|\\[\\]{}*=_~%]+", " ")
                .replaceAll("^[-–—:./\\s]+|[-–—:./\\s]+$", "")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned;
    }

    private boolean hasMeaningfulWords(String text) {
        return text != null && text.matches(".*[A-Za-z]{2,}.*");
    }

    private String resolveTransactionType(MoneyToken token, String colInferredType, String description) {
        if (token.indicator != null) {
            return "CR".equalsIgnoreCase(token.indicator) ? "CREDIT" : "DEBIT";
        }
        if (colInferredType != null) {
            return colInferredType;
        }
        if (token.negative) {
            return "DEBIT";
        }
        if (token.explicitPlus) {
            return "CREDIT";
        }

        String lower = description.toLowerCase(Locale.ENGLISH);
        if (lower.matches(".*\\b(upi/dr|neft/dr|imps/dr|rtgs/dr|upi-dr|neft-dr|imps-dr)\\b.*")) {
            return "DEBIT";
        }
        if (lower.matches(".*\\b(upi/cr|neft/cr|imps/cr|rtgs/cr|upi-cr|neft-cr|imps-cr|salary|payroll|refund|cashback|interest|dividend|deposit|credited|credit|neft cr|imps cr|upi cr)\\b.*")) {
            return "CREDIT";
        }
        return "DEBIT";
    }

    private static class TransactionBlock {
        final String dateStr;
        final StringBuilder body;
        int lineCount;

        TransactionBlock(String dateStr, StringBuilder body, int lineCount) {
            this.dateStr = dateStr;
            this.body = body;
            this.lineCount = lineCount;
        }
    }

    private record MoneyToken(
            BigDecimal absAmount,
            boolean negative,
            boolean explicitPlus,
            String indicator,
            int startIndex,
            int endIndex
    ) {}
}
