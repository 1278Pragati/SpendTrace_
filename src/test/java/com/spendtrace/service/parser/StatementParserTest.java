package com.spendtrace.service.parser;

import com.spendtrace.dto.RawTransactionDto;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatementParserTest {

    private CsvParserService csvParserService;
    private PdfParserService pdfParserService;
    private StatementParserFactory parserFactory;

    @BeforeEach
    void setUp() {
        csvParserService = new CsvParserService();
        pdfParserService = new PdfParserService();
        parserFactory = new StatementParserFactory(List.of(csvParserService, pdfParserService));
    }

    @Test
    @DisplayName("CSV Parser: Well-formed CSV statement with header and valid transactions")
    void testParseWellFormedCsv() {
        String csvContent = """
                Date,Description,Debit,Credit
                10-01-2026,SWIGGY BANGALORE,250.00,
                15-01-2026,EMPLOYER SALARY,,50000.00
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "statement.csv",
                "text/csv",
                csvContent.getBytes(StandardCharsets.UTF_8)
        );

        List<RawTransactionDto> results = csvParserService.parse(file);

        assertNotNull(results);
        assertEquals(2, results.size());

        RawTransactionDto txn1 = results.get(0);
        assertEquals("10-01-2026", txn1.getRawDate());
        assertEquals("SWIGGY BANGALORE", txn1.getDescription());
        assertEquals(new BigDecimal("250.00"), txn1.getAmount());
        assertEquals("DEBIT", txn1.getTransactionType());

        RawTransactionDto txn2 = results.get(1);
        assertEquals("15-01-2026", txn2.getRawDate());
        assertEquals("EMPLOYER SALARY", txn2.getDescription());
        assertEquals(new BigDecimal("50000.00"), txn2.getAmount());
        assertEquals("CREDIT", txn2.getTransactionType());
    }

    @Test
    @DisplayName("CSV Parser: Handles malformed/empty rows gracefully without throwing exceptions")
    void testParseMalformedCsvRow() {
        String csvContent = """
                Date,Description,Amount
                
                ,,
                10-01-2026,AMAZON PAY,300.00
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "malformed.csv",
                "text/csv",
                csvContent.getBytes(StandardCharsets.UTF_8)
        );

        List<RawTransactionDto> results = csvParserService.parse(file);

        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals("AMAZON PAY", results.get(0).getDescription());
    }

    @Test
    @DisplayName("CSV Parser: Empty CSV file returns an empty transaction list")
    void testParseEmptyCsv() {
        MockMultipartFile emptyFile = new MockMultipartFile(
                "file",
                "empty.csv",
                "text/csv",
                new byte[0]
        );

        List<RawTransactionDto> results = csvParserService.parse(emptyFile);

        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("PDF Parser: Supports .pdf extension and rejects .csv")
    void testPdfParserSupports() {
        assertTrue(pdfParserService.supports("pdf"));
        assertTrue(pdfParserService.supports("PDF"));
        assertFalse(pdfParserService.supports("csv"));
    }

    @Test
    @DisplayName("StatementParserFactory: Selects correct parser based on file extension")
    void testStatementParserFactory() {
        StatementParser csvParser = parserFactory.getParser("bank_statement.csv");
        assertInstanceOf(CsvParserService.class, csvParser);

        StatementParser pdfParser = parserFactory.getParser("bank_statement.pdf");
        assertInstanceOf(PdfParserService.class, pdfParser);
    }

    @Test
    @DisplayName("StatementParserFactory: Throws IllegalArgumentException for unsupported or invalid files")
    void testStatementParserFactoryExceptions() {
        assertThrows(IllegalArgumentException.class, () -> parserFactory.getParser("statement.txt"));
        assertThrows(IllegalArgumentException.class, () -> parserFactory.getParser("invalid_filename"));
        assertThrows(IllegalArgumentException.class, () -> parserFactory.getParser(null));
    }

    @Test
    @DisplayName("CSV Parser: Skips bank preamble rows, UTF-8 BOM, 0.00 placeholders, and uses Dr/Cr column")
    void testParseBankCsvWithPreambleAndTypeColumn() {
        String csvContent = "\uFEFF" + """
                Account Holder,Test User
                Account No,XXXX1234
                Statement Period,01-10-2026 to 31-10-2026

                Txn Date,Narration,Transaction Amount,Dr / Cr,Closing Balance
                01/10/2026,UPI-SWIGGY ORDER #8821,350.00,DR,45000.00
                03/10/2026,EMPLOYER SALARY,75000.00,CR,120000.00
                05/10/2026,AMAZON PURCHASE,(1299.00),,118701.00
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "bank_export.csv",
                "text/csv",
                csvContent.getBytes(StandardCharsets.UTF_8)
        );

        List<RawTransactionDto> results = csvParserService.parse(file);
        assertEquals(3, results.size());

        assertEquals("UPI-SWIGGY ORDER #8821", results.get(0).getDescription());
        assertEquals(new BigDecimal("350.00"), results.get(0).getAmount());
        assertEquals("DEBIT", results.get(0).getTransactionType());

        assertEquals("EMPLOYER SALARY", results.get(1).getDescription());
        assertEquals(new BigDecimal("75000.00"), results.get(1).getAmount());
        assertEquals("CREDIT", results.get(1).getTransactionType());

        assertEquals("AMAZON PURCHASE", results.get(2).getDescription());
        assertEquals(new BigDecimal("1299.00"), results.get(2).getAmount());
        assertEquals("DEBIT", results.get(2).getTransactionType());
    }

    @Test
    @DisplayName("CSV Parser: Handles 0.00 placeholder in Debit/Credit columns")
    void testParseCsvWithZeroPlaceholderColumns() {
        String csvContent = """
                Date,Particulars,Withdrawal Amt.,Deposit Amt.,Balance
                10-10-2026,ZOMATO DELIVERY,0.00,500.00,10500.00
                11-10-2026,UBER TRIP,245.50,0.00,10254.50
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "icici.csv",
                "text/csv",
                csvContent.getBytes(StandardCharsets.UTF_8)
        );

        List<RawTransactionDto> results = csvParserService.parse(file);
        assertEquals(2, results.size());
        assertEquals("CREDIT", results.get(0).getTransactionType());
        assertEquals(new BigDecimal("500.00"), results.get(0).getAmount());
        assertEquals("DEBIT", results.get(1).getTransactionType());
        assertEquals(new BigDecimal("245.50"), results.get(1).getAmount());
    }

    @Test
    @DisplayName("PDF Parser: Extracts transactions from real multi-format PDF with running balances and wrapped lines")
    void testParseRealArbitraryPdf() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.setLeading(14.5f);
                cs.newLineAtOffset(40, 740);
                String[] lines = {
                        "Statement of Account - Arbitrary Bank",
                        "Date Particulars Amount Balance",
                        "01 Oct 2026 SWIGGY BANGALORE ORDER #8821 350.00 45,120.50",
                        "02-10-2026 02-10-2026 AMAZON PAY MARKETPLACE",
                        "ORDER REF 99123 1,299.00 DR 43,821.50",
                        "2026-10-03 EMPLOYER SALARY OCT 0.00 75,000.00 118,821.50",
                        "Oct 05, 2026 NETFLIX SUBSCRIPTION $15.99 118,805.51",
                        "Page 1 of 1"
                };
                for (String line : lines) {
                    cs.showText(line);
                    cs.newLine();
                }
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            pdfBytes = baos.toByteArray();
        }

        MockMultipartFile pdfFile = new MockMultipartFile(
                "file",
                "arbitrary_bank_statement.pdf",
                "application/pdf",
                pdfBytes
        );

        List<RawTransactionDto> results = pdfParserService.parse(pdfFile);
        assertEquals(4, results.size());

        // 1. Running balance ignored, transaction amount extracted
        assertEquals("01 Oct 2026", results.get(0).getRawDate());
        assertEquals("SWIGGY BANGALORE ORDER #8821", results.get(0).getDescription());
        assertEquals(new BigDecimal("350.00"), results.get(0).getAmount());
        assertEquals("DEBIT", results.get(0).getTransactionType());

        // 2. Secondary value-date stripped + multi-line continuation joined
        assertEquals("02-10-2026", results.get(1).getRawDate());
        assertEquals("AMAZON PAY MARKETPLACE ORDER REF 99123", results.get(1).getDescription());
        assertEquals(new BigDecimal("1299.00"), results.get(1).getAmount());
        assertEquals("DEBIT", results.get(1).getTransactionType());

        // 3. 3-column Debit/Credit/Balance layout parsed as CREDIT
        assertEquals("2026-10-03", results.get(2).getRawDate());
        assertEquals("EMPLOYER SALARY OCT", results.get(2).getDescription());
        assertEquals(new BigDecimal("75000.00"), results.get(2).getAmount());
        assertEquals("CREDIT", results.get(2).getTransactionType());

        // 4. US Month-Day-Year + currency symbol + balance
        assertEquals("Oct 05, 2026", results.get(3).getRawDate());
        assertEquals("NETFLIX SUBSCRIPTION", results.get(3).getDescription());
        assertEquals(new BigDecimal("15.99"), results.get(3).getAmount());
        assertEquals("DEBIT", results.get(3).getTransactionType());
    }

    @Test
    @DisplayName("PDF Parser: Extracts transactions from scanned/image-only non-text PDF via Tesseract OCR")
    void testParseImageOnlyNonTextPdfViaOcr() throws Exception {
        BufferedImage img = new BufferedImage(1400, 500, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setColor(Color.BLACK);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font("SansSerif", Font.PLAIN, 28));
        g.drawString("Date        Particulars                    Amount      Balance", 60, 80);
        g.drawString("10-11-2026  SWIGGY BANGALORE ORDER         350.00      45120.50", 60, 150);
        g.drawString("12-11-2026  EMPLOYER SALARY NOVEMBER       75000.00 CR 120120.50", 60, 220);
        g.dispose();

        byte[] scannedPdfBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDImageXObject pdImg = LosslessFactory.createFromImage(doc, img);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(pdImg, 30, 500, 540, 190);
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            scannedPdfBytes = baos.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "scanned_bank_statement.pdf",
                "application/pdf",
                scannedPdfBytes
        );

        List<RawTransactionDto> results = pdfParserService.parse(file);
        assertEquals(2, results.size());
        assertEquals("10-11-2026", results.get(0).getRawDate());
        assertTrue(results.get(0).getDescription().toUpperCase().contains("SWIGGY"));
        assertEquals(new BigDecimal("350.00"), results.get(0).getAmount());
        assertEquals("DEBIT", results.get(0).getTransactionType());

        assertEquals("12-11-2026", results.get(1).getRawDate());
        assertEquals(new BigDecimal("75000.00"), results.get(1).getAmount());
        assertEquals("CREDIT", results.get(1).getTransactionType());
    }

    @Test
    @DisplayName("PDF Parser: Prompts cleanly for encrypted PDF password and unlocks when valid")
    void testParsePasswordProtectedPdf() throws Exception {
        byte[] lockedBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.newLineAtOffset(40, 720);
                cs.showText("15-11-2026 UBER TRIP AIRPORT 680.00 12000.00");
                cs.endText();
            }
            AccessPermission ap = new AccessPermission();
            StandardProtectionPolicy spp = new StandardProtectionPolicy("owner123", "dob1999", ap);
            spp.setEncryptionKeyLength(128);
            doc.protect(spp);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            lockedBytes = baos.toByteArray();
        }

        MockMultipartFile lockedFile = new MockMultipartFile(
                "file", "hdfc_locked.pdf", "application/pdf", lockedBytes
        );

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> pdfParserService.parse(lockedFile, null)
        );
        assertTrue(ex.getMessage().startsWith("PDF_PASSWORD_REQUIRED"));

        List<RawTransactionDto> unlocked = pdfParserService.parse(lockedFile, "dob1999");
        assertEquals(1, unlocked.size());
        assertEquals(new BigDecimal("680.00"), unlocked.get(0).getAmount());
    }

    @Test
    @DisplayName("PDF Parser: Extracts descriptions placed AFTER the amount and strips OCR symbol noise")
    void testParsePdfDescriptionAfterAmountWithSymbolNoise() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.setLeading(14.5f);
                cs.newLineAtOffset(40, 740);
                cs.showText("05-11-2026 | % 700.00 Paid to Swiggy Order");
                cs.newLine();
                cs.showText("06-11-2026 } 250.00");
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            pdfBytes = baos.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile("file", "upi_layout.pdf", "application/pdf", pdfBytes);
        List<RawTransactionDto> results = pdfParserService.parse(file);
        assertEquals(2, results.size());
        assertEquals("Paid to Swiggy Order", results.get(0).getDescription());
        assertEquals(new BigDecimal("700.00"), results.get(0).getAmount());
        assertEquals("Unlabeled Bank Entry", results.get(1).getDescription());
    }

    @Test
    @DisplayName("PDF Parser: Keeps wrapped PNB UPI/DR narration lines with the next dated row instead of gluing them onto the previous row")
    void testParsePnbWrappedUpiNarrationLines() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.setLeading(14.5f);
                cs.newLineAtOffset(40, 740);
                String[] lines = {
                        "Statement of Account - Punjab National Bank",
                        "Date Narration Withdrawal Deposit Balance",
                        "UPI/DR/111111222233/ARTI RAI/HDFC/",
                        "02-12-2026 artirai7542oka/ 443.00 0.00 10,000.00",
                        "UPI/DR/222222333344/Vendiman/YESB/paytm",
                        "02-12-2026 UP 50.00 0.00 9,950.00",
                        "UPI/CR/333333444455/RAVI KANT/SBIN/",
                        "19-11-2026 From:XXXX1234:RAVI KANT TRIPATHI 0.00 6,000.00 15,950.00",
                        "UPI/DR/444444555566/Vendiman/YESB/paytm",
                        "19-11-2026 paytmqr123/UPI 40.00 0.00 15,910.00",
                        "Page 1 of 1"
                };
                for (String line : lines) {
                    cs.showText(line);
                    cs.newLine();
                }
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            pdfBytes = baos.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile("file", "pnb_statement.pdf", "application/pdf", pdfBytes);
        List<RawTransactionDto> results = pdfParserService.parse(file);
        assertEquals(4, results.size());

        // Row 1: Arti Rai gets its own prefix and does NOT leak Vendiman from row 2
        assertEquals("02-12-2026", results.get(0).getRawDate());
        assertTrue(results.get(0).getDescription().contains("ARTI RAI"));
        assertFalse(results.get(0).getDescription().contains("Vendiman"));
        assertEquals(new BigDecimal("443.00"), results.get(0).getAmount());
        assertEquals("DEBIT", results.get(0).getTransactionType());

        // Row 2: Vendiman attaches to the actual ₹50 row
        assertEquals("02-12-2026", results.get(1).getRawDate());
        assertTrue(results.get(1).getDescription().contains("Vendiman"));
        assertEquals(new BigDecimal("50.00"), results.get(1).getAmount());
        assertEquals("DEBIT", results.get(1).getTransactionType());

        // Row 3: Ravi Kant Tripathi starts with From: so stays clean and keeps its own row without Vendiman
        assertEquals("19-11-2026", results.get(2).getRawDate());
        assertTrue(results.get(2).getDescription().contains("RAVI KANT TRIPATHI"));
        assertFalse(results.get(2).getDescription().contains("Vendiman"));
        assertEquals(new BigDecimal("6000.00"), results.get(2).getAmount());
        assertEquals("CREDIT", results.get(2).getTransactionType());

        // Row 4: Vendiman attaches cleanly to the ₹40 row
        assertEquals("19-11-2026", results.get(3).getRawDate());
        assertTrue(results.get(3).getDescription().contains("Vendiman"));
        assertEquals(new BigDecimal("40.00"), results.get(3).getAmount());
        assertEquals("DEBIT", results.get(3).getTransactionType());
    }
}
