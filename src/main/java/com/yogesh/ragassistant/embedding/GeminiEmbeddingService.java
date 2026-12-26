package com.yogesh.ragassistant.embedding;

import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.exception.EmbeddingGenerationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Production text embedding service backed by Spring AI's OpenAI-compatible EmbeddingModel,
 * configured to target Google Gemini's free OpenAI-compatible API
 * (https://generativelanguage.googleapis.com/v1beta/openai/embeddings, model: gemini-embedding-001).
 */
@Service("geminiEmbeddingService")
@RequiredArgsConstructor
@Slf4j
public class GeminiEmbeddingService implements EmbeddingService {

    private final RagProperties ragProperties;
    private final EmbeddingModel embeddingModel;

    @Override
    public float[] generateEmbedding(String text) {
        List<float[]> vectors = generateEmbeddings(List.of(text == null ? "" : text));
        if (vectors.isEmpty()) {
            throw new EmbeddingGenerationException("Gemini EmbeddingModel returned an empty result");
        }
        return vectors.get(0);
    }

    @Override
    public List<float[]> generateEmbeddings(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }

        String apiKey = ragProperties.getEmbedding().getGemini().getApiKey();
        if (apiKey == null || apiKey.isBlank() || "not-configured".equals(apiKey)) {
            throw new EmbeddingGenerationException(
                    "GEMINI_API_KEY is missing. Please configure GEMINI_API_KEY in your .env or environment.");
        }

        int targetDim = getDimension();
        String modelName = ragProperties.getEmbedding().getGemini().getModel();

        try {
            long startTime = System.currentTimeMillis();
            EmbeddingResponse response = embeddingModel.embedForResponse(texts);

            if (response == null || response.getResults() == null || response.getResults().size() != texts.size()) {
                throw new EmbeddingGenerationException("Gemini EmbeddingModel returned an unexpected response size");
            }

            List<float[]> vectors = new ArrayList<>(response.getResults().size());
            for (Embedding result : response.getResults()) {
                vectors.add(alignAndNormalize(result.getOutput(), targetDim));
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("Spring AI Gemini [{}] generated {} embeddings (dim={}) in {} ms",
                    modelName, vectors.size(), targetDim, duration);

            return vectors;
        } catch (EmbeddingGenerationException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Gemini embedding generation failed [model={}]: {}", modelName, ex.getMessage(), ex);
            throw new EmbeddingGenerationException(
                    "Failed to generate embeddings from Gemini (" + modelName + "): " + ex.getMessage(), ex);
        }
    }

    /**
     * Unit-normalizes and aligns embedding vectors to the pgvector column dimension (default 1536).
     * gemini-embedding-001 supports Matryoshka output dimensionality (e.g. 1536) natively;
     * if a full 3072-dim vector is returned, truncating the first 1536 Matryoshka dimensions
     * and L2-normalizing preserves semantic ranking quality.
     */
    float[] alignAndNormalize(float[] raw, int targetDim) {
        float[] vector = new float[targetDim];
        int copyLen = Math.min(raw.length, targetDim);
        double normSq = 0.0;

        for (int i = 0; i < copyLen; i++) {
            vector[i] = raw[i];
            normSq += (double) raw[i] * raw[i];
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
        return "gemini:" + ragProperties.getEmbedding().getGemini().getModel();
    }
}
