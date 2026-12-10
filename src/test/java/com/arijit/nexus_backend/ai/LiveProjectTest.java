package com.arijit.nexus_backend.ai;

import com.arijit.nexus_backend.ai.agent.architect.parser.ArchitecturePlanParserService;
import com.arijit.nexus_backend.ai.agent.architect.service.*;
import com.arijit.nexus_backend.ai.agent.developer.prompt.DeveloperPromptBuilderService;
import com.arijit.nexus_backend.ai.agent.developer.service.DeveloperAgentService;
import com.arijit.nexus_backend.ai.agent.refactorer.service.*;
import com.arijit.nexus_backend.ai.agent.reviewer.parser.ReviewResultParserService;
import com.arijit.nexus_backend.ai.agent.reviewer.service.*;
import com.arijit.nexus_backend.ai.artifact.service.ArtifactExtractionService;
import com.arijit.nexus_backend.ai.artifact.structure.ProjectStructureBuilderService;
import com.arijit.nexus_backend.ai.executor.dto.ExecutionContext;
import com.arijit.nexus_backend.ai.executor.service.*;
import com.arijit.nexus_backend.ai.provider.nvidia.service.NvidiaProvider;
import com.arijit.nexus_backend.ai.provider.service.*;
import com.arijit.nexus_backend.ai.response.parser.domain.CodeResponseParser;
import com.arijit.nexus_backend.ai.response.parser.service.ParserRoutingService;
import com.arijit.nexus_backend.ai.stream.entity.StreamingChunkType;
import com.arijit.nexus_backend.ai.stream.service.StreamingResponseBuilderService;
import com.arijit.nexus_backend.ai.tool.entity.ToolDomain;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class LiveProjectTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "ORKA_PROJECT_SMOKE", matches = "true")
    void generatesProjectFromBackendPrompt() throws java.io.IOException {
        var mapper = new ObjectMapper();
        var provider = new NvidiaProvider(mapper);
        ReflectionTestUtils.setField(provider, "apiKey", System.getenv("NVIDIA_API_KEY"));
        ReflectionTestUtils.setField(provider, "baseUrl", "https://integrate.api.nvidia.com/v1");
        ReflectionTestUtils.invokeMethod(provider, "initializeClient");
        var ai = new AIService(new AIProviderFactory(List.of(provider)));
        var architect = new ArchitectAgentService(ai, new ArchitectPromptBuilderService(),
                new ArchitecturePlanParserService(mapper));
        var executor = new CapabilityExecutionService(new AIModelRoutingService(),
                new ParserRoutingService(null, new CodeResponseParser(), null),
                new ArtifactExtractionService(), new ProjectStructureBuilderService(),
                new StreamingResponseBuilderService(), new ResponsePostProcessingService(),
                new DeveloperAgentService(ai, new DeveloperPromptBuilderService()),
                new ReviewerAgentService(ai, new ReviewerPromptBuilderService(),
                        new ReviewResultParserService(mapper), new ReviewerLoggingService()),
                new RefactorerAgentService(ai, new RefactorerPromptBuilderService()), ai);
        String prompt = "Design a Java Backend systems integrated with postgresql with only a user database with a jwt authentication";
        String promptFile = System.getenv("ORKA_PROJECT_SMOKE_PROMPT");
        if (promptFile != null) {
            prompt = java.nio.file.Files.readString(java.nio.file.Path.of(promptFile));
        }
        var plan = architect.createPlan(prompt);
        var events = executor.execute(ExecutionContext.builder().userMessage(prompt)
                .architecturePlan(plan).domain(ToolDomain.CODE).build()).collectList().block();
        var files = events.stream().filter(event -> event.getType() == StreamingChunkType.ARTIFACT)
                .map(event -> event.getArtifact().getFileName()).toList();
        System.out.println("Generated files: " + files);
        assertThat(files).anyMatch(name -> name.endsWith(".java"));
        assertThat(files).anyMatch(name -> name.equals("pom.xml") || name.startsWith("build.gradle"));
        assertThat(events.get(events.size() - 1).getType()).isEqualTo(StreamingChunkType.COMPLETE);
    }
}
