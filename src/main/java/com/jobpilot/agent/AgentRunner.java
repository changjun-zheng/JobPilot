package com.jobpilot.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jobpilot.agent.context.AssembledContext;
import com.jobpilot.agent.context.ContextAssembler;
import com.jobpilot.agent.context.ContextInputs;
import com.jobpilot.agent.context.ContextProperties;
import com.jobpilot.agent.definition.AgentDefinition;
import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.agent.guard.CitationRegistry;
import com.jobpilot.agent.guard.GuardrailEvent;
import com.jobpilot.agent.guard.GuardrailProperties;
import com.jobpilot.agent.guard.OutputGuardrail;
import com.jobpilot.agent.guard.UntrustedContent;
import com.jobpilot.agent.stream.AgentRunSink;
import com.jobpilot.agent.tool.ToolResultLimitProperties;
import com.jobpilot.agent.tool.ToolResultLimiter;
import com.jobpilot.agent.tool.ToolSelectionProperties;
import com.jobpilot.agent.tool.ToolSelector;
import com.jobpilot.common.RequestId;
import com.jobpilot.config.AgentProperties;
import com.jobpilot.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.Citation;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.ToolCall;
import com.jobpilot.ai.ToolDefinition;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.ai.ToolResultStatus;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;

/**
 * 自研的同步 ReAct 循环（ARCHITECTURE.md §4.3 / §6）。
 *
 * <h3>为什么自研而不用 Spring AI 的 ToolCallingAdvisor</h3>
 * {@code ToolCallingAdvisor} 能替我们跑完整个循环，但它把工具执行关在适配器内部——
 * 而租户上下文注入、预算计数、trace 记录、HITL 短路全都必须发生在<b>工具执行那一刻</b>。
 *
 * <h3>三条不变量</h3>
 * <ol>
 *   <li><b>工具异常不外抛</b>：任何失败都转成 {@code FAILED} 结果回填给模型；</li>
 *   <li><b>租户只来自 {@link UserContext}</b>，模型参数里的任何 userId 都被忽略；</li>
 *   <li><b>HITL 不在环上等</b>：工具返回 {@code PENDING_APPROVAL} 就结束本轮 run。</li>
 * </ol>
 *
 * <p>P0-a 起运行时由 {@link AgentDefinition} 驱动：system prompt、工具白名单与预算都取自定义；
 * {@code AgentRunner} 仍然不知道任何表结构。
 */
