package com.jobpilot.agent.definition;

import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRouterTest {

    private AgentRouter router;

    @BeforeEach
    void setUp() {
        AgentRegistry registry = new AgentRegistry(List.of(
                new AgentDefinition("job_copilot", "求职", "d", "p", Set.of(), true, null, null),
                new AgentDefinition("memory_curator", "记忆", "d", "p", Set.of(), false, 3, 3),
                new AgentDefinition("interviewer", "面试", "d", "p", Set.of(), true, null, null)
        ), new AgentToolRegistry(List.of()));
        router = new AgentRouter(registry);
    }

    @Test
    void firstTurnDefaultsToJobCopilot() {
        assertThat(router.resolve(null, null)).isEqualTo("job_copilot");
        assertThat(router.resolve("  ", "")).isEqualTo("job_copilot");
    }

    @Test
    void firstTurnAcceptsKnownAgent() {
        assertThat(router.resolve("memory_curator", null)).isEqualTo("memory_curator");
    }

    @Test
    void firstTurnUnknownAgentIsBadRequest() {
        assertThatThrownBy(() -> router.resolve("ghost", null))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.BAD_REQUEST));
    }

    @Test
    void boundConversationKeepsBindingWhenRequestOmitted() {
        assertThat(router.resolve(null, "interviewer")).isEqualTo("interviewer");
    }

    @Test
    void boundConversationAcceptsSameAgent() {
        assertThat(router.resolve("interviewer", "interviewer")).isEqualTo("interviewer");
    }

    @Test
    void crossAgentRequestOnBoundConversationRejectedWithGuidance() {
        assertThatThrownBy(() -> router.resolve("job_copilot", "memory_curator"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("memory_curator")
                            .contains("job_copilot")
                            .contains("新建会话");
                });
    }
}
