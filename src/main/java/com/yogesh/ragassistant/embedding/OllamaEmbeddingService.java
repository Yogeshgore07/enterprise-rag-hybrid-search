package com.yogesh.ragassistant.embedding;

import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.exception.EmbeddingGenerationException;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

/**
 * Real semantic embedding provider backed by Ollama (default: EmbeddingGemma).
 * Uses Ollama's batch /api/embed endpoint and preserves cosine similarity when aligning
 * vectors to the configured pgvector column dimension.
 */
@Service("ollamaEmbeddingService")
@RequiredArgsConstructor
@Slf4j
public class OllamaEmbeddingService implements EmbeddingService {

    private final RagProperties ragProperties;
    private final RestClient restClient;

    @Override
    public float[] generateEmbedding(String text) {
        List<float[]> results = generateEmbeddings(List.of(text == null ? "" : text));
        if (results.isEmpty()) {
            throw new EmbeddingGenerationException("Ollama returned no embedding vector");
        }
        return results.get(0);
    }

    @Override
    public List<float[]> generateEmbeddings(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }

        RagProperties.Embedding.Ollama config = ragProperties.getEmbedding().getOllama();
        int targetDim = getDimension();

        try {
            long startTime = System.currentTimeMillis();
            OllamaEmbedRequest request = new OllamaEmbedRequest(config.getModel(), texts);

            OllamaEmbedResponse response = restClient.post()
                    .uri(config.getBaseUrl() + "/api/embed")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(OllamaEmbedResponse.class);

            if (response == null || response.getEmbeddings() == null || response.getEmbeddings().size() != texts.size()) {
                throw new EmbeddingGenerationException("Ollama /api/embed returned an unexpected response size");
            }

            List<float[]> vectors = new ArrayList<>(response.getEmbeddings().size());
            for (List<Double> raw : response.getEmbeddings()) {
                vectors.add(alignAndNormalize(raw, targetDim));
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("Ollama [{}] generated {} embeddings (dim={}) in {} ms",
                    config.getModel(), vectors.size(), targetDim, duration);

            return vectors;
        } catch (EmbeddingGenerationException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Ollama embedding generation failed [model={}]: {}", config.getModel(), ex.getMessage(), ex);
            throw new EmbeddingGenerationException(
                    "Failed to generate embeddings from Ollama (" + config.getModel() + "): " + ex.getMessage(), ex);
        }
    }

    /**
     * Converts raw embedding list to a unit-normalized float array of targetDim.
     * Note: Zero-padding when rawDim < targetDim preserves exact cosine similarity
     * because both dot product and L2 norm remain mathematically invariant.
     */
    float[] alignAndNormalize(List<Double> raw, int targetDim) {
        float[] vector = new float[targetDim];
        int copyLen = Math.min(raw.size(), targetDim);
        double normSq = 0.0;

        for (int i = 0; i < copyLen; i++) {
            float val = raw.get(i).floatValue();
            vector[i] = val;
            normSq += val * val;
        }

        double norm = Math.sqrt(normSq);
        if (norm > 0.0) {
            for (int i = 0; i < copyLen; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
        }
        return vector;
    }

    @Override
    public int getDimension() {
        return ragProperties.getEmbedding().getDimension();
    }

    @Override
    public String getProviderName() {
        return "ollama:" + ragProperties.getEmbedding().getOllama().getModel();
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class OllamaEmbedRequest {
        private String model;
        private List<String> input;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OllamaEmbedResponse {
        private String model;
        private List<List<Double>> embeddings;
    }
}
