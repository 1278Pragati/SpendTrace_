package com.spendtrace.service.parser;

import com.spendtrace.dto.RawTransactionDto;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface StatementParser {

    // Parses the file and returns raw extracted transaction DTOs
    List<RawTransactionDto> parse(MultipartFile file);

    // Optional password overload for encrypted statements (e.g. official bank PDFs)
    default List<RawTransactionDto> parse(MultipartFile file, String password) {
        return parse(file);
    }

    // Helps the factory decide which parser to use based on file extension (.csv vs .pdf)
    boolean supports(String fileExtension);
}
