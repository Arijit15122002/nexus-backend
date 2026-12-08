package com.arijit.nexus_backend.ai.provider.service;

import com.arijit.nexus_backend.ai.provider.dto.AIRequest;
import com.arijit.nexus_backend.ai.provider.dto.AIResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class AIService {

    private final AIProviderFactory providerFactory;

    public AIResponse generate(AIRequest request) {

        AIProvider provider = providerFactory.getProvider(request.getProvider());

        long startedAt = System.nanoTime();
        try {
            return provider.generate(request);
        } catch (RuntimeException failure) {
            Throwable cause = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(failure);
            log.warn("Inference failed provider={} model={} cause={} status={}", request.getProvider(),
                    request.getModel(), cause.getClass().getSimpleName(),
                    cause instanceof org.springframework.web.reactive.function.client.WebClientResponseException http
                            ? http.getStatusCode().value() : "unknown");
            throw failure;
        } finally {
            log.debug("Inference provider={} model={} durationMs={}", request.getProvider(), request.getModel(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        }
    }

}
