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

import static org.assertj.core.api.Assertions.assertThat;

class ProjectArtifactTest {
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