@Service
public class AgentRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentRunner.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ChatPort chatPort;
    private final AgentToolRegistry toolRegistry;
    private final AgentTraceRecorder traceRecorder;
    private final UsageRecorder usageRecorder;
    private final AgentProperties props;
    private final AgentRegistry agentRegistry;
    private final ContextAssembler contextAssembler;
    private final ContextProperties contextProperties;
    private final OutputGuardrail outputGuardrail;
    private final ToolSelector toolSelector;
    private final StagnationProperties stagnationProperties;
    private final ToolResultLimitProperties toolResultLimitProperties;
    private final ExecutorService llmExecutor;

    @Autowired
    public AgentRunner(ChatPort chatPort,
                       AgentToolRegistry toolRegistry,
                       AgentTraceRecorder traceRecorder,
                       UsageRecorder usageRecorder,
                       AgentProperties props,
                       AgentRegistry agentRegistry,
                       ContextAssembler contextAssembler,
                       ContextProperties contextProperties,
                       OutputGuardrail outputGuardrail,
                       ToolSelector toolSelector,
                       StagnationProperties stagnationProperties,
                       ToolResultLimitProperties toolResultLimitProperties) {
        this.chatPort = chatPort;
        this.toolRegistry = toolRegistry;
        this.traceRecorder = traceRecorder;
        this.usageRecorder = usageRecorder;
        this.props = props;
        this.agentRegistry = agentRegistry;
        this.contextAssembler = contextAssembler;
        this.contextProperties = contextProperties;
        this.outputGuardrail = outputGuardrail;
        this.toolSelector = toolSelector;
        this.stagnationProperties = stagnationProperties;
        this.toolResultLimitProperties = toolResultLimitProperties;
        this.llmExecutor = Executors.newCachedThreadPool(
                new CustomizableThreadFactory("agent-llm-"));
    }

    /** 兼容构造器：使用默认护栏、动态工具裁剪、停滞检测与结果边界配置 */
    public AgentRunner(ChatPort chatPort,
                       AgentToolRegistry toolRegistry,
                       AgentTraceRecorder traceRecorder,
                       UsageRecorder usageRecorder,
                       AgentProperties props,
                       AgentRegistry agentRegistry,
                       ContextAssembler contextAssembler,
                       ContextProperties contextProperties,
                       OutputGuardrail outputGuardrail) {
        this(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                contextAssembler, contextProperties, outputGuardrail,
                new ToolSelector(toolRegistry, new ToolSelectionProperties()),
                new StagnationProperties(), new ToolResultLimitProperties());
    }

    /** 测试/定制装配入口：直接指定动态工具裁剪配置。 */
    AgentRunner(ChatPort chatPort,
                AgentToolRegistry toolRegistry,
                AgentTraceRecorder traceRecorder,
                UsageRecorder usageRecorder,
                AgentProperties props,
                AgentRegistry agentRegistry,
                ContextAssembler contextAssembler,
                ContextProperties contextProperties,
                OutputGuardrail outputGuardrail,
                ToolSelectionProperties selectionProperties) {
        this(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                contextAssembler, contextProperties, outputGuardrail, selectionProperties,
                new StagnationProperties());
    }

    /** 测试/定制装配入口：直接指定工具裁剪与停滞检测配置。 */
    AgentRunner(ChatPort chatPort,
                AgentToolRegistry toolRegistry,
                AgentTraceRecorder traceRecorder,
                UsageRecorder usageRecorder,
                AgentProperties props,
                AgentRegistry agentRegistry,
                ContextAssembler contextAssembler,
                ContextProperties contextProperties,
                OutputGuardrail outputGuardrail,
                ToolSelectionProperties selectionProperties,
                StagnationProperties stagnationProperties) {
        this(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                contextAssembler, contextProperties, outputGuardrail, selectionProperties,
                stagnationProperties, new ToolResultLimitProperties());
    }

    /** 测试/定制装配入口：同时指定工具裁剪、停滞检测与工具结果边界配置。 */
    AgentRunner(ChatPort chatPort,
                AgentToolRegistry toolRegistry,
                AgentTraceRecorder traceRecorder,
                UsageRecorder usageRecorder,
                AgentProperties props,
                AgentRegistry agentRegistry,
                ContextAssembler contextAssembler,
                ContextProperties contextProperties,
                OutputGuardrail outputGuardrail,
                ToolSelectionProperties selectionProperties,
                StagnationProperties stagnationProperties,
                ToolResultLimitProperties toolResultLimitProperties) {
        this(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                contextAssembler, contextProperties, outputGuardrail,
                new ToolSelector(toolRegistry, selectionProperties), stagnationProperties,
                toolResultLimitProperties);
    }

    /** 兼容构造器：使用默保护栏配置 */
    public AgentRunner(ChatPort chatPort,
                       AgentToolRegistry toolRegistry,
                       AgentTraceRecorder traceRecorder,
                       UsageRecorder usageRecorder,
                       AgentProperties props,
                       AgentRegistry agentRegistry,
                       ContextAssembler contextAssembler,
                       ContextProperties contextProperties) {
        this(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                contextAssembler, contextProperties,
                new OutputGuardrail(new GuardrailProperties(8000, 20, true, true, true)));
    }

    /** 旧构造器（测试/兼容）：使用真实装配器与默认 ContextProperties */
    public AgentRunner(ChatPort chatPort,
                       AgentToolRegistry toolRegistry,
                       AgentTraceRecorder traceRecorder,
                       UsageRecorder usageRecorder,
                       AgentProperties props,
                       AgentRegistry agentRegistry) {
        this(chatPort, toolRegistry, traceRecorder, usageRecorder, props, agentRegistry,
                new ContextAssembler(), new ContextProperties(6000, 24, true, 16, 8, 6, 5));
    }

    /**
     * 一次 run 的输入。
     *
     * @param agentId       本轮使用的 AgentDefinition.id；为空时默认 {@code job_copilot}
     * @param conversationId 会话标识；为空时本方法会现造一个（直接调用 runner 的场景）
     * @param userMessage    本轮用户输入
     * @param priorMessages  跨 run 回填的历史（按时间升序）；由编排层读出，runner 不知道表结构
     * @param context        编排层备齐的上下文输入（摘要、记忆、附加 System 块与窗口消息）
     */
    public record RunRequest(String agentId, String conversationId, String userMessage,
                             List<AgentMessage> priorMessages, ContextInputs context) {

        public RunRequest {
            priorMessages = priorMessages == null ? List.of() : List.copyOf(priorMessages);
            context = context == null ? ContextInputs.empty() : context;
        }

        /** 不带历史的便捷构造器：保留旧调用点兼容 */
        public RunRequest(String conversationId, String userMessage) {
            this(null, conversationId, userMessage, List.of(), ContextInputs.empty());
        }

        public RunRequest(String conversationId, String userMessage, List<AgentMessage> priorMessages) {
            this(null, conversationId, userMessage, priorMessages, ContextInputs.empty());
        }

        /** 显式 Agent、无历史的便捷构造器 */
        public RunRequest(String agentId, String conversationId, String userMessage) {
            this(agentId, conversationId, userMessage, List.of(), ContextInputs.empty());
        }

        public RunRequest(String agentId, String conversationId, String userMessage,
                          List<AgentMessage> priorMessages) {
            this(agentId, conversationId, userMessage, priorMessages, ContextInputs.empty());
        }
    }

    /**
     * 一次 run 的结果。
     *
     * @param steps           逐步摘要（模型步 + 工具步），用于响应体展示与排查
     * @param draftIds        本轮产生的待审批草稿 ID；模型据此告知用户去审批
     * @param guardrailEvents 护栏事件（P0-d）；无事件为空列表
     * @param citations       本轮工具登记的证据引用（全局顺序，P0-d）
     */
    public record RunResult(
            String traceId,
            String conversationId,
            String agentId,
            String answer,
            FinishReason finishReason,
            List<Step> steps,
            List<String> draftIds,
            List<GuardrailEvent> guardrailEvents,
            List<Citation> citations
    ) {

        public RunResult {
            steps = steps == null ? List.of() : List.copyOf(steps);
            draftIds = draftIds == null ? List.of() : List.copyOf(draftIds);
            guardrailEvents = guardrailEvents == null ? List.of() : List.copyOf(guardrailEvents);
            citations = citations == null ? List.of() : List.copyOf(citations);
        }

        /** 旧 6 参构造器（兼容旧测试与调用）：默认 Agent 为 job_copilot，护栏与引用为空 */
        public RunResult(String traceId, String conversationId, String answer,
                         FinishReason finishReason, List<Step> steps, List<String> draftIds) {
            this(traceId, conversationId, AgentRegistry.DEFAULT_AGENT_ID, answer, finishReason,
                    steps, draftIds, List.of(), List.of());
        }
    }

    /** 单步摘要，与 {@code agent_trace_step} 一一对应 */
    public record Step(int iteration, String kind, String name, long durationMs, String status, String summary) {
    }

    public RunResult run(RunRequest request) {
        return run(request, AgentRunSink.NOOP);
    }

    /**
     * 跑一轮 ReAct，并把运行事件写给 {@code sink}（P0-e）。
     * <p>同步调用方传 {@link AgentRunSink#NOOP}（{@code run(request)} 即如此）；流式调用方传 SSE sink。
     * 事件发点：trace 建立后 {@code onStart}，每轮模型正文 {@code onDelta*}，每个 model/tool step
     * 完成后的 {@code onStep}，每个终态的 {@code onDone}（恰好一次）。编排层异常由编排层调用
     * {@code onError}，runner 自身仍保持模型失败转 ERROR 罐头终态的既有语义。</p>
     */
    public RunResult run(RunRequest request, AgentRunSink sink) {
        AgentRunSink events = sink == null ? AgentRunSink.NOOP : sink;
        // 未认证即失败，绝不带着空租户往下走
        String userId = UserContext.require();
        String traceId = Objects.requireNonNullElseGet(
                org.slf4j.MDC.get(RequestId.MDC_KEY), () -> UUID.randomUUID().toString());
        String conversationId = request.conversationId() == null || request.conversationId().isBlank()
                ? UUID.randomUUID().toString()
                : request.conversationId();

        String requestedAgentId = request.agentId() == null || request.agentId().isBlank()
                ? AgentRegistry.DEFAULT_AGENT_ID : request.agentId();
        AgentDefinition def = agentRegistry.require(requestedAgentId);
        String agentId = def.id();
        int maxIterations = def.maxIterations() == null ? props.maxIterations() : def.maxIterations();
        int maxToolCalls = def.maxToolCalls() == null ? props.maxToolCallsPerRun() : def.maxToolCalls();

        // P0-b：上下文由 ContextAssembler 分层装配（L1~L7）并按 token 预算裁剪。
        // 兼容旧调用：若调用方只填了 RunRequest.priorMessages 而 context 为空，则用它作为窗口。
        ContextInputs ctx = request.context();
        if (ctx.priorMessages().isEmpty() && !request.priorMessages().isEmpty()) {
            ctx = new ContextInputs(ctx.systemAddenda(), ctx.conversationSummary(),
                    request.priorMessages(), ctx.profileMemories(), ctx.relatedMemories());
        }
        AssembledContext assembled = contextAssembler.assemble(
                def, ctx, request.userMessage(), contextProperties);
        List<AgentMessage> history = new ArrayList<>(assembled.messages());
        List<Step> steps = new ArrayList<>();
        List<String> draftIds = new ArrayList<>();
        int iterations = 0;
        int toolCalls = 0;
        Map<String, Integer> executedToolSignatures = new HashMap<>();
        String lastModel = props.model();
        long startedAt = System.currentTimeMillis();

        traceRecorder.start(traceId, userId, conversationId,
                org.slf4j.MDC.get(RequestId.MDC_KEY));
        events.onStart(traceId, conversationId, agentId);
        CitationRegistry citationRegistry = new CitationRegistry();
        if (assembled.compacted()) {
            traceRecorder.step(traceId, userId, 0, "system", "context-compaction", "ok",
                    0, compactionSummary(assembled), null, null);
        }
        // P1 动态工具裁剪：只在 run 入口按本轮用户输入选一次，后续工具回填轮复用同一清单，
        // 避免多轮之间工具 schema 抖动；执行授权仍由 executeTool 的 allowedTools 校验。
        List<ToolDefinition> allowedDefinitions = toolRegistry.definitions(def.allowedTools());
        List<ToolDefinition> offeredTools = toolSelector.select(allowedDefinitions, request.userMessage());
        if (offeredTools.size() < allowedDefinitions.size()) {
            List<String> selectedNames = offeredTools.stream().map(ToolDefinition::name).toList();
            String dropped = allowedDefinitions.stream()
                    .map(ToolDefinition::name)
                    .filter(name -> !selectedNames.contains(name))
                    .collect(Collectors.joining(","));
            traceRecorder.step(traceId, userId, 0, "system", "tool-selection", "ok",
                    0, "selected=" + offeredTools.size() + ";dropped=" + dropped, null, null);
        }

        while (true) {
            if (iterations >= maxIterations) {
                return finish(traceId, userId, conversationId, agentId, startedAt, steps, draftIds,
                        FinishReason.BUDGET_EXHAUSTED,
                        "已达到最大迭代次数 " + maxIterations + "，未能得出结论。", "BUDGET_EXHAUSTED",
                        iterations, toolCalls, lastModel, List.of(), citationRegistry, events);
            }
            iterations++;
            // 运行中历史增长后的二次裁剪：保留开头全部 System 与最后一条 User
            List<AgentMessage> trimmed = contextAssembler.trimForBudget(history, contextProperties);
            if (trimmed.size() != history.size()) {
                traceRecorder.step(traceId, userId, iterations, "system", "context-compaction", "ok",
                        0, "dropped=" + (history.size() - trimmed.size()), null, null);
                history = new ArrayList<>(trimmed);
            }
            long callStart = System.currentTimeMillis();

            ChatCompletion completion;
            try {
                completion = callModel(history, offeredTools, events);
            } catch (Exception e) {
                long cost = System.currentTimeMillis() - callStart;
                traceRecorder.step(traceId, userId, iterations, "model", "unknown", "failed",
                        cost, safeMessage(e), null, ToolErrorCode.TIMEOUT);
                log.warn("Agent 模型调用失败 traceId={} iteration={}", traceId, iterations, e);
                // 最终失败也计一行：调用确实发生了（消耗不可知 → tokens 为 NULL），不能凭空消失
                usageRecorder.recordLlmCall(userId, UsageScenario.AGENT, props.model(), null, false, traceId);
                return finish(traceId, userId, conversationId, agentId, startedAt, steps, draftIds,
                        FinishReason.ERROR, "模型调用失败，请稍后重试。", "ERROR",
                        iterations, toolCalls, lastModel, List.of(), citationRegistry, events);
            }

            long modelCost = System.currentTimeMillis() - callStart;
            Step modelStep = new Step(iterations, "model", "chat",
                    modelCost, "ok", summarize(completion.content()));
            steps.add(modelStep);
            traceRecorder.step(traceId, userId, iterations, "model", "chat", "ok",
                    modelCost, summarize(completion.content()), null, null);
            events.onStep(modelStep);
            usageRecorder.recordLlmCall(userId, UsageScenario.AGENT, completion.model(),
                    completion.usage(), true, traceId);
            if (completion.model() != null) {
                lastModel = completion.model();
            }

            // 终止条件一：模型不再请求工具 → 这是最终答案
            if (!completion.hasToolCalls()) {
                history.add(new AgentMessage.Assistant(completion.content(), List.of()));
                OutputGuardrail.Result sanitized = outputGuardrail.sanitize(completion.content(), citationRegistry);
                String guardStatus = sanitized.events().isEmpty() ? "ok" : "sanitized";
                String guardDetail = sanitized.events().isEmpty() ? null
                        : sanitized.events().stream().map(GuardrailEvent::rule).distinct()
                                .reduce((a, b) -> a + "," + b).orElse(null);
                traceRecorder.step(traceId, userId, iterations, "system", "output-guardrail",
                        guardStatus, 0, guardDetail, null, null);
                return finish(traceId, userId, conversationId, agentId, startedAt, steps, draftIds,
                        FinishReason.STOP, sanitized.text(), "OK",
                        iterations, toolCalls, lastModel, sanitized.events(), citationRegistry, events);
            }

            history.add(new AgentMessage.Assistant(completion.content(), completion.toolCalls()));
            boolean pendingApproval = false;

            for (ToolCall call : completion.toolCalls()) {
                // 预算：工具调用总数。超限时**尚未执行**的那个工具就此放弃
                if (toolCalls >= maxToolCalls) {
                    return finish(traceId, userId, conversationId, agentId, startedAt, steps, draftIds,
                            FinishReason.BUDGET_EXHAUSTED,
                            "已达到工具调用上限 " + maxToolCalls + "，中止本轮。",
                            "BUDGET_EXHAUSTED", iterations, toolCalls, lastModel, List.of(),
                            citationRegistry, events);
                }
                // P1 停滞检测：同一 run 内同签名已执行达上限 → 本次不执行，直接以 STAGNATED 收尾
                String signature = toolSignature(call);
                int alreadyExecuted = executedToolSignatures.getOrDefault(signature, 0);
                if (stagnationProperties.isEnabled()
                        && alreadyExecuted >= stagnationProperties.getMaxRepeats()) {
                    traceRecorder.step(traceId, userId, iterations, "system", "stagnation", "stopped",
                            0, "tool=" + call.name() + ";repeats=" + alreadyExecuted, null, null);
                    return finish(traceId, userId, conversationId, agentId, startedAt, steps, draftIds,
                            FinishReason.STAGNATED,
                            "检测到重复调用同一工具且无新进展，已中止本轮。", "STAGNATED",
                            iterations, toolCalls, lastModel, List.of(), citationRegistry, events);
                }
                toolCalls++;
                long toolStart = System.currentTimeMillis();
                ToolExecutionResult result = executeTool(call, userId, conversationId, traceId, def);
                long toolCost = System.currentTimeMillis() - toolStart;
                executedToolSignatures.merge(signature, 1, Integer::sum);

                Step toolStep = new Step(iterations, "tool", call.name(), toolCost,
                        result.status().name().toLowerCase(), summarize(result.modelText()));
                steps.add(toolStep);
                traceRecorder.step(traceId, userId, iterations, "tool", call.name(),
                        result.status().name().toLowerCase(), toolCost,
                        summarize(result.modelText()), call.arguments(), result.errorCode());
                events.onStep(toolStep);

                // 先登记引用并重排行首编号，再按长度边界截断，最后包裹为不可信外部内容进入模型历史
                String toolText = citationRegistry.attach(result);
                ToolResultLimiter.Limited limited = ToolResultLimiter.limit(
                        toolText, toolResultLimitProperties.getMaxModelChars());
                if (limited.truncated()) {
                    traceRecorder.step(traceId, userId, iterations, "system", "tool-result-limit",
                            "truncated", 0, "tool=" + call.name() + ";originalChars="
                                    + limited.originalChars() + ";keptChars=" + limited.keptChars(),
                            null, null);
                }
                String modelText = limited.text();
                if (result.status() == ToolResultStatus.FAILED) {
                    modelText = appendRetryClassification(modelText, result.retryable());
                }
                String wrapped = UntrustedContent.wrap(call.name(), modelText);
                history.add(new AgentMessage.ToolResult(
                        call.id(), call.name(), result.status(), wrapped));

                if (result.status() == ToolResultStatus.PENDING_APPROVAL) {
                    pendingApproval = true;
                    String draftId = extractDraftId(result.data());
                    if (draftId != null) {
                        draftIds.add(draftId);
                    }
                }
            }

            // 终止条件二：HITL 不在环上等，草稿产生即结束本轮
            if (pendingApproval) {
                return finish(traceId, userId, conversationId, agentId, startedAt, steps, draftIds,
                        FinishReason.STOP, "已生成待审批草稿，请前往审批中心确认后再执行。",
                        "PENDING_APPROVAL", iterations, toolCalls, lastModel, List.of(),
                        citationRegistry, events);
            }
        }
    }

    /**
     * 工具调用签名：工具名 + 规范化 JSON 参数（对象字段排序、数组递归、去空白）。
     * <p>解析失败或空参数回落 trim 原串；检测是旁路，绝不因为参数 JSON 非法而抛异常。</p>
     */
    private String toolSignature(ToolCall call) {
        String name = call.name() == null ? "" : call.name();
        String raw = call.arguments() == null ? "" : call.arguments().trim();
        if (raw.isEmpty()) {
            return name + "|";
        }
        try {
            JsonNode node = JSON.readTree(raw);
            if (node == null || node.isMissingNode()) {
                return name + "|" + raw;
            }
            return name + "|" + canonicalize(node).toString();
        } catch (Exception ignored) {
            return name + "|" + raw;
        }
    }

    private JsonNode canonicalize(JsonNode node) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            names.sort(String::compareTo);
            ObjectNode sorted = JsonNodeFactory.instance.objectNode();
            for (String name : names) {
                sorted.set(name, canonicalize(node.get(name)));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            for (JsonNode child : node) {
                array.add(canonicalize(child));
            }
            return array;
        }
        return node;
    }

    /**
     * 执行单个工具，<b>永不向调用方抛异常</b>。
     * <p>
     * 先做定义白名单校验：模型即使幻觉调用其他 Agent 的工具，也不能执行。
     */
    private ToolExecutionResult executeTool(ToolCall call, String userId, String conversationId,
                                            String traceId, AgentDefinition def) {
        if (!def.allowedTools().contains(call.name())) {
            return ToolExecutionResult.failed(call.id(), call.name(),
                    "该工具对当前 Agent 不可用", ToolErrorCode.UNKNOWN_TOOL);
        }
        AgentTool tool = toolRegistry.find(call.name()).orElse(null);
        if (tool == null) {
            return ToolExecutionResult.failed(call.id(), call.name(),
                    "未知工具：" + call.name() + "。可用工具请以工具清单为准。", ToolErrorCode.UNKNOWN_TOOL);
        }
        ToolExecutionContext context = new ToolExecutionContext(
                userId, conversationId, traceId, call.id(), tool.approvalMode());
        try {
            return tool.execute(context, call.arguments());
        } catch (Exception e) {
            log.warn("Agent 工具执行异常 traceId={} tool={}", traceId, call.name(), e);
            return ToolExecutionResult.failed(call.id(), call.name(),
                    "工具执行失败：" + safeMessage(e), ToolErrorCode.TOOL_FAILED);
        }
    }

    /**
     * 模型调用：超时 + 有限重试（ARCHITECTURE §6：30 秒，重试 1 次）。
     * 下发 {@code offeredTools}：当前 Agent 白名单经动态裁剪后的工具定义。
     */
    private ChatCompletion callModel(List<AgentMessage> history, List<ToolDefinition> offeredTools,
                                     AgentRunSink sink) throws Exception {
        ChatRequest request = new ChatRequest(history, offeredTools,
                props.model(), props.temperature(), props.maxTokens(), props.llmTimeout());

        Exception lastFailure = null;
        for (int attempt = 0; attempt <= props.llmRetry(); attempt++) {
            try {
                return invokeWithTimeout(request, sink);
            } catch (TimeoutException e) {
                lastFailure = e;
                log.warn("Agent 模型调用超时（第 {} 次），llmTimeout={}", attempt + 1, props.llmTimeout());
            } catch (Exception e) {
                lastFailure = e;
                log.warn("Agent 模型调用第 {} 次失败，将重试", attempt + 1, e);
            }
        }
        throw lastFailure == null ? new IllegalStateException("模型调用失败") : lastFailure;
    }

    private String compactionSummary(AssembledContext assembled) {
        return "droppedPrior=" + assembled.droppedPriorMessages()
                + ",droppedMemories=" + assembled.droppedMemories()
                + ",truncatedAddenda=" + assembled.truncatedAddenda()
                + ",droppedSummary=" + assembled.droppedSummary();
    }

    private ChatCompletion invokeWithTimeout(ChatRequest request, AgentRunSink sink) throws Exception {
        CompletableFuture<ChatCompletion> future = CompletableFuture.supplyAsync(() -> {
            // 同步路径必须只调单参：旧 mock 只 stub 单参会让两参返回 null
            if (!sink.isStreaming()) {
                return chatPort.chat(request);
            }
            AtomicBoolean deltaSeen = new AtomicBoolean(false);
            ChatCompletion completion = chatPort.chat(request, delta -> {
                if (delta != null && !delta.isEmpty()) {
                    deltaSeen.set(true);
                    sink.onDelta(delta);
                }
            });
            // 适配器/端口不支持增量（如默认两参回退）时，把完整答案作为单个 delta 补发
            if (!deltaSeen.get() && completion != null && completion.content() != null
                    && !completion.content().isEmpty()) {
                sink.onDelta(completion.content());
            }
            return completion;
        }, llmExecutor);
        try {
            return future.get(props.llmTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    /**
     * 收尾：trace 终态 + 一行 AGENT_RUN 计量（PRD-FP-10「Agent 调用次数按 run 统计，含工具调用次数」）。
     * {@code finishReason == ERROR} 视为失败行，其余终态（含预算耗尽）都是真实发生的 run。
     */
    private RunResult finish(String traceId, String userId, String conversationId, String agentId,
                             long startedAt, List<Step> steps, List<String> draftIds,
                             FinishReason reason, String answer, String status,
                             int iterations, int toolCalls, String model,
                             List<GuardrailEvent> guardrailEvents, CitationRegistry citationRegistry,
                             AgentRunSink sink) {
        long cost = System.currentTimeMillis() - startedAt;
        traceRecorder.finish(traceId, userId, conversationId, cost, status, reason.name());
        usageRecorder.recordAgentRun(userId, model, iterations, toolCalls,
                !"ERROR".equals(status), traceId);
        RunResult result = new RunResult(traceId, conversationId, agentId, answer, reason,
                List.copyOf(steps), List.copyOf(draftIds), guardrailEvents,
                citationRegistry == null ? List.of() : citationRegistry.citations());
        sink.onDone(result);
        return result;
    }

    private String extractDraftId(Object data) {
        return data instanceof java.util.Map<?, ?> map && map.get("draftId") instanceof String id ? id : null;
    }

    /** 失败结果的固定分类提示（放在截断之后，保证不会被截断吃掉） */
    private String appendRetryClassification(String text, boolean retryable) {
        String hint = retryable
                ? "[错误分类：可重试（RETRYABLE）]"
                : "[错误分类：不可重试（NON_RETRYABLE）]";
        if (text == null || text.isEmpty()) {
            return hint;
        }
        return text + "\n" + hint;
    }

    private String summarize(String text) {
        if (text == null) {
            return null;
        }
        String stripped = text.strip();
        return stripped.length() <= 200 ? stripped : stripped.substring(0, 200);
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
