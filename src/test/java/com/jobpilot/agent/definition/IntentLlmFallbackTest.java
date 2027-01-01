package com.jobpilot.agent.definition;

import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.TokenUsage;
import com.jobpilot.ai.ToolCall;
import com.jobpilot.security.UserContext;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IntentLlmFallbackTest {

    private ChatPort chatPort;
    private UsageRecorder usageRecorder;
    private IntentRoutingProperties props;
    private IntentLlmFallback fallback;

    @BeforeEach
    void setUp() {
        chatPort = mock(ChatPort.class);
        usageRecorder = mock(UsageRecorder.class);
        props = new IntentRoutingProperties();
        props.getLlmFallback().setEnabled(true);
        UserContext.set("tenant-a");
        fallback = new IntentLlmFallback(chatPort, registry(true), props, usageRecorder);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void disabledFallbackReturnsEmptyWithoutCallingModel() {
        props.getLlmFallback().setEnabled(false);

        assertThat(fallback.classify("帮我看看这个岗位")).isEmpty();
        verifyNoInteractions(chatPort, usageRecorder);
    }

    @Test
    void blankMessageAndNoSpecialistRegistrySkipModel() {
        assertThat(fallback.classify("   ")).isEmpty();

        IntentLlmFallback onlyDefault = new IntentLlmFallback(chatPort, registry(false), props, usageRecorder);
        assertThat(onlyDefault.classify("普通问题")).isEmpty();

        verifyNoInteractions(chatPort, usageRecorder);
    }

    @Test
    void acceptsExactRegisteredIdAndRecordsUsageWithBoundedRequest() {
        TokenUsage usage = new TokenUsage(12, 3);
        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                " memory_curator ", List.of(), FinishReason.STOP, usage, "test", "fast-m"));

        Optional<String> result = fallback.classify("帮我把这些偏好记录下来");

        assertThat(result).contains("memory_curator");
        ArgumentCaptor<ChatRequest> requestCaptor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(requestCaptor.capture());
        ChatRequest request = requestCaptor.getValue();
        assertThat(request.tools()).isEmpty();
        assertThat(request.temperature()).isZero();
        assertThat(request.maxTokens()).isEqualTo(16);
        assertThat(request.timeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(request.messages()).hasSize(2);
        assertThat(request.messages().get(0)).isInstanceOf(AgentMessage.System.class);
        assertThat(request.messages().get(0).text())
                .contains("job_copilot", "memory_curator", "interviewer", "记忆整理师");
        assertThat(request.messages().get(1)).isEqualTo(new AgentMessage.User("帮我把这些偏好记录下来"));
        verify(usageRecorder).recordLlmCall(
                eq("tenant-a"), eq(UsageScenario.AGENT), eq("fast-m"), eq(usage), eq(true), isNull());
    }

    @Test
    void stripsSurroundingQuotesBackticksAndTrailingPeriod() {
        when(chatPort.chat(any())).thenReturn(completion("`memory_curator`"));
        assertThat(fallback.classify("整理一下")).contains("memory_curator");

        when(chatPort.chat(any())).thenReturn(completion("\"interviewer\"."));
        assertThat(fallback.classify("问我几个问题")).contains("interviewer");

        when(chatPort.chat(any())).thenReturn(completion("'memory_curator'\n"));
        assertThat(fallback.classify("记录偏好")).contains("memory_curator");
    }

    @Test
    void rejectsDirtyOutputsUnknownIdsDefaultIdAndToolCalls() {
        for (String content : List.of(
                "memory_curator（记忆整理师）",
                "memory_curator interviewer",
                "hello",
                "MEMORY_CURATOR",
                "memory-curator",
                "",
                "   \n  ")) {
            when(chatPort.chat(any())).thenReturn(completion(content));
            assertThat(fallback.classify("普通消息")).as(content).isEmpty();
        }

        when(chatPort.chat(any())).thenReturn(completion("job_copilot"));
        assertThat(fallback.classify("普通消息")).isEmpty();

        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                "memory_curator", List.of(new ToolCall("c1", "x", "{}")),
                FinishReason.TOOL_CALLS, null, "test", "fast-m"));
        assertThat(fallback.classify("普通消息")).isEmpty();
    }

    @Test
    void truncatesUserMessageByUnicodeCodePoints() {
        props.getLlmFallback().setMaxMessageChars(5);
        when(chatPort.chat(any())).thenReturn(completion("memory_curator"));

        fallback.classify("  😀😀ab中文超长内容  ");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        String userText = captor.getValue().messages().get(1).text();
        assertThat(userText).isEqualTo("😀😀ab中");
        assertThat(userText.codePointCount(0, userText.length())).isEqualTo(5);
    }

    @Test
    void modelExceptionFallsBackToEmptyAndRecordsFailedUsageWithoutEscaping() {
        when(chatPort.chat(any())).thenThrow(new IllegalStateException("model down"));

        Optional<String> result = fallback.classify("帮我看看");

        assertThat(result).isEmpty();
        verify(usageRecorder).recordLlmCall(
                eq("tenant-a"), eq(UsageScenario.AGENT), isNull(), isNull(), eq(false), isNull());
    }

    @Test
    void nullCompletionFallsBackToEmptyAndRecordsFailedUsage() {
        when(chatPort.chat(any())).thenReturn(null);

        assertThat(fallback.classify("帮我看看")).isEmpty();
        verify(usageRecorder).recordLlmCall(
                eq("tenant-a"), eq(UsageScenario.AGENT), isNull(), isNull(), eq(false), isNull());
    }

    @Test
    void missingUserContextSkipsUsageRecording() {
        UserContext.clear();
        when(chatPort.chat(any())).thenReturn(completion("memory_curator"));

        assertThat(fallback.classify("记录偏好")).contains("memory_curator");
        verifyNoInteractions(usageRecorder);
    }

    @Test
    void usageRecorderFailureDoesNotBreakRouting() {
        when(chatPort.chat(any())).thenReturn(completion("memory_curator"));
        org.mockito.Mockito.doThrow(new IllegalStateException("db down"))
                .when(usageRecorder).recordLlmCall(any(), any(), any(), any(), eq(true), any());

        assertThat(fallback.classify("记录偏好")).contains("memory_curator");
    }

    @Test
    void masterRoutingSwitchOffDisablesFallback() {
        props.setEnabled(false);

        assertThat(fallback.classify("记录偏好")).isEmpty();
        verifyNoInteractions(chatPort);
    }

    private ChatCompletion completion(String content) {
        return new ChatCompletion(content, List.of(), FinishReason.STOP, null, "test", "fast-m");
    }

    private AgentRegistry registry(boolean withSpecialists) {
        List<AgentDefinition> defs = withSpecialists
                ? List.of(
                        new AgentDefinition("job_copilot", "求职助手", "默认助手", "sys",
                                Set.of(), true, null, null),
                        new AgentDefinition("memory_curator", "记忆整理师", "整理长期记忆",
                                "sys", Set.of(), false, 3, 3),
                        new AgentDefinition("interviewer", "模拟面试官", "模拟面试提问",
                                "sys", Set.of(), true, null, null))
                : List.of(new AgentDefinition("job_copilot", "求职助手", "默认助手", "sys",
                        Set.of(), true, null, null));
        return new AgentRegistry(defs, new AgentToolRegistry(List.of()));
    }
}
