package com.jobpilot.agent.definition;

import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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

    // ── 11.5a：首轮确定性意图路由 ─────────────────────────────

    @Test
    void firstTurnIntentRoutesToMatchedSpecialist() {
        assertThat(router.resolve(null, null, "开始模拟面试")).isEqualTo("interviewer");
        assertThat(router.resolve("  ", "", "帮我整理记忆")).isEqualTo("memory_curator");
    }

    @Test
    void explicitAgentOverridesIntentOnFirstTurn() {
        assertThat(router.resolve("job_copilot", null, "开始模拟面试")).isEqualTo("job_copilot");
    }

    @Test
    void boundConversationIgnoresMessageIntentAndKeepsBinding() {
        assertThat(router.resolve(null, "job_copilot", "开始模拟面试")).isEqualTo("job_copilot");
        assertThat(router.resolve(null, "memory_curator", "开始模拟面试")).isEqualTo("memory_curator");
        assertThatThrownBy(() -> router.resolve("interviewer", "job_copilot", "开始模拟面试"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.BAD_REQUEST));
    }

    @Test
    void intentTargetMissingFromRegistryFallsBackToDefault() {
        AgentRegistry minimal = new AgentRegistry(List.of(
                new AgentDefinition("job_copilot", "求职", "d", "p", Set.of(), true, null, null)
        ), new AgentToolRegistry(List.of()));
        AgentRouter minimalRouter = new AgentRouter(minimal);

        assertThat(minimalRouter.resolve(null, null, "开始模拟面试")).isEqualTo("job_copilot");
        assertThat(minimalRouter.resolve(null, null, "帮我整理记忆")).isEqualTo("job_copilot");
    }

    @Test
    void disabledIntentRoutingFallsBackToDefault() {
        AgentRegistry registry = new AgentRegistry(List.of(
                new AgentDefinition("job_copilot", "求职", "d", "p", Set.of(), true, null, null),
                new AgentDefinition("interviewer", "面试", "d", "p", Set.of(), true, null, null)
        ), new AgentToolRegistry(List.of()));
        IntentRoutingProperties props = new IntentRoutingProperties();
        props.setEnabled(false);
        AgentRouter disabled = new AgentRouter(registry, new IntentRouter(props));

        assertThat(disabled.resolve(null, null, "开始模拟面试")).isEqualTo("job_copilot");
    }

    // ── 11.7：首轮 LLM 意图兜底 ─────────────────────────────

    @Test
    void deterministicRuleHitSkipsLlmFallback() {
        IntentLlmFallback fallback = mock(IntentLlmFallback.class);
        AgentRegistry registry = registry();
        AgentRouter withFallback = new AgentRouter(registry, new IntentRouter(new IntentRoutingProperties()), fallback);

        assertThat(withFallback.resolve(null, null, "开始模拟面试")).isEqualTo("interviewer");
        assertThat(withFallback.resolve(null, null, "帮我整理记忆")).isEqualTo("memory_curator");
        verifyNoInteractions(fallback);
    }

    @Test
    void ruleMissUsesLlmFallbackWhenItReturnsRegisteredSpecialist() {
        IntentLlmFallback fallback = mock(IntentLlmFallback.class);
        when(fallback.classify(anyString())).thenReturn(Optional.of("interviewer"));
        AgentRouter withFallback = new AgentRouter(registry(), new IntentRouter(new IntentRoutingProperties()), fallback);

        assertThat(withFallback.resolve(null, null, "帮我准备一下技术面")).isEqualTo("interviewer");
    }

    @Test
    void explicitAgentAndBoundConversationSkipLlmFallback() {
        IntentLlmFallback fallback = mock(IntentLlmFallback.class);
        when(fallback.classify(anyString())).thenReturn(Optional.of("interviewer"));
        AgentRouter withFallback = new AgentRouter(registry(), new IntentRouter(new IntentRoutingProperties()), fallback);

        assertThat(withFallback.resolve("job_copilot", null, "帮我准备一下技术面")).isEqualTo("job_copilot");
        assertThat(withFallback.resolve(null, "memory_curator", "帮我准备一下技术面")).isEqualTo("memory_curator");
        verifyNoInteractions(fallback);
    }

    @Test
    void fallbackOutputDefaultOrUnknownFallsBackToJobCopilot() {
        AgentRegistry registry = registry();
        IntentRouter router = new IntentRouter(new IntentRoutingProperties());
        IntentLlmFallback returnsDefault = mock(IntentLlmFallback.class);
        when(returnsDefault.classify(anyString())).thenReturn(Optional.of("job_copilot"));
        AgentRouter first = new AgentRouter(registry, router, returnsDefault);
        assertThat(first.resolve(null, null, "帮我准备一下技术面")).isEqualTo("job_copilot");

        IntentLlmFallback returnsUnknown = mock(IntentLlmFallback.class);
        when(returnsUnknown.classify(anyString())).thenReturn(Optional.of("ghost"));
        AgentRouter second = new AgentRouter(registry, router, returnsUnknown);
        assertThat(second.resolve(null, null, "帮我准备一下技术面")).isEqualTo("job_copilot");
    }

    @Test
    void legacyTwoArgConstructorHasNoLlmFallback() {
        AgentRegistry registry = registry();
        AgentRouter legacy = new AgentRouter(registry, new IntentRouter(new IntentRoutingProperties()));

        assertThat(legacy.resolve(null, null, "帮我准备一下技术面")).isEqualTo("job_copilot");
    }

    private AgentRegistry registry() {
        return new AgentRegistry(List.of(
                new AgentDefinition("job_copilot", "求职", "d", "p", Set.of(), true, null, null),
                new AgentDefinition("memory_curator", "记忆", "d", "p", Set.of(), false, 3, 3),
                new AgentDefinition("interviewer", "面试", "d", "p", Set.of(), true, null, null)
        ), new AgentToolRegistry(List.of()));
    }
}
