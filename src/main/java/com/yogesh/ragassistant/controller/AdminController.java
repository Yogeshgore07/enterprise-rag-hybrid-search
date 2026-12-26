package com.yogesh.ragassistant.controller;

import com.yogesh.ragassistant.dto.response.AdminStatsResponse;
import com.yogesh.ragassistant.dto.response.ApiResponse;
import com.yogesh.ragassistant.dto.response.DocumentResponse;
import com.yogesh.ragassistant.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Administration", description = "Admin-only endpoints for system metrics, analytics, and document audits")
public class AdminController {

    private final AdminService adminService;
    private final ChatModel chatModel;
    private final EmbeddingModel embeddingModel;
    private final Environment environment;

    @GetMapping("/stats")
    @Operation(summary = "Get system statistics", description = "Returns aggregated metrics including users, documents, chunks, queries, and provider configurations")
    public ResponseEntity<ApiResponse<AdminStatsResponse>> getSystemStats() {
        AdminStatsResponse stats = adminService.getSystemStats();
        return ResponseEntity.ok(ApiResponse.success(stats));
    }

    @GetMapping("/documents")
    @Operation(summary = "Get all documents for audit", description = "Returns complete document list with status, error logs, and chunk counts")
    public ResponseEntity<ApiResponse<List<DocumentResponse>>> getAdminDocuments() {
        List<DocumentResponse> documents = adminService.getAdminDocuments();
        return ResponseEntity.ok(ApiResponse.success(documents));
    }

    @GetMapping("/ai-verify")
    @Operation(summary = "Verify Spring AI split configuration", description = "Checks Groq ChatModel and Gemini EmbeddingModel bean wiring; pass ?live=true to run a live ping against both APIs")
    public ResponseEntity<ApiResponse<Map<String, Object>>> verifySpringAiSplit(
            @RequestParam(defaultValue = "false") boolean live) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("chatModelBean", chatModel.getClass().getSimpleName());
        report.put("chatBaseUrl", environment.getProperty("spring.ai.openai.chat.base-url"));
        report.put("chatModel", environment.getProperty("spring.ai.openai.chat.options.model"));
        report.put("embeddingModelBean", embeddingModel.getClass().getSimpleName());
        report.put("embeddingBaseUrl", environment.getProperty("spring.ai.openai.embedding.base-url"));
        report.put("embeddingsPath", environment.getProperty("spring.ai.openai.embedding.embeddings-path"));
        report.put("embeddingModel", environment.getProperty("spring.ai.openai.embedding.options.model"));
        report.put("embeddingDimensions", environment.getProperty("spring.ai.openai.embedding.options.dimensions"));
        report.put("globalBaseUrlOverride", environment.getProperty("spring.ai.openai.base-url"));

        if (live) {
            long tChat = System.currentTimeMillis();
            String chatReply = ChatClient.builder(chatModel).build()
                    .prompt().user("Reply with exactly: OK").call().content();
            report.put("liveChatStatus", "OK");
            report.put("liveChatLatencyMs", System.currentTimeMillis() - tChat);
            report.put("liveChatReply", chatReply);

            long tEmbed = System.currentTimeMillis();
            float[] vec = embeddingModel.embed("Spring AI Gemini embedding verification");
            report.put("liveEmbeddingStatus", "OK");
            report.put("liveEmbeddingLatencyMs", System.currentTimeMillis() - tEmbed);
            report.put("liveEmbeddingVectorLength", vec.length);
        }

        return ResponseEntity.ok(ApiResponse.success(report));
    }
}
