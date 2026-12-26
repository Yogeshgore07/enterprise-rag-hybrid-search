package com.yogesh.ragassistant.rag.parser;

import com.yogesh.ragassistant.exception.DocumentProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Parser for Microsoft Excel (.xlsx) workbooks using Apache POI XSSF.
 * Extracts each worksheet as a structured section with header-aware row formatting.
 */
@Component
@Slf4j
public class XlsxDocumentParser implements DocumentParser {

    @Override
    public boolean supports(String fileExtension) {
        return "xlsx".equalsIgnoreCase(fileExtension);
    }

    @Override
    public ParsedDocument parse(InputStream inputStream, String filename) {
        log.info("Parsing XLSX workbook: {}", filename);
        List<ParsedDocument.ParsedPage> pages = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();

        try (Workbook workbook = new XSSFWorkbook(inputStream)) {
            int numberOfSheets = workbook.getNumberOfSheets();

            for (int sheetIdx = 0; sheetIdx < numberOfSheets; sheetIdx++) {
                Sheet sheet = workbook.getSheetAt(sheetIdx);
                if (sheet == null) continue;

                String sheetName = sheet.getSheetName();
                StringBuilder sheetContent = new StringBuilder();
                sheetContent.append("# Sheet: ").append(sheetName).append("\n\n");

                List<String> headers = new ArrayList<>();
                boolean headerCaptured = false;
                int dataRows = 0;

                for (Row row : sheet) {
                    if (row == null) continue;

                    int lastCellNum = row.getLastCellNum();
                    if (lastCellNum <= 0) continue;

                    List<String> values = new ArrayList<>();
                    boolean hasNonBlank = false;
                    for (int c = 0; c < lastCellNum; c++) {
                        Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                        String val = cell != null ? formatter.formatCellValue(cell).trim() : "";
                        if (!val.isEmpty()) {
                            hasNonBlank = true;
                        }
                        values.add(val);
                    }

                    if (!hasNonBlank) continue;

                    if (!headerCaptured) {
                        headers = values;
                        headerCaptured = true;
                        sheetContent.append("Columns: ").append(String.join(" | ", headers)).append("\n\n");
                    } else {
                        List<String> pairs = new ArrayList<>();
                        for (int c = 0; c < values.size(); c++) {
                            String val = values.get(c);
                            if (val.isEmpty()) continue;
                            String header = (c < headers.size() && !headers.get(c).isEmpty())
                                    ? headers.get(c)
                                    : "Col" + (c + 1);
                            pairs.add(header + ": " + val);
                        }
                        if (!pairs.isEmpty()) {
                            sheetContent.append("- ").append(String.join(" | ", pairs)).append("\n");
                            dataRows++;
                        }
                    }
                }

                if (headerCaptured || dataRows > 0) {
                    pages.add(new ParsedDocument.ParsedPage(sheetIdx + 1, sheetContent.toString().trim()));
                }
            }

            log.info("Extracted {} sheets from XLSX '{}'", pages.size(), filename);
        } catch (Exception ex) {
            log.error("Failed to parse XLSX workbook {}: {}", filename, ex.getMessage(), ex);
            throw new DocumentProcessingException("Error parsing XLSX file: " + filename, ex);
        }

        return ParsedDocument.builder()
                .filename(filename)
                .pages(pages)
                .build();
    }
}
