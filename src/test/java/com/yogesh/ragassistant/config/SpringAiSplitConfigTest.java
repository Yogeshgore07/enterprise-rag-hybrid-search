package com.yogesh.ragassistant.config;

import com.yogesh.ragassistant.embedding.GeminiEmbeddingService;
import com.yogesh.ragassistant.rag.llm.GroqLlmService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class SpringAiSplitConfigTest {

    @Autowired
    private ChatModel chatModel;

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    @Autowired
    private EmbeddingModel embeddingModel;

    @Autowired
    private GeminiEmbeddingService geminiEmbeddingService;

    @Autowired
    private GroqLlmService groqLlmService;

    @Autowired
    private Environment env;

    @Test
    @DisplayName("Should wire ChatModel (Groq) and EmbeddingModel (Gemini) cleanly without bean conflicts")
    void testSplitSpringAiBeansInjectCleanly() {
        assertNotNull(chatModel);
        assertNotNull(chatClientBuilder);
        assertNotNull(embeddingModel);
        assertNotNull(geminiEmbeddingService);
        assertNotNull(groqLlmService);

        assertInstanceOf(OpenAiChatModel.class, chatModel);
        assertInstanceOf(OpenAiEmbeddingModel.class, embeddingModel);
        assertEquals("gemini:gemini-embedding-001", geminiEmbeddingService.getProviderName());
        assertEquals(1536, geminiEmbeddingService.getDimension());
        assertEquals("groq", groqLlmService.getProviderName());
    }

    @Test
    @DisplayName("Should configure split Groq chat & Gemini embedding endpoints with no global override")
    void testSplitPropertiesWithoutGlobalOverride() {
        // Ensure no global override shadows split chat/embedding endpoints
        assertNull(env.getProperty("spring.ai.openai.base-url"));
        assertNull(env.getProperty("spring.ai.openai.api-key"));

        // Chat -> Groq LPU
        assertEquals("https://api.groq.com/openai", env.getProperty("spring.ai.openai.chat.base-url"));
        assertEquals("llama-3.3-70b-versatile", env.getProperty("spring.ai.openai.chat.options.model"));

        // Embeddings -> Google Gemini OpenAI-compatible API
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai",
                env.getProperty("spring.ai.openai.embedding.base-url"));
        assertEquals("/embeddings", env.getProperty("spring.ai.openai.embedding.embeddings-path"));
        assertEquals("gemini-embedding-001", env.getProperty("spring.ai.openai.embedding.options.model"));
        assertEquals("1536", env.getProperty("spring.ai.openai.embedding.options.dimensions"));
    }
}
