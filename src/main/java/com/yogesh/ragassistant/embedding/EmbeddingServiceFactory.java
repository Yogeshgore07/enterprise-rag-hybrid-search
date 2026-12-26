package com.yogesh.ragassistant.embedding;

import com.yogesh.ragassistant.config.RagProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Primary
@RequiredArgsConstructor
@Slf4j
public class EmbeddingServiceFactory implements EmbeddingService {

    private final RagProperties ragProperties;
    private final GeminiEmbeddingService geminiEmbeddingService;
    private final OllamaEmbeddingService ollamaEmbeddingService;
    private final MockEmbeddingService mockEmbeddingService;

    public EmbeddingService getActiveService() {
        String provider = ragProperties.getEmbedding().getProvider();

        if ("mock".equalsIgnoreCase(provider)) {
            return mockEmbeddingService;
        }

        if ("ollama".equalsIgnoreCase(provider)) {
            return ollamaEmbeddingService;
        }

        // Default: Google Gemini OpenAI-compatible API via Spring AI EmbeddingModel
        String apiKey = ragProperties.getEmbedding().getGemini().getApiKey();
        if (apiKey == null || apiKey.isBlank() || "not-configured".equals(apiKey)) {
            log.warn("GEMINI_API_KEY is not configured. Falling back to MockEmbeddingService.");
            return mockEmbeddingService;
        }

        return geminiEmbeddingService;
    }

    @Override
    public float[] generateEmbedding(String text) {
        return getActiveService().generateEmbedding(text);
    }

    @Override
    public List<float[]> generateEmbeddings(List<String> texts) {
        return getActiveService().generateEmbeddings(texts);
    }

    @Override
    public int getDimension() {
        return getActiveService().getDimension();
    }

    @Override
    public String getProviderName() {
        return getActiveService().getProviderName();
    }
}
