package com.arijit.nexus_backend.ai.stream.service;

import com.arijit.nexus_backend.ai.artifact.dto.CodeArtifact;
import com.arijit.nexus_backend.ai.artifact.structure.ProjectStructureNode;
import com.arijit.nexus_backend.ai.response.dto.ResponseSection;
import com.arijit.nexus_backend.ai.response.entity.SectionType;
import com.arijit.nexus_backend.ai.stream.dto.StreamingChunk;
import com.arijit.nexus_backend.ai.stream.entity.StreamingChunkType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class StreamingResponseBuilderServiceTest {

    private final StreamingResponseBuilderService builder = new StreamingResponseBuilderService();

    @Test
    void emitsTextSectionsAndArtifactsInWireOrder() {
        ResponseSection section = ResponseSection.builder().title("Heading")
                .sectionType(SectionType.values()[0]).content("Detail").build();
        CodeArtifact artifact = CodeArtifact.builder().build();
        List<StreamingChunk> events = builder.build("## Heading\nFirst. Second.",
                        List.of(section), List.of(artifact), null)
                .collectList().block(Duration.ofSeconds(5));

        assertThat(events).extracting(StreamingChunk::getType).containsExactly(
                StreamingChunkType.TEXT, StreamingChunkType.TEXT, StreamingChunkType.SECTION,
                StreamingChunkType.ARTIFACT, StreamingChunkType.COMPLETE);
        assertThat(events.get(3).getArtifact()).isSameAs(artifact);
    }

    @Test
    @EnabledIfSystemProperty(named = "orka.benchmark", matches = "true")
    void measureOriginalAndCurrentSsePacing() {
        String response = "A deterministic sentence. ".repeat(12).trim();
        measure(response, true, new long[2], new long[2]);
        measure(response, false, new long[2], new long[2]);
        for (boolean original : new boolean[]{true, false}) {
            long[] first = new long[20];
            long[] total = new long[20];
            measure(response, original, first, total);
            System.out.printf("%s first TEXT p50/p95/p99 ms %s, completion p50/p95/p99 ms %s%n",
                    original ? "Original pacing" : "Current pacing", percentiles(first), percentiles(total));
        }
    }

    private void measure(String response, boolean original, long[] first, long[] total) {
        for (int i = 0; i < first.length; i++) {
            AtomicLong firstText = new AtomicLong();
            long started = System.nanoTime();
            Flux<StreamingChunk> events = builder.build(response, List.of(), List.of(), null);
            if (original) {
                events = events.delayElements(Duration.ofMillis(30));
            }
            Long count = events.doOnNext(event -> firstText.compareAndSet(0, System.nanoTime() - started))
                    .count().block(Duration.ofSeconds(5));
            total[i] = System.nanoTime() - started;
            first[i] = firstText.get();
            assertThat(count).isEqualTo(13L);
        }
    }

    private static String percentiles(long[] samples) {
        Arrays.sort(samples);
        return "%.3f / %.3f / %.3f".formatted(
                milliseconds(samples[samples.length / 2 - 1]),
                milliseconds(samples[(int) Math.ceil(samples.length * 0.95) - 1]),
                milliseconds(samples[(int) Math.ceil(samples.length * 0.99) - 1]));
    }

    private static double milliseconds(long nanos) {
        return (double) nanos / TimeUnit.MILLISECONDS.toNanos(1);
    }
}
