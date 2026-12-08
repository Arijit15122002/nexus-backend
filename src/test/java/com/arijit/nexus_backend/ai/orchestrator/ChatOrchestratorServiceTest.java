package com.arijit.nexus_backend.ai.orchestrator;

import com.arijit.nexus_backend.ai.classifier.service.MemoryClassifierService;
import com.arijit.nexus_backend.ai.embedding.service.EmbeddingService;
import com.arijit.nexus_backend.ai.executor.dto.ExecutionContext;
import com.arijit.nexus_backend.ai.executor.entity.ExecutionIntent;
import com.arijit.nexus_backend.ai.executor.service.CapabilityExecutionService;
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
import com.arijit.nexus_backend.message.entity.Message;
import com.arijit.nexus_backend.message.entity.MessageRole;
import com.arijit.nexus_backend.message.service.MessageService;
import com.arijit.nexus_backend.user.entity.User;
import com.pgvector.PGvector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ChatOrchestratorServiceTest {

    private final AtomicInteger embeddingCalls = new AtomicInteger();
    private final AtomicInteger saveCalls = new AtomicInteger();
    private final AtomicInteger inferenceCalls = new AtomicInteger();
    private final User user = User.builder().build();
    private Runnable beforeInference = () -> {};
    private boolean embeddingUnavailable;
    private final List<Message> history = new CopyOnWriteArrayList<>();
    private boolean historyEnabled;
    private String lastPrompt;
    private Flux<StreamingChunk> inferenceResult = Flux.just(StreamingChunk.builder()
            .type(StreamingChunkType.COMPLETE).completed(true).build());
    private final ChatOrchestratorService chat = new ChatOrchestratorService(
            new EmbeddingService(null) {
                @Override
                public PGvector generateEmbedding(String text) {
                    embeddingCalls.incrementAndGet();
                    if (embeddingUnavailable) {
                        throw new IllegalStateException("Embedding provider unavailable");
                    }
                    return new PGvector(new float[]{1.0f});
                }
            },
            new ConversationService(null) {
                @Override
                public Conversation createConversation(Conversation conversation) {
                    return Conversation.builder().id(42L).build();
                }

                @Override
                public Conversation getConversation(Long id, User requestingUser) {
                    if (historyEnabled && id.equals(42L) && requestingUser == user) {
                        return Conversation.builder().id(id).build();
                    }
                    throw new IllegalStateException("Conversation unavailable");
                }
            },
            new MessageService(null, null) {
                @Override
                public Message saveMessage(Message message) {
                    message.setId((long) saveCalls.incrementAndGet());
                    if (historyEnabled) {
                        history.add(message);
                    }
                    return message;
                }

                @Override
                public List<Message> getRecentMessages(Long conversationId, int limit) {
                    if (historyEnabled) {
                        return List.copyOf(history);
                    }
                    throw new AssertionError("History must be skipped for this fixture");
                }

                @Override
                public long countConversationMessages(Conversation conversation) {
                    return history.size();
                }
            },
            new MemoryClassifierService(), null, null,
            new ToolRoutingService(null) {
                @Override
                public CapabilityDetectionResult route(String prompt) {
                    return new CapabilityDetectionResult(ToolCapability.GENERAL_CHAT, ToolDomain.GENERAL);
                }
            },
            new PromptEngineeringService(),
            new CapabilityExecutionService(null, null, null, null, null, null, null, null, null, null) {
                @Override
                public Flux<StreamingChunk> execute(ExecutionContext context) {
                    inferenceCalls.incrementAndGet();
                    lastPrompt = context.getFinalPrompt();
                    beforeInference.run();
                    return inferenceResult;
                }
            },
            new ContextAssemblyService(),
            new ExecutionIntentDetectionService(null) {
                @Override
                public ExecutionIntent detect(String prompt) {
                    return ExecutionIntent.CHAT;
                }
            },
            null);

    @AfterEach
    void shutdown() {
        chat.close();
    }

    @Test
    void cancellingAfterMetadataSkipsEmbeddingAndInference() {
        StreamingChunk metadata = chat.chat("hello", null, user).next().block(Duration.ofSeconds(5));

        assertThat(metadata.getType()).isEqualTo(StreamingChunkType.METADATA);
        assertThat(metadata.getMetadata()).containsEntry("conversationId", 42L);
        assertNoWorkStarted();
    }

    @Test
    void newConversationCompletesWithEmbeddingUnavailableAndSkipsHistoryQueries() {
        embeddingUnavailable = true;
        assertThat(types(chat.chat("hello", null, user)))
                .containsExactly(StreamingChunkType.METADATA, StreamingChunkType.COMPLETE);
        assertThat(embeddingCalls.get()).isEqualTo(1);
        assertThat(saveCalls.get()).isEqualTo(1);
        assertThat(inferenceCalls.get()).isEqualTo(1);
    }

    @Test
    void denialPrecedesRetrievalAndInference() {
        assertThat(types(chat.chat("hello", 99L, user))).containsExactly(StreamingChunkType.ERROR);
        assertNoWorkStarted();
    }

    @Test
    void completedTurnIsInTheNextPromptEvenWhenEmbeddingsAreUnavailable() {
        historyEnabled = true;
        embeddingUnavailable = true;
        inferenceResult = Flux.just(
                StreamingChunk.builder().type(StreamingChunkType.TEXT)
                        .content("PostgreSQL for core data, with Redis for caching.").build(),
                StreamingChunk.builder().type(StreamingChunkType.COMPLETE).completed(true).build());
        List<StreamingChunk> turn = chat.chat("Which database suits a flight booking app?", null, user)
                .doOnNext(chunk -> {
                    if (chunk.getType() == StreamingChunkType.COMPLETE) {
                        assertThat(history).extracting(Message::getRole)
                                .containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
                    }
                })
                .collectList().block(Duration.ofSeconds(5));
        long conversationId = (Long) turn.get(0).getMetadata().get("conversationId");

        assertThat(types(chat.chat("Can you elaborate on it?", conversationId, user)))
                .containsExactly(StreamingChunkType.METADATA, StreamingChunkType.TEXT, StreamingChunkType.COMPLETE);
        assertThat(lastPrompt)
                .contains("USER: Which database suits a flight booking app?")
                .contains("ASSISTANT: PostgreSQL for core data, with Redis for caching.")
                .containsOnlyOnce("Can you elaborate on it?");
    }

    @Test
    void deadlineTerminatesSilentExecution() {
        ReflectionTestUtils.setField(chat, "deadline", Duration.ofMillis(300));
        inferenceResult = Flux.never();
        assertThat(types(chat.chat("hello", null, user)))
                .containsExactly(StreamingChunkType.METADATA, StreamingChunkType.ERROR);
        assertThat(inferenceCalls.get()).isEqualTo(1);
    }

    @Test
    void concurrentTurnsRespectTheWorkerLimit() throws Exception {
        CountDownLatch workersStarted = new CountDownLatch(16);
        CountDownLatch releaseWorkers = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        beforeInference = () -> {
            peak.accumulateAndGet(active.incrementAndGet(), Math::max);
            workersStarted.countDown();
            try {
                if (!releaseWorkers.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Test did not release workers");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            } finally {
                active.decrementAndGet();
            }
        };
        var completed = Flux.merge(IntStream.range(0, 24)
                        .mapToObj(i -> chat.chat("hello", null, user)).toList())
                .filter(chunk -> chunk.getType() == StreamingChunkType.COMPLETE)
                .count().toFuture();
        try {
            assertThat(workersStarted.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            releaseWorkers.countDown();
        }
        assertThat(completed.get(5, TimeUnit.SECONDS)).isEqualTo(24L);
        assertThat(peak.get()).isEqualTo(16);
    }

    private void assertNoWorkStarted() {
        assertThat(embeddingCalls.get()).isZero();
        assertThat(saveCalls.get()).isZero();
        assertThat(inferenceCalls.get()).isZero();
    }

    private static List<StreamingChunkType> types(Flux<StreamingChunk> chunks) {
        return chunks.map(StreamingChunk::getType).collectList().block(Duration.ofSeconds(5));
    }
}
