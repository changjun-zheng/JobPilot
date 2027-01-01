package com.jobpilot.ai.adapter;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatDeltaListener;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.TokenUsage;
import com.jobpilot.ai.ToolCall;
import com.jobpilot.ai.ToolDefinition;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Spring AI {@code ChatModel} 适配器的公共骨架（本地 Ollama 与云端 OpenAI 兼容共用）。
 *
 * <h3>为什么只映射工具「定义」，不执行工具</h3>
 * Spring AI 自带 {@code ToolCallingManager} / {@code ToolCallingAdvisor}，可以直接替我们跑完整个
 * ReAct 循环。本项目<b>刻意不用</b>：那会把工具执行关进适配器内部，而工具执行必须发生在
 * {@code AgentRunner} 里——租户上下文注入、预算计数、trace、HITL 短路全都在那儿。
 * 所以这里的 {@code ToolCallback} 只提供定义，{@link ToolCallback#call(String)} 永不执行。
 *
 * <h3>子类只差两点</h3>
 * providers 的 options 类型不兼容（{@code OllamaChatOptions} vs {@code OpenAiChatOptions}），
 * 所以 {@link #toSpringOptions} 由子类实现；{@link #providerId} 决定写进 {@code ChatCompletion.provider} 的值。
 * 其余（消息映射、工具调用回读、usage 提取、模型回落）全在这里，改一处即可。
 */
abstract class AbstractSpringAiChatAdapter implements ChatPort {

    protected final ChatModel chatModel;
    private final ModelRoutingProperties routing;
    private final ConcurrentHashMap<String, Breaker> breakers = new ConcurrentHashMap<>();

    protected AbstractSpringAiChatAdapter(ChatModel chatModel) {
        this(chatModel, new ModelRoutingProperties());
    }

    protected AbstractSpringAiChatAdapter(ChatModel chatModel, ModelRoutingProperties routing) {
        this.chatModel = chatModel;
        this.routing = routing == null ? new ModelRoutingProperties() : routing;
    }

    /** provider id（写进 ChatCompletion.provider，供计量与排查）：ollama / openai */
    protected abstract String providerId();

    /** 该 provider 的 options 构造（类型不兼容，各自实现） */
    protected abstract ChatOptions toSpringOptions(ChatRequest request);

    /** 「模型未配置」错误里提示该配哪个属性 */
    protected abstract String modelPropertyHint();

    @Override
    public ChatCompletion chat(ChatRequest request) {
        Plan plan = planFor(request);
        if (!plan.breakerEnabled()) {
            return doChat(withModel(request, plan.primary()), plan.primary());
        }
        Gate gate = beforeCall(plan.primary());
        if (gate == Gate.OPEN) {
            if (plan.fallback() != null) {
                ChatCompletion completion = doChat(withModel(request, plan.fallback()), plan.fallback());
                onSuccess(plan.fallback());
                return completion;
            }
            throw new IllegalStateException("模型上游熔断中，请稍后重试：" + plan.primary());
        }
        try {
            ChatCompletion completion = doChat(withModel(request, plan.primary()), plan.primary());
            onSuccess(plan.primary());
            return completion;
        } catch (RuntimeException primaryFailure) {
            onFailure(plan.primary());
            if (plan.fallback() == null) {
                throw primaryFailure;
            }
            try {
                ChatCompletion completion = doChat(withModel(request, plan.fallback()), plan.fallback());
                onSuccess(plan.fallback());
                return completion;
            } catch (RuntimeException fallbackFailure) {
                onFailure(plan.fallback());
                primaryFailure.addSuppressed(fallbackFailure);
                throw primaryFailure;
            }
        }
    }

    @Override
    public ChatCompletion chat(ChatRequest request, ChatDeltaListener listener) {
        ChatDeltaListener effective = listener == null ? ChatDeltaListener.NONE : listener;
        Plan plan = planFor(request);
        AtomicBoolean deltaSent = new AtomicBoolean(false);
        ChatDeltaListener tracked = delta -> {
            if (delta != null && !delta.isEmpty()) {
                deltaSent.set(true);
                effective.onDelta(delta);
            }
        };
        if (!plan.breakerEnabled()) {
            return doStream(withModel(request, plan.primary()), tracked, plan.primary());
        }
        Gate gate = beforeCall(plan.primary());
        if (gate == Gate.OPEN) {
            if (plan.fallback() != null) {
                ChatCompletion completion = doStream(withModel(request, plan.fallback()), effective, plan.fallback());
                onSuccess(plan.fallback());
                return completion;
            }
            throw new IllegalStateException("模型上游熔断中，请稍后重试：" + plan.primary());
        }
        try {
            ChatCompletion completion = doStream(withModel(request, plan.primary()), tracked, plan.primary());
            onSuccess(plan.primary());
            return completion;
        } catch (RuntimeException primaryFailure) {
            onFailure(plan.primary());
            if (plan.fallback() == null || deltaSent.get()) {
                throw primaryFailure;
            }
            try {
                ChatCompletion completion = doStream(withModel(request, plan.fallback()), effective, plan.fallback());
                onSuccess(plan.fallback());
                return completion;
            } catch (RuntimeException fallbackFailure) {
                onFailure(plan.fallback());
                primaryFailure.addSuppressed(fallbackFailure);
                throw primaryFailure;
            }
        }
    }

    private ChatCompletion doChat(ChatRequest request, String modelUsed) {
        ChatResponse response = chatModel.call(
                new Prompt(toSpringMessages(request.messages()), toSpringOptions(request)));
        AssistantMessage output = response == null || response.getResult() == null
                ? null : response.getResult().getOutput();
        if (output == null) {
            throw new IllegalStateException(providerId() + " 未返回回答");
        }
        String content = output.getText() == null ? "" : output.getText().trim();
        List<ToolCall> toolCalls = toJobPilotToolCalls(output);
        // 模型只请求工具时没有正文，这是正常的；两者皆空才是异常（沿用 I-0 的判定）
        if (content.isEmpty() && toolCalls.isEmpty()) {
            throw new IllegalStateException(providerId() + " 未返回有效回答");
        }
        return new ChatCompletion(content, toolCalls,
                toolCalls.isEmpty() ? FinishReason.STOP : FinishReason.TOOL_CALLS,
                toTokenUsage(response), providerId(), modelUsed);
    }

    private ChatCompletion doStream(ChatRequest request, ChatDeltaListener effective, String modelUsed) {
        StringBuilder content = new StringBuilder();
        List<ToolCallAccumulator> accumulators = new ArrayList<>();
        TokenUsage[] usage = new TokenUsage[1];

        reactor.core.publisher.Flux<ChatResponse> stream = chatModel.stream(
                new Prompt(toSpringMessages(request.messages()), toSpringOptions(request)));
        if (stream != null) {
            stream.doOnNext(chunk -> {
                if (chunk == null || chunk.getResult() == null
                        || chunk.getResult().getOutput() == null) {
                    return;
                }
                AssistantMessage output = chunk.getResult().getOutput();
                String text = output.getText();
                if (text != null && !text.isEmpty()) {
                    content.append(text);
                    effective.onDelta(text);
                }
                if (output.hasToolCalls()) {
                    mergeToolCalls(accumulators, output.getToolCalls());
                }
                TokenUsage chunkUsage = toTokenUsage(chunk);
                if (chunkUsage != null) {
                    usage[0] = chunkUsage;
                }
            }).blockLast();
        }

        String finalContent = content.toString().trim();
        List<ToolCall> toolCalls = new ArrayList<>(accumulators.size());
        for (ToolCallAccumulator accumulator : accumulators) {
            toolCalls.add(accumulator.build());
        }
        if (finalContent.isEmpty() && toolCalls.isEmpty()) {
            throw new IllegalStateException(providerId() + " 未返回有效回答");
        }
        return new ChatCompletion(finalContent, toolCalls,
                toolCalls.isEmpty() ? FinishReason.STOP : FinishReason.TOOL_CALLS,
                usage[0], providerId(), modelUsed);
    }

    private record Plan(String primary, String fallback, boolean breakerEnabled) {
    }

    private Plan planFor(ChatRequest request) {
        String baseline = resolveModel(request);
        if (!routing.isEnabled()) {
            return new Plan(baseline, null, false);
        }
        String primary = baseline;
        if (routing.hasTierModels()) {
            String strong = routing.getStrongModel();
            String fast = routing.getFastModel();
            String chosen = isComplex(request)
                    ? (!strong.isBlank() ? strong : fast)
                    : (!fast.isBlank() ? fast : strong);
            if (!chosen.isBlank()) {
                primary = chosen;
            }
        }
        String fallback = routing.getFallbackModel();
        if (fallback.isBlank() || fallback.equals(primary)) {
            fallback = null;
        }
        return new Plan(primary, fallback, routing.hasAnyModel());
    }

    private boolean isComplex(ChatRequest request) {
        for (AgentMessage message : request.messages()) {
            if (message instanceof AgentMessage.ToolResult) {
                return true;
            }
        }
        if (request.messages().isEmpty()) {
            return false;
        }
        String text = request.messages().get(request.messages().size() - 1).text();
        return text != null
                && text.codePointCount(0, text.length()) > routing.getStrongThresholdChars();
    }

    private ChatRequest withModel(ChatRequest request, String model) {
        return new ChatRequest(request.messages(), request.tools(), model,
                request.temperature(), request.maxTokens(), request.timeout());
    }

    private enum Gate {
        CLOSED, OPEN, PROBE
    }

    private static final class Breaker {
        private int consecutiveFailures;
        private long openUntilNanos;
        private boolean probeInFlight;
    }

    private Gate beforeCall(String model) {
        Breaker breaker = breakers.computeIfAbsent(model, key -> new Breaker());
        synchronized (breaker) {
            if (breaker.openUntilNanos == 0) {
                return Gate.CLOSED;
            }
            long now = System.nanoTime();
            if (now < breaker.openUntilNanos || breaker.probeInFlight) {
                return Gate.OPEN;
            }
            breaker.probeInFlight = true;
            return Gate.PROBE;
        }
    }

    private void onSuccess(String model) {
        Breaker breaker = breakers.computeIfAbsent(model, key -> new Breaker());
        synchronized (breaker) {
            breaker.consecutiveFailures = 0;
            breaker.openUntilNanos = 0;
            breaker.probeInFlight = false;
        }
    }

    private void onFailure(String model) {
        Breaker breaker = breakers.computeIfAbsent(model, key -> new Breaker());
        synchronized (breaker) {
            breaker.consecutiveFailures++;
            if (breaker.probeInFlight
                    || breaker.consecutiveFailures >= routing.getFailureThreshold()) {
                breaker.openUntilNanos = System.nanoTime() + routing.getCooldown().toNanos();
            }
            breaker.probeInFlight = false;
        }
    }

    /**
     * 合并流式 tool_calls 分片：OpenAI 兼容供应商把一次工具调用拆成多个增量 chunk，
     * 首片带 id/name，后续片只带 arguments 片段（可能不带 id）。
     */
    private void mergeToolCalls(List<ToolCallAccumulator> accumulators,
                                List<AssistantMessage.ToolCall> incoming) {
        for (int i = 0; i < incoming.size(); i++) {
            AssistantMessage.ToolCall call = incoming.get(i);
            ToolCallAccumulator accumulator = findAccumulator(accumulators, call, i);
            accumulator.merge(call);
        }
    }

    private ToolCallAccumulator findAccumulator(List<ToolCallAccumulator> accumulators,
                                                AssistantMessage.ToolCall call, int index) {
        String id = call.id();
        if (id != null && !id.isBlank()) {
            for (ToolCallAccumulator accumulator : accumulators) {
                if (id.equals(accumulator.id)) {
                    return accumulator;
                }
            }
        }
        // 分片不带 id 时按同一 chunk 内的出现位置对应已有调用
        if (index < accumulators.size()) {
            ToolCallAccumulator byPosition = accumulators.get(index);
            if (id == null || id.isBlank() || byPosition.id == null || byPosition.id.isBlank()) {
                return byPosition;
            }
        }
        ToolCallAccumulator created = new ToolCallAccumulator();
        accumulators.add(created);
        return created;
    }

    private static final class ToolCallAccumulator {
        private String id = "";
        private String name = "";
        private final StringBuilder arguments = new StringBuilder();

        void merge(AssistantMessage.ToolCall call) {
            if ((id == null || id.isBlank()) && call.id() != null && !call.id().isBlank()) {
                id = call.id();
            }
            String incomingName = call.name() == null ? "" : call.name();
            if (!incomingName.isEmpty()) {
                if (name.isEmpty() || incomingName.startsWith(name)) {
                    name = incomingName;
                } else if (!name.endsWith(incomingName)) {
                    name = name + incomingName;
                }
            }
            if (call.arguments() != null && !call.arguments().isEmpty()) {
                arguments.append(call.arguments());
            }
        }

        ToolCall build() {
            return new ToolCall(id, name, arguments.toString());
        }
    }

    /**
     * Spring AI 侧配置的默认模型名。
     * <p>取不到时返回 {@code null} 而非编一个默认值：报「未配置模型」比报「模型 x 不存在」更好定位。
     */
    protected String resolveModelName() {
        ChatOptions defaults = chatModel.getDefaultOptions();
        return defaults == null ? null : defaults.getModel();
    }

    /** 本轮用哪个模型：请求优先 → Spring AI 默认 → 都没有则早失败并说清该配什么 */
    protected String resolveModel(ChatRequest request) {
        String model = request.model() != null && !request.model().isBlank()
                ? request.model()
                : resolveModelName();
        if (model == null || model.isBlank()) {
            throw new IllegalStateException(
                    "未指定模型：请在请求的 model 中给出，或配置 " + modelPropertyHint());
        }
        return model;
    }

    /**
     * Spring AI 的 Usage → 端口 record（FP-10 计量的数据来源，只有适配器摸得到它）。
     * <p>
     * <b>坑：供应商未返回用量时，Spring AI 给的不是 null 而是 {@link EmptyUsage} 占位（0/0）。</b>
     * 不识别它就会把「没数据」记成「零消耗」——把不可用伪装成零，正是计量口径禁止的估算。
     */
    private TokenUsage toTokenUsage(ChatResponse response) {
        ChatResponseMetadata metadata = response.getMetadata();
        if (metadata == null || metadata.getUsage() == null
                || metadata.getUsage() instanceof EmptyUsage) {
            return null;
        }
        Integer input = metadata.getUsage().getPromptTokens();
        Integer output = metadata.getUsage().getCompletionTokens();
        if (input == null && output == null) {
            return null;
        }
        return new TokenUsage(input, output);
    }

    private List<ToolCall> toJobPilotToolCalls(AssistantMessage output) {
        if (!output.hasToolCalls()) {
            return List.of();
        }
        List<ToolCall> calls = new ArrayList<>();
        for (AssistantMessage.ToolCall call : output.getToolCalls()) {
            calls.add(new ToolCall(call.id(), call.name(), call.arguments()));
        }
        return calls;
    }

    /** JobPilot 消息 → Spring AI 消息。{@link AgentMessage} 是 sealed，switch 穷尽性由编译器保证 */
    private List<Message> toSpringMessages(List<AgentMessage> messages) {
        List<Message> result = new ArrayList<>(messages.size());
        for (AgentMessage message : messages) {
            switch (message) {
                case AgentMessage.System m -> result.add(new SystemMessage(m.text()));
                case AgentMessage.User m -> result.add(new UserMessage(m.text()));
                case AgentMessage.Assistant m -> result.add(AssistantMessage.builder()
                        .content(m.text())
                        .toolCalls(m.toolCalls().stream()
                                .map(c -> new AssistantMessage.ToolCall(c.id(), "function", c.name(), c.arguments()))
                                .toList())
                        .build());
                case AgentMessage.ToolResult m -> result.add(ToolResponseMessage.builder()
                        .responses(List.of(new ToolResponseMessage.ToolResponse(
                                m.callId(), m.name(), m.text())))
                        .build());
            }
        }
        return result;
    }

    protected static ToolCallback toToolCallback(ToolDefinition definition) {
        return new DefinitionOnlyToolCallback(definition);
    }

    /**
     * 只提供工具定义的 {@link ToolCallback}；{@link #call(String)} 不可达。
     * <p>
     * 刻意实现 Spring AI 的接口而不是用 {@code FunctionToolCallback}：后者的 builder 需要一个
     * 真实函数，而这里根本没有可执行的函数——执行权在 runner 手里。
     */
    private record DefinitionOnlyToolCallback(ToolDefinition source) implements ToolCallback {

        @Override
        public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
            return new DefaultToolDefinition(
                    source.name(), source.description(), source.inputSchema());
        }

        @Override
        public String call(String toolInput) {
            throw new UnsupportedOperationException(
                    "工具执行由 AgentRunner 负责，适配器只提供定义；不应在此调用 " + source.name());
        }
    }
}
