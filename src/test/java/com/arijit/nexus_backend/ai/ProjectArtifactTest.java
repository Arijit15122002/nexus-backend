package com.arijit.nexus_backend.ai;

import com.arijit.nexus_backend.ai.artifact.service.ArtifactExtractionService;
import com.arijit.nexus_backend.ai.artifact.structure.ProjectStructureBuilderService;
import com.arijit.nexus_backend.ai.executor.entity.ExecutionIntent;
import com.arijit.nexus_backend.ai.executor.service.ExecutionIntentDetectionService;
import com.arijit.nexus_backend.ai.response.parser.domain.CodeResponseParser;
import com.arijit.nexus_backend.ai.stream.dto.StreamingChunk;
import com.arijit.nexus_backend.ai.stream.entity.StreamingChunkType;
import com.arijit.nexus_backend.ai.stream.service.StreamingResponseBuilderService;
import org.junit.jupiter.api.Test;
import com.arijit.nexus_backend.ai.executor.service.ProjectFileValidator;
import com.arijit.nexus_backend.ai.provider.dto.AIRequest;
import com.arijit.nexus_backend.ai.provider.dto.AIResponse;
import com.arijit.nexus_backend.ai.provider.model.AIProviderType;
import com.arijit.nexus_backend.ai.provider.service.AIProvider;
import com.arijit.nexus_backend.ai.provider.service.AIProviderFactory;
import com.arijit.nexus_backend.ai.provider.service.AIService;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectArtifactTest {
    @Test
    void retiredModelFallsBackOnceWithoutChangingThePrompt() {
        List<String> attempts = new ArrayList<>();
        AIProvider provider = new AIProvider() {
            public AIProviderType getProvider() { return AIProviderType.NVIDIA; }

            public AIResponse generate(AIRequest request) {
                attempts.add(request.getModel());
                assertThat(request.getUserPrompt()).isEqualTo("Build a Java backend");
                if (attempts.size() == 1) {
                    throw new RuntimeException(WebClientResponseException.create(410, "Gone", null, null, null));
                }
                return AIResponse.builder().content("generated").build();
            }
        };
        AIService service = new AIService(new AIProviderFactory(List.of(provider)));
        var result = service.generate(AIRequest.builder().provider(AIProviderType.NVIDIA)
                .model("retired").userPrompt("Build a Java backend").build());
        assertThat(result.getContent()).isEqualTo("generated");
        assertThat(attempts).containsExactly("retired", "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning");
    }

    @Test
    void rejectsMissingAndUnsafeProjectFiles() {
        for (String output : List.of("No files", "FILE: ../escape.java\nLANGUAGE: java\nclass A {}")) {
            assertThatThrownBy(() -> ProjectFileValidator.validate(new CodeResponseParser().parse(output)))
                    .isInstanceOf(ProjectFileValidator.InvalidProjectException.class);
        }
    }
    @Test
    void backendRequestSelectsProjectGeneration() {
        var detector = new ExecutionIntentDetectionService(null);
        assertThat(detector.detect("Design a Java Backend systems integrated eith postgresql "
                + "with only a user database with a jwt authentication"))
                .isEqualTo(ExecutionIntent.PROJECT_GENERATION);
    }

    @Test
    void rawAndFencedFilesReachTheStreamWithCorrectPaths() {
        String answer = """
                FILE: src/App.java
                LANGUAGE: java
                class App {}
                FILE: schema.sql
                LANGUAGE: sql
                ```sql
                SELECT 1;
                ```
                """;
        var sections = new CodeResponseParser().parse(answer);
        ProjectFileValidator.validate(sections);
        var files = new ArtifactExtractionService().extractArtifacts(sections);
        assertThat(files).hasSize(2);
        assertThat(files.get(0).getContent()).isEqualTo("class App {}");
        assertThat(files.get(1).getContent()).isEqualTo("SELECT 1;");
        var tree = new ProjectStructureBuilderService().buildStructure(files);
        assertThat(tree.getChildren().get(0).getChildren().get(0).getPath()).isEqualTo("src/App.java");
        var events = new StreamingResponseBuilderService().build(answer, sections, files, tree)
                .map(StreamingChunk::getType).collectList().block();
        assertThat(events).endsWith(StreamingChunkType.ARTIFACT, StreamingChunkType.ARTIFACT,
                StreamingChunkType.PROJECT_STRUCTURE, StreamingChunkType.COMPLETE);
    }
}
