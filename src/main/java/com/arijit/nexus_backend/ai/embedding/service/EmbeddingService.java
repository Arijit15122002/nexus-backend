package com.arijit.nexus_backend.ai.embedding.service;

import com.pgvector.PGvector;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class EmbeddingService {

    private static final String MODEL = "models/gemini-embedding-001";
    private static final String EMBEDDING_URL = "https://generativelanguage.googleapis.com/v1beta/" + MODEL + ":embedContent";
    private static final int DIMENSIONS = 3072;

    @Value("${gemini.api.key}")
    private String apiKey;

    private final RestTemplate restTemplate;

    public PGvector generateEmbedding(String text) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-goog-api-key", apiKey);

        Map<String, Object> body = Map.of(
                "model", MODEL,
                "content", Map.of("parts", List.of(Map.of("text", text))),
                "outputDimensionality", DIMENSIONS);
        EmbeddingResponse response = restTemplate.postForObject(
                EMBEDDING_URL, new HttpEntity<>(body, headers), EmbeddingResponse.class);

        if (response == null || response.embedding() == null || response.embedding().values() == null
                || response.embedding().values().length != DIMENSIONS) {
            throw new IllegalStateException("Gemini returned an invalid embedding dimension");
        }
        return new PGvector(response.embedding().values());
    }

    private record EmbeddingResponse(Embedding embedding) {}

    private record Embedding(float[] values) {}
}
