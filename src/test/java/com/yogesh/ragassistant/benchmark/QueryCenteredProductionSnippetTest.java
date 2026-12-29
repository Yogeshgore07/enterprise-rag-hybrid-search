package com.yogesh.ragassistant.benchmark;

import com.yogesh.ragassistant.citation.CitationVerificationService;
import com.yogesh.ragassistant.dto.response.CitationResponse;
import com.yogesh.ragassistant.retriever.RetrievedChunk;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that query-centered snippet extraction in CitationVerificationService
 * surfaces supporting rows/clauses located past the 250-character prefix boundary.
 */
class QueryCenteredProductionSnippetTest {

    private static final String TITLE = "Employee Benefits and Leave Policy";
    private static final List<String> ROWS = List.of(
            "Software Engineer,25,1200,Platinum,16",
            "Engineering Manager,28,1500,Platinum,18",
            "Product Manager,25,1200,Gold,16",
            "Data Scientist,25,1200,Platinum,16",
            "Sales Executive,20,800,Silver,12"
    );

    private final CitationVerificationService service = new CitationVerificationService();

    @Test
    @DisplayName("Query-centered snippet surfaces 25/25 raw CSV rows even past 250-char padding")
    void testQueryCenteredRawCsvRows() {
        int visible = 0;
        for (String row : ROWS) {
            String role = row.split(",")[0];
            for (int padding : List.of(0, 100, 225, 250, 400)) {
                String text = (padding == 0 ? "" : "x".repeat(padding) + "\n") + String.join("\n", ROWS);
                RetrievedChunk chunk = RetrievedChunk.builder()
                        .documentTitle(TITLE)
                        .documentId(UUID.nameUUIDFromBytes(TITLE.getBytes(StandardCharsets.UTF_8)))
                        .chunkId(UUID.randomUUID())
                        .pageNumber(1)
                        .chunkIndex(1)
                        .chunkText(text)
                        .snippet(null)
                        .hybridScore(1.0)
                        .build();

                String query = "What is the annual PTO and stipend for " + role + "?";
                String answer = role + " details [" + TITLE + ", Page: 1, Chunk: 1]";
                List<CitationResponse> out = service.verifyAndBuildCitations(answer, List.of(chunk), query);

                assertEquals(1, out.size());
                assertTrue(out.getFirst().getSnippet().lines().anyMatch(row::equals),
                        "Expected exact row to be visible for " + role + " at padding=" + padding);
                visible++;
            }
        }
        assertEquals(25, visible);
    }

    @Test
    @DisplayName("Query-centered snippet surfaces 25/25 CsvDocumentParser-formatted rows past 250-char padding")
    void testQueryCenteredParserShapedRows() {
        List<String> rendered = ROWS.stream().map(row -> {
            String[] p = row.split(",");
            return "Role: " + p[0] + ", Annual_PTO_Days: " + p[1] + ", Remote_Stipend_USD: " + p[2]
                    + ", Health_Tier: " + p[3] + ", Parental_Leave_Weeks: " + p[4];
        }).toList();

        int visible = 0;
        for (int i = 0; i < ROWS.size(); i++) {
            String role = ROWS.get(i).split(",")[0];
            String expected = rendered.get(i);
            for (int padding : List.of(0, 100, 225, 250, 400)) {
                String text = (padding == 0 ? "" : "x".repeat(padding) + "\n") + String.join("\n", rendered);
                String snippet = CitationVerificationService.extractQueryCenteredSnippet(
                        text, "What is the PTO and stipend for " + role + "?", 250);
                assertEquals(expected, snippet);
                visible++;
            }
        }
        assertEquals(25, visible);
    }

    @Test
    @DisplayName("Falls back cleanly to 250-char prefix when query is blank or has no matching terms")
    void testFallbackToPrefixWhenNoMatch() {
        String longText = "Introductory policy clause. ".repeat(20);
        String fallback = CitationVerificationService.extractQueryCenteredSnippet(longText, "", 250);
        assertEquals(longText.trim().substring(0, 250) + "...", fallback);
    }
}
