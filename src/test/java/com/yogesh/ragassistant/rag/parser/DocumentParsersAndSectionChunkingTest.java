package com.yogesh.ragassistant.rag.parser;

import com.yogesh.ragassistant.rag.chunking.ChunkWithMetadata;
import com.yogesh.ragassistant.rag.chunking.RecursiveCharacterTextSplitter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DocumentParsersAndSectionChunkingTest {

    @Test
    @DisplayName("PptxDocumentParser should extract slide text per slide")
    void testPptxParsing() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XMLSlideShow ppt = new XMLSlideShow()) {
            XSLFSlide slide1 = ppt.createSlide();
            XSLFTextBox box1 = slide1.createTextBox();
            box1.setText("Cloud Architecture Overview\nPostgreSQL pgvector powers semantic retrieval.");

            XSLFSlide slide2 = ppt.createSlide();
            XSLFTextBox box2 = slide2.createTextBox();
            box2.setText("Security Controls\nAll API keys rotate every 90 days.");

            ppt.write(out);
        }

        PptxDocumentParser parser = new PptxDocumentParser();
        assertTrue(parser.supports("pptx"));
        assertFalse(parser.supports("pdf"));

        ParsedDocument doc = parser.parse(new ByteArrayInputStream(out.toByteArray()), "deck.pptx");
        assertEquals(2, doc.getPages().size());
        assertEquals(1, doc.getPages().get(0).getPageNumber());
        assertTrue(doc.getPages().get(0).getContent().contains("pgvector"));
        assertTrue(doc.getPages().get(1).getContent().contains("90 days"));
    }

    @Test
    @DisplayName("XlsxDocumentParser should extract worksheets with column headers")
    void testXlsxParsing() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("SLA Tiers");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Tier");
            header.createCell(1).setCellValue("Uptime SLA");
            header.createCell(2).setCellValue("Response Time");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("Enterprise");
            row1.createCell(1).setCellValue("99.99%");
            row1.createCell(2).setCellValue("15 minutes");

            wb.write(out);
        }

        XlsxDocumentParser parser = new XlsxDocumentParser();
        assertTrue(parser.supports("xlsx"));
        assertFalse(parser.supports("csv"));

        ParsedDocument doc = parser.parse(new ByteArrayInputStream(out.toByteArray()), "sla.xlsx");
        assertEquals(1, doc.getPages().size());
        String content = doc.getPages().get(0).getContent();
        assertTrue(content.contains("# Sheet: SLA Tiers"));
        assertTrue(content.contains("Tier: Enterprise"));
        assertTrue(content.contains("Uptime SLA: 99.99%"));
    }

    @Test
    @DisplayName("Section-aware chunker should isolate sections and enforce 400-word max")
    void testSectionAwareChunkingMaxWords() {
        RecursiveCharacterTextSplitter splitter = new RecursiveCharacterTextSplitter(
                800, 50, 400, true, List.of("\n\n", "\n", ". ", " ", ""));

        StringBuilder longSection = new StringBuilder("# Section 1: Access Control\n\n");
        for (int i = 0; i < 55; i++) {
            longSection.append("All production service accounts must enforce least privilege and rotate tokens quarterly. ");
        }
        String secondSection = "\n\n# Section 2: Incident Response\n\n" +
                "Critical security incidents must be escalated to the SOC within 15 minutes of detection.";

        List<ChunkWithMetadata> chunks = splitter.splitTextWithMetadata(
                longSection.toString() + secondSection, "Policy.pdf", 1, 0);

        assertTrue(chunks.size() >= 3);
        for (ChunkWithMetadata chunk : chunks) {
            int words = RecursiveCharacterTextSplitter.countWords(chunk.getText());
            assertTrue(words <= 400, "Chunk exceeded 400 words: " + words);
        }

        ChunkWithMetadata lastChunk = chunks.get(chunks.size() - 1);
        assertEquals("Section 2: Incident Response", lastChunk.getHeading());
        assertTrue(lastChunk.getText().contains("15 minutes"));
    }
}
