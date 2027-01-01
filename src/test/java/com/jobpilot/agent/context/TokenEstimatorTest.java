package com.jobpilot.agent.context;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ToolCall;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TokenEstimatorTest {

    @Test
    void emptyTextIsZeroTokens() {
        assertThat(TokenEstimator.estimate((String) null)).isZero();
        assertThat(TokenEstimator.estimate("")).isZero();
    }

    @Test
    void cjkCountsOnePerCodePointAndLatinFourCharsPerToken() {
        assertThat(TokenEstimator.estimate("你好")).isEqualTo(2);
        assertThat(TokenEstimator.estimate("中".repeat(20))).isEqualTo(20);
        assertThat(TokenEstimator.estimate("a".repeat(20))).isEqualTo(5);
        assertThat(TokenEstimator.estimate("a".repeat(5))).isEqualTo(2); // 向上取整
        assertThat(TokenEstimator.estimate("a".repeat(1))).isEqualTo(1);
    }

    @Test
    void mixedTextAddsCjkAndCeilNonCjk() {
        assertThat(TokenEstimator.estimate("你好abc")).isEqualTo(3); // 2 + ceil(3/4)
        assertThat(TokenEstimator.estimate("你好世界hello")).isEqualTo(6); // 4 + ceil(5/4)
        assertThat(TokenEstimator.estimate("中".repeat(20)))
                .isGreaterThan(TokenEstimator.estimate("a".repeat(20)));
    }

    @Test
    void messageHasFourTokenOverhead() {
        assertThat(TokenEstimator.estimate(new AgentMessage.User("你好"))).isEqualTo(6);
        assertThat(TokenEstimator.estimate(new AgentMessage.System(""))).isEqualTo(4);
        assertThat(TokenEstimator.estimate(new AgentMessage.Assistant("", List.of()))).isEqualTo(4);
    }

    @Test
    void assistantToolCallsIncludeNameAndArguments() {
        var assistant = new AgentMessage.Assistant("", List.of(
                new ToolCall("c1", "knowledge_search", "{\"query\":\"abc\"}")));
        int expected = 4 + TokenEstimator.estimate("knowledge_search")
                + TokenEstimator.estimate("{\"query\":\"abc\"}");
        assertThat(TokenEstimator.estimate(assistant)).isEqualTo(expected);
        assertThat(TokenEstimator.estimate(assistant)).isGreaterThan(
                TokenEstimator.estimate(new AgentMessage.Assistant("", List.of())));
    }

    @Test
    void estimateAllSumsMessagesAndIsMonotonic() {
        List<AgentMessage> messages = List.of(new AgentMessage.System("规则"),
                new AgentMessage.User("你好"));
        assertThat(TokenEstimator.estimateAll(messages))
                .isEqualTo(TokenEstimator.estimate(messages.get(0)) + TokenEstimator.estimate(messages.get(1)));
        assertThat(TokenEstimator.estimateAll(List.of())).isZero();
    }
}
