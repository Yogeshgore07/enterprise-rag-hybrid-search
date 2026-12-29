package com.yogesh.ragassistant.retriever;

import com.yogesh.ragassistant.citation.CitationVerificationService;
import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.rag.chunking.SectionType;
import com.yogesh.ragassistant.repository.DocumentChunkRepository;
import com.yogesh.ragassistant.util.VectorUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Hybrid Retriever combining pgvector Cosine Similarity and PostgreSQL Full-Text Search.
 *
 * Supports:
 * - Weighted Linear Fusion with Min-Max score normalization ("weighted")
 * - Reciprocal Rank Fusion ("rrf") for robustness on zero-lexical-overlap paraphrased queries
 * - Section-type ranking priors (down-weighting CHANGELOG, FOOTNOTE, and TOC chunks)
 * - Query-centered snippet extraction
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HybridRetriever {

    private final DocumentChunkRepository chunkRepository;
    private final RagProperties ragProperties;

    @Transactional(readOnly = true)
    public List<RetrievedChunk> retrieve(String query,
                                         float[] queryEmbedding,
                                         UUID documentIdFilter,
                                         Integer topKOverride,
                                         Double vectorWeightOverride,
                                         Double keywordWeightOverride) {
        return retrieve(query, queryEmbedding, documentIdFilter, null, topKOverride, vectorWeightOverride, keywordWeightOverride);
    }

    @Transactional(readOnly = true)
    public List<RetrievedChunk> retrieve(String query,
                                         float[] queryEmbedding,
                                         UUID documentIdFilter,
                                         UUID userIdFilter,
                                         Integer topKOverride,
                                         Double vectorWeightOverride,
                                         Double keywordWeightOverride) {

        int topK = topKOverride != null ? topKOverride : ragProperties.getRetrieval().getTopK();
        double vectorWeight = vectorWeightOverride != null ? vectorWeightOverride : ragProperties.getRetrieval().getVectorWeight();
        double keywordWeight = keywordWeightOverride != null ? keywordWeightOverride : ragProperties.getRetrieval().getKeywordWeight();
        double minScoreThreshold = ragProperties.getRetrieval().getMinScoreThreshold();
        String fusionStrategy = ragProperties.getRetrieval().getFusionStrategy();
        int rrfK = Math.max(1, ragProperties.getRetrieval().getRrfK());
        boolean sectionPriorEnabled = ragProperties.getRetrieval().isSectionPriorEnabled();

        long startTime = System.currentTimeMillis();

        // 1. Semantic Search
        String vectorString = VectorUtils.toPgVectorString(queryEmbedding);
        List<DocumentChunkRepository.ChunkSearchResult> semanticResults = List.of();
        try {
            semanticResults = chunkRepository.searchSemantic(vectorString, documentIdFilter, userIdFilter, topK);
        } catch (Exception ex) {
            log.warn("Semantic search failed or returned no results: {}", ex.getMessage());
        }

        // 2. Keyword Search
        List<DocumentChunkRepository.ChunkSearchResult> keywordResults = List.of();
        try {
            keywordResults = chunkRepository.searchKeyword(query, documentIdFilter, userIdFilter, topK);
        } catch (Exception ex) {
            log.warn("Keyword search failed or returned no results: {}", ex.getMessage());
        }

        log.debug("Retrieved {} semantic candidates and {} keyword candidates in {} ms",
                semanticResults.size(), keywordResults.size(), (System.currentTimeMillis() - startTime));

        if (semanticResults.isEmpty() && keywordResults.isEmpty()) {
            return List.of();
        }

        boolean useRrf = "rrf".equalsIgnoreCase(fusionStrategy);
        Map<UUID, Double> normalizedSemanticScores = useRrf ? Map.of() : normalizeScores(semanticResults);
        Map<UUID, Double> normalizedKeywordScores = useRrf ? Map.of() : normalizeScores(keywordResults);
        double maxRrfDenom = (vectorWeight + keywordWeight) / (rrfK + 1.0);

        Map<UUID, RetrievedChunk> mergedMap = new HashMap<>();

        // Process semantic candidates (already ordered by rank 1..N)
        for (int idx = 0; idx < semanticResults.size(); idx++) {
            DocumentChunkRepository.ChunkSearchResult res = semanticResults.get(idx);
            UUID chunkId = res.getId();
            double semContrib = useRrf
                    ? (vectorWeight / (rrfK + idx + 1.0)) / Math.max(maxRrfDenom, 1e-9)
                    : normalizedSemanticScores.getOrDefault(chunkId, 0.0) * vectorWeight;

            String secType = resolveSectionType(res);
            RetrievedChunk chunk = RetrievedChunk.builder()
                    .chunkId(chunkId)
                    .documentId(res.getDocumentId())
                    .documentTitle(res.getDocumentTitle())
                    .pageNumber(res.getPageNumber())
                    .chunkIndex(res.getChunkIndex())
                    .chunkText(res.getChunkText())
                    .sectionType(secType)
                    .semanticScore(res.getScore())
                    .keywordScore(0.0)
                    .hybridScore(semContrib)
                    .snippet(createSnippet(res.getChunkText(), query))
                    .build();

            mergedMap.put(chunkId, chunk);
        }

        // Process keyword candidates (already ordered by rank 1..N)
        for (int idx = 0; idx < keywordResults.size(); idx++) {
            DocumentChunkRepository.ChunkSearchResult res = keywordResults.get(idx);
            UUID chunkId = res.getId();
            double kwContrib = useRrf
                    ? (keywordWeight / (rrfK + idx + 1.0)) / Math.max(maxRrfDenom, 1e-9)
                    : normalizedKeywordScores.getOrDefault(chunkId, 0.0) * keywordWeight;

            if (mergedMap.containsKey(chunkId)) {
                RetrievedChunk existing = mergedMap.get(chunkId);
                existing.setKeywordScore(res.getScore());
                existing.setHybridScore(existing.getHybridScore() + kwContrib);
            } else {
                String secType = resolveSectionType(res);
                RetrievedChunk chunk = RetrievedChunk.builder()
                        .chunkId(chunkId)
                        .documentId(res.getDocumentId())
                        .documentTitle(res.getDocumentTitle())
                        .pageNumber(res.getPageNumber())
                        .chunkIndex(res.getChunkIndex())
                        .chunkText(res.getChunkText())
                        .sectionType(secType)
                        .semanticScore(0.0)
                        .keywordScore(res.getScore())
                        .hybridScore(kwContrib)
                        .snippet(createSnippet(res.getChunkText(), query))
                        .build();

                mergedMap.put(chunkId, chunk);
            }
        }

        // Apply section-type ranking prior (GOVERNING_CLAUSE=1.0, CHANGELOG=0.45, FOOTNOTE=0.55, TOC=0.35)
        if (sectionPriorEnabled) {
            for (RetrievedChunk chunk : mergedMap.values()) {
                double prior = SectionType.fromStringOrDefault(chunk.getSectionType()).getRankingMultiplier();
                chunk.setHybridScore(chunk.getHybridScore() * prior);
            }
        }

        // Filter and sort descending
        List<RetrievedChunk> ranked = mergedMap.values().stream()
                .filter(c -> c.getHybridScore() >= minScoreThreshold)
                .sorted((a, b) -> Double.compare(b.getHybridScore(), a.getHybridScore()))
                .limit(topK)
                .toList();

        long totalDuration = System.currentTimeMillis() - startTime;
        log.info("Hybrid search [strategy={}, sectionPrior={}] returned {} ranked chunks for query '{}' in {} ms",
                fusionStrategy, sectionPriorEnabled, ranked.size(), query, totalDuration);

        return ranked;
    }

    private String resolveSectionType(DocumentChunkRepository.ChunkSearchResult res) {
        try {
            String t = res.getSectionType();
            return (t != null && !t.isBlank()) ? t : SectionType.GOVERNING_CLAUSE.name();
        } catch (Exception ex) {
            return SectionType.GOVERNING_CLAUSE.name();
        }
    }

    private Map<UUID, Double> normalizeScores(List<DocumentChunkRepository.ChunkSearchResult> results) {
        if (results == null || results.isEmpty()) {
            return Map.of();
        }

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;

        for (DocumentChunkRepository.ChunkSearchResult r : results) {
            double s = r.getScore() != null ? r.getScore() : 0.0;
            if (s < min) min = s;
            if (s > max) max = s;
        }

        Map<UUID, Double> normalized = new HashMap<>();
        double range = max - min;

        for (DocumentChunkRepository.ChunkSearchResult r : results) {
            double s = r.getScore() != null ? r.getScore() : 0.0;
            double norm = range > 0.00001 ? (s - min) / range : 1.0;
            normalized.put(r.getId(), norm);
        }

        return normalized;
    }

    private String createSnippet(String text, String query) {
        return CitationVerificationService.extractQueryCenteredSnippet(
                text, query, CitationVerificationService.DEFAULT_SNIPPET_LENGTH);
    }
}
