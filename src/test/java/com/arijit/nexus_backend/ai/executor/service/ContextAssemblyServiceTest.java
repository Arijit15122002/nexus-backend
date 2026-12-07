package com.arijit.nexus_backend.ai.executor.service;

import com.arijit.nexus_backend.message.entity.Message;
import com.arijit.nexus_backend.message.entity.MessageRole;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ContextAssemblyServiceTest {

    private final ContextAssemblyService context = new ContextAssemblyService();

    @Test
    void emptyMemoryDoesNotAddPromptHeadings() {
        assertThat(context.assembleContext(List.of(), List.of(), List.of())).isEmpty();
    }

    @Test
    void recentWindowFavorsTheNewestMessageWithinItsBudget() {
        ReflectionTestUtils.setField(context, "sectionLimit", 19);
        Message older = Message.builder().role(MessageRole.USER).content("older").build();
        Message newest = Message.builder().role(MessageRole.USER).content("latest message").build();

        assertThat(context.assembleContext(List.of(), List.of(older, newest), List.of()))
                .contains("USER: latest messa\n")
                .doesNotContain("older");
    }

    @Test
    void truncationDoesNotSplitSurrogatePairs() {
        ReflectionTestUtils.setField(context, "sectionLimit", 3);
        assertThat(context.assembleContext(List.of(), List.of(), List.of("a😀")))
                .endsWith("a\n");
    }
}
