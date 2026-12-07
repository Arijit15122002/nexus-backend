package com.arijit.nexus_backend;

import com.arijit.nexus_backend.ai.embedding.service.EmbeddingService;
import com.arijit.nexus_backend.ai.provider.dto.AIRequest;
import com.arijit.nexus_backend.ai.provider.gemini.service.GeminiService;
import com.arijit.nexus_backend.ai.provider.model.AIProviderType;
import com.arijit.nexus_backend.ai.provider.service.AIService;
import com.arijit.nexus_backend.memory.service.MemorySummaryService;
import com.arijit.nexus_backend.message.service.MessageService;
import com.pgvector.PGvector;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class NexusBackendApplicationTests {

    @Test
    void startupAndReadOnlyDeploymentSmoke() throws Exception {
        try (var context = (ServletWebServerApplicationContext) SpringApplication.run(NexusBackendApplication.class,
                "--server.port=0", "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.datasource.hikari.read-only=true",
                "--spring.datasource.hikari.connection-timeout=10000")) {
            String baseUrl = "http://localhost:" + context.getWebServer().getPort();
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            assertThat(client.send(request(baseUrl, "/auth/health-check").build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            assertThat(client.send(request(baseUrl, "/auth/test/nvidia").build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
            assertThat(client.send(request(baseUrl, "/api/gemini/chat")
                            .header("Authorization", "Bearer invalid-token")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"hello\"}")).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);

            float[] synthetic = new float[3072];
            synthetic[0] = 1;
            PGvector embedding = new PGvector(synthetic);
            MessageService messages = context.getBean(MessageService.class);
            assertThat(messages.getRecentMessages(-1L, 10)).isEmpty();
            assertThat(messages.findRelevantMessages(embedding, -1L, -1L, 5)).isEmpty();
            assertThat(context.getBean(MemorySummaryService.class)
                    .findRelevantSummaries(embedding, -1L, 3)).isEmpty();

            if (Boolean.parseBoolean(System.getenv("ORKA_LIVE_PROVIDER_SMOKE"))) {
                assertThat(context.getBean(EmbeddingService.class).generateEmbedding("Synthetic readiness check")
                        .toArray()).hasSize(3072);
                assertThat(context.getBean(GeminiService.class).generateResponse("Reply with the word OK.")).isNotBlank();
                assertThat(context.getBean(AIService.class).generate(AIRequest.builder()
                        .provider(AIProviderType.NVIDIA)
                        .model("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning")
                        .systemPrompt("Reply concisely.")
                        .userPrompt("Reply with the word OK.")
                        .temperature(0.1)
                        .maxTokens(1024)
                        .stream(false)
                        .build()).getContent()).isNotBlank();
            }
        }
    }

    private static HttpRequest.Builder request(String baseUrl, String route) {
        return HttpRequest.newBuilder(URI.create(baseUrl + route)).timeout(Duration.ofSeconds(10));
    }
}
