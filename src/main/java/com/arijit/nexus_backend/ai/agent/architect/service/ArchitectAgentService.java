package com.arijit.nexus_backend.ai.agent.architect.service;

import com.arijit.nexus_backend.ai.agent.architect.dto.ArchitecturePlan;
import com.arijit.nexus_backend.ai.agent.architect.parser.ArchitecturePlanParserService;
import com.arijit.nexus_backend.ai.provider.dto.AIRequest;
import com.arijit.nexus_backend.ai.provider.dto.AIResponse;
import com.arijit.nexus_backend.ai.provider.model.AIProviderType;
import com.arijit.nexus_backend.ai.provider.service.AIService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ArchitectAgentService {

    @org.springframework.beans.factory.annotation.Value("${orka.models.architect:mistralai/mistral-large-4-1t-a52b}")
    private String model = "mistralai/mistral-large-4-1t-a52b";

    private final AIService aiService;

    private final ArchitectPromptBuilderService promptBuilderService;

    private final ArchitecturePlanParserService parserService;

    public ArchitecturePlan createPlan(String userRequest) {

        String prompt =
                promptBuilderService.buildPrompt(userRequest);

        AIRequest request = AIRequest.builder()

                .provider(AIProviderType.NVIDIA)

                .model(model)

                .systemPrompt("""
                        You are a Principal Software Architect.

                        Design production-grade software architectures.

                        Return ONLY valid JSON.

                        Do not return markdown.
                        """)

                .userPrompt(prompt)

                .temperature(1.0)

                .maxTokens(4096)

                .stream(false)

                .build();

        AIResponse response =
                aiService.generate(request);

        return parserService.parse(response.getContent());
    }
}
