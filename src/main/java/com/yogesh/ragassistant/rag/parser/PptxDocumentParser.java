package com.yogesh.ragassistant.rag.parser;

import com.yogesh.ragassistant.exception.DocumentProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xslf.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Parser for Microsoft PowerPoint (.pptx) presentations using Apache POI XSLF.
 * Extracts slide titles, text boxes, tables, and speaker notes on a per-slide basis.
 */
@Component
@Slf4j
public class PptxDocumentParser implements DocumentParser {

    @Override
    public boolean supports(String fileExtension) {
        return "pptx".equalsIgnoreCase(fileExtension);
    }

    @Override
    public ParsedDocument parse(InputStream inputStream, String filename) {
        log.info("Parsing PPTX presentation: {}", filename);
        List<ParsedDocument.ParsedPage> pages = new ArrayList<>();

        try (XMLSlideShow ppt = new XMLSlideShow(inputStream)) {
            List<XSLFSlide> slides = ppt.getSlides();

            for (int i = 0; i < slides.size(); i++) {
                XSLFSlide slide = slides.get(i);
                int slideNumber = i + 1;
                StringBuilder slideContent = new StringBuilder();

                String slideTitle = slide.getTitle();
                if (slideTitle != null && !slideTitle.isBlank()) {
                    slideContent.append("# Slide ").append(slideNumber).append(": ").append(slideTitle.trim()).append("\n\n");
                } else {
                    slideContent.append("# Slide ").append(slideNumber).append("\n\n");
                }

                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape textShape) {
                        String text = textShape.getText();
                        if (text != null && !text.isBlank()) {
                            // Avoid duplicating the slide title
                            if (slideTitle != null && text.trim().equals(slideTitle.trim())) {
                                continue;
                            }
                            slideContent.append(text.trim()).append("\n\n");
                        }
                    } else if (shape instanceof XSLFTable table) {
                        slideContent.append("[TABLE DATA]\n");
                        for (XSLFTableRow row : table.getRows()) {
                            List<String> cells = new ArrayList<>();
                            for (XSLFTableCell cell : row.getCells()) {
                                String cellText = cell.getText();
                                cells.add(cellText != null ? cellText.trim().replaceAll("\\s+", " ") : "");
                            }
                            slideContent.append(String.join(" | ", cells)).append("\n");
                        }
                        slideContent.append("[END TABLE DATA]\n\n");
                    }
                }

                // Extract speaker notes if present
                XSLFNotes notes = slide.getNotes();
                if (notes != null) {
                    StringBuilder notesText = new StringBuilder();
                    for (XSLFShape shape : notes.getShapes()) {
                        if (shape instanceof XSLFTextShape textShape) {
                            String text = textShape.getText();
                            if (text != null && !text.isBlank() && !text.trim().matches("^\\d+$")) {
                                notesText.append(text.trim()).append("\n");
                            }
                        }
                    }
                    if (!notesText.isEmpty()) {
                        slideContent.append("## Speaker Notes\n").append(notesText.toString().trim()).append("\n");
                    }
                }

                String trimmed = slideContent.toString().trim();
                if (!trimmed.isEmpty()) {
                    pages.add(new ParsedDocument.ParsedPage(slideNumber, trimmed));
                }
            }

            log.info("Extracted {} slides from PPTX '{}'", pages.size(), filename);
        } catch (Exception ex) {
            log.error("Failed to parse PPTX presentation {}: {}", filename, ex.getMessage(), ex);
            throw new DocumentProcessingException("Error parsing PPTX file: " + filename, ex);
        }

        return ParsedDocument.builder()
                .filename(filename)
                .pages(pages)
                .build();
    }
}
