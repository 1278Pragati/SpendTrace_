package com.spendtrace.service.parser;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StatementParserFactory {

    private final List<StatementParser> parsers;

    // Spring automatically injects all beans implementing StatementParser (CsvParserService & PdfParserService)
    public StatementParserFactory(List<StatementParser> parsers) {
        this.parsers = parsers;
    }

    public StatementParser getParser(String fileName) {
        if (fileName == null || !fileName.contains(".")) {
            throw new IllegalArgumentException("Invalid file name");
        }

        String extension = fileName.substring(fileName.lastIndexOf(".") + 1).toLowerCase();

        return parsers.stream()
                .filter(parser -> parser.supports(extension))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported file type: ." + extension));
    }
}