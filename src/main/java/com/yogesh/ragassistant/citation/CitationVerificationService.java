package com.yogesh.ragassistant.citation;

import com.yogesh.ragassistant.dto.response.CitationResponse;
import com.yogesh.ragassistant.retriever.RetrievedChunk;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@Slf4j
public class CitationVerificationService {

    public static final int DEFAULT_SNIPPET_LENGTH = 250;

    private static final Set<String> STOPWORDS = Set.of(
            "a", "an", "the", "is", "are", "was", "were", "be", "been", "being",
            "have", "has", "had", "do", "does", "did", "will", "would", "shall",
            "should", "can", "could", "may", "might", "to", "of", "in", "for",
            "on", "with", "at", "by", "from", "as", "into", "about", "and", "or",
            "but", "if", "when", "what", "which", "who", "this", "that", "these",
            "those", "how", "many", "much", "their", "our", "your", "it", "they"
    );

    /**
     * Verifies citations between the LLM generated answer and the retrieved chunks.
     * Ensures all returned citations have accurate document names, page numbers, and snippet excerpts.
     */
    public List<CitationResponse> verifyAndBuildCitations(String answer, List<RetrievedChunk> retrievedChunks) {
        return verifyAndBuildCitations(answer, retrievedChunks, null);
    }

    /**
     * Verifies citations and extracts query-centered snippets (up to 250 chars) so supporting
     * rows or clauses located deeper in a chunk are not lost to prefix truncation.
     */
    public List<CitationResponse> verifyAndBuildCitations(String answer,
                                                          List<RetrievedChunk> retrievedChunks,
                                                          String userQuery) {
        if (retrievedChunks == null || retrievedChunks.isEmpty()) {
            return List.of();
        }

        List<CitationResponse> citations = new ArrayList<>();
        Set<UUID> addedChunkIds = new HashSet<>();

        // If the answer states that it cannot answer, return empty citations
        if (answer != null && answer.toLowerCase().contains("cannot answer this question based on the provided documents")) {
            return List.of();
        }

        // 1. First pass: detect all chunks explicitly referenced in the generated answer
        List<RetrievedChunk> candidateCitations = new ArrayList<>();
        for (RetrievedChunk chunk : retrievedChunks) {
            if (isChunkReferenced(answer, chunk)) {
                candidateCitations.add(chunk);
            }
        }

        // If no explicit chunk markers were found, fall back to top contributing candidate chunks (up to 2)
        if (candidateCitations.isEmpty()) {
            candidateCitations = retrievedChunks.stream().limit(2).toList();
        }

        boolean useQueryCentered = userQuery != null && !userQuery.isBlank();

        for (RetrievedChunk chunk : candidateCitations) {
            if (!addedChunkIds.contains(chunk.getChunkId())) {
                String resolvedSnippet;
                if (chunk.getSnippet() != null) {
                    resolvedSnippet = chunk.getSnippet();
                } else if (useQueryCentered) {
                    resolvedSnippet = extractQueryCenteredSnippet(chunk.getChunkText(), userQuery, DEFAULT_SNIPPET_LENGTH);
                } else {
                    resolvedSnippet = extractSnippet(chunk.getChunkText());
                }

                CitationResponse citation = CitationResponse.builder()
                        .citationId(UUID.randomUUID())
                        .documentId(chunk.getDocumentId())
                        .chunkId(chunk.getChunkId())
                        .documentTitle(chunk.getDocumentTitle())
                        .pageNumber(chunk.getPageNumber())
                        .chunkIndex(chunk.getChunkIndex())
                        .snippet(resolvedSnippet)
                        .relevanceScore(chunk.getHybridScore())
                        .build();

                citations.add(citation);
                addedChunkIds.add(chunk.getChunkId());
            }
        }

        log.debug("Verified and attached {} citations for query answer", citations.size());
        return citations;
    }

    /**
     * Selects a snippet of at most {@code maxLength} characters centered on the line or span
     * with the highest query-term overlap. Falls back to the leading prefix if no query terms match.
     */
    public static String extractQueryCenteredSnippet(String text, String query, int maxLength) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        if (query == null || query.isBlank()) {
            return trimmed.substring(0, maxLength) + "...";
        }

