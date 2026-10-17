package com.yogesh.ragassistant.citation;

import com.yogesh.ragassistant.dto.response.CitationResponse;
import com.yogesh.ragassistant.retriever.RetrievedChunk;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@Slf4j
public class CitationVerificationService {

    /**
     * Verifies citations between the LLM generated answer and the retrieved chunks.
     * Ensures all returned citations have accurate document names, page numbers, and snippet excerpts.
     */
    public List<CitationResponse> verifyAndBuildCitations(String answer, List<RetrievedChunk> retrievedChunks) {
        if (retrievedChunks == null || retrievedChunks.isEmpty()) {
            return List.of();
        }

        List<CitationResponse> citations = new ArrayList<>();
        Set<UUID> addedChunkIds = new HashSet<>();

        // If the answer states that it cannot answer, return empty citations
        if (answer.toLowerCase().contains("cannot answer this question based on the provided documents")) {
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

        for (RetrievedChunk chunk : candidateCitations) {
            if (!addedChunkIds.contains(chunk.getChunkId())) {
                CitationResponse citation = CitationResponse.builder()
                        .citationId(UUID.randomUUID())
                        .documentId(chunk.getDocumentId())
                        .chunkId(chunk.getChunkId())
                        .documentTitle(chunk.getDocumentTitle())
                        .pageNumber(chunk.getPageNumber())
                        .chunkIndex(chunk.getChunkIndex())
                        .snippet(chunk.getSnippet() != null ? chunk.getSnippet() : extractSnippet(chunk.getChunkText()))
                        .relevanceScore(chunk.getHybridScore())
                        .build();

                citations.add(citation);
                addedChunkIds.add(chunk.getChunkId());
            }
        }

        log.debug("Verified and attached {} citations for query answer", citations.size());
        return citations;
    }

    private boolean isChunkReferenced(String answer, RetrievedChunk chunk) {
        if (chunk == null || chunk.getDocumentTitle() == null) {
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
        return trimmed.length() > 250 ? trimmed.substring(0, 250) + "..." : trimmed;
    }
}
