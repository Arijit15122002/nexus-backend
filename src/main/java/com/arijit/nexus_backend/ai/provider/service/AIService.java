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

    @org.springframework.beans.factory.annotation.Value("${orka.models.fallback:nvidia/nemotron-3-nano-omni-30b-a3b-reasoning}")
    private String fallbackModel = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning";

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
            boolean unavailable = cause instanceof java.util.concurrent.TimeoutException
                    || (cause instanceof org.springframework.web.reactive.function.client.WebClientResponseException http
                    && http.getStatusCode().value() == 410);
            if (request.getProvider() == com.arijit.nexus_backend.ai.provider.model.AIProviderType.NVIDIA
                    && unavailable && !Thread.currentThread().isInterrupted()
                    && !fallbackModel.isBlank() && !fallbackModel.equals(request.getModel())) {
                return provider.generate(request.toBuilder().model(fallbackModel).build());
            }
            throw failure;
        } finally {
            log.debug("Inference provider={} model={} durationMs={}", request.getProvider(), request.getModel(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        }
    }

}
