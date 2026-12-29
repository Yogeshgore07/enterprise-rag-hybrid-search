package com.yogesh.ragassistant.rag.parser;

import com.yogesh.ragassistant.exception.DocumentProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Layout-aware PDF Document Parser using Apache PDFBox 3.x.
 * Inspects font size and boldness signals per line to structurally tag visual headings
 * (prefixed with "# ") so messy PDFs without explicit Markdown or numbered headings
 * still benefit from section-aware chunking.
 */
@Component
@Slf4j
public class PdfDocumentParser implements DocumentParser {

    @Override
    public boolean supports(String fileExtension) {
        return "pdf".equalsIgnoreCase(fileExtension);
    }

    @Override
    public ParsedDocument parse(InputStream inputStream, String filename) {
        log.info("Parsing PDF document with layout-aware heading detection: {}", filename);
        List<ParsedDocument.ParsedPage> pages = new ArrayList<>();

        try {
            byte[] bytes = inputStream.readAllBytes();
            try (PDDocument document = Loader.loadPDF(bytes)) {
                int totalPages = document.getNumberOfPages();

                for (int pageNum = 1; pageNum <= totalPages; pageNum++) {
                    LayoutAwarePdfStripper stripper = new LayoutAwarePdfStripper();
                    stripper.setStartPage(pageNum);
                    stripper.setEndPage(pageNum);
                    stripper.getText(document);

                    String pageText = stripper.buildStructuredText();
                    String cleanedText = cleanText(pageText);
                    if (!cleanedText.isBlank()) {
                        pages.add(new ParsedDocument.ParsedPage(pageNum, cleanedText));
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Failed to parse PDF document {}: {}", filename, ex.getMessage(), ex);
            throw new DocumentProcessingException("Error parsing PDF file: " + filename, ex);
        }

        return ParsedDocument.builder()
                .filename(filename)
                .pages(pages)
                .build();
    }

    private String cleanText(String text) {
        if (text == null) return "";

        return text.replace("\u0000", "")
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\n{3,}", "\n\n")
                .trim();
    }

    /**
     * Captures per-line font size and boldness metadata from PDFBox TextPosition glyphs
     * to detect structural headings relative to each page's median body font size.
     */
    static class LayoutAwarePdfStripper extends PDFTextStripper {

        record StyledLine(String text, float avgFontSize, boolean bold) {}

        private final List<StyledLine> lines = new ArrayList<>();

        LayoutAwarePdfStripper() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
            String trimmed = text != null ? text.trim() : "";
            if (!trimmed.isEmpty() && textPositions != null && !textPositions.isEmpty()) {
                float sizeSum = 0f;
                int sizeCount = 0;
                int boldCount = 0;

                for (TextPosition tp : textPositions) {
                    if (tp.getUnicode() == null || tp.getUnicode().isBlank()) continue;
                    float fontSize = tp.getFontSizeInPt();
                    if (fontSize > 0) {
                        sizeSum += fontSize;
                        sizeCount++;
                    }
                    String fontName = tp.getFont() != null && tp.getFont().getName() != null
                            ? tp.getFont().getName().toLowerCase(Locale.ROOT)
                            : "";
                    if (fontName.contains("bold") || fontName.contains("heavy") || fontName.contains("black")) {
                        boldCount++;
                    }
                }

                float avgSize = sizeCount > 0 ? sizeSum / sizeCount : 11f;
                boolean isBold = sizeCount > 0 && (boldCount * 2 >= sizeCount);
                lines.add(new StyledLine(trimmed, avgSize, isBold));
            }
            super.writeString(text, textPositions);
        }

        String buildStructuredText() {
            if (lines.isEmpty()) return "";

            // Compute median body font size across the page
            List<Float> sizes = new ArrayList<>(lines.size());
            for (StyledLine l : lines) {
                sizes.add(l.avgFontSize());
            }
            Collections.sort(sizes);
            float medianFontSize = sizes.get(sizes.size() / 2);

            StringBuilder sb = new StringBuilder();
            for (StyledLine line : lines) {
                String t = line.text();
                boolean looksLikeHeading = t.length() >= 3
                        && t.length() <= 95
                        && !t.endsWith(".")
                        && !t.startsWith("#")
                        && (line.avgFontSize() >= medianFontSize * 1.18f
                            || (line.bold() && line.avgFontSize() >= medianFontSize * 1.05f));

                if (looksLikeHeading) {
                    sb.append("\n# ").append(t).append("\n");
                } else {
                    sb.append(t).append("\n");
                }
            }
            return sb.toString();
        }
    }
}
