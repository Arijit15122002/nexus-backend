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
        } finally {
            log.debug("Inference provider={} model={} durationMs={}", request.getProvider(), request.getModel(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        }
    }

}
