package com.arijit.nexus_backend.ai.executor.service;

import com.arijit.nexus_backend.ai.agent.developer.service.DeveloperAgentService;
import com.arijit.nexus_backend.ai.agent.refactorer.service.RefactorerAgentService;
import com.arijit.nexus_backend.ai.agent.reviewer.dto.ReviewResult;
import com.arijit.nexus_backend.ai.agent.reviewer.service.ReviewerAgentService;
import com.arijit.nexus_backend.ai.artifact.dto.CodeArtifact;
import com.arijit.nexus_backend.ai.artifact.service.ArtifactExtractionService;
import com.arijit.nexus_backend.ai.artifact.structure.ProjectStructureBuilderService;
import com.arijit.nexus_backend.ai.artifact.structure.ProjectStructureNode;
import com.arijit.nexus_backend.ai.executor.dto.ExecutionContext;
import com.arijit.nexus_backend.ai.executor.entity.ExecutionMode;
import com.arijit.nexus_backend.ai.provider.service.AIModelRoutingService;
import com.arijit.nexus_backend.ai.response.dto.ResponseSection;
import com.arijit.nexus_backend.ai.response.parser.service.ParserRoutingService;
import com.arijit.nexus_backend.ai.stream.dto.StreamingChunk;
import com.arijit.nexus_backend.ai.stream.service.StreamingResponseBuilderService;
import com.arijit.nexus_backend.ai.tool.entity.ToolCapability;
import com.arijit.nexus_backend.ai.tool.entity.ToolDomain;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import com.arijit.nexus_backend.ai.provider.dto.AIRequest;
import com.arijit.nexus_backend.ai.provider.dto.AIResponse;
import com.arijit.nexus_backend.ai.provider.service.AIService;

import java.util.List;
import com.arijit.nexus_backend.ai.stream.entity.StreamingChunkType;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class CapabilityExecutionService {

    private final AIModelRoutingService aiModelRoutingService;

    private final ParserRoutingService parserRoutingService;

    private final ArtifactExtractionService artifactExtractionService;

    private final ProjectStructureBuilderService
            projectStructureBuilderService;

    private final StreamingResponseBuilderService
            streamingResponseBuilderService;

    private final ResponsePostProcessingService
            responsePostProcessingService;

    private final DeveloperAgentService developerAgentService;

    private final ReviewerAgentService reviewerAgentService;

    private final RefactorerAgentService
            refactorerAgentService;
    private final AIService aIService;

    public ExecutionMode resolveExecutionMode(
            ToolCapability capability
    ) {

        return switch (capability) {

            case CODE_GENERATION,
                 API_GENERATION,
                 DATABASE_DESIGN,
                 TEST_GENERATION,
                 REFACTORING
                    -> ExecutionMode.CODE_MODE;

            case BUG_FIXING
                    -> ExecutionMode.DEBUG_MODE;

            case ARCHITECTURE_DESIGN,
                 SYSTEM_DESIGN,
                 RAG_ARCHITECTURE
                    -> ExecutionMode.ARCHITECTURE_MODE;

            case ROADMAP_GENERATION,
                 LEARNING_GUIDANCE,
                 INTERVIEW_PREPARATION
                    -> ExecutionMode.ROADMAP_MODE;

            case WEB_RESEARCH,
                 COMPARISON_ANALYSIS,
                 TECH_STACK_RECOMMENDATION
                    -> ExecutionMode.RESEARCH_MODE;

            case RESUME_GENERATION,
                 COVER_LETTER_GENERATION,
                 DOCUMENT_SUMMARIZATION
                    -> ExecutionMode.DOCUMENT_MODE;

            case AI_AGENT_DESIGN,
                 PROMPT_ENGINEERING
                    -> ExecutionMode.AI_ENGINEERING_MODE;

            default -> ExecutionMode.NORMAL_CHAT;

        };

    }

    public Flux<StreamingChunk> execute(
            ExecutionContext context
    ) {

        String rawResponse;

        if (
                context.getArchitecturePlan()
                        != null
        ) {

            try {
                rawResponse = developerAgentService.generateProject(context.getUserMessage(), context.getArchitecturePlan());
            } catch (RuntimeException failure) {
                throw new ProjectGenerationException("Developer", failure);
            }

        }
        else {
            AIRequest request =
                    aiModelRoutingService.route(context);

            AIResponse response =
                    aIService.generate(request);

            rawResponse = response.getContent();

        }

        String warning = null;
        if (context.getArchitecturePlan() != null) {
            var original = parserRoutingService.parse(ToolDomain.CODE, rawResponse);
            ProjectFileValidator.validate(original);
            String stage = "Review";
            try {
                ReviewResult review = reviewerAgentService.review(context.getUserMessage(), rawResponse);
                if (review.getScore() < 90) {
                    stage = "Refactoring";
                    String revised = refactorerAgentService.refactor(context.getUserMessage(), rawResponse, review);
                    var updated = parserRoutingService.parse(ToolDomain.CODE, revised);
                    ProjectFileValidator.validate(updated);
                    var paths = updated.stream().map(ResponseSection::getTitle).toList();
                    if (!original.stream().map(ResponseSection::getTitle).allMatch(paths::contains)) {
                        throw new ProjectFileValidator.InvalidProjectException();
                    }
                    rawResponse = revised;
                }
            } catch (RuntimeException failure) {
                if (Thread.currentThread().isInterrupted() || failure instanceof java.util.concurrent.CancellationException) {
                    throw failure;
                }
                log.warn("{} failed, preserving developer draft ({})", stage, failure.getClass().getSimpleName());
                warning = stage + " incomplete. These files are a draft and require manual review.\n";
            }
        }

        rawResponse =
                responsePostProcessingService
                        .processResponse(
                                rawResponse
                        );

        List<ResponseSection> sections =
                parserRoutingService.parse(
                        context.getDomain(),
                        rawResponse
                );

        List<CodeArtifact> artifacts;
        if (context.getArchitecturePlan() != null) {
            ProjectFileValidator.validate(sections);
        }

        if (
                shouldGenerateArtifacts(
                        context,
                        rawResponse
                )
        ) {

            artifacts =
                    artifactExtractionService.extractArtifacts(
                            sections
                    );

        }
        else {

            artifacts = List.of();

        }

        ProjectStructureNode structure =
                projectStructureBuilderService.buildStructure(
                        artifacts
                );

        Flux<StreamingChunk> output = streamingResponseBuilderService.build(
                rawResponse,
                sections,
                artifacts,
                structure
        );
        return warning == null ? output : output.startWith(StreamingChunk.builder()
                .type(StreamingChunkType.TEXT).content(warning).completed(false).build());

    }

    private boolean shouldGenerateArtifacts(

            ExecutionContext context,

            String rawResponse

    ) {
        return context.getDomain() == ToolDomain.CODE;
    }
}
