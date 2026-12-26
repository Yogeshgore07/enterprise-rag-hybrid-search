package com.yogesh.ragassistant.rag.llm;

import com.yogesh.ragassistant.config.RagProperties;
import com.yogesh.ragassistant.exception.LlmServiceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

/**
 * Production LLM service backed by Spring AI's OpenAI-compatible ChatClient / ChatModel,
 * configured to target Groq LPU (https://api.groq.com/openai, default model: llama-3.3-70b-versatile).
 */
@Service("groqLlmService")
@Slf4j
public class GroqLlmService implements LlmService {

    private final RagProperties ragProperties;
    private final ChatClient chatClient;

    public GroqLlmService(RagProperties ragProperties, ChatModel chatModel) {
        this.ragProperties = ragProperties;
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    @Override
    public String generateAnswer(String systemPrompt, String userPrompt) {
        RagProperties.Llm.Groq config = ragProperties.getLlm().getGroq();
        String apiKey = config.getApiKey();

        if (apiKey == null || apiKey.isBlank() || "not-configured".equals(apiKey)) {
            throw new LlmServiceException(
                    "Groq API Key is missing. Please configure GROQ_API_KEY in your .env or environment.");
        }

        try {
            long startTime = System.currentTimeMillis();
            String content = chatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .call()
                    .content();

            long duration = System.currentTimeMillis() - startTime;
            log.info("Spring AI Groq LLM [{}] response received in {} ms", config.getModel(), duration);

            if (content == null || content.isBlank()) {
                throw new LlmServiceException("Groq returned an empty completion response");
            }

            return content.trim();
        } catch (LlmServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Groq chat completion error: {}", ex.getMessage(), ex);
            throw new LlmServiceException("Failed to generate response from Groq: " + ex.getMessage(), ex);
        }
    }

    @Override
    public String getProviderName() {
        return "groq";
    }
}
