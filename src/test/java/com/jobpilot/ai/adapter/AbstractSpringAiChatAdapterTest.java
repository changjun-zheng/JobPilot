package com.jobpilot.ai.adapter;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.TokenUsage;
import com.jobpilot.ai.ToolCall;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * P0-e：适配器侧流式聚合（文本增量顺序、工具调用分片、空流判定、usage）。
 */
class AbstractSpringAiChatAdapterTest {

    private ChatModel chatModel;
    private LocalChatAdapter adapter;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().model("qwen2.5:3b").build());
        adapter = new LocalChatAdapter(chatModel);
    }

    @Test
    void streamForwardsTextDeltasInOrderAndAggregatesContentAndUsage() {
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(
                chunk("你", null, null),
                chunk("好", null, null),
                chunk("！", null, new DefaultUsage(11, 7))));
        List<String> deltas = new ArrayList<>();

        ChatCompletion completion = adapter.chat(request(), deltas::add);

        assertThat(deltas).containsExactly("你", "好", "！");
        assertThat(completion.content()).isEqualTo("你好！");
        assertThat(completion.toolCalls()).isEmpty();
        assertThat(completion.finishReason()).isEqualTo(FinishReason.STOP);
        assertThat(completion.usage()).isEqualTo(new TokenUsage(11, 7));
        assertThat(completion.provider()).isEqualTo("ollama");
        assertThat(completion.model()).isEqualTo("qwen2.5:3b");
    }

    @Test
    void streamAggregatesFragmentedToolCallsAndMarksToolCallsFinishReason() {
        // 首片带 id/name 与参数前半段，后续片不带 id 只带参数片段
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(
                chunk("", List.of(new AssistantMessage.ToolCall(
                        "call_1", "function", "get_weather", "{\"city\":")), null),
                chunk("", List.of(new AssistantMessage.ToolCall(
                        "", "", "", "\"杭州\"}")), null)));
        List<String> deltas = new ArrayList<>();

        ChatCompletion completion = adapter.chat(request(), deltas::add);

        assertThat(deltas).isEmpty();
        assertThat(completion.toolCalls())
                .containsExactly(new ToolCall("call_1", "get_weather", "{\"city\":\"杭州\"}"));
        assertThat(completion.finishReason()).isEqualTo(FinishReason.TOOL_CALLS);
    }

    @Test
    void emptyOrBlankStreamThrowsSameAsNonStreaming() {
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.empty());
        assertThatThrownBy(() -> adapter.chat(request(), delta -> { }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未返回有效回答");

        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(chunk("   ", null, null)));
        assertThatThrownBy(() -> adapter.chat(request(), delta -> { }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未返回有效回答");
    }

    private ChatRequest request() {
        return new ChatRequest(List.of(new AgentMessage.User("问题")), List.of(), null, null, null, null);
    }

    private ChatResponse chunk(String text, List<AssistantMessage.ToolCall> toolCalls,
                               DefaultUsage usage) {
        AssistantMessage.Builder builder = AssistantMessage.builder().content(text);
        if (toolCalls != null) {
            builder.toolCalls(toolCalls);
        }
        ChatResponseMetadata.Builder metadata = ChatResponseMetadata.builder();
        if (usage != null) {
            metadata.usage(usage);
        }
        return new ChatResponse(List.of(new Generation(builder.build())), metadata.build());
    }
}