        List<String> queryTerms = tokenizeQuery(query);
        if (queryTerms.isEmpty()) {
            return trimmed.substring(0, maxLength) + "...";
        }

        // Score individual lines first (preserves complete structured CSV/table/policy rows)
        String[] lines = trimmed.split("\\r?\\n");
        String bestLine = null;
        int bestScore = 0;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            int score = scoreTextOverlap(line, queryTerms, query);
            if (score > bestScore) {
                bestScore = score;
                bestLine = line;
            }
        }

        if (bestLine != null && bestScore > 0) {
            if (bestLine.length() <= maxLength) {
                return bestLine;
            }
            return centerWindowOnMatch(bestLine, queryTerms, maxLength);
        }

        return trimmed.substring(0, maxLength) + "...";
    }

    private static List<String> tokenizeQuery(String query) {
        String[] raw = query.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim().split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String t : raw) {
            if (t.length() >= 2 && !STOPWORDS.contains(t) && !tokens.contains(t)) {
                tokens.add(t);
            }
        }
        return tokens;
    }

    private static int scoreTextOverlap(String candidate, List<String> queryTerms, String rawQuery) {
        String lower = candidate.toLowerCase(Locale.ROOT);
        int score = 0;
        for (String term : queryTerms) {
            if (lower.contains(term)) {
                score += 2;
            }
        }
        // Extra weight for adjacent bigram phrase matches (e.g., "engineering manager", "api key")
        for (int i = 0; i + 1 < queryTerms.size(); i++) {
            String bigram = queryTerms.get(i) + " " + queryTerms.get(i + 1);
            if (lower.contains(bigram)) {
                score += 5;
            }
        }
        String normalizedQuery = rawQuery.trim().toLowerCase(Locale.ROOT);
        if (normalizedQuery.length() >= 4 && lower.contains(normalizedQuery)) {
            score += 8;
        }
        return score;
    }

    private static String centerWindowOnMatch(String text, List<String> queryTerms, int maxLength) {
        String lower = text.toLowerCase(Locale.ROOT);
        int matchIdx = -1;
        for (String term : queryTerms) {
            int idx = lower.indexOf(term);
            if (idx >= 0 && (matchIdx < 0 || idx < matchIdx)) {
                matchIdx = idx;
            }
        }
        if (matchIdx < 0) {
            return text.substring(0, maxLength) + "...";
        }
        int start = Math.max(0, matchIdx - (maxLength / 3));
        int end = Math.min(text.length(), start + maxLength);
        if (end - start < maxLength) {
            start = Math.max(0, end - maxLength);
        }
        String slice = text.substring(start, end).trim();
        return (start > 0 ? "..." : "") + slice + (end < text.length() ? "..." : "");
    }

    private boolean isChunkReferenced(String answer, RetrievedChunk chunk) {
        if (answer == null || chunk == null || chunk.getDocumentTitle() == null) {
            return false;
        }
        String answerLower = answer.toLowerCase();
        String titleLower = chunk.getDocumentTitle().toLowerCase();

        // The document title MUST be present in the answer
        if (!answerLower.contains(titleLower)) {
            return false;
        }

        // If specific chunk index or page markers are present, verify they match this chunk
        String chunkMarker = "chunk: " + chunk.getChunkIndex();
        String pageMarker = "page: " + chunk.getPageNumber();

        boolean hasAnyChunkMarker = answerLower.contains("chunk:");
        boolean hasAnyPageMarker = answerLower.contains("page:");

        if (hasAnyChunkMarker && !answerLower.contains(chunkMarker)) {
            return false;
        }
        if (hasAnyPageMarker && !answerLower.contains(pageMarker)) {
            return false;
        }

        return true;
    }

    private String extractSnippet(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        return trimmed.length() > DEFAULT_SNIPPET_LENGTH
                ? trimmed.substring(0, DEFAULT_SNIPPET_LENGTH) + "..."
                : trimmed;
    }
}
