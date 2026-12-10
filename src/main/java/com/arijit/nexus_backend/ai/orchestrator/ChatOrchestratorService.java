package com.arijit.nexus_backend.ai.orchestrator;

import com.arijit.nexus_backend.ai.agent.architect.dto.ArchitecturePlan;
import com.arijit.nexus_backend.ai.agent.architect.service.ArchitectAgentService;
import com.arijit.nexus_backend.ai.classifier.dto.MemoryClassificationResult;
import com.arijit.nexus_backend.ai.classifier.service.MemoryClassifierService;
import com.arijit.nexus_backend.ai.embedding.service.EmbeddingService;
import com.arijit.nexus_backend.ai.executor.dto.ExecutionContext;
import com.arijit.nexus_backend.ai.executor.entity.ExecutionIntent;
import com.arijit.nexus_backend.ai.executor.service.CapabilityExecutionService;
import com.arijit.nexus_backend.ai.executor.service.ProjectGenerationException;
import com.arijit.nexus_backend.ai.executor.service.ContextAssemblyService;
import com.arijit.nexus_backend.ai.executor.service.ExecutionIntentDetectionService;
import com.arijit.nexus_backend.ai.prompt.service.PromptEngineeringService;
import com.arijit.nexus_backend.ai.stream.dto.StreamingChunk;
import com.arijit.nexus_backend.ai.stream.entity.StreamingChunkType;
import com.arijit.nexus_backend.ai.tool.dto.CapabilityDetectionResult;
import com.arijit.nexus_backend.ai.tool.entity.ToolCapability;
import com.arijit.nexus_backend.ai.tool.entity.ToolDomain;
import com.arijit.nexus_backend.ai.tool.service.ToolRoutingService;
import com.arijit.nexus_backend.conversation.entity.Conversation;
import com.arijit.nexus_backend.conversation.service.ConversationService;
import com.arijit.nexus_backend.memory.entity.MemorySummary;
import com.arijit.nexus_backend.memory.service.MemoryConsolidationService;
import com.arijit.nexus_backend.memory.service.MemorySummaryService;
import com.arijit.nexus_backend.message.entity.Message;
import com.arijit.nexus_backend.message.entity.MessageRole;
import com.arijit.nexus_backend.message.service.MessageService;
import com.arijit.nexus_backend.user.entity.User;
import com.pgvector.PGvector;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatOrchestratorService {

    private final EmbeddingService embeddingService;
    private final ConversationService conversationService;
    private final MessageService messageService;
    private final MemoryClassifierService memoryClassifierService;
    private final MemoryConsolidationService memoryConsolidationService;
    private final MemorySummaryService memorySummaryService;
    private final ToolRoutingService toolRoutingService;
    private final PromptEngineeringService promptEngineeringService;
    private final CapabilityExecutionService capabilityExecutionService;
    private final ContextAssemblyService contextAssemblyService;
    private final ExecutionIntentDetectionService executionIntentDetectionService;
    private final ArchitectAgentService architectAgentService;

    private final Scheduler chatScheduler = Schedulers.newBoundedElastic(16, 8, "orka-chat");

    @Value("${orka.chat.deadline:120s}")
    private Duration deadline = Duration.ofSeconds(120);

    @Value("${orka.project.deadline:420s}")
    private Duration projectDeadline = Duration.ofSeconds(420);

    @PreDestroy
    void close() {
        chatScheduler.dispose();
    }

    public Flux<StreamingChunk> chat(String prompt, Long conversationId, User user) {
        if (prompt == null || prompt.trim().isEmpty()) {
            return Flux.just(errorChunk("Prompt cannot be empty."));
        }

        String question = prompt.trim();
        return Flux.defer(() -> {
            long startedAt = System.nanoTime();
            long expiresAt = startedAt + deadline.toNanos();
            String requestId = UUID.randomUUID().toString();
            AtomicBoolean firstText = new AtomicBoolean();
            AtomicBoolean project = new AtomicBoolean();

            return Flux.defer(() -> prepareChat(question, conversationId, user, requestId))
                    .subscribeOn(chatScheduler)
                    .timeout(remainingTime(expiresAt), chunk -> {
                        if (chunk.getType() == StreamingChunkType.METADATA) {
                            project.set(ExecutionIntent.PROJECT_GENERATION.name().equals(chunk.getMetadata().get("intent")));
                        }
                        return remainingTime(project.get() ? startedAt + projectDeadline.toNanos() : expiresAt);
                    })
                    .doOnNext(chunk -> {
                        if (chunk.getType() == StreamingChunkType.TEXT && firstText.compareAndSet(false, true)) {
                            log.debug("Chat {} first text in {} ms", requestId, elapsedMillis(startedAt));
                        }
                    })
                    .doFinally(signal -> log.debug("Chat {} ended with {} in {} ms",
                            requestId, signal, elapsedMillis(startedAt)))
                    .onErrorResume(error -> {
                        log.warn("Chat {} failed ({})", requestId, error.getClass().getSimpleName());
                        Throwable cause = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(error);
                        if (error instanceof ProjectGenerationException) {
                            String stage = error.getMessage();
                            log.warn("Chat {} failed in {} ({})", requestId, stage, cause.getClass().getSimpleName());
                            String detail = cause instanceof TimeoutException ? "provider timed out"
                                    : cause instanceof org.springframework.web.reactive.function.client.WebClientResponseException http
                                    ? "provider HTTP " + http.getStatusCode().value() : "could not produce the required output";
                            return Flux.just(errorChunk(stage + " failed: " + detail + "."));
                        }
                        if (cause instanceof com.arijit.nexus_backend.ai.executor.service.ProjectFileValidator.InvalidProjectException) {
                            return Flux.just(errorChunk("The generated project contained missing, duplicate or invalid file paths."));
                        }
                        if (cause instanceof org.springframework.web.reactive.function.client.WebClientResponseException http) {
                            return Flux.just(errorChunk("AI provider request failed (HTTP "
                                    + http.getStatusCode().value() + ")."));
                        }
                        if (cause instanceof com.fasterxml.jackson.core.JsonProcessingException) {
                            return Flux.just(errorChunk("The AI returned an invalid structured response."));
                        }
                        if (cause instanceof TimeoutException) {
                            return Flux.just(errorChunk("AI execution timed out."));
                        }
                        if (error instanceof RejectedExecutionException) {
                            return Flux.just(errorChunk("AI service is busy. Try again shortly."));
                        }
                        return Flux.just(errorChunk("AI execution failed."));
                    });
        });
    }

    private Flux<StreamingChunk> prepareChat(String question, Long conversationId, User user, String requestId) {
        Conversation conversation = conversationId == null
                ? conversationService.createConversation(Conversation.builder()
                        .title(question.substring(0, Math.min(question.length(), 30)))
                        .user(user)
                        .build())
                : conversationService.getConversation(conversationId, user);

        ExecutionIntent intent = executionIntentDetectionService.detect(question);
        CapabilityDetectionResult routing = intent == ExecutionIntent.PROJECT_GENERATION
                ? new CapabilityDetectionResult(ToolCapability.CODE_GENERATION, ToolDomain.CODE)
                : toolRoutingService.route(question);
        StreamingChunk metadata = StreamingChunk.builder()
                .type(StreamingChunkType.METADATA)
                .metadata(Map.of("capability", routing.getCapability().name(),
                        "intent", intent.name(),
                        "domain", routing.getDomain().name(), "conversationId", conversation.getId()))
                .completed(false)
                .build();

        return Flux.concat(Flux.just(metadata), Flux.defer(() ->
                executeTurn(question, conversation, conversationId == null, routing, intent, requestId)));
    }

    private Flux<StreamingChunk> executeTurn(String question, Conversation conversation, boolean newConversation,
            CapabilityDetectionResult routing, ExecutionIntent intent, String requestId) {
        PGvector embedding = embed(question, requestId);
        Message userMessage = saveMessage(question, MessageRole.USER, conversation, embedding);
        String context = newConversation ? "" : retrieveContext(conversation, userMessage, embedding);
        String contextualRequest = context.isBlank() ? question
                : "Conversation history for reference:\n" + context + "\nCurrent user request:\n" + question;
        ArchitecturePlan plan = null;
        if (intent == ExecutionIntent.PROJECT_GENERATION) {
            try {
                plan = architectAgentService.createPlan(contextualRequest);
            } catch (RuntimeException failure) {
                throw new ProjectGenerationException("Architect", failure);
            }
        }
        ExecutionContext execution = ExecutionContext.builder()
                .userMessage(plan == null ? question : contextualRequest)
                .memoryContext(context)
                .finalPrompt(plan == null
                        ? promptEngineeringService.buildPrompt(routing.getCapability(), intent, null, question, context)
                        : null)
                .capability(routing.getCapability())
                .domain(routing.getDomain())
                .executionMode(capabilityExecutionService.resolveExecutionMode(routing.getCapability()))
                .executionIntent(intent)
                .architecturePlan(plan)
                .build();

        StringBuilder response = new StringBuilder();
        return capabilityExecutionService.execute(execution)
                .doOnNext(chunk -> {
                    if (chunk.getType() == StreamingChunkType.TEXT && chunk.getContent() != null) {
                        response.append(chunk.getContent());
                    }
                    if (chunk.getType() == StreamingChunkType.COMPLETE) {
                        String text = response.toString().trim();
                        if (!text.isEmpty()) {
                            Message assistant = saveMessage(text, MessageRole.ASSISTANT, conversation, null);
                            scheduleMemoryEnrichment(assistant, conversation, requestId);
                        }
                    }
                });
    }

    private String retrieveContext(Conversation conversation, Message userMessage, PGvector embedding) {
        List<Message> history = messageService.getRecentMessages(conversation.getId(), 11).stream()
                .filter(message -> !Objects.equals(message.getId(), userMessage.getId())).toList();
        List<Message> recent = history.subList(Math.max(0, history.size() - 10), history.size());
        List<Message> relevant = List.of();
        List<MemorySummary> summaries = List.of();
        if (embedding != null) {
            Set<Long> recentIds = new HashSet<>();
            recent.forEach(message -> recentIds.add(message.getId()));
            relevant = messageService.findRelevantMessages(
                            embedding, conversation.getId(), userMessage.getId(), 5 + recentIds.size())
                    .stream().filter(message -> !recentIds.contains(message.getId())).limit(5).toList();
            summaries = memorySummaryService.findRelevantSummaries(embedding, conversation.getId(), 3);
        }

        return contextAssemblyService.assembleContext(
                relevant, recent, summaries.stream().map(MemorySummary::getSummary).toList());
    }

    private Message saveMessage(String text, MessageRole role, Conversation conversation, PGvector embedding) {
        MemoryClassificationResult classification = memoryClassifierService.classify(text);
        return messageService.saveMessage(Message.builder()
                .content(text)
                .role(role)
                .conversation(conversation)
                .embedding(embedding)
                .memoryType(classification.getMemoryType())
                .importanceScore(classification.getImportanceScore())
                .build());
    }

    private void scheduleMemoryEnrichment(Message assistant, Conversation conversation, String requestId) {
        try {
            Schedulers.boundedElastic().schedule(() -> enrichMemory(assistant, conversation, requestId));
        } catch (RejectedExecutionException rejected) {
            log.warn("Chat {} memory enrichment queue is busy", requestId);
        }
    }

    private void enrichMemory(Message assistant, Conversation conversation, String requestId) {
        try {
            PGvector embedding = embed(assistant.getContent(), requestId);
            if (embedding != null) {
                messageService.storeEmbedding(assistant.getId(), embedding);
            }
            long count = messageService.countConversationMessages(conversation);
            if (count >= 20 && count % 20 == 0) {
                memoryConsolidationService.consolidateConversationMemory(conversation);
            }
        } catch (RuntimeException error) {
            log.warn("Chat {} memory enrichment failed ({})", requestId, error.getClass().getSimpleName());
        }
    }

    private PGvector embed(String text, String requestId) {
        try {
            return embeddingService.generateEmbedding(text);
        } catch (RuntimeException error) {
            if (Thread.currentThread().isInterrupted()) {
                throw error;
            }
            log.warn("Chat {} embedding unavailable ({})", requestId, error.getClass().getSimpleName());
            return null;
        }
    }

    private static StreamingChunk errorChunk(String message) {
        return StreamingChunk.builder().type(StreamingChunkType.ERROR).content(message).completed(true).build();
    }

    private static Mono<Long> remainingTime(long expiresAt) {
        return Mono.delay(Duration.ofNanos(Math.max(0, expiresAt - System.nanoTime())));
    }

    private static long elapsedMillis(long startedAt) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }
}
