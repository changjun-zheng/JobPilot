package com.jobpilot.ai.adapter;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.ToolResultStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1 11.3：适配器内两档模型路由、主档失败降级与按模型熔断。
 */
class ModelRoutingAdapterTest {

    private ChatModel chatModel;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().model("default-m").build());
    }

    @Test
    void shortQuestionRoutesToFastModel() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "", 3, Duration.ofSeconds(30)));
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("快答"));

        ChatCompletion completion = adapter.chat(userRequest("短问题"));

        assertThat(completion.content()).isEqualTo("快答");
        assertThat(completion.model()).isEqualTo("fast-m");
        assertThat(calledModels(1)).containsExactly("fast-m");
    }

    @Test
    void toolResultRoutesToStrongModel() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "", 3, Duration.ofSeconds(30)));
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("综合回答"));
        ChatRequest request = new ChatRequest(
                List.of(new AgentMessage.User("查投递"), new AgentMessage.ToolResult(
                        "c1", "application_stats", ToolResultStatus.SUCCESS, "共 3 家")),
                List.of(), null, null, null, null);

        ChatCompletion completion = adapter.chat(request);

        assertThat(completion.model()).isEqualTo("strong-m");
        assertThat(calledModels(1)).containsExactly("strong-m");
    }

    @Test
    void longLastMessageRoutesToStrongModel() {
        ModelRoutingProperties props = routing("fast-m", "strong-m", "", 3, Duration.ofSeconds(30));
        props.setStrongThresholdChars(5);
        LocalChatAdapter adapter = adapter(props);
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("深度回答"));

        ChatCompletion completion = adapter.chat(userRequest("超过五个字符的问题"));

        assertThat(completion.model()).isEqualTo("strong-m");
        assertThat(calledModels(1)).containsExactly("strong-m");
    }

    @Test
    void missingStrongFallsBackToFastModel() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "", "", 3, Duration.ofSeconds(30)));
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("回答"));
        ChatRequest request = new ChatRequest(
                List.of(new AgentMessage.ToolResult("c1", "t", ToolResultStatus.SUCCESS, "结果")),
                List.of(), null, null, null, null);

        ChatCompletion completion = adapter.chat(request);

        assertThat(completion.model()).isEqualTo("fast-m");
        assertThat(calledModels(1)).containsExactly("fast-m");
    }

    @Test
    void disabledRoutingUsesDefaultModel() {
        ModelRoutingProperties props = routing("fast-m", "strong-m", "backup-m", 3, Duration.ofSeconds(30));
        props.setEnabled(false);
        LocalChatAdapter adapter = adapter(props);
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("默认回答"));

        ChatCompletion completion = adapter.chat(userRequest("短问题"));

        assertThat(completion.model()).isEqualTo("default-m");
        assertThat(calledModels(1)).containsExactly("default-m");
    }

    @Test
    void unconfiguredRoutingUsesRequestModelOverride() {
        LocalChatAdapter adapter = adapter(new ModelRoutingProperties());
        when(chatModel.call(any(Prompt.class))).thenReturn(answer("回答"));
        ChatRequest request = new ChatRequest(
                List.of(new AgentMessage.User("问题")), List.of(), "explicit-m", null, null, null);

        ChatCompletion completion = adapter.chat(request);

        assertThat(completion.model()).isEqualTo("explicit-m");
        assertThat(calledModels(1)).containsExactly("explicit-m");
    }

    @Test
    void primaryFailureFallsBackAndReportsFallbackModel() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "backup-m", 3, Duration.ofSeconds(30)));
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String model = prompt.getOptions().getModel();
            if ("fast-m".equals(model)) {
                throw new IllegalStateException("primary down");
            }
            return answer("来自备用");
        });

        ChatCompletion completion = adapter.chat(userRequest("短问题"));

        assertThat(completion.content()).isEqualTo("来自备用");
        assertThat(completion.model()).isEqualTo("backup-m");
        assertThat(calledModels(2)).containsExactly("fast-m", "backup-m");
    }

    @Test
    void bothFailThrowsPrimaryWithSuppressedFallback() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "backup-m", 3, Duration.ofSeconds(30)));
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String model = prompt.getOptions().getModel();
            if ("fast-m".equals(model)) {
                throw new IllegalStateException("primary down");
            }
            throw new IllegalStateException("fallback down");
        });

        assertThatThrownBy(() -> adapter.chat(userRequest("短问题")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("primary down")
                .satisfies(error -> {
                    assertThat(error.getSuppressed()).hasSize(1);
                    assertThat(error.getSuppressed()[0]).hasMessage("fallback down");
                });
        assertThat(calledModels(2)).containsExactly("fast-m", "backup-m");
    }

    @Test
    void openCircuitSkipsPrimaryAndUsesFallbackDirectly() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "backup-m", 2, Duration.ofHours(1)));
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String model = prompt.getOptions().getModel();
            if ("fast-m".equals(model)) {
                throw new IllegalStateException("primary down");
            }
            return answer("备用回答");
        });

        assertThat(adapter.chat(userRequest("第一次")).model()).isEqualTo("backup-m");
        assertThat(adapter.chat(userRequest("第二次")).model()).isEqualTo("backup-m");
        assertThat(adapter.chat(userRequest("第三次")).model()).isEqualTo("backup-m");

        assertThat(calledModels(5)).containsExactly(
                "fast-m", "backup-m", "fast-m", "backup-m", "backup-m");
    }

    @Test
    void openCircuitWithoutFallbackFailsFast() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "", "", 1, Duration.ofHours(1)));
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("primary down"));

        assertThatThrownBy(() -> adapter.chat(userRequest("第一次")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("primary down");
        assertThatThrownBy(() -> adapter.chat(userRequest("第二次")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("熔断");
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void halfOpenProbeAfterCooldownClosesCircuit() throws InterruptedException {
        LocalChatAdapter adapter = adapter(routing("fast-m", "", "", 1, Duration.ofMillis(40)));
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new IllegalStateException("primary down"))
                .thenReturn(answer("恢复"));

        assertThatThrownBy(() -> adapter.chat(userRequest("第一次")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("primary down");
        assertThatThrownBy(() -> adapter.chat(userRequest("冷却中")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("熔断");

        Thread.sleep(80);

        assertThat(adapter.chat(userRequest("半开探测")).content()).isEqualTo("恢复");
        assertThat(adapter.chat(userRequest("关闭后")).content()).isEqualTo("恢复");
        verify(chatModel, times(3)).call(any(Prompt.class));
    }

    @Test
    void consecutiveSuccessResetsFailureCount() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "", "", 2, Duration.ofHours(1)));
        AtomicInteger call = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            int n = call.incrementAndGet();
            if (n == 1 || n == 3) {
                throw new IllegalStateException("偶发失败");
            }
            return answer("成功" + n);
        });

        assertThatThrownBy(() -> adapter.chat(userRequest("一"))).hasMessage("偶发失败");
        assertThat(adapter.chat(userRequest("二")).content()).isEqualTo("成功2");
        assertThatThrownBy(() -> adapter.chat(userRequest("三"))).hasMessage("偶发失败");
        assertThat(adapter.chat(userRequest("四")).content()).isEqualTo("成功4");
        verify(chatModel, times(4)).call(any(Prompt.class));
    }

    @Test
    void streamFailureBeforeAnyDeltaFallsBack() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "backup-m", 3, Duration.ofSeconds(30)));
        when(chatModel.stream(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String model = prompt.getOptions().getModel();
            if ("fast-m".equals(model)) {
                return Flux.error(new IllegalStateException("stream down"));
            }
            return Flux.just(chunk("备用回答"));
        });
        List<String> deltas = new ArrayList<>();

        ChatCompletion completion = adapter.chat(userRequest("流式问题"), deltas::add);

        assertThat(deltas).containsExactly("备用回答");
        assertThat(completion.content()).isEqualTo("备用回答");
        assertThat(completion.model()).isEqualTo("backup-m");
    }

    @Test
    void streamFailureAfterDeltaDoesNotFallBack() {
        LocalChatAdapter adapter = adapter(routing("fast-m", "strong-m", "backup-m", 3, Duration.ofSeconds(30)));
        when(chatModel.stream(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String model = prompt.getOptions().getModel();
            if ("fast-m".equals(model)) {
                return Flux.concat(
                        Flux.just(chunk("部分")),
                        Flux.<ChatResponse>error(new IllegalStateException("stream down")));
            }
            return Flux.just(chunk("备用不该出现"));
        });
        List<String> deltas = new ArrayList<>();

        assertThatThrownBy(() -> adapter.chat(userRequest("流式问题"), deltas::add))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("stream down");
        assertThat(deltas).containsExactly("部分");
        verify(chatModel, times(1)).stream(any(Prompt.class));
    }

    private LocalChatAdapter adapter(ModelRoutingProperties props) {
        return new LocalChatAdapter(chatModel, props);
    }

    private static ModelRoutingProperties routing(String fast, String strong, String fallback,
                                                  int failureThreshold, Duration cooldown) {
        ModelRoutingProperties props = new ModelRoutingProperties();
        props.setFastModel(fast);
        props.setStrongModel(strong);
        props.setFallbackModel(fallback);
        props.setFailureThreshold(failureThreshold);
        props.setCooldown(cooldown);
        return props;
    }

    private static ChatRequest userRequest(String text) {
        return new ChatRequest(List.of(new AgentMessage.User(text)), List.of(), null, null, null, null);
    }

    private List<String> calledModels(int expectedCalls) {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(expectedCalls)).call(captor.capture());
        return captor.getAllValues().stream()
                .map(prompt -> prompt.getOptions().getModel())
                .toList();
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }

    private static ChatResponse chunk(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }
}
