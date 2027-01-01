package com.jobpilot.agent.context;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.TokenUsage;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.domain.ConversationEntity;
import com.jobpilot.domain.ConversationMessageEntity;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationSummarizerTest {

    private static final String TENANT = "tenant-a";
    private static final String CONV = "conv-1";

    private ConversationService conversationService;
    private ChatPort chatPort;
    private UsageRecorder usageRecorder;
    private ConversationSummarizer summarizer;
    private final ContextProperties props = new ContextProperties(6000, 24, true, 16, 8, 6, 5);

    @BeforeEach
    void setUp() {
        conversationService = mock(ConversationService.class);
        chatPort = mock(ChatPort.class);
        usageRecorder = mock(UsageRecorder.class);
        summarizer = new ConversationSummarizer(conversationService, chatPort, usageRecorder, props);
    }

    @Test
    void belowThresholdDoesNotCallLlm() {
        when(conversationService.get(CONV)).thenReturn(conversation(0, null));
        when(conversationService.countMessages(CONV)).thenReturn(16);

        summarizer.maybeSummarize(TENANT, CONV, "trace-1");

        verify(chatPort, never()).chat(any());
        verify(conversationService, never()).updateSummary(anyString(), anyString(), anyInt(), anyInt());
    }

    @Test
    void aboveThresholdSummarizesPrefixAndUpdatesWithOptimisticCount() {
        when(conversationService.get(CONV)).thenReturn(conversation(0, "旧摘要"));
        when(conversationService.countMessages(CONV)).thenReturn(30); // target = 30-8 = 22
        when(conversationService.loadWindowAfter(CONV, 0, 22)).thenReturn(List.of(
                stored("USER", "我想找后端实习"),
                stored("ASSISTANT", "好的")));
        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                " 新摘要 ", List.of(), FinishReason.STOP, new TokenUsage(10, 5), "test", "model-x"));
        when(conversationService.updateSummary(CONV, "新摘要", 22, 0)).thenReturn(true);

        summarizer.maybeSummarize(TENANT, CONV, "trace-1");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatPort).chat(captor.capture());
        String requestText = captor.getValue().messages().stream()
                .map(AgentMessage::text).reduce("", (a, b) -> a + "\n" + b);
        assertThat(requestText).contains("旧摘要").contains("我想找后端实习").contains("好的");
        assertThat(captor.getValue().tools()).isEmpty();
        verify(conversationService).updateSummary(CONV, "新摘要", 22, 0);
        verify(usageRecorder).recordLlmCall(TENANT, UsageScenario.AGENT, "model-x",
                new TokenUsage(10, 5), true, "trace-1");
    }

    @Test
    void llmFailureIsSwallowedAndDoesNotUpdate() {
        when(conversationService.get(CONV)).thenReturn(conversation(0, null));
        when(conversationService.countMessages(CONV)).thenReturn(30);
        when(conversationService.loadWindowAfter(CONV, 0, 22)).thenReturn(List.of(stored("USER", "问题")));
        when(chatPort.chat(any())).thenThrow(new IllegalStateException("离线"));

        assertThatCode(() -> summarizer.maybeSummarize(TENANT, CONV, "trace-1"))
                .doesNotThrowAnyException();
        verify(conversationService, never()).updateSummary(anyString(), anyString(), anyInt(), anyInt());
    }

    @Test
    void blankLlmAnswerDoesNotUpdate() {
        when(conversationService.get(CONV)).thenReturn(conversation(0, null));
        when(conversationService.countMessages(CONV)).thenReturn(30);
        when(conversationService.loadWindowAfter(CONV, 0, 22)).thenReturn(List.of(stored("USER", "问题")));
        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                "   ", List.of(), FinishReason.STOP, null, "test", "model-x"));

        summarizer.maybeSummarize(TENANT, CONV, "trace-1");

        verify(conversationService, never()).updateSummary(anyString(), anyString(), anyInt(), anyInt());
        verify(usageRecorder, never()).recordLlmCall(anyString(), any(), any(), any(), anyBoolean(), anyString());
    }

    @Test
    void optimisticUpdateMissDoesNotThrow() {
        when(conversationService.get(CONV)).thenReturn(conversation(0, null));
        when(conversationService.countMessages(CONV)).thenReturn(30);
        when(conversationService.loadWindowAfter(CONV, 0, 22)).thenReturn(List.of(stored("USER", "问题")));
        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                "新摘要", List.of(), FinishReason.STOP, null, "test", "model-x"));
        when(conversationService.updateSummary(CONV, "新摘要", 22, 0)).thenReturn(false);

        assertThatCode(() -> summarizer.maybeSummarize(TENANT, CONV, "trace-1"))
                .doesNotThrowAnyException();
        verify(conversationService).updateSummary(CONV, "新摘要", 22, 0);
    }

    @Test
    void summaryLongerThan300CodePointsIsTruncatedToAtMost300() {
        when(conversationService.get(CONV)).thenReturn(conversation(0, null));
        when(conversationService.countMessages(CONV)).thenReturn(30);
        when(conversationService.loadWindowAfter(CONV, 0, 22)).thenReturn(List.of(stored("USER", "问题")));
        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                "长".repeat(400), List.of(), FinishReason.STOP, null, "test", "model-x"));
        when(conversationService.updateSummary(eq(CONV), anyString(), eq(22), eq(0))).thenReturn(true);

        summarizer.maybeSummarize(TENANT, CONV, "trace-1");

        ArgumentCaptor<String> summaryCaptor = ArgumentCaptor.forClass(String.class);
        verify(conversationService).updateSummary(eq(CONV), summaryCaptor.capture(), eq(22), eq(0));
        assertThat(summaryCaptor.getValue().codePointCount(0, summaryCaptor.getValue().length()))
                .isLessThanOrEqualTo(300);
        assertThat(summaryCaptor.getValue()).endsWith("…");
    }

    @Test
    void disabledSummarizerDoesNothing() {
        ConversationSummarizer disabled = new ConversationSummarizer(conversationService, chatPort,
                usageRecorder, new ContextProperties(6000, 24, false, 16, 8, 6, 5));

        disabled.maybeSummarize(TENANT, CONV, "trace-1");

        verify(conversationService, never()).get(anyString());
        verify(chatPort, never()).chat(any());
    }

    private ConversationEntity conversation(int summarizedCount, String summary) {
        ConversationEntity entity = new ConversationEntity();
        entity.setId(CONV);
        entity.setUserId(TENANT);
        entity.setAgentId("job_copilot");
        entity.setSummarizedCount(summarizedCount);
        entity.setSummary(summary);
        return entity;
    }

    private ConversationMessageEntity stored(String role, String content) {
        ConversationMessageEntity message = new ConversationMessageEntity();
        message.setRole(role);
        message.setContent(content);
        return message;
    }
}
