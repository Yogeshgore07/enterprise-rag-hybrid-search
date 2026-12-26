package com.yogesh.ragassistant.rag.llm;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.exception.LlmServiceException;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;

/**
 * Local LLM provider backed by Ollama (default: Qwen 2.5).
 * Enables fully private, zero-cost grounded RAG inference without external API dependencies.
 */
@Service("ollamaLlmService")
@RequiredArgsConstructor
@Slf4j
public class OllamaLlmService implements LlmService {

    private final RagProperties ragProperties;
    private final RestClient restClient;

    @Override
    public String generateAnswer(String systemPrompt, String userPrompt) {
        RagProperties.Llm.Ollama config = ragProperties.getLlm().getOllama();

        try {
            long startTime = System.currentTimeMillis();
            OllamaChatRequest request = new OllamaChatRequest(
                    config.getModel(),
                    false,
                    new OllamaOptions(
                            ragProperties.getLlm().getTemperature(),
                            ragProperties.getLlm().getMaxTokens()
                    ),
                    List.of(
                            new OllamaMessage("system", systemPrompt),
                            new OllamaMessage("user", userPrompt)
                    )
            );

            OllamaChatResponse response = restClient.post()
                    .uri(config.getBaseUrl() + "/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(OllamaChatResponse.class);

            long duration = System.currentTimeMillis() - startTime;
            log.info("Ollama LLM [{}] response received in {} ms", config.getModel(), duration);

            if (response == null || response.getMessage() == null || response.getMessage().getContent() == null) {
                throw new LlmServiceException("Ollama returned an empty chat response");
            }

            return response.getMessage().getContent().trim();
        } catch (LlmServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Ollama chat completion error [model={}]: {}", config.getModel(), ex.getMessage(), ex);
            throw new LlmServiceException(
                    "Failed to generate response from Ollama (" + config.getModel() + "): " + ex.getMessage(), ex);
        }
    }

    @Override
    public String getProviderName() {
        return "ollama:" + ragProperties.getLlm().getOllama().getModel();
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class OllamaChatRequest {
        private String model;
        private boolean stream;
        private OllamaOptions options;
        private List<OllamaMessage> messages;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class OllamaOptions {
        private double temperature;
        @JsonProperty("num_predict")
        private int numPredict;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class OllamaMessage {
        private String role;
        private String content;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OllamaChatResponse {
        private OllamaMessage message;
        private boolean done;
    }
}
