package com.jobpilot.ai;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-e：ChatPort 两参流式默认方法的兼容契约。
 */
class ChatPortStreamContractTest {

    @Test
    void defaultStreamingMethodFallsBackToNonStreamingWithoutCallingListener() {
        ChatCompletion expected = new ChatCompletion("完整回答", List.of(),
                FinishReason.STOP, new TokenUsage(3, 5), "fake", "fake-model");
        ChatPort legacy = request -> expected;
        AtomicInteger deltaCalls = new AtomicInteger();

        ChatCompletion actual = legacy.chat(
                new ChatRequest(List.of(new AgentMessage.User("你好")), List.of(), null, null, null, null),
                delta -> deltaCalls.incrementAndGet());

        assertThat(actual).isSameAs(expected);
        assertThat(deltaCalls).hasValue(0);
    }
}
